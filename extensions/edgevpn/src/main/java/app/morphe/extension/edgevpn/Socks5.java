package app.morphe.extension.edgevpn;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/** Loopback SOCKS5 probes against the local usque port (ported from rethink's managers). */
public final class Socks5 {
    private static final byte VER = 5;
    private static final String TRACE_REQUEST =
            "GET /cdn-cgi/trace HTTP/1.1\r\n"
                    + "Host: cp.cloudflare.com\r\n"
                    + "User-Agent: EdgeVpn-check\r\n"
                    + "Accept: text/plain\r\n"
                    + "Connection: close\r\n\r\n";
    private static final int TRACE_MAX_BYTES = 16 * 1024;

    private Socks5() {
    }

    /** A plain socket that never goes through a JVM ProxySelector (ours routes Java traffic). */
    private static Socket direct() {
        return new Socket(Proxy.NO_PROXY);
    }

    /** Whether something listens on 127.0.0.1:[port]. */
    public static boolean portOpen(int port) {
        try (Socket s = direct()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), 300);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** End to end: a SOCKS5 CONNECT to 1.1.1.1:80 through the tunnel (a loopback handshake alone proves nothing). */
    public static boolean tunnelAlive(int port) {
        try (Socket s = direct()) {
            s.setSoTimeout(8_000);
            s.connect(new InetSocketAddress("127.0.0.1", port), 2_000);
            return connect(s);
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean connect(Socket s) throws java.io.IOException {
        OutputStream out = s.getOutputStream();
        InputStream in = s.getInputStream();
        out.write(new byte[]{VER, 1, 0});
        byte[] greet = readExactly(in, 2);
        if (greet == null || greet[0] != VER || greet[1] != 0) return false;
        out.write(new byte[]{VER, 1, 0, 1, 1, 1, 1, 1, 0, 80});
        byte[] head = readExactly(in, 4);
        if (head == null || head[0] != VER || head[1] != 0) return false;
        int addrLen;
        switch (head[3]) {
            case 1:
                addrLen = 4;
                break;
            case 4:
                addrLen = 16;
                break;
            case 3: {
                byte[] l = readExactly(in, 1);
                if (l == null) return false;
                addrLen = l[0] & 0xFF;
                break;
            }
            default:
                return false;
        }
        return readExactly(in, addrLen + 2) != null;
    }

    /** Cloudflare's view of a request through the tunnel: "ip=… loc=… colo=… warp=…", or an error. */
    public static String exitTrace(int port) {
        try (Socket s = direct()) {
            s.setSoTimeout(10_000);
            s.connect(new InetSocketAddress("127.0.0.1", port), 2_000);
            if (!connect(s)) return "SOCKS CONNECT through the tunnel failed";
            s.getOutputStream().write(TRACE_REQUEST.getBytes(StandardCharsets.US_ASCII));
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            InputStream in = s.getInputStream();
            byte[] buf = new byte[2048];
            int n;
            while (bos.size() < TRACE_MAX_BYTES && (n = in.read(buf)) > 0) bos.write(buf, 0, n);
            String body = bos.toString("UTF-8");
            StringBuilder sb = new StringBuilder();
            for (String line : body.split("\n")) {
                String l = line.trim();
                if (l.startsWith("ip=") || l.startsWith("loc=") || l.startsWith("colo=") || l.startsWith("warp=")) {
                    if (sb.length() > 0) sb.append("  ");
                    sb.append(l);
                }
            }
            return sb.length() > 0 ? sb.toString() : "no trace in the answer (HTTP " + firstLine(body) + ")";
        } catch (Exception e) {
            return "trace failed: " + e.getClass().getSimpleName() + " " + e.getMessage();
        }
    }

    private static String firstLine(String s) {
        int i = s.indexOf('\n');
        return (i < 0 ? s : s.substring(0, i)).trim();
    }

    private static byte[] readExactly(InputStream in, int n) throws java.io.IOException {
        byte[] b = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(b, off, n - off);
            if (r < 0) return null;
            off += r;
        }
        return b;
    }
}
