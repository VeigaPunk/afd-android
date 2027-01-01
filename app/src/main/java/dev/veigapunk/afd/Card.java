package dev.veigapunk.afd;

import android.graphics.Bitmap;
import android.text.TextUtils;
import android.util.Size;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.IOException;

/** One download in the list. */
final class Card {
    final LinearLayout view;
    private final MainActivity app;
    private final Job job;
    private final ImageView picture;
    private final TextView title, detail;
    private final ProgressBar bar;
    private final ImageButton button;
    private Job.State shown;

    Card(MainActivity app, Job job) {
        this.app = app;
        this.job = job;
        Ui ui = app.ui;
        view = ui.column();
        view.setBackground(ui.ripple(ui.shape(R.color.panel, 0, 16), 16));
        view.setPadding(ui.dp(12), ui.dp(12), ui.dp(4), ui.dp(12));

        LinearLayout row = ui.row();
        picture = new ImageView(app);
        picture.setBackground(ui.shape(R.color.paper, 0, 10));
        picture.setClipToOutline(true);
        placeholder();
        row.addView(picture, new LinearLayout.LayoutParams(ui.dp(72), ui.dp(72)));

        LinearLayout words = ui.column();
        words.setPadding(ui.dp(14), 0, ui.dp(4), 0);
        title = ui.title("", 16);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(title);
        detail = ui.text("", 14, R.color.quiet);
        detail.setPadding(0, ui.dp(3), 0, 0);
        words.addView(detail);
        row.addView(words, Ui.fill());
        button = ui.icon(R.drawable.close, "", v -> act());
        row.addView(button);
        view.addView(row);

        bar = new ProgressBar(app, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, ui.dp(16));
        p.setMargins(0, ui.dp(6), ui.dp(8), -ui.dp(6));
        view.addView(bar, p);
        update();
    }

    void update() {
        title.setText(job.heading());
        String site = Links.site(job.link);
        detail.setText(job.state == Job.State.DONE ? site + " · " + job.detail : job.detail);
        if (job.active()) {
            bar.setIndeterminate(job.percent < 0);
            if (job.percent >= 0) bar.setProgress(job.percent, true);
        }
        if (shown == job.state) return;
        shown = job.state;
        bar.setVisibility(job.active() ? View.VISIBLE : View.GONE);
        detail.setTextColor(app.getColor(job.state == Job.State.FAILED ? R.color.alert : R.color.quiet));
        boolean done = job.state == Job.State.DONE, failed = job.state == Job.State.FAILED;
        button.setImageResource(done || failed ? R.drawable.more : R.drawable.close);
        button.setContentDescription(done || failed ? "More" : "Cancel");
        if (done || failed) view.setOnClickListener(v -> { if (done) app.open(job); else app.retry(job); });
        else view.setClickable(false);
        app.ui.button(view);
        if (done) load();
    }

    private void act() {
        if (job.active()) app.jobs.remove(job);
        else app.menu(job, button);
    }

    private void placeholder() {
        picture.setScaleType(ImageView.ScaleType.CENTER);
        picture.setImageResource(job.quality.equals("audio") ? R.drawable.sound : R.drawable.film);
        picture.setImageAlpha(110);
    }

    private void load() {
        Job.Saved first = job.files.get(0);
        if (!first.type().startsWith("video/")) return;
        int side = app.ui.dp(144);
        app.pictures.execute(() -> {
            try {
                Bitmap b = app.getContentResolver().loadThumbnail(first.uri(), new Size(side, side), null);
                app.runOnUiThread(() -> {
                    picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    picture.setImageAlpha(255);
                    picture.setImageBitmap(b);
                });
            } catch (IOException | SecurityException e) {
                // deleted, or nothing to show: the placeholder stays
            }
        });
    }
}
