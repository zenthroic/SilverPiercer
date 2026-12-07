package app.space;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.Button;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.entity.pm.InstallResult;

public class MainActivity extends Activity {
    private static final int USER = 0;
    private static final int PICK_APK = 1;
    private static final int SAVE_LOG = 3;

    private FrameLayout frame;
    private ArticleView article;
    private PinView pinOverlay;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<ApplicationInfo> apps = new ArrayList<>();
    private final BaseAdapter adapter = new BaseAdapter() {
        @Override public int getCount() { return apps.size(); }
        @Override public Object getItem(int i) { return apps.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View old, ViewGroup parent) {
            TextView v = old instanceof TextView ? (TextView) old : new TextView(MainActivity.this);
            ApplicationInfo info = apps.get(i);
            android.graphics.drawable.Drawable icon = Look.icon(MainActivity.this, info);
            icon.setBounds(0, 0, dp(52), dp(52));
            v.setCompoundDrawables(null, icon, null, null);
            v.setText(Look.label(MainActivity.this, info));
            v.setGravity(Gravity.CENTER);
            v.setMaxLines(2);
            v.setPadding(dp(4), dp(12), dp(4), dp(12));
            return v;
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);

        TextView gear = new TextView(this);
        gear.setText("\u2699");
        gear.setTextSize(24);
        gear.setGravity(Gravity.CENTER);
        gear.setPadding(dp(16), dp(8), dp(16), dp(8));
        gear.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.END);
        bar.addView(gear);
        root.addView(bar);

