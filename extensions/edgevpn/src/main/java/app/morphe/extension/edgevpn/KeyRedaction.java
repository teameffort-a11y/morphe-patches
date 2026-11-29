package app.morphe.extension.edgevpn;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Config editors show every field but the secrets: those read [HIDDEN], and saving text that
 * still says [HIDDEN] keeps the stored secret. Ported from rethink-app-masque's KeyRedaction.
 */
public final class KeyRedaction {
    public static final String HIDDEN = "(hidden)";

    private static final List<String> JSON_SECRETS = Arrays.asList("private_key", "access_token");
    private static final List<String> WG_SECRETS = Arrays.asList("PrivateKey", "PresharedKey");

    private KeyRedaction() {
    }

    private static Pattern jsonField(String name) {
        return Pattern.compile("(\"" + name + "\"\\s*:\\s*\")([^\"]*)(\")");
    }

    private static Pattern wgField(String name) {
        return Pattern.compile("^(\\s*" + name + "\\s*=\\s*)(\\S+)()", Pattern.CASE_INSENSITIVE | Pattern.MULTILINE);
    }

    public static String hideJson(String json) {
        String out = json;
        for (String f : JSON_SECRETS) out = hide(out, jsonField(f));
        return out;
    }

    public static String hideWg(String conf) {
        String out = conf;
        for (String f : WG_SECRETS) out = hide(out, wgField(f));
        return out;
    }

    /** [edited] with every HIDDEN secret put back from [stored]; null if one has nothing to come from. */
    public static String restoreJson(String edited, String stored) {
        String out = edited;
        for (String f : JSON_SECRETS) {
            out = restore(out, stored, jsonField(f));
            if (out == null) return null;
        }
        return out;
    }

    public static String restoreWg(String edited, String stored) {
        String out = edited;
        for (String f : WG_SECRETS) {
            out = restore(out, stored, wgField(f));
            if (out == null) return null;
        }
        return out;
    }

    private static String hide(String text, Pattern p) {
        Matcher m = p.matcher(text);
        StringBuffer sb = new StringBuffer(); // Matcher.appendReplacement(StringBuilder) is API 34+
        while (m.find()) {
            String repl = m.group(2).isEmpty() ? m.group() : m.group(1) + HIDDEN + m.group(3);
            m.appendReplacement(sb, Matcher.quoteReplacement(repl));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String restore(String edited, String stored, Pattern p) {
        Matcher probe = p.matcher(edited);
        boolean hidden = false;
        while (probe.find()) if (HIDDEN.equals(probe.group(2))) hidden = true;
        if (!hidden) return edited;
        String value = null;
        if (stored != null) {
            Matcher s = p.matcher(stored);
            if (s.find()) value = s.group(2);
        }
        if (value == null || value.isEmpty() || HIDDEN.equals(value)) return null;
        Matcher m = p.matcher(edited);
        StringBuffer sb = new StringBuffer(); // Matcher.appendReplacement(StringBuilder) is API 34+
        while (m.find()) {
            String repl = HIDDEN.equals(m.group(2)) ? m.group(1) + value + m.group(3) : m.group();
            m.appendReplacement(sb, Matcher.quoteReplacement(repl));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
