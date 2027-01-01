package dev.veigapunk.afd;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Does the downloading, also while you are in another app. */
public final class DownloadService extends Service {
    private static final int WORKING = 1, FINISHED = 1000; // notification numbers; a finished job adds its own
    private static final String CANCEL = "cancel";

    private final ExecutorService workers = Executors.newFixedThreadPool(3);
    private final Consumer<Job> listener = j -> show();
    private Jobs jobs;
    private NotificationManager notifications;
    private PowerManager.WakeLock awake;
    private boolean updating;
    private long shownAt;
    private int lastStart;

    static void start(Context c, Job j) {
        c.startForegroundService(new Intent(c, DownloadService.class).putExtra("job", j.id));
    }

    @Override public void onCreate() {
        jobs = Jobs.get(this);
        notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel("working", "Downloading", NotificationManager.IMPORTANCE_LOW));
        notifications.createNotificationChannel(new NotificationChannel("finished", "Finished", NotificationManager.IMPORTANCE_DEFAULT));
        awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "afd:download");
        awake.acquire(6 * 60 * 60 * 1000L); // as long as Android lets a download run
        jobs.listen(listener);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(WORKING, working(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        lastStart = startId;
        Job j = jobs.find(intent.getIntExtra("job", 0));
        if (CANCEL.equals(intent.getAction())) {
            for (Job x : new ArrayList<>(jobs.all)) if (x.active()) jobs.remove(x);
        } else if (j != null && j.state == Job.State.WAITING) {
            workers.execute(() -> work(j));
        }
        rest();
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        jobs.unlisten(listener);
        workers.shutdownNow();
        if (awake.isHeld()) awake.release();
    }

    /** Android 15 and newer allow six hours a day. */
    @Override public void onTimeout(int startId, int type) {
        for (Job j : new ArrayList<>(jobs.all)) if (j.active()) {
            j.cancel();
            j.state = Job.State.FAILED;
            j.detail = "Android stopped the download because it took too long.";
            jobs.changed(j);
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    /** Stops when there is nothing left to do, after a look for a newer yt-dlp. */
    private void rest() {
        if (jobs.running() > 0 || updating) return;
        updating = true;
        workers.execute(() -> {
            Engine.get(this).update(false);
            jobs.main.post(() -> {
                updating = false;
                if (jobs.running() > 0) return;
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf(lastStart); // not if another link is on its way
            });
        });
    }

    // The download itself, on a worker

    private void work(Job j) {
        if (j.cancelled) return;
        File dir = new File(getCacheDir(), "job-" + j.id);
        try {
            Engine engine = Engine.get(this);
            String first = engine.unpacked() ? "Looking for the video" : "Setting up, only this once";
            tell(j, () -> {
                j.state = Job.State.RUNNING;
                j.detail = first;
                jobs.changed(j);
            });
            engine.prepare();
            tell(j, () -> { j.detail = "Looking for the video"; jobs.moved(j); });
            Engine.delete(dir);
            List<File> files = new ArrayList<>();
            Engine.Result r = engine.download(arguments(j, dir), j, line -> read(j, line, files));
            if (r.code() != 0 && files.isEmpty() && !j.cancelled && Problem.of(r.log()).updateMayHelp()) {
                tell(j, () -> { j.detail = "Updating for changes on the site"; jobs.moved(j); });
                if (engine.update(true)) r = engine.download(arguments(j, dir), j, line -> read(j, line, files));
            }
            if (j.cancelled) return;
            tell(j, () -> { j.percent = -1; j.detail = "Saving to Downloads"; jobs.moved(j); });
            List<Job.Saved> saved = new ArrayList<>();
            for (File f : files) {
                Job.Saved s = f.isFile() ? Downloads.save(this, f) : null;
                if (s != null) saved.add(s);
            }
            if (!saved.isEmpty()) {
                tell(j, () -> done(j, saved));
            } else {
                Log.w("afd", r.log());
                String why = r.code() != 0 ? Problem.of(r.log()).text()
                        : files.isEmpty() ? "No video was found. Live streams can be saved once they have ended." : "This link is not a video.";
                tell(j, () -> failed(j, why));
            }
        } catch (IOException e) {
            Log.w("afd", "download failed", e);
            tell(j, () -> failed(j, Problem.of("ERROR: " + e.getMessage()).text()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            try {
                Engine.delete(dir);
            } catch (IOException e) {
                Log.w("afd", "leftovers stay in the cache", e);
            }
        }
    }

    static List<String> arguments(Job j, File dir) {
        List<String> a = new ArrayList<>(Arrays.asList(
                "--no-playlist", "--playlist-items", "1:10", "--match-filters", "!is_live", "--no-mtime",
                "--concurrent-fragments", "4", "--buffer-size", "64K", "--newline", "--progress", "--progress-template", Progress.TEMPLATE,
                "--print", "before_dl:@t\t%(title)s", "--print", "post_process:@m", "--print", "after_move:@f\t%(filepath)s",
                "--paths", dir.getPath(), "--output", "%(title).120B%(playlist_index& {}|)s.%(ext)s"));
        if (j.quality.equals("audio")) {
            a.addAll(Arrays.asList("--format", "ba/b", "--format-sort", "acodec:aac", "--extract-audio"));
        } else {
            // H.264 and AAC play everywhere, so they win over newer formats of the same size
            String limit = j.quality.equals("best") ? "res" : "res:" + j.quality;
            a.addAll(Arrays.asList("--format", "bv*+ba/b/bv*", "--format-sort", limit + ",vcodec:h264,acodec:aac",
                    "--merge-output-format", "mp4", "--remux-video", "mp4"));
        }
        a.addAll(Arrays.asList("--", j.link));
        return a;
    }

    private void read(Job j, String line, List<File> files) {
        if (line.startsWith("@f\t")) {
            files.add(new File(line.substring(3)));
        } else if (line.startsWith("@t\t")) {
            tell(j, () -> { if (j.title.isEmpty()) j.title = line.substring(3); jobs.moved(j); });
        } else if (line.startsWith("@p\t")) {
            long now = SystemClock.uptimeMillis();
            if (now - j.heardAt < 200) return; // yt-dlp reports far more often than anyone can read
            j.heardAt = now;
            Progress p = Progress.parse(line);
            tell(j, () -> { j.percent = p.percent(); j.detail = p.detail(); jobs.moved(j); });
        } else if (line.startsWith("@m")) {
            tell(j, () -> { j.percent = -1; j.detail = "Finishing the file"; jobs.moved(j); });
        }
    }

    /** Changes a job on the main thread, unless it is already over. */
    private void tell(Job j, Runnable change) {
        jobs.main.post(() -> { if (!j.cancelled && j.active()) change.run(); });
    }

    private void done(Job j, List<Job.Saved> saved) {
        j.state = Job.State.DONE;
        j.files = saved;
        long size = 0;
        for (Job.Saved s : saved) size += s.size();
        j.detail = Progress.size(size) + (saved.size() > 1 ? " · " + saved.size() + " files" : "") + " · Downloads";
        if (j.title.isEmpty()) j.title = saved.get(0).name();
        jobs.changed(j);
        Job.Saved first = saved.get(0);
        notifications.notify(FINISHED + j.id, finished(j, "Saved to Downloads")
                .setContentIntent(PendingIntent.getActivity(this, j.id, Intent.createChooser(open(first), null), PendingIntent.FLAG_IMMUTABLE))
                .addAction(new Notification.Action.Builder(null, "Share",
                        PendingIntent.getActivity(this, -j.id, Intent.createChooser(share(saved), null), PendingIntent.FLAG_IMMUTABLE)).build())
                .build());
        rest();
    }

    private void failed(Job j, String why) {
        j.state = Job.State.FAILED;
        j.detail = why;
        jobs.changed(j);
        notifications.notify(FINISHED + j.id, finished(j, why).setContentIntent(app()).build());
        rest();
    }

    static Intent open(Job.Saved f) {
        return new Intent(Intent.ACTION_VIEW).setDataAndType(f.uri(), f.type()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    static Intent share(List<Job.Saved> files) {
        Intent i = new Intent(files.size() == 1 ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE)
                .setType(files.get(0).type()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        ArrayList<android.net.Uri> uris = new ArrayList<>();
        for (Job.Saved f : files) uris.add(f.uri());
        android.content.ClipData clip = android.content.ClipData.newRawUri(null, uris.get(0));
        for (int n = 1; n < uris.size(); n++) clip.addItem(new android.content.ClipData.Item(uris.get(n)));
        i.setClipData(clip);
        return files.size() == 1 ? i.putExtra(Intent.EXTRA_STREAM, uris.get(0)) : i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
    }

    // Notifications

    private PendingIntent app() {
        return PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification.Builder finished(Job j, String text) {
        return new Notification.Builder(this, "finished").setSmallIcon(R.drawable.status).setColor(getColor(R.color.icon_back))
                .setContentTitle(j.heading()).setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).setAutoCancel(true);
    }

    private Notification working() {
        Job j = null;
        int n = 0;
        for (Job x : jobs.all) if (x.active()) {
            n++;
            if (j == null || x.state == Job.State.RUNNING) j = x;
        }
        Notification.Builder b = new Notification.Builder(this, "working").setSmallIcon(R.drawable.status).setColor(getColor(R.color.icon_back))
                .setContentIntent(app()).setOngoing(true).setOnlyAlertOnce(true)
                .setContentTitle(n == 0 ? "Finishing up" : n == 1 ? j.heading() : n + " downloads");
        if (n == 0) return b.build();
        return b.setContentText(j.detail).setProgress(100, Math.max(j.percent, 0), j.percent < 0)
                .addAction(new Notification.Action.Builder(null, n == 1 ? "Cancel" : "Cancel all", PendingIntent.getService(this, 0,
                        new Intent(this, DownloadService.class).setAction(CANCEL), PendingIntent.FLAG_IMMUTABLE)).build())
                .build();
    }

    /** Android drops notifications that change too often. */
    private void show() {
        jobs.main.removeCallbacks(showNow);
        long wait = shownAt + 700 - SystemClock.uptimeMillis();
        if (wait <= 0) showNow.run();
        else jobs.main.postDelayed(showNow, wait);
    }

    private final Runnable showNow = () -> {
        if (jobs.running() == 0) {
            rest(); // also after the last one was cancelled from the list
            return;
        }
        shownAt = SystemClock.uptimeMillis();
        notifications.notify(WORKING, working());
    };
}
