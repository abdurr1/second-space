package com.secondspace.hook;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

/**
 * Two jobs in one screen:
 *   * in the main space: set / change / remove the Space 2 PIN (PBKDF2)
 *   * in Space 2: go back to the main space
 *
 * The app never needs root: it only writes into its own data dir, which the
 * root daemon polls. Anything the daemon does (adopting the config, mirroring
 * it for SystemUI) is reported back through "secondspace.state" in this same
 * directory, so "saved" only means saved once the router has actually seen it.
 */
public class MainActivity extends Activity {

    /** How long to give the daemon before its silence counts as a warning. */
    private static final long HANDSHAKE_MS = 1500L;

    private EditText pin1;
    private EditText pin2;
    private EditText main1;
    private EditText main2;
    private TextView status;

    private int spaceId() {
        return Process.myUid() / 100000;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        float d = getResources().getDisplayMetrics().density;
        int pad = (int) (20 * d);

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);
        setContentView(scroll);

        TextView title = new TextView(this);
        title.setText("Second Space");
        title.setTextSize(24);
        root.addView(title);

        status = new TextView(this);
        status.setTextSize(14);
        status.setPadding(0, pad / 2, 0, pad / 2);
        root.addView(status);

        final int space = spaceId();
        if (space != 0) {
            TextView hint = new TextView(this);
            hint.setText("You are in Space 2 (user " + space + ").");
            hint.setPadding(0, pad / 2, 0, pad);
            root.addView(hint);

            Button back = new Button(this);
            back.setText("Return to main space");
            back.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    request("enter0", "Returning to the main space\u2026");
                }
            });
            root.addView(back);
            refreshStatus();
            return;
        }

        TextView hint = new TextView(this);
        hint.setText("Set the PIN that opens Space 2. Typing it on the lock screen "
                + "unlocks the second user instead of the main one.");
        hint.setPadding(0, pad / 2, 0, pad);
        root.addView(hint);

        pin1 = pinField("New Space 2 PIN (" + Config.MIN_LEN + "-" + Config.MAX_LEN + " digits)");
        root.addView(pin1);
        pin2 = pinField("Space 2 PIN again");
        root.addView(pin2);

        TextView mainHint = new TextView(this);
        mainHint.setText("Your phone's normal (main) PIN. Typing it on Space 2's lock "
                + "screen brings you back here. Leave blank to keep the current one.");
        mainHint.setPadding(0, pad, 0, pad / 2);
        root.addView(mainHint);

        main1 = pinField("Main PIN (optional)");
        root.addView(main1);
        main2 = pinField("Main PIN again");
        root.addView(main2);

        Button save = new Button(this);
        save.setText("Save Space 2 PIN");
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                savePin();
            }
        });
        root.addView(save);

        Button clear = new Button(this);
        clear.setText("Forget Space 2 PIN");
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                forgetPin();
            }
        });
        root.addView(clear);

        refreshStatus();
    }

    private EditText pinField(String hintText) {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setHint(hintText);
        e.setGravity(Gravity.CENTER);
        e.setTextColor(Color.WHITE);
        return e;
    }

    private void savePin() {
        String a = pin1.getText().toString().trim();
        String b = pin2.getText().toString().trim();
        if (!Config.isValidPin(a)) {
            toast("PIN must be " + Config.MIN_LEN + "-" + Config.MAX_LEN + " digits");
            return;
        }
        if (!a.equals(b)) {
            toast("The two PINs do not match");
            return;
        }
        String m = main1.getText().toString().trim();
        String m2 = main2.getText().toString().trim();
        if (!m.isEmpty()) {
            if (!Config.isValidPin(m)) {
                toast("Main PIN must be " + Config.MIN_LEN + "-" + Config.MAX_LEN + " digits");
                return;
            }
            if (!m.equals(m2)) {
                toast("The two main PINs do not match");
                return;
            }
            if (m.equals(a)) {
                toast("The main PIN and the Space 2 PIN must be different");
                return;
            }
        }
        try {
            File file = new File(getDataDir(), "secondspace.cfg");
            Config existing = Config.load(file);
            Config cfg;
            if (!m.isEmpty()) {
                cfg = Config.create(a, m);
            } else if (existing != null && existing.hasMain()) {
                cfg = existing.changingSpace(a);
            } else {
                cfg = Config.create(a, null);
            }
            cfg.save(file);
            pin1.setText("");
            pin2.setText("");
            main1.setText("");
            main2.setText("");
            request("reload", "Space 2 PIN saved\u2026");
            awaitDaemon("Space 2 PIN saved.", true);
        } catch (Throwable t) {
            toast("Could not save: " + t);
        }
    }

    /**
     * Deleting the local file is not enough: the daemon keeps the canonical copy
     * and SystemUI's mirror. Ask it to delete all of them, and only claim the PIN
     * is gone once the state file says the router has no config.
     */
    private void forgetPin() {
        File f = new File(getDataDir(), "secondspace.cfg");
        boolean existed = f.delete();
        request("clearpin", existed ? "Removing the Space 2 PIN\u2026" : "No PIN was set.");
        awaitDaemon("Space 2 PIN removed.", false);
        refreshStatus();
    }

    /** Read the daemon's published state, then report success or a warning. */
    private void awaitDaemon(final String success, final boolean expectPresent) {
        final Handler h = new Handler(Looper.getMainLooper());
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                refreshStatus();
                String cfg = stateValue("cfg");
                if ("present".equals(cfg) == expectPresent) {
                    toast(success);
                } else if (cfg == null) {
                    toast("Saved in the app, but the root daemon is not reporting. "
                            + "Is the module installed, enabled and running?");
                } else {
                    toast("The root daemon has not applied the change yet "
                            + "(cfg=" + cfg + "). Try again in a moment.");
                }
            }
        }, HANDSHAKE_MS);
    }

    private void request(String command, String toastMessage) {
        try {
            File f = new File(getDataDir(), "secondspace.request");
            FileOutputStream fos = new FileOutputStream(f);
            try {
                fos.write(command.getBytes("UTF-8"));
                fos.getFD().sync();
            } finally {
                fos.close();
            }
            toast(toastMessage);
        } catch (Throwable t) {
            toast("Request failed: " + t);
        }
    }

    /**
     * A value from the daemon's state file, or null when the daemon has never
     * written one (module missing / not running yet).
     */
    private String stateValue(String key) {
        File f = new File(getDataDir(), "secondspace.state");
        if (!f.isFile()) {
            return null;
        }
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            byte[] buf = new byte[512];
            int n = in.read(buf);
            if (n <= 0) {
                return null;
            }
            for (String line : new String(buf, 0, n, "UTF-8").split("\n")) {
                int eq = line.indexOf('=');
                if (eq > 0 && key.equals(line.substring(0, eq).trim())) {
                    return line.substring(eq + 1).trim();
                }
            }
        } catch (Throwable ignored) {
            // treat as "no state"
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                    // nothing to do
                }
            }
        }
        return null;
    }

    private void refreshStatus() {
        Config cfg = Config.load(new File(getDataDir(), "secondspace.cfg"));
        String daemonCfg = stateValue("cfg");
        String space = stateValue("space");
        String router;
        if (daemonCfg == null) {
            router = "root daemon not reporting (module off?)";
        } else if ("present".equals(daemonCfg)) {
            router = "ready";
        } else {
            router = "running, no PIN active";
        }
        status.setText("Space: " + spaceId()
                + (space == null ? "" : "   |   Space 2 user: " + space)
                + "\nSpace 2 PIN: " + (cfg == null ? "not set" : "set")
                + "   |   Main PIN: " + (cfg != null && cfg.hasMain() ? "set" : "not set")
                + "\nRouter: " + router);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
