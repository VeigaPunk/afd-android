package dev.veigapunk.afd;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** One shared link and what became of it. Changed on the main thread only, except for cancelled and process. */
final class Job {
    enum State { WAITING, RUNNING, DONE, FAILED }

    /** A file in Downloads. */
    record Saved(Uri uri, String name, String type, long size) { }

    final int id;
    final String link, quality;
    State state = State.WAITING;
    String title = "", detail = "Waiting";
    int percent = -1;
    List<Saved> files = new ArrayList<>();

    volatile boolean cancelled;
    volatile Process process;
    long heardAt; // worker only

    Job(int id, String link, String quality) {
        this.id = id;
        this.link = link;
        this.quality = quality;
    }

    boolean active() { return state == State.WAITING || state == State.RUNNING; }

    String heading() { return title.isEmpty() ? link.replaceFirst("^https?://(www\\.)?", "") : title; }

    void cancel() {
        cancelled = true;
        Process p = process;
        if (p != null) p.destroy();
    }

    JSONObject json() throws JSONException {
        JSONArray list = new JSONArray();
        for (Saved f : files) list.put(new JSONObject().put("uri", f.uri.toString()).put("name", f.name).put("type", f.type).put("size", f.size));
        return new JSONObject().put("id", id).put("link", link).put("quality", quality).put("state", state.name())
                .put("title", title).put("detail", detail).put("files", list);
    }

    static Job of(JSONObject o) throws JSONException {
        Job j = new Job(o.getInt("id"), o.getString("link"), o.getString("quality"));
        j.state = State.valueOf(o.getString("state"));
        j.title = o.getString("title");
        j.detail = o.getString("detail");
        JSONArray list = o.getJSONArray("files");
        for (int i = 0; i < list.length(); i++) {
            JSONObject f = list.getJSONObject(i);
            j.files.add(new Saved(Uri.parse(f.getString("uri")), f.getString("name"), f.getString("type"), f.getLong("size")));
        }
        if (j.active()) { // the app was closed in the middle
            j.state = State.FAILED;
            j.detail = "Interrupted. Try again.";
        }
        return j;
    }
}
