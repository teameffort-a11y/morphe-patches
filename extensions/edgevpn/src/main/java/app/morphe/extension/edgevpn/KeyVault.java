package app.morphe.extension.edgevpn;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.os.Debug;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.Key;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Keeps the tunnel keys (the WARP identities and wg0.conf) encrypted at rest.
 * Ported from rethink-app-masque's KeyVault.
 *
 * The AES-256-GCM key lives in Android Keystore (StrongBox or TEE where the phone has one)
 * and cannot be exported, so a copy of Edge's files is useless off the phone. A sealed file
 * is `<name>.sealed`: a version byte, the 12-byte IV, then ciphertext and tag, with the file
 * name as associated data so one sealed file cannot be swapped in for another. libusque.so
 * gets the keys through a pipe (--secrets-stdin), so they are never written out in the clear.
 *
 * Keys are not unsealed while a debugger or tracer is attached to the (non-debuggable) app.
 * If the phone's Keystore is broken (a few old ROMs) the files stay plain rather than leave
 * the tunnel without keys.
 */
public final class KeyVault {
    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String KEY_ALIAS = "edgevpn.tunnel-keys.v1";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int KEY_BITS = 256;
    private static final byte FORMAT_VERSION = 1;
    private static final int IV_LEN = 12;
    private static final int TAG_BITS = 128;
    private static final String SEALED_SUFFIX = ".sealed";
    private static final String TMP_SUFFIX = ".tmp";
    private static final int WIPE_CHUNK = 4096;
    private static final long SCRATCH_MAX_AGE_MS = 10L * 60L * 1000L;

    private static volatile SecretKey cachedKey;
    private static volatile boolean keystoreBroken;
    private static volatile boolean swept;

    private KeyVault() {
    }

    /** True when [name] holds keys, sealed or plain. */
    public static synchronized boolean exists(Context ctx, String name) {
        sweepScratchOnce(ctx);
        return sealedFile(ctx, name).length() > 0L || plainFile(ctx, name).length() > 0L;
    }

    /** The plaintext of [name], or null (none, cannot be unsealed, or a tracer is attached). Caller zeroes it. */
    public static synchronized byte[] read(Context ctx, String name) {
        sweepScratchOnce(ctx);
        if (tracedInRelease(ctx)) {
            VpnLog.w("keys: not unsealing " + name + " while a debugger/tracer is attached");
            return null;
        }
        File sealed = sealedFile(ctx, name);
        if (sealed.length() > 0L) return unseal(name, sealed);
        File plain = plainFile(ctx, name);
        if (plain.length() == 0L) return null;
        byte[] data;
        try {
            data = Files.readAllBytes(plain.toPath());
        } catch (Exception e) {
            VpnLog.w("keys: cannot read " + name + ": " + e.getMessage());
            return null;
        }
        if (writeLocked(ctx, name, data)) VpnLog.i("keys: sealed the plain " + name);
        return data;
    }

    /** True when [name] is sealed but can no longer be opened (Keystore reset or damage). */
    public static synchronized boolean damaged(Context ctx, String name) {
        if (tracedInRelease(ctx)) return false;
        File sealed = sealedFile(ctx, name);
        if (sealed.length() == 0L) return false;
        byte[] data = unseal(name, sealed);
        if (data == null) return true;
        Arrays.fill(data, (byte) 0);
        return false;
    }

    public static synchronized boolean write(Context ctx, String name, byte[] data) {
        return writeLocked(ctx, name, data);
    }

    /** Seals the plain file [from] (what `usque register` wrote) as [name] and wipes [from]. */
    public static synchronized boolean adopt(Context ctx, File from, String name) {
        byte[] data;
        try {
            data = Files.readAllBytes(from.toPath());
        } catch (Exception e) {
            VpnLog.w("keys: cannot read " + from.getName() + ": " + e.getMessage());
            wipe(from);
            return false;
        }
        try {
            return data.length > 0 && writeLocked(ctx, name, data);
        } finally {
            wipe(from);
            Arrays.fill(data, (byte) 0);
        }
    }

    /** A private scratch file for `usque register` (or an old usque without --secrets-stdin). */
    public static File scratchFile(Context ctx, String name) {
        return new File(VpnPaths.scratchDir(ctx), name + "." + System.nanoTime() + TMP_SUFFIX);
    }

    public static synchronized void delete(Context ctx, String name) {
        wipe(sealedFile(ctx, name));
        wipe(plainFile(ctx, name));
    }

    /** Overwrites [file] with zeros before deleting it. */
    public static void wipe(File file) {
        if (file == null || !file.exists()) return;
        try (RandomAccessFile raf = new RandomAccessFile(file, "rws")) {
            byte[] zeros = new byte[WIPE_CHUNK];
            long left = raf.length();
            raf.seek(0);
            while (left > 0) {
                int n = (int) Math.min(left, zeros.length);
                raf.write(zeros, 0, n);
                left -= n;
            }
        } catch (Exception ignored) {
            // Best effort; the delete below still runs.
        }
        if (!file.delete()) VpnLog.w("keys: could not delete " + file.getName());
    }

