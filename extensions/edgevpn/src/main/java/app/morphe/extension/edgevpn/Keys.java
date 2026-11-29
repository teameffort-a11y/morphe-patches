package app.morphe.extension.edgevpn;

import android.content.Context;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/** The key files as the editors see them: secrets shown as (hidden), checked before sealing. */
final class Keys {
    private Keys() {
    }

    static boolean has(Context c, String name) {
        return KeyVault.exists(c, name);
    }

    /** The file with its secrets hidden, "" when there is none, null when it cannot be unsealed. */
    static String readHidden(Context c, String name) {
        if (!KeyVault.exists(c, name)) return "";
        byte[] data = KeyVault.read(c, name);
        if (data == null) return null;
        try {
            String text = new String(data, StandardCharsets.UTF_8);
            return Tunnel.WG_CONFIG.equals(name) ? KeyRedaction.hideWg(text) : KeyRedaction.hideJson(text);
        } finally {
            Arrays.fill(data, (byte) 0);
        }
    }

    /** Saves an edited wg0.conf; returns an error to show, or null when saved. */
    static String saveWg(Context c, String edited) {
        String text = edited == null ? "" : edited.trim();
        if (text.isEmpty()) return "Paste a WireGuard config (wg-quick format).";
        String stored = storedText(c, Tunnel.WG_CONFIG);
        String restored = KeyRedaction.restoreWg(text, stored);
        if (restored == null) return "A key says " + KeyRedaction.HIDDEN + " but there is no saved key to keep. Paste the real key.";
        String problem = checkWg(restored);
        if (problem != null) return problem;
        return KeyVault.write(c, Tunnel.WG_CONFIG, (restored + "\n").getBytes(StandardCharsets.UTF_8)) ? null : "Could not save the config, see the log.";
    }

    /** Saves an edited usque config.json; returns an error to show, or null when saved. */
    static String saveIdentity(Context c, String name, String edited) {
        String text = edited == null ? "" : edited.trim();
        if (text.isEmpty()) return "The config is empty.";
        String restored = KeyRedaction.restoreJson(text, storedText(c, name));
        if (restored == null) return "A key says " + KeyRedaction.HIDDEN + " but there is no saved key to keep.";
        try {
            JSONObject o = new JSONObject(restored);
            if (o.optString("private_key", "").isEmpty()) return "The config has no private_key.";
        } catch (Exception e) {
            return "Not valid JSON: " + e.getMessage();
        }
        return KeyVault.write(c, name, restored.getBytes(StandardCharsets.UTF_8)) ? null : "Could not save the config, see the log.";
    }

    /** Minimal wg-quick checks; usque does the full parse (exactly one [Peer] is supported). */
    static String checkWg(String conf) {
        String lower = conf.toLowerCase(Locale.ROOT);
        int peers = 0;
        int idx = 0;
        while ((idx = lower.indexOf("[peer]", idx)) >= 0) {
            peers++;
            idx += 6;
        }
        if (!lower.contains("[interface]")) return "Missing the [Interface] section.";
        if (!hasKey(conf, "PrivateKey")) return "Missing PrivateKey in [Interface].";
        if (!hasKey(conf, "Address")) return "Missing Address in [Interface].";
        if (peers != 1) return "usque takes exactly one [Peer] (found " + peers + ").";
        if (!hasKey(conf, "PublicKey")) return "Missing PublicKey in [Peer].";
        if (!hasKey(conf, "Endpoint")) return "Missing Endpoint in [Peer].";
        return null;
    }

    private static boolean hasKey(String conf, String key) {
        for (String raw : conf.split("\n")) {
            String line = raw.contains("#") ? raw.substring(0, raw.indexOf('#')).trim() : raw.trim();
            int eq = line.indexOf('=');
            if (eq > 0 && line.substring(0, eq).trim().equalsIgnoreCase(key) && !line.substring(eq + 1).trim().isEmpty()) return true;
        }
        return false;
    }

    /** The stored text, only to put back secrets the editor showed as hidden. */
    private static String storedText(Context c, String name) {
        byte[] data = KeyVault.read(c, name);
        if (data == null) return null;
        try {
            return new String(data, StandardCharsets.UTF_8);
        } finally {
            Arrays.fill(data, (byte) 0);
        }
    }
}
