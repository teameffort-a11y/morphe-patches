package app.morphe.extension.edgevpn;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Runs the browser VPN: simple WARP (`usque socks`) or the chain (`usque chain`: WARP1 ->
 * WireGuard -> WARP2), both a SOCKS5 proxy on 127.0.0.1 that Chromium is pointed at.
 *
 * The mode is fixed for the life of the Edge process ([session]), because Chromium read the
 * proxy port from its command line at startup; SNI, transport and flag changes apply on a
 * tunnel restart. A dead usque is restarted with backoff, and a watchdog rebuilds a tunnel
 * whose port is open but carries nothing.
 */
public final class Tunnel {
    public static final String WARP_CONFIG = "config.json";
    public static final String EXIT_CONFIG = "config_exit.json";
    public static final String WG_CONFIG = "wg0.conf";

    private static final List<String> WARP_CORE_FLAGS = Arrays.asList("bind", "port", "config");
    private static final List<String> CHAIN_CORE_FLAGS = Arrays.asList("bind", "port", "config", "wg", "exit-config");
    private static final long WARP_START_TIMEOUT_MS = 8_000L;
    private static final long CHAIN_START_TIMEOUT_MS = 15_000L;
    private static final long WATCHDOG_PERIOD_S = 60L;
    private static final int PROBE_FAILURES_BEFORE_RESTART = 3;
    private static final long MAX_BACKOFF_MS = 30_000L;
    private static final int MAX_FLAG_RETRIES = 3;
    private static final long REGISTER_TIMEOUT_S = 60L;

    private static final Tunnel INSTANCE = new Tunnel();

