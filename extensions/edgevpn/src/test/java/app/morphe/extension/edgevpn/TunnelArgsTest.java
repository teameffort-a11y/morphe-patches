package app.morphe.extension.edgevpn;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class TunnelArgsTest {
    private static VpnSettings settings() {
        FakePrefs p = new FakePrefs();
        p.map.put("base_port", 41000);
        return VpnSettings.of(p);
    }

    @Test
    public void warpDefaultsToHttp2WithRethinkMtuAndStdinKeys() {
        List<String> argv = TunnelArgs.warp(settings(), null);
        String line = String.join(" ", argv);
        assertTrue(line, line.startsWith("socks -b 127.0.0.1 -p 41000 -c - --http2"));
        assertTrue(line, line.contains("-s google.com"));
        assertTrue(line, line.contains("-m 1280 -i 1350"));
        assertTrue(line, line.contains("--always-reconnect"));
        assertTrue(line, line.contains("--dnssec validate"));
        assertEquals(1, argv.stream().filter("--http2"::equals).count());
    }

    @Test
    public void quicTransportRemovesHttp2EvenFromCustomFlags() {
        VpnSettings s = settings();
        s.edit().transport(VpnSettings.TRANSPORT_QUIC).warpArgs("--http2 -m 1280 -s {sni}").commit();
        List<String> argv = TunnelArgs.warp(s, null);
        assertFalse(argv.contains("--http2"));
        assertTrue(argv.contains("-m"));
    }

    @Test
    public void chainUsesKeyPlaceholdersAndEachHop() {
        VpnSettings s = settings();
        s.edit().mode(VpnSettings.MODE_CHAIN).commit();
        String line = String.join(" ", TunnelArgs.chain(s, null));
        assertTrue(line, line.startsWith("chain -b 127.0.0.1 -p 41001 -c - --wg - --exit-config - --http2"));
        assertTrue(line, line.contains("--wg-mtu 0 --wg-keepalive 25"));
        assertTrue(line, line.contains("--exit-sni consumer-masque.cloudflareclient.com"));
        assertTrue(line, line.contains("--exit-transport auto"));
    }

    @Test
    public void blankSniDropsTheFlag() {
        VpnSettings s = settings();
        s.edit().warpSni("").commit();
        List<String> argv = TunnelArgs.warp(s, null);
        assertFalse(argv.contains("-s"));
    }

    @Test
    public void hopValidationKeepsFlagsInTheirHop() {
        assertEquals(TunnelArgs.Check.OK, TunnelArgs.validateHop(TunnelArgs.Hop.WG, "--wg-mtu 1200"));
        assertEquals(TunnelArgs.Check.WRONG_HOP_FLAG, TunnelArgs.validateHop(TunnelArgs.Hop.WG, "--exit-mtu 1280"));
        assertEquals(TunnelArgs.Check.WRONG_HOP_FLAG, TunnelArgs.validateHop(TunnelArgs.Hop.WARP1, "--wg-mtu 1200"));
        assertEquals(TunnelArgs.Check.CORE_FLAG, TunnelArgs.validateWarp("-p 1080"));
        assertEquals(TunnelArgs.Check.SUBCOMMAND, TunnelArgs.validateWarp("socks -m 1280"));
        assertTrue(TunnelArgs.isValidSni("example.com"));
        assertFalse(TunnelArgs.isValidSni("bad host"));
    }

    @Test
    public void mtuPlanFitsWgInsideWarp1() {
        VpnSettings s = settings();
        String plan = TunnelArgs.mtuPlan(s, "[Interface]\nMTU = 1420\n[Peer]\nEndpoint = 1.2.3.4:51820\n");
        assertTrue(plan, plan.contains("wg0 1220"));
        assertTrue(plan, plan.contains("WARP2 1280 (HTTP/2)"));
    }

    @Test
    public void routingSignatureIgnoresTunnelOnlySettings() {
        VpnSettings s = settings();
        FakePrefs p = new FakePrefs();
        assertEquals("off", VpnSettings.of(p).enabled() ? "on" : "off");
        String a = s.mode() + s.activePort();
        s.edit().warpSni("example.com").transport(VpnSettings.TRANSPORT_QUIC).commit();
        assertEquals(a, s.mode() + s.activePort());
    }
}
