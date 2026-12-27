package com.yukesh.multispace;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayDeque;
import java.util.Deque;

/** Collects what is needed to find out why something failed. Call off the UI thread. */
final class Report {
    private static final StringBuilder STEPS = new StringBuilder();

    static synchronized void step(String text) {
        STEPS.append(System.currentTimeMillis() % 1000000).append("  ").append(text).append('\n');
    }

    static String build(Context context) {
        StringBuilder out = new StringBuilder("Multi Space 0.5\n")
                .append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(", Android ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n\nSTEPS\n");
        synchronized (Report.class) {
            out.append(STEPS);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            out.append("\nRECENT PROCESS EXITS\n");
            try {
                ActivityManager am = context.getSystemService(ActivityManager.class);
                for (ApplicationExitInfo e : am.getHistoricalProcessExitReasons(null, 0, 5)) {
                    out.append(e.getProcessName()).append(" reason=").append(e.getReason())
                            .append(' ').append(e.getDescription()).append('\n');
                    if (e.getReason() == ApplicationExitInfo.REASON_ANR) {
                        appendMainThread(out, e);
                    }
                }
            } catch (Exception e) {
                out.append(e).append('\n');
            }
        }
        out.append("\nFREEZES\n");
        File freezes = new File(context.getFilesDir(), Watchdog.FILE);
        try (BufferedReader in = new BufferedReader(new FileReader(freezes))) {
            for (String line; (line = in.readLine()) != null && out.length() < 30000; ) {
                out.append(line).append('\n');
            }
        } catch (Exception e) {
            out.append("none recorded\n");
        }
        out.append("\nLOG (newest last)\n");
        Deque<String> lines = new ArrayDeque<>();
        try {
            Process process = Runtime.getRuntime().exec(new String[]{"logcat", "-d", "-t", "1500", "*:W"});
            try (BufferedReader in = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                for (String line; (line = in.readLine()) != null; ) {
                    lines.add(line);
                    if (lines.size() > 300) lines.removeFirst();
                }
            }
        } catch (Exception e) {
            lines.add(e.toString());
        }
        for (String line : lines) out.append(line).append('\n');
        // Keep the start and the newest part, so the text is small enough to share.
        if (out.length() > 60000) out.delete(8000, out.length() - 52000);
        return out.toString();
    }

    private static void appendMainThread(StringBuilder out, ApplicationExitInfo exit) {
        try (InputStream trace = exit.getTraceInputStream()) {
            if (trace == null) return;
            BufferedReader in = new BufferedReader(new InputStreamReader(trace));
            boolean main = false;
            int count = 0;
            for (String line; (line = in.readLine()) != null && count < 60; ) {
                if (line.startsWith("\"main\"")) main = true;
                if (main) {
                    if (line.isEmpty()) return;
                    out.append(line).append('\n');
                    count++;
                }
            }
        } catch (Exception e) {
            out.append(e).append('\n');
        }
    }
}
