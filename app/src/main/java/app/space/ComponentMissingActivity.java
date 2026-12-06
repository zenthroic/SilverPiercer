package app.space;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Dead-end screen: shown when the companion app is missing. Nothing else is reachable from here. */
public class ComponentMissingActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setFitsSystemWindows(true);

        TextView text = new TextView(this);
        text.setText("Component Not Installed");
        text.setTextSize(20);
        text.setGravity(Gravity.CENTER);
        root.addView(text);

        Button back = new Button(this);
        back.setText("Back");
        back.setOnClickListener(v -> close());
        root.addView(back);
        setContentView(root);
    }

    @Override
    public void onBackPressed() {
        close();
    }

    private void close() {
        finishAndRemoveTask();
    }
}
