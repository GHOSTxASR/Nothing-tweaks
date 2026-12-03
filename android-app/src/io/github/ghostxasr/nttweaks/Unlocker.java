package io.github.ghostxasr.nttweaks;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

import rikka.shizuku.Shizuku;

/**
 * Port of nothing_features.py. Flips Nothing feature bits through NothingProxy's
 * "magic" online-config entry, which writes persist.sys.config.custom.
 *
 * Shizuku mode runs the same shell commands as the PC tool (as the shell user).
 * Direct mode tries to do it as a plain app (no Shizuku), if the phone allows it.
 */
final class Unlocker {
    static final String PROVIDER = "content://com.nothing.proxy.onlineconfig.provider/magic";
    static final String OVERRIDE_PROP = "persist.sys.config.custom";
    static final String BASE_PROP = "ro.build.nothing.feature.base";

    interface Log { void line(String s); }

    private final Context ctx;
    private final boolean shizuku;
    private final Log log;
    private Map<String, Integer> table;

    Unlocker(Context ctx, boolean shizuku, Log log) {
        this.ctx = ctx.getApplicationContext();
        this.shizuku = shizuku;
        this.log = log;
    }

    boolean usesShizuku() { return shizuku; }

    // ---------------------------------------------------------------- shell

    String sh(String cmd) throws Exception {
        String[] argv = {"sh", "-c", cmd};
        Process p;
        if (shizuku) {
            Method m = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
            m.setAccessible(true);
            p = (Process) m.invoke(null, argv, null, null);
        } else {
            p = Runtime.getRuntime().exec(argv);
        }
        String out = readAll(p.getInputStream());
        String err = readAll(p.getErrorStream());
        int rc = p.waitFor();
        if (rc != 0 && !err.isEmpty()) throw new Exception("'" + cmd + "' failed (" + rc + "): " + err.trim());
        return out.trim();
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        return bo.toString("UTF-8");
    }

    String prop(String name) throws Exception { return sh("getprop " + name); }

    static BigInteger parseMask(String v) {
        if (v == null) return BigInteger.ZERO;
        v = v.replace("0x", "").replace("L", "").trim();
        return v.isEmpty() ? BigInteger.ZERO : new BigInteger(v, 16);
    }

    BigInteger mask(String p) throws Exception { return parseMask(prop(p)); }

    // --------------------------------------------------------- feature table

    Map<String, Integer> table() throws Exception {
        if (table != null) return table;
        String fp = prop("ro.build.fingerprint");
        SharedPreferences sp = ctx.getSharedPreferences("features", Context.MODE_PRIVATE);
        if (fp.equals(sp.getString("fingerprint", null))) {
            JSONObject o = new JSONObject(sp.getString("table", "{}"));
            Map<String, Integer> t = new LinkedHashMap<>();
            for (Iterator<String> it = o.keys(); it.hasNext(); ) { String k = it.next(); t.put(k, o.getInt(k)); }
            if (!t.isEmpty()) return table = t;
        }
        log.line("Reading feature table from framework.jar…");
        Map<String, Integer> t = DexFeatures.read("/system/framework/framework.jar");
        if (t.isEmpty()) throw new Exception("Couldn't find com.nothing.NtFeatures in framework.jar. Is this a Nothing phone?");
        sp.edit().putString("fingerprint", fp).putString("table", new JSONObject(t).toString()).apply();
        log.line("Found " + t.size() + " feature ids.");
        return table = t;
    }

    /** Can this mode read the props needed to work out the current state? */
    boolean canReadMasks() throws Exception {
        return !prop(BASE_PROP).isEmpty();
    }

    /** Effective mask as the framework computes it (base ^ diffs ^ overrides). */
    BigInteger effective() throws Exception {
        BigInteger m = mask(BASE_PROP);
        m = m.xor(mask("ro.build.nothing.feature.diff.product." + prop("ro.product.name")));
        m = m.xor(mask("ro.build.nothing.feature.diff.device." + prop("ro.product.device")));
        m = m.xor(mask(OVERRIDE_PROP));
        if ("pro".equalsIgnoreCase(prop("ro.boot.pbid")))
            m = m.xor(mask("ro.build.nothing.feature.diff.plus." + prop("ro.product.device")));
        if ("true".equalsIgnoreCase(prop("ro.product.os.cmf")))
            m = m.xor(mask("ro.build.nothing.feature.diff.os.cmf"));
        m = m.xor(mask("persist.custom"));
        return m;
    }

    // ------------------------------------------------------------- writing

    private String aesEncode(String text) throws Exception {
        String brand = prop("ro.product.brand"), model = prop("ro.product.system.model"), product = prop("ro.build.product");
        StringBuilder s = new StringBuilder(brand + model + product);
        while (s.length() <= 16) s.append(brand).append(model).append(product);
        byte[] key = s.substring(0, 16).getBytes(StandardCharsets.UTF_8);
        byte[] inner = Base64.encode(text.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        Cipher c = Cipher.getInstance("AES/ECB/PKCS5Padding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"));
        return Base64.encodeToString(c.doFinal(inner), Base64.NO_WRAP);
    }

