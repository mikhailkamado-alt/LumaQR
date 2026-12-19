package app.luma.qr;

import static android.view.ViewGroup.LayoutParams.*;

import static app.luma.qr.Optics.*;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;

abstract class Ui extends Activity {
    static final int ALL = MATCH_PARENT, AUTO = WRAP_CONTENT, CENTER = Gravity.CENTER;
    float density;
    FrameLayout root, scene, hud;
    LinearLayout page;
    int top, bottom, start, end;
    Optics.Backdrop backdrop;

    void initUi() {
        density = getResources().getDisplayMetrics().density;
        Window w = getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) w.setNavigationBarContrastEnforced(false);
        if (Build.VERSION.SDK_INT >= 30) w.setDecorFitsSystemWindows(false);
        else
            w.getDecorView()
                    .setSystemUiVisibility(
                            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        root = new FrameLayout(this);
        scene = new FrameLayout(this);
        hud = new FrameLayout(this);
        backdrop = new Optics.Backdrop(this);
        root.addView(backdrop, frame(ALL, ALL));
        root.addView(scene, frame(ALL, ALL));
        root.addView(hud, frame(ALL, ALL));
        root.setOnApplyWindowInsetsListener(
                (v, i) -> {
                    if (Build.VERSION.SDK_INT >= 30) {
                        Insets safe =
                                i.getInsets(
                                        WindowInsets.Type.systemBars()
                                                | WindowInsets.Type.displayCutout()
                                                | WindowInsets.Type.ime());
                        start = safe.left;
                        end = safe.right;
                        top = safe.top;
                        bottom = safe.bottom;
                    } else {
                        start = i.getSystemWindowInsetLeft();
                        end = i.getSystemWindowInsetRight();
                        top = i.getSystemWindowInsetTop();
                        bottom = i.getSystemWindowInsetBottom();
                    }
                    hud.setPadding(start, top, end, bottom);
                    return i;
                });
        setContentView(root);
        root.requestApplyInsets();
    }

    int dp(float n) {
        return Math.round(n * density);
    }

    int unit(int n) {
        return n < 0 ? n : dp(n);
    }

    FrameLayout.LayoutParams frame(int w, int h) {
        return new FrameLayout.LayoutParams(unit(w), unit(h));
    }

    FrameLayout.LayoutParams at(int w, int h, int g) {
        return new FrameLayout.LayoutParams(unit(w), unit(h), g);
    }

    LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(unit(w), unit(h));
    }

    LinearLayout.LayoutParams grow() {
        return new LinearLayout.LayoutParams(ALL, 0, 1);
    }

    LinearLayout.LayoutParams flex(int h) {
        return new LinearLayout.LayoutParams(0, unit(h), 1);
    }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        return l;
    }

    LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    void pad(View v, int x, int y) {
        v.setPadding(dp(x), dp(y), dp(x), dp(y));
    }

    void space(LinearLayout parent, int n) {
        if (parent.getOrientation() == LinearLayout.HORIZONTAL)
            parent.addView(new Space(this), lp(n, 1));
        else parent.addView(new Space(this), lp(1, n));
    }

    void panel(View v, int r, int style) {
        v.setBackground(new Glass(density, r, style));
    }

    void press(View v, Runnable action) {
        v.setClickable(true);
        v.setFocusable(true);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(24));
        v.setForeground(new RippleDrawable(ColorStateList.valueOf(0x35d5feff), null, mask));
        v.setOnClickListener(clicked -> action.run());
    }

    TextView txt(String value, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        t.setLineSpacing(dp(2), 1);
        t.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        return t;
    }

    TextView center(String value, float size, int color, boolean bold) {
        TextView t = txt(value, size, color, bold);
        t.setGravity(CENTER);
        return t;
    }

    void fit(TextView t, int min, int max) {
        t.setMaxLines(1);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setAutoSizeTextTypeUniformWithConfiguration(min, max, 1, TypedValue.COMPLEX_UNIT_SP);
    }

    ImageView icon(int res, int color) {
        ImageView i = new ImageView(this);
        i.setImageResource(res);
        i.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (color != 0) i.setColorFilter(color);
        i.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return i;
    }

    ImageView circle(int res, String desc, int color, Runnable tap) {
        ImageView b = icon(res, color);
        pad(b, 12, 12);
        panel(b, 30, PILL);
        press(b, tap);
        b.setContentDescription(desc);
        return b;
    }

    LinearLayout button(String title, int res, int style, Runnable tap) {
        LinearLayout b = row();
        b.setGravity(CENTER);
        pad(b, 12, 0);
        panel(b, 30, style);
        press(b, tap);
        b.setContentDescription(title);
        int color = style == ACTION ? INK : style == DANGER ? 0xffffb7c8 : WHITE;
        if (res != 0) {
            b.addView(icon(res, color), lp(21, 21));
            space(b, 9);
        }
        TextView t = center(title, 16, color, true);
        fit(t, 11, style == ACTION ? 16 : 15);
        b.addView(t, lp(AUTO, 27));
        return b;
    }

    EditText field(String hint, int lines, int type) {
        EditText e = new EditText(this);
        e.setTextSize(16);
        e.setTypeface(Typeface.DEFAULT);
        e.setHint(hint);
        e.setHintTextColor(0xffa4b1ce);
        e.setTextColor(WHITE);
        e.setSingleLine(lines == 1);
        e.setInputType(type);
        e.setMinLines(lines);
        e.setMaxLines(lines == 1 ? 1 : 6);
        e.setGravity(lines == 1 ? Gravity.CENTER_VERTICAL : Gravity.TOP);
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        e.setImeOptions(
                android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                        | android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        panel(e, 19, FIELD);
        pad(e, 16, 15);
        return e;
    }

    void hideIme() {
        View f = getCurrentFocus();
        if (f != null) {
            getSystemService(InputMethodManager.class)
                    .hideSoftInputFromWindow(f.getWindowToken(), 0);
            f.clearFocus();
        }
    }

    void reset(boolean scan) {
        hideIme();
        hud.removeAllViews();
        scene.removeAllViews();
        page = column();
        FrameLayout.LayoutParams params = at(ALL, ALL, CENTER);
        int max = dp(570), width = getResources().getDisplayMetrics().widthPixels;
        if (width > max) params.width = max;
        hud.addView(page, params);
        if (!scan) {
            View shade = new View(this);
            shade.setBackgroundColor(0x7202091d);
            scene.addView(shade, frame(ALL, ALL));
        }
    }

    LinearLayout titleRow(String name, Runnable back) {
        LinearLayout header = row();
        pad(header, 20, 0);
        if (back != null) {
            header.addView(circle(R.drawable.ic_back, "Назад", WHITE, back), lp(44, 44));
            space(header, 14);
        }
        TextView t = txt(name, 27, WHITE, true);
        fit(t, 18, 27);
        t.setLetterSpacing(-.025f);
        header.addView(t, flex(44));
        page.addView(header, lp(ALL, 76));
        return header;
    }

    LinearLayout scrollBody() {
        ScrollView s = new ScrollView(this);
        s.setClipToPadding(false);
        s.setFillViewport(true);
        s.setVerticalScrollBarEnabled(false);
        s.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        LinearLayout box = column();
        box.setPadding(dp(20), dp(10), dp(20), dp(22));
        s.addView(box, frame(ALL, AUTO));
        page.addView(s, grow());
        return box;
    }

    void caption(LinearLayout box, String title) {
        TextView t = txt(title, 14, 0xffd3e2f8, true);
        t.setPadding(dp(3), dp(8), 0, dp(9));
        box.addView(t, lp(ALL, AUTO));
    }

    LinearLayout tabs(String[] names, int selection, java.util.function.IntConsumer listener) {
        LinearLayout shell = row();
        pad(shell, 5, 5);
        panel(shell, 26, PANEL);
        for (int i = 0; i < names.length; i++) {
            int idx = i;
            boolean on = i == selection;
            TextView t = center(names[i], 14, on ? AQUA : WHITE, true);
            fit(t, 11, 14);
            if (on) panel(t, 22, ACTIVE);
            press(
                    t,
                    () -> {
                        if (!on) listener.accept(idx);
                    });
            t.setSelected(on);
            shell.addView(t, flex(40));
        }
        return shell;
    }

    void notice(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
