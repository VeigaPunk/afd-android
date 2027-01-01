package dev.veigapunk.afd;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The few building blocks the screen is made of. */
final class Ui {
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Context context;

    Ui(Context context) { this.context = context; }

    int dp(float n) { return Math.round(n * context.getResources().getDisplayMetrics().density); }

    int color(int id) { return context.getColor(id); }

    LinearLayout column() {
        LinearLayout v = new LinearLayout(context);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    LinearLayout row() {
        LinearLayout v = new LinearLayout(context);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    TextView text(CharSequence s, float sp, int color) {
        TextView v = new TextView(context);
        v.setText(s);
        v.setTextSize(sp);
        v.setTextColor(color(color));
        return v;
    }

    TextView title(CharSequence s, float sp) {
        TextView v = text(s, sp, R.color.ink);
        v.setTypeface(MEDIUM);
        return v;
    }

    /** The one main action of the screen. */
    TextView primary(String label, Runnable action) {
        TextView v = title(label, 16);
        v.setTextColor(color(R.color.on_key));
        v.setGravity(Gravity.CENTER);
        v.setMinHeight(dp(52));
        v.setPadding(dp(20), dp(8), dp(20), dp(8));
        v.setBackground(ripple(shape(R.color.key, 0, 14), 14));
        v.setOnClickListener(x -> action.run());
        button(v);
        return v;
    }

    ImageButton icon(int drawable, String label, View.OnClickListener action) {
        ImageButton v = new ImageButton(context);
        v.setImageResource(drawable);
        v.setContentDescription(label);
        v.setBackground(ripple(null, 24));
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        v.setOnClickListener(action);
        return v;
    }

    /** Makes screen readers call a text a button. */
    void button(View v) {
        v.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Button");
            }
        });
    }

    GradientDrawable shape(int fill, int stroke, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color(fill));
        d.setCornerRadius(dp(radius));
        if (stroke != 0) d.setStroke(dp(1), color(stroke));
        return d;
    }

    Drawable ripple(Drawable content, float radius) {
        return new RippleDrawable(ColorStateList.valueOf(color(R.color.quiet) & 0x33FFFFFF), content, shape(R.color.panel, 0, radius));
    }

    static LinearLayout.LayoutParams fill() { return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1); }

    static LinearLayout.LayoutParams wide() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }
}
