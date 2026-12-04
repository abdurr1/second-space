package com.secondspace.hook;

import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Lock-screen router.
 *
 * Hooks the One UI keyguard's PIN submission. If the entered PIN matches the
 * stored Space 2 PIN, the normal (user 0) verification is skipped entirely --
 * so no failed attempt is ever recorded against the main space -- and a single
 * "enter10" request is handed to the root daemon, which switches users.
 *
 * Verified class surface on One UI 8 / Android 16 (SystemUI 16):
 *   com.android.keyguard.KeyguardSecPinBasedInputViewController
 *       #verifyPasswordAndUnlock()V
 *   com.android.keyguard.BaseSecPasswordTextView
 *       #append(C)V #deleteLastChar()V #reset(ZZ)V  field mText:Ljava/lang/String;
 *
 * All diagnostics go to logcat under the tag "SecondSpace" so they can be read
 * with `adb logcat -s SecondSpace` (no root required).
 */
public class Hook implements IXposedHookLoadPackage {

    public static final String TAG = "SecondSpace";

    private static final String[] CONTROLLERS = {
            "com.android.keyguard.KeyguardSecPinBasedInputViewController",
            "com.android.keyguard.KeyguardSecAbsKeyInputViewController",
            "com.android.keyguard.KeyguardSecPasswordViewController",
            "com.android.keyguard.KeyguardAbsKeyInputViewController",
            "com.android.keyguard.KeyguardPinViewController",
            "com.android.keyguard.KeyguardPINViewController",
            "com.android.keyguard.KeyguardPasswordViewController",
    };

    /** The main space is always user 0; Space 2's id is whatever the daemon found. */
    private static final int MAIN_USER = 0;
    /** No usable id. A guessed user number is never used to route a PIN. */
    private static final int UNKNOWN_USER = -1;
    private static final String VERSION = "1.9.0";
    /**
     * How often the heartbeat is refreshed while the keyguard is used. The
     * daemon only counts a heartbeat that names this boot, this user and this
     * hook version, so a file left over from an earlier boot, from the other
     * user or from an older app is never mistaken for a loaded hook.
     */
    private static final long HEARTBEAT_REFRESH_MS = 60000L;

    private static File dataDir;
    private static volatile long lastHeartbeatMs;
    private static File cfgFile;
    private static File reqFile;
    private static File ackFile;
    private static File hookFile;
    private static File spaceIdFile;
    private static File currentIdFile;
    private static int processUser;
    private static volatile boolean currentKnown;
    private static volatile long lastRequestMs;
    private static volatile boolean extractFailureLogged;
    private static int attemptsNoted;

