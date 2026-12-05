package com.secondspace.hook;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * The companion app.
 *
 * The app never needs root: it writes requests into its own data dir, which the
 * root daemon polls, and reads back the state the daemon publishes next to it.
 * Every indicator on these screens is derived from those files (plus this
 * process's own user id). Nothing is shown as "ready" unless the daemon said so.
 *
 * Screens: Home, Profiles, Security, Diagnostics, Settings.
 */
public class MainActivity extends Activity {

    /** How long to give the daemon before its silence counts as a warning. */
    private static final long HANDSHAKE_MS = 3000L;
    /** How often the handshake re-reads the daemon's state file. */
    private static final long HANDSHAKE_POLL_MS = 250L;

    private static final String REPO = "https://github.com/abdurr1/second-space";
    private static final String DOCS_TROUBLESHOOTING =
            REPO + "/blob/main/docs/TROUBLESHOOTING.md";

    private enum Tab {
        HOME, PROFILES, SECURITY, DIAGNOSTICS, SETTINGS
    }

    private Theme t;
    private Tab tab = Tab.HOME;
    private ScrollView scroll;
    private LinearLayout navBar;
    private Snapshot snap;

    // Security screen fields (rebuilt with the screen).
    private EditText pin1;
    private EditText pin2;
    private EditText main1;
    private EditText main2;
    private TextView formError;

    private int spaceId() {
        return Process.myUid() / 100000;
    }

    // ------------------------------------------------------------------ setup

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        t = Theme.of(this);
        if (savedInstanceState != null) {
            String name = savedInstanceState.getString("tab");
            if (name != null) {
                try {
                    tab = Tab.valueOf(name);
                } catch (Throwable ignored) {
                    // unknown value: stay on Home
                }
            }
        }

        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(t.bg));
        // The platform theme still owns an action bar; the redesigned screens draw
        // their own headers, so it is removed rather than restyled.
        try {
            android.app.ActionBar bar = getActionBar();
            if (bar != null) {
                bar.hide();
            }
        } catch (Throwable ignored) {
            // no action bar to hide
        }
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);

        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(t.bg);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Hairline above the tab bar so the navigation reads as a surface of
        // its own in both themes.
        View hairline = new View(this);
        hairline.setBackgroundColor(t.line);
        root.addView(hairline, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dpi(this, 0.7f))));

        navBar = Ui.row(this);
        navBar.setBackgroundColor(t.bg);
        root.addView(navBar, Ui.matchWrap());

        setContentView(root);
        // The insets controller only exists once the decor view is attached, so
        // this must run after setContentView.
        applyBarIcons();
        applyInsets(root);
        buildNav();
        render(false);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("tab", tab.name());
    }

    @Override
    protected void onResume() {
        super.onResume();
        t = Theme.of(this);
        // Re-read the daemon's state whenever the app comes back to the front;
        // the files are the only source of truth and they change from outside.
        render(false);
    }

    @Override
    public void onBackPressed() {
        if (tab != Tab.HOME) {
            select(Tab.HOME);
            return;
        }
        super.onBackPressed();
    }

    private void applyBarIcons() {
        boolean light = !t.dark;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController c = getWindow().getInsetsController();
                if (c != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    c.setSystemBarsAppearance(light ? mask : 0, mask);
                }
            } else {
                int flags = getWindow().getDecorView().getSystemUiVisibility();
                if (light) {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                } else {
                    flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                }
                getWindow().getDecorView().setSystemUiVisibility(flags);
            }
        } catch (Throwable ignored) {
            // bar icon colour is cosmetic; never let it stop the app
        }
    }

    private void applyInsets(final View root) {
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int top;
                int bottom;
                int left = 0;
                int right = 0;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    android.graphics.Insets bars = insets.getInsets(
                            WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    top = bars.top;
                    bottom = bars.bottom;
                    left = bars.left;
                    right = bars.right;
                } else {
                    top = insets.getSystemWindowInsetTop();
                    bottom = insets.getSystemWindowInsetBottom();
                    left = insets.getSystemWindowInsetLeft();
                    right = insets.getSystemWindowInsetRight();
                }
                v.setPadding(left, top, right, bottom);
                return insets;
            }
        });
    }

    // --------------------------------------------------------------- navigation

    private void select(Tab next) {
        if (next == tab) {
            scroll.smoothScrollTo(0, 0);
            return;
        }
        tab = next;
        render(true);
        buildNav();
        scroll.scrollTo(0, 0);
    }

    private void buildNav() {
        navBar.removeAllViews();
        navBar.setPadding(Ui.dpi(this, 8), Ui.dpi(this, 6), Ui.dpi(this, 8), Ui.dpi(this, 8));
        addNavItem(Tab.HOME, Ui.IconView.HOME, "Home");
        addNavItem(Tab.PROFILES, Ui.IconView.USERS, "Profiles");
        addNavItem(Tab.SECURITY, Ui.IconView.SHIELD, "Security");
        addNavItem(Tab.DIAGNOSTICS, Ui.IconView.PULSE, "Diagnostics");
        addNavItem(Tab.SETTINGS, Ui.IconView.GEAR, "Settings");
    }

    private void addNavItem(final Tab target, String icon, String label) {
        final boolean active = tab == target;
        int color = active ? t.accent : t.faint;

        LinearLayout item = Ui.column(this);
        item.setGravity(Gravity.CENTER);
        item.setPadding(0, Ui.dpi(this, 8), 0, Ui.dpi(this, 6));
        item.setLayoutParams(Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        item.addView(new Ui.IconView(this, icon, color, 22));

        TextView text = Ui.text(this, t, label, 10.5f, color, active);
        text.setGravity(Gravity.CENTER);
        text.setPadding(0, Ui.dpi(this, 4), 0, 0);
        if (active) {
            text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
        item.addView(text);

        item.setBackground(Ui.ripple(this, Color.TRANSPARENT, 18,
                Theme.mix(t.bg, t.text, 0.06f)));
        item.setClickable(true);
        item.setFocusable(true);
        item.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                select(target);
            }
        });
        navBar.addView(item);
    }

    // ------------------------------------------------------------------ render

    private void render(boolean animate) {
        snap = readSnapshot();
        LinearLayout page = Ui.column(this);
        int side = Ui.dpi(this, 20);
        page.setPadding(side, Ui.dpi(this, 10), side, Ui.dpi(this, 24));

        switch (tab) {
            case PROFILES:
                buildProfiles(page);
                break;
            case SECURITY:
                buildSecurity(page);
                break;
            case DIAGNOSTICS:
                buildDiagnostics(page);
                break;
            case SETTINGS:
                buildSettings(page);
                break;
            case HOME:
            default:
                buildHome(page);
                break;
        }

        scroll.removeAllViews();
        scroll.addView(page);
        if (animate) {
            stagger(page);
        }
    }

    /** Cards rise and fade in order; short enough to stay out of the way. */
    private void stagger(LinearLayout page) {
        for (int i = 0; i < page.getChildCount(); i++) {
            View v = page.getChildAt(i);
            v.setAlpha(0f);
            v.setTranslationY(Ui.dp(this, 14));
            v.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(Math.min(i, 8) * 32L)
                    .setDuration(230)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator())
                    .start();
        }
    }

    private void add(LinearLayout page, View v, float topMarginDp) {
        LinearLayout.LayoutParams p = Ui.matchWrap();
        p.topMargin = Ui.dpi(this, topMarginDp);
        page.addView(v, p);
    }

    private void section(LinearLayout page, String label) {
        TextView v = Ui.sectionLabel(this, t, label);
        add(page, v, 22);
        ((LinearLayout.LayoutParams) v.getLayoutParams()).bottomMargin = Ui.dpi(this, 2);
    }

    // -------------------------------------------------------------------- home

    private void buildHome(LinearLayout page) {
        LinearLayout brand = Ui.row(this);
        brand.addView(new Ui.BrandView(this, t.accent, t.space, 44));

        LinearLayout words = Ui.column(this);
        LinearLayout.LayoutParams wlp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        wlp.leftMargin = Ui.dpi(this, 14);
        words.setLayoutParams(wlp);
        TextView name = Ui.text(this, t, "SecondSpace", 24, t.text, true);
        name.setLetterSpacing(-0.02f);
        words.addView(name);
        words.addView(Ui.text(this, t, "Two spaces, one lock screen", 12.5f, t.faint, false));
        brand.addView(words);
        page.addView(brand, Ui.matchWrap());

        // Active space hero
        LinearLayout hero = Ui.column(this);
        GradientDrawable heroBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{t.accentSoft, t.spaceSoft});
        heroBg.setCornerRadius(Ui.dp(this, Ui.RADIUS_CARD));
        heroBg.setStroke(Math.max(1, Ui.dpi(this, 1f)), t.line);
        hero.setBackground(heroBg);
        int hp = Ui.dpi(this, 22);
        hero.setPadding(hp, hp, hp, hp);

        hero.addView(Ui.sectionLabel(this, t, "Active space"));

        boolean inSpace2 = isCurrentKnown() && snap.spaceInt() > 0
                && snap.currentInt() == snap.spaceInt();
        TextView activeName = Ui.text(this, t,
                inSpace2 ? "Space 2" : isCurrentKnown() ? "Main space" : "Not reported",
                30, t.text, true);
        activeName.setLetterSpacing(-0.02f);
        LinearLayout.LayoutParams anlp = Ui.matchWrap();
        anlp.topMargin = Ui.dpi(this, 6);
        hero.addView(activeName, anlp);

        hero.addView(Ui.text(this, t, activeSpaceDetail(), 13, t.dim, false));

        LinearLayout heroFoot = Ui.row(this);
        LinearLayout.LayoutParams hflp = Ui.matchWrap();
        hflp.topMargin = Ui.dpi(this, 16);
        heroFoot.addView(Ui.pill(this, t, routeShort(), routeColor(), routeSoft()));
        heroFoot.addView(Ui.spacer(this, 0));
        hero.addView(heroFoot, hflp);

        add(page, hero, 20);

        // Profile cards
        section(page, "Profiles");
        add(page, profileCard(0), 8);
        add(page, profileCard(snap.spaceInt()), 10);

        // Health
        section(page, "Health");
        LinearLayout health = Ui.card(this, t);
        health.addView(healthRow("Root daemon", daemonDetail(), daemonValue(),
                daemonColor(), daemonColor()));
        health.addView(Ui.divider(this, t));
        health.addView(healthRow("Lock screen hook", hookDetail(), hookValue(),
                hookColor(), hookColor()));
        add(page, health, 8);

        // Quick actions
        section(page, "Quick actions");
        LinearLayout rowA = Ui.row(this);
        TextView sec = Ui.button(this, t, "Security", Ui.STYLE_TONAL,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        select(Tab.SECURITY);
                    }
                });
        sec.setLayoutParams(Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView diag = Ui.button(this, t, "Diagnostics", Ui.STYLE_TONAL,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        select(Tab.DIAGNOSTICS);
                    }
                });
        LinearLayout.LayoutParams dlp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dlp.leftMargin = Ui.dpi(this, 10);
        diag.setLayoutParams(dlp);
        rowA.addView(sec);
        rowA.addView(diag);
        add(page, rowA, 8);

        LinearLayout rowB = Ui.row(this);
        TextView copy = Ui.button(this, t, "Copy report", Ui.STYLE_TONAL,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        copyReport();
                    }
                });
        copy.setLayoutParams(Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView refresh = Ui.button(this, t, "Refresh", Ui.STYLE_TONAL,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        render(false);
                        toast("Status re-read from the daemon");
                    }
                });
        LinearLayout.LayoutParams rlp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rlp.leftMargin = Ui.dpi(this, 10);
        refresh.setLayoutParams(rlp);
        rowB.addView(copy);
        rowB.addView(refresh);
        add(page, rowB, 10);

        if (spaceId() != 0) {
            TextView back = Ui.wideButton(this, t, "Return to main space", Ui.STYLE_PRIMARY,
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            returnToMain();
                        }
                    });
            add(page, back, 18);
        }

        add(page, Ui.caption(this, t, "State read at " + time(snap.readAt)
                + " from the files the root module publishes."), 18);
    }

    private View profileCard(final int user) {
        boolean isSpace = user != 0;
        boolean active = isCurrentKnown() && snap.currentInt() == user;
        String title = isSpace ? "Space 2" : "Main space";
        String sub = isSpace
                ? (snap.spaceInt() > 0 ? "user " + snap.spaceInt() : "not created yet")
                : "user 0  \u00b7  your phone";
        String value;
        int valueColor;
        if (active) {
            value = "Active";
            valueColor = t.accent;
        } else if (isSpace && snap.spaceInt() <= 0) {
            value = "None";
            valueColor = t.faint;
        } else {
            value = "Inactive";
            valueColor = t.faint;
        }

        LinearLayout card = Ui.row(this);
        card.setBackground(Ui.stroked(this, t.card, active ? t.accent : t.line,
                Ui.RADIUS_CARD, active ? 1.5f : 1f));
        int p = Ui.dpi(this, 18);
        card.setPadding(p, p, p, p);
        card.setClickable(true);
        card.setFocusable(true);
        card.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Theme.mix(t.card, t.text, 0.06f)),
                Ui.stroked(this, t.card, active ? t.accent : t.line, Ui.RADIUS_CARD,
                        active ? 1.5f : 1f),
                Ui.round(this, 0xFFFFFFFF, Ui.RADIUS_CARD)));

        LinearLayout plate = Ui.column(this);
        int s = Ui.dpi(this, 44);
        plate.setBackground(Ui.round(this, isSpace ? t.spaceSoft : t.accentSoft, 15));
        plate.setGravity(Gravity.CENTER);
        plate.setLayoutParams(Ui.lp(s, s));
        plate.addView(new Ui.IconView(this, isSpace ? Ui.IconView.USERS : Ui.IconView.HOME,
                isSpace ? t.space : t.accent, 22));
        card.addView(plate);

        LinearLayout words = Ui.column(this);
        LinearLayout.LayoutParams wlp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        wlp.leftMargin = Ui.dpi(this, 14);
        words.setLayoutParams(wlp);
        words.addView(Ui.text(this, t, title, 16.5f, t.text, true));
        TextView subView = Ui.text(this, t, sub, 12.5f, t.faint, false);
        subView.setPadding(0, Ui.dpi(this, 3), 0, 0);
        words.addView(subView);
        card.addView(words);

        card.addView(Ui.pill(this, t, value, valueColor,
                active ? t.accentSoft : t.well));

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                select(Tab.PROFILES);
            }
        });
        return card;
    }

    private View healthRow(String title, String subtitle, String value, int valueColor,
                           int dotColor) {
        return Ui.infoRow(this, t, title, subtitle, value, valueColor, dotColor);
    }

    // ---------------------------------------------------------------- profiles

    private void buildProfiles(LinearLayout page) {
        page.addView(Ui.display(this, t, "Profiles"), Ui.matchWrap());
        TextView intro = Ui.body(this, t,
                "Which Android user each space maps to, and whether it is reachable "
                        + "from the lock screen right now.");
        add(page, intro, 8);

        LinearLayout main = profileDetail(0);
        add(page, main, 18);

        LinearLayout space = profileDetail(snap.spaceInt());
        add(page, space, 12);

        LinearLayout note = Ui.card(this, t);
        note.addView(noteHeader());
        TextView body = Ui.body(this, t,
                "Profiles are created and removed by the root module (ssctl), not by this "
                        + "app. Nothing on this screen creates, deletes or renames a user; it "
                        + "only reports what the daemon published.");
        body.setPadding(0, Ui.dpi(this, 10), 0, 0);
        note.addView(body);
        add(page, note, 18);
    }

    private View noteHeader() {
        LinearLayout r = Ui.row(this);
        r.addView(Ui.iconTag(this, t, Ui.IconView.SHIELD));
        TextView label = Ui.text(this, t, "Read-only", 13, t.dim, true);
        LinearLayout.LayoutParams p = Ui.wrapWrap();
        p.leftMargin = Ui.dpi(this, 10);
        label.setLayoutParams(p);
        r.addView(label);
        return r;
    }

    private LinearLayout profileDetail(int user) {
        boolean isSpace = user != 0;
        boolean active = isCurrentKnown() && snap.currentInt() == user;

        LinearLayout card = Ui.card(this, t);

        LinearLayout head = Ui.row(this);
        LinearLayout plate = Ui.column(this);
        int s = Ui.dpi(this, 46);
        plate.setBackground(Ui.round(this, isSpace ? t.spaceSoft : t.accentSoft, 15));
        plate.setGravity(Gravity.CENTER);
        plate.setLayoutParams(Ui.lp(s, s));
        plate.addView(new Ui.IconView(this, isSpace ? Ui.IconView.USERS : Ui.IconView.HOME,
                isSpace ? t.space : t.accent, 23));
        head.addView(plate);

        LinearLayout words = Ui.column(this);
        LinearLayout.LayoutParams wlp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        wlp.leftMargin = Ui.dpi(this, 14);
        words.setLayoutParams(wlp);
        words.addView(Ui.heading(this, t, isSpace ? "Space 2" : "Main space"));
        words.addView(Ui.text(this, t, isSpace ? "second profile" : "primary profile",
                12.5f, t.faint, false));
        head.addView(words);

        if (active) {
            head.addView(Ui.pill(this, t, "Active", t.accent, t.accentSoft));
        } else {
            head.addView(Ui.pill(this, t, "Inactive", t.faint, t.well));
        }
        card.addView(head);

        card.addView(Ui.divider(this, t));

        if (!isSpace) {
            card.addView(Ui.infoRow(this, t, "User id", null, "0", t.text, 0));
            card.addView(Ui.infoRow(this, t, "Main PIN verifier",
                    "Stored by this app for the way back",
                    snap.hasMain ? "set" : "not set",
                    snap.hasMain ? t.good : t.faint, 0));
            card.addView(Ui.infoRow(this, t, "Lock screen mirror",
                    "SystemUI's copy of the routing config",
                    snap.sys0 == null ? "?" : snap.sys0,
                    okColor(snap.sys0), 0));
            card.addView(Ui.infoRow(this, t, "Entry", "Space PIN typed on this keyguard",
                    snap.canEnterSpace() ? "armed" : "not armed",
                    snap.canEnterSpace() ? t.good : t.warn, 0));
        } else {
            card.addView(Ui.infoRow(this, t, "User id",
                    user > 0 ? null : "no second user has been recorded",
                    user > 0 ? Integer.toString(user) : "none",
                    user > 0 ? t.text : t.faint, 0));
            card.addView(Ui.infoRow(this, t, "Space PIN", "Open this space from user 0",
                    snap.spacePinSet ? "set" : "not set",
                    snap.spacePinSet ? t.good : t.faint, 0));
            card.addView(Ui.infoRow(this, t, "Lock screen mirror",
                    "SystemUI's copy inside this space",
                    snap.sysspace == null ? "?" : snap.sysspace,
                    okColor(snap.sysspace), 0));
            card.addView(Ui.infoRow(this, t, "Return path", "Main PIN typed in this space",
                    snap.hasMain ? "armed" : "not set",
                    snap.hasMain ? t.good : t.warn, 0));
        }

        card.addView(Ui.divider(this, t));
        card.addView(Ui.caption(this, t, "This app is running in user " + spaceId()
                + (isCurrentKnown() ? "  \u00b7  system reports user " + snap.currentInt() : "")));
        return card;
    }

    // ---------------------------------------------------------------- security

    private void buildSecurity(LinearLayout page) {
        page.addView(Ui.display(this, t, "Security"), Ui.matchWrap());
        page.addView(Ui.body(this, t,
                "PINs are routed by the lock screen hook. Both are stored only as "
                        + "PBKDF2-HMAC-SHA256 verifiers with independent salts."),
                Ui.matchWrap());

        if (spaceId() != 0) {
            buildInSpace(page);
            return;
        }

        LinearLayout status = Ui.card(this, t);
        status.addView(Ui.infoRow(this, t, "Space 2 PIN",
                "Typed on the main lock screen", snap.spacePinSet ? "set" : "not set",
                snap.spacePinSet ? t.good : t.warn, 0));
        status.addView(Ui.divider(this, t));
        status.addView(Ui.infoRow(this, t, "Main PIN",
                "Typed on Space 2's lock screen", snap.hasMain ? "set" : "not set",
                snap.hasMain ? t.good : t.warn, 0));
        add(page, status, 18);

        // Space PIN form
        section(page, "Space 2 PIN");
        pin1 = Ui.input(this, t, "New PIN (" + Config.MIN_LEN + "\u2013" + Config.MAX_LEN
                + " digits)");
        pin1.setLayoutParams(Ui.matchWrap());
        add(page, pin1, 4);

        pin2 = Ui.input(this, t, "Repeat new PIN");
        LinearLayout.LayoutParams p2lp = Ui.matchWrap();
        p2lp.topMargin = Ui.dpi(this, 10);
        page.addView(pin2, p2lp);

        section(page, "Main PIN (optional)");
        TextView mainHint = Ui.body(this, t,
                "Your phone's normal PIN. Typing it on Space 2's lock screen brings you "
                        + "back here. Leave blank to keep the current one.");
        add(page, mainHint, 2);

        main1 = Ui.input(this, t, "Main PIN");
        LinearLayout.LayoutParams m1lp = Ui.matchWrap();
        m1lp.topMargin = Ui.dpi(this, 10);
        page.addView(main1, m1lp);

        main2 = Ui.input(this, t, "Repeat main PIN");
        LinearLayout.LayoutParams m2lp = Ui.matchWrap();
        m2lp.topMargin = Ui.dpi(this, 10);
        page.addView(main2, m2lp);

        formError = Ui.text(this, t, "", 13, t.bad, true);
        formError.setVisibility(View.GONE);
        LinearLayout.LayoutParams felp = Ui.matchWrap();
        felp.topMargin = Ui.dpi(this, 12);
        page.addView(formError, felp);

        TextView save = Ui.wideButton(this, t, "Save Space 2 PIN", Ui.STYLE_PRIMARY,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        savePin();
                    }
                });
        LinearLayout.LayoutParams slp = Ui.matchWrap();
        slp.topMargin = Ui.dpi(this, 16);
        page.addView(save, slp);

        TextView clear = Ui.wideButton(this, t, "Forget Space 2 PIN", Ui.STYLE_DANGER,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        forgetPin();
                    }
                });
        LinearLayout.LayoutParams clp = Ui.matchWrap();
        clp.topMargin = Ui.dpi(this, 10);
        page.addView(clear, clp);

        section(page, "Main authentication");
        LinearLayout auth = Ui.card(this, t);
        TextView authBody = Ui.body(this, t,
                "Android verifies your phone PIN itself; this app cannot ask the system to "
                        + "check a PIN. The main PIN you type above is kept as a salted "
                        + "verifier so the main lock screen inside Space 2 can recognise it. "
                        + "If you change the phone's PIN, enter the new one here too, or the "
                        + "way back from Space 2 stops working.");
        auth.addView(authBody);
        add(page, auth, 8);

        section(page, "Authentication methods");
        LinearLayout methods = Ui.card(this, t);
        methods.addView(Ui.infoRow(this, t, "PIN routing", "Space and main PIN",
                "Active", t.good, t.good));
        methods.addView(Ui.divider(this, t));
        methods.addView(Ui.infoRow(this, t, "Fingerprint routing",
                "Thumb \u2192 main, index \u2192 Space 2",
                "Not available", t.warn, 0));
        methods.addView(Ui.divider(this, t));
        methods.addView(Ui.infoRow(this, t, "Face unlock routing",
                "Not planned for this release", "No", t.faint, 0));
        TextView methodsNote = Ui.caption(this, t,
                "Enrolled fingerprints are not identified to SystemUI, so a finger cannot "
                        + "select a space. The audit is in docs/FINGERPRINT-ROUTING.md.");
        methodsNote.setPadding(0, Ui.dpi(this, 12), 0, 0);
        methods.addView(methodsNote);
        add(page, methods, 8);
    }

    private void buildInSpace(LinearLayout page) {
        LinearLayout card = Ui.card(this, t);
        card.addView(noteHeader());
        TextView body = Ui.body(this, t,
                "You are in Space 2 (user " + spaceId() + "). The Space 2 PIN is managed "
                        + "from the main space. Typing your main PIN on this lock screen — or "
                        + "the button below — returns you to user 0.");
        body.setPadding(0, Ui.dpi(this, 12), 0, 0);
        card.addView(body);

        TextView back = Ui.wideButton(this, t, "Return to main space", Ui.STYLE_PRIMARY,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        returnToMain();
                    }
                });
        LinearLayout.LayoutParams blp = Ui.matchWrap();
        blp.topMargin = Ui.dpi(this, 16);
        card.addView(back, blp);
        add(page, card, 18);

        LinearLayout status = Ui.card(this, t);
        status.addView(Ui.infoRow(this, t, "Space PIN", null,
                snap.spacePinSet ? "set" : "not set",
                snap.spacePinSet ? t.good : t.faint, 0));
        status.addView(Ui.divider(this, t));
        status.addView(Ui.infoRow(this, t, "Return path", null,
                snap.hasMain ? "armed" : "not set",
                snap.hasMain ? t.good : t.warn, 0));
        status.addView(Ui.divider(this, t));
        status.addView(Ui.infoRow(this, t, "Router", null,
                snap.route == null ? "not reporting" : snap.route,
                routeColor(), routeColor()));
        add(page, status, 12);
    }

    // ------------------------------------------------------------- diagnostics

    private void buildDiagnostics(LinearLayout page) {
        page.addView(Ui.display(this, t, "Diagnostics"), Ui.matchWrap());
        page.addView(Ui.body(this, t,
                "Live values from the root daemon's state file. A component is only "
                        + "\u201cok\u201d when the daemon says it is."), Ui.matchWrap());

        section(page, "Services");
        LinearLayout services = Ui.card(this, t);
        services.addView(Ui.infoRow(this, t, "Root daemon",
                snap.hasState ? "publishes state for this user" : "no state file yet",
                daemonValue(), daemonColor(), daemonColor()));
        services.addView(Ui.divider(this, t));
        services.addView(Ui.infoRow(this, t, "Lock screen hook", hookDetail(),
                hookValue(), hookColor(), hookColor()));
        services.addView(Ui.divider(this, t));
        services.addView(Ui.infoRow(this, t, "Routing", routeDetail(),
                snap.route == null ? "unknown" : snap.route, routeColor(), routeColor()));
        add(page, services, 16);

        section(page, "Configuration sync");
        LinearLayout sync = Ui.card(this, t);
        sync.addView(Ui.infoRow(this, t, "Config file", "written by this app",
                snap.cfg == null ? "?" : snap.cfg, okColor(snap.cfg), 0));
        sync.addView(Ui.infoRow(this, t, "Main space mirror", "SystemUI, user 0",
                snap.sys0 == null ? "?" : snap.sys0, okColor(snap.sys0), 0));
        sync.addView(Ui.infoRow(this, t, "Space 2 mirror", "SystemUI, second user",
                snap.sysspace == null ? "?" : snap.sysspace, okColor(snap.sysspace), 0));
        add(page, sync, 10);

        section(page, "Environment");
        LinearLayout env = Ui.card(this, t);
        env.addView(Ui.infoRow(this, t, "This app runs in", null,
                "user " + spaceId(), t.text, 0));
        env.addView(Ui.infoRow(this, t, "System reports", "daemon's current user",
                isCurrentKnown() ? "user " + snap.currentInt() : "unknown",
                isCurrentKnown() ? t.text : t.faint, 0));
        env.addView(Ui.infoRow(this, t, "Space 2 user", null,
                snap.spaceInt() > 0 ? "user " + snap.spaceInt() : "none",
                snap.spaceInt() > 0 ? t.text : t.faint, 0));
        env.addView(Ui.divider(this, t));
        env.addView(Ui.infoRow(this, t, "Android", null, androidVersion(), t.dim, 0));
        env.addView(Ui.infoRow(this, t, "Device", null, deviceName(), t.dim, 0));
        env.addView(Ui.infoRow(this, t, "App version", null, versionName(), t.dim, 0));
        add(page, env, 10);

        section(page, "Error reporting");
        LinearLayout err = Ui.card(this, t);
        err.addView(Ui.body(this, t,
                "The hook logs to logcat under the tag SecondSpace; the daemon logs to "
                        + "ssctl log. The report below contains no PINs, hashes or salts."));
        TextView preview = Ui.mono(this, t, report());
        preview.setPadding(0, Ui.dpi(this, 12), 0, 0);
        err.addView(preview);

        TextView copy = Ui.wideButton(this, t, "Copy diagnostic report", Ui.STYLE_PRIMARY,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        copyReport();
                    }
                });
        LinearLayout.LayoutParams clp = Ui.matchWrap();
        clp.topMargin = Ui.dpi(this, 14);
        err.addView(copy, clp);
        add(page, err, 10);

        LinearLayout link = Ui.card(this, t);
        link.addView(Ui.navRow(this, t, Ui.IconView.LINK, "Troubleshooting guide",
                "Common states and what they mean", null, 0, 0,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openUrl(DOCS_TROUBLESHOOTING);
                    }
                }));
        add(page, link, 10);

        add(page, Ui.caption(this, t, "Read at " + time(snap.readAt)), 14);
    }

    // ----------------------------------------------------------------- settings

    private void buildSettings(LinearLayout page) {
        page.addView(Ui.display(this, t, "Settings"), Ui.matchWrap());

        section(page, "Appearance");
        LinearLayout appearance = Ui.card(this, t);
        appearance.addView(Ui.body(this, t,
                "The app follows the system by default. The choice is stored on this device."));
        appearance.addView(themePicker());
        add(page, appearance, 12);

        section(page, "About SecondSpace");
        LinearLayout about = Ui.card(this, t);
        LinearLayout head = Ui.row(this);
        head.addView(new Ui.BrandView(this, t.accent, t.space, 46));
        LinearLayout words = Ui.column(this);
        LinearLayout.LayoutParams wlp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        wlp.leftMargin = Ui.dpi(this, 14);
        words.setLayoutParams(wlp);
        words.addView(Ui.heading(this, t, "SecondSpace"));
        words.addView(Ui.text(this, t, "Companion app", 12.5f, t.faint, false));
        head.addView(words);
        about.addView(head);

        about.addView(Ui.divider(this, t));
        about.addView(Ui.infoRow(this, t, "Version", null, versionName(), t.text, 0));
        about.addView(Ui.infoRow(this, t, "Package", null, getPackageName(), t.dim, 0));
        about.addView(Ui.infoRow(this, t, "Module", "KernelSU / Magisk + LSPosed",
                "com.android.systemui", t.dim, 0));
        about.addView(Ui.infoRow(this, t, "This install", null, "user " + spaceId(),
                t.dim, 0));
        add(page, about, 12);

        section(page, "Open source");
        LinearLayout oss = Ui.card(this, t);
        oss.addView(Ui.body(this, t,
                "SecondSpace is free software under the MIT License. The companion app "
                        + "contains no third-party libraries; icons are drawn by the app."));
        oss.addView(Ui.divider(this, t));
        oss.addView(Ui.navRow(this, t, Ui.IconView.LINK, "Source on GitHub",
                "github.com/abdurr1/second-space", null, 0, 0,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openUrl(REPO);
                    }
                }));
        add(page, oss, 12);

        add(page, Ui.caption(this, t,
                "MIT License \u00b7 Copyright (c) 2026 Second Space contributors"), 16);
    }

    private View themePicker() {
        LinearLayout wrap = Ui.row(this);
        wrap.setBackground(Ui.round(this, t.well, 100));
        int p = Ui.dpi(this, 4);
        wrap.setPadding(p, p, p, p);
        LinearLayout.LayoutParams wlp = Ui.matchWrap();
        wlp.topMargin = Ui.dpi(this, 14);

        int mode = Theme.mode(this);
        wrap.addView(themeOption("System", Theme.MODE_SYSTEM, mode));
        wrap.addView(themeOption("Light", Theme.MODE_LIGHT, mode));
        wrap.addView(themeOption("Dark", Theme.MODE_DARK, mode));
        wrap.setLayoutParams(wlp);
        return wrap;
    }

    private View themeOption(String label, final int mode, int current) {
        boolean selected = mode == current;
        TextView v = Ui.text(this, t, label, 13.5f,
                selected ? t.text : t.dim, selected);
        v.setGravity(Gravity.CENTER);
        int padV = Ui.dpi(this, 10);
        v.setPadding(Ui.dpi(this, 8), padV, Ui.dpi(this, 8), padV);
        v.setLayoutParams(Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (selected) {
            v.setBackground(Ui.round(this, t.card, 100));
            v.setElevation(Ui.dp(this, 1));
        } else {
            v.setBackgroundColor(Color.TRANSPARENT);
        }
        v.setClickable(true);
        v.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                Theme.setMode(MainActivity.this, mode);
                recreate();
            }
        });
        return v;
    }

    // ------------------------------------------------------------------- data

    /** Everything the screens show, read once per render from the daemon's files. */
    private static final class Snapshot {
        String cfg;
        String sys0;
        String sysspace;
        String hook;
        String route;
        String space;
        String current;
        String daemon;
        boolean hasState;
        boolean spacePinSet;
        boolean hasMain;
        long readAt;

        /** The daemon's current user, or -1 when it has not published one. */
        int currentInt() {
            return parseInt(current);
        }

        /** The second user's id, or -1. */
        int spaceInt() {
            return parseInt(space);
        }

        boolean canEnterSpace() {
            return spacePinSet && spaceInt() > 0 && "ready".equals(route);
        }

        private static int parseInt(String s) {
            if (s == null) {
                return -1;
            }
            try {
                return Integer.parseInt(s.trim());
            } catch (Throwable t) {
                return -1;
            }
        }
    }

    private Snapshot readSnapshot() {
        Snapshot s = new Snapshot();
        s.hasState = new File(getDataDir(), "secondspace.state").isFile();
        s.cfg = stateValue("cfg");
        s.sys0 = stateValue("sys0");
        s.sysspace = stateValue("sysspace");
        s.hook = stateValue("hook");
        s.route = stateValue("route");
        s.space = stateValue("space");
        s.current = stateValue("current");
        s.daemon = stateValue("daemon");
        s.readAt = System.currentTimeMillis();

        Config cfg = Config.load(new File(getDataDir(), "secondspace.cfg"));
        s.spacePinSet = cfg != null;
        s.hasMain = cfg != null && cfg.hasMain();
        return s;
    }

    private boolean isCurrentKnown() {
        return snap != null && snap.currentInt() >= 0;
    }

    private int okColor(String v) {
        if ("ok".equals(v) || "present".equals(v) || "loaded".equals(v)) {
            return t.good;
        }
        if (v == null) {
            return t.faint;
        }
        if ("missing".equals(v)) {
            return t.bad;
        }
        if ("no-space".equals(v)) {
            return t.faint;
        }
        return t.warn;
    }

    private int routeColor() {
        if (snap == null || snap.route == null) {
            return t.warn;
        }
        if ("ready".equals(snap.route)) {
            return t.good;
        }
        if ("conflict".equals(snap.route) || "no-mirror".equals(snap.route)
                || "no-hook".equals(snap.route)) {
            return t.bad;
        }
        return t.warn;
    }

    private int routeSoft() {
        int c = routeColor();
        if (c == t.good) {
            return t.goodSoft;
        }
        if (c == t.bad) {
            return t.badSoft;
        }
        return t.warnSoft;
    }

    private String routeShort() {
        if (snap == null || snap.route == null) {
            return "Daemon not reporting";
        }
        if ("ready".equals(snap.route)) {
            return "Routing ready";
        }
        if ("off".equals(snap.route)) {
            return "Off \u2014 no PIN";
        }
        if ("no-space".equals(snap.route)) {
            return "Off \u2014 no Space 2 user";
        }
        if ("no-mirror".equals(snap.route)) {
            return "Mirror missing";
        }
        if ("no-hook".equals(snap.route)) {
            return "Hook not loaded";
        }
        if ("conflict".equals(snap.route)) {
            return "Conflict";
        }
        return snap.route;
    }

    private String routeDetail() {
        if (snap == null || snap.route == null) {
            return "the daemon has not published a route";
        }
        if ("ready".equals(snap.route)) {
            return "config, both mirrors and the hook";
        }
        if ("off".equals(snap.route)) {
            return "no Space 2 PIN set";
        }
        if ("no-space".equals(snap.route)) {
            return "no Space 2 user configured";
        }
        if ("no-mirror".equals(snap.route)) {
            return "config saved, a SystemUI mirror is missing";
        }
        if ("no-hook".equals(snap.route)) {
            return "mirrors installed, hook not loaded";
        }
        if ("conflict".equals(snap.route)) {
            return "two conflicting records; run ssctl adopt <id>";
        }
        return "reported as " + snap.route;
    }

    private String activeSpaceDetail() {
        if (snap == null) {
            return "";
        }
        if (!isCurrentKnown()) {
            return "The root daemon has not reported which user is active. "
                    + "This app is running in user " + spaceId() + ".";
        }
        if (snap.currentInt() == 0) {
            return "user 0 \u00b7 your phone's own profile";
        }
        return "user " + snap.currentInt() + " \u00b7 second profile";
    }

    private String daemonValue() {
        if (snap == null || !snap.hasState) {
            return "not reporting";
        }
        if (snap.daemon != null && !snap.daemon.isEmpty()) {
            return "pid " + snap.daemon;
        }
        return "running";
    }

    private int daemonColor() {
        return snap != null && snap.hasState ? t.good : t.bad;
    }

    private String daemonDetail() {
        return snap != null && snap.hasState
                ? "publishing state to this user"
                : "no state file (module off, or wrong user)";
    }

    private String hookValue() {
        if (snap == null || snap.hook == null) {
            return "unknown";
        }
        if ("loaded".equals(snap.hook)) {
            return "loaded";
        }
        if ("stale".equals(snap.hook)) {
            return "stale";
        }
        return "missing";
    }

    private int hookColor() {
        if (snap == null || snap.hook == null) {
            return t.faint;
        }
        return "loaded".equals(snap.hook) ? t.good : t.bad;
    }

    private String hookDetail() {
        if (snap == null || snap.hook == null) {
            return "the daemon has not published a hook state";
        }
        if ("loaded".equals(snap.hook)) {
            return "heartbeat from this boot, in SystemUI";
        }
        if ("stale".equals(snap.hook)) {
            return "heartbeat is from another boot or version";
        }
        return "no heartbeat (check the LSPosed scope)";
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "unknown";
        }
    }

    private String androidVersion() {
        return "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")";
    }

    private String deviceName() {
        String m = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER;
        String model = Build.MODEL == null ? "" : Build.MODEL;
        if (model.toLowerCase(Locale.US).startsWith(m.toLowerCase(Locale.US))) {
            return model;
        }
        return (m + " " + model).trim();
    }

    private static String time(long ms) {
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(ms));
    }

    /**
     * The copyable report. Deliberately built from ids and states only: the
     * config file is never read into it, so no verifier, salt or PIN can leak.
     */
    private String report() {
        StringBuilder b = new StringBuilder();
        b.append("SecondSpace ").append(versionName())
                .append("  \u00b7  ").append(time(snap.readAt)).append('\n');
        b.append("device   ").append(deviceName()).append("  ").append(androidVersion())
                .append('\n');
        b.append("user     this=").append(spaceId())
                .append(" current=").append(isCurrentKnown() ? snap.currentInt() : "?")
                .append(" space2=").append(snap.spaceInt() > 0 ? snap.spaceInt() : "none")
                .append('\n');
        b.append("route    ").append(snap.route == null ? "?" : snap.route).append('\n');
        b.append("files    cfg=").append(snap.cfg == null ? "?" : snap.cfg)
                .append(" sys0=").append(snap.sys0 == null ? "?" : snap.sys0)
                .append(" sysspace=").append(snap.sysspace == null ? "?" : snap.sysspace)
                .append('\n');
        b.append("hook     ").append(snap.hook == null ? "?" : snap.hook)
                .append("   daemon pid ").append(snap.daemon == null ? "?" : snap.daemon)
                .append('\n');
        b.append("secrets  excluded (no PINs, hashes or salts)");
        return b.toString();
    }

    // ------------------------------------------------------------- PIN actions

    private void savePin() {
        String a = pin1.getText().toString().trim();
        String b = pin2.getText().toString().trim();
        if (!Config.isValidPin(a)) {
            showError("PIN must be " + Config.MIN_LEN + "-" + Config.MAX_LEN + " digits");
            return;
        }
        if (!a.equals(b)) {
            showError("The two PINs do not match");
            return;
        }
        String m = main1.getText().toString().trim();
        String m2 = main2.getText().toString().trim();
        if (!m.isEmpty()) {
            if (!Config.isValidPin(m)) {
                showError("Main PIN must be " + Config.MIN_LEN + "-" + Config.MAX_LEN
                        + " digits");
                return;
            }
            if (!m.equals(m2)) {
                showError("The two main PINs do not match");
                return;
            }
            if (m.equals(a)) {
                showError("The main PIN and the Space 2 PIN must be different");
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
            hideError();
            request("reload", "Space 2 PIN saved\u2026");
            awaitDaemon("Space 2 PIN saved.", true);
        } catch (Throwable err) {
            showError("Could not save: " + err);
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
        render(false);
    }

    private void returnToMain() {
        String nonce = request("enter0", "Returning to the main space\u2026");
        awaitAck(nonce);
    }

    private void showError(String message) {
        if (formError != null) {
            formError.setText(message);
            formError.setVisibility(View.VISIBLE);
            formError.setAlpha(0f);
            formError.animate().alpha(1f).setDuration(140).start();
        } else {
            toast(message);
        }
    }

    private void hideError() {
        if (formError != null) {
            formError.setVisibility(View.GONE);
        }
    }

    /**
     * Poll the daemon's published state, then report success or a warning. A
     * single read 1.5 s after the request raced the daemon's 2 s publish tick,
     * so a successful save could be reported as "not applied yet".
     */
    private void awaitDaemon(final String success, final boolean expectPresent) {
        final Handler h = new Handler(Looper.getMainLooper());
        final long deadline = System.currentTimeMillis() + HANDSHAKE_MS;
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                render(false);
                String cfg = stateValue("cfg");
                if (cfg == null) {
                    toast("Saved in the app, but the root daemon is not reporting. "
                            + "Is the module installed, enabled and running?");
                    return;
                }
                if ("present".equals(cfg) == expectPresent) {
                    toast(success);
                    return;
                }
                if (System.currentTimeMillis() < deadline) {
                    h.postDelayed(this, HANDSHAKE_POLL_MS);
                    return;
                }
                toast("The root daemon has not applied the change yet "
                        + "(cfg=" + cfg + "). Try again in a moment.");
            }
        }, HANDSHAKE_POLL_MS);
    }

    /** Writes a request with a unique id; returns that id, or null on failure. */
    private String request(String command, String toastMessage) {
        try {
            File f = new File(getDataDir(), "secondspace.request");
            String nonce = Long.toString(System.currentTimeMillis(), 36);
            FileOutputStream fos = new FileOutputStream(f);
            try {
                fos.write((command + " " + nonce).getBytes("UTF-8"));
                fos.getFD().sync();
            } finally {
                fos.close();
            }
            toast(toastMessage);
            return nonce;
        } catch (Throwable err) {
            toast("Request failed: " + err);
            return null;
        }
    }

    /** Report what the daemon acknowledged for a request id. */
    private void awaitAck(final String nonce) {
        if (nonce == null) {
            return;
        }
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                String state = ackState(nonce);
                if (state == null) {
                    toast("No confirmation from the root daemon yet. "
                            + "Check `ssctl log` if nothing happens.");
                } else if ("ok".equals(state)) {
                    toast("The daemon completed the request.");
                } else if ("failed".equals(state) || "rejected".equals(state)) {
                    toast("The daemon reported: " + state);
                } else {
                    toast("The daemon is " + state + "\u2026");
                }
            }
        }, 3500L);
    }

    private String ackState(String nonce) {
        File f = new File(getDataDir(), "secondspace.ack");
        if (!f.isFile()) {
            return null;
        }
        try {
            FileInputStream in = new FileInputStream(f);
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

    // ------------------------------------------------------------------ extras

    private void copyReport() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) {
                toast("Clipboard unavailable");
                return;
            }
            cm.setPrimaryClip(ClipData.newPlainText("SecondSpace diagnostics", report()));
            toast("Diagnostic report copied (no secrets)");
        } catch (Throwable err) {
            toast("Could not copy: " + err);
        }
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable err) {
            toast("No app can open that link");
        }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
