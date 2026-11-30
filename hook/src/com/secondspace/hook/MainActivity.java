package com.secondspace.hook;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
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
import java.io.FileOutputStream;

/**
 * Two jobs in one screen:
 *   * in the main space: set / change the Space 2 PIN (PBKDF2, 120k iterations)
 *   * in Space 2: go back to the main space
 *
 * The app never needs root: it only writes into its own data dir, which the
 * root daemon polls.
 */
public class MainActivity extends Activity {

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

        pin1 = pinField();
        root.addView(pin1);
        pin2 = pinField();
        root.addView(pin2);

        TextView mainHint = new TextView(this);
        mainHint.setText("Your phone's normal (main) PIN. Typing it on Space 2's lock "
                + "screen brings you back here. Leave blank to keep the current one.");
        mainHint.setPadding(0, pad, 0, pad / 2);
        root.addView(mainHint);

        main1 = pinField();
        main1.setHint("Main PIN (optional)");
        root.addView(main1);
        main2 = pinField();
        main2.setHint("Main PIN again");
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
                File f = new File(getDataDir(), "secondspace.cfg");
                boolean ok = f.delete();
                request("reload", ok ? "Space 2 PIN removed." : "No PIN was set.");
                refreshStatus();
            }
        });
        root.addView(clear);

        refreshStatus();
    }

    private EditText pinField() {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setHint("PIN (" + Config.MIN_LEN + "-" + Config.MAX_LEN + " digits)");
        e.setGravity(Gravity.CENTER);
        e.setTextColor(Color.WHITE);
        return e;
    }

    private void savePin() {
        String a = pin1.getText().toString().trim();
        String b = pin2.getText().toString().trim();
        if (a.length() < Config.MIN_LEN || a.length() > Config.MAX_LEN) {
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
            if (m.length() < Config.MIN_LEN || m.length() > Config.MAX_LEN) {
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
            request("reload", "Space 2 PIN saved.");
            refreshStatus();
        } catch (Throwable t) {
            toast("Could not save: " + t);
        }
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

    private void refreshStatus() {
        Config cfg = Config.load(new File(getDataDir(), "secondspace.cfg"));
        status.setText("Space: " + spaceId()
                + "   |   Space 2 PIN: " + (cfg == null ? "not set" : "set")
                + "   |   Main PIN: "
                + (cfg != null && cfg.hasMain() ? "set" : "not set"));
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