    // Scratch copies are wiped as soon as they are used; a crash in between could leave one.
    private static void sweepScratchOnce(Context ctx) {
        if (swept) return;
        swept = true;
        long cutoff = System.currentTimeMillis() - SCRATCH_MAX_AGE_MS;
        File[] old = VpnPaths.scratchDir(ctx).listFiles(f -> f.getName().endsWith(TMP_SUFFIX) && f.lastModified() < cutoff);
        if (old != null) for (File f : old) wipe(f);
    }

    private static boolean writeLocked(Context ctx, String name, byte[] data) {
        SecretKey key = key();
        if (key == null) {
            boolean ok = writeAtomically(plainFile(ctx, name), data);
            if (ok) wipe(sealedFile(ctx, name));
            return ok;
        }
        byte[] blob;
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key);
            cipher.updateAAD(name.getBytes(StandardCharsets.UTF_8));
            byte[] ct = cipher.doFinal(data);
            byte[] iv = cipher.getIV();
            blob = new byte[1 + iv.length + ct.length];
            blob[0] = FORMAT_VERSION;
            System.arraycopy(iv, 0, blob, 1, iv.length);
            System.arraycopy(ct, 0, blob, 1 + iv.length, ct.length);
        } catch (Exception e) {
            VpnLog.e("keys: sealing " + name + " failed", e);
            return false;
        }
        if (!writeAtomically(sealedFile(ctx, name), blob)) return false;
        wipe(plainFile(ctx, name));
        return true;
    }

    private static byte[] unseal(String name, File file) {
        try {
            byte[] blob = Files.readAllBytes(file.toPath());
            if (blob.length <= 1 + IV_LEN || blob[0] != FORMAT_VERSION) {
                VpnLog.w("keys: " + name + " is not a sealed file");
                return null;
            }
            SecretKey key = key();
            if (key == null) return null;
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, blob, 1, IV_LEN));
            cipher.updateAAD(name.getBytes(StandardCharsets.UTF_8));
            return cipher.doFinal(blob, 1 + IV_LEN, blob.length - 1 - IV_LEN);
        } catch (Exception e) {
            VpnLog.e("keys: cannot unseal " + name, e);
            return null;
        }
    }

    private static boolean writeAtomically(File target, byte[] data) {
        try {
            File tmp = new File(target.getParentFile(), target.getName() + TMP_SUFFIX);
            Files.write(tmp.toPath(), data);
            ownerOnly(tmp);
            if (!tmp.renameTo(target)) {
                Files.write(target.toPath(), data);
                wipe(tmp);
            }
            ownerOnly(target);
            return true;
        } catch (Exception e) {
            VpnLog.e("keys: writing " + target.getName() + " failed", e);
            return false;
        }
    }

    private static void ownerOnly(File f) {
        //noinspection ResultOfMethodCallIgnored
        f.setReadable(false, false);
        //noinspection ResultOfMethodCallIgnored
        f.setReadable(true, true);
        //noinspection ResultOfMethodCallIgnored
        f.setWritable(false, false);
        //noinspection ResultOfMethodCallIgnored
        f.setWritable(true, true);
    }

    private static File sealedFile(Context ctx, String name) {
        return new File(VpnPaths.dir(ctx), name + SEALED_SUFFIX);
    }

    private static File plainFile(Context ctx, String name) {
        return new File(VpnPaths.dir(ctx), name);
    }

    private static SecretKey key() {
        SecretKey k = cachedKey;
        if (k != null) return k;
        if (keystoreBroken) return null;
        try {
            KeyStore ks = KeyStore.getInstance(KEYSTORE);
            ks.load(null);
            Key existing = ks.getKey(KEY_ALIAS, null);
            k = existing instanceof SecretKey ? (SecretKey) existing : generateKey();
            cachedKey = k;
            return k;
        } catch (Exception e) {
            VpnLog.e("keys: Android Keystore unusable, keys stay unencrypted", e);
            keystoreBroken = true;
            return null;
        }
    }

    private static KeyGenParameterSpec spec(boolean strongBox) {
        KeyGenParameterSpec.Builder b = new KeyGenParameterSpec.Builder(
                KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .setRandomizedEncryptionRequired(true);
        if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) b.setIsStrongBoxBacked(true);
        return b.build();
    }

    private static SecretKey generateKey() throws Exception {
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE);
        try {
            gen.init(spec(true));
            return gen.generateKey();
        } catch (Exception noStrongBox) {
            gen.init(spec(false));
            return gen.generateKey();
        }
    }

    private static boolean tracedInRelease(Context ctx) {
        if ((ctx.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) return false;
        if (Debug.isDebuggerConnected()) return true;
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/self/status"))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("TracerPid:")) {
                    return !"0".equals(line.substring("TracerPid:".length()).trim());
                }
            }
        } catch (Exception ignored) {
            // Unreadable status: assume not traced.
        }
        return false;
    }
}
