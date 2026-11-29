package app.morphe.extension.edgevpn;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * One libusque.so child process (simple WARP or the chain): spawn, wait for its SOCKS port,
 * stream its output to the log, notice when it dies, and stop it for real.
 * Same lifecycle fixes as rethink's UsqueManager/ChainManager (no restart storms, no orphan
 * left holding the port, death watcher only for a process that actually came up).
 */
final class UsqueProcess {
    private static final long STOP_GRACE_MS = 800L;

    final String label;
    final UsqueOutput output = new UsqueOutput();
    private volatile Process process;
    private volatile boolean confirmed;
    private volatile Runnable onUnexpectedDeath;

    UsqueProcess(String label) {
        this.label = label;
    }

    void setOnUnexpectedDeath(Runnable r) {
        onUnexpectedDeath = r;
    }

    boolean isAlive() {
        Process p = process;
        return p != null && p.isAlive();
    }

    /** Spawns `bin args`, writes [stdin] (the key bundle, or nothing) and waits for 127.0.0.1:[port]. */
    boolean spawn(File bin, List<String> args, byte[] stdin, int port, long timeoutMs) throws IOException {
        List<String> cmd = new ArrayList<>();
        cmd.add(bin.getAbsolutePath());
        cmd.addAll(args);
        // argv carries no secrets: the keys go through stdin (or a scratch file wiped right after).
        VpnLog.i(label + ": start " + String.join(" ", args));
        output.clear();
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(false);
        pb.environment().put("GODEBUG", "vgetrandom=off");
        Process proc = pb.start();
        process = proc;
        try (OutputStream os = proc.getOutputStream()) {
            if (stdin != null) os.write(stdin);
        } catch (IOException ignored) {
            // A process that already exited (refused a flag) breaks the pipe; its output says why.
        }
        Thread out = pump(proc.getInputStream(), "stdout");
        Thread err = pump(proc.getErrorStream(), "stderr");

        boolean ready = waitForPort(port, timeoutMs, proc);
        boolean alive = proc.isAlive();
        if (ready && alive) {
            confirmed = true;
            Thread watcher = new Thread(() -> {
                try {
                    proc.waitFor();
                    if (process == proc && confirmed) {
                        confirmed = false;
                        VpnLog.w(label + ": usque exited unexpectedly (code " + proc.exitValue() + ")");
                        Runnable r = onUnexpectedDeath;
                        if (r != null) r.run();
                    }
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }, "edgevpn-" + label + "-watch");
            watcher.setDaemon(true);
            watcher.start();
            return true;
        }
        confirmed = false;
        process = null;
        if (proc.isAlive()) proc.destroyForcibly();
        try {
            proc.waitFor(STOP_GRACE_MS, TimeUnit.MILLISECONDS);
            out.join(2_000);
            err.join(2_000);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        int code;
        try {
            code = proc.exitValue();
        } catch (IllegalThreadStateException e) {
            code = -1;
        }
        VpnLog.w(label + ": did not come up (exit " + code + "): " + output.lastError());
        return false;
    }

    private Thread pump(InputStream stream, String which) {
        Thread t = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    output.add(line);
                    VpnLog.i(label + " " + which + ": " + line);
                }
            } catch (IOException ignored) {
                // Stream closed with the process.
            }
        }, "edgevpn-" + label + "-" + which);
        t.setDaemon(true);
        t.start();
        return t;
    }

    private static boolean waitForPort(int port, long timeoutMs, Process proc) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline && proc.isAlive()) {
            if (Socks5.portOpen(port)) return true;
            sleep(200);
        }
        return false;
    }

    /** SIGTERM, then SIGKILL after a grace period, so the port is really free afterwards. */
    void stop() {
        Process p = process;
        confirmed = false;
        process = null;
        if (p == null) return;
        try {
            p.destroy();
            if (!p.waitFor(STOP_GRACE_MS, TimeUnit.MILLISECONDS)) {
                VpnLog.w(label + ": SIGTERM ignored, SIGKILL");
                p.destroyForcibly();
                p.waitFor(STOP_GRACE_MS, TimeUnit.MILLISECONDS);
            }
        } catch (InterruptedException e) {
            p.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }

    static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