        GridView grid = new GridView(this);
        grid.setNumColumns(4);
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((p, v, i, id) -> launch(apps.get(i).packageName));
        grid.setOnItemLongClickListener((p, v, i, id) -> { menu(apps.get(i).packageName); return true; });
        root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));

        Button add = new Button(this);
        add.setText("+ Add");
        add.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setItems(new String[]{"APK / XAPK / APKS file", "Installed app", "Google services (GMS)", "Save logs"}, (d, which) -> {
                    if (which == 0) pickApk();
                    else if (which == 1) pickInstalled();
                    else if (which == 2) addGms();
                    else saveLogs();
                }).show());
        root.addView(add);

        frame = new FrameLayout(this);
        frame.addView(root, new FrameLayout.LayoutParams(-1, -1));
        article = new ArticleView(this, this::showPin);
        frame.addView(article, new FrameLayout.LayoutParams(-1, -1));
        setContentView(frame);
        applyPrivacy();
        askStorage();
    }

    @Override
    protected void onPause() {
        super.onPause();
        // keep the recents snapshot looking like the article reader
        if (Store.privacyOn()) {
            removePin();
            article.setVisibility(View.VISIBLE);
        }
    }

    @Override
    public void onBackPressed() {
        if (pinOverlay != null) {
            removePin();
            return;
        }
        super.onBackPressed();
    }

    private void applyPrivacy() {
        boolean on = Store.privacyOn();
        boolean covered = on && !Gate.isUnlocked();
        article.setVisibility(covered ? View.VISIBLE : View.GONE);
        if (!covered) removePin();
        taskLook(on);
    }

    private void showPin() {
        if (pinOverlay != null) return;
        pinOverlay = new PinView(this, "Enter PIN", pin -> {
            if (Store.checkPrivacyPin(pin)) {
                Gate.unlock();
                applyPrivacy();
                refresh();
            } else {
                removePin(); // wrong PIN: silently back to the article
            }
        });
        frame.addView(pinOverlay, new FrameLayout.LayoutParams(-1, -1));
    }

    private void removePin() {
        if (pinOverlay != null) {
            frame.removeView(pinOverlay);
            pinOverlay = null;
        }
    }

    private void taskLook(boolean articles) {
        android.graphics.Bitmap bitmap = null;
        if (articles) {
            android.graphics.drawable.Drawable d = getResources().getDrawable(R.drawable.icon_articles, null);
            bitmap = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, 96, 96);
            d.draw(new android.graphics.Canvas(bitmap));
        }
        setTaskDescription(new android.app.ActivityManager.TaskDescription(
                articles ? "SilverArticles" : (String) null, bitmap));
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyPrivacy();
        background(() -> {
            boolean ok = Guard.run(this);
            if (!ok) {
                runOnUiThread(() -> {
                    startActivity(new Intent(this, ComponentMissingActivity.class));
                    finish();
                });
                return;
            }
            refresh();
        });
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void askStorage() {
        if (Build.VERSION.SDK_INT >= 30) {
            if (!Environment.isExternalStorageManager()) {
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            }
        } else if (Build.VERSION.SDK_INT >= 23) {
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 2);
        }
    }

    private void toast(String text) {
        runOnUiThread(() -> Toast.makeText(this, text, Toast.LENGTH_LONG).show());
    }

    private interface Job { void run() throws Exception; }

    private void background(Job job) {
        worker.execute(() -> {
            try {
                job.run();
            } catch (Throwable e) {
                toast("Failed: " + e.getMessage());
            }
        });
    }

    private void refresh() {
        background(() -> {
            List<ApplicationInfo> list = BlackBoxCore.get().getInstalledApplications(0, USER);
            runOnUiThread(() -> {
                apps.clear();
                apps.addAll(list);
                adapter.notifyDataSetChanged();
            });
        });
    }

    private void launch(String pkg) {
        if (Store.isLocked(pkg)) {
            PinDialog.show(this, "Enter PIN", (pin, d) -> {
                if (Store.checkLockPin(pin)) {
                    d.dismiss();
                    Store.grantAuth(pkg);
                    start(pkg);
                } else {
                    d.setTitle("Wrong PIN");
                }
            });
        } else {
            start(pkg);
        }
    }

    private void start(String pkg) {
        background(() -> {
            if (!BlackBoxCore.get().launchApk(pkg, USER)) toast("Could not launch");
        });
    }

    private void menu(String pkg) {
        new AlertDialog.Builder(this).setTitle(pkg)
                .setItems(new String[]{"Force stop", "Clear data", "Uninstall"}, (d, which) -> {
                    if (which == 0) background(() -> BlackBoxCore.get().stopPackage(pkg, USER));
                    else confirm(which == 1 ? "Clear all data?" : "Uninstall and delete data?", () -> {
                        if (which == 1) BlackBoxCore.get().clearPackage(pkg, USER);
                        else BlackBoxCore.get().uninstallPackageAsUser(pkg, USER);
                        refresh();
                    });
                }).show();
    }

    private void confirm(String message, Job job) {
        new AlertDialog.Builder(this).setMessage(message)
                .setPositiveButton("Yes", (d, w) -> background(job))
                .setNegativeButton("No", null).show();
    }

    private void pickApk() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*");
        startActivityForResult(intent, PICK_APK);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (request == SAVE_LOG) writeLogs(uri);
        if (request != PICK_APK) return;
        toast("Installing...");
        background(() -> {
            File file = File.createTempFile("import", ".bin", getCacheDir());
            try {
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    Bundles.copy(in, file);
                }
                Bundles.installFile(this, file);
                toast("Installed");
                refresh();
            } finally {
                file.delete();
            }
        });
    }

    private void pickInstalled() {
        background(() -> {
            PackageManager pm = getPackageManager();
            List<ApplicationInfo> list = new ArrayList<>();
            for (ApplicationInfo info : pm.getInstalledApplications(0)) {
                if (pm.getLaunchIntentForPackage(info.packageName) != null
                        && !info.packageName.equals(getPackageName())) list.add(info);
            }
            Collections.sort(list, new ApplicationInfo.DisplayNameComparator(pm));
            String[] names = new String[list.size()];
            for (int i = 0; i < names.length; i++) names[i] = list.get(i).loadLabel(pm).toString();
            runOnUiThread(() -> new AlertDialog.Builder(this)
                    .setItems(names, (d, i) -> cloneApp(list.get(i))).show());
        });
    }

    /** Installs from copies of the APKs, so the clone survives removal of the original. */
    private void cloneApp(ApplicationInfo info) {
        toast("Installing...");
        background(() -> {
            List<File> splits = new ArrayList<>();
            if (info.splitSourceDirs != null) {
                for (String path : info.splitSourceDirs) splits.add(new File(path));
            }
            Bundles.install(this, new File(info.sourceDir), splits, new ArrayList<>());
            toast("Installed");
            refresh();
        });
    }

    private void saveLogs() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, "space-log.txt");
        startActivityForResult(intent, SAVE_LOG);
    }

    /** Virtual apps run under our UID, so their log lines are readable here. Stays on the device. */
    private void writeLogs(Uri uri) {
        background(() -> {
            Process process = new ProcessBuilder("logcat", "-d", "-v", "threadtime",
                    "-b", "main,system,crash", "-t", "20000").redirectErrorStream(true).start();
            try (InputStream in = process.getInputStream();
                 java.io.OutputStream out = getContentResolver().openOutputStream(uri)) {
                out.write(("Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + "), "
                        + Build.MODEL + ", " + Build.CPU_ABI + "\n").getBytes("UTF-8"));
                byte[] buffer = new byte[65536];
                for (int n; (n = in.read(buffer)) != -1; ) out.write(buffer, 0, n);
            } finally {
                process.destroy();
            }
            toast("Logs saved");
        });
    }

    private void addGms() {
        background(() -> {
            BlackBoxCore core = BlackBoxCore.get();
            if (!core.isSupportGms()) {
                toast("No Google services on this device");
                return;
            }
            InstallResult result = core.installGms(USER);
            toast(result.success ? "GMS added" : "Failed: " + result.msg);
            refresh();
        });
    }
}
