package dev.veigapunk.afd;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.system.ErrnoException;
import android.system.Os;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** yt-dlp on its own Python, with ffmpeg and QuickJS: unpacks, runs and updates them. Never call it on the main thread. */
final class Engine {
    record Result(int code, String log) { }

    private static final long DAY = TimeUnit.DAYS.toMillis(1);
    private static Engine instance;

    private final Context context;
    private final File base, python, tools, programs;
    private final SharedPreferences prefs;
    private final ReadWriteLock inUse = new ReentrantReadWriteLock(); // an update waits until nothing is running
    private boolean ready;

    static synchronized Engine get(Context c) {
        if (instance == null) instance = new Engine(c.getApplicationContext());
        return instance;
    }

    private Engine(Context c) {
        context = c;
        base = new File(c.getNoBackupFilesDir(), "engine");
        python = new File(base, "python");
        tools = new File(base, "tools");
        programs = new File(c.getApplicationInfo().nativeLibraryDir);
        prefs = c.getSharedPreferences("engine", Context.MODE_PRIVATE);
    }

    /** False until everything is unpacked, which takes a few seconds after an install or update of the app. */
    boolean unpacked() { return prefs.getString("build", "").equals(build()); }

    private String build() {
        try {
            return "" + context.getPackageManager().getPackageInfo(context.getPackageName(), 0).lastUpdateTime;
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    synchronized void prepare() throws IOException {
        if (ready) return;
        if (!unpacked()) {
            delete(base);
            unpack("python.zip", python);
            unpack("engine.zip", new File(base, "yt-dlp"));
            Files.copy(context.getAssets().open("update.py"), new File(base, "update.py").toPath());
            // The programs can only be started from where Android installed them, but need their usual names
            if (!tools.mkdirs()) throw new IOException("no " + tools);
            for (String p : new String[] {"ffmpeg", "ffprobe", "qjs"}) {
                try {
                    Os.symlink(new File(programs, "lib" + p + ".so").getPath(), new File(tools, p).getPath());
                } catch (ErrnoException e) {
                    throw new IOException(e);
                }
            }
            prefs.edit().putString("build", build()).putString("dir", "yt-dlp").commit();
        }
        ready = true;
    }

    private void unpack(String asset, File to) throws IOException {
        String root = to.getCanonicalPath() + File.separator;
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(context.getAssets().open(asset), 1 << 16))) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                File f = new File(to, e.getName());
                if (!f.getCanonicalPath().startsWith(root)) throw new IOException("bad entry " + e.getName());
                File parent = f.getParentFile();
                if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("no " + parent);
                Files.copy(zip, f.toPath());
                if (f.getName().contains(".so")) f.setReadOnly();
            }
        }
    }

    private File ytDlp() { return new File(base, prefs.getString("dir", "yt-dlp")); }

    String version() {
        try {
            return new String(Files.readAllBytes(new File(ytDlp(), "VERSION").toPath()), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return "";
        }
    }

    /** Runs yt-dlp. Each line it prints goes to out; what it reports on the side comes back as the log. */
    Result download(List<String> args, Job job, Consumer<String> out) throws IOException, InterruptedException {
        prepare();
        inUse.readLock().lockInterruptibly();
        try {
            List<String> command = new ArrayList<>(Arrays.asList("-m", "yt_dlp", "--ignore-config",
                    "--js-runtimes", "quickjs:" + new File(tools, "qjs"), "--ffmpeg-location", tools.getPath(),
                    "--cache-dir", new File(context.getCacheDir(), "yt-dlp").getPath()));
            command.addAll(args);
            return run(command, ytDlp(), job, out);
        } finally {
            inUse.readLock().unlock();
        }
    }

    private Result run(List<String> args, File modules, Job job, Consumer<String> out) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add(new File(programs, "libpython.so").getPath());
        command.addAll(args);
        ProcessBuilder b = new ProcessBuilder(command).directory(context.getCacheDir());
        Map<String, String> env = b.environment();
        File usr = new File(python, "usr");
        env.put("LD_LIBRARY_PATH", usr + "/lib");
        env.put("PYTHONHOME", usr.getPath());
        env.put("PYTHONPATH", modules.getPath());
        env.put("PYTHONUTF8", "1");
        env.put("PYTHONUNBUFFERED", "1");
        env.put("SSL_CERT_FILE", usr + "/etc/tls/cert.pem");
        env.put("HOME", base.getPath());
        env.put("TMPDIR", context.getCacheDir().getPath());
        String proxy = System.getProperty("https.proxyHost"); // set by Android from the network's settings
        if (proxy != null && !proxy.isEmpty()) {
            String address = "http://" + proxy + ":" + System.getProperty("https.proxyPort", "8080");
            env.put("https_proxy", address);
            env.put("http_proxy", address);
        }
        Process p = b.start();
        if (job != null) {
            job.process = p;
            if (job.cancelled) p.destroy();
        }
        StringBuffer log = new StringBuffer();
        Thread side = new Thread(() -> lines(p.getErrorStream(), l -> {
            if (log.length() < 100_000) log.append(l).append('\n');
        }));
        side.start();
        try {
            lines(p.getInputStream(), out);
            int code = p.waitFor();
            side.join();
            return new Result(code, log.toString());
        } finally {
            p.destroy();
            if (job != null) job.process = null;
        }
    }

    private static void lines(InputStream in, Consumer<String> to) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            for (String l; (l = r.readLine()) != null; ) to.accept(l);
        } catch (IOException e) {
            Log.d("afd", "the program was stopped", e); // its streams close under us
        }
    }

    /** Sites change all the time, and yt-dlp with them. Looks for a newer one at most once a day, or now if asked. True if there was one. */
    boolean update(boolean now) {
        long last = prefs.getLong("checked", 0), age = System.currentTimeMillis() - last;
        if (age >= 0 && age < (now ? DAY / 24 : DAY)) return false;
        try {
            prepare();
            File fresh = new File(base, "yt-dlp-" + System.currentTimeMillis());
            StringBuilder found = new StringBuilder();
            Result r = run(Arrays.asList(new File(base, "update.py").getPath(), version(), fresh.getPath()), ytDlp(), null, found::append);
            if (r.code == 0) prefs.edit().putLong("checked", System.currentTimeMillis()).apply();
            if (r.code != 0 || found.length() == 0) {
                if (r.code != 0) Log.w("afd", "no update: " + r.log);
                delete(fresh);
                return false;
            }
            // The new one has to start before it replaces the old one
            if (run(Arrays.asList("-m", "yt_dlp", "--ignore-config", "--version"), fresh, null, l -> { }).code != 0) {
                delete(fresh);
                return false;
            }
            inUse.writeLock().lockInterruptibly();
            try {
                File old = ytDlp();
                prefs.edit().putString("dir", fresh.getName()).commit();
                delete(old);
            } finally {
                inUse.writeLock().unlock();
            }
            Log.i("afd", "yt-dlp is now " + found);
            return true;
        } catch (IOException e) {
            Log.w("afd", "no update", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return false;
    }

    static void delete(File f) throws IOException {
        if (!Files.exists(f.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) return;
        List<java.nio.file.Path> all = new ArrayList<>();
        try (java.util.stream.Stream<java.nio.file.Path> s = Files.walk(f.toPath())) { s.forEach(all::add); }
        Collections.reverse(all);
        for (java.nio.file.Path p : all) Files.delete(p);
    }
}
