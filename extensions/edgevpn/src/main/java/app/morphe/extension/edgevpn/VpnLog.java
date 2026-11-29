package app.morphe.extension.edgevpn;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The VPN's debug log: logcat plus a capped file the settings screen can show and copy.
 *
 * Never pass keys, tokens or whole configs here (SECURE_CODING K5). usque's own output
 * goes through it line by line; usque does not print its keys.
 */
public final class VpnLog {
    private static final String TAG = "EdgeVpn";
    private static final long MAX_BYTES = 1024L * 1024L;
    private static volatile File file;

    private VpnLog() {
    }

    static void init(Context ctx) {
        if (file == null) file = new File(VpnPaths.dir(ctx), "vpn_debug.txt");
    }

    public static void i(String msg) {
        Log.i(TAG, msg);
        append("I", msg);
    }

    public static void w(String msg) {
        Log.w(TAG, msg);
        append("W", msg);
    }

    public static void e(String msg, Throwable t) {
        Log.e(TAG, msg, t);
        append("E", t == null ? msg : msg + ": " + t.getClass().getSimpleName() + " " + t.getMessage());
    }

    private static synchronized void append(String level, String msg) {
        File f = file;
        if (f == null) return;
        try {
            if (f.length() > MAX_BYTES) {
                byte[] all = Files.readAllBytes(f.toPath());
                byte[] half = new byte[all.length / 2];
                System.arraycopy(all, all.length - half.length, half, 0, half.length);
                Files.write(f.toPath(), half);
            }
            try (FileOutputStream out = new FileOutputStream(f, true)) {
                String line = System.currentTimeMillis() + " " + level + " " + msg + "\n";
                out.write(line.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
            // Logging must never break the tunnel.
        }
    }

    public static synchronized String read() {
        File f = file;
        if (f == null || !f.exists()) return "(no log yet)";
        try {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "(cannot read log: " + e.getMessage() + ")";
        }
    }

    public static synchronized void clear() {
        File f = file;
        if (f != null) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }
}
