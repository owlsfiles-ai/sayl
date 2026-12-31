package ma.owlsfiles.sayl;

import android.app.Activity;
import android.content.ContentUris;
import android.content.pm.ActivityInfo;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * مشغّل سيل 2027: مسرح مدوّر الحواف، ضوابط عائمة تظهر باللمس، إيماءات
 * (نقر مزدوج تقديم/تأخير 10 ثوانٍ، سحب عمودي صوت/سطوع)، ملء شاشة،
 * سرعات، بحث في المكتبة، وتكبير مرئيات بالقرص. بلا مكتبات خارجية.
 */
public class PlayerActivity extends Activity {
    private Ui.Theme th;
    private boolean ar;
    private final List<Item> items = new ArrayList<>();
    private final List<Item> shown = new ArrayList<>();
    private int index = -1;
    private VideoView video;
    private ImageView pIcon;
    private android.media.MediaPlayer videoMp;
    private ImageView image;
    private FrameLayout stage, overlay, hud;
    private TextView titleTv, timeTv, hudTv;
    private FrameLayout playBadge;
    private ImageView playBadgeIcon;
    private Ui.EqView eqView;
    private TextView subsTv;
    private android.widget.ProgressBar buffering;
    private final List<TextView> speedChips = new ArrayList<>();
    private final float[] speedVals = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f};
    private TextView repeatChip, shuffleChip, subsChip;
    private boolean repeatOne, shuffleOn, subsOn = true;
    private final List<long[]> cues = new ArrayList<>();
    private final List<String> cueTexts = new ArrayList<>();
    private android.media.session.MediaSession mediaSession;
    private LinearLayout rootBox, controlsBox;
    private FrameLayout playBtnRef;
    private android.widget.HorizontalScrollView subScrollBox;
    private int videoW, videoH;
    private ScrollView scrollBox;
    private int stageHNormal;
    private final java.util.Map<String, Bitmap> thumbCache = new java.util.HashMap<>();
    private SeekBar seek;
    private MediaPlayer audio;
    private float speed = 1f;
    private boolean seeking, fullscreen;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private LinearLayout libraryBox;
    private EditText searchInput;

    private static final class Item {
        Uri uri; String name; String mime; long size;
    }

    private String t(String a, String e) { return ar ? a : e; }
    private int dp(float v) { return Ui.dp(this, v); }
    private TextView tx(String s, float sp, int color, boolean bold) {
        return Ui.text(this, s, sp, color, bold);
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        th = new Ui.Theme(Sayl.prefs(this).getBoolean(Sayl.KEY_DARK, true));
        ar = Sayl.arabic(this);
        getWindow().setStatusBarColor(th.bg);
        getWindow().setNavigationBarColor(th.bg);
        if (!th.dark) getWindow().getInsetsController().setSystemBarsAppearance(
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        loadLibrary();
        shown.addAll(items);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buildUi();
        if (getIntent() != null && android.content.Intent.ACTION_VIEW.equals(getIntent().getAction())
                && getIntent().getData() != null) {
            Item ext = new Item();
            ext.uri = getIntent().getData();
            ext.name = ext.uri.getLastPathSegment() == null ? "media" : ext.uri.getLastPathSegment();
            String mt = getContentResolver().getType(ext.uri);
            ext.mime = mt == null ? "video/*" : mt;
            ext.size = 0;
            items.add(0, ext);
            shown.clear(); shown.addAll(items);
            renderLibrary();
            play(0);
        }
        String want = getIntent() != null ? getIntent().getStringExtra("name") : null;
        if (want != null) {
            for (int i = 0; i < items.size(); i++)
                if (want.equals(items.get(i).name)) { play(i); break; }
        }
        if (saved != null && saved.getInt("index", -1) >= 0
                && saved.getInt("index", -1) < items.size()) {
            speed = saved.getFloat("speed", 1f);
            play(saved.getInt("index", -1));
            if (!saved.getBoolean("wasPlaying", true))
                handler.postDelayed(() -> { if (isPlaying()) toggle(); }, 600);
        }
        handler.post(ticker);
    }

    private void loadLibrary() {
        items.clear();
        String[] cols = {MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME,
                MediaStore.Downloads.MIME_TYPE, MediaStore.Downloads.SIZE};
        try (Cursor c = getContentResolver().query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cols,
                MediaStore.Downloads.RELATIVE_PATH + " LIKE ?", new String[]{"%Sayl%"},
                MediaStore.Downloads.DATE_ADDED + " DESC")) {
            if (c == null) return;
            while (c.moveToNext()) {
                Item it = new Item();
                it.uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0));
                it.name = c.getString(1);
                it.mime = c.getString(2) == null ? "" : c.getString(2);
                it.size = c.getLong(3);
                if (it.mime.startsWith("video/") || it.mime.startsWith("audio/")
                        || it.mime.startsWith("image/")) items.add(it);
            }
        } catch (Exception ignored) {}
    }

    private LinearLayout col() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private ImageView icon(int kind, int color, int sizeDp) {
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(new Ui.Icon(kind, color, 1.9f));
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return iv;
    }

    private FrameLayout roundBtn(int kind, int fg, int bgFill, int size, String desc,
                                 View.OnClickListener click) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(Ui.pill(this, bgFill, bgFill == th.surface ? th.line : 0));
        Ui.a11y(f, desc, null);
        Ui.ripple(f, th);
        ImageView iv = icon(kind, fg, size * 2 / 5);
        f.addView(iv, new FrameLayout.LayoutParams(dp(size * 2 / 5), dp(size * 2 / 5), Gravity.CENTER));
        f.setOnClickListener(click);
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return f;
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scrollBox = scroll;
        scroll.setBackgroundColor(th.bg);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout root = col();
        rootBox = root;
        root.setLayoutDirection(ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        int widthDp = Math.round(getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density);
        int side = widthDp > 840 ? dp((widthDp - 720) / 2f)
                : widthDp > 600 ? dp((widthDp - 600) / 2f) : dp(20);
        root.setPadding(side, dp(14), side, dp(28));
        scroll.addView(root);

        LinearLayout head = row();
        FrameLayout backBtn = roundBtn(Ui.Icon.BACK, th.ink, th.surface, 48,
                t("رجوع", "Back"), v -> finish());
        if (ar) backBtn.setScaleX(-1f);
        head.addView(backBtn);
        LinearLayout titles = col();
        titles.setPadding(dp(12), 0, dp(12), 0);
        titles.addView(tx(t("المشغّل", "Player"), 24, th.ink, true));
        titles.addView(tx(t("فيديو وصوت ومرئيات من Downloads/Sayl",
                "Video, audio & images from Downloads/Sayl"), 12, th.faint, false));
        head.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(roundBtn(th.dark ? Ui.Icon.SUN : Ui.Icon.MOON, th.gold, th.surface, 48,
                t("الوضع الليلي/النهاري", "Dark/light mode"), v -> {
                    Sayl.prefs(this).edit().putBoolean(Sayl.KEY_DARK, !th.dark).apply();
                    recreate();
                }));
        root.addView(head);

        // المسرح
        stage = new FrameLayout(this);
        stage.setBackground(Ui.emeraldGradient(this));
        stage.setClipToOutline(true);
        Ui.WaveView waves = new Ui.WaveView(this, true);
        stage.addView(waves, new FrameLayout.LayoutParams(-1, -1));
        video = new VideoView(this);
        video.setVisibility(View.GONE);
        stage.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setVisibility(View.GONE);
        stage.addView(image, new FrameLayout.LayoutParams(-1, -1));
        eqView = new Ui.EqView(this, th);
        eqView.setVisibility(View.GONE);
        FrameLayout.LayoutParams eqLp = new FrameLayout.LayoutParams(-1, dp(110), Gravity.CENTER);
        eqLp.setMargins(dp(28), 0, dp(28), 0);
        stage.addView(eqView, eqLp);
        subsTv = tx("", 17, Color.WHITE, true);
        subsTv.setGravity(Gravity.CENTER);
        subsTv.setBackground(Ui.pill(this, Color.argb(170, 0, 0, 0), 0));
        subsTv.setPadding(dp(14), dp(6), dp(14), dp(6));
        subsTv.setVisibility(View.GONE);
        FrameLayout.LayoutParams subLp = new FrameLayout.LayoutParams(-2, -2,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        subLp.bottomMargin = dp(14);
        subLp.setMargins(dp(16), 0, dp(16), dp(14));
        stage.addView(subsTv, subLp);
        buffering = new android.widget.ProgressBar(this);
        buffering.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(
                Color.parseColor("#F2B93B")));
        buffering.setVisibility(View.GONE);
        stage.addView(buffering, new FrameLayout.LayoutParams(dp(54), dp(54), Gravity.CENTER));
        playBadge = new FrameLayout(this);
        playBadge.setBackground(Ui.pill(this, Color.argb(165, 6, 57, 43), 0));
        playBadgeIcon = icon(Ui.Icon.PLAY, Color.WHITE, 38);
        playBadge.addView(playBadgeIcon,
                new FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER));
        stage.addView(playBadge, new FrameLayout.LayoutParams(dp(84), dp(84), Gravity.CENTER));
        hud = new FrameLayout(this);
        hud.setBackground(Ui.pill(this, Color.argb(170, 0, 0, 0), 0));
        hudTv = tx("", 16, Color.WHITE, true);
        hudTv.setGravity(Gravity.CENTER);
        hud.addView(hudTv, new FrameLayout.LayoutParams(-1, -1));
        hud.setVisibility(View.GONE);
        stage.addView(hud, new FrameLayout.LayoutParams(dp(150), dp(54), Gravity.CENTER));
        overlay = new FrameLayout(this);
        overlay.setVisibility(View.GONE);
        stage.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        int stageH = Math.max(dp(200), Math.min(dp(420), Math.round((widthDp - 40) * 9f / 16f * getResources().getDisplayMetrics().density)));
        stageHNormal = stageH;
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(-1, stageH);
        stlp.topMargin = dp(18);
        root.addView(stage, stlp);
        attachGestures();

        titleTv = tx(t("اختر ملفًا للتشغيل", "Pick a file to play"), 18, th.ink, true);
        titleTv.setPadding(0, dp(16), 0, dp(2));
        titleTv.setMaxLines(2);
        root.addView(titleTv);
        timeTv = tx("", 13, th.faint, false);
        timeTv.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        timeTv.setTextDirection(View.TEXT_DIRECTION_LTR);
        root.addView(timeTv);

        seek = new SeekBar(this);
        seek.setProgressTintList(android.content.res.ColorStateList.valueOf(th.gold));
        seek.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(th.line));
        seek.setContentDescription(t("موضع التشغيل", "Playback position"));
        seek.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        seek.setMinimumHeight(dp(48));
        seek.setThumbTintList(android.content.res.ColorStateList.valueOf(th.gold));
        seek.setPadding(dp(4), dp(14), dp(4), dp(6));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (user) timeTv.setText(fmtTime(p) + " / " + fmtTime(s.getMax()));
            }
            public void onStartTrackingTouch(SeekBar s) { seeking = true; }
            public void onStopTrackingTouch(SeekBar s) { seeking = false; seekTo(s.getProgress()); }
        });
        root.addView(seek);

        // ضوابط دائرية: سابق، -10، تشغيل كبير، +10، تالي، ملء شاشة
        LinearLayout controls = row();
        controls.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        controlsBox = controls;
        controls.setGravity(Gravity.CENTER);
        controls.setPadding(0, dp(8), 0, dp(4));
        controls.addView(roundBtn(Ui.Icon.PREV, th.ink, th.surface, 48,
                t("السابق", "Previous"), v -> stepManual(-1)));
        TextView back10 = chipBtn("-10", v -> jump(-10000));
        LinearLayout.LayoutParams b10 = new LinearLayout.LayoutParams(-2, dp(48));
        b10.setMargins(dp(6), 0, dp(6), 0);
        controls.addView(back10, b10);
        FrameLayout playBtn = new FrameLayout(this);
        playBtnRef = playBtn;
        playBtn.setBackground(Ui.goldGradient(this, th));
        Ui.a11y(playBtn, t("تشغيل", "Play"), null);
        Ui.ripple(playBtn, th);
        pIcon = icon(Ui.Icon.PLAY, th.onGold, 30);
        pIcon.setTag("playIcon");
        playBtn.addView(pIcon, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
        playBtn.setOnClickListener(v -> toggle());
        controls.addView(playBtn, new LinearLayout.LayoutParams(dp(64), dp(64)));
        TextView fwd10 = chipBtn("+10", v -> jump(10000));
        LinearLayout.LayoutParams f10 = new LinearLayout.LayoutParams(-2, dp(48));
        f10.setMargins(dp(6), 0, dp(6), 0);
        controls.addView(fwd10, f10);
        controls.addView(roundBtn(Ui.Icon.NEXT, th.ink, th.surface, 48,
                t("التالي", "Next"), v -> stepManual(1)));
        root.addView(controls);

        android.widget.HorizontalScrollView subScroll = new android.widget.HorizontalScrollView(this);
        subScrollBox = subScroll;
        subScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout sub = row();
        sub.setGravity(Gravity.CENTER);
        for (float sp : speedVals) {
            TextView c = chipBtn(sp + "×", v -> setSpeed(sp));
            speedChips.add(c);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(48));
            lp.setMargins(dp(3), 0, dp(3), 0);
            sub.addView(c, lp);
        }
        TextView fs = chipBtn(t("ملء الشاشة", "Fullscreen"), v -> toggleFullscreen());
        Ui.a11y(fs, t("ملء الشاشة", "Fullscreen"), false);
        LinearLayout.LayoutParams fsl = new LinearLayout.LayoutParams(-2, dp(48));
        fsl.setMarginStart(dp(8));
        sub.addView(fs, fsl);
        repeatChip = chipBtn(t("تكرار", "Repeat"), v -> {
            repeatOne = !repeatOne; paintToggles();
            showHud(t(repeatOne ? "تكرار المقطع" : "بلا تكرار", repeatOne ? "Repeat one" : "Repeat off"));
        });
        sub.addView(repeatChip, new LinearLayout.LayoutParams(-2, dp(48)));
        shuffleChip = chipBtn(t("خلط", "Shuffle"), v -> {
            shuffleOn = !shuffleOn; paintToggles();
            showHud(t(shuffleOn ? "الخلط يعمل" : "الخلط موقف", shuffleOn ? "Shuffle on" : "Shuffle off"));
        });
        sub.addView(shuffleChip, new LinearLayout.LayoutParams(-2, dp(48)));
        subsChip = chipBtn(t("ترجمة", "Subtitles"), v -> {
            subsOn = !subsOn; paintToggles();
            if (!subsOn) subsTv.setVisibility(View.GONE);
            showHud(t(subsOn ? "الترجمة ظاهرة" : "الترجمة مخفية", subsOn ? "Subtitles on" : "Subtitles off"));
        });
        sub.addView(subsChip, new LinearLayout.LayoutParams(-2, dp(48)));
        paintSpeed();
        paintToggles();
        subScroll.addView(sub);
        root.addView(subScroll);

        TextView hint = tx(t("نقر مزدوج يمينًا/يسارًا: تقديم/تأخير 10 ثوانٍ • سحب عمودي: صوت وسطوع • قرص: تكبير المرئيات",
                "Double-tap sides: ±10s • Vertical swipe: volume/brightness • Pinch: zoom images"),
                12, th.faint, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(dp(8), dp(12), dp(8), 0);
        root.addView(hint);

        // المكتبة مع بحث
        LinearLayout libHead = row();
        libHead.setPadding(0, dp(22), 0, dp(10));
        TextView libTitle = tx(t("المكتبة", "Library") + "  (" + items.size() + ")", 18, th.ink, true);
        Ui.heading(libTitle);
        libHead.addView(libTitle,
                new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(libHead);
        LinearLayout search = row();
        search.setBackground(Ui.card(this, th, 26));
        search.setPadding(dp(16), dp(2), dp(16), dp(2));
        search.addView(icon(Ui.Icon.SEARCH, th.faint, 20));
        searchInput = new EditText(this);
        searchInput.setHint(t("ابحث في مكتبتك…", "Search your library…"));
        searchInput.setTextColor(th.ink);
        searchInput.setHintTextColor(th.faint);
        searchInput.setBackground(null);
        searchInput.setTextSize(15);
        searchInput.setSingleLine(true);
        searchInput.setContentDescription(t("ابحث في مكتبتك", "Search your library"));
        searchInput.setPadding(dp(10), dp(12), dp(10), dp(12));
        search.addView(searchInput, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(search);
        searchInput.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) { filterLibrary(s.toString()); }
            public void afterTextChanged(Editable s) {}
        });
        libraryBox = col();
        libraryBox.setPadding(0, dp(12), 0, 0);
        root.addView(libraryBox);
        renderLibrary();
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(
                    android.view.WindowInsets.Type.systemBars());
            v.setPadding(0, bars.top, 0, bars.bottom);
            return insets;
        });
        setContentView(scroll);
    }

    private TextView chipBtn(String s, View.OnClickListener click) {
        TextView c = tx(s, 14, th.muted, true);
        c.setGravity(Gravity.CENTER);
        c.setBackground(Ui.pill(this, th.surface, th.line));
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        c.setMinHeight(dp(48));
        Ui.a11y(c, s, null);
        Ui.ripple(c, th);
        c.setOnClickListener(click);
        return c;
    }

    private void filterLibrary(String q) {
        shown.clear();
        String needle = q.trim().toLowerCase(Locale.ROOT);
        for (Item it : items)
            if (needle.isEmpty() || it.name.toLowerCase(Locale.ROOT).contains(needle)) shown.add(it);
        renderLibrary();
    }

    private void renderLibrary() {
        libraryBox.removeAllViews();
        if (shown.isEmpty()) {
            LinearLayout e = col();
            e.setGravity(Gravity.CENTER_HORIZONTAL);
            e.setPadding(dp(20), dp(26), dp(20), dp(26));
            e.addView(icon(Ui.Icon.WAVE, th.faint, 42));
            TextView t1 = tx(items.isEmpty()
                    ? t("لا وسائط بعد", "No media yet")
                    : t("لا نتائج لبحثك", "No matches"), 16, th.ink, true);
            t1.setPadding(0, dp(10), 0, dp(4));
            e.addView(t1);
            e.addView(tx(t("حمّل أولًا ثم عد للتشغيل", "Download first, then come back to play"),
                    13, th.faint, false));
            libraryBox.addView(e);
            return;
        }
        for (Item it : shown) {
            final int idx = items.indexOf(it);
            LinearLayout r = row();
            boolean current = idx == index;
            r.setBackground(current ? Ui.pill(this, th.goldSoft, th.gold) : Ui.card(this, th, 20));
            r.setPadding(dp(12), dp(10), dp(12), dp(10));
            FrameLayout tile = new FrameLayout(this);
            tile.setBackground(Ui.pill(this, th.surface2, 0));
            tile.setClipToOutline(true);
            tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            int kind = it.mime.startsWith("video/") ? Ui.Icon.FILM
                    : it.mime.startsWith("audio/") ? Ui.Icon.MUSIC : Ui.Icon.IMAGE;
            ImageView iv = icon(kind, current ? th.gold : th.emerald, 24);
            tile.addView(iv, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
            loadThumb(it, tile);
            r.addView(tile, new LinearLayout.LayoutParams(dp(72), dp(52)));
            LinearLayout texts = col();
            texts.setPadding(dp(12), 0, dp(12), 0);
            TextView name = tx(it.name, 15, th.ink, current);
            name.setMaxLines(2);
            texts.addView(name);
            texts.addView(tx(Sayl.fmtBytes(it.size) + "  •  "
                    + (it.mime.startsWith("video/") ? t("فيديو", "Video")
                    : it.mime.startsWith("audio/") ? t("صوت", "Audio") : t("مرئية", "Image")),
                    12, th.faint, false));
            r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
            ImageView stateIv = icon(current && isPlaying() ? Ui.Icon.PAUSE : Ui.Icon.PLAY,
                    current ? th.gold : th.muted, 22);
            stateIv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            r.addView(stateIv);
            r.setMinimumHeight(dp(72));
            Ui.a11y(r, it.name + "، " + Sayl.fmtBytes(it.size), current);
            r.setOnClickListener(v -> { if (idx == index) toggle(); else play(idx); });
            Ui.ripple(r, th);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(8);
            libraryBox.addView(r, lp);
        }
    }

    private void loadThumb(Item it, FrameLayout tile) {
        String key = it.uri.toString();
        Bitmap cached = thumbCache.get(key);
        if (cached != null) { addThumb(tile, cached); return; }
        new Thread(() -> {
            try {
                Bitmap bmp = getContentResolver().loadThumbnail(it.uri,
                        new android.util.Size(dp(144), dp(104)), null);
                if (bmp != null) {
                    thumbCache.put(key, bmp);
                    handler.post(() -> { if (tile.isAttachedToWindow()) addThumb(tile, bmp); });
                }
            } catch (Exception ignored) {}
        }).start();
    }

    private void addThumb(FrameLayout tile, Bitmap bmp) {
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(bmp);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        tile.addView(iv, new FrameLayout.LayoutParams(-1, -1));
    }

    private void paintSpeed() {
        for (int i = 0; i < speedChips.size(); i++) {
            boolean sel = speedVals[i] == speed;
            TextView c = speedChips.get(i);
            c.setTextColor(sel ? th.gold : th.muted);
            c.setBackground(Ui.pill(this, sel ? th.goldSoft : th.surface, sel ? th.gold : th.line));
            Ui.a11y(c, t("السرعة ", "Speed ") + speedVals[i] + "×", sel);
        }
    }

    private void paintToggle(TextView c, String label, boolean on) {
        if (c == null) return;
        c.setTextColor(on ? th.gold : th.muted);
        c.setBackground(Ui.pill(this, on ? th.goldSoft : th.surface, on ? th.gold : th.line));
        Ui.a11y(c, label, on);
    }

    private void paintToggles() {
        paintToggle(repeatChip, t("تكرار", "Repeat"), repeatOne);
        paintToggle(shuffleChip, t("خلط", "Shuffle"), shuffleOn);
        paintToggle(subsChip, t("ترجمة", "Subtitles"), subsOn);
        if (subsChip != null) subsChip.setAlpha(cues.isEmpty() ? 0.45f : 1f);
    }

    // ترجمة جانبية .srt بنفس الاسم الأساسي في Downloads/Sayl
    private void loadSubtitles(Item it) {
        cues.clear(); cueTexts.clear();
        subsTv.setVisibility(View.GONE);
        String base = it.name.replaceAll("\\.[^.]+$", "");
        new Thread(() -> {
            try (Cursor c = getContentResolver().query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME},
                    MediaStore.Downloads.RELATIVE_PATH + " LIKE ?", new String[]{"%Sayl%"}, null)) {
                if (c == null) return;
                while (c.moveToNext()) {
                    String name = c.getString(1);
                    if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".srt")) continue;
                    if (!name.replaceAll("\\.[^.]+$", "").equals(base)) continue;
                    Uri uri = ContentUris.withAppendedId(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0));
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        if (in == null) return;
                        String text = new String(in.readAllBytes(),
                                java.nio.charset.StandardCharsets.UTF_8);
                        parseSrt(text);
                    }
                    return;
                }
            } catch (Exception ignored) {}
        }).start();
    }

    private void parseSrt(String text) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "(\\d+):(\\d+):(\\d+)[,.](\\d+)\\s*-->\\s*(\\d+):(\\d+):(\\d+)[,.](\\d+)\\s*\\n([\\s\\S]*?)(?=\\n\\s*\\n|$)").matcher(text);
        List<long[]> times = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        while (m.find()) {
            long start = ((Long.parseLong(m.group(1)) * 60 + Long.parseLong(m.group(2))) * 60
                    + Long.parseLong(m.group(3))) * 1000
                    + Long.parseLong((m.group(4) + "000").substring(0, 3));
            long end = ((Long.parseLong(m.group(5)) * 60 + Long.parseLong(m.group(6))) * 60
                    + Long.parseLong(m.group(7))) * 1000
                    + Long.parseLong((m.group(8) + "000").substring(0, 3));
            times.add(new long[]{start, end});
            texts.add(m.group(9).replaceAll("<[^>]+>", "").trim());
        }
        handler.post(() -> { cues.clear(); cueTexts.clear(); cues.addAll(times); cueTexts.addAll(texts); paintToggles(); });
    }

    private void updateSubs(int posMs) {
        if (!subsOn || cues.isEmpty()) { subsTv.setVisibility(View.GONE); return; }
        for (int i = 0; i < cues.size(); i++) {
            if (posMs >= cues.get(i)[0] && posMs <= cues.get(i)[1]) {
                subsTv.setText(cueTexts.get(i));
                subsTv.setVisibility(View.VISIBLE);
                return;
            }
        }
        subsTv.setVisibility(View.GONE);
    }

    // ---------- الإيماءات ----------
    private void attachGestures() {
        GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDoubleTap(MotionEvent e) {
                float x = e.getX(), w = stage.getWidth();
                boolean forward = x > w * 2f / 3f;
                boolean backward = x < w / 3f;
                if (forward) { jump(10000); showHud("+10s"); }
                else if (backward) { jump(-10000); showHud("-10s"); }
                else toggleFullscreen(); // نقرة مزدوجة في الوسط: ملء شاشة
                return true;
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                toggle();
                return true;
            }
            @Override public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                if (e1 == null) return false;
                float w = stage.getWidth();
                if (Math.abs(dy) > Math.abs(dx) * 1.5f) {
                    if (e1.getX() > w / 2f) adjustVolume(dy);
                    else adjustBrightness(dy);
                    return true;
                }
                return false;
            }
        });
        ScaleGestureDetector pinch = new ScaleGestureDetector(this,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override public boolean onScale(ScaleGestureDetector d) {
                        if (image.getVisibility() == View.VISIBLE) {
                            float s = Math.max(1f, Math.min(4f,
                                    image.getScaleX() * d.getScaleFactor()));
                            image.setScaleX(s);
                            image.setScaleY(s);
                            return true;
                        }
                        return false;
                    }
                });
        stage.setOnTouchListener((v, e) -> {
            pinch.onTouchEvent(e);
            gd.onTouchEvent(e);
            return true;
        });
    }

    private void showHud(String s) {
        hudTv.setText(s);
        hud.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideHud);
        handler.postDelayed(hideHud, 700);
    }

    private final Runnable hideHud = () -> hud.setVisibility(View.GONE);

    private void adjustVolume(float dy) {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        int step = Math.max(1, Math.round(Math.abs(dy) / 60f));
        int next = Math.max(0, Math.min(max, cur + (dy > 0 ? step : -step)));
        am.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0);
        showHud(t("الصوت ", "Volume ") + (max == 0 ? 0 : next * 100 / max) + "%");
    }

    private void adjustBrightness(float dy) {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        float cur = lp.screenBrightness < 0 ? 0.6f : lp.screenBrightness;
        lp.screenBrightness = Math.max(0.05f, Math.min(1f, cur + dy / 900f));
        getWindow().setAttributes(lp);
        showHud(t("السطوع ", "Brightness ") + Math.round(lp.screenBrightness * 100) + "%");
    }

    private void toggleFullscreen() {
        fullscreen = !fullscreen;
        android.view.WindowInsetsController ic = getWindow().getInsetsController();
        if (fullscreen) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            if (ic != null) {
                ic.hide(android.view.WindowInsets.Type.systemBars());
                ic.setSystemBarsBehavior(
                        android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
            for (int i = 0; i < rootBox.getChildCount(); i++) {
                View child = rootBox.getChildAt(i);
                if (child != stage && child != controlsBox && child != seek
                        && child != subScrollBox)
                    child.setVisibility(View.GONE);
            }
            rootBox.setPadding(0, 0, 0, dp(8));
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) stage.getLayoutParams();
            int minDim = Math.min(getResources().getDisplayMetrics().widthPixels,
                    getResources().getDisplayMetrics().heightPixels);
            lp.height = Math.round(minDim * 0.80f);
            lp.topMargin = 0;
            stage.setLayoutParams(lp);
            showHud(t("ملء الشاشة — رجوع للخروج", "Fullscreen — Back to exit"));
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            if (ic != null) ic.show(android.view.WindowInsets.Type.systemBars());
            for (int i = 0; i < rootBox.getChildCount(); i++)
                rootBox.getChildAt(i).setVisibility(View.VISIBLE);
            int widthDp = Math.round(getResources().getDisplayMetrics().widthPixels
                    / getResources().getDisplayMetrics().density);
            int side = widthDp > 840 ? dp((widthDp - 720) / 2f)
                    : widthDp > 600 ? dp((widthDp - 600) / 2f) : dp(20);
            rootBox.setPadding(side, dp(14), side, dp(28));
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) stage.getLayoutParams();
            lp.height = stageHNormal;
            lp.topMargin = dp(18);
            stage.setLayoutParams(lp);
        }
    }

    @Override public void onBackPressed() {
        if (fullscreen) { toggleFullscreen(); return; }
        super.onBackPressed();
    }

    @Override protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (video != null && video.getVisibility() == View.VISIBLE && video.isPlaying()) {
            try {
                enterPictureInPictureMode(new android.app.PictureInPictureParams.Builder()
                        .setAspectRatio(videoW > 0 && videoH > 0
                                ? new android.util.Rational(videoW, videoH)
                                : new android.util.Rational(16, 9)).build());
            } catch (Exception ignored) {}
        }
    }

    // ---------- التشغيل ----------
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            updateProgress();
            handler.postDelayed(this, 500);
        }
    };

    private void updateProgress() {
        if (index < 0 || seeking) return;
        int pos = 0, dur = 0;
        boolean playing = false;
        if (video.getVisibility() == View.VISIBLE) {
            pos = video.getCurrentPosition(); dur = video.getDuration(); playing = video.isPlaying();
        } else if (audio != null) {
            try { pos = audio.getCurrentPosition(); dur = audio.getDuration(); playing = audio.isPlaying(); }
            catch (Exception ignored) {}
        } else return;
        if (dur > 0) {
            seek.setMax(dur);
            seek.setProgress(pos);
            timeTv.setText(fmtTime(pos) + " / " + fmtTime(dur)
                    + "  •  -" + fmtTime(dur - pos)
                    + (speed != 1f ? "  •  " + speed + "×" : ""));
            seek.setStateDescription(fmtTime(pos) + t(" من ", " of ") + fmtTime(dur));
        }
        updateSubs(pos);
        eqView.setPlaying(false); // عمل فني ثابت: لا معادل مزيف بلا علاقة بالصوت
        if (playBtnRef != null) Ui.a11y(playBtnRef,
                playing ? t("إيقاف مؤقت", "Pause") : t("تشغيل", "Play"), null);
        playBadgeIcon.setImageDrawable(new Ui.Icon(Ui.Icon.PLAY, Color.WHITE, 2.2f));
        playBadge.setVisibility(playing ? View.GONE : View.VISIBLE);
        if (pIcon != null) pIcon.setImageDrawable(new Ui.Icon(
                playing ? Ui.Icon.PAUSE : Ui.Icon.PLAY, th.onGold, 2.2f));
    }

    private String fmtTime(int ms) {
        int s = Math.max(0, ms / 1000);
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private void stopAll() {
        try { video.stopPlayback(); } catch (Exception ignored) {}
        if (audio != null) {
            try { audio.stop(); } catch (Exception ignored) {}
            audio.release();
            audio = null;
        }
    }

    private void play(int i) {
        if (i < 0 || i >= items.size()) return;
        index = i;
        Item it = items.get(i);
        stopAll();
        titleTv.setText(it.name);
        loadSubtitles(it);
        eqView.setVisibility(it.mime.startsWith("audio/") ? View.VISIBLE : View.GONE);
        buffering.setVisibility(it.mime.startsWith("image/") ? View.GONE : View.VISIBLE);
        timeTv.setText(Sayl.fmtBytes(it.size));
        seek.setProgress(0);
        image.setScaleX(1f);
        image.setScaleY(1f);
        try {
            if (it.mime.startsWith("video/")) {
                image.setVisibility(View.GONE);
                video.setVisibility(View.VISIBLE);
                video.setVideoURI(it.uri);
                video.setOnPreparedListener(mp -> { videoMp = mp; applySpeed(mp);
                    videoW = mp.getVideoWidth(); videoH = mp.getVideoHeight();
                    buffering.setVisibility(View.GONE);
                    long resume = Sayl.prefs(this).getLong("pos_" + it.uri, 0);
                    if (resume > 5000 && resume < mp.getDuration() - 5000)
                        video.seekTo((int) resume);
                    video.start();
                    playBadge.setVisibility(View.GONE);
                    updateSession();
                });
                video.setOnInfoListener((mp, what, extra) -> {
                    if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START)
                        buffering.setVisibility(View.VISIBLE);
                    if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END)
                        buffering.setVisibility(View.GONE);
                    return false;
                });
                video.setOnCompletionListener(mp -> step(1));
                video.setOnErrorListener((mp, what, extra) -> { err(); return true; });
            } else if (it.mime.startsWith("audio/")) {
                video.setVisibility(View.GONE);
                image.setVisibility(View.GONE);
                audio = new MediaPlayer();
                audio.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
                AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
                am.requestAudioFocus(null, AudioManager.STREAM_MUSIC,
                        AudioManager.AUDIOFOCUS_GAIN);
                audio.setDataSource(this, it.uri);
                audio.setOnPreparedListener(mp -> {
                    applySpeed(mp);
                    buffering.setVisibility(View.GONE);
                    long resume = Sayl.prefs(this).getLong("pos_" + it.uri, 0);
                    if (resume > 5000 && resume < mp.getDuration() - 5000) mp.seekTo((int) resume);
                    mp.start();
                    playBadge.setVisibility(View.GONE);
                    updateSession();
                });
                audio.setOnCompletionListener(mp -> step(1));
                audio.setOnErrorListener((mp, what, extra) -> { err(); return true; });
                audio.prepareAsync();
            } else {
                video.setVisibility(View.GONE);
                image.setVisibility(View.VISIBLE);
                byte[] data;
                try (InputStream in = getContentResolver().openInputStream(it.uri)) {
                    data = in.readAllBytes();
                }
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(data, 0, data.length, o);
                o.inSampleSize = Math.max(1,
                        Math.max(o.outWidth, o.outHeight) / 2048);
                o.inJustDecodeBounds = false;
                Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length, o);
                try {
                    android.media.ExifInterface exif = new android.media.ExifInterface(
                            new java.io.ByteArrayInputStream(data));
                    int orient = exif.getAttributeInt(
                            android.media.ExifInterface.TAG_ORIENTATION,
                            android.media.ExifInterface.ORIENTATION_NORMAL);
                    int deg = orient == android.media.ExifInterface.ORIENTATION_ROTATE_90 ? 90
                            : orient == android.media.ExifInterface.ORIENTATION_ROTATE_180 ? 180
                            : orient == android.media.ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
                    if (deg != 0 && bmp != null) {
                        android.graphics.Matrix m = new android.graphics.Matrix();
                        m.postRotate(deg);
                        bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
                    }
                } catch (Exception ignored) {}
                image.setImageBitmap(bmp);
                image.setContentDescription(it.name);
                playBadge.setVisibility(View.GONE);
            }
        } catch (Exception e) {
            err();
        }
        renderLibrary();
    }

    private void applySpeed(MediaPlayer mp) {
        try { mp.setPlaybackParams(new android.media.PlaybackParams().setSpeed(speed)); }
        catch (Exception ignored) {}
    }

    private void err() {
        buffering.setVisibility(View.GONE);
        String msg = t("تعذّر تشغيل هذا الملف بصيغته الحالية — جرّب فتحه بتطبيق آخر أو تحويله",
                "This file could not be played in its current format — try another app or convert it");
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        titleTv.announceForAccessibility(msg);
        playBadge.setVisibility(View.VISIBLE);
    }

    private void savePosition() {
        if (index < 0 || index >= items.size()) return;
        int pos = 0;
        if (video.getVisibility() == View.VISIBLE) pos = video.getCurrentPosition();
        else if (audio != null) { try { pos = audio.getCurrentPosition(); } catch (Exception ignored) {} }
        if (pos > 0) Sayl.prefs(this).edit()
                .putLong("pos_" + items.get(index).uri, pos).apply();
    }

    private void updateSession() {
        try {
            if (mediaSession == null) {
                mediaSession = new android.media.session.MediaSession(this, "SaylPlayer");
                mediaSession.setCallback(new android.media.session.MediaSession.Callback() {
                    @Override public void onPlay() { toggle(); }
                    @Override public void onPause() { toggle(); }
                    @Override public void onSkipToNext() { step(1); }
                    @Override public void onSkipToPrevious() { step(-1); }
                    @Override public void onSeekTo(long pos) { seekTo((int) pos); }
                });
                mediaSession.setActive(true);
            }
            if (index >= 0 && index < items.size())
                mediaSession.setMetadata(new android.media.MediaMetadata.Builder()
                        .putString(android.media.MediaMetadata.METADATA_KEY_TITLE,
                                items.get(index).name).build());
            mediaSession.setPlaybackState(new android.media.session.PlaybackState.Builder()
                    .setActions(android.media.session.PlaybackState.ACTION_PLAY
                            | android.media.session.PlaybackState.ACTION_PAUSE
                            | android.media.session.PlaybackState.ACTION_SKIP_TO_NEXT
                            | android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS
                            | android.media.session.PlaybackState.ACTION_SEEK_TO)
                    .setState(isPlaying()
                            ? android.media.session.PlaybackState.STATE_PLAYING
                            : android.media.session.PlaybackState.STATE_PAUSED,
                            seek.getProgress(), speed).build());
        } catch (Exception ignored) {}
    }

    private void toggle() {
        if (index < 0) { if (!items.isEmpty()) play(0); return; }
        if (video.getVisibility() == View.VISIBLE) {
            if (video.isPlaying()) video.pause(); else video.start();
        } else if (audio != null) {
            try { if (audio.isPlaying()) audio.pause(); else audio.start(); }
            catch (Exception ignored) {}
        }
        updateProgress();
        updateSession();
        showMediaNotification();
    }

    private boolean isPlaying() {
        if (video.getVisibility() == View.VISIBLE) return video.isPlaying();
        try { return audio != null && audio.isPlaying(); } catch (Exception e) { return false; }
    }

    private void jump(int deltaMs) {
        if (video.getVisibility() == View.VISIBLE) {
            int dur = Math.max(0, video.getDuration());
            video.seekTo(Math.max(0, Math.min(dur, video.getCurrentPosition() + deltaMs)));
        } else if (audio != null) {
            try {
                int dur = Math.max(0, audio.getDuration());
                audio.seekTo(Math.max(0, Math.min(dur, audio.getCurrentPosition() + deltaMs)));
            } catch (Exception ignored) {}
        }
        updateProgress();
    }

    private void stepManual(int d) {
        boolean r = repeatOne;
        repeatOne = false;
        step(d);
        repeatOne = r;
    }

    private void step(int d) {
        if (items.isEmpty()) return;
        savePosition();
        if (repeatOne && d > 0 && index >= 0) { play(index); return; }
        if (shuffleOn && items.size() > 1) {
            int n = index;
            while (n == index) n = new java.util.Random().nextInt(items.size());
            play(n);
            return;
        }
        int n = index + d;
        if (n < 0) n = items.size() - 1;
        if (n >= items.size()) n = 0;
        play(n);
    }

    private void setSpeed(float sp) {
        speed = sp;
        if (audio != null) applySpeed(audio);
        if (videoMp != null) applySpeed(videoMp);
        paintSpeed();
        showHud(sp + "×");
    }

    private void seekTo(int ms) {
        if (video.getVisibility() == View.VISIBLE) video.seekTo(ms);
        else if (audio != null) { try { audio.seekTo(ms); } catch (Exception ignored) {} }
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        savePosition();
        out.putInt("index", index);
        out.putFloat("speed", speed);
        out.putBoolean("wasPlaying", isPlaying());
    }

    @Override protected void onPause() {
        super.onPause();
        savePosition();
        // الخلفية: لا إيقاف. الفيديو يدخل صورة داخل صورة، والصوت يستمر،
        // وإشعار بضوابط يبقى ظاهرًا للتحكم دون فتح التطبيق.
        if (video != null && video.getVisibility() == View.VISIBLE && video.isPlaying()
                && !isInPictureInPictureMode()) {
            try {
                enterPictureInPictureMode(new android.app.PictureInPictureParams.Builder()
                        .setAspectRatio(videoW > 0 && videoH > 0
                                ? new android.util.Rational(videoW, videoH)
                                : new android.util.Rational(16, 9)).build());
            } catch (Exception ignored) { /* يبقى الصوت يعمل */ }
        }
        updateSession();
        showMediaNotification();
    }

    @Override protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        String a = intent == null ? null : intent.getAction();
        if ("ma.owlsfiles.sayl.PLAY_PAUSE".equals(a)) toggle();
        else if ("ma.owlsfiles.sayl.NEXT".equals(a)) step(1);
        else if ("ma.owlsfiles.sayl.PREV".equals(a)) step(-1);
        showMediaNotification();
    }

    private void showMediaNotification() {
        try {
            if (index < 0 || index >= items.size()) return;
            android.app.NotificationManager nm =
                    (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new android.app.NotificationChannel(
                    "sayl-player", t("مشغّل سيل", "Sayl Player"),
                    android.app.NotificationManager.IMPORTANCE_LOW));
            java.util.function.Function<String, android.app.PendingIntent> pi = action ->
                    android.app.PendingIntent.getActivity(this, action.hashCode(),
                            new android.content.Intent(this, PlayerActivity.class)
                                    .setAction(action)
                                    .addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),
                            android.app.PendingIntent.FLAG_UPDATE_CURRENT
                                    | android.app.PendingIntent.FLAG_IMMUTABLE);
            android.app.Notification n = new android.app.Notification.Builder(this, "sayl-player")
                    .setSmallIcon(android.R.drawable.ic_media_play)
                    .setContentTitle(items.get(index).name)
                    .setContentText(isPlaying() ? t("يعمل الآن", "Playing") : t("متوقف مؤقتًا", "Paused"))
                    .setOngoing(isPlaying())
                    .setVisibility(android.app.Notification.VISIBILITY_PUBLIC)
                    .addAction(new android.app.Notification.Action.Builder(
                            android.R.drawable.ic_media_previous, t("السابق", "Previous"),
                            pi.apply("ma.owlsfiles.sayl.PREV")).build())
                    .addAction(new android.app.Notification.Action.Builder(
                            isPlaying() ? android.R.drawable.ic_media_pause
                                    : android.R.drawable.ic_media_play,
                            isPlaying() ? t("إيقاف", "Pause") : t("تشغيل", "Play"),
                            pi.apply("ma.owlsfiles.sayl.PLAY_PAUSE")).build())
                    .addAction(new android.app.Notification.Action.Builder(
                            android.R.drawable.ic_media_next, t("التالي", "Next"),
                            pi.apply("ma.owlsfiles.sayl.NEXT")).build())
                    .setStyle(new android.app.Notification.MediaStyle()
                            .setMediaSession(mediaSession == null ? null : mediaSession.getSessionToken())
                            .setShowActionsInCompactView(0, 1, 2))
                    .build();
            nm.notify(77, n);
        } catch (Exception ignored) {}
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(ticker);
        savePosition();
        if (mediaSession != null) { mediaSession.setActive(false); mediaSession.release(); }
        stopAll();
        super.onDestroy();
    }
}
