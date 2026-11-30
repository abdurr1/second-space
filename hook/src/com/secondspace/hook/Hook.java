package com.secondspace.hook;

import android.os.Handler;
import android.os.Looper;
import android.os.Process;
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
    private static final int DEFAULT_SPACE_USER = 10;

    private static File cfgFile;
    private static File reqFile;
    private static File spaceIdFile;
    private static File currentIdFile;
    private static int processUser;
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
        spaceIdFile = new File(dir, "secondspace.space");
        currentIdFile = new File(dir, "secondspace.current");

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
            // One UI leaves the *previous* user's keyguard window on screen after a
            // user switch, so the keypad we are hooking does not always belong to
            // the user the system considers current (seen on device: process uid
            // user 0 while `am get-current-user` already answered 11). Route on the
            // current user the daemon publishes, not on our own process uid --
            // otherwise a PIN typed in Space 2 gets judged as if in the main space.
            int currentUser = currentUserId();
            String command = null;
            if (space && currentUser != spaceUser) {
                command = "enter" + spaceUser;
            } else if (main && currentUser != MAIN_USER) {
                command = "enter0";
            }

            if (attemptsNoted++ < 6) {
                log("verify on " + param.thisObject.getClass().getSimpleName()
                        + " current=" + currentUser + " user=" + processUser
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
            if (!duplicate) {
                try {
                    writeRequest(command);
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
                        + " written, waiting for daemon");
                confirmDaemon();
            }
        } catch (Throwable t) {
            log("verify hook error: " + t);
        }
    }

    /**
     * Which user is Space 2, as written by the root daemon. The id is not
     * guaranteed to be 10 -- creating a user from Settings hands out the next
     * free id -- so never hardcode it.
     */
    private static int spaceUserId() {
        return readUserFile(spaceIdFile, DEFAULT_SPACE_USER);
    }

    /**
     * The user the system is really switched to, as published by the daemon.
     * Falls back to our own process user (which is only wrong right after a
     * switch, while the old keyguard is still the visible one).
     */
    private static int currentUserId() {
        return readUserFile(currentIdFile, processUser);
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

    /** Complain loudly if the request file is still sitting there after 2.5 s. */
    private void confirmDaemon() {
        final File req = reqFile;
        if (req == null) {
            return;
        }
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    if (req.exists()) {
                        log("daemon did NOT consume the request (module not running?)");
                        toast("Second Space: root daemon is not running");
                    } else {
                        log("daemon consumed the request");
                    }
                } catch (Throwable ignored) {
                    // diagnostics only
                }
            }
        }, 2500L);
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

    private static void writeRequest(String command) throws Exception {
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
            fos.write(command.getBytes("UTF-8"));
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
