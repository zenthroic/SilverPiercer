package app.space;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Properties;

import top.niunaijun.blackbox.BlackBoxCore;

/** Small settings file in the host's files dir; readable from the virtual app processes too. */
final class Store {
    private Store() {}

    private static File dir() {
        File d = BlackBoxCore.getContext().getFilesDir();
        d.mkdirs();
        return d;
    }

    private static synchronized Properties load() {
        Properties p = new Properties();
        File f = new File(dir(), "space.cfg");
        if (f.exists()) {
            try (FileInputStream in = new FileInputStream(f)) {
                p.load(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
            } catch (Throwable ignored) {}
        }
        return p;
    }

    static synchronized String get(String key) {
        return load().getProperty(key);
    }

    static synchronized void put(String key, String value) {
        Properties p = load();
        if (value == null) p.remove(key); else p.setProperty(key, value);
        try (FileOutputStream out = new FileOutputStream(new File(dir(), "space.cfg"))) {
            p.store(new java.io.OutputStreamWriter(out, StandardCharsets.UTF_8), null);
        } catch (Throwable ignored) {}
    }

    // ---- PIN hashing ----
    static String hashPin(String pin) {
        byte[] salt = new byte[8];
        new SecureRandom().nextBytes(salt);
        return hex(salt) + ":" + digest(hex(salt), pin);
    }

    static boolean checkPin(String pin, String stored) {
        if (stored == null || !stored.contains(":")) return false;
        String[] parts = stored.split(":", 2);
        return digest(parts[0], pin).equals(parts[1]);
    }

    private static String digest(String salt, String pin) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = (salt + pin).getBytes(StandardCharsets.UTF_8);
            for (int i = 0; i < 5000; i++) d = md.digest(d);
            return hex(d);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    // ---- Privacy Mode ----
    static boolean privacyOn() { return get("privacy_pin") != null; }
    static boolean checkPrivacyPin(String pin) { return checkPin(pin, get("privacy_pin")); }
    static void setPrivacyPin(String pin) { put("privacy_pin", pin == null ? null : hashPin(pin)); }

    // ---- App Lock (independent PIN) ----
    static boolean hasLockPin() { return get("lock_pin") != null; }
    static boolean checkLockPin(String pin) { return checkPin(pin, get("lock_pin")); }
    static void setLockPin(String pin) { put("lock_pin", hashPin(pin)); }

    static boolean isLocked(String pkg) {
        String list = get("lock_pkgs");
        if (list == null || !hasLockPin()) return false;
        for (String s : list.split(",")) if (s.equals(pkg)) return true;
        return false;
    }

    static void setLocked(String pkg, boolean locked) {
        String list = get("lock_pkgs");
        StringBuilder sb = new StringBuilder();
        if (list != null) {
            for (String s : list.split(",")) {
                if (!s.isEmpty() && !s.equals(pkg)) sb.append(s).append(',');
            }
        }
        if (locked) sb.append(pkg).append(',');
        put("lock_pkgs", sb.length() == 0 ? null : sb.toString());
    }

    /** SP verified the PIN and is about to start pkg: its own lock screen must not ask again. */
    static void grantAuth(String pkg) {
        try {
            File d = new File(dir(), "auth");
            d.mkdirs();
            try (FileOutputStream out = new FileOutputStream(new File(d, pkg))) {
                out.write(String.valueOf(System.currentTimeMillis()).getBytes());
            }
        } catch (Throwable ignored) {}
    }

    static boolean consumeAuth(String pkg) {
        File f = new File(new File(dir(), "auth"), pkg);
        if (!f.exists()) return false;
        try {
            byte[] buf = new byte[32];
            int n;
            try (FileInputStream in = new FileInputStream(f)) { n = in.read(buf); }
            long t = Long.parseLong(new String(buf, 0, Math.max(n, 0)).trim());
            return Math.abs(System.currentTimeMillis() - t) < 20000;
        } catch (Throwable e) {
            return false;
        } finally {
            f.delete();
        }
    }

    // ---- App name / icon overrides ----
    static String nameOverride(String pkg) { return get("name." + pkg); }
    static void setNameOverride(String pkg, String name) { put("name." + pkg, name); }
    static File iconFile(String pkg) { return new File(new File(dir(), "icons"), pkg + ".png"); }
    static void ensureIconDir() { new File(dir(), "icons").mkdirs(); }
}
