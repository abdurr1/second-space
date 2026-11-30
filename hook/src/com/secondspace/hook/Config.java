package com.secondspace.hook;

import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.SecureRandom;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * The two PIN verifiers used by the lock-screen router.
 *
 *   space PIN -> typed on the MAIN lock screen, sends you to Space 2
 *   main PIN  -> typed on the SPACE 2 lock screen, sends you back to the main space
 *
 * Both are stored only as PBKDF2-HMAC-SHA256 with independent salts, so the
 * on-disk form (in a directory only root / the system uid can read) reveals
 * neither PIN. The main PIN has to be stored because SystemUI running inside
 * Space 2 has no way to ask user 0's gatekeeper to check it.
 *
 * Wire format (one line, UTF-8):
 *   v3:<iterations>:<saltB64>:<spaceHashB64>:<mainSaltB64>:<mainHashB64>
 * A "-" in either main field means "no main PIN stored" (legacy v1 files, or a
 * user who only configured the way in).
 *
 * v1 files (space PIN only) are still read, so an existing setup keeps working
 * until the app rewrites the file.
 */
public final class Config {

    public static final int ITERATIONS = 120000;
    public static final int MIN_LEN = 4;
    public static final int MAX_LEN = 12;

    /**
     * Bounds for anything read off disk. A config is written by the companion
     * app, but the lock screen must not trust it: the iteration count goes
     * straight into PBKDF2 inside SystemUI, so an absurd value is a cheap way to
     * make the keypad unresponsive.
     */
    private static final int MAX_FILE_BYTES = 4096;
    private static final int MIN_ITERATIONS = 50000;
    private static final int MAX_ITERATIONS = 1000000;
    private static final int SALT_MIN = 16;
    private static final int SALT_MAX = 64;
    private static final int HASH_LEN = 32; // 256-bit PBKDF2 output

    private static final String NONE = "-";

    private final int iterations;
    private final byte[] spaceSalt;
    private final byte[] spaceHash;
    private final byte[] mainSalt;
    private final byte[] mainHash;

    private Config(int iterations, byte[] spaceSalt, byte[] spaceHash,
                   byte[] mainSalt, byte[] mainHash) {
        this.iterations = iterations;
        this.spaceSalt = spaceSalt;
        this.spaceHash = spaceHash;
        this.mainSalt = mainSalt;
        this.mainHash = mainHash;
    }

