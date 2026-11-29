package app.morphe.extension.edgevpn;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.SecureRandom;

/**
 * The VPN's settings, in Edge's private SharedPreferences ("edge_vpn").
 *
 * What Chromium is pointed at (enabled, mode, port, leak protection) is read once when Edge
 * starts, so changing those needs an Edge restart; the settings screen says so. Everything
 * else (SNI, transport, flags, keys) applies on the next tunnel restart.
 */
public final class VpnSettings {
    public static final String MODE_WARP = "warp";
    public static final String MODE_CHAIN = "chain";
    public static final String TRANSPORT_H2 = "h2";
    public static final String TRANSPORT_QUIC = "quic";

    /** Not a Cloudflare name: on networks that throttle Cloudflare SNIs this one passes (rethink default). */
    public static final String DEFAULT_WARP_SNI = "google.com";
    /** usque's own exit SNI; inside wg0, so the ISP never sees it. */
    public static final String DEFAULT_EXIT_SNI = "consumer-masque.cloudflareclient.com";

    private static final String PREFS = "edge_vpn";
    private static final int PORT_MIN = 20_000;
    private static final int PORT_SPAN = 39_000;

    private final SharedPreferences p;

    private VpnSettings(SharedPreferences p) {
        this.p = p;
    }

    public static VpnSettings get(Context ctx) {
        return new VpnSettings(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE));
    }

    /** Tests: settings over any SharedPreferences. */
    static VpnSettings of(SharedPreferences prefs) {
        return new VpnSettings(prefs);
    }

    public boolean enabled() { return p.getBoolean("enabled", false); }
    public String mode() { return p.getString("mode", MODE_WARP); }
    public String transport() { return p.getString("transport", TRANSPORT_H2); }
    public String warpSni() { return p.getString("warp_sni", DEFAULT_WARP_SNI); }
    public String chainWarp1Sni() { return p.getString("chain_warp1_sni", DEFAULT_WARP_SNI); }
    public String chainExitSni() { return p.getString("chain_exit_sni", DEFAULT_EXIT_SNI); }
    public String warpArgs() { return p.getString("warp_args", ""); }
    public String chainWarp1Args() { return p.getString("chain_warp1_args", ""); }
    public String chainWgArgs() { return p.getString("chain_wg_args", ""); }
    public String chainWarp2Args() { return p.getString("chain_warp2_args", ""); }
    public boolean blockLocalDns() { return p.getBoolean("block_local_dns", true); }
    public boolean webrtcProtection() { return p.getBoolean("webrtc_protection", true); }
    public boolean routeJavaTraffic() { return p.getBoolean("route_java_traffic", true); }
    /** The floating VPN button inside the browser window. */
    public boolean showBrowserButton() { return p.getBoolean("show_browser_button", true); }
    /** Button position: fraction of the window height (0..1) and screen side. */
    public float buttonY() { return p.getFloat("button_y", 0.38f); }
    public boolean buttonLeft() { return p.getBoolean("button_left", false); }

    public boolean isChain() { return MODE_CHAIN.equals(mode()); }
    public boolean useHttp2() { return !TRANSPORT_QUIC.equals(transport()); }

    /**
     * A random loopback port per install, so the browser VPN never fights another usque (such
     * as rethink/AuroraVPN's fixed 40000/40001) or a second Edge build. WARP uses it, chain +1.
     */
    public synchronized int basePort() {
        int port = p.getInt("base_port", 0);
        if (port < PORT_MIN) {
            port = PORT_MIN + new SecureRandom().nextInt(PORT_SPAN);
            p.edit().putInt("base_port", port).commit();
        }
        return port;
    }

    public int warpPort() { return basePort(); }
    public int chainPort() { return basePort() + 1; }
    public int activePort() { return isChain() ? chainPort() : warpPort(); }

    /** True when the keys for the selected mode exist, so routing Edge through the proxy can work. */
    public boolean keysReady(Context ctx) {
        if (!KeyVault.exists(ctx, Tunnel.WARP_CONFIG)) return false;
        if (!isChain()) return true;
        return KeyVault.exists(ctx, Tunnel.EXIT_CONFIG) && KeyVault.exists(ctx, Tunnel.WG_CONFIG);
    }

    /** Edge is routed through the tunnel only when it is on and its keys exist (else it would be cut off). */
    public boolean routingWanted(Context ctx) {
        return enabled() && keysReady(ctx);
    }

    /** What Chromium's command line depends on; a change needs an Edge restart. */
    public String routingSignature(Context ctx) {
        if (!routingWanted(ctx)) return "off";
        return mode() + ":" + activePort() + ":" + blockLocalDns() + ":" + webrtcProtection() + ":" + routeJavaTraffic();
    }

    public Editor edit() {
        return new Editor(p.edit());
    }

    public static final class Editor {
        private final SharedPreferences.Editor e;

        Editor(SharedPreferences.Editor e) {
            this.e = e;
        }

        public Editor enabled(boolean v) { e.putBoolean("enabled", v); return this; }
        public Editor mode(String v) { e.putString("mode", v); return this; }
        public Editor transport(String v) { e.putString("transport", v); return this; }
        public Editor warpSni(String v) { e.putString("warp_sni", v.trim()); return this; }
        public Editor chainWarp1Sni(String v) { e.putString("chain_warp1_sni", v.trim()); return this; }
        public Editor chainExitSni(String v) { e.putString("chain_exit_sni", v.trim()); return this; }
        public Editor warpArgs(String v) { e.putString("warp_args", v); return this; }
        public Editor chainWarp1Args(String v) { e.putString("chain_warp1_args", v); return this; }
        public Editor chainWgArgs(String v) { e.putString("chain_wg_args", v); return this; }
        public Editor chainWarp2Args(String v) { e.putString("chain_warp2_args", v); return this; }
        public Editor blockLocalDns(boolean v) { e.putBoolean("block_local_dns", v); return this; }
        public Editor webrtcProtection(boolean v) { e.putBoolean("webrtc_protection", v); return this; }
        public Editor routeJavaTraffic(boolean v) { e.putBoolean("route_java_traffic", v); return this; }
        public Editor showBrowserButton(boolean v) { e.putBoolean("show_browser_button", v); return this; }
        public Editor buttonPosition(float y, boolean left) { e.putFloat("button_y", y); e.putBoolean("button_left", left); return this; }

        /** Synchronous: the settings must be on disk before an Edge restart kills the process. */
        public boolean commit() { return e.commit(); }
    }
}
