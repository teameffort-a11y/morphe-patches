package app.morphe.extension.edgevpn;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Opera-style VPN button inside the browser window: a small draggable pill on the screen
 * edge, green when connected, amber while connecting or reconnecting, grey when off. Tap it
 * for a quick panel (on/off, status, test, restart, settings).
 *
 * Attached through ActivityLifecycleCallbacks to the browser's tabbed activity, so it needs
 * no hooks into the browser's obfuscated toolbar code. Hidden in fullscreen (video) and
 * when turned off in the settings.
 */
final class VpnButton implements Application.ActivityLifecycleCallbacks {
    private static final String VIEW_TAG = "edgevpn_button";
    private static final long REFRESH_MS = 2_000L;
    private static final long ATTACH_DELAY_MS = 2_500L;
    private static final int GREEN = 0xFF2E7D32;
    private static final int AMBER = 0xFFF9A825;
    private static final int GREY = 0xFF616161;
    private static final int RED = 0xFFC62828;

    private static volatile boolean installed;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<Activity, Runnable> refreshers = new WeakHashMap<>();

    static void install(Application app) {
        if (installed) return;
        installed = true;
        app.registerActivityLifecycleCallbacks(new VpnButton());
    }

    static boolean isBrowserWindow(Activity a) {
        return a.getClass().getName().contains("ChromeTabbedActivity");
    }

    // ── lifecycle ───────────────────────────────────────────────────────────

    @Override
    public void onActivityResumed(Activity a) {
        try {
            if (!isBrowserWindow(a)) return;
            stop(a);
            // Start late, once the browser has drawn its window: never during its startup.
            Runnable r = new Runnable() {
                private TextView pill;

                @Override
                public void run() {
                    try {
                        if (a.isFinishing() || a.isDestroyed()) return;
                        if (pill == null) {
                            if (!a.hasWindowFocus()) {
                                main.postDelayed(this, 500L);
                                return;
                            }
                            pill = attach(a);
                            if (pill == null) return;
                        }
                        update(a, pill);
                    } catch (Throwable t) {
                        VpnLog.w("button: " + t);
                        return;
                    }
                    main.postDelayed(this, REFRESH_MS);
                }
            };
            refreshers.put(a, r);
            main.postDelayed(r, ATTACH_DELAY_MS);
        } catch (Throwable t) {
            VpnLog.e("button: cannot attach", t);
        }
    }

    @Override
    public void onActivityPaused(Activity a) {
        stop(a);
    }

    @Override
    public void onActivityDestroyed(Activity a) {
        stop(a);
    }

