package dev.veigapunk.afd;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** The one screen. A shared link lands here and starts at once. */
public final class MainActivity extends Activity {
    private static final String[][] QUALITIES = {{"1080", "1080p"}, {"720", "720p"}, {"best", "Best"}, {"audio", "Audio"}};

    Ui ui;
    Jobs jobs;
    final ExecutorService pictures = Executors.newSingleThreadExecutor();

    private final Map<Integer, Card> cards = new HashMap<>();
    private final List<TextView> chips = new ArrayList<>();
    private final Consumer<Job> listener = this::changed;
    private SharedPreferences prefs;
    private ScrollView scroll;
    private LinearLayout list;
    private EditText field;
    private TextView go;
    private View empty;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new Ui(this);
        jobs = Jobs.get(this);
        prefs = getSharedPreferences("settings", MODE_PRIVATE);
        build();
        for (Job j : jobs.all) add(j, list.getChildCount());
        empty.setVisibility(jobs.all.isEmpty() ? View.VISIBLE : View.GONE);
        jobs.listen(listener);
        // Not again when Android brings the screen back, or when it is opened from the recent apps
        if (state == null && (getIntent().getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0) receive(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        receive(intent);
    }

    @Override protected void onDestroy() {
        jobs.unlisten(listener);
        pictures.shutdown();
        super.onDestroy();
    }

    // What to download

    private void receive(Intent intent) {
        String action = intent.getAction(), link;
        if (Intent.ACTION_VIEW.equals(action)) {
            link = Links.find(intent.getDataString());
        } else if (Intent.ACTION_SEND.equals(action)) {
            link = Links.find(intent.getCharSequenceExtra(Intent.EXTRA_TEXT));
            if (link == null) link = Links.find(intent.getStringExtra(Intent.EXTRA_SUBJECT));
        } else {
            return;
        }
        if (link == null) toast("There is no link in what was shared");
        else download(link);
    }

    private void download(String link) {
        scroll.smoothScrollTo(0, 0);
        if (jobs.active(link) != null) {
            toast("Already downloading");
            return;
        }
        DownloadService.start(this, jobs.add(link, quality()));
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !prefs.getBoolean("asked", false)) {
            prefs.edit().putBoolean("asked", true).apply();
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 0);
        }
    }

    void retry(Job j) {
        jobs.remove(j);
        download(j.link);
    }

    /** Takes the link from the field, or else from the clipboard. */
    private void go() {
        boolean typed = field.length() > 0;
        CharSequence text = field.getText();
        if (!typed) {
            ClipData clip = getSystemService(ClipboardManager.class).getPrimaryClip();
            text = clip == null || clip.getItemCount() == 0 ? null : clip.getItemAt(0).coerceToText(this);
        }
        String link = Links.find(text);
        if (link == null) {
            toast(typed ? "That is not a link" : "Copy a link first");
            return;
        }
        field.setText("");
        field.clearFocus();
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(field.getWindowToken(), 0);
        download(link);
    }

    private String quality() { return prefs.getString("quality", QUALITIES[0][0]); }

    // What to do with a finished one

    void open(Job j) {
        try {
            startActivity(DownloadService.open(j.files.get(0)));
        } catch (ActivityNotFoundException e) {
            toast("No app on this phone can play this");
        } catch (SecurityException e) {
            toast("The file is no longer there");
        }
    }

    void menu(Job j, View anchor) {
        PopupMenu m = new PopupMenu(this, anchor, Gravity.END);
        boolean done = j.state == Job.State.DONE;
        if (done) item(m, "Share", () -> startActivity(Intent.createChooser(DownloadService.share(j.files), null)));
        item(m, done ? "Download again" : "Try again", () -> { if (done) download(j.link); else retry(j); });
        item(m, "Copy link", () -> getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("link", j.link)));
        item(m, "Remove from list", () -> jobs.remove(j));
        if (done) item(m, j.files.size() == 1 ? "Delete file" : "Delete files", () -> {
            for (Job.Saved f : j.files) {
                try {
                    getContentResolver().delete(f.uri(), null, null);
                } catch (SecurityException e) {
                    toast(f.name() + " belongs to an earlier installation. Delete it in your files app.");
                    return;
                }
            }
            jobs.remove(j);
        });
        m.show();
    }

    private static void item(PopupMenu m, String label, Runnable action) {
        m.getMenu().add(label).setOnMenuItemClickListener(i -> { action.run(); return true; });
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    // The screen

    private void build() {
        int side = ui.dp(20);
        LinearLayout page = ui.column();
        page.setPadding(side, ui.dp(20), side, ui.dp(24));

        LinearLayout head = ui.row();
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.mark);
        head.addView(mark, new LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)));
        TextView name = ui.title("afd", 26);
        name.setPadding(ui.dp(10), 0, 0, 0);
        name.setAccessibilityHeading(true);
        head.addView(name);
        page.addView(head);

        LinearLayout entry = ui.row();
        entry.setPadding(0, ui.dp(22), 0, 0);
        field = new EditText(this);
        field.setHint("Link to a video");
        field.setTextSize(16);
        field.setTextColor(ui.color(R.color.ink));
        field.setHintTextColor(ui.color(R.color.quiet));
        field.setBackground(ui.shape(R.color.panel, R.color.line, 14));
        field.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        field.setMinHeight(ui.dp(52));
        field.setSingleLine();
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        field.setImeOptions(EditorInfo.IME_ACTION_GO);
        field.setOnEditorActionListener((v, id, e) -> { go(); return true; });
        entry.addView(field, Ui.fill());
        go = ui.primary("Paste", this::go);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.setMarginStart(ui.dp(8));
        entry.addView(go, p);
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { go.setText(s.length() == 0 ? "Paste" : "Get"); }
        });
        page.addView(entry);

        LinearLayout row = ui.row();
        row.setPadding(0, ui.dp(8), 0, ui.dp(16));
        for (String[] q : QUALITIES) {
            TextView chip = ui.title(q[1], 14);
            chip.setGravity(Gravity.CENTER);
            chip.setMinHeight(ui.dp(48));
            chip.setTag(q[0]);
            chip.setOnClickListener(v -> {
                prefs.edit().putString("quality", q[0]).apply();
                paintChips();
            });
            ui.button(chip);
            row.addView(chip, Ui.fill());
            chips.add(chip);
        }
        paintChips();
        page.addView(row);

        empty = emptyState();
        page.addView(empty);
        list = ui.column();
        page.addView(list);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFocusableInTouchMode(true); // so that the keyboard does not open by itself
        scroll.addView(page);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            scroll.setOnApplyWindowInsetsListener((v, all) -> {
                Insets in = all.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(in.left, in.top, in.right, in.bottom);
                return WindowInsets.CONSUMED;
            });
        } else {
            scroll.setFitsSystemWindows(true);
        }
        setContentView(scroll);
    }

    private void paintChips() {
        for (TextView c : chips) {
            boolean on = c.getTag().equals(quality());
            c.setSelected(on);
            c.setTextColor(ui.color(on ? R.color.ink : R.color.quiet));
            c.setBackground(ui.ripple(on ? ui.shape(R.color.panel, 0, 14) : null, 14));
        }
    }

    private View emptyState() {
        LinearLayout v = ui.column();
        v.setPadding(ui.dp(2), ui.dp(20), 0, 0);
        v.addView(ui.title("Share a video to afd", 20));
        TextView t = ui.text("In X, your browser or any other app, press Share on the video and pick afd. "
                + "The download starts by itself and lands in your Downloads folder.", 16, R.color.quiet);
        t.setPadding(0, ui.dp(8), 0, 0);
        t.setLineSpacing(ui.dp(3), 1);
        v.addView(t);
        return v;
    }

    private void changed(Job j) {
        Card c = cards.get(j.id);
        if (jobs.find(j.id) == null) {
            if (c != null) list.removeView(c.view);
            cards.remove(j.id);
        } else if (c == null) {
            add(j, 0);
        } else {
            c.update();
        }
        empty.setVisibility(jobs.all.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void add(Job j, int at) {
        Card c = new Card(this, j);
        cards.put(j.id, c);
        LinearLayout.LayoutParams p = Ui.wide();
        p.bottomMargin = ui.dp(10);
        list.addView(c.view, at, p);
    }
}
