package app.morphe.extension.edgevpn;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

/** What the settings screen and the in-browser button share: status, on/off, restart needs. */
final class VpnControl {
    enum State { OFF, OFF_RESTART_TO_APPLY, NEEDS_KEYS, CONNECTING, ON, DOWN, SAFE_MODE }

    private VpnControl() {
    }

    static State state(Context c) {
        VpnSettings s = VpnSettings.get(c);
        Tunnel t = Tunnel.get();
        if (CrashGuard.safeMode()) return State.SAFE_MODE;
        if (!EdgeVpn.routed()) {
            if (!s.enabled()) return State.OFF;
            return s.keysReady(c) ? State.OFF_RESTART_TO_APPLY : State.NEEDS_KEYS;
        }
        if (t.isStarting()) return State.CONNECTING;
        return t.isRunning() ? State.ON : State.DOWN;
    }

    static String describe(Context c, State st) {
        VpnSettings s = VpnSettings.get(c);
        switch (st) {
            case SAFE_MODE:
                return "Safe mode — the browser crashed " + CrashGuard.MAX_FAILED_STARTS + " times while starting, so the VPN is off for this start. See \"Last crash\" below; restart the browser to try again.";
            case OFF:
                return "Off — the browser connects directly";
            case OFF_RESTART_TO_APPLY:
                return "Off — restart the browser to turn it on";
            case NEEDS_KEYS:
                return "Off — set up the keys for this mode";
            case CONNECTING:
                return "Connecting… (" + Tunnel.get().sessionMode() + ")";
            case ON:
                return "On — " + Tunnel.get().sessionMode() + " via SOCKS5 127.0.0.1:" + s.activePort();
            case DOWN:
            default:
                String err = Tunnel.get().lastError();
                return "Tunnel down, reconnecting" + (err.isEmpty() ? "" : ": " + err) + " (pages do not load meanwhile)";
        }
    }

    /** True when the saved settings differ from what this browser process was started with. */
    static boolean restartNeeded(Context c) {
        String applied = EdgeVpn.appliedSignature();
        return applied != null && !applied.equals(VpnSettings.get(c).routingSignature(c));
    }

    /**
     * Turns the VPN on or off. Turning WARP on without an identity registers one first.
     * [done] runs on the main thread with true when the setting changed.
     */
    static void setEnabled(Activity a, boolean on, Callback done) {
        VpnSettings s = VpnSettings.get(a);
        if (!on || s.keysReady(a)) {
            s.edit().enabled(on).commit();
            done.result(true);
            return;
        }
        if (s.isChain()) {
            Toast.makeText(a, "Set up the chain first: WARP identity, wg0.conf and the exit identity.", Toast.LENGTH_LONG).show();
            done.result(false);
            return;
        }
        register(a, Tunnel.WARP_CONFIG, "WARP", ok -> {
            if (ok) VpnSettings.get(a).edit().enabled(true).commit();
            done.result(ok);
        });
    }

    interface Callback {
        void result(boolean ok);
    }

    /** Registers an identity with a progress dialog; [done] runs on the main thread. */
    static void register(Activity a, String name, String label, Callback done) {
        AlertDialog progress = new AlertDialog.Builder(a, VpnButton.dialogTheme(a))
                .setTitle("Registering " + label)
                .setMessage("Talking to Cloudflare…")
                .setCancelable(false)
                .show();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            boolean ok = Tunnel.get().register(a.getApplicationContext(), name);
            main.post(() -> {
                if (!a.isFinishing() && !a.isDestroyed()) progress.dismiss();
                Toast.makeText(a, ok ? label + " registered" : "Registration failed: " + Tunnel.get().lastError(), Toast.LENGTH_LONG).show();
                done.result(ok);
            });
        }, "edgevpn-register").start();
    }
}