    private void providerDelete() {
        try {
            // delete() ignores the URI: never call it without the WHERE
            if (shizuku) sh("content delete --uri " + PROVIDER + " --where \"project_id='magic'\"");
            else ctx.getContentResolver().delete(Uri.parse(PROVIDER), "project_id='magic'", null);
        } catch (Exception ignored) {
        }
    }

    private void providerInsert(String enc) throws Exception {
        if (shizuku) {
            sh("content insert --uri " + PROVIDER + " --bind project_id:s:magic --bind 'config_content:s:" + enc + "'");
        } else {
            ContentValues v = new ContentValues();
            v.put("project_id", "magic");
            v.put("config_content", enc);
            ctx.getContentResolver().insert(Uri.parse(PROVIDER), v);
        }
    }

    /** Returns true if the override prop was confirmed, false if written but unverifiable. */
    boolean writeOverride(BigInteger mask) throws Exception {
        String device = prop("ro.product.device");
        String value = "0x" + mask.toString(16) + "L";
        TreeSet<String> keys = new TreeSet<>();
        keys.add(device + "_" + prop("ro.build.version.incremental"));
        String vid = prop("ro.nothing.version.id");
        if (!vid.isEmpty()) keys.add(device + "_" + vid);
        JSONObject feats = new JSONObject();
        for (String k : keys) feats.put(k, value);
        JSONObject entry = new JSONObject();
        entry.put("version", 1);
        entry.put("features", feats);
        String config = new JSONArray().put(entry).toString().replace("\\/", "/");

        providerDelete();
        providerInsert(aesEncode(config));
        boolean ok = false;
        for (int i = 0; i < 20 && !ok; i++) {
            ok = parseMask(prop(OVERRIDE_PROP)).equals(mask);
            if (!ok) Thread.sleep(500);
        }
        providerDelete();
        return ok;
    }

    /**
     * desired: NTF name -> wanted state. Returns a human summary.
     * In direct mode without readable masks, "current" is unknown, so we can't
     * work out which override bits to flip and we refuse.
     */
    boolean apply(Map<String, Boolean> desired) throws Exception {
        if (!"Nothing".equals(prop("ro.product.brand"))) throw new Exception("This isn't a Nothing phone; refusing.");
        Map<String, Integer> t = table();
        BigInteger override = mask(OVERRIDE_PROP);
        BigInteger eff = effective();
        BigInteger next = override;
        for (Map.Entry<String, Boolean> e : desired.entrySet()) {
            Integer fid = t.get(e.getKey());
            if (fid == null) throw new Exception(e.getKey() + " isn't in this firmware's feature table.");
            boolean on = eff.testBit(fid);
            if (on != e.getValue()) next = next.flipBit(fid);
            log.line(e.getKey() + " (#" + fid + "): " + (on ? "ON" : "OFF") + " → " + (e.getValue() ? "ON" : "OFF"));
        }
        if (next.equals(override)) { log.line("Nothing to change."); return false; }
        boolean ok = writeOverride(next);
        String now = prop(OVERRIDE_PROP);
        if (ok) log.line(OVERRIDE_PROP + " = [" + now + "]  ✓");
        else if (shizuku) throw new Exception("NothingProxy didn't apply the override (" + OVERRIDE_PROP + " = [" + now + "]).");
        else log.line("Written, but this mode can't confirm it. Reboot and check.");
        return true;
    }

    /** Clears this app's override bits for the given features: back to how the phone shipped. */
    boolean revert(Iterable<String> names) throws Exception {
        if (!"Nothing".equals(prop("ro.product.brand"))) throw new Exception("This isn't a Nothing phone; refusing.");
        Map<String, Integer> t = table();
        BigInteger override = mask(OVERRIDE_PROP);
        BigInteger next = override;
        for (String n : names) {
            Integer fid = t.get(n);
            if (fid != null && next.testBit(fid)) { next = next.clearBit(fid); log.line(n + " (#" + fid + "): back to stock"); }
        }
        if (next.equals(override)) { log.line("Already stock. Nothing to revert."); return false; }
        boolean ok = writeOverride(next);
        if (ok) log.line(OVERRIDE_PROP + " = [" + prop(OVERRIDE_PROP) + "]  ✓");
        else if (shizuku) throw new Exception("NothingProxy didn't apply the revert.");
        else log.line("Written, but this mode can't confirm it. Reboot and check.");
        return true;
    }

    /** Is the feature currently flipped by an override bit (i.e. not stock)? */
    boolean overridden(String name) throws Exception {
        Integer fid = table().get(name);
        return fid != null && mask(OVERRIDE_PROP).testBit(fid);
    }

    void reboot() throws Exception {
        try { sh("svc power reboot"); } catch (Exception e) { sh("reboot"); }
    }
}
