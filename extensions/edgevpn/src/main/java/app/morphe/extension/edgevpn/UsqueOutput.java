package app.morphe.extension.edgevpn;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The last lines a libusque.so process printed: a reason to show the user, and whether the
 * binary rejected a flag it does not know. Ported from rethink-app-masque's UsqueOutput.
 */
public final class UsqueOutput {
    private static final int CAPACITY = 40;
    private static final int MAX_REASON_LEN = 160;
    private static final String CLI_ERROR_PREFIX = "Error:";
    private static final List<String> ERROR_MARKERS = Arrays.asList(
            "unknown flag", "error", "failed", "panic", "fatal", "not loaded", "denied", "refused");
    private static final Pattern UNKNOWN_LONG = Pattern.compile("unknown flag: (--?[^\\s=]+)");
    private static final Pattern UNKNOWN_SHORT = Pattern.compile("unknown shorthand flag: '(.)'");
    private static final Pattern USAGE_FLAG_LINE = Pattern.compile("^\\s+-{1,2}[A-Za-z0-9]");

    // Flags newer than the oldest libusque.so the app may meet, and whether each takes a value.
    private static final String[][] NEWER_FLAGS = {
            {"--idle-timeout", "1"}, {"--stall-timeout", "1"}, {"--exit-stall-timeout", "1"},
            {"--connect-timeout", "1"}, {"--probe-addr", "1"}, {"--watch-network", "0"},
            {"--secrets-stdin", "0"}, {"--always-reconnect", "0"}, {"--http2", "0"},
    };

    private final ArrayDeque<String> lines = new ArrayDeque<>();
    private String rejected;
    private String cliError;

    public synchronized void add(String line) {
        if (lines.size() == CAPACITY) lines.removeFirst();
        lines.addLast(line);
        String text = line.trim();
        if (rejected == null) rejected = refusedFlag(text);
        if (cliError == null && text.startsWith(CLI_ERROR_PREFIX)) cliError = text;
    }

    public synchronized void clear() {
        lines.clear();
        rejected = null;
        cliError = null;
    }

    public synchronized String rejectedFlag() {
        return rejected;
    }

    public synchronized String lastError() {
        String pick = cliError;
        if (pick == null) {
            Iterator<String> it = lines.descendingIterator();
            while (it.hasNext()) {
                String l = it.next();
                if (isErrorLine(l)) {
                    pick = l;
                    break;
                }
            }
        }
        if (pick == null) return "";
        pick = pick.trim();
        return pick.length() > MAX_REASON_LEN ? pick.substring(0, MAX_REASON_LEN) : pick;
    }

    private static String refusedFlag(String text) {
        Matcher l = UNKNOWN_LONG.matcher(text);
        if (l.find()) return l.group(1);
        Matcher s = UNKNOWN_SHORT.matcher(text);
        if (s.find()) return "-" + s.group(1);
        return null;
    }

    private static boolean isErrorLine(String line) {
        if (USAGE_FLAG_LINE.matcher(line).find()) return false;
        String lower = line.toLowerCase(Locale.ROOT);
        for (String m : ERROR_MARKERS) if (lower.contains(m)) return true;
        return false;
    }

    /** [args] without the flags [names] ("--x" or "-x"), each with its value. */
    public static List<String> without(List<String> args, Collection<String> names) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < args.size(); i++) {
            String arg = args.get(i);
            String bare = arg.contains("=") ? arg.substring(0, arg.indexOf('=')) : arg;
            if (UsqueFlags.isFlag(arg) && names.contains(bare)) {
                if (!arg.contains("=") && i + 1 < args.size() && !UsqueFlags.isFlag(args.get(i + 1))) i++;
            } else {
                out.add(arg);
            }
        }
        return out;
    }

    /** [args] without the flags an older libusque.so does not know. */
    public static List<String> withoutNewerFlags(List<String> args) {
        List<String> out = new ArrayList<>();
        boolean skipValue = false;
        for (String arg : args) {
            if (skipValue) {
                skipValue = false;
                continue;
            }
            String bare = arg.contains("=") ? arg.substring(0, arg.indexOf('=')) : arg;
            String takes = null;
            for (String[] f : NEWER_FLAGS) if (f[0].equals(bare)) takes = f[1];
            if (takes == null) {
                out.add(arg);
            } else if ("1".equals(takes) && !arg.contains("=")) {
                skipValue = true;
            }
        }
        return out;
    }
}
