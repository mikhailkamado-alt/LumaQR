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
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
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
    private byte[] pendingPng;
    private int operation;
    private LinearLayout historyList;
    private FrameLayout block;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        initUi();
        prefs = getSharedPreferences("private", MODE_PRIVATE);
        log = new LogBook(prefs);
        File[] cache = getCacheDir().listFiles();
        if (cache != null)
            for (File f : cache)
                if (f.getName().startsWith("Luma-")
                        && System.currentTimeMillis() - f.lastModified() > 3600000) f.delete();
        if (state != null) {
            screen = state.getInt("screen", SCAN);
            returnTo = state.getInt("returnTo", SCAN);
            if (screen == RESULT) {
                String raw = state.getString("raw");
                if (raw != null) {
                    result = Codes.parse(raw);
                    created = state.getBoolean("made");
                } else screen = SCAN;
            }
            formType = state.getInt("type");
            tab = state.getInt("tab");
            String[] restored = state.getStringArray("draft");
            if (restored != null) draft = restored;
        }
        if (state == null && incoming(getIntent())) return;
        show(screen);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        incoming(intent);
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
                    show(SCAN);
                    readPhoto(uri);
                    return true;
                }
            } catch (RuntimeException ignored) {
            }
        } else if (i.getType().equals("text/plain")) {
            String s = i.getStringExtra(Intent.EXTRA_TEXT);
            if (s != null && s.length() <= 4096) {
                formType = Codes.parse(s).kind == Codes.LINK ? 1 : 0;
                captureDraft();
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
        out.putInt("returnTo", returnTo);
        String[] tmp = draft.clone();
        tmp[3] = "";
        for (int i = 0; i < tmp.length; i++) if (Codes.privateCode(tmp[i])) tmp[i] = "";
        out.putStringArray("draft", tmp);
        if (screen == RESULT && result != null && !Codes.privateCode(result.raw)) {
            out.putString("raw", result.raw);
            out.putBoolean("made", created);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (screen == SCAN && !processing && !requestPending && lens == null && canScan()) {
            failed = false;
            show(SCAN);
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        stopLens();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        operation++;
        stopLens();
        worker.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (processing) {
            operation++;
            busy(false);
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
        torch = false;
        zoom = limit = 1;
        hasFlash = false;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    void show(int target) {
        captureDraft();
        input = secret = null;
        operation++;
        busy(false);
        stopLens();
        screen = target;
        reset(target == SCAN);
        if (screen != RESULT) result = null;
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
        if (target <= HISTORY) navigation();
    }

    void navigation() {
        LinearLayout nav = row();
        pad(nav, 6, 6);
        panel(nav, 38, PANEL);
        int[] icons = {R.drawable.ic_scan, R.drawable.ic_create, R.drawable.ic_history};
        String[] labels = {"Сканер", "Создать", "История"};
        for (int i = 0; i < 3; i++) {
            int at = i;
            boolean on = i == screen;
            LinearLayout b = column();
            b.setGravity(CENTER);
            b.setSelected(on);
            b.setContentDescription(labels[i]);
            if (on) panel(b, 30, ACTIVE);
            int color = on ? AQUA : 0xffe1e9fa;
            b.addView(icon(icons[i], color), lp(23, 23));
            space(b, 3);
            TextView label = center(labels[i], 12, color, on);
            fit(label, 10, 12);
            b.addView(label, lp(ALL, 17));
            press(
                    b,
                    () -> {
                        if (!on) {
                            failed = false;
                            filter = "";
                            tab = 0;
                            show(at);
                        }
                    });
            nav.addView(b, flex(59));
        }
        LinearLayout.LayoutParams p = lp(ALL, 72);
        p.setMargins(dp(17), dp(8), dp(17), dp(14));
        page.addView(nav, p);
    }

    boolean canScan() {
        return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    void requestCamera() {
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
        requestPermissions(new String[] {Manifest.permission.CAMERA}, CAMERA);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(code, perms, grants);
        if (code == CAMERA) {
            requestPending = false;
            if (grants.length > 0) prefs.edit().putBoolean("denied", !canScan()).apply();
            if (screen == SCAN) show(SCAN);
        }
    }

    void scanner() {
        boolean live = canScan() && !failed && !processing;
        TextureView texture = new TextureView(this);
        if (live) scene.addView(texture, frame(ALL, ALL));
        LinearLayout header = row();
        pad(header, 20, 0);
        ImageView brand = icon(R.drawable.icon_front, 0);
        brand.setScaleType(ImageView.ScaleType.MATRIX);
        Matrix brandScale = new Matrix();
        brandScale.setScale(0.55f, 0.55f);
        brandScale.postTranslate(-dp(13), -dp(13));
        brand.setImageMatrix(brandScale);
        header.addView(brand, lp(34, 34));
        space(header, 9);
        TextView word = txt("Luma", 26, WHITE, true);
        word.setLetterSpacing(-.04f);
        TextView suffix = txt(" QR", 26, AQUA, false);
        suffix.setLetterSpacing(-.035f);
        header.addView(word, lp(AUTO, 42));
        header.addView(suffix, flex(42));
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
                        View crystal = findViewWithTag("tile");
                        if (crystal != null) {
                            FrameLayout.LayoutParams cp =
                                    (FrameLayout.LayoutParams) crystal.getLayoutParams();
                            cp.width = cp.height = (int) (side * .73f);
                            cp.topMargin = y + (side - cp.height) / 2;
                        }
                        FrameLayout.LayoutParams ac =
                                (FrameLayout.LayoutParams) actions.getLayoutParams();
                        ac.width = Math.min(dp(330), w - dp(52));
                        ac.topMargin =
                                y + side + Math.min(dp(48), Math.max(dp(8), (int) (margin * .75f)));
                        super.onMeasure(wSpec, hSpec);
                    }
                };
        stage.addView(finder, at(1, 1, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        if (!live) {
            Optics.Crystal crystal = new Optics.Crystal(this);
            crystal.setTag("tile");
            stage.addView(crystal, at(1, 1, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
            boolean locked =
                    !canScan()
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
            TextView hint = center("Наведите камеру на QR-код", 17, WHITE, true);
            fit(hint, 12, 17);
            hint.setShadowLayer(dp(5), 0, 1, 0xff05121f);
            actions.addView(hint, lp(ALL, 26));
            space(actions, 19);
            LinearLayout controls = row();
            controls.setGravity(CENTER);
            ImageView flash = circle(R.drawable.ic_bolt, "Фонарик", WHITE, () -> {});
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
                        panel(flash, 30, torch ? ACTION : PILL);
                        flash.setColorFilter(torch ? INK : WHITE);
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
            if (resumed) {
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                lens =
                        new Lens(
                                this,
                                texture,
                                new Lens.Events() {
                                    public void ready(boolean light, float max) {
                                        hasFlash = light;
                                        limit = max;
                                        flash.setVisibility(light ? View.VISIBLE : View.GONE);
                                        scale.setVisibility(max > 1.05f ? View.VISIBLE : View.GONE);
                                    }

                                    public void found(String s) {
                                        if (screen == SCAN && resumed) received(s, false);
                                    }

                                    public void error(String msg) {
                                        problem = msg;
                                        failed = true;
                                        show(SCAN);
                                    }
                                });
            }
        }
        stage.addView(actions, at(ALL, AUTO, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        page.addView(stage, grow());
    }

    void busy(boolean active) {
        processing = active;
        if (block != null) {
            root.removeView(block);
            block = null;
        }
        if (active) {
            block = new FrameLayout(this);
            block.setBackgroundColor(0x9d050e25);
            block.setClickable(true);
            block.addView(new ProgressBar(this), at(50, 50, CENTER));
            root.addView(block, frame(ALL, ALL));
        }
    }

    void pick() {
        try {
            Intent i =
                    new Intent(Intent.ACTION_OPEN_DOCUMENT)
                            .setType("image/*")
                            .addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i, PHOTO);
        } catch (ActivityNotFoundException e) {
            notice("Выбор файлов недоступен");
        }
    }

    @Override
    protected void onActivityResult(int request, int status, Intent data) {
        super.onActivityResult(request, status, data);
        if (status != RESULT_OK || data == null || data.getData() == null) {
            pendingPng = null;
            return;
        }
        Uri uri = data.getData();
        if (!"content".equals(uri.getScheme())) {
            notice("Файл недоступен");
            return;
        }
        if (request == PHOTO) readPhoto(uri);
        if (request == SAVE) {
            final byte[] bytes = pendingPng;
            pendingPng = null;
            worker.execute(
                    () -> {
                        try (OutputStream out = getContentResolver().openOutputStream(uri, "w")) {
                            if (bytes == null || out == null) throw new IOException();
                            out.write(bytes);
                            out.flush();
                        } catch (Exception e) {
                            main.post(() -> notice("Не удалось сохранить файл"));
                            return;
                        }
                        main.post(() -> notice("QR-код сохранён"));
                    });
        }
    }

    void readPhoto(Uri uri) {
        stopLens();
        busy(true);
        int token = ++operation;
        worker.execute(
                () -> {
                    try {
                        BitmapFactory.Options opts = new BitmapFactory.Options();
                        opts.inJustDecodeBounds = true;
                        try (InputStream in = getContentResolver().openInputStream(uri)) {
                            BitmapFactory.decodeStream(in, null, opts);
                        }
                        if (opts.outWidth <= 0 || opts.outHeight <= 0) throw new IOException();
                        opts.inSampleSize = 1;
                        opts.inJustDecodeBounds = false;
                        while (Math.max(opts.outWidth, opts.outHeight) / opts.inSampleSize > 2200)
                            opts.inSampleSize *= 2;
                        Bitmap b;
                        try (InputStream in = getContentResolver().openInputStream(uri)) {
                            b = BitmapFactory.decodeStream(in, null, opts);
                        }
                        if (b == null) throw new IOException();
                        int w = b.getWidth(), h = b.getHeight();
                        int[] rgb = new int[w * h];
                        b.getPixels(rgb, 0, w, 0, 0, w, h);
                        b.recycle();
                        String code = Codes.decodeImage(rgb, w, h);
                        main.post(
                                () -> {
                                    if (token != operation) return;
                                    busy(false);
                                    if (code == null || code.isEmpty()) {
                                        notice("QR-код не найден. Попробуйте другое фото");
                                        show(SCAN);
                                    } else received(code, false);
                                });
                    } catch (Exception | OutOfMemoryError e) {
                        main.post(
                                () -> {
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
                            formType = i;
                            show(CREATE);
                        }),
                lp(ALL, 50));
        space(box, 21);
        LinearLayout card = column();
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
        worker.execute(
                () -> {
                    try {
                        Codes.generate(text, 340);
                        main.post(
                                () -> {
                                    if (token == operation) {
                                        busy(false);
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
        if (!made) {
            if (prefs.getBoolean("vibrate", true)) {
                try {
                    Vibrator v = getSystemService(Vibrator.class);
                    if (v != null && v.hasVibrator())
                        v.vibrate(
                                VibrationEffect.createOneShot(
                                        45, VibrationEffect.DEFAULT_AMPLITUDE));
                } catch (RuntimeException ignored) {
                }
            }
            if (prefs.getBoolean("sound", false)) {
                try {
                    ToneGenerator t = new ToneGenerator(AudioManager.STREAM_MUSIC, 55);
                    t.startTone(ToneGenerator.TONE_PROP_BEEP, 105);
                    main.postDelayed(t::release, 380);
                } catch (RuntimeException ignored) {
                }
            }
        }
        log.add(raw, made);
        openResult(raw, made, made ? CREATE : SCAN);
    }

    void openResult(String raw, boolean made, int from) {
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

    int symbol(int kind) {
        return new int[] {
                    R.drawable.ic_text,
                    R.drawable.ic_link,
                    R.drawable.ic_wifi,
                    R.drawable.ic_phone,
                    R.drawable.ic_mail,
                    R.drawable.ic_pin,
                    R.drawable.ic_mail
                }
                [kind];
    }

    void details() {
        Codes.Data info = result;
        LinearLayout h = titleRow(created ? "Ваш QR-код" : "Результат", this::closeResult);
        LogBook.Entry entry = log.find(info.raw);
        if (entry != null) h.addView(star(entry, false), lp(44, 44));
        LinearLayout box = scrollBody();
        LinearLayout card = column();
        panel(card, 29, PANEL);
        pad(card, 17, 18);
        box.addView(card, lp(ALL, AUTO));
        LinearLayout topRow = row();
        topRow.addView(icon(symbol(info.kind), AQUA), lp(21, 21));
        space(topRow, 8);
        topRow.addView(txt(info.title(), 16, AQUA, true), flex(28));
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
                    Math.min(
                            272,
                            Math.round(getResources().getDisplayMetrics().widthPixels / density)
                                    - 84);
            GradientDrawable white = new GradientDrawable();
            white.setColor(Color.WHITE);
            white.setCornerRadius(dp(19));
            preview.setBackground(white);
            pad(preview, 5, 5);
            preview.setClipToOutline(true);
            card.addView(preview, lp(size, size));
            space(card, 17);
            int token = operation;
            worker.execute(
                    () -> {
                        try {
                            Bitmap b = bitmap(info.raw, Math.max(300, dp(size - 10)));
                            main.post(
                                    () -> {
                                        if (operation == token) preview.setImageBitmap(b);
                                    });
                        } catch (Exception e) {
                            main.post(() -> notice("Не удалось отобразить код"));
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
        ClipData clip = ClipData.newPlainText("Luma QR", s);
        if (sensitive) {
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
            clip.getDescription().setExtras(extras);
        }
        getSystemService(android.content.ClipboardManager.class).setPrimaryClip(clip);
        if (Build.VERSION.SDK_INT < 33) notice("Скопировано");
    }

    void shareText(String s) {
        open(
                Intent.createChooser(
                        new Intent(Intent.ACTION_SEND)
                                .setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT, s),
                        "Поделиться"));
    }

    Bitmap bitmap(String s, int size) throws Exception {
        BitMatrix m = Codes.generate(s, size);
        int w = m.getWidth(), h = m.getHeight();
        int[] pixels = new int[w * h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) pixels[y * w + x] = m.get(x, y) ? 0xff060f20 : Color.WHITE;
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888);
    }

    void export(boolean share) {
        String raw = result.raw;
        busy(true);
        int token = ++operation;
        worker.execute(
                () -> {
                    try {
                        Bitmap b = bitmap(raw, 1200);
                        ByteArrayOutputStream data = new ByteArrayOutputStream();
                        b.compress(Bitmap.CompressFormat.PNG, 100, data);
                        b.recycle();
                        byte[] png = data.toByteArray();
                        String file = "Luma-" + UUID.randomUUID() + ".png";
                        if (share)
                            try (FileOutputStream out =
                                    new FileOutputStream(new File(getCacheDir(), file))) {
                                out.write(png);
                            }
                        main.post(
                                () -> {
                                    if (operation != token) return;
                                    busy(false);
                                    if (share) {
                                        Uri u =
                                                Uri.parse(
                                                        "content://"
                                                                + PngProvider.AUTHORITY
                                                                + "/"
                                                                + file);
                                        Intent i =
                                                new Intent(Intent.ACTION_SEND)
                                                        .setType("image/png")
                                                        .putExtra(Intent.EXTRA_STREAM, u);
                                        i.setClipData(
                                                ClipData.newUri(getContentResolver(), "QR", u));
                                        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                        open(Intent.createChooser(i, "Поделиться QR-кодом"));
                                    } else {
                                        pendingPng = png;
                                        try {
                                            startActivityForResult(
                                                    new Intent(Intent.ACTION_CREATE_DOCUMENT)
                                                            .addCategory(Intent.CATEGORY_OPENABLE)
                                                            .setType("image/png")
                                                            .putExtra(
                                                                    Intent.EXTRA_TITLE,
                                                                    "Luma-QR.png"),
                                                    SAVE);
                                        } catch (RuntimeException e) {
                                            pendingPng = null;
                                            notice("Сохранение файлов недоступно");
                                        }
                                    }
                                });
                    } catch (Exception e) {
                        main.post(
                                () -> {
                                    if (operation == token) {
                                        busy(false);
                                        notice("Ошибка подготовки PNG");
                                    }
                                });
                    }
                });
    }

    String time(long stamp) {
        return new SimpleDateFormat("dd.MM.yyyy  ·  HH:mm", new Locale("ru", "RU"))
                .format(new Date(stamp));
    }

    void styleStar(ImageView star, boolean on) {
        star.setImageResource(on ? R.drawable.ic_fave : R.drawable.ic_star);
        star.setColorFilter(on ? 0xffffde89 : WHITE);
        star.setContentDescription(on ? "Убрать из избранного" : "В избранное");
    }

    ImageView star(LogBook.Entry entry, boolean small) {
        ImageView i = icon(R.drawable.ic_star, WHITE);
        i.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        pad(i, 11, 11);
        if (!small) panel(i, 28, PILL);
        styleStar(i, entry.star);
        press(
                i,
                () -> {
                    entry.star = !entry.star;
                    log.save();
                    styleStar(i, entry.star);
                    if (small && tab == 1) fillHistory();
                });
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
                            show(HISTORY);
                        }),
                lp(ALL, 50));
        if (!log.entries.isEmpty()) {
            space(content, 12);
            EditText search =
                    field(
                            "Найти в истории",
                            1,
                            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            search.setText(filter);
            search.setSelection(search.length());
            DrawableSearch.apply(this, search);
            content.addView(search, lp(ALL, 52));
            search.addTextChangedListener(
                    new TextWatcher() {
                        public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

                        public void onTextChanged(CharSequence s, int a, int b, int c) {
                            filter = s.toString();
                            fillHistory();
                        }

                        public void afterTextChanged(Editable s) {}
                    });
        }
        space(content, 10);
        historyList = column();
        content.addView(historyList, grow());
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
        historyList.removeAllViews();
        ArrayList<LogBook.Entry> found = new ArrayList<>();
        String match = filter.toLowerCase(Locale.ROOT).trim();
        for (LogBook.Entry e : log.entries)
            if ((tab == 0 || e.star) && e.text.toLowerCase(Locale.ROOT).contains(match))
                found.add(e);
        if (found.isEmpty()) {
            LinearLayout empty = column();
            empty.setGravity(CENTER);
            ImageView image =
                    icon(
                            tab == 1
                                    ? R.drawable.ic_star
                                    : match.isEmpty()
                                            ? R.drawable.ic_history
                                            : R.drawable.ic_search,
                            AQUA);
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
            return;
        }
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setVerticalScrollBarEnabled(false);
        list.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        list.setCacheColorHint(Color.TRANSPARENT);
        list.setAdapter(
                new BaseAdapter() {
                    public int getCount() {
                        return found.size();
                    }

                    public Object getItem(int i) {
                        return found.get(i);
                    }

                    public long getItemId(int i) {
                        return found.get(i).time;
                    }

                    public View getView(int i, View unused, ViewGroup parent) {
                        LogBook.Entry e = found.get(i);
                        Codes.Data info = Codes.parse(e.text);
                        LinearLayout wrapper = column();
                        wrapper.setPadding(0, dp(3), 0, dp(7));
                        LinearLayout item = row();
                        item.setPadding(dp(13), dp(13), dp(5), dp(13));
                        panel(item, 23, PANEL);
                        ImageView badge = icon(symbol(info.kind), AQUA);
                        pad(badge, 10, 10);
                        panel(badge, 15, ACTIVE);
                        item.addView(badge, lp(43, 43));
                        space(item, 12);
                        LinearLayout lines = column();
                        TextView title = txt(info.summary(), 16, WHITE, true);
                        title.setMaxLines(1);
                        title.setEllipsize(TextUtils.TruncateAt.END);
                        lines.addView(title, lp(ALL, 23));
                        space(lines, 4);
                        TextView meta =
                                txt(
                                        (e.made ? "Создан" : info.title()) + "  ·  " + time(e.time),
                                        12,
                                        MUTED,
                                        false);
                        fit(meta, 9, 12);
                        lines.addView(meta, lp(ALL, 18));
                        item.addView(lines, flex(AUTO));
                        item.addView(star(e, true), lp(44, 44));
                        press(item, () -> openResult(e.text, e.made, HISTORY));
                        wrapper.addView(item, lp(ALL, AUTO));
                        return wrapper;
                    }
                });
        historyList.addView(list, grow());
    }

    void confirm(String title, String message, Runnable yes) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Удалить", (dialog, which) -> yes.run())
                .show();
    }

    void clearHistory() {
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
        r.addView(icon(icon, AQUA), lp(23, 23));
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
                        new int[] {AQUA, 0xffd0dbf0}));
        sw.setTrackTintList(
                new android.content.res.ColorStateList(
                        new int[][] {{android.R.attr.state_checked}, {}},
                        new int[] {0xff378f9a, 0xff455369}));
        sw.setOnCheckedChangeListener((btn, on) -> prefs.edit().putBoolean(key, on).apply());
        r.addView(sw, lp(AUTO, AUTO));
        press(r, sw::toggle);
        card.addView(r, lp(ALL, AUTO));
    }

    void separator(LinearLayout card) {
        View line = new View(this);
        line.setBackgroundColor(0x24b7daff);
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
        toggle(card, R.drawable.ic_vibrate, "Вибрация", "Когда QR-код распознан", "vibrate", true);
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
        name.addView(icon(R.drawable.ic_shield, AQUA), lp(22, 22));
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
        TextView version = center("Luma QR 1.0   ·   ZXing 3.5.3   ·   Лицензия", 13, MUTED, false);
        press(version, this::license);
        box.addView(version, lp(ALL, 48));
    }

    void license() {
        try {
            StringBuilder sb = new StringBuilder("ZXing Core 3.5.3\nCopyright ZXing authors\n\n");
            try (BufferedReader br =
                    new BufferedReader(new InputStreamReader(getAssets().open("Apache-2.0.txt")))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line).append('\n');
            }
            new AlertDialog.Builder(this)
                    .setTitle("Открытые библиотеки")
                    .setMessage(sb.toString())
                    .setPositiveButton("Закрыть", null)
                    .show();
        } catch (IOException e) {
            notice("Не удалось прочитать лицензию");
        }
    }
}