    @Override public void onActivityCreated(Activity a, Bundle b) { }
    @Override public void onActivityStarted(Activity a) { }
    @Override public void onActivityStopped(Activity a) { }
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }

    private void stop(Activity a) {
        Runnable r = refreshers.remove(a);
        if (r != null) main.removeCallbacks(r);
    }

    // ── the pill ────────────────────────────────────────────────────────────

    private TextView attach(Activity a) {
        // The activity's content area (a FrameLayout), not the window's decor view.
        View content = a.findViewById(android.R.id.content);
        if (!(content instanceof FrameLayout)) {
            VpnLog.w("button: no FrameLayout content area, not attached");
            return null;
        }
        ViewGroup decor = (ViewGroup) content;
        View existing = decor.findViewWithTag(VIEW_TAG);
        if (existing instanceof TextView) return (TextView) existing;

        TextView pill = new TextView(a);
        pill.setTag(VIEW_TAG);
        pill.setText("VPN");
        pill.setTextColor(Color.WHITE);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        pill.setTypeface(Typeface.DEFAULT_BOLD);
        pill.setGravity(Gravity.CENTER);
        int h = dp(a, 14);
        int v = dp(a, 8);
        pill.setPadding(h, v, h, v);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(a, 20));
        bg.setColor(GREY);
        bg.setStroke(dp(a, 1), 0x33FFFFFF);
        pill.setBackground(bg);
        pill.setElevation(dp(a, 6));
        pill.setAlpha(0.92f);

        VpnSettings s = VpnSettings.get(a);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | (s.buttonLeft() ? Gravity.LEFT : Gravity.RIGHT));
        lp.leftMargin = dp(a, 6);
        lp.rightMargin = dp(a, 6);
        decor.addView(pill, lp);
        pill.post(() -> pill.setTranslationY(s.buttonY() * Math.max(0, decor.getHeight() - pill.getHeight())));

        pill.setOnTouchListener(new Dragger(a, decor));
        pill.setOnClickListener(view -> showPanel(a));
        VpnLog.i("button: attached to " + a.getClass().getSimpleName());
        return pill;
    }

    private void update(Activity a, TextView pill) {
        VpnSettings s = VpnSettings.get(a);
        boolean hide = !s.showBrowserButton() || isFullscreen(a);
        pill.setVisibility(hide ? View.GONE : View.VISIBLE);
        if (hide) return;
        VpnControl.State st = VpnControl.state(a);
        int color;
        switch (st) {
            case ON:
                color = GREEN;
                break;
            case CONNECTING:
                color = AMBER;
                break;
            case DOWN:
                color = RED;
                break;
            default:
                color = GREY;
                break;
        }
        ((GradientDrawable) pill.getBackground()).setColor(color);
        pill.setText(st == VpnControl.State.ON ? "VPN ✓" : "VPN");
        pill.setContentDescription("Browser VPN: " + VpnControl.describe(a, st));
    }

    @SuppressWarnings("deprecation") // FLAG_FULLSCREEN / systemUiVisibility: the Android 10 fallback
    private static boolean isFullscreen(Activity a) {
        if ((a.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_FULLSCREEN) != 0) return true;
        View decor = a.getWindow().getDecorView();
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsets wi = decor.getRootWindowInsets();
            return wi != null && !wi.isVisible(WindowInsets.Type.statusBars());
        }
        return (decor.getSystemUiVisibility() & View.SYSTEM_UI_FLAG_FULLSCREEN) != 0;
    }

    /** Vertical drag; on release the pill snaps to the nearer side and the spot is saved. */
    private static final class Dragger implements View.OnTouchListener {
        private final Activity activity;
        private final ViewGroup decor;
        private final int slop;
        private float downX;
        private float downY;
        private float startY;
        private boolean dragging;

        Dragger(Activity a, ViewGroup decor) {
            this.activity = a;
            this.decor = decor;
            this.slop = ViewConfiguration.get(a).getScaledTouchSlop();
        }

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    startY = v.getTranslationY();
                    dragging = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - downX;
                    float dy = e.getRawY() - downY;
                    if (!dragging && (Math.abs(dy) > slop || Math.abs(dx) > slop)) dragging = true;
                    if (dragging) {
                        float max = Math.max(0, decor.getHeight() - v.getHeight());
                        v.setTranslationY(Math.max(0, Math.min(max, startY + dy)));
                        v.setTranslationX(dx);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!dragging) {
                        v.performClick();
                        return true;
                    }
                    boolean left = e.getRawX() < decor.getWidth() / 2f;
                    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
                    lp.gravity = Gravity.TOP | (left ? Gravity.LEFT : Gravity.RIGHT);
                    v.setLayoutParams(lp);
                    v.setTranslationX(0);
                    float max = Math.max(1, decor.getHeight() - v.getHeight());
                    VpnSettings.get(activity).edit().buttonPosition(v.getTranslationY() / max, left).commit();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    v.setTranslationX(0);
                    return true;
                default:
                    return false;
            }
        }
    }

    // ── quick panel ─────────────────────────────────────────────────────────

    private void showPanel(Activity a) {
        VpnSettings s = VpnSettings.get(a);
        int pad = dp(a, 20);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, dp(a, 8), pad, 0);

        TextView status = new TextView(a);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        status.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(status);

        TextView mode = new TextView(a);
        mode.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        mode.setText("Mode: " + (s.isChain() ? "Chain (WARP → WireGuard → WARP)" : "WARP") + "  ·  "
                + (s.useHttp2() ? "HTTP/2" : "QUIC"));
        box.addView(mode);

        Switch toggle = new Switch(a);
        toggle.setText("Browser VPN");
        toggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        toggle.setChecked(s.enabled());
        toggle.setPadding(0, dp(a, 12), 0, dp(a, 12));
        box.addView(toggle);

        TextView trace = new TextView(a);
        trace.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        box.addView(trace);

        LinearLayout restartRow = new LinearLayout(a);
        restartRow.setOrientation(LinearLayout.VERTICAL);
        TextView restartText = new TextView(a);
        restartText.setText("Restart the browser to apply.");
        restartText.setTypeface(Typeface.DEFAULT_BOLD);
        restartRow.addView(restartText);
        restartRow.addView(button(a, "Restart now", v -> RestartActivity.restartEdge(a)));
        box.addView(restartRow);

        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button test = button(a, "Test connection", null);
        Button settings = button(a, "Settings", v -> a.startActivity(new Intent(a, VpnSettingsActivity.class)));
        row.addView(test, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(settings, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(row);

        Runnable refresh = () -> {
            VpnControl.State st = VpnControl.state(a);
            status.setText(VpnControl.describe(a, st));
            restartRow.setVisibility(VpnControl.restartNeeded(a) ? View.VISIBLE : View.GONE);
        };
        refresh.run();

        boolean[] binding = {false};
        toggle.setOnCheckedChangeListener((b, on) -> {
            if (binding[0]) return;
            VpnControl.setEnabled(a, on, ok -> {
                if (!ok) {
                    binding[0] = true;
                    toggle.setChecked(!on);
                    binding[0] = false;
                }
                refresh.run();
            });
        });
        test.setOnClickListener(v -> {
            if (!EdgeVpn.routed()) {
                trace.setText("The VPN is not active in this browser session.");
                return;
            }
            trace.setText("Testing…");
            int port = s.activePort();
            new Thread(() -> {
                long t0 = System.currentTimeMillis();
                String result = Socks5.exitTrace(port);
                long ms = System.currentTimeMillis() - t0;
                main.post(() -> trace.setText("Exit: " + result + "  (" + ms + " ms)"));
            }, "edgevpn-trace").start();
        });

        AlertDialog d = new AlertDialog.Builder(a, dialogTheme(a))
                .setTitle("Browser VPN")
                .setView(box)
                .setNegativeButton("Close", null)
                .setNeutralButton("Hide button", (dd, w) -> {
                    VpnSettings.get(a).edit().showBrowserButton(false).commit();
                    Toast.makeText(a, "Bring it back in Browser VPN settings (launcher icon).", Toast.LENGTH_LONG).show();
                })
                .create();
        Runnable ticker = new Runnable() {
            @Override
            public void run() {
                if (!d.isShowing()) return;
                refresh.run();
                main.postDelayed(this, 1_500L);
            }
        };
        d.setOnShowListener(x -> main.postDelayed(ticker, 1_500L));
        d.show();
    }

    static int dialogTheme(Context c) {
        boolean night = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        return night ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
    }

    private static Button button(Context c, String label, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        if (l != null) b.setOnClickListener(l);
        return b;
    }

    private static int dp(Context c, int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }
}
