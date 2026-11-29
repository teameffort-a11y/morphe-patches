package app.morphe.extension.edgevpn;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class KeysTest {
    // Public example keys from the WireGuard docs, not real secrets.
    private static final String WG = "[Interface]\n"
            + "PrivateKey = yAnz5TF+lXXJte14tji3zlMNq+hd2rYUIgJBgB3fBmk=\n" // gitleaks:allow
            + "Address = 10.0.0.2/32\n"
            + "MTU = 1280\n"
            + "[Peer]\n"
            + "PublicKey = xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg=\n" // gitleaks:allow
            + "Endpoint = 192.0.2.1:51820\n"
            + "AllowedIPs = 0.0.0.0/0\n";

    @Test
    public void wgRedactionRoundTrips() {
        String hidden = KeyRedaction.hideWg(WG);
        assertFalse(hidden.contains("yAnz5TF"));
        assertTrue(hidden.contains("PublicKey = xTIBA5"));
        assertEquals(WG, KeyRedaction.restoreWg(hidden, WG));
        assertNull(KeyRedaction.restoreWg(hidden, null));
    }

    @Test
    public void jsonRedactionRoundTrips() {
        String json = "{\"private_key\":\"secret==\",\"endpoint_v4\":\"162.159.198.1\",\"access_token\":\"tok\"}";
        String hidden = KeyRedaction.hideJson(json);
        assertFalse(hidden.contains("secret=="));
        assertFalse(hidden.contains("tok\""));
        assertEquals(json, KeyRedaction.restoreJson(hidden, json));
    }

    @Test
    public void wgChecks() {
        assertNull(Keys.checkWg(WG));
        assertEquals("usque takes exactly one [Peer] (found 2).", Keys.checkWg(WG + "[Peer]\nPublicKey = a\nEndpoint = b:1\n"));
        assertTrue(Keys.checkWg(WG.replace("Address = 10.0.0.2/32\n", "")).contains("Address"));
        assertTrue(Keys.checkWg(WG.replace("Endpoint", "# Endpoint")).contains("Endpoint"));
    }

    @Test
    public void keyBundleIsTheStdinJson() {
        Map<String, byte[]> keys = new LinkedHashMap<>();
        keys.put(Tunnel.WARP_CONFIG, "{\"a\":1}".getBytes(StandardCharsets.UTF_8));
        keys.put(Tunnel.EXIT_CONFIG, "{\"b\":2}".getBytes(StandardCharsets.UTF_8));
        keys.put(Tunnel.WG_CONFIG, "[Interface]\n\"q\"\\\t".getBytes(StandardCharsets.UTF_8));
        String bundle = new String(Tunnel.keyBundle(keys), StandardCharsets.UTF_8);
        assertEquals("{\"config\":{\"a\":1},\"exit_config\":{\"b\":2},\"wg\":\"[Interface]\\n\\\"q\\\"\\\\\\t\"}", bundle);

        Map<String, byte[]> warpOnly = new LinkedHashMap<>();
        warpOnly.put(Tunnel.WARP_CONFIG, "{}".getBytes(StandardCharsets.UTF_8));
        assertEquals("{\"config\":{}}", new String(Tunnel.keyBundle(warpOnly), StandardCharsets.UTF_8));
    }

    @Test
    public void chromiumSwitches() {
        List<String[]> all = ChromiumFlags.switches(41000, true, true);
        assertEquals("proxy-server", all.get(0)[0]);
        assertEquals("socks5://127.0.0.1:41000", all.get(0)[1]);
        assertEquals(4, all.size());
        assertEquals(2, ChromiumFlags.switches(41000, false, false).size());
        assertTrue(JavaTrafficProxy.isLoopback("[::1]"));
        assertTrue(JavaTrafficProxy.isLoopback("127.0.0.1"));
        assertFalse(JavaTrafficProxy.isLoopback("example.com"));
    }

    @Test
    public void usqueFlagsFilterUnknownOnes() {
        String help = "Flags:\n  -b, --bind string      bind\n  -p, --port string      port\n  -c, --config string    cfg\n"
                + "      --http2            h2\n      --secrets-stdin    keys\n  -m, --mtu int          mtu\n";
        UsqueFlags f = UsqueFlags.parseHelp(help, java.util.Arrays.asList("bind", "port", "config"));
        UsqueFlags.Filtered r = f.supportedOnly(java.util.Arrays.asList("socks", "-c", "-", "--http2", "--idle-timeout", "25s", "-m", "1280"));
        assertEquals(java.util.Arrays.asList("socks", "-c", "-", "--http2", "-m", "1280"), r.kept);
        assertEquals(java.util.Arrays.asList("--idle-timeout", "25s"), r.dropped);
    }

    @Test
    public void usqueOutputSpotsARefusedFlag() {
        UsqueOutput o = new UsqueOutput();
        o.add("Error: unknown flag: --stall-timeout");
        assertEquals("--stall-timeout", o.rejectedFlag());
        assertTrue(o.lastError().startsWith("Error:"));
    }
}
