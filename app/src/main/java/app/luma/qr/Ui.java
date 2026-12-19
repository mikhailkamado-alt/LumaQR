package app.luma.qr;

import static android.view.ViewGroup.LayoutParams.*;

import static app.luma.qr.Optics.*;

import android.animation.*;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.Dialog;
import android.view.animation.PathInterpolator;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.LinkedHashMap;
import java.util.Map;

abstract class Ui extends Activity {
    static final int ALL = MATCH_PARENT, AUTO = WRAP_CONTENT, CENTER = Gravity.CENTER;
    float density;
    FrameLayout root, scene, hud;
    LinearLayout page;
    int top, bottom, start, end;
    private LinearLayout shell, fading;
    private FrameLayout content;
    private Segments nav;
    private Dialog popup;
    private boolean lowRam;
    boolean haptics = true;
    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    static final TimeInterpolator EASE = new PathInterpolator(.18f, .76f, .19f, 1f);
    boolean reducedEffects() {
        return lowRam || getSystemService(PowerManager.class).isPowerSaveMode();
    }

    boolean motion() {
        return ValueAnimator.areAnimatorsEnabled();
    }

    void feedback(View v, boolean success) {
        if (haptics) v.performHapticFeedback(success
                ? (Build.VERSION.SDK_INT >= 30 ? HapticFeedbackConstants.CONFIRM
                        : HapticFeedbackConstants.VIRTUAL_KEY)
                : HapticFeedbackConstants.VIRTUAL_KEY);
    }


