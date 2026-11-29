package app.morphe.extension.edgevpn;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Builds the libusque.so command lines, ported from rethink-app-masque's UsqueManager (simple
 * WARP) and ChainArgs (WARP1 -> wg0 -> WARP2). Same MTU, packet size, keepalive, reconnect and
 * DNS defaults as rethink; the one change is that WARP and the chain's WARP1 default to
 * HTTP/2 (--http2) instead of QUIC. The transport setting adds or removes --http2 on top of any
 * custom flags, so it always wins.
 *
 * Placeholders: {config} {wg} {exit_config} (key files; "-" when the keys come through stdin),
 * {port}, {sni}, {exit_sni}. A flag whose placeholder renders blank is dropped with it.
 */
public final class TunnelArgs {
    public enum Hop { WARP1, WG, WARP2 }

    public static final String HTTP2_FLAG = "--http2";
    public static final String SECRETS_STDIN_FLAG = "--secrets-stdin";
    static final String KEYS_FROM_STDIN = "-";

    // ── simple WARP (usque socks) ────────────────────────────────────────────
    public static final String WARP_CORE = "socks -b 127.0.0.1 -p {port} -c {config}";
    // -m 1280: usque's tunnel MTU (the only supported one). -i 1350: fixed QUIC packets, the
    // size Cloudflare's client uses (only matters with QUIC). -k/-r: keepalive and reconnect
    // delay. --always-reconnect + idle/stall timeouts: rebuild a dead tunnel at once. DNS:
    // DoH to Cloudflare by IP with DNSSEC validation (usque >= 0.1.0).
    public static final String DEFAULT_WARP_ARGS =
            "-s {sni} " + HTTP2_FLAG + " -m 1280 -i 1350 -k 10s -r 1s --always-reconnect --idle-timeout 25s --stall-timeout 2s "
                    + "--doh --dnssec validate --doh-url https://1.1.1.1/dns-query --doh-url https://1.0.0.1/dns-query";

    // ── chain (usque chain) ──────────────────────────────────────────────────
    public static final String CHAIN_CORE = "chain -b 127.0.0.1 -p {port} -c {config} --wg {wg} --exit-config {exit_config}";
    public static final String DEFAULT_WARP1_ARGS =
            "-s {sni} " + HTTP2_FLAG + " -m 1280 -i 1350 -P 443 -k 10s -r 1s --always-reconnect --idle-timeout 25s --stall-timeout 2s "
                    + "--doh --dnssec validate --doh-url https://1.1.1.1/dns-query --doh-url https://1.0.0.1/dns-query";
    // --wg-mtu 0 = wg0.conf's MTU, always capped by usque to what fits inside WARP1.
    public static final String DEFAULT_WG_ARGS = "--wg-mtu 0 --wg-keepalive 25";
    // WARP2 rides inside wg0 where QUIC does not fit, so auto picks HTTP/2 anyway.
    public static final String DEFAULT_WARP2_ARGS =
            "--exit-sni {exit_sni} --exit-transport auto --exit-mtu 1280 --exit-connect-port 443 --exit-stall-timeout 8s";

    // Owned by the core: SOCKS address/auth and the three key files.
    private static final Set<String> CORE_FLAGS = new HashSet<>(Arrays.asList(
            "-b", "--bind", "-p", "--port", "-u", "--username", "-w", "--password",
            "-c", "--config", "--wg", "--exit-config", SECRETS_STDIN_FLAG));
    private static final Pattern WS = Pattern.compile("\\s+");
    private static final Pattern SNI_CHARS = Pattern.compile("^[A-Za-z0-9.-]+$");

    // MTU summary (usque chain.WGMTU / ExitTransportFits).
    public static final int DEFAULT_TUNNEL_MTU = 1280;
    private static final int WG_OVERHEAD_V4 = 60;
    private static final int WG_OVERHEAD_V6 = 80;
    private static final int QUIC_EXIT_MIN_WG_MTU = 1480;

    private TunnelArgs() {
    }

    // ── validation ──────────────────────────────────────────────────────────
    public enum Check { OK, CORE_FLAG, WRONG_HOP_FLAG, SUBCOMMAND }

