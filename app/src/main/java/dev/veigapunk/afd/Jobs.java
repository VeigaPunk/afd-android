package dev.veigapunk.afd;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.AtomicFile;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** The list of downloads, newest first. Main thread only. */
final class Jobs {
    private static final int KEEP = 100;
    private static Jobs instance;

    final List<Job> all = new ArrayList<>();
    final Handler main = new Handler(Looper.getMainLooper());
    private final List<Consumer<Job>> listeners = new ArrayList<>();
    private final AtomicFile file;
    private int next = 1;

    static Jobs get(Context c) {
        if (instance == null) instance = new Jobs(c.getApplicationContext());
        return instance;
    }

    private Jobs(Context c) {
        file = new AtomicFile(new File(c.getFilesDir(), "jobs.json"));
        if (!file.getBaseFile().exists()) return;
        try {
            JSONArray list = new JSONArray(new String(file.readFully(), StandardCharsets.UTF_8));
            for (int i = 0; i < list.length(); i++) {
                Job j = Job.of(list.getJSONObject(i));
                all.add(j);
                next = Math.max(next, j.id + 1);
            }
        } catch (IOException | JSONException | IllegalArgumentException e) {
            Log.w("afd", "the list of downloads could not be read", e);
        }
    }

    Job add(String link, String quality) {
        Job j = new Job(next++, link, quality);
        all.add(0, j);
        for (int i = all.size() - 1; i >= KEEP; i--) if (!all.get(i).active()) all.remove(i);
        changed(j);
        return j;
    }

    Job find(int id) {
        for (Job j : all) if (j.id == id) return j;
        return null;
    }

    /** The download of this link that is already under way, or null. */
    Job active(String link) {
        for (Job j : all) if (j.active() && j.link.equals(link)) return j;
        return null;
    }

    int running() {
        int n = 0;
        for (Job j : all) if (j.active()) n++;
        return n;
    }

    void remove(Job j) {
        j.cancel();
        all.remove(j);
        changed(j);
    }

    /** Saves the list and tells everyone. */
    void changed(Job j) {
        JSONArray list = new JSONArray();
        FileOutputStream out = null;
        try {
            for (Job x : all) list.put(x.json());
            out = file.startWrite();
            out.write(list.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(out);
        } catch (IOException | JSONException e) {
            if (out != null) file.failWrite(out);
            Log.w("afd", "the list of downloads could not be saved", e);
        }
        moved(j);
    }

    /** Only progress: nothing worth writing down. */
    void moved(Job j) { for (Consumer<Job> l : new ArrayList<>(listeners)) l.accept(j); }

    void listen(Consumer<Job> l) { listeners.add(l); }

    void unlisten(Consumer<Job> l) { listeners.remove(l); }
}
