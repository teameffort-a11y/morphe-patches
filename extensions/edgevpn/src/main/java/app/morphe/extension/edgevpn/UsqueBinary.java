package app.morphe.extension.edgevpn;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * The libusque.so the patch put into Edge, checked before every use, and what it can do.
 *
 * The patch copies the pinned binary into lib/arm64-v8a and rewrites [pinnedSha256] to return
 * its SHA-256, so a binary swapped on disk (a broken install or tampering) is refused. Android
 * only lets an app execute files from its native library directory (W^X since API 29), which is
 * why the binary ships as a "lib" and Edge is installed with extractNativeLibs=true.
 */
public final class UsqueBinary {
    public static final String NAME = "libusque.so";
    private static final long HELP_TIMEOUT_MS = 5_000L;

    private static volatile String hashedId;
    private static volatile String hashedValue;
    private static final Map<String, UsqueFlags> FLAG_CACHE = new ConcurrentHashMap<>();

    private UsqueBinary() {
    }

    /** Replaced by the patch with the SHA-256 of the bundled libusque.so. Empty = no pin. */
    public static String pinnedSha256() {
        return "";
    }

    public static File file(Context ctx) {
        return new File(ctx.getApplicationInfo().nativeLibraryDir, NAME);
    }

    public enum Status { OK, MISSING, NOT_EXECUTABLE, MISMATCH }

    public static final class Check {
        public final Status status;
        public final File file;
        public final String actual;

        Check(Status status, File file, String actual) {
            this.status = status;
            this.file = file;
            this.actual = actual;
        }

        public String reason() {
            switch (status) {
                case OK:
                    return "";
                case MISSING:
                    return NAME + " is missing (needs an arm64 device and an Edge patched with extractNativeLibs)";
                case NOT_EXECUTABLE:
                    return NAME + " is not executable, reinstall the patched Edge";
                default:
                    return NAME + " does not match the pinned build (sha256 " + shortHash(actual)
                            + ", expected " + shortHash(pinnedSha256()) + "), reinstall the patched Edge";
            }
        }

        public String describe() {
            return "path=" + file.getAbsolutePath() + " size=" + file.length() + " status=" + status
                    + (actual != null ? " sha256=" + shortHash(actual) : "");
        }
    }

    private static String shortHash(String h) {
        return h == null ? "?" : h.substring(0, Math.min(12, h.length()));
    }

    public static Check check(Context ctx) {
        File f = file(ctx);
        if (f.isFile() && !f.canExecute()) return new Check(Status.NOT_EXECUTABLE, f, null);
        String actual = f.isFile() ? sha256(f) : null;
        if (actual == null) return new Check(Status.MISSING, f, null);
        String expected = pinnedSha256().toLowerCase(Locale.ROOT);
        if (expected.isEmpty() || expected.equals(actual)) return new Check(Status.OK, f, actual);
        return new Check(Status.MISMATCH, f, actual);
    }

    private static String identity(File f) {
        return f.getAbsolutePath() + "|" + f.length() + "|" + f.lastModified();
    }

    private static String sha256(File f) {
        String id = identity(f);
        if (id.equals(hashedId)) return hashedValue;
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format(Locale.ROOT, "%02x", b));
            hashedValue = sb.toString();
            hashedId = id;
            return hashedValue;
        } catch (Exception e) {
            return null;
        }
    }

    /** The flags `bin subcommand --help` lists, or null when it could not be asked or parsed short. */
    public static UsqueFlags flags(File bin, String subcommand, Collection<String> mustHave) {
        String key = identity(bin) + "|" + subcommand;
        UsqueFlags cached = FLAG_CACHE.get(key);
        if (cached != null) return cached;
        String help = help(bin, subcommand);
        if (help == null) return null;
        UsqueFlags parsed = UsqueFlags.parseHelp(help, mustHave);
        if (parsed != null) FLAG_CACHE.put(key, parsed);
        return parsed;
    }

    private static String help(File bin, String subcommand) {
        try {
            ProcessBuilder pb = new ProcessBuilder(bin.getAbsolutePath(), subcommand, "--help").redirectErrorStream(true);
            // Android's seccomp kills Go's vDSO getrandom (SIGSYS); force the syscall path.
            pb.environment().put("GODEBUG", "vgetrandom=off");
            Process proc = pb.start();
            proc.getOutputStream().close();
            if (!proc.waitFor(HELP_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                proc.destroyForcibly();
                return null;
            }
            byte[] out = readAll(proc.getInputStream());
            return proc.exitValue() == 0 ? new String(out, StandardCharsets.UTF_8) : null;
        } catch (Exception e) {
            return null;
        }
    }

    static byte[] readAll(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toByteArray();
    }
}
