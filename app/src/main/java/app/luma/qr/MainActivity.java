package app.luma.qr;

import static app.luma.qr.Optics.*;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;

import com.google.zxing.common.BitMatrix;

import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Ui {
    private static final int SCAN = 0, CREATE = 1, HISTORY = 2, SETTINGS = 3, RESULT = 4;
    private static final int CAMERA = 30, PHOTO = 31, SAVE = 32;
    private final ScheduledExecutorService worker =
            Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "QR files"));
    private final Handler main = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private LogBook log;
    private int screen = SCAN, returnTo = SCAN, formType, tab;
    private boolean resumed, requestPending, processing, torch, failed;
    private Lens lens;
    private String problem = "", filter = "";
    private float zoom = 1, limit = 1;
    private boolean hasFlash;
    private Codes.Data result;
    private boolean created;
    private String[] draft = {"", "", "", ""};
    private EditText input, secret;
    private String pendingSave;
    private BitMatrix modules;
    private final ScanGate gate = new ScanGate();
    private TextureView previewTexture;
    private Lens.Events cameraEvents;
    private Future<?> job;
    private boolean success, picking, startWithPhoto;
    private final Runnable searchChanged = this::fillHistory;
    private SimpleDateFormat dateFormat;
    private ListView resultsList;
    private HistoryAdapter records;
    private View cameraCover;
    private boolean destroyed;
    private int operation;
    private LinearLayout historyList;
    private FrameLayout block;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        initUi();
        prefs = getSharedPreferences("private", MODE_PRIVATE);
        haptics = prefs.getBoolean("vibrate", true);
        log = new LogBook(prefs, () -> {
            if (destroyed || isFinishing()) return;
            haptics = prefs.getBoolean("vibrate", true);
            if (screen == HISTORY || (screen == RESULT && !processing && state != null))
                show(screen);
            else if (screen == SCAN && !canScan() && !processing && !requestPending
                    && prefs.getBoolean("denied", false)) show(SCAN);
        });
        Context app = getApplicationContext();
        worker.execute(() -> cleanCache(app));
        if (state != null) {
            screen = state.getInt("screen", SCAN);
            returnTo = state.getInt("returnTo", SCAN);
            if (screen == RESULT) {
                String raw = state.getString("raw");
                if (raw != null) {
                    result = Codes.parse(raw);
                    created = state.getBoolean("made");
                    if (created && state.getBoolean("saving")) pendingSave = raw;
                } else screen = SCAN;
            }
            formType = state.getInt("type");
            tab = state.getInt("tab");
            filter = state.getString("filter", "");
            picking = state.getBoolean("picking");
            String[] restored = state.getStringArray("draft");
            if (restored != null) draft = restored;
        }
        if (state == null && incoming(getIntent())) {
            setIntent(new Intent(Intent.ACTION_MAIN));
            return;
        }
        show(screen);
    }

    private static void cleanCache(Context app) {
        File[] cache = app.getCacheDir().listFiles();
        if (cache == null) return;
        long cutoff = System.currentTimeMillis() - 3600000;
        for (File f : cache)
            if (f.getName().startsWith("Luma-") && f.getName().endsWith(".png")
                    && f.lastModified() < cutoff) f.delete();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (Intent.ACTION_SEND.equals(intent.getAction())) {
            picking = false;
            incoming(intent);
        }
    }

    boolean incoming(Intent i) {
        if (i == null || !Intent.ACTION_SEND.equals(i.getAction()) || i.getType() == null)
            return false;
        if (i.getType().startsWith("image/")) {
            try {
                Uri uri = i.getParcelableExtra(Intent.EXTRA_STREAM);
                if (uri == null && i.getClipData() != null && i.getClipData().getItemCount() > 0)
                    uri = i.getClipData().getItemAt(0).getUri();
                if (uri != null && "content".equals(uri.getScheme())) {
                    startWithPhoto = true;
                    try {
                        show(SCAN);
                    } finally {
                        startWithPhoto = false;
                    }
                    readPhoto(uri);
                    return true;
                }
            } catch (RuntimeException ignored) {
            }
        } else if (i.getType().equals("text/plain")) {
            String s;
            try {
                CharSequence extra = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
                s = extra == null || extra.length() > 4096 ? null : extra.toString();
            } catch (RuntimeException badExtra) {
                s = null;
            }
            if (s != null && s.length() <= 4096) {
                captureDraft();
                formType = Codes.parse(s).kind == Codes.LINK ? 1 : 0;
                input = null;
                draft[formType] = s;
                show(CREATE);
                return true;
            }
        }
        notice("Не удалось получить содержимое");
        return false;
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        captureDraft();
        out.putInt("screen", screen);
        out.putInt("type", formType);
        out.putInt("tab", tab);
        out.putBoolean("picking", picking);
        if (!Codes.privateCode(filter)) out.putString("filter", filter);
        out.putInt("returnTo", returnTo);
        String[] tmp = draft.clone();
        tmp[3] = "";
        for (int i = 0; i < tmp.length; i++) if (Codes.privateCode(tmp[i])) tmp[i] = "";
        out.putStringArray("draft", tmp);
        if (screen == RESULT && result != null && !Codes.privateCode(result.raw)) {
            out.putString("raw", result.raw);
            out.putBoolean("made", created);
            out.putBoolean("saving", result.raw.equals(pendingSave));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (dateFormat != null) dateFormat.setTimeZone(TimeZone.getDefault());
        if (screen == SCAN && !processing && !requestPending && !picking && lens == null) {
            boolean allowed = canScan();
            if (allowed && previewTexture != null && !failed) startLens();
            else if (allowed || previewTexture != null) {
                failed = false;
                show(SCAN);
            }
        }
    }

    private void startLens() {
        if (!resumed || lens != null || processing || picking || startWithPhoto || requestPending
                || screen != SCAN || previewTexture == null || cameraEvents == null) return;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        lens = new Lens(this, previewTexture, gate, reducedEffects(), cameraEvents);
    }

    @Override
    protected void onPause() {
        resumed = false;
        stopLens();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        invalidateJob();
        dismissPopup();
        stopLens();
        main.removeCallbacksAndMessages(null);
        // Let an already confirmed document write finish without retaining its UI.
        worker.shutdown();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (processing) {
            show(screen);
            return;
        }
        if (screen == RESULT) {
            closeResult();
            return;
        }
        if (screen == HISTORY && (!filter.isEmpty() || tab != 0)) {
            filter = "";
            tab = 0;
            show(HISTORY);
            return;
        }
        if (screen == SETTINGS) {
            show(returnTo == CREATE ? CREATE : SCAN);
            return;
        }
        if (screen != SCAN) {
            show(SCAN);
            return;
        }
        super.onBackPressed();
    }

    void stopLens() {
        if (lens != null) {
            lens.close();
            lens = null;
        }
        if (cameraCover != null) {
            cameraCover.animate().cancel();
            cameraCover.setAlpha(1f);
            cameraCover.setVisibility(View.VISIBLE);
        }
        torch = false;
        zoom = limit = 1;
        hasFlash = false;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void invalidateJob() {
        operation++;
        if (job != null) job.cancel(true);
        job = null;
        main.removeCallbacks(searchChanged);
    }

    void show(int target) {
        captureDraft();
        input = secret = null;
        invalidateJob();
        busy(false);
        stopLens();
        previewTexture = null;
        cameraEvents = null;
        historyList = null;
        resultsList = null;
        records = null;
        cameraCover = null;
        int previous = screen;
        screen = target;
        reset(previous, target, target == SCAN);
        if (screen != RESULT) {
            result = null;
            modules = null;
            success = false;
        }
        switch (target) {
            case SCAN:
                scanner();
                break;
            case CREATE:
                creator();
                break;
            case HISTORY:
                history();
                break;
            case SETTINGS:
                settings();
                break;
            case RESULT:
                details();
                break;
        }
        navigation(target <= HISTORY ? target : -1, index -> {
            failed = false;
            filter = "";
            tab = 0;
            show(index);
        });
    }

    boolean canScan() {
        return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    void requestCamera() {
        if (requestPending || picking || processing) return;
        failed = false;
        if (canScan()) {
            show(SCAN);
            return;
        }
        if (prefs.getBoolean("denied", false)
                && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            open(
                    new Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + getPackageName())));
            return;
        }
        requestPending = true;
        try {
            requestPermissions(new String[] {Manifest.permission.CAMERA}, CAMERA);
        } catch (RuntimeException e) {
            requestPending = false;
            notice("Не удалось запросить доступ к камере");
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(code, perms, grants);
        if (code == CAMERA) {
            requestPending = false;
            if (grants.length > 0) prefs.edit().putBoolean("denied", !canScan()).apply();
            if (screen == SCAN && !processing && !picking) show(SCAN);
        }
    }

    void scanner() {
        boolean live = canScan() && !failed && !processing;
        if (live) {
            previewTexture = new TextureView(this);
            scene.addView(previewTexture, frame(ALL, ALL));
            cameraCover = new View(this);
            cameraCover.setBackgroundColor(Color.BLACK);
            scene.addView(cameraCover, frame(ALL, ALL));
        }
        LinearLayout header = row();
        pad(header, 20, 0);
        ImageView brand = icon(R.drawable.icon_brand, 0);
        header.addView(brand, lp(34, 34));
        space(header, 9);
        android.text.SpannableString name = new android.text.SpannableString("LumaQR");
        name.setSpan(new android.text.style.ForegroundColorSpan(MUTED), 4, 6,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView word = txt("LumaQR", 27, WHITE, true);
        word.setText(name);
        word.setLetterSpacing(-.04f);
        fit(word, 18, 27);
        header.addView(word, flex(44));
        header.addView(
                circle(
                        R.drawable.ic_gear,
                        "Настройки",
                        WHITE,
                        () -> {
                            returnTo = SCAN;
                            show(SETTINGS);
                        }),
                lp(46, 46));
        page.addView(header, lp(ALL, 76));
        final Optics.Finder finder = new Optics.Finder(this, live);
        final Optics.Crystal crystal = live ? null : new Optics.Crystal(this);
        final LinearLayout actions = column();
        FrameLayout stage =
                new FrameLayout(this) {
                    @Override
                    protected void onMeasure(int wSpec, int hSpec) {
                        int w = MeasureSpec.getSize(wSpec), h = MeasureSpec.getSize(hSpec);
                        int foot = dp(live ? 118 : 160);
                        int side =
                                Math.max(
                                        0,
                                        Math.min(
                                                Math.min((int) (w * .765f), dp(334)),
                                                h - foot - dp(34)));
                        int margin = Math.max(0, (h - side - foot) / 2);
                        int y = (int) (margin * .78f);
                        FrameLayout.LayoutParams f =
                                (FrameLayout.LayoutParams) finder.getLayoutParams();
                        f.width = f.height = side;
                        f.topMargin = y;
                        if (crystal != null) {
                            FrameLayout.LayoutParams cp =
                                    (FrameLayout.LayoutParams) crystal.getLayoutParams();
                            cp.width = cp.height = (int) (side * .73f);
                            cp.topMargin = y + (side - cp.height) / 2;
                        }
                        FrameLayout.LayoutParams ac =
                                (FrameLayout.LayoutParams) actions.getLayoutParams();
                        ac.width = Math.max(0, Math.min(dp(330), w - dp(52)));
                        ac.topMargin =
                                y + side + Math.min(dp(48), Math.max(dp(8), (int) (margin * .75f)));
                        super.onMeasure(wSpec, hSpec);
                    }
                };
        stage.addView(finder, at(1, 1, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        if (!live) {
            stage.addView(crystal, at(1, 1, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
            boolean locked =
                    !canScan() && log.loaded
                            && prefs.getBoolean("denied", false)
                            && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA);
            actions.addView(
                    button(
                            failed
                                    ? "Повторить"
                                    : locked ? "Разрешить в настройках" : "Включить камеру",
                            locked ? R.drawable.ic_gear : R.drawable.ic_camera,
                            ACTION,
                            this::requestCamera),
                    lp(ALL, 56));
            space(actions, 12);
            actions.addView(
                    button("Выбрать из галереи", R.drawable.ic_image, PILL, this::pick),
                    lp(ALL, 54));
            space(actions, 15);
            LinearLayout note = row();
            note.setGravity(CENTER);
            if (!failed && !locked) {
                note.addView(icon(R.drawable.ic_shield, MUTED), lp(15, 15));
                space(note, 6);
            }
            TextView label =
                    center(
                            failed
                                    ? problem
                                    : locked
                                            ? "Доступ к камере отключён"
                                            : "Распознавание без интернета",
                            13,
                            MUTED,
                            false);
            fit(label, 10, 13);
            note.addView(label, lp(AUTO, 20));
            actions.addView(note, lp(ALL, 20));
        } else {
            Optics.Vignette shade = new Optics.Vignette(this, finder);
            scene.addView(shade, frame(ALL, ALL));
            finder.addOnLayoutChangeListener((v, a, b, c, d, e, f, g, h) -> shade.postInvalidate());
            TextView hint = center("Наведите камеру на QR-код", 17, WHITE, false);
            fit(hint, 12, 17);
            
            actions.addView(hint, lp(ALL, 26));
            space(actions, 19);
            LinearLayout controls = row();
            controls.setGravity(CENTER);
            ImageView flash = circle(R.drawable.ic_bolt, "Фонарик", WHITE, null);
            TextView scale = center("1×", 16, WHITE, true);
            panel(scale, 30, PILL);
            scale.setContentDescription("Увеличение, 1×");
            press(
                    scale,
                    () -> {
                        if (lens == null) return;
                        zoom = zoom >= limit ? 1 : Math.min(limit, zoom + 1);
                        lens.options(torch, zoom);
                        String z =
                                (zoom == Math.round(zoom)
                                                ? "" + Math.round(zoom)
                                                : String.format(Locale.US, "%.1f", zoom))
                                        + "×";
                        scale.setText(z);
                        scale.setContentDescription("Увеличение, " + z);
                    });
            press(
                    flash,
                    () -> {
                        if (!hasFlash || lens == null) {
                            notice("Фонарик недоступен");
                            return;
                        }
                        torch = !torch;
                        lens.options(torch, zoom);
                        panel(flash, 30, torch ? ACTIVE : PILL);
                        flash.setColorFilter(WHITE);
                        flash.setSelected(torch);
                        flash.setContentDescription(
                                torch ? "Выключить фонарик" : "Включить фонарик");
                    });
            flash.setVisibility(View.GONE);
            scale.setVisibility(View.GONE);
            controls.addView(button("Галерея", R.drawable.ic_image, PILL, this::pick), flex(54));
            LinearLayout.LayoutParams side = lp(54, 54);
            side.leftMargin = dp(10);
            controls.addView(flash, side);
            controls.addView(scale, side);
            actions.addView(controls, lp(ALL, 56));
            cameraEvents = new Lens.Events() {
                public void ready(boolean light, float max) {
                    hasFlash = light;
                    limit = max;
                    panel(flash, 30, PILL);
                    flash.setColorFilter(WHITE);
                    flash.setContentDescription("Включить фонарик");
                    scale.setText("1×");
                    scale.setContentDescription("Увеличение, 1×");
                    flash.setVisibility(light ? View.VISIBLE : View.GONE);
                    scale.setVisibility(max > 1.05f ? View.VISIBLE : View.GONE);
                }

                public void firstFrame() {
                    View cover = cameraCover;
                    if (motion()) cover.animate().alpha(0).setDuration(165)
                            .withEndAction(() -> cover.setVisibility(View.GONE)).start();
                    else cover.setVisibility(View.GONE);
                }

                public void found(String s) {
                    if (screen == SCAN && resumed && !processing && !picking) {
                        finder.recognized();
                        received(s, false);
                    }
                }

                public void error(String msg) {
                    problem = msg;
                    failed = true;
                    show(SCAN);
                }
            };
            startLens();
        }
        stage.addView(actions, at(ALL, AUTO, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        page.addView(stage, grow());
    }

    void busy(boolean active) {
        processing = active;
        if (block != null) {
            block.animate().cancel();
            root.removeView(block);
            block = null;
        }
        if (active) {
            block = new FrameLayout(this);
            block.setBackgroundColor(0x98000000);
            block.setClickable(true);
            ProgressBar indicator = new ProgressBar(this);
            indicator.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(WHITE));
            block.addView(indicator, at(44, 44, CENTER));
            if (motion()) {
                block.setAlpha(0);
                block.animate().alpha(1f).setStartDelay(110).setDuration(155).start();
            }
            root.addView(block, frame(ALL, ALL));
        }
    }

    void pick() {
        if (picking || processing) return;
        picking = true;
        stopLens();
        try {
            Intent i =
                    new Intent(Intent.ACTION_OPEN_DOCUMENT)
                            .setType("image/*")
                            .addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i, PHOTO);
        } catch (RuntimeException e) {
            picking = false;
            startLens();
            notice("Выбор файлов недоступен");
        }
    }

    @Override
    protected void onActivityResult(int request, int status, Intent data) {
        super.onActivityResult(request, status, data);
        Uri uri = status == RESULT_OK && data != null ? data.getData() : null;
        if (uri != null && !"content".equals(uri.getScheme())) {
            notice("Файл недоступен");
            uri = null;
        }
        if (request == PHOTO) {
            if (!picking) return;
            picking = false;
            if (uri != null) readPhoto(uri);
            else startLens();
        } else if (request == SAVE) {
            String raw = pendingSave;
            pendingSave = null;
            if (uri == null) return;
            if (raw == null) {
                notice("Данные кода не сохранились. Повторите экспорт");
                return;
            }
            writeDocument(uri, raw);
        }
    }

    void readPhoto(Uri uri) {
        invalidateJob();
        stopLens();
        busy(true);
        int token = operation;
        job = worker.submit(() -> {
            try {
                String code = QrImage.read(getContentResolver(), uri);
                main.post(() -> {
                    if (token != operation) return;
                    busy(false);
                    if (code == null || code.isEmpty()) {
                        notice("QR-код не найден. Попробуйте другое фото");
                        show(SCAN);
                    } else received(code, false);
                });
            } catch (Exception | OutOfMemoryError e) {
                main.post(() -> {
                    if (token == operation) {
                        notice("Не удалось прочитать изображение");
                        show(SCAN);
                    }
                });
            }
        });
    }

    void captureDraft() {
        if (input != null) {
            draft[formType] = input.getText().toString();
            if (secret != null) draft[3] = secret.getText().toString();
        }
    }

    void creator() {
        LinearLayout hdr = titleRow("Создать QR-код", null);
        hdr.addView(
                circle(
                        R.drawable.ic_gear,
                        "Настройки",
                        WHITE,
                        () -> {
                            returnTo = CREATE;
                            show(SETTINGS);
                        }),
                lp(44, 44));
        LinearLayout box = scrollBody();
        box.addView(
                tabs(
                        new String[] {"Текст", "Ссылка", "Wi-Fi"},
                        formType,
                        i -> {
                            captureDraft();
                            input = secret = null;
                            hideIme();
                            formType = i;
                            box.removeViews(2, box.getChildCount() - 2);
                            form(box, true);
                        }),
                lp(ALL, 50));
        space(box, 21);
        form(box, false);
    }

    private void form(LinearLayout box, boolean animate) {
        LinearLayout card = column();
        if (animate && motion()) {
            card.setAlpha(.2f);
            card.setTranslationY(dp(6));
            card.animate().alpha(1).translationY(0).setDuration(APPEAR_MS).setInterpolator(EASE).start();
        }
        pad(card, 16, 15);
        panel(card, 27, PANEL);
        box.addView(card, lp(ALL, AUTO));
        String[] captions = {"Содержимое кода", "Адрес сайта", "Название сети"};
        String[] hints = {"Введите текст", "https://example.com", "Имя Wi-Fi"};
        caption(card, captions[formType]);
        int flags = InputType.TYPE_CLASS_TEXT;
        if (formType == 0)
            flags |= InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE;
        else if (formType == 1) flags |= InputType.TYPE_TEXT_VARIATION_URI;
        else flags |= InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        input = field(hints[formType], formType == 0 ? 5 : 1, flags);
        input.setFilters(
                new InputFilter[] {new InputFilter.LengthFilter(formType == 2 ? 128 : 4096)});
        input.setText(draft[formType]);
        input.setSelection(input.length());
        card.addView(input, lp(ALL, AUTO));
        if (formType == 2) {
            space(card, 10);
            caption(card, "Пароль");
            secret =
                    field(
                            "Для открытой сети оставьте пустым",
                            1,
                            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            secret.setFilters(new InputFilter[] {new InputFilter.LengthFilter(256)});
            secret.setTypeface(Typeface.DEFAULT);
            secret.setText(draft[3]);
            card.addView(secret, lp(ALL, AUTO));
            secret.setHint("Необязательно");
            secret.setOnEditorActionListener(
                    (v, a, e) -> {
                        generate();
                        return true;
                    });
        } else if (formType == 1)
            input.setOnEditorActionListener(
                    (v, a, e) -> {
                        generate();
                        return true;
                    });
        space(card, 20);
        card.addView(
                button("Создать QR-код", R.drawable.ic_create, ACTION, this::generate),
                lp(ALL, 54));
        space(card, 3);
        space(box, 18);
        String msg =
                formType == 2
                        ? "Для WPA/WPA2 или открытой сети. Коды Wi-Fi не сохраняются в истории."
                        : "Готовый код можно сохранить в PNG или отправить через другое"
                              + " приложение.";
        TextView note = center(msg, 14, MUTED, false);
        note.setLineSpacing(dp(2), 1.1f);
        pad(note, 8, 2);
        box.addView(note, lp(ALL, AUTO));
    }

    void generate() {
        if (processing || input == null) return;
        captureDraft();
        String s = draft[formType];
        if (s.trim().isEmpty()) {
            input.setError(
                    new String[] {"Введите текст", "Введите адрес сайта", "Укажите имя сети"}
                            [formType]);
            input.requestFocus();
            return;
        }
        if (formType == 1) {
            s = s.trim();
            if (!s.contains("://")) s = "https://" + s;
            if (Codes.parse(s).kind != Codes.LINK || !s.contains(".")) {
                input.setError("Проверьте адрес сайта");
                return;
            }
        }
        if (formType == 2) s = Codes.wifi(s, draft[3]);
        String text = s;
        hideIme();
        busy(true);
        int token = ++operation;
        job = worker.submit(
                () -> {
                    try {
                        BitMatrix encoded = Codes.generate(text, 1);
                        main.post(
                                () -> {
                                    if (token == operation) {
                                        busy(false);
                                        modules = encoded;
                                        received(text, true);
                                    }
                                });
                    } catch (Exception e) {
                        main.post(
                                () -> {
                                    if (token == operation) {
                                        busy(false);
                                        input.setError(
                                                "Слишком много данных для QR-кода. Сократите"
                                                    + " текст");
                                    }
                                });
                    }
                });
    }

    void received(String raw, boolean made) {
        if (!made && resumed) {
            feedback(root, true);
            if (prefs.getBoolean("sound", false)) worker.execute(this::beep);
        }
        success = !made;
        log.add(raw, made);
        openResult(raw, made, made ? CREATE : SCAN);
    }

    private void beep() {
        ToneGenerator tone = null;
        try {
            tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 55);
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 105);
            worker.schedule(tone::release, 170, TimeUnit.MILLISECONDS);
        } catch (RuntimeException ignored) {
            if (tone != null) tone.release();
        }
    }

    void openResult(String raw, boolean made, int from) {
        if (!made || from == HISTORY) modules = null;
        returnTo = from;
        result = Codes.parse(raw);
        created = made;
        show(RESULT);
    }

    void closeResult() {
        int dest = returnTo;
        failed = false;
        show(dest);
    }

    private static final int[] SYMBOLS = {
                    R.drawable.ic_text,
                    R.drawable.ic_link,
                    R.drawable.ic_wifi,
                    R.drawable.ic_phone,
                    R.drawable.ic_mail,
                    R.drawable.ic_pin,
                    R.drawable.ic_mail
                };

    int symbol(int kind) {
        return SYMBOLS[kind];
    }

    void details() {
        Codes.Data info = result;
        LinearLayout h = titleRow(created ? "Ваш QR-код" : "Результат", this::closeResult);
        LogBook.Entry entry = log.find(info.raw);
        if (entry != null) h.addView(star(entry), lp(44, 44));
        LinearLayout box = scrollBody();
        LinearLayout card = column();
        panel(card, 29, PANEL);
        pad(card, 17, 18);
        box.addView(card, lp(ALL, AUTO));
        LinearLayout topRow = row();
        ImageView mark = icon(symbol(info.kind), WHITE);
        topRow.addView(mark, lp(21, 21));
        if (success && motion()) {
            mark.setColorFilter(SUCCESS);
            mark.setImageResource(R.drawable.ic_tick);
            mark.setScaleX(.55f);
            mark.setScaleY(.55f);
            mark.animate().scaleX(1).scaleY(1).setDuration(225)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(1.05f))
                    .withEndAction(() -> mark.animate().alpha(0).setDuration(150)
                            .withEndAction(() -> {
                                mark.setImageResource(symbol(info.kind));
                                mark.setColorFilter(WHITE);
                                mark.animate().alpha(1).setDuration(150).start();
                            }).start()).start();
        }
        success = false;
        space(topRow, 8);
        topRow.addView(txt(info.title(), 16, WHITE, true), flex(28));
        if (returnTo == HISTORY && entry != null) {
            TextView time = txt(time(entry.time), 12, MUTED, false);
            topRow.addView(time, lp(AUTO, AUTO));
        }
        card.addView(topRow, lp(ALL, 28));
        space(card, 12);
        if (created) {
            ImageView preview = new ImageView(this);
            preview.setContentDescription("Созданный QR-код");
            preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int size =
                    Math.max(1, Math.min(
                            272,
                            Math.round(getResources().getDisplayMetrics().widthPixels / density)
                                    - 84));
            GradientDrawable white = new GradientDrawable();
            white.setColor(Color.WHITE);
            white.setCornerRadius(dp(19));
            preview.setBackground(white);
            pad(preview, 5, 5);
            preview.setClipToOutline(true);
            card.addView(preview, lp(size, size));
            space(card, 17);
            int token = operation;
            BitMatrix existing = modules;
            int edge = Math.max(300, dp(size - 10));
            job = worker.submit(() -> {
                try {
                    BitMatrix m = existing == null ? Codes.generate(info.raw, 1) : existing;
                    Bitmap b = QrImage.render(m, edge);
                    main.post(() -> {
                        if (token == operation) {
                            modules = m;
                            preview.setImageBitmap(b);
                        } else b.recycle();
                    });
                } catch (Exception | OutOfMemoryError e) {
                    main.post(() -> {
                        if (operation == token) notice("Не удалось отобразить код");
                    });
                }
            });
        }
        TextView value = txt(info.display, created ? 16 : 20, WHITE, !created);
        value.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG_LTR);
        value.setTextIsSelectable(true);
        value.setLineSpacing(dp(3), 1.02f);
        if (created) value.setGravity(CENTER);
        if (info.display.length() > 180) {
            ScrollView scroller = new ScrollView(this);
            scroller.addView(value, frame(ALL, AUTO));
            card.addView(scroller, lp(ALL, created ? 85 : 188));
        } else card.addView(value, lp(ALL, AUTO));
        if (info.kind == Codes.WIFI && info.password != null && !info.password.isEmpty()) {
            space(card, 12);
            LinearLayout reveal = row();
            panel(reveal, 18, FIELD);
            pad(reveal, 13, 9);
            TextView pass = txt("Пароль  ••••••••", 15, WHITE, false);
            final boolean[] visible = {false};
            reveal.addView(pass, flex(AUTO));
            reveal.addView(icon(R.drawable.ic_eye, MUTED), lp(24, 24));
            press(
                    reveal,
                    () -> {
                        visible[0] = !visible[0];
                        pass.setText(visible[0] ? info.password : "Пароль  ••••••••");
                    });
            card.addView(reveal, lp(ALL, AUTO));
        }
        if (!created && info.kind == Codes.LINK) {
            String domain = Uri.parse(info.target).getHost();
            if (domain != null) {
                space(card, 8);
                card.addView(txt("Сайт  ·  " + domain, 14, MUTED, false), lp(ALL, AUTO));
            }
        }
        if (created) {
            space(box, 17);
            box.addView(
                    button("Сохранить PNG", R.drawable.ic_save, ACTION, () -> export(false)),
                    lp(ALL, 54));
            space(box, 11);
            box.addView(
                    button("Поделиться кодом", R.drawable.ic_share, PILL, () -> export(true)),
                    lp(ALL, 52));
        } else {
            if (info.target != null) {
                String[] labels = {
                    "",
                    "Открыть ссылку",
                    "",
                    "Набрать номер",
                    "Написать письмо",
                    "Открыть карту",
                    "Написать СМС"
                };
                space(box, 17);
                box.addView(
                        button(labels[info.kind], R.drawable.ic_open, ACTION, () -> visit(info)),
                        lp(ALL, 54));
            } else if (info.kind == Codes.WIFI
                    && info.password != null
                    && !info.password.isEmpty()) {
                space(box, 17);
                box.addView(
                        button(
                                "Скопировать пароль",
                                R.drawable.ic_copy,
                                ACTION,
                                () -> copy(info.password, true)),
                        lp(ALL, 54));
            }
            space(box, 12);
            LinearLayout actions = row();
            actions.addView(
                    button(
                            "Копировать",
                            R.drawable.ic_copy,
                            PILL,
                            () -> copy(info.raw, Codes.privateCode(info.raw))),
                    flex(52));
            space(actions, 9);
            actions.addView(
                    button("Поделиться", R.drawable.ic_share, PILL, () -> shareText(info.raw)),
                    flex(52));
            box.addView(actions, lp(ALL, 52));
        }
        if (returnTo == HISTORY && entry != null) {
            space(box, 16);
            box.addView(
                    button(
                            "Удалить из истории",
                            R.drawable.ic_trash,
                            DANGER,
                            () ->
                                    confirm(
                                            "Удалить запись?",
                                            "Восстановить этот код из истории не получится.",
                                            () -> {
                                                log.remove(entry);
                                                show(HISTORY);
                                            })),
                    lp(ALL, 51));
        }
        LinearLayout again =
                button(
                        returnTo == HISTORY
                                ? "К истории"
                                : created ? "Создать ещё" : "Сканировать ещё",
                        returnTo == HISTORY
                                ? R.drawable.ic_history
                                : created ? R.drawable.ic_create : R.drawable.ic_scan,
                        PILL,
                        () -> {
                            if (created && returnTo == CREATE) {
                                draft = new String[] {"", "", "", ""};
                            }
                            closeResult();
                        });
        LinearLayout.LayoutParams last = lp(ALL, 54);
        last.setMargins(dp(20), dp(8), dp(20), dp(20));
        page.addView(again, last);
    }

    void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (RuntimeException e) {
            notice("Нет приложения для этого действия");
        }
    }

    void visit(Codes.Data d) {
        if (d.target == null) return;
        String action = Intent.ACTION_VIEW;
        if (d.kind == Codes.PHONE) action = Intent.ACTION_DIAL;
        else if (d.kind == Codes.MAIL || d.kind == Codes.SMS) action = Intent.ACTION_SENDTO;
        Intent intent = new Intent(action, Uri.parse(d.target));
        if (d.kind == Codes.LINK) intent.addCategory(Intent.CATEGORY_BROWSABLE);
        if (d.kind == Codes.SMS && d.display.contains(":"))
            intent.putExtra("sms_body", d.display.split(":", 2)[1]);
        open(intent);
    }

    void copy(String s, boolean sensitive) {
        ClipData clip = ClipData.newPlainText("LumaQR", s);
        if (sensitive) {
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
            clip.getDescription().setExtras(extras);
        }
        try {
            getSystemService(android.content.ClipboardManager.class).setPrimaryClip(clip);
            if (Build.VERSION.SDK_INT < 33) notice("Скопировано");
        } catch (RuntimeException e) {
            notice("Не удалось скопировать");
        }
    }

    void shareText(String s) {
        open(
                Intent.createChooser(
                        new Intent(Intent.ACTION_SEND)
                                .setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT, s),
                        "Поделиться"));
    }

    void export(boolean share) {
        if (result == null || processing || pendingSave != null) return;
        String raw = result.raw;
        if (!share) {
            pendingSave = raw;
            try {
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("image/png")
                        .putExtra(Intent.EXTRA_TITLE, "Luma-QR.png"), SAVE);
            } catch (RuntimeException e) {
                pendingSave = null;
                notice("Сохранение файлов недоступно");
            }
            return;
        }
        busy(true);
        int token = operation;
        BitMatrix existing = modules;
        job = worker.submit(() -> {
            File file = new File(getCacheDir(), "Luma-" + UUID.randomUUID() + ".png");
            try (FileOutputStream stream = new FileOutputStream(file)) {
                QrImage.write(existing == null ? Codes.generate(raw, 1) : existing, stream);
            } catch (Exception | OutOfMemoryError ex) {
                file.delete();
                main.post(() -> {
                    if (operation != token) return;
                    busy(false);
                    notice("Ошибка подготовки PNG");
                });
                return;
            }
            main.post(() -> {
                if (operation != token) return;
                busy(false);
                if (!resumed) {
                    notice("Откройте отправку повторно");
                    return;
                }
                Uri uri = Uri.parse("content://" + PngProvider.authority(this) + "/" + file.getName());
                Intent i = new Intent(Intent.ACTION_SEND).setType("image/png")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                i.setClipData(ClipData.newRawUri("QR", uri));
                open(Intent.createChooser(i, "Поделиться QR-кодом"));
            });
        });
    }

    private void writeDocument(Uri uri, String raw) {
        BitMatrix existing = result != null && raw.equals(result.raw) ? modules : null;
        ContentResolver resolver = getApplicationContext().getContentResolver();
        worker.execute(() -> {
            try (OutputStream out = resolver.openOutputStream(uri, "w")) {
                QrImage.write(existing == null ? Codes.generate(raw, 1) : existing, out);
            } catch (Exception | OutOfMemoryError e) {
                main.post(() -> { if (!destroyed) notice("Не удалось сохранить файл"); });
                return;
            }
            main.post(() -> { if (!destroyed) notice("QR-код сохранён"); });
        });
    }

    String time(long stamp) {
        if (dateFormat == null)
            dateFormat = new SimpleDateFormat("dd.MM.yyyy  ·  HH:mm", new Locale("ru", "RU"));
        return dateFormat.format(new Date(stamp));
    }

    void styleStar(ImageView star, boolean on) {
        star.setImageResource(on ? R.drawable.ic_fave : R.drawable.ic_star);
        star.setColorFilter(on ? WHITE : MUTED);
        star.setContentDescription(on ? "Убрать из избранного" : "В избранное");
    }

    void toggleStar(LogBook.Entry entry, ImageView icon) {
        entry.star = !entry.star;
        log.save();
        styleStar(icon, entry.star);
        if (screen == HISTORY && tab == 1) fillHistory();
    }

    ImageView star(LogBook.Entry entry) {
        ImageView i = icon(R.drawable.ic_star, WHITE);
        pad(i, 11, 11);
        panel(i, 28, PILL);
        styleStar(i, entry.star);
        press(i, () -> toggleStar(entry, i));
        return i;
    }

    void history() {
        LinearLayout h = titleRow("История", null);
        if (!log.entries.isEmpty())
            h.addView(
                    circle(R.drawable.ic_trash, "Очистить историю", WHITE, this::clearHistory),
                    lp(44, 44));
        LinearLayout content = column();
        pad(content, 18, 0);
        page.addView(content, grow());
        content.addView(
                tabs(
                        new String[] {"Все", "Избранное"},
                        tab,
                        i -> {
                            tab = i;
                            fillHistory();
                        }),
                lp(ALL, 50));
        if (!log.entries.isEmpty()) {
            space(content, 12);
            EditText search =
                    field(
                            "Найти в истории",
                            1,
                            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            search.setFilters(new InputFilter[] {new InputFilter.LengthFilter(4096)});
            search.setText(filter);
            search.setSelection(search.length());
            DrawableSearch.apply(this, search);
            content.addView(search, lp(ALL, 52));
            search.addTextChangedListener(
                    new TextWatcher() {
                        public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

                        public void onTextChanged(CharSequence s, int a, int b, int c) {
                            filter = s.toString();
                            main.removeCallbacks(searchChanged);
                            main.postDelayed(searchChanged, 85);
                        }

                        public void afterTextChanged(Editable s) {}
                    });
        }
        space(content, 10);
        historyList = column();
        content.addView(historyList, grow());
        resultsList = new ListView(this);
        resultsList.setDivider(null);
        resultsList.setVerticalScrollBarEnabled(false);
        resultsList.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        resultsList.setCacheColorHint(Color.TRANSPARENT);
        records = new HistoryAdapter();
        resultsList.setAdapter(records);
        historyList.addView(resultsList, grow());
        fillHistory();
    }

    static class DrawableSearch {
        static void apply(Ui ui, EditText search) {
            android.graphics.drawable.Drawable magnifier =
                    ui.getDrawable(R.drawable.ic_search).mutate();
            magnifier.setTint(MUTED);
            magnifier.setBounds(0, 0, ui.dp(20), ui.dp(20));
            search.setCompoundDrawables(magnifier, null, null, null);
            search.setCompoundDrawablePadding(ui.dp(10));
        }
    }

    void fillHistory() {
        if (records == null || historyList == null || screen != HISTORY) return;
        main.removeCallbacks(searchChanged);
        if (historyList.getChildCount() > 1) historyList.removeViewAt(1);
        String match = filter.toLowerCase(Locale.ROOT).trim();
        records.rows.clear();
        for (LogBook.Entry e : log.entries)
            if ((tab == 0 || e.star) && e.matches(match)) records.rows.add(e);
        records.notifyDataSetChanged();
        resultsList.setVisibility(records.rows.isEmpty() ? View.GONE : View.VISIBLE);
        if (records.rows.isEmpty() && log.loaded) {
            LinearLayout empty = column();
            empty.setGravity(CENTER);
            ImageView image =
                    icon(
                            tab == 1
                                    ? R.drawable.ic_star
                                    : match.isEmpty()
                                            ? R.drawable.ic_history
                                            : R.drawable.ic_search,
                            WHITE);
            panel(image, 33, ACTIVE);
            pad(image, 21, 21);
            empty.addView(image, lp(82, 82));
            space(empty, 22);
            empty.addView(
                    center(
                            !match.isEmpty()
                                    ? "Ничего не найдено"
                                    : tab == 1 ? "Избранное пусто" : "Пока здесь пусто",
                            22,
                            WHITE,
                            true),
                    lp(ALL, AUTO));
            space(empty, 9);
            String text =
                    !match.isEmpty()
                            ? "Попробуйте другой запрос"
                            : tab == 1
                                    ? "Нажмите звезду рядом с кодом, чтобы сохранить его здесь."
                                    : prefs.getBoolean("history", true)
                                            ? "Здесь появятся отсканированные и созданные коды."
                                            : "Сохранение истории отключено в настройках.";
            TextView desc = center(text, 15, MUTED, false);
            pad(desc, 16, 2);
            empty.addView(desc, lp(ALL, AUTO));
            historyList.addView(empty, grow());
        }
    }

    private final class HistoryAdapter extends BaseAdapter {
        final ArrayList<LogBook.Entry> rows = new ArrayList<>();

        @Override public int getCount() { return rows.size(); }
        @Override public LogBook.Entry getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return rows.get(i).time; }

        @Override public View getView(int i, View convert, ViewGroup parent) {
            HistoryRow row = convert == null ? new HistoryRow() : (HistoryRow) convert.getTag();
            row.bind(getItem(i));
            return row.wrapper;
        }
    }

    private final class HistoryRow {
        final LinearLayout wrapper = column();
        final ImageView badge = icon(R.drawable.ic_text, WHITE);
        final ImageView favorite = icon(R.drawable.ic_star, MUTED);
        final TextView title = txt("", 16, WHITE, true);
        final TextView meta = txt("", 12, MUTED, false);
        LogBook.Entry entry;

        HistoryRow() {
            wrapper.setTag(this);
            wrapper.setPadding(0, dp(3), 0, dp(7));
            LinearLayout item = row();
            item.setPadding(dp(13), dp(13), dp(5), dp(13));
            panel(item, 23, PANEL);
            pad(badge, 10, 10);
            panel(badge, 15, ACTIVE);
            item.addView(badge, lp(43, 43));
            space(item, 12);
            LinearLayout lines = column();
            title.setMaxLines(1);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setMinHeight(dp(23));
            lines.addView(title, lp(ALL, AUTO));
            space(lines, 4);
            fit(meta, 9, 12);
            lines.addView(meta, lp(ALL, 18));
            item.addView(lines, flex(AUTO));
            pad(favorite, 11, 11);
            press(favorite, () -> toggleStar(entry, favorite));
            item.addView(favorite, lp(44, 44));
            press(item, () -> openResult(entry.text, entry.made, HISTORY));
            wrapper.addView(item, lp(ALL, AUTO));
        }

        void bind(LogBook.Entry e) {
            if (entry != e) {
                entry = e;
                Codes.Data info = e.info();
                badge.setImageResource(symbol(info.kind));
                title.setText(info.summary());
                meta.setText((e.made ? "Создан" : info.title()) + "  ·  " + time(e.time));
            }
            styleStar(favorite, e.star);
        }
    }

    void confirm(String title, String message, Runnable yes) {
        dialog(title, message, "Удалить", yes);
    }

    void clearHistory() {
        if (!log.loaded) {
            notice("История загружается");
            return;
        }
        if (log.entries.isEmpty()) {
            notice("История уже пуста");
            return;
        }
        confirm(
                "Очистить историю?",
                "Все записи, включая избранное, будут удалены.",
                () -> {
                    log.clear();
                    filter = "";
                    tab = 0;
                    show(screen);
                });
    }

    void toggle(LinearLayout card, int icon, String title, String desc, String key, boolean def) {
        LinearLayout r = row();
        pad(r, 15, 15);
        r.addView(icon(icon, WHITE), lp(23, 23));
        space(r, 13);
        LinearLayout labels = column();
        labels.addView(txt(title, 16, WHITE, true), lp(ALL, AUTO));
        space(labels, 5);
        labels.addView(txt(desc, 13, MUTED, false), lp(ALL, AUTO));
        r.addView(labels, flex(AUTO));
        space(r, 8);
        Switch sw = new Switch(this);
        sw.setChecked(prefs.getBoolean(key, def));
        sw.setContentDescription(title);
        sw.setThumbTintList(
                new android.content.res.ColorStateList(
                        new int[][] {{android.R.attr.state_checked}, {}},
                        new int[] {WHITE, INACTIVE}));
        sw.setTrackTintList(
                new android.content.res.ColorStateList(
                        new int[][] {{android.R.attr.state_checked}, {}},
                        new int[] {0xff606060, SELECTED}));
        sw.setOnCheckedChangeListener((btn, on) -> {
            if ("vibrate".equals(key)) haptics = on;
            prefs.edit().putBoolean(key, on).apply();
        });
        r.addView(sw, lp(AUTO, AUTO));
        press(r, sw::toggle);
        card.addView(r, lp(ALL, AUTO));
    }

    void separator(LinearLayout card) {
        View line = new View(this);
        line.setBackgroundColor(DIVIDER);
        LinearLayout.LayoutParams p = lp(ALL, 1);
        p.setMargins(dp(15), 0, dp(15), 0);
        card.addView(line, p);
    }

    void settings() {
        titleRow("Настройки", () -> show(returnTo == CREATE ? CREATE : SCAN));
        LinearLayout box = scrollBody();
        LinearLayout card = column();
        panel(card, 25, PANEL);
        pad(card, 1, 6);
        toggle(card, R.drawable.ic_vibrate, "Вибрация", "При нажатиях и распознавании", "vibrate", true);
        separator(card);
        toggle(
                card,
                R.drawable.ic_sound,
                "Звук",
                "Короткий сигнал при сканировании",
                "sound",
                false);
        separator(card);
        toggle(
                card,
                R.drawable.ic_history,
                "История",
                "Сохранять до 150 кодов на устройстве",
                "history",
                true);
        box.addView(card, lp(ALL, AUTO));
        space(box, 17);
        box.addView(
                button("Очистить историю", R.drawable.ic_trash, DANGER, this::clearHistory),
                lp(ALL, 52));
        space(box, 28);
        LinearLayout note = column();
        pad(note, 18, 18);
        panel(note, 24, PANEL);
        LinearLayout name = row();
        name.addView(icon(R.drawable.ic_shield, WHITE), lp(22, 22));
        space(name, 9);
        name.addView(txt("Конфиденциальность", 16, WHITE, true), flex(AUTO));
        note.addView(name, lp(ALL, AUTO));
        space(note, 12);
        TextView privacy =
                txt(
                        "Коды распознаются на устройстве. Приложение не сохраняет кадры камеры,"
                            + " коды Wi-Fi и ключи одноразовых паролей в истории. Отключение"
                            + " истории не удаляет старые записи.",
                        14,
                        MUTED,
                        false);
        privacy.setLineSpacing(dp(2), 1.1f);
        note.addView(privacy, lp(ALL, AUTO));
        box.addView(note, lp(ALL, AUTO));
        space(box, 20);
        TextView version = center("LumaQR 1.3.1   ·   ZXing 3.5.3   ·   Лицензия", 13, MUTED, false);
        press(version, this::license);
        box.addView(version, lp(ALL, 48));
    }

    void license() {
        int token = operation;
        worker.execute(() -> {
            StringBuilder sb = new StringBuilder("ZXing Core 3.5.3\nCopyright ZXing authors\n\n");
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(getAssets().open("Apache-2.0.txt")))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line).append('\n');
                String body = sb.toString();
                main.post(() -> {
                    if (token == operation && resumed && !isFinishing())
                        dialog("Открытые библиотеки", body, "Закрыть", null);
                });
            } catch (IOException e) {
                main.post(() -> {
                    if (token == operation) notice("Не удалось прочитать лицензию");
                });
            }
        });
    }
}
