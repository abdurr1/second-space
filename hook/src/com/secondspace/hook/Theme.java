package com.secondspace.hook;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;

/**
 * Design tokens for the companion app.
 *
 * Two complete palettes (light / dark) with the same token names, so every
 * screen is written once. The choice is stored in the app's own preferences --
 * never in the daemon's config directory, which the root module owns and
 * watches.
 */
final class Theme {

    static final int MODE_SYSTEM = 0;
    static final int MODE_LIGHT = 1;
    static final int MODE_DARK = 2;

    private static final String PREFS = "secondspace.ui";
    private static final String KEY_MODE = "theme";

    static final Theme LIGHT = new Theme(false,
            0xFFF4F5F7, // bg
            0xFFFFFFFF, // card
            0xFFEDEFF3, // well (inputs, tonal buttons)
            0xFF0E1116, // text
            0xFF5B6472, // dim
            0xFF8A93A2, // faint
            0xFF2264E5, // accent
            0xFFE8EFFD, // accent soft
            0xFFFFFFFF, // on accent
            0xFF6C4DE0, // space (second profile)
            0xFFEFEAFE, // space soft
            0xFFE2E5EB, // line
            0xFF0F7B54, // good
            0xFFE3F4EB, // good soft
            0xFF9A6208, // warn
            0xFFFBEFD8, // warn soft
            0xFFB4322A, // bad
            0xFFFBE7E4); // bad soft

    static final Theme DARK = new Theme(true,
            0xFF0A0B0D,
            0xFF14161A,
            0xFF1E2127,
            0xFFF2F4F7,
            0xFFA9B1BD,
            0xFF767F8C,
            0xFF7DA6FF,
            0xFF18233C,
            0xFF07142B,
            0xFFB7A0FF,
            0xFF241D3D,
            0xFF242831,
            0xFF4ADE9B,
            0xFF12291F,
            0xFFF0C463,
            0xFF2A2313,
            0xFFFF8A7C,
            0xFF2A1715);

    final boolean dark;
    final int bg;
    final int card;
    final int well;
    final int text;
    final int dim;
    final int faint;
    final int accent;
    final int accentSoft;
    final int onAccent;
    final int space;
    final int spaceSoft;
    final int line;
    final int good;
    final int goodSoft;
    final int warn;
    final int warnSoft;
    final int bad;
    final int badSoft;

    private Theme(boolean dark, int bg, int card, int well, int text, int dim, int faint,
                  int accent, int accentSoft, int onAccent, int space, int spaceSoft,
                  int line, int good, int goodSoft, int warn, int warnSoft,
                  int bad, int badSoft) {
        this.dark = dark;
        this.bg = bg;
        this.card = card;
        this.well = well;
        this.text = text;
        this.dim = dim;
        this.faint = faint;
        this.accent = accent;
        this.accentSoft = accentSoft;
        this.onAccent = onAccent;
        this.space = space;
        this.spaceSoft = spaceSoft;
        this.line = line;
        this.good = good;
        this.goodSoft = goodSoft;
        this.warn = warn;
        this.warnSoft = warnSoft;
        this.bad = bad;
        this.badSoft = badSoft;
    }

    static int mode(Context c) {
        try {
            SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            int m = p.getInt(KEY_MODE, MODE_SYSTEM);
            return (m == MODE_LIGHT || m == MODE_DARK) ? m : MODE_SYSTEM;
        } catch (Throwable t) {
            return MODE_SYSTEM;
        }
    }

    static void setMode(Context c, int mode) {
        try {
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putInt(KEY_MODE, mode).apply();
        } catch (Throwable ignored) {
            // a preference that cannot be written only means the old theme stays
        }
    }

    static boolean systemDark(Context c) {
        int ui = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return ui == Configuration.UI_MODE_NIGHT_YES;
    }

    static Theme of(Context c) {
        int m = mode(c);
        boolean d = m == MODE_DARK || (m == MODE_SYSTEM && systemDark(c));
        return d ? DARK : LIGHT;
    }

    /** Blend two colours; used for the soft "active space" hero card. */
    static int mix(int a, int b, float f) {
        f = Math.max(0f, Math.min(1f, f));
        int ar = Color.red(a), ag = Color.green(a), ab = Color.blue(a);
        int br = Color.red(b), bg = Color.green(b), bb = Color.blue(b);
        return Color.rgb(
                Math.round(ar + (br - ar) * f),
                Math.round(ag + (bg - ag) * f),
                Math.round(ab + (bb - ab) * f));
    }
}