    /** Simple WARP flags: anything but core flags or a second subcommand. */
    public static Check validateWarp(String text) {
        List<String> tokens = tokens(text);
        if (tokens.contains("socks") || tokens.contains("chain")) return Check.SUBCOMMAND;
        for (String f : flagNames(tokens)) if (CORE_FLAGS.contains(f)) return Check.CORE_FLAG;
        return Check.OK;
    }

    /** A chain hop takes only its own flags: wg0 only --wg-*, WARP2 only --exit-*, WARP1 neither. */
    public static Check validateHop(Hop hop, String text) {
        List<String> tokens = tokens(text);
        if (tokens.contains("chain") || tokens.contains("socks")) return Check.SUBCOMMAND;
        List<String> flags = flagNames(tokens);
        for (String f : flags) if (CORE_FLAGS.contains(f)) return Check.CORE_FLAG;
        for (String f : flags) {
            boolean wg = f.startsWith("--wg-");
            boolean exit = f.startsWith("--exit-");
            boolean foreign = hop == Hop.WARP1 ? (wg || exit) : hop == Hop.WG ? !wg : !exit;
            if (foreign) return Check.WRONG_HOP_FLAG;
        }
        return Check.OK;
    }

    public static boolean isValidSni(String value) {
        return value.isEmpty() || (value.length() <= 253 && SNI_CHARS.matcher(value).matches());
    }

    // ── templates ───────────────────────────────────────────────────────────
    public static String warpFlags(VpnSettings s) {
        return orDefault(s.warpArgs(), DEFAULT_WARP_ARGS);
    }

    public static String hopFlags(VpnSettings s, Hop hop) {
        switch (hop) {
            case WARP1:
                return orDefault(s.chainWarp1Args(), DEFAULT_WARP1_ARGS);
            case WG:
                return orDefault(s.chainWgArgs(), DEFAULT_WG_ARGS);
            default:
                return orDefault(s.chainWarp2Args(), DEFAULT_WARP2_ARGS);
        }
    }

    /** argv after the binary path for `usque socks`; [paths] null = keys through stdin. */
    public static List<String> warp(VpnSettings s, Map<String, String> paths) {
        String flags = applyTransport(warpFlags(s), s.useHttp2());
        Map<String, String> v = values(paths);
        v.put("{port}", String.valueOf(s.warpPort()));
        v.put("{sni}", s.warpSni());
        return render(WARP_CORE + " " + flags, v);
    }

    /** argv after the binary path for `usque chain`; [paths] null = keys through stdin. */
    public static List<String> chain(VpnSettings s, Map<String, String> paths) {
        String warp1 = applyTransport(hopFlags(s, Hop.WARP1), s.useHttp2());
        String all = CHAIN_CORE + " " + warp1 + " " + hopFlags(s, Hop.WG) + " " + hopFlags(s, Hop.WARP2);
        Map<String, String> v = values(paths);
        v.put("{port}", String.valueOf(s.chainPort()));
        v.put("{sni}", s.chainWarp1Sni());
        v.put("{exit_sni}", s.chainExitSni());
        return render(all, v);
    }

    /** --http2 added (h2) or removed (QUIC), whatever the flags say. */
    static String applyTransport(String flags, boolean http2) {
        List<String> t = tokens(flags);
        t.remove(HTTP2_FLAG);
        t.remove(HTTP2_FLAG + "=true");
        t.remove(HTTP2_FLAG + "=false");
        if (http2) t.add(0, HTTP2_FLAG);
        return String.join(" ", t);
    }

    private static Map<String, String> values(Map<String, String> paths) {
        Map<String, String> v = new LinkedHashMap<>();
        v.put("{config}", pathOr(paths, Tunnel.WARP_CONFIG));
        v.put("{wg}", pathOr(paths, Tunnel.WG_CONFIG));
        v.put("{exit_config}", pathOr(paths, Tunnel.EXIT_CONFIG));
        return v;
    }

    private static String pathOr(Map<String, String> paths, String name) {
        if (paths == null) return KEYS_FROM_STDIN;
        String p = paths.get(name);
        return p == null ? KEYS_FROM_STDIN : p;
    }

    // A token that is exactly a placeholder with a blank value is dropped with the flag before it.
    static List<String> render(String template, Map<String, String> values) {
        List<String> out = new ArrayList<>();
        for (String token : tokens(template)) {
            String val = values.get(token);
            if (val != null && val.isEmpty()) {
                if (!out.isEmpty() && out.get(out.size() - 1).startsWith("-")) out.remove(out.size() - 1);
                continue;
            }
            String r = token;
            for (Map.Entry<String, String> e : values.entrySet()) r = r.replace(e.getKey(), e.getValue());
            out.add(r);
        }
        return out;
    }

