package com.yukesh.multispace;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.entity.pm.InstallResult;

/** One screen: list of copies, "Add copy" button, long press to manage a copy. */
public class MainActivity extends Activity {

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

        @Override
        public String toString() {
            return name;
        }
    }

    // Engine calls can be slow, so they run off the UI thread, one at a time.
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<Copy> copies = new ArrayList<>();
    private ArrayAdapter<Copy> adapter;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("copies", MODE_PRIVATE);

        Button add = new Button(this);
        add.setText("+ Add copy");
        add.setOnClickListener(v -> pickApp());

        ListView list = new ListView(this);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, copies);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> launch(copies.get(i)));
        list.setOnItemLongClickListener((p, v, i, id) -> {
            manage(copies.get(i));
            return true;
        });

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.addView(add);
        root.addView(list);
        setContentView(root);

        reload();
        askForFileAccess();
    }

    @Override
    protected void onDestroy() {
        worker.shutdown();
        super.onDestroy();
    }

    private void reload() {
        copies.clear();
        for (String key : prefs.getAll().keySet()) {
            String[] parts = key.split("\\|");
            copies.add(new Copy(parts[0], Integer.parseInt(parts[1]), prefs.getString(key, key)));
        }
        Collections.sort(copies, (a, b) -> a.name.compareToIgnoreCase(b.name));
        adapter.notifyDataSetChanged();
    }

    private void pickApp() {
        PackageManager pm = getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = pm.queryIntentActivities(launcher, 0);
        Collections.sort(apps, new ResolveInfo.DisplayNameComparator(pm));

        List<String> labels = new ArrayList<>();
        List<String> packages = new ArrayList<>();
        for (ResolveInfo info : apps) {
            String pkg = info.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || packages.contains(pkg)) continue;
            packages.add(pkg);
            labels.add(info.loadLabel(pm).toString());
        }

        new AlertDialog.Builder(this)
                .setTitle("Choose an app")
                .setItems(labels.toArray(new String[0]),
                        (d, i) -> addCopy(packages.get(i), labels.get(i)))
                .show();
    }

    private void addCopy(String pkg, String label) {
        toast("Creating copy...");
        worker.execute(() -> {
            // Each copy lives under its own virtual user ID, so its data is separate.
            int userId = 0;
            while (prefs.contains(pkg + "|" + userId)
                    || BlackBoxCore.get().isInstalled(pkg, userId)) {
                userId++;
            }
            InstallResult result = BlackBoxCore.get().installPackageAsUser(pkg, userId);
            if (result.success) {
                prefs.edit().putString(pkg + "|" + userId, label + " " + (userId + 1)).commit();
            }
            runOnUiThread(() -> {
                toast(result.success ? "Copy ready" : "Failed: " + result.msg);
                reload();
            });
        });
    }

    private void launch(Copy copy) {
        worker.execute(() -> {
            boolean started = BlackBoxCore.get().launchApk(copy.pkg, copy.userId);
            if (!started) runOnUiThread(() -> toast("This app could not be started"));
        });
    }

    private void manage(Copy copy) {
        String[] actions = {"Rename", "Clear data", "Delete copy"};
        new AlertDialog.Builder(this)
                .setTitle(copy.name)
                .setItems(actions, (d, i) -> {
                    if (i == 0) rename(copy);
                    else confirm(copy, i == 2);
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
                .setTitle(delete ? "Delete " + copy.name + "?" : "Clear " + copy.name + "?")
                .setMessage("Its login and saved data will be removed.")
                .setPositiveButton("Yes", (d, w) -> worker.execute(() -> {
                    BlackBoxCore.get().stopPackage(copy.pkg, copy.userId);
                    if (delete) {
                        BlackBoxCore.get().uninstallPackageAsUser(copy.pkg, copy.userId);
                        prefs.edit().remove(copy.key()).commit();
                    } else {
                        BlackBoxCore.get().clearPackage(copy.pkg, copy.userId);
                    }
                    runOnUiThread(this::reload);
                }))
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Android 11+: some cloned apps need "All files access" to work properly. */
    private void askForFileAccess() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R
                || Environment.isExternalStorageManager()) return;
        new AlertDialog.Builder(this)
                .setTitle("File access")
                .setMessage("Some copies need access to all files. You can skip this.")
                .setPositiveButton("Open settings", (d, w) -> startActivity(new Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName()))))
                .setNegativeButton("Skip", null)
                .show();
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }
}