    static void log(String message) {
        Log.i(TAG, message);
        try {
            XposedBridge.log(TAG + ": " + message);
        } catch (Throwable ignored) {
            // logcat already has it
        }
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (lpparam == null || !"com.android.systemui".equals(lpparam.packageName)) {
            return;
        }
        int userId = Process.myUid() / 100000;
        processUser = userId;
        File dir = new File("/data/user_de/" + userId + "/com.android.systemui");
        cfgFile = new File(dir, "secondspace.cfg");
        reqFile = new File(dir, "secondspace.request");
        ackFile = new File(dir, "secondspace.ack");
        hookFile = new File(dir, "secondspace.hook");
        spaceIdFile = new File(dir, "secondspace.space");
        currentIdFile = new File(dir, "secondspace.current");
        dataDir = dir;
        writeHeartbeat(dir);

        int hooked = 0;
        StringBuilder names = new StringBuilder();
        for (String name : CONTROLLERS) {
            Class<?> k = XposedHelpers.findClassIfExists(name, lpparam.classLoader);
            if (k == null) {
                continue;
            }
            try {
                XposedBridge.hookAllMethods(k, "verifyPasswordAndUnlock", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        onVerify(param);
                    }
                });
                hooked++;
                names.append(' ').append(name.substring(name.lastIndexOf('.') + 1));
            } catch (Throwable t) {
                log("hook failed on " + name + ": " + t);
            }
        }
        log("keyguard ready user=" + userId + " hooked=" + hooked + names
                + " cfg=" + (cfgFile != null && cfgFile.isFile()));
    }

    private void onVerify(XC_MethodHook.MethodHookParam param) {
        try {
            refreshHeartbeat();
            Config cfg;
            try {
                cfg = Config.loadOrThrow(cfgFile);
            } catch (Throwable t) {
                // "Cannot read the file" and "no PIN set" are indistinguishable
                // from the lock screen, so say which one it is out loud.
                if (attemptsNoted++ < 5) {
                    log("config unusable at " + cfgFile + " (exists=" + cfgFile.isFile()
                            + ", uid=" + Process.myUid() + "): " + t);
                }
                return; // never interfere without a usable Space 2 PIN
            }
            String pin = extractPin(param.thisObject);
            boolean space = cfg.matchesSpace(pin);
            boolean main = cfg.matchesMain(pin);

            // Which way the PIN routes depends on the keyguard we are sitting in:
            //   main space's keyguard + space PIN -> go to Space 2
            //   Space 2's keyguard  + main PIN    -> come back to the main space
            // Anything else is left to the stock verification, untouched.
            int spaceUser = spaceUserId();
            if (spaceUser == UNKNOWN_USER) {
                // The daemon has not published a space id: do NOT fall back to a
                // guessed user number (it used to be 10). Leave the keyguard alone.
                if (attemptsNoted++ < 6) {
                    log("no Space 2 user id published by the daemon; stock verification only");
                }
                return;
            }
            // One UI leaves the *previous* user's keyguard window on screen after a
            // user switch, so the keypad we are hooking does not always belong to
            // the user the system considers current (seen on device: process uid
            // user 0 while `am get-current-user` already answered 11). Route on the
            // current user the daemon publishes, not on our own process uid --
            // otherwise a PIN typed in Space 2 gets judged as if in the main space.
            int currentUser = currentUserId();
            boolean known = currentKnown;
            String command = null;
            if (space && currentUser != spaceUser) {
                command = "enter" + spaceUser;
            } else if (main && currentUser != MAIN_USER) {
                command = "enter0";
            }

            if (attemptsNoted++ < 6) {
                log("verify on " + param.thisObject.getClass().getSimpleName()
                        + " current=" + currentUser + (known ? "" : "?") + " user=" + processUser
                        + " spaceUser=" + spaceUser
                        + " len=" + (pin == null ? -1 : pin.length())
                        + " space=" + space + " main=" + main
                        + " -> " + (command == null ? "stock" : command));
            }
            if (pin == null || pin.length() < Config.MIN_LEN) {
                return;
            }
            if (command == null) {
                return; // normal flow continues, untouched
            }

            long now = System.currentTimeMillis();
            boolean duplicate = now - lastRequestMs < 1500L;

            // Ask the daemon FIRST, and only take over from the stock keyguard
            // once the request is really on disk. Suppressing verification before
            // that would swallow a correct Second Space PIN without switching
            // users whenever the write failed (no space, read-only dir, ...).
            String nonce = null;
            if (!duplicate) {
                nonce = newNonce();
                try {
                    writeRequest(command, nonce);
                } catch (Throwable t) {
                    log("could not queue " + command + ": " + t);
                    toast("Second Space: could not contact the root daemon");
                    return; // normal verification continues, untouched
                }
                lastRequestMs = now;
            }

            // Suppress the stock verification: no failed attempt, no error toast.
            param.setResult(null);
            clearEntry(param.thisObject);

            if (!duplicate) {
                toast("enter0".equals(command)
                        ? "Returning to the main space\u2026"
                        : "Switching to Second Space\u2026");
                log("PIN accepted in user " + processUser + " -> " + command
                        + " queued as " + nonce + ", waiting for daemon");
                confirmDaemon(nonce);
            }
        } catch (Throwable t) {
            log("verify hook error: " + t);
        }
    }

    /**
     * Which user is Space 2, as written by the root daemon, or UNKNOWN_USER.
     * The id is not guaranteed to be 10 -- creating a user from Settings hands
     * out the next free id -- and a wrong guess would switch to a stranger's
     * profile, so an unreadable file means "do not route".
     */
    private static int spaceUserId() {
        return readUserFile(spaceIdFile, UNKNOWN_USER);
    }

    /**
     * The user the system is really switched to, as published by the daemon.
     * When that file is missing we fall back to our own process user, which is
     * only wrong right after a switch; {@link #currentKnown} records which of
     * the two happened, so the log says "current=0?" instead of pretending.
     */
    private static int currentUserId() {
        int id = readUserFile(currentIdFile, UNKNOWN_USER);
        currentKnown = id != UNKNOWN_USER;
        return currentKnown ? id : processUser;
    }

    private static String newNonce() {
        long t = System.currentTimeMillis();
        int r = new java.util.Random().nextInt(0x100000);
        return Long.toString(t, 36) + "-" + Integer.toString(r, 16);
    }

    private static int readUserFile(File f, int fallback) {
        try {
            if (f != null && f.isFile()) {
                java.io.FileInputStream in = new java.io.FileInputStream(f);
                try {
                    byte[] buf = new byte[16];
                    int n = in.read(buf);
                    if (n > 0) {
                        String s = new String(buf, 0, n, "UTF-8").trim();
                        return Integer.parseInt(s);
                    }
                } finally {
                    in.close();
                }
            }
        } catch (Throwable ignored) {
            // fall through to the fallback
        }
        return fallback;
    }

    /**
     * Follow the daemon's acknowledgement for this request id. "The request file
     * disappeared" used to count as success, but the user switch could still
     * fail; the daemon now reports switching / ok / failed / rejected itself.
     */
    private void confirmDaemon(final String nonce) {
        final File ack = ackFile;
        if (ack == null || nonce == null) {
            return;
        }
        final Handler h = new Handler(Looper.getMainLooper());
        final int[] tries = {0};
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                tries[0]++;
                String state = ackState(ack, nonce);
                if ("ok".equals(state)) {
                    log("daemon acknowledged " + nonce + ": switch succeeded");
                    return;
                }
                if ("failed".equals(state)) {
                    log("daemon acknowledged " + nonce + ": switch FAILED");
                    toast("Second Space: the user switch failed (see ssctl log)");
                    return;
                }
                if ("rejected".equals(state)) {
                    log("daemon acknowledged " + nonce + ": rejected");
                    toast("Second Space: the daemon rejected the switch request");
                    return;
                }
                if (tries[0] >= 16) {
                    if ("switching".equals(state)) {
                        log("daemon acknowledged " + nonce + ": still switching");
                    } else {
                        log("daemon did NOT acknowledge " + nonce + " (module not running?)");
                        toast("Second Space: root daemon did not confirm the switch");
                    }
                    return;
                }
                h.postDelayed(this, 500L);
            }
        }, 500L);
    }

    /** The state the daemon recorded for this nonce, or null when absent. */
    private static String ackState(File f, String nonce) {
        try {
            if (!f.isFile()) {
                return null;
            }
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            String id = null;
            String state = null;
            try {
                byte[] buf = new byte[256];
                int n = in.read(buf);
                if (n <= 0) {
                    return null;
                }
                for (String line : new String(buf, 0, n, "UTF-8").split("\n")) {
                    int eq = line.indexOf('=');
                    if (eq <= 0) {
                        continue;
                    }
                    String k = line.substring(0, eq).trim();
                    String v = line.substring(eq + 1).trim();
                    if ("id".equals(k)) {
                        id = v;
                    } else if ("state".equals(k)) {
                        state = v;
                    }
                }
            } finally {
                in.close();
            }
            return nonce.equals(id) ? state : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Tell the daemon (and `ssctl status`) that the hook is really loaded inside
     * SystemUI. Without this, an existing config file was mistaken for readiness.
     */
    private static void writeHeartbeat(File dir) {
        try {
            if (dir == null || !dir.isDirectory()) {
                return;
            }
            File f = new File(dir, "secondspace.hook");
            // Written to a temp name and renamed so a reader never sees half a
            // heartbeat (which would look like a version/boot mismatch).
            File tmp = new File(dir, "secondspace.hook.tmp");
            String body = "version=" + VERSION + "\n"
                    + "user=" + processUser + "\n"
                    + "boot=" + bootId() + "\n"
                    + "uptime=" + SystemClock.elapsedRealtime() + "\n"
                    + "at=" + System.currentTimeMillis() + "\n";
            FileOutputStream fos = new FileOutputStream(tmp);
            try {
                fos.write(body.getBytes("UTF-8"));
                fos.getFD().sync();
            } finally {
                fos.close();
            }
            if (!tmp.renameTo(f)) {
                throw new IllegalStateException("rename to " + f + " failed");
            }
            hookFile = f;
            lastHeartbeatMs = System.currentTimeMillis();
        } catch (Throwable t) {
            log("hook heartbeat write failed: " + t);
        }
    }

    /** Keep the heartbeat current without writing once per keystroke. */
    private static void refreshHeartbeat() {
        if (dataDir == null) {
            return;
        }
        if (System.currentTimeMillis() - lastHeartbeatMs < HEARTBEAT_REFRESH_MS) {
            return;
        }
        writeHeartbeat(dataDir);
    }

    /** The kernel's boot id: the same value the root daemon reads. */
    private static String bootId() {
        try {
            java.io.FileInputStream in =
                    new java.io.FileInputStream("/proc/sys/kernel/random/boot_id");
            try {
                byte[] buf = new byte[64];
                int n = in.read(buf);
                if (n <= 0) {
                    return "";
                }
                return new String(buf, 0, n, "UTF-8").replace("-", "").trim();
            } finally {
                in.close();
            }
        } catch (Throwable t) {
            return "";
        }
    }

    private static final String[] PIN_VIEW_FIELDS = {
            "mPasswordView", "mPasswordEntry", "mSecPasswordView",
            "mPasswordTextView", "mEntry", "mPinEntry",
    };

    private static Object findPasswordView(Object o, int depth) {
        if (o == null || depth > 6) {
            return null;
        }
        if (depth == 0) {
            for (String name : PIN_VIEW_FIELDS) {
                try {
                    Object v = XposedHelpers.getObjectField(o, name);
                    Object found = findPasswordView(v, depth + 1);
                    if (found != null) {
                        return found;
                    }
                } catch (Throwable ignored) {
                    // field not present on this controller
                }
            }
        }
        String cls = o.getClass().getName();
        if (cls.endsWith("SecPasswordTextView") || cls.endsWith("PasswordTextView")) {
            return o;
        }
        for (Class<?> k = o.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            Field[] fields;
            try {
                fields = k.getDeclaredFields();
            } catch (Throwable t) {
                continue;
            }
            for (Field f : fields) {
                Class<?> type = f.getType();
                if (type.isPrimitive() || type == String.class) {
                    continue;
                }
                boolean candidate = View.class.isAssignableFrom(type)
                        || type.getName().contains("Password");
                if (!candidate) {
                    continue;
                }
                try {
                    f.setAccessible(true);
                    Object v = f.get(o);
                    Object found = findPasswordView(v, depth + 1);
                    if (found != null) {
                        return found;
                    }
                } catch (Throwable ignored) {
                    // try the next field
                }
            }
        }
        return null;
    }

    private static String extractPin(Object controller) {
        Object view = findPasswordView(controller, 0);
        if (view == null) {
            if (!extractFailureLogged) {
                extractFailureLogged = true;
                log("PIN view not found under "
                        + (controller == null ? "null" : controller.getClass().getName()));
            }
            return null;
        }
        try {
            Object text = XposedHelpers.getObjectField(view, "mText");
            if (text instanceof String) {
                return (String) text;
            }
        } catch (Throwable t) {
            if (!extractFailureLogged) {
                extractFailureLogged = true;
                log("mText read failed: " + t);
            }
        }
        return null;
    }

    private static void clearEntry(Object controller) {
        Object view = findPasswordView(controller, 0);
        if (view == null) {
            return;
        }
        try {
            XposedHelpers.callMethod(view, "reset",
                    new Object[]{Boolean.FALSE, Boolean.FALSE});
        } catch (Throwable ignored) {
            try {
                XposedHelpers.callMethod(view, "reset");
            } catch (Throwable ignored2) {
                // cosmetic only
            }
        }
    }

    private static void writeRequest(String command, String nonce) throws Exception {
        if (reqFile == null) {
            throw new IllegalStateException("no request path");
        }
        File dir = reqFile.getParentFile();
        if (dir == null || !dir.isDirectory()) {
            throw new IllegalStateException("no request directory: " + dir);
        }
        File tmp = new File(dir, "secondspace.request.tmp");
        FileOutputStream fos = new FileOutputStream(tmp);
        try {
            fos.write((command + " " + nonce).getBytes("UTF-8"));
            fos.getFD().sync();
        } finally {
            fos.close();
        }
        if (!tmp.renameTo(reqFile)) {
            throw new IllegalStateException("rename to " + reqFile + " failed");
        }
        if (!reqFile.isFile()) {
            throw new IllegalStateException("request missing after rename");
        }
    }

    private static void toast(final String message) {
        try {
            Class<?> activityThread = Class.forName("android.app.ActivityThread");
            Object thread = XposedHelpers.callStaticMethod(activityThread, "currentActivityThread");
            final android.content.Context ctx =
                    (android.content.Context) XposedHelpers.callMethod(thread, "getSystemContext");
            if (ctx == null) {
                return;
            }
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    try {
                        Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show();
                    } catch (Throwable ignored) {
                        // toast is cosmetic
                    }
                }
            });
        } catch (Throwable t) {
            log("toast unavailable: " + t);
        }
    }
}
