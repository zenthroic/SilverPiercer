package app.space;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.util.List;

import top.niunaijun.blackbox.BlackBoxCore;

public class SettingsActivity extends Activity {
    private static final int USER = 0;
    private static final int PICK_ICON = 10;

    private LinearLayout appsBox;
    private CheckBox privacyBox;
    private String pendingIconPkg;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(24));
        scroll.addView(root);

        root.addView(heading("Privacy Mode"));
        privacyBox = new CheckBox(this);
        privacyBox.setText("SilverArticles look + PIN gate");
        privacyBox.setChecked(Store.privacyOn());
        privacyBox.setOnClickListener(v -> togglePrivacy());
        root.addView(privacyBox);
        root.addView(note("App opens as a plain article reader. Tap all 4 screen corners within 7 seconds to reach the PIN screen. A forgotten PIN cannot be recovered."));

        root.addView(heading("App Lock"));
        Button lockPin = new Button(this);
        lockPin.setText(Store.hasLockPin() ? "Change lock PIN" : "Set lock PIN");
        lockPin.setOnClickListener(v -> changeLockPin(lockPin));
        root.addView(lockPin);
        root.addView(note("One PIN for all locked apps. Separate from Privacy Mode."));

        root.addView(heading("Apps"));
        root.addView(note("Tap an app to rename it, change its icon, or lock it."));
        appsBox = new LinearLayout(this);
        appsBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(appsBox);
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Store.privacyOn() && !Gate.isUnlocked()) {
            finish();
            return;
        }
        loadApps();
    }

    private void loadApps() {
        new Thread(() -> {
            List<ApplicationInfo> list;
            try {
                list = BlackBoxCore.get().getInstalledApplications(0, USER);
            } catch (Throwable e) {
                return;
            }
            runOnUiThread(() -> {
                appsBox.removeAllViews();
                for (ApplicationInfo info : list) {
                    TextView row = new TextView(this);
                    String lock = Store.isLocked(info.packageName) ? "   [locked]" : "";
                    row.setText(Look.label(this, info) + lock);
                    row.setTextSize(17);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(0, dp(8), 0, dp(8));
                    android.graphics.drawable.Drawable icon = Look.icon(this, info);
                    icon.setBounds(0, 0, dp(40), dp(40));
                    row.setCompoundDrawables(icon, null, null, null);
                    row.setCompoundDrawablePadding(dp(12));
                    row.setOnClickListener(v -> appMenu(info));
                    appsBox.addView(row);
                }
            });
        }).start();
    }

    // ---- Privacy Mode ----
    private void togglePrivacy() {
        if (Store.privacyOn()) {
            privacyBox.setChecked(true);
            PinDialog.show(this, "Enter PIN to turn off", (pin, d) -> {
                if (Store.checkPrivacyPin(pin)) {
                    Store.setPrivacyPin(null);
                    Aliases.apply(this, false);
                    privacyBox.setChecked(false);
                    d.dismiss();
                } else {
                    d.setTitle("Wrong PIN");
                }
            });
        } else {
            privacyBox.setChecked(false);
            PinDialog.create(this, "Create Privacy PIN", pin -> {
                Store.setPrivacyPin(pin);
                Aliases.apply(this, true);
                Gate.unlock();
                privacyBox.setChecked(true);
                Toast.makeText(this, "Privacy Mode on. A forgotten PIN cannot be recovered.", Toast.LENGTH_LONG).show();
            });
        }
    }

    // ---- App Lock ----
    private void changeLockPin(Button button) {
        Runnable create = () -> PinDialog.create(this, "Create lock PIN", pin -> {
            Store.setLockPin(pin);
            button.setText("Change lock PIN");
        });
        if (!Store.hasLockPin()) {
            create.run();
            return;
        }
        PinDialog.show(this, "Enter current lock PIN", (pin, d) -> {
            if (Store.checkLockPin(pin)) {
                d.dismiss();
                create.run();
            } else {
                d.setTitle("Wrong PIN");
            }
        });
    }

    private void toggleLock(ApplicationInfo info) {
        String pkg = info.packageName;
        if (Store.isLocked(pkg)) {
            PinDialog.show(this, "Enter lock PIN", (pin, d) -> {
                if (Store.checkLockPin(pin)) {
                    Store.setLocked(pkg, false);
                    d.dismiss();
                    loadApps();
                } else {
                    d.setTitle("Wrong PIN");
                }
            });
        } else if (!Store.hasLockPin()) {
            PinDialog.create(this, "Create lock PIN", pin -> {
                Store.setLockPin(pin);
                Store.setLocked(pkg, true);
                loadApps();
            });
        } else {
            Store.setLocked(pkg, true);
            loadApps();
        }
    }

    // ---- Per-app options ----
    private void appMenu(ApplicationInfo info) {
        String pkg = info.packageName;
        String[] items = {"Rename", "Icon from gallery", "Icon from URL", "Reset name and icon",
                Store.isLocked(pkg) ? "Unlock app" : "Lock app"};
        new AlertDialog.Builder(this).setTitle(Look.label(this, info))
                .setItems(items, (d, which) -> {
                    if (which == 0) rename(info);
                    else if (which == 1) pickIcon(pkg);
                    else if (which == 2) iconUrl(pkg);
                    else if (which == 3) { Look.reset(pkg); loadApps(); }
                    else toggleLock(info);
                }).show();
    }

    private void rename(ApplicationInfo info) {
        EditText edit = new EditText(this);
        edit.setSingleLine(true);
        edit.setText(Look.label(this, info));
        new AlertDialog.Builder(this).setTitle("Name").setView(edit)
                .setPositiveButton("Save", (d, w) -> {
                    String name = edit.getText().toString().trim();
                    if (!name.isEmpty()) Store.setNameOverride(info.packageName, name);
                    loadApps();
                }).setNegativeButton("Cancel", null).show();
    }

    private void pickIcon(String pkg) {
        pendingIconPkg = pkg;
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK_ICON);
    }

    private void iconUrl(String pkg) {
        EditText edit = new EditText(this);
        edit.setSingleLine(true);
        edit.setHint("https://...");
        new AlertDialog.Builder(this).setTitle("Icon URL").setView(edit)
                .setPositiveButton("Set", (d, w) -> {
                    String url = edit.getText().toString().trim();
                    new Thread(() -> {
                        boolean ok = Look.saveIconFromUrl(pkg, url);
                        iconResult(ok);
                    }).start();
                }).setNegativeButton("Cancel", null).show();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_ICON || result != RESULT_OK || data == null || pendingIconPkg == null) return;
        Uri uri = data.getData();
        String pkg = pendingIconPkg;
        new Thread(() -> {
            boolean ok;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                ok = Look.saveIcon(pkg, in);
            } catch (Throwable e) {
                ok = false;
            }
            iconResult(ok);
        }).start();
    }

    private void iconResult(boolean ok) {
        runOnUiThread(() -> {
            if (!ok) Toast.makeText(this, "Image is broken, icon not changed", Toast.LENGTH_LONG).show();
            loadApps();
        });
    }

    // ---- small UI helpers ----
    private TextView heading(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(20);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setPadding(0, dp(20), 0, dp(4));
        return t;
    }

    private TextView note(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(13);
        t.setAlpha(0.7f);
        return t;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
