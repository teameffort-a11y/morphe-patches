package app.morphe.extension.edgevpn;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.provider.MediaStore;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Two safety nets for the browser process.
 *
 * Crash record: the first uncaught exception of a process is written to
 * filesDir/edge_vpn/last_crash.txt (then the previous handler runs as usual), so the
 * settings screen can show and copy it even when the browser itself will not start.
 *
 * Safe mode: every browser start counts as an attempt until it has run for
 * [HEALTHY_AFTER_MS]. After [MAX_FAILED_STARTS] starts in a row that crashed before
 * that, the next start runs without the VPN routing and without the in-browser button,
 * so a crash loop caused by either clears itself. The settings screen says so.
 */
final class CrashGuard {
    private static final String TAG = "EdgeVpn";
    private static final String PREFS = "edge_vpn_guard";
    private static final String K_FAILED_STARTS = "failed_starts";
    static final int MAX_FAILED_STARTS = 2;
    private static final long HEALTHY_AFTER_MS = 20_000L;
    private static final String CRASH_FILE = "last_crash.txt";

    private static volatile boolean safeMode;
    private static volatile boolean recorderInstalled;

    private CrashGuard() {
    }

    /**
     * Any process that may write files (not the sandboxed renderers), from attachBaseContext:
     * records its first uncaught exception.
     */
    static void installRecorder(Context base, String process) {
        if (recorderInstalled) return;
        recorderInstalled = true;
        final Context ctx = base;
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                String report = report(process, thread, error);
                byte[] bytes = report.getBytes(StandardCharsets.UTF_8);
                try (FileOutputStream out = new FileOutputStream(new File(VpnPaths.dir(ctx), CRASH_FILE))) {
                    out.write(bytes);
                }
                exportToDownloads(ctx, bytes);
            } catch (Throwable ignored) {
                // Never let the recorder hide the real crash.
            }
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }

    private static String report(String process, Thread thread, Throwable error) {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        pw.println(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())
                + "  process " + process + "  thread " + thread.getName());
        pw.println("Android " + android.os.Build.VERSION.RELEASE + " (API " + android.os.Build.VERSION.SDK_INT + "), "
                + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL);
        error.printStackTrace(pw);
        pw.flush();
        return sw.toString();
    }

    /** A copy in the public Download folder, readable in any Files app even if the browser never starts. */
    private static void exportToDownloads(Context ctx, byte[] bytes) {
        try {
            ContentResolver cr = ctx.getContentResolver();
            ContentValues v = new ContentValues();
            String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, "vela-browser-crash-" + stamp + ".txt");
            v.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/");
            Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri == null) return;
            try (OutputStream out = cr.openOutputStream(uri)) {
                if (out != null) out.write(bytes);
            }
        } catch (Throwable ignored) {
        }
    }

    /** Main browser process, from attachBaseContext, before anything else of ours runs. */
    static void onBrowserStart(Context base) {
        installRecorder(base, base.getPackageName());
        SharedPreferences p = base.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int failed = p.getInt(K_FAILED_STARTS, 0);
        safeMode = failed >= MAX_FAILED_STARTS;
        // Counts as failed until markHealthyLater() resets it.
        p.edit().putInt(K_FAILED_STARTS, safeMode ? 0 : failed + 1).commit();
        if (safeMode) Log.w(TAG, "safe mode: the last " + failed + " starts crashed early; VPN routing and the button are off for this start");
    }

    /** After the app has been up for a while, this start counts as healthy. */
    static void markHealthyLater(Context ctx) {
        final long started = SystemClock.uptimeMillis();
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try {
                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(K_FAILED_STARTS, 0).apply();
                VpnLog.i("startup: healthy after " + (SystemClock.uptimeMillis() - started) + " ms");
            } catch (Throwable ignored) {
            }
        }, HEALTHY_AFTER_MS);
    }

    static boolean safeMode() {
        return safeMode;
    }

    /** The last recorded crash, or null. */
    static String lastCrash(Context ctx) {
        try {
            File f = new File(VpnPaths.dir(ctx), CRASH_FILE);
            if (!f.isFile()) return null;
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return null;
        }
    }

    static void clearLastCrash(Context ctx) {
        try {
            //noinspection ResultOfMethodCallIgnored
            new File(VpnPaths.dir(ctx), CRASH_FILE).delete();
        } catch (Throwable ignored) {
        }
    }
}
