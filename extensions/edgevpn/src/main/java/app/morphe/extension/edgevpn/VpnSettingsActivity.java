package app.morphe.extension.edgevpn;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The browser VPN's settings, opened from the "Browser VPN" launcher icon, the browser's long-press
 * shortcut. Built in code: an extension adds classes to the app, not resources.
 */
public final class VpnSettingsActivity extends Activity {
    private static final long REFRESH_MS = 1_500L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private VpnSettings settings;
    private boolean binding;
    private int pad;

    private TextView statusView;
    private TextView traceView;
    private LinearLayout restartBanner;
    private Switch enabledSwitch;
    private RadioGroup modeGroup;
    private RadioGroup transportGroup;
    private TextView warpKeysView;
    private TextView exitKeysView;
    private TextView wgKeysView;
    private TextView mtuView;
    private TextView commandView;
    private Switch dnsSwitch;
    private Switch webrtcSwitch;
    private Switch javaSwitch;
    private Switch buttonSwitch;
    private TextView crashView;
    private LinearLayout crashRow;
    private LinearLayout chainSection;

    private final Runnable refresher = new Runnable() {
        @Override
        public void run() {
            refreshStatus();
            main.postDelayed(this, REFRESH_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(android.R.style.Theme_DeviceDefault_DayNight);
        super.onCreate(savedInstanceState);
        VpnLog.init(this);
        settings = VpnSettings.get(this);
        pad = dp(16);
        setTitle("Browser VPN");
        setContentView(build());
        bind();
    }

    @Override
    protected void onResume() {
        super.onResume();
        bind();
        main.post(refresher);
    }

    @Override
    protected void onPause() {
        super.onPause();
        main.removeCallbacks(refresher);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
    }

    // ── layout ──────────────────────────────────────────────────────────────

    private View build() {
        LinearLayout root = column();
        root.setPadding(pad, pad, pad, pad * 2);

        root.addView(text("Browser VPN", 22, true));
        root.addView(text("Routes only this browser's traffic through Cloudflare WARP (usque, MASQUE) or a "
                + "WARP → WireGuard → WARP chain, via a private SOCKS5 port. No system VPN is used.", 14, false));

        statusView = text("", 16, true);
        statusView.setPadding(0, pad, 0, 0);
        root.addView(statusView);
        traceView = text("", 13, false);
        root.addView(traceView);
        root.addView(row(
                button("Test connection", v -> testConnection()),
                button("Restart tunnel", v -> restartTunnel())));

        restartBanner = column();
        restartBanner.setPadding(0, pad / 2, 0, pad / 2);
        restartBanner.addView(text("Restart the browser to apply the VPN on/off, mode or leak-protection change.", 14, true));
        restartBanner.addView(button("Restart the browser now", v -> RestartActivity.restartEdge(this)));
        root.addView(restartBanner);

        enabledSwitch = toggle("Route the browser through the VPN", (b, on) -> onEnabledChanged(on));
        root.addView(enabledSwitch);

        root.addView(header("Mode"));
        modeGroup = new RadioGroup(this);
        modeGroup.addView(radio(1, "WARP — one hop (usque socks)"));
        modeGroup.addView(radio(2, "Chain — WARP → WireGuard → WARP (usque chain)"));
        modeGroup.setOnCheckedChangeListener((g, id) -> {
            if (binding) return;
            settings.edit().mode(id == 2 ? VpnSettings.MODE_CHAIN : VpnSettings.MODE_WARP).commit();
            bind();
        });
        root.addView(modeGroup);

        root.addView(header("Transport (WARP / chain WARP1)"));
        transportGroup = new RadioGroup(this);
        transportGroup.addView(radio(1, "HTTP/2 over TCP 443 (default)"));
        transportGroup.addView(radio(2, "QUIC / HTTP/3 over UDP 443"));
        transportGroup.setOnCheckedChangeListener((g, id) -> {
            if (binding) return;
            settings.edit().transport(id == 2 ? VpnSettings.TRANSPORT_QUIC : VpnSettings.TRANSPORT_H2).commit();
            tunnelSettingChanged();
        });
        root.addView(transportGroup);

        root.addView(header("WARP identity"));
        warpKeysView = text("", 14, false);
        root.addView(warpKeysView);
        root.addView(row(
                button("Register", v -> register(Tunnel.WARP_CONFIG, "WARP")),
                button("Edit", v -> editIdentity(Tunnel.WARP_CONFIG, "WARP config.json")),
                button("Delete", v -> deleteKeys(Tunnel.WARP_CONFIG, "the WARP identity"))));
        root.addView(button("SNI (WARP): edit", v -> editSni(false)));

        chainSection = column();
        chainSection.addView(header("Chain"));
        chainSection.addView(text("WARP1 is the WARP identity above. The exit (WARP2) is a second identity.", 13, false));
        wgKeysView = text("", 14, false);
        chainSection.addView(wgKeysView);
        chainSection.addView(row(
                button("Paste / edit wg0.conf", v -> editWg()),
                button("Delete", v -> deleteKeys(Tunnel.WG_CONFIG, "wg0.conf"))));
        exitKeysView = text("", 14, false);
        chainSection.addView(exitKeysView);
        chainSection.addView(row(
                button("Register exit", v -> register(Tunnel.EXIT_CONFIG, "exit WARP")),
                button("Edit", v -> editIdentity(Tunnel.EXIT_CONFIG, "exit config_exit.json")),
                button("Delete", v -> deleteKeys(Tunnel.EXIT_CONFIG, "the exit identity"))));
        chainSection.addView(row(
                button("WARP1 SNI", v -> editSni(false)),
                button("Exit SNI", v -> editSni(true))));
        mtuView = text("", 13, false);
        chainSection.addView(mtuView);
        root.addView(chainSection);

        root.addView(header("Advanced: libusque.so flags"));
        root.addView(row(
                button("WARP", v -> editFlags(null)),
                button("Chain WARP1", v -> editFlags(TunnelArgs.Hop.WARP1))));
        root.addView(row(
                button("Chain wg0", v -> editFlags(TunnelArgs.Hop.WG)),
                button("Chain WARP2", v -> editFlags(TunnelArgs.Hop.WARP2))));
        commandView = text("", 12, false);
        commandView.setTypeface(Typeface.MONOSPACE);
        commandView.setTextIsSelectable(true);
        root.addView(commandView);

        root.addView(header("In the browser"));
        buttonSwitch = toggle("Show the VPN button in the browser window", (b, on) -> {
            if (!binding) settings.edit().showBrowserButton(on).commit();
        });
        root.addView(buttonSwitch);

        root.addView(header("Leak protection (restart the browser to apply)"));
        dnsSwitch = toggle("Block local DNS (names resolve only in the tunnel)", (b, on) -> {
            if (!binding) settings.edit().blockLocalDns(on).commit();
            bindBanner();
        });
        webrtcSwitch = toggle("WebRTC: no UDP outside the proxy", (b, on) -> {
            if (!binding) settings.edit().webrtcProtection(on).commit();
            bindBanner();
        });
        javaSwitch = toggle("Also route the browser's own background requests", (b, on) -> {
            if (!binding) settings.edit().routeJavaTraffic(on).commit();
            bindBanner();
        });
        root.addView(dnsSwitch);
        root.addView(webrtcSwitch);
        root.addView(javaSwitch);

        root.addView(header("Diagnostics"));
        crashView = text("", 12, false);
        crashView.setTypeface(Typeface.MONOSPACE);
        crashView.setTextIsSelectable(true);
        crashRow = row(
                button("Copy last crash", v -> {
                    String c = CrashGuard.lastCrash(this);
                    if (c == null) return;
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Browser crash", c));
                    toast("Copied — paste it to whoever is helping you");
                }),
                button("Clear", v -> {
                    CrashGuard.clearLastCrash(this);
                    bind();
                }));
        root.addView(crashView);
        root.addView(crashRow);
        root.addView(row(
                button("Show log", v -> showLog()),
                button("Clear log", v -> {
                    VpnLog.clear();
                    toast("Log cleared");
                })));
        TextView bin = text(UsqueBinary.check(this).describe(), 12, false);
        bin.setTextIsSelectable(true);
        root.addView(bin);

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(root);
        return scroll;
    }

    // ── state → views ───────────────────────────────────────────────────────

    private void bind() {
        if (statusView == null) return;
        binding = true;
        try {
            enabledSwitch.setChecked(settings.enabled());
            modeGroup.check(settings.isChain() ? 2 : 1);
            transportGroup.check(settings.useHttp2() ? 1 : 2);
            dnsSwitch.setChecked(settings.blockLocalDns());
            webrtcSwitch.setChecked(settings.webrtcProtection());
            javaSwitch.setChecked(settings.routeJavaTraffic());
            buttonSwitch.setChecked(settings.showBrowserButton());
        } finally {
            binding = false;
        }
        chainSection.setVisibility(settings.isChain() ? View.VISIBLE : View.GONE);
        String crash = CrashGuard.lastCrash(this);
        crashView.setVisibility(crash == null ? View.GONE : View.VISIBLE);
        crashRow.setVisibility(crash == null ? View.GONE : View.VISIBLE);
        if (crash != null) {
            String[] lines = crash.split("\n");
            StringBuilder head = new StringBuilder("Last crash:\n");
            for (int i = 0; i < Math.min(14, lines.length); i++) head.append(lines[i]).append('\n');
            crashView.setText(head.toString());
        }
        warpKeysView.setText(keyLine(Tunnel.WARP_CONFIG, "WARP identity", "SNI " + settings.warpSni()));
        exitKeysView.setText(keyLine(Tunnel.EXIT_CONFIG, "Exit identity (WARP2)", "SNI " + settings.chainExitSni()));
        wgKeysView.setText(keyLine(Tunnel.WG_CONFIG, "wg0.conf", null));
        io.execute(() -> {
            String wg = settings.isChain() ? readPlainWgForMtu() : null;
            String plan = TunnelArgs.mtuPlan(settings, wg);
            String cmd = Tunnel.effectiveCommand(settings, settings.mode());
            main.post(() -> {
                if (isFinishing()) return;
                mtuView.setText("MTU: " + plan);
                commandView.setText(cmd);
            });
        });
        bindBanner();
        refreshStatus();
    }

    private String keyLine(String name, String label, String extra) {
        boolean has = Keys.has(this, name);
        boolean damaged = has && KeyVault.damaged(this, name);
        String s = label + ": " + (damaged ? "saved but cannot be unlocked — register / paste again" : has ? "ready" : "not set");
        return extra == null ? s : s + "  ·  " + extra;
    }

    // MTU summary only needs MTU/Endpoint, never the keys; read and drop the secrets at once.
    private String readPlainWgForMtu() {
        String hidden = Keys.readHidden(this, Tunnel.WG_CONFIG);
        return hidden == null ? "" : hidden;
    }

    private void bindBanner() {
        restartBanner.setVisibility(VpnControl.restartNeeded(this) ? View.VISIBLE : View.GONE);
    }

    private void refreshStatus() {
        if (statusView == null) return;
        statusView.setText(VpnControl.describe(this, VpnControl.state(this)));
    }

    // ── actions ─────────────────────────────────────────────────────────────

    private void onEnabledChanged(boolean on) {
        if (binding) return;
        VpnControl.setEnabled(this, on, ok -> {
            if (!ok) {
                binding = true;
                enabledSwitch.setChecked(!on);
                binding = false;
            }
            bind();
        });
    }

    private void tunnelSettingChanged() {
        bind();
        if (EdgeVpn.routed()) restartTunnel();
    }

    private void restartTunnel() {
        if (!EdgeVpn.routed()) {
            toast("The VPN is not active in this browser session.");
            return;
        }
        toast("Restarting the tunnel…");
        Tunnel.get().restartAsync(this, ok -> main.post(() -> {
            if (isFinishing()) return;
            toast(ok ? "Tunnel up" : "Tunnel did not come up: " + Tunnel.get().lastError());
            refreshStatus();
        }));
    }

    private void testConnection() {
        if (!EdgeVpn.routed()) {
            toast("The VPN is not active in this browser session.");
            return;
        }
        traceView.setText("Testing…");
        int port = settings.activePort();
        io.execute(() -> {
            long t0 = System.currentTimeMillis();
            String trace = Socks5.exitTrace(port);
            long ms = System.currentTimeMillis() - t0;
            main.post(() -> {
                if (!isFinishing()) traceView.setText("Exit: " + trace + "  (" + ms + " ms)");
            });
        });
    }

    private void register(String name, String label) {
        if (Keys.has(this, name)) {
            new AlertDialog.Builder(this)
                    .setTitle("Register a new " + label + " identity?")
                    .setMessage("The current one is replaced once the new one exists. Cloudflare may rate-limit repeated registrations.")
                    .setPositiveButton("Register", (d, w) -> registerThen(name, label, null))
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        } else {
            registerThen(name, label, null);
        }
    }

    private void registerThen(String name, String label, Runnable after) {
        AlertDialog progress = new AlertDialog.Builder(this)
                .setTitle("Registering " + label)
                .setMessage("Talking to Cloudflare…")
                .setCancelable(false)
                .show();
        io.execute(() -> {
            boolean ok = Tunnel.get().register(getApplicationContext(), name);
            main.post(() -> {
                if (isFinishing()) return;
                progress.dismiss();
                toast(ok ? label + " registered" : "Registration failed: " + Tunnel.get().lastError());
                if (ok && after != null) after.run();
                if (ok) tunnelSettingChanged();
                else bind();
            });
        });
    }

    private void deleteKeys(String name, String what) {
        new AlertDialog.Builder(this)
                .setTitle("Delete " + what + "?")
                .setMessage("The keys are wiped from this phone.")
                .setPositiveButton("Delete", (d, w) -> {
                    KeyVault.delete(this, name);
                    bind();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void editIdentity(String name, String title) {
        String hidden = Keys.readHidden(this, name);
        if (hidden == null) {
            toast("These keys cannot be unlocked; register again.");
            return;
        }
        if (hidden.isEmpty()) {
            toast("Nothing registered yet.");
            return;
        }
        editText(title + " (keys hidden)", hidden, true, text -> Keys.saveIdentity(this, name, text));
    }

    private void editWg() {
        String hidden = Keys.readHidden(this, Tunnel.WG_CONFIG);
        if (hidden == null) hidden = "";
        editText("wg0.conf (keys hidden)", hidden, true, text -> Keys.saveWg(this, text));
    }

    private void editSni(boolean exit) {
        String current = exit ? settings.chainExitSni() : settings.isChain() ? settings.chainWarp1Sni() : settings.warpSni();
        String title = exit ? "Exit (WARP2) SNI" : settings.isChain() ? "WARP1 SNI" : "WARP SNI";
        editText(title, current, false, text -> {
            String v = text.trim();
            if (!TunnelArgs.isValidSni(v)) return "Use a host name (letters, digits, dots, hyphens).";
            VpnSettings.Editor e = settings.edit();
            if (exit) e.chainExitSni(v);
            else if (settings.isChain()) e.chainWarp1Sni(v);
            else e.warpSni(v);
            e.commit();
            return null;
        });
    }

    private void editFlags(TunnelArgs.Hop hop) {
        String def;
        String current;
        String title;
        if (hop == null) {
            def = TunnelArgs.DEFAULT_WARP_ARGS;
            current = TunnelArgs.warpFlags(settings);
            title = "WARP flags";
        } else {
            def = hop == TunnelArgs.Hop.WARP1 ? TunnelArgs.DEFAULT_WARP1_ARGS
                    : hop == TunnelArgs.Hop.WG ? TunnelArgs.DEFAULT_WG_ARGS : TunnelArgs.DEFAULT_WARP2_ARGS;
            current = TunnelArgs.hopFlags(settings, hop);
            title = "Chain " + hop + " flags";
        }
        editText(title + " (blank = default; transport toggle adds/removes --http2)", current, true, text -> {
            TunnelArgs.Check check = hop == null ? TunnelArgs.validateWarp(text) : TunnelArgs.validateHop(hop, text);
            switch (check) {
                case CORE_FLAG:
                    return "Port, bind address and key files are set by the app; leave them out.";
                case WRONG_HOP_FLAG:
                    return "This hop only takes " + (hop == TunnelArgs.Hop.WG ? "--wg-*" : hop == TunnelArgs.Hop.WARP2 ? "--exit-*" : "WARP1 (non --wg-/--exit-)") + " flags.";
                case SUBCOMMAND:
                    return "Leave out the subcommand (socks / chain).";
                default:
                    break;
            }
            String v = TunnelArgs.normalize(text, def);
            VpnSettings.Editor e = settings.edit();
            if (hop == null) e.warpArgs(v);
            else if (hop == TunnelArgs.Hop.WARP1) e.chainWarp1Args(v);
            else if (hop == TunnelArgs.Hop.WG) e.chainWgArgs(v);
            else e.chainWarp2Args(v);
            e.commit();
            return null;
        });
    }

    private interface Saver {
        /** Null when saved, else the error to show (the dialog stays open). */
        String save(String text);
    }

    private void editText(String title, String initial, boolean multiline, Saver saver) {
        EditText input = new EditText(this);
        input.setText(initial);
        input.setTypeface(Typeface.MONOSPACE);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                | (multiline ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        if (multiline) {
            input.setMinLines(4);
            input.setGravity(Gravity.TOP | Gravity.START);
        }
        LinearLayout box = column();
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(input);
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(box)
                .setPositiveButton("Save", null)
                .setNegativeButton(android.R.string.cancel, null)
                .show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String text = input.getText().toString();
            io.execute(() -> {
                String err = saver.save(text);
                main.post(() -> {
                    if (isFinishing()) return;
                    if (err != null) {
                        input.setError(err);
                        return;
                    }
                    d.dismiss();
                    toast("Saved");
                    tunnelSettingChanged();
                });
            });
        });
    }

    private void showLog() {
        io.execute(() -> {
            String log = VpnLog.read();
            main.post(() -> {
                if (isFinishing()) return;
                TextView tv = text(log, 11, false);
                tv.setTypeface(Typeface.MONOSPACE);
                tv.setTextIsSelectable(true);
                tv.setPadding(pad, pad / 2, pad, pad / 2);
                ScrollView sv = new ScrollView(this);
                sv.addView(tv);
                sv.post(() -> sv.fullScroll(View.FOCUS_DOWN));
                new AlertDialog.Builder(this)
                        .setTitle("VPN log (no keys)")
                        .setView(sv)
                        .setPositiveButton("Copy", (dd, w) -> {
                            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Edge VPN log", log));
                            toast("Copied");
                        })
                        .setNegativeButton("Close", null)
                        .show();
            });
        });
    }

    // ── view helpers ────────────────────────────────────────────────────────

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row(View... views) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        for (View v : views) {
            l.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        return l;
    }

    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(2), 0, dp(2));
        return t;
    }

    private TextView header(String s) {
        TextView t = text(s, 15, true);
        t.setPadding(0, pad, 0, dp(4));
        return t;
    }

    private Button button(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    private Switch toggle(String label, CompoundButton.OnCheckedChangeListener l) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setPadding(0, dp(8), 0, dp(8));
        s.setOnCheckedChangeListener(l);
        return s;
    }

    private RadioButton radio(int id, String label) {
        RadioButton r = new RadioButton(this);
        r.setId(id);
        r.setText(label);
        return r;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}
