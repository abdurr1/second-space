package com.secondspace.hook;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Small view toolkit for the companion UI.
 *
 * Everything is built in code: the APK is compiled with aapt2 + d8 and has no
 * AndroidX or resource pipeline, so a "design system" here means one palette
 * ({@link Theme}), one set of builders, and icons drawn on a 24-unit grid so
 * their strokes stay consistent.
 */
final class Ui {

    /** Corner radius of a card, in dp. One UI's large rounded containers. */
    static final int RADIUS_CARD = 26;
    static final int RADIUS_WELL = 16;

    private Ui() {
    }

    static float dp(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics());
    }

    static int dpi(Context c, float v) {
        return Math.round(dp(c, v));
    }

    // ---------------------------------------------------------------- shapes

    static GradientDrawable round(Context c, int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    static GradientDrawable stroked(Context c, int fill, int stroke, float radiusDp,
                                    float strokeDp) {
        GradientDrawable d = round(c, fill, radiusDp);
        d.setStroke(dpi(c, strokeDp), stroke);
        return d;
    }

    static GradientDrawable oval(Context c, int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    /** Rounded, rippling background for anything tappable. */
    static RippleDrawable ripple(Context c, int fill, float radiusDp, int rippleColor) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor),
                round(c, fill, radiusDp), round(c, 0xFFFFFFFF, radiusDp));
    }

    // ------------------------------------------------------------ typography

    private static final String SANS = "sans-serif";
    private static final String MEDIUM = "sans-serif-medium";

    static TextView text(Context c, Theme t, String s, float sizeSp, int color, boolean medium) {
        TextView v = new TextView(c);
        v.setText(s);
        v.setTextSize(sizeSp);
        v.setTextColor(color);
        v.setTypeface(Typeface.create(medium ? MEDIUM : SANS, Typeface.NORMAL));
        v.setIncludeFontPadding(false);
        v.setLineSpacing(dp(c, 3), 1f);
        return v;
    }

    static TextView display(Context c, Theme t, String s) {
        TextView v = text(c, t, s, 30, t.text, true);
        v.setLetterSpacing(-0.02f);
        return v;
    }

    static TextView heading(Context c, Theme t, String s) {
        TextView v = text(c, t, s, 19, t.text, true);
        v.setLetterSpacing(-0.01f);
        return v;
    }

    static TextView body(Context c, Theme t, String s) {
        return text(c, t, s, 14, t.dim, false);
    }

    static TextView caption(Context c, Theme t, String s) {
        return text(c, t, s, 12, t.faint, false);
    }

    static TextView sectionLabel(Context c, Theme t, String s) {
        TextView v = text(c, t, s.toUpperCase(), 11.5f, t.faint, true);
        v.setLetterSpacing(0.09f);
        return v;
    }

    static TextView mono(Context c, Theme t, String s) {
        TextView v = text(c, t, s, 12, t.dim, false);
        v.setTypeface(Typeface.MONOSPACE);
        v.setLineSpacing(dp(c, 4), 1f);
        return v;
    }

    // ----------------------------------------------------------- containers

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    static LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    static LinearLayout.LayoutParams wrapWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    /** A card: flat fill, hairline border, 26dp corners, 20dp inner padding. */
    static LinearLayout card(Context c, Theme t) {
        LinearLayout l = column(c);
        l.setBackground(stroked(c, t.card, t.line, RADIUS_CARD, 1f));
        int p = dpi(c, 20);
        l.setPadding(p, p, p, p);
        return l;
    }

    static View divider(Context c, Theme t) {
        View v = new View(c);
        v.setBackgroundColor(t.line);
        LinearLayout.LayoutParams p = lp(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dpi(c, 0.7f)));
        p.topMargin = dpi(c, 12);
        p.bottomMargin = dpi(c, 12);
        v.setLayoutParams(p);
        return v;
    }

    static View spacer(Context c, float dp) {
        View v = new View(c);
        v.setLayoutParams(lp(1, dpi(c, dp)));
        return v;
    }

    /** Soft circular plate behind a small icon. */
    static View iconPlate(Context c, int bgColor, float sizeDp) {
        View v = new View(c);
        v.setBackground(oval(c, bgColor));
        int s = dpi(c, sizeDp);
        v.setLayoutParams(lp(s, s));
        return v;
    }

    // --------------------------------------------------------------- pieces

    static TextView pill(Context c, Theme t, String label, int fg, int bg) {
        TextView v = text(c, t, label, 11.5f, fg, true);
        v.setBackground(round(c, bg, 100));
        int h = dpi(c, 8), w = dpi(c, 10);
        v.setPadding(w, h, w, h);
        v.setGravity(Gravity.CENTER);
        v.setSingleLine(true);
        return v;
    }

    static View dot(Context c, int color, float sizeDp) {
        View v = new View(c);
        v.setBackground(oval(c, color));
        int s = dpi(c, sizeDp);
        v.setLayoutParams(lp(s, s));
        return v;
    }

    /**
     * Title / subtitle on the left, value on the right. The dot is optional
     * (pass -1 for none) and always reflects a real state, never decoration.
     */
    static LinearLayout infoRow(Context c, Theme t, String title, String subtitle,
                                String value, int valueColor, int dotColor) {
        LinearLayout r = row(c);
        int vpad = dpi(c, 9);
        r.setPadding(0, vpad, 0, vpad);

        LinearLayout left = column(c);
        left.setLayoutParams(lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        left.addView(text(c, t, title, 14.5f, t.text, false));
        if (subtitle != null && subtitle.length() > 0) {
            TextView s = text(c, t, subtitle, 12.5f, t.faint, false);
            s.setPadding(0, dpi(c, 3), 0, 0);
            left.addView(s);
        }
        r.addView(left);

        if (value != null) {
            LinearLayout right = row(c);
            if (dotColor != 0) {
                right.addView(dot(c, dotColor, 7));
                View gap = new View(c);
                gap.setLayoutParams(lp(dpi(c, 7), 1));
                right.addView(gap);
            }
            TextView val = text(c, t, value, 13.5f, valueColor, true);
            val.setGravity(Gravity.END);
            right.addView(val);
            LinearLayout.LayoutParams rlp = wrapWrap();
            rlp.leftMargin = dpi(c, 12);
            right.setLayoutParams(rlp);
            r.addView(right);
        }
        return r;
    }

    /** A whole row that behaves like a list item and can be tapped. */
    static LinearLayout navRow(Context c, Theme t, String icon, String title, String subtitle,
                               String value, int valueColor, int dotColor,
                               View.OnClickListener click) {
        LinearLayout r = infoRow(c, t, title, subtitle, value, valueColor, dotColor);
        if (icon != null) {
            r.addView(iconTag(c, t, icon), 0);
            LinearLayout.LayoutParams p =
                    (LinearLayout.LayoutParams) r.getChildAt(0).getLayoutParams();
            p.rightMargin = dpi(c, 14);
        }
        int p = dpi(c, 8);
        r.setPadding(dpi(c, 6), p, dpi(c, 6), p);
        if (click != null) {
            r.setOnClickListener(click);
            r.setClickable(true);
            r.setFocusable(true);
            r.setBackground(ripple(c, Color.TRANSPARENT, 14, Theme.mix(t.card, t.text, 0.06f)));
        }
        return r;
    }

    static View iconTag(Context c, Theme t, String icon) {
        LinearLayout plate = column(c);
        int s = dpi(c, 38);
        plate.setBackground(round(c, t.well, 13));
        plate.setGravity(Gravity.CENTER);
        plate.setLayoutParams(lp(s, s));
        plate.addView(new IconView(c, icon, t.text, 19));
        return plate;
    }

    static final int STYLE_PRIMARY = 0;
    static final int STYLE_TONAL = 1;
    static final int STYLE_OUTLINE = 2;
    static final int STYLE_DANGER = 3;

    static TextView button(Context c, Theme t, String label, int style, View.OnClickListener click) {
        TextView b = text(c, t, label, 15, t.text, true);
        b.setGravity(Gravity.CENTER);
        int padV = dpi(c, 14);
        b.setPadding(dpi(c, 18), padV, dpi(c, 18), padV);
        switch (style) {
            case STYLE_PRIMARY:
                b.setTextColor(t.onAccent);
                b.setBackground(ripple(c, t.accent, 100, Theme.mix(t.accent, t.onAccent, 0.25f)));
                break;
            case STYLE_TONAL:
                b.setBackground(ripple(c, t.well, 100, Theme.mix(t.well, t.text, 0.08f)));
                break;
            case STYLE_DANGER:
                b.setTextColor(t.bad);
                b.setBackground(ripple(c, t.badSoft, 100, Theme.mix(t.badSoft, t.bad, 0.12f)));
                break;
            case STYLE_OUTLINE:
            default:
                b.setBackground(ripple(c, t.card, 100, Theme.mix(t.card, t.text, 0.06f)));
                b.setBackground(new RippleDrawable(
                        ColorStateList.valueOf(Theme.mix(t.card, t.text, 0.06f)),
                        stroked(c, t.card, t.line, 100, 1f),
                        round(c, 0xFFFFFFFF, 100)));
                break;
        }
        b.setOnClickListener(click);
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    static EditText input(Context c, Theme t, String hint) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(t.faint);
        e.setTextColor(t.text);
        e.setTextSize(16);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setBackground(ripple(c, t.well, RADIUS_WELL, Theme.mix(t.well, t.text, 0.05f)));
        int p = dpi(c, 16);
        e.setPadding(p, p, p, p);
        e.setIncludeFontPadding(false);
        e.setSingleLine(true);
        // setSingleLine() may re-apply the input type; mask explicitly so a PIN
        // is never readable on screen (or in a screenshot). The password
        // transformation also switches the field to the platform's monospace
        // face, so the typeface is set last to keep the app's typography.
        e.setTransformationMethod(
                android.text.method.PasswordTransformationMethod.getInstance());
        e.setTypeface(Typeface.create(MEDIUM, Typeface.NORMAL));
        e.setLetterSpacing(0f);
        e.setGravity(Gravity.CENTER_VERTICAL);
        return e;
    }

    /** Filled primary button the full width of its column. */
    static TextView wideButton(Context c, Theme t, String label, int style,
                               View.OnClickListener click) {
        TextView b = button(c, t, label, style, click);
        b.setLayoutParams(matchWrap());
        return b;
    }

    // ------------------------------------------------------------------ icons

    /**
     * A stroked glyph drawn on a 24x24 grid and scaled to the view. All icons
     * use the same 1.7-unit stroke and round caps so they read as one family.
     */
    static final class IconView extends View {
        static final String HOME = "home";
        static final String USERS = "users";
        static final String SHIELD = "shield";
        static final String PULSE = "pulse";
        static final String GEAR = "gear";
        static final String COPY = "copy";
        static final String CHECK = "check";
        static final String ALERT = "alert";
        static final String REFRESH = "refresh";
        static final String BACK = "back";
        static final String CHEVRON = "chevron";
        static final String LINK = "link";
        static final String MOON = "moon";

        private final String name;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        IconView(Context c, String name, int color, float sizeDp) {
            super(c);
            this.name = name;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.7f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(color);
            int s = dpi(c, sizeDp);
            setLayoutParams(lp(s, s));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float s = Math.min(getWidth(), getHeight());
            canvas.save();
            canvas.scale(s / 24f, s / 24f);
            path.reset();
            if (HOME.equals(name)) {
                path.moveTo(3.2f, 11.1f);
                path.lineTo(12f, 4.1f);
                path.lineTo(20.8f, 11.1f);
                path.moveTo(5.6f, 9.4f);
                path.lineTo(5.6f, 19.9f);
                path.lineTo(18.4f, 19.9f);
                path.lineTo(18.4f, 9.4f);
                canvas.drawPath(path, paint);
                canvas.drawLine(10.1f, 19.9f, 10.1f, 14.6f, paint);
                canvas.drawLine(13.9f, 19.9f, 13.9f, 14.6f, paint);
            } else if (USERS.equals(name)) {
                path.addCircle(9.2f, 8.6f, 3.3f, Path.Direction.CW);
                canvas.drawPath(path, paint);
                path.reset();
                path.moveTo(2.9f, 19.4f);
                path.cubicTo(3.6f, 16.1f, 6f, 14.5f, 9.2f, 14.5f);
                path.cubicTo(12.4f, 14.5f, 14.8f, 16.1f, 15.5f, 19.4f);
                canvas.drawPath(path, paint);
                path.reset();
                path.moveTo(15.9f, 5.9f);
                path.cubicTo(17.9f, 6.4f, 17.9f, 10.5f, 15.9f, 11.3f);
                path.moveTo(17.4f, 14.9f);
                path.cubicTo(19.6f, 15.5f, 20.7f, 17.1f, 21.1f, 19.4f);
                canvas.drawPath(path, paint);
            } else if (SHIELD.equals(name)) {
                path.moveTo(12f, 3.2f);
                path.lineTo(19.4f, 6f);
                path.lineTo(19.4f, 11.9f);
                path.cubicTo(19.4f, 16.4f, 16.4f, 19.4f, 12f, 20.8f);
                path.cubicTo(7.6f, 19.4f, 4.6f, 16.4f, 4.6f, 11.9f);
                path.lineTo(4.6f, 6f);
                path.close();
                canvas.drawPath(path, paint);
                path.reset();
                path.moveTo(8.9f, 11.9f);
                path.lineTo(11.2f, 14.2f);
                path.lineTo(15.4f, 9.6f);
                canvas.drawPath(path, paint);
            } else if (PULSE.equals(name)) {
                path.moveTo(2.6f, 12.2f);
                path.lineTo(6.6f, 12.2f);
                path.lineTo(8.9f, 6.4f);
                path.lineTo(12.4f, 18f);
                path.lineTo(15f, 11.2f);
                path.lineTo(16.7f, 14.4f);
                path.lineTo(21.4f, 14.4f);
                canvas.drawPath(path, paint);
            } else if (GEAR.equals(name)) {
                // Three sliders: the settings glyph, drawn with the same stroke.
                canvas.drawLine(3.6f, 6.4f, 20.4f, 6.4f, paint);
                canvas.drawLine(3.6f, 12f, 20.4f, 12f, paint);
                canvas.drawLine(3.6f, 17.6f, 20.4f, 17.6f, paint);
                Paint fill = new Paint(paint);
                fill.setStyle(Paint.Style.FILL);
                canvas.drawCircle(8.4f, 6.4f, 2.5f, fill);
                canvas.drawCircle(15.2f, 12f, 2.5f, fill);
                canvas.drawCircle(7.2f, 17.6f, 2.5f, fill);
                canvas.drawCircle(8.4f, 6.4f, 2.5f, paint);
                canvas.drawCircle(15.2f, 12f, 2.5f, paint);
                canvas.drawCircle(7.2f, 17.6f, 2.5f, paint);
            } else if (COPY.equals(name)) {
                RectF r = new RectF(8.6f, 8.6f, 20.6f, 20.6f);
                canvas.drawRoundRect(r, 3.4f, 3.4f, paint);
                path.moveTo(6.1f, 15.4f);
                path.lineTo(5.2f, 15.4f);
                path.cubicTo(4.1f, 15.4f, 3.4f, 14.7f, 3.4f, 13.6f);
                path.lineTo(3.4f, 5.2f);
                path.cubicTo(3.4f, 4.1f, 4.1f, 3.4f, 5.2f, 3.4f);
                path.lineTo(13.6f, 3.4f);
                path.cubicTo(14.7f, 3.4f, 15.4f, 4.1f, 15.4f, 5.2f);
                path.lineTo(15.4f, 6.1f);
                canvas.drawPath(path, paint);
            } else if (CHECK.equals(name)) {
                path.moveTo(4.8f, 12.6f);
                path.lineTo(9.6f, 17.4f);
                path.lineTo(19.4f, 6.8f);
                canvas.drawPath(path, paint);
            } else if (ALERT.equals(name)) {
                path.moveTo(12f, 4.2f);
                path.lineTo(21f, 19.6f);
                path.lineTo(3f, 19.6f);
                path.close();
                canvas.drawPath(path, paint);
                canvas.drawLine(12f, 9.6f, 12f, 13.9f, paint);
                canvas.drawPoint(12f, 17f, paint);
            } else if (REFRESH.equals(name)) {
                path.addArc(new RectF(4.2f, 4.2f, 19.8f, 19.8f), -55f, 290f);
                canvas.drawPath(path, paint);
                path.reset();
                path.moveTo(20.2f, 3.6f);
                path.lineTo(20.2f, 9.2f);
                path.lineTo(14.7f, 9.2f);
                canvas.drawPath(path, paint);
            } else if (BACK.equals(name)) {
                path.moveTo(14.6f, 5.2f);
                path.lineTo(7.4f, 12.2f);
                path.lineTo(14.6f, 19.2f);
                canvas.drawPath(path, paint);
            } else if (CHEVRON.equals(name)) {
                path.moveTo(9.4f, 5.6f);
                path.lineTo(16.2f, 12.2f);
                path.lineTo(9.4f, 18.8f);
                canvas.drawPath(path, paint);
            } else if (LINK.equals(name)) {
                path.moveTo(10.2f, 13.8f);
                path.cubicTo(11.6f, 15.2f, 13.9f, 15.2f, 15.3f, 13.8f);
                path.lineTo(18.4f, 10.7f);
                path.cubicTo(19.8f, 9.3f, 19.8f, 7f, 18.4f, 5.6f);
                path.cubicTo(17f, 4.2f, 14.7f, 4.2f, 13.3f, 5.6f);
                path.lineTo(11.7f, 7.2f);
                canvas.drawPath(path, paint);
                path.reset();
                path.moveTo(13.8f, 10.2f);
                path.cubicTo(12.4f, 8.8f, 10.1f, 8.8f, 8.7f, 10.2f);
                path.lineTo(5.6f, 13.3f);
                path.cubicTo(4.2f, 14.7f, 4.2f, 17f, 5.6f, 18.4f);
                path.cubicTo(7f, 19.8f, 9.3f, 19.8f, 10.7f, 18.4f);
                path.lineTo(12.3f, 16.8f);
                canvas.drawPath(path, paint);
            } else if (MOON.equals(name)) {
                path.addArc(new RectF(4.6f, 3.6f, 20.4f, 19.4f), 55f, 285f);
                canvas.drawPath(path, paint);
            }
            canvas.restore();
        }
    }

    /** The app mark: two overlapping spaces on an accent tile. */
    static final class BrandView extends View {
        private final int accent;
        private final int space;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        BrandView(Context c, int accent, int space, float sizeDp) {
            super(c);
            this.accent = accent;
            this.space = space;
            p.setAntiAlias(true);
            int s = dpi(c, sizeDp);
            setLayoutParams(lp(s, s));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float s = Math.min(getWidth(), getHeight());
            float k = s / 24f;
            canvas.save();
            canvas.scale(k, k);
            p.setColor(accent);
            r.set(0f, 0f, 24f, 24f);
            canvas.drawRoundRect(r, 7.2f, 7.2f, p);
            p.setColor(space);
            canvas.drawCircle(15.1f, 15.1f, 5.1f, p);
            p.setColor(0x33000000);
            canvas.drawCircle(15.1f, 15.1f, 5.1f, p);
            p.setColor(0xE6FFFFFF);
            canvas.drawCircle(9.2f, 9.2f, 5.1f, p);
            canvas.restore();
        }
    }

    /** Truncates to a single visual line; used for long paths on cards. */
    static String ellipsize(Context c, String s, int maxChars) {
        if (s == null) {
            return "";
        }
        if (s.length() <= maxChars) {
            return s;
        }
        return TextUtils.substring(s, 0, maxChars) + "\u2026";
    }
}
