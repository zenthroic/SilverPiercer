package app.space;

import android.content.Context;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * Privacy Mode front: a plain offline article reader. Tapping all four screen corners
 * within 7 seconds fires the hidden gate.
 */
final class ArticleView extends FrameLayout {
    private static final long GATE_WINDOW = 7000;

    private final Runnable onGate;
    private final long[] cornerTime = new long[4];
    private final LinearLayout body;
    private final ScrollView scroll;

    ArticleView(Context c, Runnable onGate) {
        super(c);
        this.onGate = onGate;
        setBackgroundColor(0xFFFAF8F3);
        setClickable(true);

        LinearLayout column = new LinearLayout(c);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setFitsSystemWindows(true);

        EditText search = new EditText(c);
        search.setHint("Search articles");
        search.setSingleLine(true);
        search.setTextColor(0xFF222222);
        search.setHintTextColor(0xFF999999);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.setMargins(dp(72), dp(8), dp(72), 0);
        column.addView(search, sp);

        scroll = new ScrollView(c);
        body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(12), dp(20), dp(12));
        scroll.addView(body);
        column.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        Button more = new Button(c);
        more.setText("New article");
        more.setOnClickListener(v -> showGenerated());
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-2, -2);
        mp.gravity = Gravity.CENTER_HORIZONTAL;
        mp.bottomMargin = dp(8);
        column.addView(more, mp);
        addView(column, new LayoutParams(-1, -1));

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void afterTextChanged(Editable e) {
                String q = e.toString().trim();
                if (q.isEmpty()) showGenerated(); else showResults(q);
            }
        });

        for (int i = 0; i < 4; i++) {
            final int corner = i;
            View hot = new View(c);
            hot.setOnClickListener(v -> tapped(corner));
            LayoutParams lp = new LayoutParams(dp(64), dp(64),
                    (i < 2 ? Gravity.TOP : Gravity.BOTTOM) | (i % 2 == 0 ? Gravity.START : Gravity.END));
            addView(hot, lp);
        }
        showGenerated();
    }

    private void tapped(int corner) {
        long now = SystemClock.elapsedRealtime();
        cornerTime[corner] = now;
        for (long t : cornerTime) {
            if (t == 0 || now - t > GATE_WINDOW) return;
        }
        java.util.Arrays.fill(cornerTime, 0);
        onGate.run();
    }

    private void showGenerated() {
        String[] a = Articles.generate(getContext());
        showArticle(a[0], a[1]);
    }

    private void showArticle(String title, String text) {
        body.removeAllViews();
        TextView t = new TextView(getContext());
        t.setText(title);
        t.setTextSize(24);
        t.setTypeface(Typeface.SERIF, Typeface.BOLD);
        t.setTextColor(0xFF1B1B1B);
        body.addView(t);
        TextView b = new TextView(getContext());
        b.setText(text);
        b.setTextSize(17);
        b.setTypeface(Typeface.SERIF);
        b.setLineSpacing(0, 1.25f);
        b.setTextColor(0xFF2B2B2B);
        b.setPadding(0, dp(12), 0, 0);
        body.addView(b);
        scroll.scrollTo(0, 0);
    }

    private void showResults(String query) {
        body.removeAllViews();
        List<Articles.Topic> hits = Articles.search(getContext(), query);
        if (hits.isEmpty()) {
            TextView none = new TextView(getContext());
            none.setText("No articles found");
            none.setTextColor(0xFF666666);
            body.addView(none);
            return;
        }
        for (Articles.Topic topic : hits) {
            TextView row = new TextView(getContext());
            row.setText(topic.title);
            row.setTextSize(18);
            row.setTextColor(0xFF1B1B1B);
            row.setPadding(0, dp(12), 0, dp(12));
            row.setOnClickListener(v -> showArticle(topic.title, topic.full()));
            body.addView(row);
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
