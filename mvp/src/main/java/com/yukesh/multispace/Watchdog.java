package com.yukesh.multispace;

import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileWriter;
import java.util.Date;

/** Notes where the main thread is stuck when it stops answering, in every process. */
final class Watchdog {
    static final String FILE = "freeze.txt";

    static void start(File dir, String process) {
        Handler main = new Handler(Looper.getMainLooper());
        Thread main_ = Looper.getMainLooper().getThread();
        Thread watcher = new Thread(() -> {
            boolean[] answered = {true};
            boolean reported = false;
            while (true) {
                if (answered[0]) {
                    reported = false;
                    answered[0] = false;
                    main.post(() -> answered[0] = true);
                }
                try {
                    Thread.sleep(4000);
                } catch (InterruptedException e) {
                    return;
                }
                if (!answered[0] && !reported) {
                    reported = true;
                    write(new File(dir, FILE), process, main_.getStackTrace());
                }
            }
        }, "freeze-watchdog");
        watcher.setDaemon(true);
        watcher.start();
    }

    private static void write(File file, String process, StackTraceElement[] stack) {
        boolean append = file.length() < 20000;
        try (FileWriter out = new FileWriter(file, append)) {
            out.write("\n" + new Date() + " froze in " + process + "\n");
            for (int i = 0; i < stack.length && i < 30; i++) out.write("  at " + stack[i] + "\n");
        } catch (Exception ignored) {
            // Nothing useful can be done if the note cannot be saved.
        }
    }
}
