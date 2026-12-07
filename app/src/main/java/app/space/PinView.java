package app.space;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 4-digit PIN keypad. Clears itself after every completed entry. */
final class PinView extends LinearLayout {
    interface Callback { void onPin(String pin); }

    static final int LENGTH = 4;
    private final StringBuilder entered = new StringBuilder();
    private final TextView title;
    private final TextView dots;
    private final Callback callback;

    PinView(Context c, String titleText, Callback callback) {
        super(c);
        this.callback = callback;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        setBackgroundColor(0xFF101114);
        setClickable(true);
        setFocusableInTouchMode(true);

        title = text(c, titleText, 18, Color.WHITE);
        addView(title, new LayoutParams(-2, -2));
        dots = text(c, "", 34, Color.WHITE);
        dots.setPadding(0, dp(16), 0, dp(24));
        addView(dots, new LayoutParams(-2, -2));

        String[][] rows = {{"1", "2", "3"}, {"4", "5", "6"}, {"7", "8", "9"}, {"", "0", "<"}};
        for (String[] row : rows) {
            LinearLayout line = new LinearLayout(c);
            for (String key : row) {
                TextView k = text(c, key.equals("<") ? "\u232B" : key, 26, Color.WHITE);
                if (!key.isEmpty()) {
                    GradientDrawable bg = new GradientDrawable();
                    bg.setColor(0xFF23252B);
                    bg.setCornerRadius(dp(36));
                    k.setBackground(bg);
                    k.setOnClickListener(v -> press(key));
                }
                LayoutParams lp = new LayoutParams(dp(72), dp(72));
                lp.setMargins(dp(8), dp(6), dp(8), dp(6));
                line.addView(k, lp);
            }
            addView(line, new LayoutParams(-2, -2));
        }
        refresh();
    }

    void setTitle(String t) { title.setText(t); }

    void clear() {
        entered.setLength(0);
        refresh();
    }

    private void press(String key) {
        if (key.equals("<")) {
            if (entered.length() > 0) entered.setLength(entered.length() - 1);
        } else if (entered.length() < LENGTH) {
            entered.append(key);
        }
        refresh();
        if (entered.length() == LENGTH) {
            String pin = entered.toString();
            callback.onPin(pin);
            clear();
        }
    }

    private void refresh() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < LENGTH; i++) sb.append(i < entered.length() ? "\u25CF " : "\u25CB ");
        dots.setText(sb.toString().trim());
    }

    private TextView text(Context c, String s, int sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
