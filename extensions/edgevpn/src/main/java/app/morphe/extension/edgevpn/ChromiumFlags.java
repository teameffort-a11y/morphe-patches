package app.morphe.extension.edgevpn;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/**
 * Points Chromium at the tunnel by appending switches to its Java command line.
 *
 * The patch calls [EdgeVpn#onCommandLineInit] at the end of org.chromium.base.CommandLine's
 * init(String[]). Before the native library loads, CommandLine keeps the switches in Java and
 * hands them to native at load time, so a switch appended here is what Chromium starts with:
 *
 *   --proxy-server=socks5://127.0.0.1:PORT   all browser traffic through usque. socks5:// makes
 *                                            Chromium send host names to the proxy, so names are
 *                                            resolved by usque (DoH to 1.1.1.1, DNSSEC) in the
 *                                            tunnel. A single fixed proxy has no DIRECT fallback:
 *                                            if the tunnel is down, pages fail (fail-closed).
 *   --host-resolver-rules=MAP * ~NOTFOUND , EXCLUDE 127.0.0.1
 *                                            no local DNS at all (prefetch, preconnect), the leak
 *                                            Chromium's own SOCKS docs warn about.
 *   --force-webrtc-ip-handling-policy=disable_non_proxied_udp
 *                                            WebRTC may not open UDP outside the proxy (IP leak).
 *   --disable-quic                           QUIC cannot ride a SOCKS5 TCP proxy; never try it.
 *
 * CommandLine's members are obfuscated in Edge (appendSwitchWithValue is a(String,String),
 * the singleton a static field). The patch finds them by signature and pins their names
 * into [appendMethodName] and [instanceFieldName]; unpatched, the same signature scan runs here.
 */
final class ChromiumFlags {
    static final String COMMAND_LINE_CLASS = "org.chromium.base.CommandLine";

    private ChromiumFlags() {
    }

    /** Replaced by the patch with the obfuscated name of CommandLine.appendSwitchWithValue. */
    static String appendMethodName() {
        return null;
    }

    /** Replaced by the patch with the obfuscated name of CommandLine's static singleton field. */
    static String instanceFieldName() {
        return null;
    }

    /** name/value pairs; a null value is a plain switch. */
    static List<String[]> switches(int port, boolean blockLocalDns, boolean webrtcProtection) {
        List<String[]> out = new ArrayList<>();
        out.add(new String[]{"proxy-server", "socks5://127.0.0.1:" + port});
        if (blockLocalDns) out.add(new String[]{"host-resolver-rules", "MAP * ~NOTFOUND , EXCLUDE 127.0.0.1"});
        if (webrtcProtection) out.add(new String[]{"force-webrtc-ip-handling-policy", "disable_non_proxied_udp"});
        out.add(new String[]{"disable-quic", ""});
        return out;
    }

    /** Appends [switches] to Chromium's command line. False if CommandLine could not be reached. */
    static boolean apply(List<String[]> switches) {
        try {
            Class<?> cls = Class.forName(COMMAND_LINE_CLASS);
            Object instance = instanceField(cls).get(null);
            if (instance == null) {
                VpnLog.w("routing: CommandLine has no instance yet");
                return false;
            }
            Method append = appendMethod(cls);
            for (String[] sw : switches) append.invoke(instance, sw[0], sw[1] == null ? "" : sw[1]);
            return true;
        } catch (Throwable t) {
            VpnLog.e("routing: cannot append Chromium switches", t);
            return false;
        }
    }

    private static Field instanceField(Class<?> cls) throws NoSuchFieldException {
        String pinned = instanceFieldName();
        Field f = null;
        if (pinned != null) {
            f = cls.getDeclaredField(pinned);
        } else {
            for (Field c : cls.getDeclaredFields()) {
                if (Modifier.isStatic(c.getModifiers()) && c.getType() == cls) {
                    if (f != null) throw new NoSuchFieldException("several static CommandLine fields");
                    f = c;
                }
            }
            if (f == null) throw new NoSuchFieldException("no static CommandLine field");
        }
        f.setAccessible(true);
        return f;
    }

    private static Method appendMethod(Class<?> cls) throws NoSuchMethodException {
        String pinned = appendMethodName();
        Method m = null;
        if (pinned != null) {
            m = cls.getDeclaredMethod(pinned, String.class, String.class);
        } else {
            for (Method c : cls.getDeclaredMethods()) {
                Class<?>[] p = c.getParameterTypes();
                if (!Modifier.isStatic(c.getModifiers()) && c.getReturnType() == void.class
                        && p.length == 2 && p[0] == String.class && p[1] == String.class) {
                    if (m != null) throw new NoSuchMethodException("several (String,String)V methods");
                    m = c;
                }
            }
            if (m == null) throw new NoSuchMethodException("no appendSwitchWithValue");
        }
        m.setAccessible(true);
        return m;
    }
}
