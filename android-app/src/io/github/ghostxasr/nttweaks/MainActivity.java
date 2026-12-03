package io.github.ghostxasr.nttweaks;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.Html;
import android.text.method.LinkMovementMethod;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    /** NTF name, label, description */
    private static final String[][] FEATURES = {
            {"NTF_ESSENTIAL_VOICE", "Essential Voice", "AI dictation from the Essential Key / keyboard mic"},
            {"NTF_SUPPORT_BACKGROUND_BLUR_LITE", "Blur Lite", "The Phone (4a)'s lightweight SystemUI blur"},
    };
    private static final int REQ = 7;
    private static final String SHIZUKU_PKG = "moe.shizuku.privileged.api";

    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final TextView[] states = new TextView[FEATURES.length];
    private final Button[] unlockBtns = new Button[FEATURES.length];
    private final Button[] lockBtns = new Button[FEATURES.length];
    private TextView status, logView;
    private Button shizukuBtn, revertBtn, rebootBtn;
    private Unlocker unlocker;
    private boolean loading, busy, ready, pendingReboot;

    private final Shizuku.OnBinderReceivedListener onBinder = () -> runOnUiThread(this::refresh);
    private final Shizuku.OnBinderDeadListener onDead = () -> runOnUiThread(this::refresh);
    private final Shizuku.OnRequestPermissionResultListener onPerm = (code, result) -> runOnUiThread(this::refresh);

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        buildUi();
        Shizuku.addBinderReceivedListenerSticky(onBinder);
        Shizuku.addBinderDeadListener(onDead);
        Shizuku.addRequestPermissionResultListener(onPerm);
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onDestroy() {
        Shizuku.removeBinderReceivedListener(onBinder);
        Shizuku.removeBinderDeadListener(onDead);
        Shizuku.removeRequestPermissionResultListener(onPerm);
        bg.shutdownNow();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ UI

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(LinearLayout parent, String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(6), 0, dp(6));
        parent.addView(t);
        return t;
    }

    private Button newButton(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    private Button button(LinearLayout parent, String s, View.OnClickListener l) {
        Button b = newButton(s, l);
        parent.addView(b, new LinearLayout.LayoutParams(-1, -2));
        return b;
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(24), dp(20), dp(24));
        scroll.addView(root);

        text(root, "NT Tweaks", 28, true);
        text(root, "Turn on Phone (4a) features on your Phone (3a). No root, no PC. Unofficial, not affiliated with Nothing.", 14, false);

        status = text(root, "…", 13, false);
        status.setTypeface(Typeface.MONOSPACE);
        shizukuBtn = button(root, "Connect Shizuku (optional)", v -> onShizukuButton());

        text(root, "Features", 20, true);
        for (int i = 0; i < FEATURES.length; i++) {
            final int idx = i;
            text(root, FEATURES[i][1], 18, true).setPadding(0, dp(14), 0, 0);
            text(root, FEATURES[i][2], 13, false).setPadding(0, 0, 0, 0);
            states[i] = text(root, "…", 13, false);
            states[i].setTypeface(Typeface.MONOSPACE);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            unlockBtns[i] = newButton("Unlock", v -> onSet(idx, true));
            lockBtns[i] = newButton("Lock", v -> onSet(idx, false));
            row.addView(unlockBtns[i], new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(lockBtns[i], new LinearLayout.LayoutParams(0, -2, 1));
            root.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }

        text(root, "", 6, false);
        revertBtn = button(root, "Revert everything (back to stock)", v -> onRevert());
        rebootBtn = button(root, "Reboot to apply", v -> onReboot());
        button(root, "Open Essential Voice setup", v -> openEssentialVoice());

        text(root, "Do I need Shizuku?", 20, true);
        TextView help = text(root, "", 14, false);
        help.setText(Html.fromHtml(
                "Usually <b>no</b>. If the buttons above work (Mode: direct), just tap Unlock / Lock, "
                        + "then restart your phone (hold power → Restart).<br><br>"
                        + "Shizuku adds a one-tap <b>Reboot to apply</b> button, and is the fallback if your phone "
                        + "says it hides the feature masks. To set it up without a PC:<br>"
                        + "1. Install <a href='https://shizuku.rikka.app/download/'>Shizuku</a> (Play Store or GitHub).<br>"
                        + "2. Settings → About phone → Software info → tap <b>Build number</b> 7× to unlock Developer options.<br>"
                        + "3. Connect to Wi-Fi. Settings → System → Developer options → turn on <b>Wireless debugging</b>.<br>"
                        + "4. Open Shizuku → <b>Start via Wireless debugging</b> → <b>Pairing</b>. Shizuku shows a notification.<br>"
                        + "5. In Wireless debugging tap <b>Pair device with pairing code</b>, then type the code into Shizuku's notification.<br>"
                        + "6. Back in Shizuku tap <b>Start</b>. Then come back here and tap <b>Connect Shizuku</b> → Allow.<br><br>"
                        + "Every change applies after a reboot and stays after it. <b>Lock</b> or <b>Revert everything</b> + reboot undoes it. "
                        + "Shizuku stops when you reboot; that's fine, you only need it while changing things.",
                Html.FROM_HTML_MODE_COMPACT));
        help.setMovementMethod(LinkMovementMethod.getInstance());

        text(root, "Log", 20, true);
        logView = text(root, "", 12, false);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextIsSelectable(true);

        setContentView(scroll);
        updateButtons();
    }

    private void log(String s) {
        runOnUiThread(() -> logView.append(s + "\n"));
    }

    private void updateButtons() {
        boolean on = ready && !busy;
        for (int i = 0; i < FEATURES.length; i++) {
            unlockBtns[i].setEnabled(on);
            lockBtns[i].setEnabled(on);
        }
        revertBtn.setEnabled(on);
        boolean canReboot = unlocker != null && unlocker.usesShizuku();
        rebootBtn.setEnabled(canReboot && !busy);
        if (!canReboot) rebootBtn.setText("Reboot to apply: hold power → Restart");
        else rebootBtn.setText(pendingReboot ? "Reboot to apply (changes waiting)" : "Reboot to apply");
    }

    // --------------------------------------------------------------- state

    private boolean shizukuInstalled() {
        try { getPackageManager().getPackageInfo(SHIZUKU_PKG, 0); return true; }
        catch (PackageManager.NameNotFoundException e) { return false; }
    }

    private boolean shizukuRunning() {
        try { return Shizuku.pingBinder(); } catch (Throwable t) { return false; }
    }

    private boolean shizukuReady() {
        try {
            return shizukuRunning() && !Shizuku.isPreV11()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) { return false; }
    }

    private void refresh() {
        if (loading || busy || status == null) return;
        loading = true;
        boolean useShizuku = shizukuReady();
        unlocker = new Unlocker(this, useShizuku, this::log);
        if (useShizuku) { shizukuBtn.setText("Shizuku connected ✓"); shizukuBtn.setEnabled(false); }
        else if (shizukuRunning()) { shizukuBtn.setText("Allow Shizuku access"); shizukuBtn.setEnabled(true); }
        else if (shizukuInstalled()) { shizukuBtn.setText("Shizuku isn't running: open Shizuku"); shizukuBtn.setEnabled(true); }
        else { shizukuBtn.setText("Get Shizuku (optional: one-tap reboot)"); shizukuBtn.setEnabled(true); }

        Unlocker u = unlocker;
        bg.execute(() -> {
            String head;
            String[] lines = new String[FEATURES.length];
            boolean ok = false;
            try {
                head = "Phone : " + u.prop("ro.product.model") + " (" + u.prop("ro.product.device") + ")\n"
                        + "Build : " + u.prop("ro.build.display.id") + "\n"
                        + "Mode  : " + (u.usesShizuku() ? "Shizuku (shell)" : "direct (no Shizuku)");
                if (!"Nothing".equals(u.prop("ro.product.brand"))) {
                    head += "\n\nThis isn't a Nothing phone. Nothing to do here.";
                } else if (!u.canReadMasks()) {
                    head += "\n\nThis phone hides the feature masks from normal apps. Connect Shizuku below.";
                } else {
                    Map<String, Integer> t = u.table();
                    BigInteger eff = u.effective();
                    for (int i = 0; i < FEATURES.length; i++) {
                        Integer id = t.get(FEATURES[i][0]);
                        if (id == null) { lines[i] = "not in this firmware"; continue; }
                        boolean on = eff.testBit(id);
                        boolean changed = u.overridden(FEATURES[i][0]);
                        lines[i] = (on ? "● UNLOCKED" : "○ locked") + (changed ? "  (changed by app)" : "  (stock)")
                                + "  #" + id;
                    }
                    ok = true;
                }
            } catch (Throwable e) {
                head = "Error: " + e.getMessage();
                log("Error: " + e);
            }
            final String h = head;
            final boolean r = ok;
            runOnUiThread(() -> {
                status.setText(h);
                for (int i = 0; i < FEATURES.length; i++) {
                    String l = lines[i] == null ? "unknown" : lines[i];
                    states[i].setText(pendingReboot && r ? l + "\n→ after reboot" : l);
                }
                ready = r;
                loading = false;
                updateButtons();
            });
        });
    }

    // ------------------------------------------------------------- actions

    private void onShizukuButton() {
        if (shizukuRunning()) {
            if (Shizuku.isPreV11()) { log("Your Shizuku is too old; update it."); return; }
            Shizuku.requestPermission(REQ);
        } else if (shizukuInstalled()) {
            Intent i = getPackageManager().getLaunchIntentForPackage(SHIZUKU_PKG);
            if (i != null) startActivity(i);
        } else {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")));
        }
    }

    private interface Job { boolean run(Unlocker u) throws Exception; }

    private void runJob(Job job) {
        Unlocker u = unlocker;
        busy = true;
        updateButtons();
        bg.execute(() -> {
            try {
                if (job.run(u)) { pendingReboot = true; log("Saved. Reboot to apply."); }
            } catch (Throwable e) {
                log("Failed: " + e.getMessage());
            }
            runOnUiThread(() -> { busy = false; refresh(); });
        });
    }

    private void onSet(int i, boolean on) {
        Map<String, Boolean> want = new LinkedHashMap<>();
        want.put(FEATURES[i][0], on);
        log((on ? "Unlocking " : "Locking ") + FEATURES[i][1] + "…");
        runJob(u -> u.apply(want));
    }

    private void onRevert() {
        new AlertDialog.Builder(this)
                .setTitle("Revert everything?")
                .setMessage("Puts every feature this app manages back to how your phone shipped. Reboot afterwards to apply.")
                .setPositiveButton("Revert", (d, w) -> {
                    List<String> names = new ArrayList<>();
                    for (String[] f : FEATURES) names.add(f[0]);
                    log("Reverting everything to stock…");
                    runJob(u -> u.revert(names));
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void onReboot() {
        new AlertDialog.Builder(this)
                .setTitle("Reboot now?")
                .setMessage("Your phone restarts to apply the changes. Shizuku will need starting again next time.")
                .setPositiveButton("Reboot", (d, w) -> {
                    Unlocker u = unlocker;
                    bg.execute(() -> {
                        try { u.reboot(); } catch (Throwable e) { log("Reboot failed: " + e.getMessage() + ". Reboot by hand."); }
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void openEssentialVoice() {
        try {
            startActivity(new Intent().setComponent(new ComponentName("com.nothing.ntessentialrecorder",
                    "com.nothing.ntessentialrecorder.EssentialVoiceIntroActivity")));
        } catch (Throwable e) {
            log("Couldn't open Essential Voice. Unlock it and reboot first, or try Settings → Intelligence toolkit.");
        }
    }
}