    void initUi() {
        density = getResources().getDisplayMetrics().density;
        lowRam = getSystemService(ActivityManager.class).isLowRamDevice();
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
        root.setBackgroundColor(INK);
        scene = new FrameLayout(this);
        hud = new FrameLayout(this);
        shell = new LinearLayout(this) {
            @Override protected void onMeasure(int ws, int hs) {
                int width = Math.min(dp(570), MeasureSpec.getSize(ws));
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), hs);
            }
        };
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setGravity(Gravity.CENTER_HORIZONTAL);
        content = new FrameLayout(this);
        shell.addView(content, grow());
        hud.addView(shell, at(ALL, ALL, CENTER));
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
                    scene.setPadding(start, top, end, bottom);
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

    private Animator pressScale(float to, long duration, TimeInterpolator interpolator) {
        ObjectAnimator a = ObjectAnimator.ofPropertyValuesHolder((Object) null,
                PropertyValuesHolder.ofFloat(View.SCALE_X, to),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, to));
        a.setDuration(duration);
        a.setInterpolator(interpolator);
        return a;
    }

    void press(View v, Runnable action) {
        v.setClickable(true);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        v.setFocusable(true);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(24));
        v.setForeground(new RippleDrawable(ColorStateList.valueOf(0x1affffff), null, mask));
        if (!lowRam && motion()) {
            StateListAnimator press = new StateListAnimator();
            press.addState(new int[]{android.R.attr.state_pressed, android.R.attr.state_enabled},
                    pressScale(.97f, PRESS_MS, EASE));
            press.addState(new int[0], pressScale(1f, RELEASE_MS, EASE));
            v.setStateListAnimator(press);
        }
        // Preserve the drawn size of small icon controls; enlarge only the hit area.
        v.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> expandTouch(view));
        v.setOnClickListener(clicked -> {
            feedback(clicked, false);
            action.run();
        });
    }

    private void expandTouch(View child) {
        if (!(child.getParent() instanceof ViewGroup)) return;
        ViewGroup parent = (ViewGroup) child.getParent();
        int min = dp(48);
        HitTargets group = (HitTargets) parent.getTag(R.id.luma_hit_targets);
        if (child.getWidth() >= min && child.getHeight() >= min) {
            if (group != null) group.targets.remove(child);
            return;
        }
        if (group == null) {
            group = new HitTargets(parent);
            parent.setTag(R.id.luma_hit_targets, group);
            parent.setTouchDelegate(group);
        }
        Rect hit = new Rect();
        child.getHitRect(hit);
        hit.inset(-Math.max(0, (min - hit.width() + 1) / 2),
                -Math.max(0, (min - hit.height() + 1) / 2));
        if (hit.intersect(0, 0, parent.getWidth(), parent.getHeight()))
            group.targets.put(child, new TouchDelegate(hit, child));
    }

    /** Multiple small controls may share one parent. Forward one whole gesture only. */
    private static final class HitTargets extends TouchDelegate {
        final Map<View, TouchDelegate> targets = new LinkedHashMap<>();
        private TouchDelegate active;

        HitTargets(View parent) { super(new Rect(), parent); }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                active = null;
                for (Map.Entry<View, TouchDelegate> item : targets.entrySet()) {
                    if (!item.getKey().isShown() || !item.getKey().isEnabled()) continue;
                    MotionEvent copy = MotionEvent.obtain(event);
                    boolean handled;
                    try { handled = item.getValue().onTouchEvent(copy); }
                    finally { copy.recycle(); }
                    if (handled) { active = item.getValue(); return true; }
                }
                return false;
            }
            if (active == null) return false;
            MotionEvent copy = MotionEvent.obtain(event);
            try { return active.onTouchEvent(copy); }
            finally {
                copy.recycle();
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)
                    active = null;
            }
        }
    }

    TextView txt(String value, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setTypeface(bold ? MEDIUM : Typeface.DEFAULT);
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
        if (tap != null) press(b, tap);
        b.setContentDescription(desc);
        return b;
    }

    LinearLayout button(String title, int res, int style, Runnable tap) {
        LinearLayout b = row();
        b.setGravity(CENTER);
        pad(b, 9, 0);
        panel(b, 30, style);
        if (tap != null) press(b, tap);
        b.setContentDescription(title);
        int color = WHITE;
        if (res != 0) {
            b.addView(icon(res, color), lp(21, 21));
            space(b, 8);
        }
        TextView t = center(title, 15, color, true);
        fit(t, 11, 15);
        b.addView(t, lp(AUTO, 27));
        return b;
    }

    EditText field(String hint, int lines, int type) {
        EditText e = new EditText(this);
        e.setTextSize(16);
        e.setTypeface(Typeface.DEFAULT);
        e.setHint(hint);
        e.setHintTextColor(MUTED);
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

    void dismissPopup() {
        if (popup != null) popup.dismiss();
        popup = null;
    }

    private void endFade() {
        if (fading == null) return;
        fading.animate().cancel();
        content.getOverlay().remove(fading);
        fading = null;
    }

    void reset(int from, int to, boolean enteringScanner) {
        hideIme();
        dismissPopup();
        endFade();
        boolean animate = page != null && page.isLaidOut() && motion() && from != to;
        boolean reduced = lowRam || (animate && reducedEffects());
        if (page != null) {
            page.animate().cancel();
            content.removeView(page);
            if (animate && !reduced) {
                fading = page;
                content.getOverlay().add(fading);
                fading.animate().alpha(0).setDuration(150).setInterpolator(EASE)
                        .withEndAction(this::endFade).start();
            }
        }
        scene.removeAllViews();
        page = column();
        content.addView(page, frame(ALL, ALL));
        if (animate) {
            page.setAlpha(.2f);
            if (!enteringScanner && !reduced) {
                page.setTranslationY(dp(10));

            }
            page.animate().alpha(1).translationY(0).scaleX(1).scaleY(1)
                    .setDuration(APPEAR_MS).setInterpolator(EASE).start();
        }
    }

    /** One highlight behind the controls, with no view relayout on animation ticks. */
    final class Segments extends LinearLayout {
        private final Glass indicator;
        private ValueAnimator animator;
        private int selected = -1;
        private float position;

        Segments(boolean large) {
            super(Ui.this);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            int inset = large ? 6 : 5;
            pad(this, inset, inset);
            panel(this, large ? 38 : 26, PANEL);
            indicator = new Glass(density, large ? 30 : 22, ACTIVE);
        }

        void select(int to, boolean animate) {
            if (selected == to) return;
            if (animator != null) animator.cancel();
            for (int i = 0; i < getChildCount(); i++) {
                View item = getChildAt(i);
                item.setSelected(i == to);
                int color = i == to ? WHITE : MUTED;
                if (item instanceof TextView) ((TextView) item).setTextColor(color);
                else {
                    LinearLayout stack = (LinearLayout) item;
                    ((ImageView) stack.getChildAt(0)).setColorFilter(color);
                    ((TextView) stack.getChildAt(2)).setTextColor(color);
                }
            }
            if (animate && selected >= 0 && isLaidOut() && motion()) {
                animator = ValueAnimator.ofFloat(position, to);
                animator.setDuration(TAB_MS);
                animator.setInterpolator(EASE);
                animator.addUpdateListener(a -> {
                    position = (float) a.getAnimatedValue();
                    invalidate();
                });
                animator.start();
            } else {
                position = to;
                invalidate();
            }
            selected = to;
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            if (selected >= 0) {
                View first = getChildAt(0);
                float stride = (getWidth() - getPaddingLeft() - getPaddingRight())
                        / (float) getChildCount();
                int save = canvas.save();
                canvas.translate(first.getLeft() + position * stride, first.getTop());
                indicator.setBounds(0, 0, first.getWidth(), first.getHeight());
                indicator.draw(canvas);
                canvas.restoreToCount(save);
            }
            super.dispatchDraw(canvas);
        }

        @Override protected void onDetachedFromWindow() {
            if (animator != null) animator.end();
            super.onDetachedFromWindow();
        }
    }

    void navigation(int selection, java.util.function.IntConsumer listener) {
        if (selection < 0) {
            if (nav != null) nav.setVisibility(View.GONE);
            return;
        }
        if (nav == null) {
            nav = new Segments(true);
            int[] icons = {R.drawable.ic_scan, R.drawable.ic_create, R.drawable.ic_history};
            String[] labels = {"Сканер", "Создать", "История"};
            for (int i = 0; i < labels.length; i++) {
                int index = i;
                LinearLayout b = column();
                b.setGravity(CENTER);
                b.setContentDescription(labels[i]);
                b.addView(icon(icons[i], WHITE), lp(23, 23));
                space(b, 3);
                TextView label = center(labels[i], 12, WHITE, true);
                fit(label, 10, 12);
                b.addView(label, lp(ALL, 17));
                press(b, () -> { if (!b.isSelected()) listener.accept(index); });
                nav.addView(b, flex(59));
            }
            LinearLayout.LayoutParams p = lp(ALL, 72);
            p.setMargins(dp(17), dp(8), dp(17), dp(14));
            shell.addView(nav, p);
        }
        boolean visible = nav.getVisibility() == View.VISIBLE;
        nav.setVisibility(View.VISIBLE);
        nav.select(selection, visible);
        if (!visible && motion()) {
            nav.setAlpha(0f);
            nav.animate().alpha(1).setDuration(APPEAR_MS).setInterpolator(EASE).start();
        }
    }

    void dialog(String title, String message, String positive, Runnable action) {
        dismissPopup();
        Dialog dialog = new Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar);
        popup = dialog;
        dialog.setOnDismissListener(d -> { if (popup == dialog) popup = null; });
        LinearLayout box = column();
        box.setPadding(dp(13), dp(10), dp(13), dp(22));
        panel(box, 27, PANEL);
        TextView heading = txt(title, 20, WHITE, true);
        heading.setPadding(dp(9), dp(7), dp(9), dp(7));
        box.addView(heading, lp(ALL, AUTO));
        space(box, 13);
        ScrollView scroll = new ScrollView(this);
        TextView note = txt(message, 15, MUTED, false);
        pad(note, 10, 9);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(note, frame(ALL, AUTO));
        LinearLayout.LayoutParams textParams = lp(ALL, AUTO);
        textParams.weight = 1;
        box.addView(scroll, textParams);
        space(box, 20);
        LinearLayout actions = row();
        if (action != null) {
            actions.addView(button("Отмена", 0, PILL, dialog::dismiss), flex(48));
            space(actions, 10);
        }
        actions.addView(button(positive, 0, ACTION, () -> {
            dialog.dismiss();
            if (action != null) action.run();
        }), flex(48));
        box.addView(actions, lp(ALL, 48));
        FrameLayout wrapper = new FrameLayout(this);
        wrapper.setPadding(dp(10), dp(12), dp(10), dp(10));
        wrapper.addView(box, frame(ALL, AUTO));
        dialog.setContentView(wrapper);
        Window w = dialog.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.setDimAmount(.64f);
        w.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        w.setWindowAnimations(motion() ? R.style.GlassWindow : 0);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        int width = root.getWidth() > 0 ? root.getWidth() : getResources().getDisplayMetrics().widthPixels;
        w.setLayout(Math.max(1, Math.min(dp(540), width)), AUTO);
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
        TextView t = txt(title, 14, MUTED, true);
        t.setPadding(dp(3), dp(8), 0, dp(9));
        box.addView(t, lp(ALL, AUTO));
    }

    LinearLayout tabs(String[] names, int selection, java.util.function.IntConsumer listener) {
        Segments bar = new Segments(false);
        for (int i = 0; i < names.length; i++) {
            int index = i;
            TextView t = center(names[i], 14, WHITE, true);
            fit(t, 11, 14);
            press(t, () -> {
                if (t.isSelected()) return;
                bar.select(index, true);
                listener.accept(index);
            });
            bar.addView(t, flex(40));
        }
        bar.select(selection, false);
        return bar;
    }

    void notice(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
