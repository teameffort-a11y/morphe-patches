package app.morphe.extension.edgevpn;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.util.Collections;
import java.util.List;

/**
 * Sends Edge's own Java-side network calls (HttpURLConnection / OkHttp clients that use the
 * default ProxySelector, java.net.Socket) through the tunnel too, so they do not leak around it.
 * Loopback stays direct (usque itself, local probes). OkHttp hands SOCKS proxies unresolved
 * host names, so those names are resolved in the tunnel as well.
 */
final class JavaTrafficProxy extends ProxySelector {
    private final Proxy socks;

    private JavaTrafficProxy(int port) {
        this.socks = new Proxy(Proxy.Type.SOCKS, new InetSocketAddress("127.0.0.1", port));
    }

    static void install(int port) {
        ProxySelector.setDefault(new JavaTrafficProxy(port));
        VpnLog.i("routing: Java networking -> SOCKS 127.0.0.1:" + port);
    }

    @Override
    public List<Proxy> select(URI uri) {
        if (uri == null) throw new IllegalArgumentException("uri == null");
        String host = uri.getHost();
        if (host == null || isLoopback(host)) return Collections.singletonList(Proxy.NO_PROXY);
        return Collections.singletonList(socks);
    }

    @Override
    public void connectFailed(URI uri, SocketAddress sa, IOException ioe) {
        // Fail closed: no fallback to a direct connection.
    }

    static boolean isLoopback(String host) {
        String h = host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
        return "localhost".equalsIgnoreCase(h) || h.startsWith("127.") || "::1".equals(h) || "0:0:0:0:0:0:0:1".equals(h);
    }
}