    public static Tunnel get() {
        return INSTANCE;
    }

    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> daemon(r, "edgevpn-worker"));
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "edgevpn-timer"));
    private final UsqueProcess warp = new UsqueProcess("warp");
    private final UsqueProcess chain = new UsqueProcess("chain");

    private volatile Context ctx;
    private volatile String session;
    private volatile boolean starting;
    private volatile String lastError = "";
    private int restartFailures;
    private int probeFailures;
    private boolean watchdogScheduled;

    private Tunnel() {
        warp.setOnUnexpectedDeath(this::scheduleRestart);
        chain.setOnUnexpectedDeath(this::scheduleRestart);
    }

    private static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }

    // ── lifecycle ───────────────────────────────────────────────────────────

    /** Called once per Edge (browser) process when routing is on: fixes the mode and starts the tunnel. */
    public synchronized void startSession(Context context) {
        ctx = context;
        if (session == null) session = VpnSettings.get(context).mode();
        worker.execute(this::startOrRestart);
        if (!watchdogScheduled) {
            watchdogScheduled = true;
            timer.scheduleWithFixedDelay(() -> worker.execute(this::watchdogTick), WATCHDOG_PERIOD_S, WATCHDOG_PERIOD_S, TimeUnit.SECONDS);
        }
    }

    /** True once a session exists (Edge was started with routing on). */
    public boolean hasSession() {
        return session != null;
    }

    public String sessionMode() {
        return session;
    }

    /** Hard restart of the session's tunnel with the current SNI/transport/flags; [done] gets the result. */
    public void restartAsync(Context context, java.util.function.Consumer<Boolean> done) {
        ctx = context;
        worker.execute(() -> {
            UsqueProcess p = current();
            if (p != null) p.stop();
            boolean ok = session != null && startOrRestart();
            if (done != null) done.accept(ok);
        });
    }

    /** Stops every usque this process started (before an Edge restart). */
    public void stopAll() {
        warp.stop();
        chain.stop();
    }

    private UsqueProcess current() {
        if (session == null) return null;
        return VpnSettings.MODE_CHAIN.equals(session) ? chain : warp;
    }

    private void scheduleRestart() {
        long delay;
        synchronized (this) {
            delay = Math.min(MAX_BACKOFF_MS, 1000L << Math.min(restartFailures, 5));
        }
        VpnLog.w("tunnel: restarting in " + delay + " ms");
        timer.schedule(() -> worker.execute(this::startOrRestart), delay, TimeUnit.MILLISECONDS);
    }

    private void watchdogTick() {
        Context c = ctx;
        UsqueProcess p = current();
        if (c == null || p == null || starting) return;
        int port = port(c);
        if (!p.isAlive()) {
            VpnLog.w("watchdog: usque not running, starting it");
            startOrRestart();
            return;
        }
        if (Socks5.tunnelAlive(port)) {
            probeFailures = 0;
            synchronized (this) {
                restartFailures = 0;
            }
            return;
        }
        probeFailures++;
        VpnLog.w("watchdog: tunnel probe failed (" + probeFailures + "/" + PROBE_FAILURES_BEFORE_RESTART + ")");
        if (probeFailures >= PROBE_FAILURES_BEFORE_RESTART) {
            probeFailures = 0;
            p.stop();
            startOrRestart();
        }
    }

    private int port(Context c) {
        VpnSettings s = VpnSettings.get(c);
        return VpnSettings.MODE_CHAIN.equals(session) ? s.chainPort() : s.warpPort();
    }

    // ── start ───────────────────────────────────────────────────────────────

    /** Runs on [worker]. Starts the session's mode unless it is already up. */
    private boolean startOrRestart() {
        Context c = ctx;
        UsqueProcess p = current();
        if (c == null || p == null) return false;
        boolean isChain = p == chain;
        UsqueProcess other = isChain ? warp : chain;
        other.stop();
        int port = port(c);
        if (p.isAlive() && Socks5.portOpen(port)) return true;
        starting = true;
        try {
            p.stop();
            killOrphans(c);
            waitPortFree(port);
            boolean ok = isChain ? startChain(c, p, port) : startWarp(c, p, port);
            synchronized (this) {
                restartFailures = ok ? 0 : restartFailures + 1;
            }
            lastError = ok ? "" : p.output.lastError();
            if (!ok && lastError.isEmpty()) lastError = "usque did not open its SOCKS port";
            if (!ok) scheduleRestart();
            return ok;
        } catch (Exception e) {
            VpnLog.e("tunnel: start failed", e);
            lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
            scheduleRestart();
            return false;
        } finally {
            starting = false;
        }
    }

    private boolean startWarp(Context c, UsqueProcess p, int port) throws Exception {
        File bin = verifiedBinary(c, p);
        if (bin == null) return false;
        byte[] config = KeyVault.read(c, WARP_CONFIG);
        if (config == null) {
            p.output.add("error: WARP keys missing or unreadable, register again");
            return false;
        }
        Map<String, byte[]> keys = new LinkedHashMap<>();
        keys.put(WARP_CONFIG, config);
        try {
            VpnSettings s = VpnSettings.get(c);
            return launch(c, p, bin, "socks", WARP_CORE_FLAGS, keys, port, WARP_START_TIMEOUT_MS,
                    paths -> TunnelArgs.warp(s, paths));
        } finally {
            Arrays.fill(config, (byte) 0);
        }
    }

    private boolean startChain(Context c, UsqueProcess p, int port) throws Exception {
        File bin = verifiedBinary(c, p);
        if (bin == null) return false;
        Map<String, byte[]> keys = new LinkedHashMap<>();
        for (String name : new String[]{WARP_CONFIG, EXIT_CONFIG, WG_CONFIG}) {
            byte[] data = KeyVault.read(c, name);
            if (data == null) {
                for (byte[] k : keys.values()) Arrays.fill(k, (byte) 0);
                p.output.add("error: chain keys missing or unreadable (" + name + "), register / load them again");
                return false;
            }
            keys.put(name, data);
        }
        try {
            VpnSettings s = VpnSettings.get(c);
            return launch(c, p, bin, "chain", CHAIN_CORE_FLAGS, keys, port, CHAIN_START_TIMEOUT_MS,
                    paths -> TunnelArgs.chain(s, paths));
        } finally {
            for (byte[] k : keys.values()) Arrays.fill(k, (byte) 0);
        }
    }

    private interface ArgsBuilder {
        List<String> build(Map<String, String> paths);
    }

    /**
     * Keys through stdin (--secrets-stdin) with the flags this binary takes; a flag it still
     * refuses is dropped and retried; a binary without --secrets-stdin gets wiped scratch files.
     */
    private boolean launch(Context c, UsqueProcess p, File bin, String sub, List<String> mustHave,
                           Map<String, byte[]> keys, int port, long timeout, ArgsBuilder args) throws Exception {
        UsqueFlags flags = UsqueBinary.flags(bin, sub, mustHave);
        if (flags == null) VpnLog.w(p.label + ": could not read `" + sub + " --help`, passing flags unchecked");
        boolean legacy = flags != null && !flags.contains("secrets-stdin");
        if (!legacy) {
            List<String> dropped = new ArrayList<>();
            for (int attempt = 1; attempt <= MAX_FLAG_RETRIES; attempt++) {
                List<String> all = new ArrayList<>(args.build(null));
                all.add(TunnelArgs.SECRETS_STDIN_FLAG);
                List<String> argv = supported(p, UsqueOutput.without(all, dropped), flags);
                byte[] bundle = keyBundle(keys);
                boolean ok;
                try {
                    ok = p.spawn(bin, argv, bundle, port, timeout);
                } finally {
                    Arrays.fill(bundle, (byte) 0);
                }
                String refused = p.output.rejectedFlag();
                if (ok || refused == null) return ok;
                if (TunnelArgs.SECRETS_STDIN_FLAG.equals(refused)) {
                    legacy = true;
                    break;
                }
                dropped.add(refused);
                VpnLog.w(p.label + ": libusque.so refused " + refused + ", retrying without it");
            }
            if (!legacy) return false;
        }
        VpnLog.w(p.label + ": libusque.so has no --secrets-stdin, using wiped scratch files");
        Map<String, File> files = new LinkedHashMap<>();
        try {
            Map<String, String> paths = new LinkedHashMap<>();
            for (Map.Entry<String, byte[]> e : keys.entrySet()) {
                File f = KeyVault.scratchFile(c, e.getKey());
                Files.write(f.toPath(), e.getValue());
                files.put(e.getKey(), f);
                paths.put(e.getKey(), f.getAbsolutePath());
            }
            List<String> all = args.build(paths);
            List<String> argv = flags != null ? supported(p, all, flags) : UsqueOutput.withoutNewerFlags(all);
            return p.spawn(bin, argv, null, port, timeout);
        } finally {
            for (File f : files.values()) KeyVault.wipe(f);
        }
    }

    private static List<String> supported(UsqueProcess p, List<String> args, UsqueFlags flags) {
        if (flags == null) return args;
        UsqueFlags.Filtered r = flags.supportedOnly(args);
        if (!r.dropped.isEmpty()) {
            VpnLog.w(p.label + ": this libusque.so does not take " + String.join(" ", r.dropped) + " (left out)");
        }
        return r.kept;
    }

    /** {"config":…, "exit_config":…, "wg":"…"} built from bytes so the keys never become Strings. */
    static byte[] keyBundle(Map<String, byte[]> keys) {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        put(buf, "{\"config\":");
        buf.write(keys.get(WARP_CONFIG), 0, keys.get(WARP_CONFIG).length);
        byte[] exit = keys.get(EXIT_CONFIG);
        if (exit != null) {
            put(buf, ",\"exit_config\":");
            buf.write(exit, 0, exit.length);
        }
        byte[] wg = keys.get(WG_CONFIG);
        if (wg != null) {
            put(buf, ",\"wg\":");
            jsonString(buf, wg);
        }
        put(buf, "}");
        return buf.toByteArray();
    }

    private static void put(ByteArrayOutputStream b, String s) {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        b.write(bytes, 0, bytes.length);
    }

    private static void jsonString(ByteArrayOutputStream out, byte[] text) {
        out.write('"');
        for (byte by : text) {
            int c = by & 0xFF;
            if (c == '"' || c == '\\') {
                out.write('\\');
                out.write(c);
            } else if (c == '\n') {
                out.write('\\');
                out.write('n');
            } else if (c == '\r') {
                out.write('\\');
                out.write('r');
            } else if (c == '\t') {
                out.write('\\');
                out.write('t');
            } else if (c < 0x20) {
                put(out, String.format(Locale.ROOT, "\\u%04x", c));
            } else {
                out.write(c);
            }
        }
        out.write('"');
    }

    private File verifiedBinary(Context c, UsqueProcess p) {
        UsqueBinary.Check check = UsqueBinary.check(c);
        VpnLog.i(p.label + ": binary " + check.describe());
        if (check.status == UsqueBinary.Status.OK) return check.file;
        p.output.clear();
        p.output.add("error: " + check.reason());
        return null;
    }

    /** A usque of ours left from an Edge process that was killed (e.g. by the restart) holds the port. */
    private static void killOrphans(Context c) {
        String bin = UsqueBinary.file(c).getAbsolutePath();
        File[] procs = new File("/proc").listFiles();
        if (procs == null) return;
        int self = android.os.Process.myPid();
        for (File d : procs) {
            String name = d.getName();
            if (!name.matches("\\d+")) continue;
            try {
                int pid = Integer.parseInt(name);
                if (pid == self) continue;
                // argv[0] is our binary and argv[1] a tunnel subcommand (never a running `register`).
                String[] argv = new String(Files.readAllBytes(new File(d, "cmdline").toPath()), StandardCharsets.UTF_8).split("\u0000");
                if (argv.length > 1 && argv[0].equals(bin) && ("socks".equals(argv[1]) || "chain".equals(argv[1]))) {
                    VpnLog.w("tunnel: killing orphan usque pid " + pid);
                    android.os.Process.killProcess(pid);
                }
            } catch (Exception ignored) {
                // Other users' processes are not readable; skip.
            }
        }
    }

    private static void waitPortFree(int port) {
        long deadline = System.currentTimeMillis() + 2_000L;
        while (System.currentTimeMillis() < deadline && Socks5.portOpen(port)) UsqueProcess.sleep(100);
    }

    // ── registration ────────────────────────────────────────────────────────

    /** `usque register --accept-tos` into a scratch file, sealed as [name]. Blocking: call off the main thread. */
    public boolean register(Context c, String name) {
        File scratch = KeyVault.scratchFile(c, name);
        try {
            UsqueBinary.Check check = UsqueBinary.check(c);
            if (check.status != UsqueBinary.Status.OK) {
                lastError = check.reason();
                return false;
            }
            ProcessBuilder pb = new ProcessBuilder(check.file.getAbsolutePath(), "register", "--accept-tos", "-c",
                    scratch.getAbsolutePath()).redirectErrorStream(true);
            pb.environment().put("GODEBUG", "vgetrandom=off");
            Process proc = pb.start();
            proc.getOutputStream().close();
            // Read on a side thread so the timeout below holds even if usque hangs on the network.
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Thread reader = new Thread(() -> {
                try {
                    byte[] b = UsqueBinary.readAll(proc.getInputStream());
                    synchronized (out) {
                        out.write(b, 0, b.length);
                    }
                } catch (java.io.IOException ignored) {
                    // Closed with the process.
                }
            }, "edgevpn-register");
            reader.setDaemon(true);
            reader.start();
            boolean finished = proc.waitFor(REGISTER_TIMEOUT_S, TimeUnit.SECONDS);
            if (!finished) proc.destroyForcibly();
            reader.join(2_000);
            int exit = finished ? proc.exitValue() : -1;
            String text;
            synchronized (out) {
                text = out.toString("UTF-8");
            }
            for (String line : text.split("\n")) if (!line.trim().isEmpty()) VpnLog.i("register " + name + ": " + line);
            boolean ok = exit == 0 && scratch.length() > 0 && KeyVault.adopt(c, scratch, name);
            VpnLog.i("register " + name + ": exit=" + exit + " ok=" + ok);
            if (!ok) lastError = "registration failed (exit " + exit + "), see the log";
            return ok;
        } catch (Exception e) {
            VpnLog.e("register " + name + " failed", e);
            lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
            return false;
        } finally {
            KeyVault.wipe(scratch);
        }
    }

    // ── status ──────────────────────────────────────────────────────────────

    public boolean isRunning() {
        UsqueProcess p = current();
        return starting || (p != null && p.isAlive());
    }

    public boolean isStarting() {
        return starting;
    }

    public String lastError() {
        return lastError;
    }

    /** The command line the next start will use (keys shown as "-", they go through stdin). */
    public static String effectiveCommand(VpnSettings s, String mode) {
        List<String> argv = new ArrayList<>(VpnSettings.MODE_CHAIN.equals(mode) ? TunnelArgs.chain(s, null) : TunnelArgs.warp(s, null));
        argv.add(TunnelArgs.SECRETS_STDIN_FLAG);
        return UsqueBinary.NAME + " " + String.join(" ", argv);
    }

}