    public static Config load(File f) {
        try {
            return loadOrThrow(f);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Same as {@link #load} but tells the caller *why* it failed. The hook needs
     * that: "file exists but is unreadable" (an ownership / SELinux problem)
     * looks exactly like "no PIN configured" from the outside, and both used to
     * fail silently.
     */
    public static Config loadOrThrow(File f) throws IOException {
        if (f == null) {
            throw new IOException("no config path");
        }
        if (!f.isFile()) {
            throw new IOException("not a file");
        }
        long size = f.length();
        if (size <= 0 || size > MAX_FILE_BYTES) {
            throw new IOException("implausible size " + size);
        }
        String raw = read(f).trim();
        String[] p = raw.split(":");
        try {
            Config cfg;
            if (p.length == 4 && "v1".equals(p[0])) {
                // Legacy: space PIN only.
                cfg = new Config(parseIterations(p[1]),
                        Base64.decode(p[2], Base64.NO_WRAP),
                        Base64.decode(p[3], Base64.NO_WRAP),
                        null, null);
            } else if (p.length == 6 && "v3".equals(p[0])) {
                byte[] ms = NONE.equals(p[4]) ? null : Base64.decode(p[4], Base64.NO_WRAP);
                byte[] mh = NONE.equals(p[5]) ? null : Base64.decode(p[5], Base64.NO_WRAP);
                cfg = new Config(parseIterations(p[1]),
                        Base64.decode(p[2], Base64.NO_WRAP),
                        Base64.decode(p[3], Base64.NO_WRAP),
                        ms, mh);
            } else {
                throw new IOException("unexpected content (" + raw.length() + " chars)");
            }
            cfg.validate();
            return cfg;
        } catch (IOException e) {
            throw e;
        } catch (Throwable t) {
            throw new IOException("bad payload: " + t);
        }
    }

    private static int parseIterations(String s) throws IOException {
        int n;
        try {
            n = Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            throw new IOException("iteration count is not a number");
        }
        if (n < MIN_ITERATIONS || n > MAX_ITERATIONS) {
            throw new IOException("iteration count out of range: " + n);
        }
        return n;
    }

    /** Reject any config whose fields are not exactly what this class writes. */
    private void validate() throws IOException {
        if (iterations < MIN_ITERATIONS || iterations > MAX_ITERATIONS) {
            throw new IOException("iteration count out of range: " + iterations);
        }
        checkBlob("space salt", spaceSalt, SALT_MIN, SALT_MAX);
        checkBlob("space hash", spaceHash, HASH_LEN, HASH_LEN);
        if ((mainSalt == null) != (mainHash == null)) {
            throw new IOException("main PIN half stored");
        }
        if (mainSalt != null) {
            checkBlob("main salt", mainSalt, SALT_MIN, SALT_MAX);
            checkBlob("main hash", mainHash, HASH_LEN, HASH_LEN);
        }
    }

    private static void checkBlob(String what, byte[] b, int min, int max) throws IOException {
        if (b == null) {
            throw new IOException(what + " missing");
        }
        if (b.length < min || b.length > max) {
            throw new IOException(what + " is " + b.length + " bytes");
        }
    }

    /** PINs are digits only, and short: enforce both before deriving. */
    public static boolean isValidPin(String pin) {
        if (pin == null) {
            return false;
        }
        int n = pin.length();
        if (n < MIN_LEN || n > MAX_LEN) {
            return false;
        }
        for (int i = 0; i < n; i++) {
            char c = pin.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    /** Builds a fresh config; {@code mainPin} may be null. */
    public static Config create(String spacePin, String mainPin) throws Exception {
        byte[] salt = newSalt();
        return new Config(ITERATIONS, salt, derive(spacePin, salt, ITERATIONS), null, null)
                .withMain(mainPin);
    }

    /** Same config, new space PIN, main PIN untouched. */
    public Config withSpace(String spacePin) throws Exception {
        return withSpaceAndMain(spacePin, hasMain() ? mainHash : null, mainSalt);
    }

    /** Same space PIN, new main PIN (null clears it). */
    public Config withMain(String mainPin) throws Exception {
        if (mainPin == null || mainPin.isEmpty()) {
            return new Config(iterations, spaceSalt, spaceHash, null, null);
        }
        byte[] salt = newSalt();
        return new Config(iterations, spaceSalt, spaceHash, salt,
                derive(mainPin, salt, iterations));
    }

    /** Space PIN changed, main PIN kept as the one already stored. */
    public Config changingSpace(String spacePin) throws Exception {
        return withSpace(spacePin);
    }

    private static Config withSpaceAndMain(String spacePin, byte[] keepMainHash,
                                          byte[] keepMainSalt) throws Exception {
        byte[] salt = newSalt();
        return new Config(ITERATIONS, salt, derive(spacePin, salt, ITERATIONS),
                keepMainSalt, keepMainHash);
    }

    public boolean hasMain() {
        return mainHash != null && mainSalt != null;
    }

    public boolean matchesSpace(String pin) {
        return matches(pin, spaceSalt, spaceHash, iterations);
    }

    public boolean matchesMain(String pin) {
        return hasMain() && matches(pin, mainSalt, mainHash, iterations);
    }

    private static boolean matches(String pin, byte[] salt, byte[] hash, int iterations) {
        if (!isValidPin(pin) || salt == null || hash == null) {
            return false;
        }
        try {
            return MessageDigest.isEqual(hash, derive(pin, salt, iterations));
        } catch (Throwable t) {
            return false;
        }
    }

    public void save(File f) throws IOException {
        File dir = f.getParentFile();
        if (dir != null && !dir.isDirectory()) {
            dir.mkdirs();
        }
        byte[] out = serialize().getBytes("UTF-8");
        FileOutputStream fos = new FileOutputStream(f);
        try {
            fos.write(out);
            fos.getFD().sync();
        } finally {
            fos.close();
        }
        f.setReadable(false, false);
        f.setReadable(true, true);
        f.setWritable(false, false);
        f.setWritable(true, true);
    }

    public String serialize() {
        return "v3:" + iterations + ":"
                + Base64.encodeToString(spaceSalt, Base64.NO_WRAP) + ":"
                + Base64.encodeToString(spaceHash, Base64.NO_WRAP) + ":"
                + (hasMain() ? Base64.encodeToString(mainSalt, Base64.NO_WRAP) : NONE) + ":"
                + (hasMain() ? Base64.encodeToString(mainHash, Base64.NO_WRAP) : NONE);
    }

    private static byte[] newSalt() {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        return salt;
    }

    static byte[] derive(String pin, byte[] salt, int iterations) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, iterations, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    private static String read(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[512];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > MAX_FILE_BYTES) {
                    throw new IOException("config larger than " + MAX_FILE_BYTES + " bytes");
                }
            }
            return new String(bos.toByteArray(), "UTF-8");
        } finally {
            in.close();
        }
    }
}
