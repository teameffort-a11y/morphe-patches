package app.morphe.extension.edgevpn;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Process;

/**
 * Restarts Edge so a routing change (VPN on/off, leak protection) reaches Chromium's command
 * line. Runs in its own process (":edgevpn_restart", set by the patch): it kills the browser
 * process, starts Edge again and exits, like ProcessPhoenix.
 */
public final class RestartActivity extends Activity {
    private static final String EXTRA_PID = "edgevpn_pid";

    /** Called from the settings screen in the browser process. */
    static void restartEdge(Activity from) {
        Tunnel.get().stopAll();
        Intent i = new Intent(from, RestartActivity.class)
                .putExtra(EXTRA_PID, Process.myPid())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        from.startActivity(i);
        from.finishAffinity();
        Runtime.getRuntime().exit(0);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int pid = getIntent().getIntExtra(EXTRA_PID, -1);
        if (pid > 0 && pid != Process.myPid()) Process.killProcess(pid);
        Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(launch);
        }
        finish();
        Runtime.getRuntime().exit(0);
    }
}
