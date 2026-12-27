package com.yukesh.multispace;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.net.Uri;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.system.DaemonService;
import top.niunaijun.blackbox.entity.pm.InstallResult;

/** The list of copies, the "Add copy" button and every error message. */
public class MainActivity extends Activity {

    /** Longest wait for the engine before telling the user it is stuck. */
    private static final int TIMEOUT_SECONDS = 90;

    private static final class Copy {
        final String pkg;
        final int userId;
        final String name;

        Copy(String pkg, int userId, String name) {
            this.pkg = pkg;
            this.userId = userId;
            this.name = name;
        }

        String key() {
            return pkg + "|" + userId;
        }
    }

    private static final class Target {
        final String pkg;
        final String label;
        final Drawable icon;
        final boolean split;

        Target(String pkg, String label, Drawable icon, boolean split) {
            this.pkg = pkg;
            this.label = label;
            this.icon = icon;
            this.split = split;
        }
    }

    private interface Job {
        /** Runs off the UI thread. Returns null on success, else the reason. */
        String run() throws Throwable;
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Copy> copies = new ArrayList<>();
    private final BaseAdapter adapter = new BaseAdapter() {
        @Override public int getCount() { return copies.size(); }
        @Override public Object getItem(int i) { return copies.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int i, View old, ViewGroup parent) {
            Ui.Row row = old != null ? (Ui.Row) old : new Ui.Row(MainActivity.this, true);
            Copy copy = copies.get(i);
            row.show(iconOf(copy.pkg), copy.name, "Tap to open. Hold for options.");
            return row;
        }
    };
    private SharedPreferences prefs;
    private View empty;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("copies", MODE_PRIVATE);
        getWindow().setStatusBarColor(Ui.BRAND);
        Report.step("Screen opened");

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Ui.BRAND);
        header.setPadding(dp(20), dp(16), dp(12), dp(16));
        header.addView(Ui.text(this, "Multi Space", 22, 0xFFFFFFFF, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        TextView report = Ui.text(this, "Report", 14, 0xFFFFFFFF, true);
        report.setPadding(dp(12), dp(8), dp(12), dp(8));
        report.setBackground(Ui.rounded(this, 0x33FFFFFF, 20));
        report.setOnClickListener(v -> showReport());
        header.addView(report);

        ListView list = new ListView(this);
        list.setAdapter(adapter);
        list.setDivider(new ColorDrawable(0));
        list.setDividerHeight(dp(10));
        list.setPadding(dp(16), dp(16), dp(16), dp(96));
        list.setClipToPadding(false);
        list.setSelector(new ColorDrawable(0));
        list.setOnItemClickListener((p, v, i, id) -> launch(copies.get(i)));
        list.setOnItemLongClickListener((p, v, i, id) -> {
            manage(copies.get(i));
            return true;
        });

        TextView hint = Ui.text(this, "No copies yet.\nTap “Add copy” to make one.", 16, Ui.MUTED, false);
        hint.setGravity(Gravity.CENTER);
        empty = hint;

        TextView add = Ui.text(this, "+  Add copy", 16, 0xFFFFFFFF, true);
        add.setGravity(Gravity.CENTER);
        add.setBackground(Ui.rounded(this, Ui.BRAND, 28));
        add.setElevation(dp(6));
        add.setOnClickListener(v -> pickApp());

        FrameLayout body = new FrameLayout(this);
        body.addView(list, new FrameLayout.LayoutParams(-1, -1));
        body.addView(hint, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams bottom = new FrameLayout.LayoutParams(-1, dp(56), Gravity.BOTTOM);
        bottom.setMargins(dp(20), 0, dp(20), dp(20));
        body.addView(add, bottom);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BACKGROUND);
        root.setFitsSystemWindows(true);
        root.addView(header);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        reload();
        openShortcut(getIntent());
        offerFreezeReport();
        requestCopyPermissions();
    }

    /** Copies can only use what Multi Space itself has been allowed to use. */
    private void requestCopyPermissions() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return;
        List<String> missing = new ArrayList<>();
        for (String name : new String[]{Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.CAMERA,
                Manifest.permission.RECORD_AUDIO}) {
            if (checkSelfPermission(name) != PackageManager.PERMISSION_GRANTED) missing.add(name);
        }
        if (missing.isEmpty()) {
            nextSetupStep();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Allow access for your copies")
                .setMessage("Photos and files are needed for uploads, camera and microphone for recording.")
                .setCancelable(false)
                .setPositiveButton("Continue", (d, w) ->
                        requestPermissions(missing.toArray(new String[0]), 1))
                .setNegativeButton("Not now", null)
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        for (int result : results) {
            if (result != PackageManager.PERMISSION_GRANTED) {
                new AlertDialog.Builder(this)
                        .setMessage("Some access is still off. Turn it on under Permissions.")
                        .setPositiveButton("Open settings", (d, w) -> openAppSettings())
                        .setNegativeButton("Not now", null)
                        .show();
                return;
            }
        }
        nextSetupStep();
    }

    private void nextSetupStep() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()
                && !prefsUi().getBoolean("askedAllFiles", false)) {
            prefsUi().edit().putBoolean("askedAllFiles", true).apply();
            new AlertDialog.Builder(this)
                    .setTitle("All files access")
                    .setMessage("This lets copies use your normal gallery and files.")
                    .setPositiveButton("Open settings", (d, w) -> startActivity(new Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:" + getPackageName()))))
                    .setNegativeButton("Skip", null)
                    .show();
        } else if (!prefsUi().getBoolean("askedBattery", false)) {
            prefsUi().edit().putBoolean("askedBattery", true).apply();
            new AlertDialog.Builder(this)
                    .setTitle("Keep copies running")
                    .setMessage("Set Battery saver to “No restrictions”. On Xiaomi, also turn on Autostart.")
                    .setPositiveButton("Open settings", (d, w) -> openAppSettings())
                    .setNegativeButton("Skip", null)
                    .show();
        }
    }

    private void openAppSettings() {
        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName())));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        openShortcut(intent);
    }

    /** A Home screen icon opens its copy. Only copies in our own list are accepted. */
    private void openShortcut(Intent intent) {
        String key = intent.getStringExtra("copy");
        if (key == null) return;
        intent.removeExtra("copy");
        for (Copy copy : copies) {
            if (copy.key().equals(key)) {
                launch(copy);
                return;
            }
        }
        Toast.makeText(this, "That copy no longer exists", Toast.LENGTH_LONG).show();
    }

    private void offerFreezeReport() {
        long frozen = new File(getFilesDir(), Watchdog.FILE).lastModified();
        if (frozen <= prefsUi().getLong("freezeSeen", 0)) return;
        prefsUi().edit().putLong("freezeSeen", frozen).apply();
        new AlertDialog.Builder(this)
                .setTitle("Multi Space froze earlier")
                .setMessage("Share the report so the cause can be found. Check it for private details first.")
                .setPositiveButton("Share report", (d, w) -> showReport())
                .setNegativeButton("Not now", null)
                .show();
    }

    private SharedPreferences prefsUi() {
        return getSharedPreferences("ui", MODE_PRIVATE);
    }

    private void addToHomeScreen(Copy copy) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            Toast.makeText(this, "Needs Android 8 or newer", Toast.LENGTH_LONG).show();
            return;
        }
        ShortcutManager shortcuts = getSystemService(ShortcutManager.class);
        if (!shortcuts.isRequestPinShortcutSupported()) {
            Toast.makeText(this, "Your Home screen does not allow this", Toast.LENGTH_LONG).show();
            return;
        }
        Drawable drawable = iconOf(copy.pkg);
        Bitmap bitmap = Bitmap.createBitmap(dp(48), dp(48), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawable.setBounds(0, 0, bitmap.getWidth(), bitmap.getHeight());
        drawable.draw(canvas);
        Intent open = new Intent(this, MainActivity.class)
                .setAction(Intent.ACTION_VIEW)
                .putExtra("copy", copy.key());
        shortcuts.requestPinShortcut(new ShortcutInfo.Builder(this, copy.key())
                .setShortLabel(copy.name)
                .setIcon(Icon.createWithBitmap(bitmap))
                .setIntent(open)
                .build(), null);
    }

    private int dp(int value) {
        return Ui.dp(this, value);
    }

    private Drawable iconOf(String pkg) {
        try {
            return getPackageManager().getApplicationIcon(pkg);
        } catch (PackageManager.NameNotFoundException e) {
            return getDrawable(android.R.drawable.sym_def_app_icon);
        }
    }

    private void reload() {
        copies.clear();
        for (String key : prefs.getAll().keySet()) {
            String[] parts = key.split("\\|");
            copies.add(new Copy(parts[0], Integer.parseInt(parts[1]), prefs.getString(key, key)));
        }
        Collections.sort(copies, (a, b) -> a.name.compareToIgnoreCase(b.name));
        adapter.notifyDataSetChanged();
        empty.setVisibility(copies.isEmpty() ? View.VISIBLE : View.GONE);
    }

    /** Runs a slow engine call with a progress box, a time limit and a visible error. */
    private void run(String title, Job job, String done) {
        ProgressDialog progress = new ProgressDialog(this);
        progress.setMessage(title);
        progress.setCancelable(false);
        progress.show();
        Report.step("Start: " + title);
        boolean[] finished = {false};

        Runnable tooSlow = () -> {
            if (finished[0] || isDestroyed()) return;
            finished[0] = true;
            progress.dismiss();
            Report.step("Timed out: " + title);
            fail(title, "The engine did not answer in " + TIMEOUT_SECONDS
                    + " seconds. Tap “Share report”, then force stop Multi Space before trying again.");
        };
        handler.postDelayed(tooSlow, TIMEOUT_SECONDS * 1000L);

        new Thread(() -> {
            String error;
            try {
                error = job.run();
            } catch (Throwable t) {
                error = android.util.Log.getStackTraceString(t);
            }
            String reason = error;
            Report.step(reason == null ? "OK: " + title : "Failed: " + title + ": " + reason);
            handler.post(() -> {
                handler.removeCallbacks(tooSlow);
                if (isDestroyed()) return;
                reload();
                if (finished[0]) return;
                finished[0] = true;
                progress.dismiss();
                if (reason != null) fail(title, reason);
                else if (done != null) Toast.makeText(this, done, Toast.LENGTH_SHORT).show();
            });
        }).start();
    }

    private void fail(String title, String reason) {
        new AlertDialog.Builder(this)
                .setTitle("Did not work")
                .setMessage(title + "\n\n" + (reason.length() > 700 ? reason.substring(0, 700) : reason))
                .setPositiveButton("Share report", (d, w) -> showReport())
                .setNegativeButton("Close", null)
                .show();
    }

    private void showReport() {
        Toast.makeText(this, "Preparing report...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String text = Report.build(getApplicationContext());
            handler.post(() -> {
                if (isDestroyed()) return;
                ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                clipboard.setPrimaryClip(ClipData.newPlainText("Multi Space report", text));
                Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, text);
                startActivity(Intent.createChooser(send, "Report copied. Share it"));
            });
        }).start();
    }

    private void pickApp() {
        PackageManager pm = getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<Target> all = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        ProgressDialog loading = ProgressDialog.show(this, null, "Loading apps...");
        new Thread(() -> {
            List<ResolveInfo> found = pm.queryIntentActivities(launcher, 0);
            for (ResolveInfo info : found) {
                ApplicationInfo app = info.activityInfo.applicationInfo;
                if (app.packageName.equals(getPackageName()) || seen.contains(app.packageName)) continue;
                seen.add(app.packageName);
                boolean split = app.splitSourceDirs != null && app.splitSourceDirs.length > 0;
                all.add(new Target(app.packageName, app.loadLabel(pm).toString(), app.loadIcon(pm), split));
            }
            Collections.sort(all, (a, b) -> a.label.compareToIgnoreCase(b.label));
            handler.post(() -> {
                if (isDestroyed()) return;
                loading.dismiss();
                showPicker(all);
            });
        }).start();
    }

    private void showPicker(List<Target> all) {
        List<Target> shown = new ArrayList<>(all);
        BaseAdapter apps = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }

            @Override
            public View getView(int i, View old, ViewGroup parent) {
                Ui.Row row = old != null ? (Ui.Row) old : new Ui.Row(MainActivity.this, false);
                Target t = shown.get(i);
                row.show(t.icon, t.label, t.split ? "Split app, may not work" : "");
                return row;
            }
        };

        EditText search = new EditText(this);
        search.setHint("Search apps");
        search.setSingleLine();
        ListView list = new ListView(this);
        list.setAdapter(apps);
        list.setDivider(new ColorDrawable(0));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(8), dp(8), dp(8), 0);
        content.addView(search);
        content.addView(list);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Choose an app")
                .setView(content)
                .setNegativeButton("Cancel", null)
                .create();
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                String query = s.toString().trim().toLowerCase();
                shown.clear();
                for (Target t : all) {
                    if (t.label.toLowerCase().contains(query)) shown.add(t);
                }
                apps.notifyDataSetChanged();
            }
        });
        list.setOnItemClickListener((p, v, i, id) -> {
            dialog.dismiss();
            addCopy(shown.get(i));
        });
        dialog.show();
    }

    private void addCopy(Target target) {
        run("Creating a copy of " + target.label, () -> {
            Report.step("Package " + target.pkg + ", split=" + target.split);
            if (!BlackBoxCore.get().waitForEngine()) {
                return "The engine service did not start.";
            }
            int userId = 0;
            while (prefs.contains(target.pkg + "|" + userId)
                    || BlackBoxCore.get().isInstalled(target.pkg, userId)) {
                userId++;
                if (userId > 50) return "The engine reports 50 copies already.";
            }
            Report.step("Installing as user " + userId);
            InstallResult result = BlackBoxCore.get().installPackageAsUser(target.pkg, userId);
            if (result == null) return "The engine returned no answer.";
            if (!result.success) return String.valueOf(result.msg);
            if (!BlackBoxCore.get().isInstalled(target.pkg, userId)) {
                return "The engine said it worked, but the copy is not there.";
            }
            prefs.edit().putString(target.pkg + "|" + userId, target.label + " " + (userId + 1)).commit();
            return null;
        }, "Copy ready");
    }

    private void launch(Copy copy) {
        startEngineService();
        run("Opening " + copy.name, () -> BlackBoxCore.get().launchApk(copy.pkg, copy.userId)
                ? null : "The engine could not start this app.", null);
    }

    /** The service stops itself when idle, so start it again while we are on screen. */
    private void startEngineService() {
        try {
            Intent service = new Intent(this, DaemonService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(service);
            else startService(service);
        } catch (Exception e) {
            Report.step("Service did not start: " + e);
        }
    }

    private void manage(Copy copy) {
        String[] actions = {"Rename", "Add to Home screen", "Clear data", "Delete copy"};
        new AlertDialog.Builder(this)
                .setTitle(copy.name)
                .setItems(actions, (d, i) -> {
                    if (i == 0) rename(copy);
                    else if (i == 1) addToHomeScreen(copy);
                    else confirm(copy, i == 3);
                })
                .show();
    }

    private void rename(Copy copy) {
        EditText input = new EditText(this);
        input.setText(copy.name);
        new AlertDialog.Builder(this)
                .setTitle("Rename")
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) return;
                    prefs.edit().putString(copy.key(), name).apply();
                    reload();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirm(Copy copy, boolean delete) {
        new AlertDialog.Builder(this)
                .setTitle((delete ? "Delete " : "Clear ") + copy.name + "?")
                .setMessage("Its login and saved data will be removed.")
                .setPositiveButton("Yes", (d, w) -> run(
                        (delete ? "Deleting " : "Clearing ") + copy.name, () -> {
                            BlackBoxCore.get().stopPackage(copy.pkg, copy.userId);
                            if (delete) {
                                BlackBoxCore.get().uninstallPackageAsUser(copy.pkg, copy.userId);
                                prefs.edit().remove(copy.key()).commit();
                            } else {
                                BlackBoxCore.get().clearPackage(copy.pkg, copy.userId);
                            }
                            return null;
                        }, "Done"))
                .setNegativeButton("Cancel", null)
                .show();
    }
}
