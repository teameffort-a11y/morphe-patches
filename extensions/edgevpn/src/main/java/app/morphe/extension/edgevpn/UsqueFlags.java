package app.morphe.extension.edgevpn;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The flags one libusque.so subcommand takes, read from its own `--help`, and the filter that
 * keeps a command line to those flags. A flag the binary does not know makes usque exit with
 * "unknown flag" before its SOCKS port opens; filtered, it is left out and logged instead.
 * Ported from rethink-app-masque's UsqueFlags. Pure Java (no Android types).
 */
public final class UsqueFlags {
    // pflag layout: "  -b, --bind string      usage" / "      --doh            usage".
    private static final Pattern FLAG_LINE =
            Pattern.compile("^\\s+(?:-([A-Za-z0-9]), )?--([A-Za-z0-9][A-Za-z0-9-]*)(?: ([A-Za-z0-9]+))?(?:\\s{2,}|$)");

    private final Map<String, Boolean> takesValue;
    private final Map<Character, String> shorthands;

    private UsqueFlags(Map<String, Boolean> takesValue, Map<Character, String> shorthands) {
        this.takesValue = takesValue;
        this.shorthands = shorthands;
    }

    public boolean contains(String longName) {
        return takesValue.containsKey(longName);
    }

    /** "-" alone is a value (keys on stdin), not a flag. */
    public static boolean isFlag(String token) {
        return token.length() > 1 && token.startsWith("-");
    }

    /** Null unless every flag in [mustHave] was found (a short parse must never drop real flags). */
    public static UsqueFlags parseHelp(String help, Collection<String> mustHave) {
        Map<String, Boolean> takes = new LinkedHashMap<>();
        Map<Character, String> shorts = new HashMap<>();
        for (String line : help.split("\n")) {
            Matcher m = FLAG_LINE.matcher(line);
            if (!m.find()) continue;
            String shortName = m.group(1);
            String longName = m.group(2);
            String type = m.group(3);
            takes.put(longName, type != null && !type.isEmpty());
            if (shortName != null && !shortName.isEmpty()) shorts.put(shortName.charAt(0), longName);
        }
        if (!takes.keySet().containsAll(mustHave)) return null;
        return new UsqueFlags(takes, shorts);
    }

    public static final class Filtered {
        public final List<String> kept;
        public final List<String> dropped;

        Filtered(List<String> kept, List<String> dropped) {
            this.kept = kept;
            this.dropped = dropped;
        }
    }

    /** [args] without the flags this binary does not take (each with its value). */
    public Filtered supportedOnly(List<String> args) {
        List<String> kept = new ArrayList<>(args.size());
        List<String> dropped = new ArrayList<>();
        for (int i = 0; i < args.size(); i++) {
            String arg = args.get(i);
            String lng = longName(arg);
            boolean attached = arg.contains("=") || isAttachedShorthand(arg);
            if (!isFlag(arg)) {
                kept.add(arg);
            } else if (lng != null && takesValue.containsKey(lng)) {
                kept.add(arg);
                // A known value-taking flag owns the next token whatever it looks like ("-c -").
                if (takesValue.get(lng) && !attached && i + 1 < args.size()) kept.add(args.get(++i));
            } else {
                dropped.add(arg);
                if (!attached && i + 1 < args.size() && !isFlag(args.get(i + 1))) dropped.add(args.get(++i));
            }
        }
        return new Filtered(kept, dropped);
    }

    private String longName(String arg) {
        if (arg.startsWith("--")) {
            String n = arg.substring(2);
            int eq = n.indexOf('=');
            return eq >= 0 ? n.substring(0, eq) : n;
        }
        if (isFlag(arg)) return shorthands.get(arg.charAt(1));
        return null;
    }

    private static boolean isAttachedShorthand(String arg) {
        return !arg.startsWith("--") && isFlag(arg) && arg.length() > 2;
    }
}
