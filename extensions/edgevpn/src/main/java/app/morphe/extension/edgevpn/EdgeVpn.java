package app.morphe.extension.edgevpn;

import android.app.Application;
import android.content.Context;
import android.util.Log;

/**
 * Entry points the "In-browser VPN" patch calls from Edge's own code. Each one swallows every
 * Throwable: a bug here must never crash the browser.
 *
 * Order in the browser process: attachBaseContext -> (CommandLine.init, possibly earlier or
 * again later) -> Application.onCreate -> native library load. Renderers and other child
 * processes also create the Application (some in isolated sandboxes without storage access),
 * so everything is gated on being the main browser process.
 *
 * What Chromium is pointed at is decided once, in attachBaseContext, and kept for the life of
 * the process ([Routing]); the settings screen compares it with the saved settings to say
 * when Edge needs a restart.
 */
@SuppressWarnings("unused")
public final class EdgeVpn {
    private static final String TAG = "EdgeVpn";

    /** The routing this Edge process was started with. */
    static final class Routing {
        final int port;
        final boolean blockLocalDns;
        final boolean webrtcProtection;
        final boolean javaTraffic;
        final String signature;

        Routing(VpnSettings s, Context ctx) {
            port = s.activePort();
            blockLocalDns = s.blockLocalDns();
            webrtcProtection = s.webrtcProtection();
            javaTraffic = s.routeJavaTraffic();
            signature = s.routingSignature(ctx);
        }
    }

    private static volatile Context context;
    private static volatile boolean mainProcess;
    private static volatile Routing routing;
    private static volatile boolean commandLineSeen;
    private static volatile boolean switchesApplied;
    private static volatile boolean switchesFailed;
    private static volatile boolean created;

    private EdgeVpn() {
    }

    // ── hooks ───────────────────────────────────────────────────────────────

    /** Injected first in the Application's attachBaseContext(Context). */
    public static void attachBaseContext(Context base) {
        try {
            if (base == null || context != null) return;
            if (!isMainProcess(base)) {
                // Non-sandboxed helper processes (GPU, network, ...) get the crash record too.
                if (!android.os.Process.isIsolated()) {
                    String name = Application.getProcessName();
                    CrashGuard.installRecorder(base, name == null ? "?" : name);
                }
                return;
            }
            context = base;
            mainProcess = true;
            VpnLog.init(base);
            CrashGuard.onBrowserStart(base);
            VpnSettings s = VpnSettings.get(base);
            if (CrashGuard.safeMode()) {
                VpnLog.w("startup: safe mode after repeated early crashes, VPN routing and button off for this start");
            } else if (s.routingWanted(base)) {
                Routing r = new Routing(s, base);
                routing = r;
                VpnLog.i("startup: routing on, mode " + s.mode() + ", SOCKS 127.0.0.1:" + r.port);
                if (r.javaTraffic) JavaTrafficProxy.install(r.port);
            } else {
                if (s.enabled()) VpnLog.w("startup: VPN is on but the keys for mode " + s.mode() + " are missing, Edge runs direct");
            }
            if (commandLineSeen) applySwitches();
        } catch (Throwable t) {
            Log.e(TAG, "attachBaseContext", t);
        }
    }

    /** Injected before every return of org.chromium.base.CommandLine.init(String[]); init resets the switches. */
    public static void onCommandLineInit() {
        try {
            commandLineSeen = true;
            switchesApplied = false;
            if (mainProcess) applySwitches();
        } catch (Throwable t) {
            Log.e(TAG, "onCommandLineInit", t);
        }
    }

    /** Injected first in the Application's onCreate (Edge: onMAMCreate). */
    public static void onApplicationCreate(Application app) {
        try {
            if (!mainProcess || created) return;
            created = true;
            Context ctx = app != null ? app : context;
            if (commandLineSeen && !switchesApplied) applySwitches();
            Routing r = routing;
            if (r != null) {
                if (!commandLineSeen) VpnLog.w("startup: CommandLine.init has not run yet, switches will follow it");
                Tunnel.get().startSession(ctx);
            }
            CrashGuard.markHealthyLater(ctx);
            if (CrashGuard.safeMode()) return;
            Shortcuts.publish(ctx);
            if (app != null) VpnButton.install(app);
        } catch (Throwable t) {
            Log.e(TAG, "onApplicationCreate", t);
        }
    }

    /**
     * Replaces org.chromium.net.ProxyChangeListener.getProperty(String), which native code
     * uses to read the Java proxy properties. While routed, the system proxy Chromium sees is
     * the tunnel too (the command-line proxy already wins; this keeps every path consistent).
     */
    public static String proxyProperty(String key) {
        try {
            Routing r = routing;
            if (r != null && key != null) {
                switch (key) {
                    case "socksProxyHost":
                        return "127.0.0.1";
                    case "socksProxyPort":
                        return String.valueOf(r.port);
                    case "http.proxyHost":
                    case "https.proxyHost":
                    case "proxyHost":
                    case "http.nonProxyHosts":
                        return "";
                    default:
                        break;
                }
            }
            return key == null ? null : System.getProperty(key);
        } catch (Throwable t) {
            return null;
        }
    }

    // ── internals ───────────────────────────────────────────────────────────

    private static synchronized void applySwitches() {
        if (switchesApplied) return;
        switchesApplied = true;
        Routing r = routing;
        if (r == null) return;
        boolean ok = ChromiumFlags.apply(ChromiumFlags.switches(r.port, r.blockLocalDns, r.webrtcProtection));
        switchesFailed = !ok;
        if (ok) VpnLog.i("routing: Chromium -> socks5://127.0.0.1:" + r.port);
        else VpnLog.w("routing: could not set Chromium's proxy, this Edge session runs direct");
    }

    static Context context() {
        return context;
    }

    /** The routing signature this process runs with ("off" = direct), null outside the browser process. */
    static String appliedSignature() {
        if (!mainProcess) return null;
        Routing r = routing;
        return r == null || switchesFailed ? "off" : r.signature;
    }

    static boolean routed() {
        return routing != null && !switchesFailed;
    }

    static boolean isMainProcess(Context ctx) {
        String name = Application.getProcessName();
        return name != null && name.equals(ctx.getPackageName());
    }
}
