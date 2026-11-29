package app.morphe.extension.edgevpn;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;

import java.util.Collections;

/** Long-press Edge's launcher icon -> "Browser VPN". Published once; failures are only logged. */
final class Shortcuts {
    private static final String ID = "edgevpn_settings";

    private Shortcuts() {
    }

    static void publish(Context ctx) {
        new Thread(() -> {
            try {
                ShortcutManager sm = ctx.getSystemService(ShortcutManager.class);
                if (sm == null) return;
                for (ShortcutInfo s : sm.getDynamicShortcuts()) if (ID.equals(s.getId())) return;
                Intent intent = new Intent(Intent.ACTION_VIEW)
                        .setClassName(ctx.getPackageName(), VpnSettingsActivity.class.getName());
                ShortcutInfo info = new ShortcutInfo.Builder(ctx, ID)
                        .setShortLabel("Browser VPN")
                        .setLongLabel("Browser VPN settings")
                        .setIcon(Icon.createWithResource(ctx, ctx.getApplicationInfo().icon))
                        .setIntent(intent)
                        .build();
                sm.addDynamicShortcuts(Collections.singletonList(info));
                VpnLog.i("shortcut: published");
            } catch (Throwable t) {
                VpnLog.w("shortcut: not published: " + t.getClass().getSimpleName() + " " + t.getMessage());
            }
        }, "edgevpn-shortcut").start();
    }
}