    static List<String> tokens(String text) {
        List<String> out = new ArrayList<>();
        for (String t : WS.split(text == null ? "" : text.trim())) if (!t.isEmpty()) out.add(t);
        return out;
    }

    private static List<String> flagNames(List<String> tokens) {
        List<String> out = new ArrayList<>();
        for (String t : tokens) if (t.startsWith("-")) out.add(t.contains("=") ? t.substring(0, t.indexOf('=')) : t);
        return out;
    }

    private static String orDefault(String saved, String def) {
        String t = saved == null ? "" : saved.trim();
        return t.isEmpty() ? def : t;
    }

    /** Normalizes an edited flag string; blank or the default text clears the override. */
    public static String normalize(String text, String def) {
        String n = WS.matcher(text == null ? "" : text).replaceAll(" ").trim();
        return n.equals(def) ? "" : n;
    }

    // ── MTU summary ─────────────────────────────────────────────────────────
    /** The chain's three MTUs as usque will work them out, for the settings screen. */
    public static String mtuPlan(VpnSettings s, String wgConf) {
        int warp1 = intFlag(hopFlags(s, Hop.WARP1), "-m", "--mtu", DEFAULT_TUNNEL_MTU);
        int wgOverride = intFlag(hopFlags(s, Hop.WG), "--wg-mtu", "--wg-mtu", 0);
        int warp2 = intFlag(hopFlags(s, Hop.WARP2), "--exit-mtu", "--exit-mtu", DEFAULT_TUNNEL_MTU);
        Integer wg = effectiveWgMtu(wgConf, warp1, wgOverride);
        String transport = stringFlag(hopFlags(s, Hop.WARP2), "--exit-transport", "auto");
        boolean quic = "h3".equals(transport) || ("auto".equals(transport) && wg != null && wg >= QUIC_EXIT_MIN_WG_MTU);
        return "WARP1 " + warp1 + (s.useHttp2() ? " (HTTP/2)" : " (QUIC)")
                + " → wg0 " + (wg == null ? "? (no wg0.conf)" : String.valueOf(wg))
                + " → WARP2 " + warp2 + (quic ? " (QUIC)" : " (HTTP/2)");
    }

    private static Integer effectiveWgMtu(String conf, int warp1Mtu, int override) {
        if (conf == null || conf.trim().isEmpty()) return null;
        String endpoint = confValue(conf, "Endpoint");
        String host = endpoint == null ? "" : endpoint.contains(":") ? endpoint.substring(0, endpoint.lastIndexOf(':')) : endpoint;
        host = host.replace("[", "").replace("]", "");
        int fit = warp1Mtu - (host.contains(":") ? WG_OVERHEAD_V6 : WG_OVERHEAD_V4);
        int want = override;
        if (want <= 0) {
            try {
                String m = confValue(conf, "MTU");
                want = m == null ? 0 : Integer.parseInt(m);
            } catch (NumberFormatException e) {
                want = 0;
            }
        }
        return (want >= 1 && want < fit) ? want : fit;
    }

    private static String confValue(String conf, String key) {
        for (String raw : conf.split("\n")) {
            String line = raw.contains("#") ? raw.substring(0, raw.indexOf('#')).trim() : raw.trim();
            int eq = line.indexOf('=');
            if (eq > 0 && line.substring(0, eq).trim().equalsIgnoreCase(key)) return line.substring(eq + 1).trim();
        }
        return null;
    }

    private static String stringFlag(String args, String name, String def) {
        List<String> t = tokens(args);
        for (int i = 0; i < t.size(); i++) {
            String tok = t.get(i);
            String bare = tok.contains("=") ? tok.substring(0, tok.indexOf('=')) : tok;
            if (bare.equals(name)) {
                if (tok.contains("=")) return tok.substring(tok.indexOf('=') + 1);
                return i + 1 < t.size() ? t.get(i + 1) : def;
            }
        }
        return def;
    }

    private static int intFlag(String args, String shortName, String longName, int def) {
        String v = stringFlag(args, shortName, null);
        if (v == null) v = stringFlag(args, longName, null);
        try {
            return v == null ? def : Integer.parseInt(v);
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
