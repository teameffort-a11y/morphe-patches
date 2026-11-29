package app.morphe.extension.edgevpn;

import android.content.Context;

import java.io.File;

/** Where the VPN keeps its files, all inside Edge's private storage. */
final class VpnPaths {
    private VpnPaths() {
    }

    /** filesDir/edge_vpn: sealed keys and the debug log. */
    static File dir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "edge_vpn");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    /** noBackupFilesDir/edge_vpn: short-lived plain scratch files, wiped right after use. */
    static File scratchDir(Context ctx) {
        File d = new File(ctx.getNoBackupFilesDir(), "edge_vpn");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }
}
