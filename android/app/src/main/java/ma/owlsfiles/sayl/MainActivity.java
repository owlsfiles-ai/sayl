package ma.owlsfiles.sayl;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;
import com.yausername.youtubedl_android.mapper.VideoFormat;
import com.yausername.youtubedl_android.mapper.VideoInfo;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * سيل 0.6 — واجهة 2027: تنقّل سفلي عائم، رئيسية بموجة هوية، ورقة سفلية
 * للمعاينة والصيغ بأحجامها، مدير تنزيلات بحلقات تقدم، ومزيد للإعدادات.
 * أيقونات مرسومة بالشيفرة، لا خانات اختيار ولا قوائم منسدلة خام.
 */
public class MainActivity extends Activity {
    private Ui.Theme th;
    private boolean ar;
    private int tab; // 0 رئيسية، 1 تنزيلات، 2 المزيد
    private FrameLayout content;
    private LinearLayout navBar;
    private EditText urlInput;
    private TextView clearBtn, clipHint;
    private LinearLayout jobsBox, recentBox, activeBox;
    private ScrollView mainScroll;
    private String filter = "all";
    private String jobsSig = "";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresher = new Runnable() {
        @Override public void run() { refreshDynamic(); handler.postDelayed(this, 1000); }
    };
    // خيارات التنزيل (مفاتيح تبديل مرسومة لا خانات نظام)
    private boolean optPlaylist, optSubs, optThumb, optQuick;
    // اختيار الصيغة من المعاينة
    private String selFormatId = "", selContainer = "mp4", selAudio = "m4a", selTitle = "";
    private long selSize = 0;
    private boolean selAudioOnly = false, probed = false;
    private Dialog sheet;
    private int probeGen;
    private int kindSel = 0;
    private LinearLayout warnBox;
    private View stickyCta;

    private String t(String a, String e) { return ar ? a : e; }
    private int dp(float v) { return Ui.dp(this, v); }
    private TextView tx(String s, float sp, int color, boolean bold) {
        return Ui.text(this, s, sp, color, bold);
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        th = new Ui.Theme(Sayl.prefs(this).getBoolean(Sayl.KEY_DARK, true));
        ar = Sayl.arabic(this);
        optQuick = Sayl.prefs(this).getBoolean(Sayl.KEY_QUICK, false);
        getWindow().setStatusBarColor(th.bg);
        getWindow().setNavigationBarColor(th.bg);
        if (!th.dark) getWindow().getInsetsController().setSystemBarsAppearance(
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        if (saved != null) {
            tab = saved.getInt("tab", 0);
            filter = saved.getString("filter", "all");
        }
        buildShell();
        if (saved != null && urlInput != null && saved.getString("url") != null)
            urlInput.setText(saved.getString("url"));
        if (saved == null) handleIntent(getIntent());
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        if (!Sayl.prefs(this).getBoolean(Sayl.KEY_LEGAL, false)) {
            new AlertDialog.Builder(this, th.dark ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert).setTitle(t("سيل — Sayl", "Sayl"))
                    .setMessage(ar ? Sayl.LEGAL_AR : Sayl.LEGAL_EN)
                    .setPositiveButton(t("فهمت", "Understood"), (d, w) ->
                            Sayl.prefs(this).edit().putBoolean(Sayl.KEY_LEGAL, true).apply()).show();
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        String shared = null;
        if (Intent.ACTION_SEND.equals(intent.getAction())) shared = intent.getStringExtra(Intent.EXTRA_TEXT);
        else if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null)
            shared = intent.getData().toString();
        if (shared != null && !shared.isBlank()) {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("(https?://\\S+|magnet:\\?\\S+)").matcher(shared);
            final String link = m.find() ? m.group(1) : shared.trim();
            tab = 0;
            showTab();
            if (urlInput != null) {
                urlInput.setText(link); // مشاركة تملأ الحقل فقط؛ المعاينة بضغطة صريحة
                urlInput.announceForAccessibility(t("وصل رابط، اضغط معاينة واختيار الصيغة",
                        "Link received, tap Preview & pick format"));
            }
        }
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", tab);
        out.putString("filter", filter);
        if (urlInput != null) out.putString("url", urlInput.getText().toString());
    }

    @Override protected void onResume() { super.onResume(); handler.post(refresher); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(refresher); }

    // ---------- الهيكل والتنقّل السفلي العائم ----------
    private void buildShell() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(th.bg);
        root.setLayoutDirection(ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        content = new FrameLayout(this);
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));

        navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setBackground(Ui.card(this, th, 26));
        navBar.setElevation(dp(10));
        navBar.setPadding(dp(8), dp(8), dp(8), dp(8));
        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(-1, -2);
        navBar.setMinimumHeight(dp(72));
        nlp.gravity = Gravity.BOTTOM;
        nlp.setMargins(dp(16), 0, dp(16), dp(14));
        root.addView(navBar, nlp);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(
                    android.view.WindowInsets.Type.systemBars());
            content.setPadding(0, bars.top, 0, 0);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) navBar.getLayoutParams();
            lp.bottomMargin = dp(14) + bars.bottom;
            navBar.setLayoutParams(lp);
            return insets;
        });
        setContentView(root);
        showTab();
    }

    private void buildNav() {
        navBar.removeAllViews();
        int running = 0;
        for (Sayl.Job j : Sayl.loadJobs(this)) if ("running".equals(j.status)) running++;
        Object[][] items = {
                {Ui.Icon.HOME, t("الرئيسية", "Home"), 0},
                {Ui.Icon.DOWNLOAD, t("التنزيلات", "Downloads") + (running > 0 ? " • " + running : ""), 1},
                {Ui.Icon.LIBRARY, t("المكتبة", "Library"), 2},
                {Ui.Icon.MORE, t("المزيد", "More"), 3},
        };
        for (Object[] it : items) {
            int idx = (Integer) it[2];
            boolean sel = (idx == tab) || (idx == 2 && tab == 2);
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(dp(4), dp(5), dp(4), dp(5));
            if (sel) cell.setBackground(Ui.pill(this, th.goldSoft, 0));
            Ui.a11y(cell, (String) it[1], sel);
            Ui.role(cell, "android.widget.Button", sel, null);
            Ui.ripple(cell, th);
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(new Ui.Icon((Integer) it[0], sel ? th.gold : th.faint, 1.9f));
            cell.addView(iv, new LinearLayout.LayoutParams(dp(25), dp(25)));
            TextView lb = tx((String) it[1], 12, sel ? th.gold : th.muted, sel);
            lb.setGravity(Gravity.CENTER);
            cell.addView(lb);
            cell.setOnClickListener(v -> {
                if (idx == 2) { startActivity(new Intent(this, PlayerActivity.class)); return; }
                if (tab != idx) { tab = idx; showTab(); }
            });
            navBar.addView(cell, new LinearLayout.LayoutParams(0, -1, 1));
        }
    }

    private void showTab() {
        content.removeAllViews();
        jobsSig = "";
        View page = tab == 0 ? homePage() : tab == 1 ? downloadsPage() : morePage();
        content.addView(page, new FrameLayout.LayoutParams(-1, -1));
        if (!Ui.reducedMotion(this)) {
            page.setAlpha(0f);
            page.setTranslationY(dp(10));
            page.animate().alpha(1f).translationY(0).setDuration(220)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
        buildNav();
        refreshDynamic();
    }

    private ScrollView pageScroll(LinearLayout body) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        mainScroll = scroll;
        int widthDp = Math.round(getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density);
        int side = widthDp > 840 ? dp((widthDp - 720) / 2f)
                : widthDp > 600 ? dp((widthDp - 600) / 2f) : dp(20);
        body.setPadding(side, dp(14), side, dp(112)); // مساحة للشريط العائم: لا زحف ولا حجب
        scroll.addView(body);
        return scroll;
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

    /** زر أيقوني دائري 48dp. */
    private FrameLayout iconBtn(int kind, int fg, int bgFill, String desc, View.OnClickListener click) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(Ui.pill(this, bgFill, bgFill == th.surface ? th.line : 0));
        Ui.a11y(f, desc, null);
        Ui.ripple(f, th);
        ImageView iv = icon(kind, fg, 22);
        iv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER);
        f.addView(iv, lp);
        f.setOnClickListener(click);
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        return f;
    }

    private TextView ctaButton(String s, View.OnClickListener click) {
        TextView b = tx(s, 17, th.onGold, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.goldGradient(this, th));
        b.setPadding(dp(18), dp(16), dp(18), dp(16));
        b.setMinHeight(dp(58));
        b.setElevation(dp(6));
        Ui.a11y(b, s, null);
        Ui.ripple(b, th);
        b.setOnClickListener(click);
        return b;
    }

    private TextView chip(String s, boolean sel, View.OnClickListener click) {
        TextView c = tx(s, 14, sel ? th.gold : th.muted, sel);
        c.setGravity(Gravity.CENTER);
        c.setBackground(sel ? Ui.selBg(this, th) : Ui.pill(this, th.surface, th.line));
        c.setPadding(dp(16), dp(12), dp(16), dp(12));
        c.setMinHeight(dp(48));
        Ui.a11y(c, s, sel);
        if (click != null) { c.setOnClickListener(click); Ui.ripple(c, th); }
        return c;
    }

    /** صف مفتاح تبديل مرسوم (لا خانة نظام). */
    private LinearLayout switchRow(int kind, String title, String sub, boolean on,
                                   java.util.function.Consumer<Boolean> setter) {
        LinearLayout r = row();
        r.setPadding(dp(4), dp(10), dp(4), dp(10));
        FrameLayout tile = new FrameLayout(this);
        tile.setBackground(Ui.pill(this, th.surface2, 0));
        ImageView iv = icon(kind, th.emerald, 20);
        tile.addView(iv, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        r.addView(tile, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout texts = col();
        texts.setPadding(dp(12), 0, dp(12), 0);
        texts.addView(tx(title, 15, th.ink, false));
        if (sub != null) texts.addView(tx(sub, 12, th.faint, false));
        r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        Ui.SwitchView sw = new Ui.SwitchView(this, th, on);
        sw.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        sw.setFocusable(false);
        r.addView(sw, new LinearLayout.LayoutParams(dp(64), dp(48)));
        r.setMinimumHeight(dp(56));
        Ui.a11y(r, title, on);
        Ui.role(r, "android.widget.Switch", null, on);
        Ui.ripple(r, th);
        r.setOnClickListener(v -> {
            boolean now = !sw.isOn();
            setter.accept(now);
            sw.setOn(now, true);
            Ui.a11y(r, title, now);
            Ui.role(r, "android.widget.Switch", null, now);
            r.announceForAccessibility(title + (now ? t(" يعمل", " on") : t(" موقف", " off")));
        });
        return r;
    }

    // ---------- الرئيسية ----------
    private View homePage() {
        LinearLayout body = col();
        // ترويسة صغيرة: شعار + اسم + زر ليلي/نهاري واحد
        LinearLayout head = row();
        FrameLayout logo = new FrameLayout(this);
        logo.setBackground(Ui.emeraldGradient(this));
        ImageView wave = icon(Ui.Icon.WAVE, Color.parseColor("#F2B93B"), 26);
        logo.addView(wave, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
        head.addView(logo, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout titles = col();
        titles.setPadding(dp(12), 0, dp(12), 0);
        titles.addView(tx(t("سيل", "Sayl"), 24, th.ink, true));
        titles.addView(tx(t("كل المنصات والملفات والتورنت", "Every platform, file & torrent"),
                12, th.faint, false));
        head.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(iconBtn(th.dark ? Ui.Icon.SUN : Ui.Icon.MOON, th.gold, th.surface,
                t(th.dark ? "الوضع النهاري" : "الوضع الليلي", th.dark ? "Light mode" : "Dark mode"),
                v -> {
                    Sayl.prefs(this).edit().putBoolean(Sayl.KEY_DARK, !th.dark).apply();
                    recreate();
                }));
        body.addView(head);

        // بطاقة موجة الهوية
        FrameLayout hero = new FrameLayout(this);
        hero.setBackground(Ui.emeraldGradient(this));
        hero.setClipToOutline(true);
        Ui.WaveView waves = new Ui.WaveView(this, true);
        hero.addView(waves, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout heroText = col();
        heroText.setPadding(dp(20), dp(20), dp(20), dp(20));
        heroText.addView(tx(t("حمّل ما تريد، أنت حر ومسؤول",
                "Download what you want — you are free and responsible"), 21, Color.WHITE, true));
        TextView heroSub = tx(t("الصق الرابط، اختر الصيغة، وانسَه — بلا قيود عمرية وبلا إعلانات",
                "Paste, pick a format, forget it — no age gates, no ads"), 13,
                Color.parseColor("#EAF6EE"), false);
        heroSub.setPadding(0, dp(6), 0, 0);
        heroText.addView(heroSub);
        hero.addView(heroText);
        hero.setMinimumHeight(dp(104));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.topMargin = dp(18);
        body.addView(hero, hlp);

        // حقل الرابط الكبسولي
        LinearLayout field = row();
        field.setBackground(Ui.card(this, th, 28));
        field.setPadding(dp(16), dp(4), dp(8), dp(4));
        field.addView(icon(Ui.Icon.LINK, th.faint, 20));
        urlInput = new EditText(this);
        urlInput.setHint(t("الصق رابط فيديو أو ملف أو مغناطيس…",
                "Paste a video, file or magnet link…"));
        urlInput.setTextColor(th.ink);
        urlInput.setHintTextColor(th.faint);
        urlInput.setBackground(null);
        urlInput.setTextSize(15);
        urlInput.setSingleLine(false);
        urlInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        urlInput.setContentDescription(t("رابط فيديو أو ملف أو مغناطيس",
                "Video, file or magnet link"));
        urlInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO);
        urlInput.setOnEditorActionListener((v, id, e) -> { probe(); return true; });
        urlInput.setMaxLines(2);
        urlInput.setTextDirection(View.TEXT_DIRECTION_LTR);
        urlInput.setPadding(dp(10), dp(12), dp(6), dp(12));
        field.addView(urlInput, new LinearLayout.LayoutParams(0, -2, 1));
        clearBtn = tx("×", 22, th.muted, true);
        clearBtn.setGravity(Gravity.CENTER);
        Ui.a11y(clearBtn, t("مسح", "Clear"), null);
        Ui.ripple(clearBtn, th);
        clearBtn.setVisibility(View.GONE);
        clearBtn.setOnClickListener(v -> { urlInput.setText(""); resetProbe(); });
        field.addView(clearBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        field.addView(iconBtn(Ui.Icon.PASTE, th.gold, th.goldSoft, t("لصق", "Paste"), v -> paste()));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
        flp.topMargin = dp(16);
        body.addView(field, flp);
        urlInput.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                clearBtn.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                String v = s.toString().trim().toLowerCase(java.util.Locale.ROOT);
                if (warnBox != null) warnBox.setVisibility(
                        v.startsWith("magnet:") || v.endsWith(".torrent")
                                ? View.VISIBLE : View.GONE);
            }
            public void afterTextChanged(Editable s) {}
        });

        TextView probeBtn = ctaButton(t("معاينة واختيار الصيغة", "Preview & pick format"), v -> probe());
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
        plp.topMargin = dp(14);
        body.addView(probeBtn, plp);

        // رقائق الأنواع: ما يدعمه سيل
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout kinds = row();
        kinds.setPadding(0, dp(14), 0, dp(2));
        String[] ks = {t("فيديو", "Video"), t("صوت", "Audio"),
                t("قوائم تشغيل", "Playlists"), t("ملفات", "Files"),
                t("تورنت", "Torrent")};
        java.util.List<TextView> kindChips = new java.util.ArrayList<>();
        for (int ki = 0; ki < ks.length; ki++) {
            String k = ks[ki];
            final int kindIdx = ki;
            TextView c = chip(k, ki == kindSel, null);
            kindChips.add(c);
            c.setOnClickListener(v -> {
                kindSel = kindIdx;
                selAudioOnly = kindIdx == 1;
                if (kindIdx == 2) optPlaylist = true;
                for (int i = 0; i < kindChips.size(); i++) {
                    boolean sel = i == kindSel;
                    kindChips.get(i).setTextColor(sel ? th.gold : th.muted);
                    kindChips.get(i).setBackground(sel ? Ui.selBg(this, th)
                            : Ui.pill(this, th.surface, th.line));
                    Ui.role(kindChips.get(i), "android.widget.RadioButton", sel, sel);
                }
                urlInput.setHint(k + " — " + t("الصق الرابط هنا", "paste link here"));
                urlInput.requestFocus();
            });
            Ui.role(c, "android.widget.RadioButton", ki == kindSel, ki == kindSel);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2);
            cl.setMarginEnd(dp(8));
            kinds.addView(c, cl);
        }
        hs.addView(kinds);
        body.addView(hs);

        // خيارات كمفاتيح
        LinearLayout opts = col();
        opts.setBackground(Ui.card(this, th, 24));
        opts.setPadding(dp(14), dp(6), dp(14), dp(6));
        opts.addView(switchRow(Ui.Icon.LIST, t("القائمة كاملة", "Full playlist"),
                t("حتى 100 عنصر", "Up to 100 items"), optPlaylist, v -> optPlaylist = v));
        opts.addView(divider());
        opts.addView(switchRow(Ui.Icon.SUBS, t("الترجمة", "Subtitles"),
                t("عربية/إنجليزية إن وُجدت", "Arabic/English if available"), optSubs, v -> optSubs = v));
        opts.addView(divider());
        opts.addView(switchRow(Ui.Icon.THUMB, t("الصورة المصغرة", "Thumbnail"),
                null, optThumb, v -> optThumb = v));
        opts.addView(divider());
        opts.addView(switchRow(Ui.Icon.BOLT, t("تنزيل سريع", "Quick download"),
                t("بلا معاينة في المرة القادمة", "Skip preview next time"), optQuick, v -> {
                    optQuick = v;
                    Sayl.prefs(this).edit().putBoolean(Sayl.KEY_QUICK, v).apply();
                }));
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-1, -2);
        olp.topMargin = dp(16);
        body.addView(opts, olp);

        // تنبيه التورنت شريطًا واضحًا
        LinearLayout warn = row();
        warnBox = warn;
        warn.setVisibility(View.GONE);
        warn.setBackground(Ui.pill(this, th.dangerBg, 0));
        warn.setPadding(dp(14), dp(12), dp(14), dp(12));
        warn.addView(icon(Ui.Icon.ALERT, th.danger, 20));
        TextView wt = tx(t("التورنت: لا يمكن حجب عنوان IP؛ يظهر للأقران والمتعقّبات حتمًا.",
                "Torrent: your IP cannot be hidden; peers and trackers necessarily see it."),
                13, th.danger, true);
        wt.setPadding(dp(10), 0, dp(10), 0);
        warn.addView(wt, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-1, -2);
        wlp.topMargin = dp(14);
        body.addView(warn, wlp);

        activeBox = col();
        body.addView(activeBox);
        TextView recentTitle = tx(t("أُضيف حديثًا", "Recent"), 17, th.ink, true);
        Ui.heading(recentTitle);
        recentTitle.setPadding(0, dp(20), 0, dp(8));
        body.addView(recentTitle);
        recentBox = col();
        body.addView(recentBox);
        return pageScroll(body);
    }

    private View divider() {
        View d = new View(this);
        d.setBackgroundColor(th.line);
        d.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
        return d;
    }

    private void paste() {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        ClipData clip = cm.getPrimaryClip();
        if (clip != null && clip.getItemCount() > 0) {
            CharSequence s = clip.getItemAt(0).coerceToText(this);
            if (s != null) { urlInput.setText(s.toString().trim()); resetProbe(); }
        }
    }

    private void resetProbe() {
        probed = false; selFormatId = ""; selTitle = ""; selSize = 0;
    }

    // ---------- التنزيلات ----------
    private View downloadsPage() {
        LinearLayout body = col();
        LinearLayout head = row();
        TextView dlTitle = tx(t("التنزيلات", "Downloads"), 24, th.ink, true);
        Ui.heading(dlTitle);
        head.addView(dlTitle,
                new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(iconBtn(Ui.Icon.REFRESH, th.gold, th.surface,
                t("استئناف الكل", "Resume all"), v -> resumeAll()));
        body.addView(head);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout filters = row();
        filters.setPadding(0, dp(14), 0, dp(4));
        String[][] fs = {{"all", "الكل", "All"}, {"running", "جارٍ", "Running"},
                {"queued", "في الانتظار", "Queued"}, {"done", "مكتمل", "Done"},
                {"failed", "خطأ", "Failed"}};
        for (String[] f : fs) {
            TextView c = chip(t(f[1], f[2]), f[0].equals(filter), v -> { filter = f[0]; showTab(); });
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2);
            cl.setMarginEnd(dp(8));
            filters.addView(c, cl);
        }
        hs.addView(filters);
        body.addView(hs);
        jobsBox = col();
        jobsBox.setPadding(0, dp(10), 0, 0);
        body.addView(jobsBox);
        return pageScroll(body);
    }

    private void resumeAll() {
        List<Sayl.Job> all = Sayl.loadJobs(this);
        for (Sayl.Job j : all)
            if ("failed".equals(j.status) || "cancelled".equals(j.status)) {
                j.status = "queued"; j.error = "";
            }
        Sayl.saveJobs(this, all);
        DownloadService.start(this);
        jobsSig = "";
        refreshDynamic();
    }

    // ---------- المزيد ----------
    private View morePage() {
        LinearLayout body = col();
        TextView moreTitle = tx(t("المزيد", "More"), 24, th.ink, true);
        Ui.heading(moreTitle);
        body.addView(moreTitle);
        LinearLayout card = col();
        card.setBackground(Ui.card(this, th, 24));
        card.setPadding(dp(14), dp(6), dp(14), dp(6));
        card.addView(switchRow(th.dark ? Ui.Icon.MOON : Ui.Icon.SUN,
                t("الوضع الليلي", "Dark mode"),
                t("زر واحد يبدّل الليلي والنهاري", "One switch for dark/light"), th.dark, v -> {
                    Sayl.prefs(this).edit().putBoolean(Sayl.KEY_DARK, v).apply();
                    recreate();
                }));
        card.addView(divider());
        LinearLayout langRow = row();
        langRow.setPadding(dp(4), dp(12), dp(4), dp(12));
        langRow.setMinimumHeight(dp(56));
        Ui.ripple(langRow, th);
        langRow.addView(icon(Ui.Icon.GLOBE, th.emerald, 22));
        TextView lt = tx(t("اللغة: العربية", "Language: English"), 15, th.ink, false);
        lt.setPadding(dp(12), 0, dp(12), 0);
        langRow.addView(lt, new LinearLayout.LayoutParams(0, -2, 1));
        langRow.addView(tx(ar ? "English" : "العربية", 14, th.gold, true));
        Ui.a11y(langRow, t("اللغة", "Language"), null);
        Ui.ripple(langRow, th);
        langRow.setOnClickListener(v -> {
            Sayl.prefs(this).edit().putString(Sayl.KEY_LANG, ar ? "en" : "ar").apply();
            recreate();
        });
        card.addView(langRow);
        card.addView(divider());
        LinearLayout libRow = row();
        libRow.setPadding(dp(4), dp(12), dp(4), dp(12));
        libRow.setMinimumHeight(dp(56));
        Ui.ripple(libRow, th);
        libRow.addView(icon(Ui.Icon.PLAY, th.emerald, 22));
        TextView pt = tx(t("مشغّل سيل والمكتبة", "Sayl Player & Library"), 15, th.ink, false);
        pt.setPadding(dp(12), 0, dp(12), 0);
        libRow.addView(pt, new LinearLayout.LayoutParams(0, -2, 1));
        Ui.a11y(libRow, t("مشغّل سيل والمكتبة", "Sayl Player & Library"), null);
        Ui.ripple(libRow, th);
        libRow.setOnClickListener(v -> startActivity(new Intent(this, PlayerActivity.class)));
        card.addView(libRow);
        card.addView(divider());
        LinearLayout proxyBox = col();
        proxyBox.setPadding(dp(4), dp(12), dp(4), dp(12));
        proxyBox.addView(tx(t("وكيل VPN/محلي اختياري", "Optional VPN/local proxy"), 15, th.ink, false));
        TextView proxySub = tx(t("مثال socks5://127.0.0.1:18080 — يُستخدم في المعاينة والتنزيل إن فعّلته، ولا يوقف VPN هاتفك. اتركه فارغًا لتعطيله.",
                "e.g. socks5://127.0.0.1:18080 — used for preview and download if you set it; never stops your phone VPN. Leave empty to disable."),
                13, th.muted, false);
        proxySub.setPadding(0, dp(4), 0, dp(8));
        proxyBox.addView(proxySub);
        EditText proxyInput = new EditText(this);
        proxyInput.setText(Sayl.prefs(this).getString(Sayl.KEY_PROXY, ""));
        proxyInput.setHint("socks5://127.0.0.1:18080");
        proxyInput.setSingleLine(true);
        proxyInput.setTextColor(th.ink);
        proxyInput.setHintTextColor(th.faint);
        proxyInput.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        proxyBox.addView(proxyInput);
        TextView proxySave = chip(t("حفظ الوكيل", "Save proxy"), false, v -> {
            String val = proxyInput.getText().toString().trim();
            Sayl.prefs(this).edit().putString(Sayl.KEY_PROXY, val).apply();
            Toast.makeText(this, val.isEmpty() || !Sayl.proxyUrl(this).isEmpty()
                    ? t("حُفظ", "Saved")
                    : t("صيغة وكيل غير صالحة، لن يُستخدم", "Invalid proxy format; it will not be used"),
                    Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams pslp = new LinearLayout.LayoutParams(-2, -2);
        pslp.topMargin = dp(8);
        proxyBox.addView(proxySave, pslp);
        card.addView(proxyBox);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.topMargin = dp(16);
        body.addView(card, clp);

        LinearLayout about = col();
        about.setBackground(Ui.card(this, th, 24));
        about.setPadding(dp(18), dp(16), dp(18), dp(16));
        about.addView(tx(t("سيل — Sayl 0.7.0", "Sayl 0.7.0"), 16, th.ink, true));
        TextView legal = tx(ar ? Sayl.LEGAL_AR : Sayl.LEGAL_EN, 13, th.muted, false);
        legal.setPadding(0, dp(8), 0, dp(8));
        about.addView(legal);
        about.addView(tx(t("الحفظ في Downloads/Sayl باسم عنوان الفيديو الحقيقي. شيفرة حرة GPL-3.0-or-later، بُنيت بوكيل ذكاء اصطناعي بمراجعة بشرية.",
                "Saved to Downloads/Sayl with the real video title. Free software GPL-3.0-or-later, built by an AI agent with human review."),
                13, th.faint, false));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
        alp.topMargin = dp(14);
        body.addView(about, alp);
        return pageScroll(body);
    }

    // ---------- المعاينة والورقة السفلية ----------
    private void probe() {
        String url;
        try { url = Sayl.validateUrl(this, urlInput.getText().toString()); }
        catch (Sayl.Refused e) {
            urlInput.setError(e.getMessage());
            urlInput.requestFocus();
            urlInput.announceForAccessibility(e.getMessage());
            return;
        }
        resetProbe();
        String kind = Sayl.detectKind(url);
        if (optQuick) { enqueue(url); return; }
        if (!"media".equals(kind)) {
            probed = true;
            showSimpleSheet(url, kind);
            return;
        }
        final int gen = ++probeGen;
        final String probeUrl = Sayl.normalizeYouTube(url);
        showLoadingSheet();
        new Thread(() -> {
            // سلسلة متتابعة: عملاء استخراج بديلة حتى تنجح المعاينة بصيغ حقيقية،
            // لا محاولة واحدة ثم ورقة خطأ. وكيل المستخدم وجلسة تأكيده داخل كل محاولة.
            String lastErr = "";
            java.io.File jar = null;
            try { if (Sayl.sessionFor(probeUrl)) jar = Sayl.cookieJar(this); } catch (Exception ignored) {}
            int attempts = Sayl.isYouTube(probeUrl) ? Sayl.YT_CLIENTS.length : 1;
            for (int a = 0; a < attempts; a++) {
                if (gen != probeGen) return;
                final int att = a;
                handler.post(() -> { if (gen == probeGen) updateLoadingAttempt(att, attempts); });
                try {
                    YoutubeDL.getInstance().init(this);
                    YoutubeDLRequest req = new YoutubeDLRequest(probeUrl);
                    req.addOption("--no-playlist");
                    Sayl.applyAttempt(this, req, probeUrl, a, jar);
                    VideoInfo info = YoutubeDL.getInstance().getInfo(req);
                    if (info == null || info.getFormats() == null || info.getFormats().isEmpty())
                        throw new Exception("no formats from this client");
                    if (jar != null) jar.delete();
                    Bitmap thumb = fetchThumb(info.getThumbnail());
                    handler.post(() -> { if (gen == probeGen) showProbeSheet(probeUrl, info, thumb); });
                    return;
                } catch (Exception e) {
                    lastErr = String.valueOf(e.getMessage());
                }
            }
            if (jar != null) jar.delete();
            final String err = lastErr;
            handler.post(() -> {
                if (gen != probeGen) return;
                probed = true;
                showErrorSheet(probeUrl, err);
            });
        }).start();
    }

    private Bitmap fetchThumb(String u) {
        if (u == null || u.isEmpty()) return null;
        try {
            URL url = new URL(u);
            if (!"https".equals(url.getProtocol())) return null;
            if (Sayl.isPrivateHost(url.getHost())) return null;
            HttpURLConnection c = (HttpURLConnection) url.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(8000); c.setReadTimeout(8000);
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream()) {
                java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                int n;
                while ((n = in.read(chunk)) > 0) {
                    buf.write(chunk, 0, n);
                    if (buf.size() > 2_000_000) return null; // حد بايتات ضد OOM
                }
                byte[] data = buf.toByteArray();
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(data, 0, data.length, o);
                o.inSampleSize = Math.max(1, Math.max(o.outWidth, o.outHeight) / 640);
                o.inJustDecodeBounds = false;
                return BitmapFactory.decodeByteArray(data, 0, data.length, o);
            }
        } catch (Exception e) { return null; }
    }

    private static long sizeOf(VideoFormat f) {
        long s = f.getFileSize();
        return s > 0 ? s : f.getFileSizeApproximate();
    }

    private LinearLayout sheetBase() {
        if (sheet != null && sheet.isShowing()) sheet.dismiss();
        sheet = new Dialog(this);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = col();
        GradientDrawable bgd = new GradientDrawable();
        bgd.setColor(th.surface);
        bgd.setCornerRadii(new float[]{dp(28), dp(28), dp(28), dp(28), 0, 0, 0, 0});
        panel.setBackground(bgd);
        panel.setLayoutDirection(ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        View handle = new View(this);
        handle.setBackground(Ui.pill(this, th.line, 0));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(44), dp(5));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.topMargin = dp(10);
        hlp.bottomMargin = dp(6);
        panel.addView(handle, hlp);
        return panel;
    }

    private void presentSheet(LinearLayout panel) {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        panel.setPadding(dp(20), 0, dp(20), dp(20));
        sv.addView(panel);
        if (stickyCta != null && stickyCta.getParent() == panel) {
            panel.removeView(stickyCta);
            LinearLayout root = col();
            GradientDrawable rootBg = new GradientDrawable();
            rootBg.setColor(th.surface);
            rootBg.setCornerRadii(new float[]{dp(28), dp(28), dp(28), dp(28), 0, 0, 0, 0});
            root.setBackground(rootBg);
            root.setClipToOutline(true);
            root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
            LinearLayout bar = col();
            bar.setPadding(dp(20), dp(10), dp(20), dp(16));
            bar.addView(stickyCta);
            root.addView(bar);
            sheet.setContentView(root);
        } else {
            sheet.setContentView(sv);
        }
        stickyCta = null;
        Window w = sheet.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            w.setWindowAnimations(android.R.style.Animation_Dialog);
        }
        sheet.show();
    }

    private void showLoadingSheet() {
        LinearLayout panel = sheetBase();
        panel.addView(tx(t("جارٍ فحص الرابط…", "Checking link…"), 17, th.ink, true));
        TextView sub = tx(t("نجلب العنوان والصورة والصيغ بأحجامها",
                "Fetching title, thumbnail and formats with sizes"), 13, th.faint, false);
        sub.setPadding(0, dp(6), 0, dp(10));
        loadingSub = sub;
        panel.addView(sub);
        android.widget.ProgressBar spin = new android.widget.ProgressBar(this);
        spin.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(th.gold));
        panel.addView(spin, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView cancel = chip(t("إلغاء الفحص", "Cancel check"), false,
                v -> { probeGen++; sheet.dismiss(); });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.topMargin = dp(12);
        panel.addView(cancel, clp);
        panel.announceForAccessibility(t("جارٍ فحص الرابط", "Checking link"));
        presentSheet(panel);
    }

    private TextView loadingSub;
    private void updateLoadingAttempt(int att, int total) {
        if (loadingSub != null && total > 1)
            loadingSub.setText(t("محاولة ", "Attempt ") + (att + 1) + "/" + total
                    + t(" — عملاء استخراج بديلة حتى تنجح المعاينة", " — alternate extraction clients until preview succeeds"));
    }

    private void showSimpleSheet(String url, String kind) {
        LinearLayout panel = sheetBase();
        boolean torrent = "torrent".equals(kind);
        panel.addView(tx(torrent ? t("تورنت", "Torrent") : t("ملف مباشر", "Direct file"),
                19, th.ink, true));
        TextView sub = tx(torrent
                ? t("لا يمكن حجب عنوان IP؛ يظهر للأقران والمتعقّبات حتمًا.",
                    "Your IP cannot be hidden; peers and trackers necessarily see it.")
                : t("سيظهر الحجم والسرعة والمتبقي أثناء التحميل.",
                    "Size, speed and remaining will show while downloading."),
                14, torrent ? th.danger : th.muted, torrent);
        sub.setPadding(0, dp(8), 0, dp(14));
        panel.addView(sub);
        panel.addView(ctaButton(t("تنزيل", "Download"), v -> { sheet.dismiss(); enqueue(url); }));
        presentSheet(panel);
    }

    private void showErrorSheet(String url, String raw) {
        String confirm = Sayl.classifyConfirm(raw);
        LinearLayout panel = sheetBase();
        if (confirm != null) {
            panel.addView(tx(t("الموقع يطلب تأكيدًا إضافيًا", "The site asks for extra confirmation"),
                    18, th.ink, true));
            String why = switch (confirm) {
                case "bot" -> t("يطلب الموقع إثبات أنك لست روبوتًا (كابتشا أو فحص مرور). سيل لا يتجاوز هذه الحماية ولا يحلّها عنك.",
                        "The site wants proof you are not a bot (captcha/traffic check). Sayl does not bypass or solve it for you.");
                case "age" -> t("يطلب الموقع تأكيدًا إضافيًا قبل العرض. سيل بلا قيود عمرية ولا يستخرج كوكيز متصفحك.",
                        "The site asks for extra confirmation before viewing. Sayl has no age gates and extracts no browser cookies.");
                case "login" -> t("يطلب الموقع تسجيل دخول بحسابك. سيل لا يستخرج كوكيز المتصفح ولا يحفظ كلمة مرورك.",
                        "The site requires signing in with your account. Sayl extracts no browser cookies and stores no password.");
                case "unavailable" -> t("المحتوى غير متاح من هذا الاتصال أو المنطقة أو حُذف/خُصّص. جرّبنا العملاء البديلة؛ قد يفتحه تأكيدك بحسابك أو وكيل VPN تفعّله في المزيد.",
                        "Content is unavailable from this connection/region, or was removed/made private. We tried alternate clients; confirming with your account or a VPN proxy you enable in More may open it.");
                default -> t("رفض الموقع الطلب (403). قد يحتاج فتح الصفحة أولًا أو الانتظار.",
                        "The site refused the request (403). Opening the page first or waiting may help.");
            };
            TextView sub = tx(why + t(" جرّبنا عملاء الاستخراج البديلة كلها. أتمم التأكيد بنفسك داخل سيل، وبموافقتك الصريحة نستخدم جلستك لهذا الرابط فقط، في الذاكرة لا على القرص.",
                    " We tried every alternate extraction client. Confirm yourself inside Sayl; with your explicit consent we use your session for this link only, in memory, never on disk."),
                    14, th.muted, false);
            sub.setPadding(0, dp(8), 0, dp(14));
            panel.addView(sub);
            panel.addView(ctaButton(t("تأكيد داخل سيل", "Confirm inside Sayl"), v -> {
                sheet.dismiss();
                showConfirmWebView(url);
            }));
            TextView retry = ctaButton(t("محاولة التنزيل مباشرة", "Try downloading directly"), v -> {
                sheet.dismiss(); enqueue(url);
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.topMargin = dp(10);
            panel.addView(retry, rlp);
        } else {
            panel.addView(tx(t("تعذّرت المعاينة", "Preview failed"), 18, th.ink, true));
            TextView sub = tx(Sayl.friendlyError(this, raw)
                    + t(" — يمكنك المحاولة المباشرة.", " — you can try directly."),
                    14, th.muted, false);
            sub.setPadding(0, dp(8), 0, dp(14));
            panel.addView(sub);
            panel.addView(ctaButton(t("محاولة التنزيل مباشرة", "Try downloading directly"),
                    v -> { sheet.dismiss(); enqueue(url); }));
        }
        presentSheet(panel);
    }

    /** تأكيد داخل التطبيق: متصفح مضمّن يتممه المستخدم بنفسه، ولا جلسة تُستخدم إلا بضغطته الصريحة. */
    private void showConfirmWebView(String url) {
        Dialog d = new Dialog(this);
        LinearLayout root = col();
        root.setBackgroundColor(th.bg);
        root.setLayoutDirection(ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        TextView head = tx(t("أتمم التأكيد بنفسك، ثم اضغط الزر أسفل",
                "Complete the confirmation yourself, then tap the button below"), 15, th.ink, true);
        head.setPadding(dp(18), dp(16), dp(18), dp(8));
        root.addView(head);
        android.webkit.WebView wv = new android.webkit.WebView(this);
        wv.getSettings().setJavaScriptEnabled(true);
        wv.getSettings().setDomStorageEnabled(true);
        android.webkit.CookieManager.getInstance().setAcceptCookie(true);
        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true);
        wv.setWebViewClient(new android.webkit.WebViewClient());
        root.addView(wv, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView done = ctaButton(t("أتممت — استخدم جلستي لهذا الرابط فقط",
                "Done — use my session for this link only"), v -> {
            String host = Sayl.hostOf(url);
            String cookie = android.webkit.CookieManager.getInstance().getCookie("https://" + host);
            if (cookie == null || cookie.isEmpty())
                cookie = android.webkit.CookieManager.getInstance().getCookie(url);
            if (cookie != null && !cookie.isEmpty()) {
                Sayl.sessionCookie = cookie;
                Sayl.sessionUrl = Sayl.normalizeYouTube(url);
                Sayl.sessionUntil = System.currentTimeMillis() + 30 * 60_000L;
            }
            // مسح مخزن المتصفح المضمّن فعلًا: لا جلسة باقية على القرص بعد الالتقاط
            android.webkit.CookieManager.getInstance().removeAllCookies(null);
            android.webkit.WebStorage.getInstance().deleteAllData();
            wv.clearCache(true);
            wv.destroy();
            d.dismiss();
            probed = false;
            if (urlInput != null) urlInput.setText(url);
            probe();
        });
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, -2);
        dlp.setMargins(dp(18), dp(10), dp(18), dp(16));
        root.addView(done, dlp);
        d.setOnDismissListener(x -> { try { wv.destroy(); } catch (Exception ignored) {} });
        d.setContentView(root);
        Window w = d.getWindow();
        if (w != null) w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        d.show();
        wv.loadUrl(url);
    }

    private void showProbeSheet(String url, VideoInfo info, Bitmap thumb) {
        probed = true;
        selTitle = info.getTitle() == null ? "" : info.getTitle();
        LinearLayout panel = sheetBase();
        LinearLayout head = row();
        FrameLayout thumbBox = new FrameLayout(this);
        thumbBox.setBackground(Ui.pill(this, th.surface2, 0));
        thumbBox.setClipToOutline(true);
        thumbBox.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if (thumb != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(thumb);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumbBox.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        } else {
            ImageView iv = icon(Ui.Icon.FILM, th.muted, 30);
            thumbBox.addView(iv, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
        }
        head.addView(thumbBox, new LinearLayout.LayoutParams(dp(112), dp(64)));
        LinearLayout ht = col();
        ht.setPadding(dp(14), 0, dp(14), 0);
        TextView title = tx(selTitle, 16, th.ink, true);
        title.setMaxLines(3);
        Ui.heading(title);
        ht.addView(title);
        int d = info.getDuration();
        ht.addView(tx((info.getUploader() == null ? Sayl.hostOf(url) : info.getUploader())
                + (d > 0 ? "  •  " + String.format(Locale.US, "%d:%02d", d / 60, d % 60) : ""),
                13, th.muted, false));
        head.addView(ht, new LinearLayout.LayoutParams(0, -2, 1));
        panel.addView(head);

        Map<Integer, VideoFormat> vids = new LinkedHashMap<>();
        Map<String, VideoFormat> auds = new LinkedHashMap<>();
        long bestAudioSize = 0;
        for (VideoFormat f : info.getFormats()) {
            boolean hasV = f.getVcodec() != null && !"none".equals(f.getVcodec());
            boolean hasA = f.getAcodec() != null && !"none".equals(f.getAcodec());
            if (hasV && f.getHeight() > 0) {
                VideoFormat cur = vids.get(f.getHeight());
                if (cur == null || sizeOf(f) > sizeOf(cur)) vids.put(f.getHeight(), f);
            } else if (hasA && !hasV) {
                String ext = f.getExt() == null ? "" : f.getExt().toLowerCase(Locale.ROOT);
                String key = ext.contains("opus") || "webm".equals(ext) ? "opus"
                        : ext.contains("m4a") || ext.contains("mp4") ? "m4a" : ext;
                VideoFormat cur = auds.get(key);
                if (cur == null || sizeOf(f) > sizeOf(cur)) auds.put(key, f);
                if (sizeOf(f) > bestAudioSize) bestAudioSize = sizeOf(f);
            }
        }
        List<Integer> heights = new ArrayList<>(vids.keySet());
        heights.sort((a, b) -> b - a);
        final long audioSize = bestAudioSize;
        if (!selAudioOnly && selFormatId.isEmpty() && !heights.isEmpty()) {
            int pick = heights.get(heights.size() - 1);
            for (int h : heights) if (h <= 1080) { pick = h; break; }
            VideoFormat f = vids.get(pick);
            selFormatId = f.getFormatId();
            selSize = sizeOf(f) + audioSize;
        }

        // مجزأ فيديو/صوت يُحدَّث في مكانه: لا إعادة إنشاء حوار ولا فقدان تركيز
        LinearLayout seg = row();
        seg.setBackground(Ui.pill(this, th.surface2, 0));
        seg.setPadding(dp(5), dp(5), dp(5), dp(5));
        TextView vMode = tx(t("فيديو", "Video"), 15, th.muted, true);
        TextView aMode = tx(t("صوت فقط", "Audio only"), 15, th.muted, true);
        for (TextView m : new TextView[]{vMode, aMode}) {
            m.setGravity(Gravity.CENTER);
            m.setPadding(0, dp(12), 0, dp(12));
            m.setMinHeight(dp(48));
            Ui.ripple(m, th);
        }
        Ui.a11y(vMode, t("فيديو", "Video"), !selAudioOnly);
        Ui.a11y(aMode, t("صوت فقط", "Audio only"), selAudioOnly);
        seg.addView(vMode, new LinearLayout.LayoutParams(0, -2, 1));
        seg.addView(aMode, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = dp(16);
        panel.addView(seg, slp);

        LinearLayout videoBox = col();
        LinearLayout audioBox = col();
        panel.addView(videoBox);
        panel.addView(audioBox);

        // جودات
        TextView qh = tx(t("الجودة", "Quality"), 15, th.ink, true);
        Ui.heading(qh);
        qh.setPadding(0, dp(16), 0, dp(8));
        videoBox.addView(qh);
        List<LinearLayout> qCells = new ArrayList<>();
        List<TextView> qLabels = new ArrayList<>();
        LinearLayout grid = col();
        LinearLayout grow = null;
        for (int i = 0; i < heights.size(); i++) {
            if (i % 3 == 0) { grow = row(); grid.addView(grow); }
            int h = heights.get(i);
            VideoFormat f = vids.get(h);
            long total = sizeOf(f) + audioSize;
            LinearLayout cell = col();
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(dp(6), dp(12), dp(6), dp(12));
            cell.setMinimumHeight(dp(64));
            TextView q = tx(h + "p", 16, th.ink, true);
            q.setGravity(Gravity.CENTER);
            q.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            TextView sz = tx(Sayl.fmtBytes(total), 12, th.muted, false);
            sz.setGravity(Gravity.CENTER);
            sz.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            cell.addView(q);
            cell.addView(sz);
            Ui.ripple(cell, th);
            qCells.add(cell);
            qLabels.add(q);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            grow.addView(cell, lp);
        }
        videoBox.addView(grid);
        TextView ch = tx(t("الحاوية", "Container"), 15, th.ink, true);
        Ui.heading(ch);
        ch.setPadding(0, dp(14), 0, dp(8));
        videoBox.addView(ch);
        LinearLayout crow = row();
        List<TextView> contChips = new ArrayList<>();
        for (String cont : new String[]{"mp4", "webm", "mkv"}) {
            TextView c = chip(cont.toUpperCase(Locale.ROOT), cont.equals(selContainer), null);
            contChips.add(c);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(dp(4), 0, dp(4), 0);
            crow.addView(c, lp);
        }
        videoBox.addView(crow);

        // صوت
        TextView ah = tx(t("التنسيق", "Format"), 15, th.ink, true);
        Ui.heading(ah);
        ah.setPadding(0, dp(16), 0, dp(8));
        audioBox.addView(ah);
        String[][] opts = {{"opus", "Opus"}, {"m4a", "M4A"}, {"mp3", "MP3"}};
        List<LinearLayout> aRows = new ArrayList<>();
        List<TextView> aLabels = new ArrayList<>();
        List<TextView> aRadios = new ArrayList<>();
        long[] aSizes = new long[opts.length];
        for (int i = 0; i < opts.length; i++) {
            String[] o = opts[i];
            VideoFormat f = auds.get(o[0]);
            long sz = f != null ? sizeOf(f) : ("mp3".equals(o[0]) && d > 0 ? d * 40000L : 0);
            aSizes[i] = sz;
            String note = "opus".equals(o[0]) ? t("البث الأصلي · Opus", "Original stream · Opus")
                    : "m4a".equals(o[0]) ? t("البث الأصلي · AAC", "Original stream · AAC")
                    : t("يعمل في كل مكان", "Works everywhere");
            LinearLayout r = row();
            r.setPadding(dp(16), dp(13), dp(16), dp(13));
            r.setMinimumHeight(dp(64));
            LinearLayout texts = col();
            TextView lab = tx(o[1], 16, th.ink, true);
            lab.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            TextView nt = tx(note, 12, th.muted, false);
            nt.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            texts.addView(lab);
            texts.addView(nt);
            r.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
            TextView szTv = tx(Sayl.fmtBytes(sz), 14, th.muted, true);
            szTv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            r.addView(szTv);
            FrameLayout radio = new FrameLayout(this);
            radio.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            TextView dot = tx("", 14, th.onGold, true);
            dot.setGravity(Gravity.CENTER);
            radio.addView(dot, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(dp(30), dp(48));
            rlp.setMarginStart(dp(10));
            r.addView(radio, rlp);
            Ui.ripple(r, th);
            aRows.add(r);
            aLabels.add(lab);
            aRadios.add(dot);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(8);
            audioBox.addView(r, lp);
        }

        TextView meta = tx(t("الحفظ في Downloads/Sayl • المسار الصوتي: افتراضي",
                "Save to Downloads/Sayl • Audio track: default"), 12, th.muted, false);
        meta.setPadding(0, dp(14), 0, dp(12));
        panel.addView(meta);
        TextView cta = ctaButton("", v -> { sheet.dismiss(); enqueue(url); });
        panel.addView(cta);
        stickyCta = cta;
        TextView legal = tx(t("حمّل فقط ما تملك حق تحميله.", "Download only what you have the right to."),
                12, th.muted, false);
        legal.setGravity(Gravity.CENTER);
        legal.setPadding(0, dp(10), 0, 0);
        panel.addView(legal);

        Runnable[] refresh = new Runnable[1];
        refresh[0] = () -> {
            vMode.setTextColor(selAudioOnly ? th.muted : th.onGold);
            aMode.setTextColor(selAudioOnly ? th.onGold : th.muted);
            vMode.setBackground(selAudioOnly ? null : Ui.goldGradient(this, th));
            aMode.setBackground(selAudioOnly ? Ui.goldGradient(this, th) : null);
            Ui.a11y(vMode, t("فيديو", "Video"), !selAudioOnly);
            Ui.a11y(aMode, t("صوت فقط", "Audio only"), selAudioOnly);
            videoBox.setVisibility(selAudioOnly ? View.GONE : View.VISIBLE);
            audioBox.setVisibility(selAudioOnly ? View.VISIBLE : View.GONE);
            for (int i = 0; i < heights.size(); i++) {
                int h = heights.get(i);
                VideoFormat f = vids.get(h);
                long total = sizeOf(f) + audioSize;
                boolean sel = f.getFormatId().equals(selFormatId);
                qCells.get(i).setBackground(sel ? Ui.selBg(this, th) : Ui.card(this, th, 18));
                qLabels.get(i).setTextColor(sel ? th.gold : th.ink);
                Ui.a11y(qCells.get(i), h + "p، " + Sayl.fmtBytes(total), sel);
                Ui.role(qCells.get(i), "android.widget.RadioButton", sel, sel);
            }
            String[] conts = {"mp4", "webm", "mkv"};
            for (int i = 0; i < conts.length; i++) {
                boolean sel = conts[i].equals(selContainer);
                TextView c = contChips.get(i);
                c.setTextColor(sel ? th.gold : th.muted);
                c.setBackground(sel ? Ui.selBg(this, th) : Ui.pill(this, th.surface, th.line));
                Ui.a11y(c, conts[i].toUpperCase(Locale.ROOT), sel);
                Ui.role(c, "android.widget.RadioButton", sel, sel);
            }
            for (int i = 0; i < opts.length; i++) {
                boolean sel = opts[i][0].equals(selAudio);
                if (sel && selAudioOnly) selSize = aSizes[i];
                aRows.get(i).setBackground(sel ? Ui.selBg(this, th) : Ui.card(this, th, 18));
                aLabels.get(i).setTextColor(sel ? th.gold : th.ink);
                aRadios.get(i).setText(sel ? "✓" : "");
                aRadios.get(i).setBackground(Ui.pill(this, sel ? th.gold : th.surface2,
                        sel ? 0 : th.line));
                Ui.a11y(aRows.get(i), opts[i][1] + "، " + Sayl.fmtBytes(aSizes[i]), sel);
                Ui.role(aRows.get(i), "android.widget.RadioButton", sel, sel);
            }
            String label = selAudioOnly
                    ? t("تنزيل ", "Download ") + selAudio.toUpperCase(Locale.ROOT)
                            + " · " + Sayl.fmtBytes(selSize)
                    : t("تنزيل ", "Download ")
                            + (heights.isEmpty() ? "" : heightOf(vids, selFormatId) + "p · ")
                            + Sayl.fmtBytes(selSize);
            cta.setText(label);
            Ui.a11y(cta, label, null);
        };
        vMode.setOnClickListener(v -> {
            selAudioOnly = false;
            if (selFormatId.isEmpty() && !heights.isEmpty()) {
                int pick = heights.get(heights.size() - 1);
                for (int h : heights) if (h <= 1080) { pick = h; break; }
                VideoFormat f = vids.get(pick);
                selFormatId = f.getFormatId();
                selSize = sizeOf(f) + audioSize;
            }
            refresh[0].run();
        });
        aMode.setOnClickListener(v -> { selAudioOnly = true; refresh[0].run(); });
        for (int i = 0; i < heights.size(); i++) {
            int h = heights.get(i);
            VideoFormat f = vids.get(h);
            long total = sizeOf(f) + audioSize;
            qCells.get(i).setOnClickListener(v -> {
                selFormatId = f.getFormatId(); selSize = total; refresh[0].run();
            });
        }
        String[] conts = {"mp4", "webm", "mkv"};
        for (int i = 0; i < conts.length; i++) {
            String cont = conts[i];
            contChips.get(i).setOnClickListener(v -> { selContainer = cont; refresh[0].run(); });
        }
        for (int i = 0; i < opts.length; i++) {
            String key = opts[i][0];
            long sz = aSizes[i];
            aRows.get(i).setOnClickListener(v -> { selAudio = key; selSize = sz; refresh[0].run(); });
        }
        refresh[0].run();
        presentSheet(panel);
        panel.announceForAccessibility(t("المعاينة جاهزة، اختر الصيغة", "Preview ready, pick a format"));
    }

    private int heightOf(Map<Integer, VideoFormat> vids, String formatId) {
        for (Map.Entry<Integer, VideoFormat> e : vids.entrySet())
            if (e.getValue().getFormatId().equals(formatId)) return e.getKey();
        return 0;
    }

    private void enqueue(String url) {
        Sayl.Job job = new Sayl.Job();
        job.id = UUID.randomUUID().toString();
        job.url = url;
        job.kind = Sayl.detectKind(url);
        job.quality = selAudioOnly ? "audio" : "best";
        job.formatId = selAudioOnly ? "" : selFormatId;
        job.container = selContainer;
        job.audioFormat = selAudio;
        job.title = selTitle;
        job.sizeBytes = selSize;
        job.playlist = optPlaylist;
        job.subtitles = optSubs;
        job.thumbnail = optThumb;
        job.useSession = Sayl.sessionFor(url);
        job.status = "queued"; job.error = ""; job.output = "";
        job.created = System.currentTimeMillis();
        Sayl.upsert(this, job);
        if (urlInput != null) urlInput.setText("");
        resetProbe();
        DownloadService.start(this);
        tab = 1;
        showTab();
        Toast.makeText(this, t("بدأ التنزيل", "Download started"), Toast.LENGTH_SHORT).show();
    }

    // ---------- تحديث حي بلا زحف ----------
    private int navRunning = -1;
    private final java.util.Map<String, String> prevStatus = new java.util.HashMap<>();

    private String statsLine(Sayl.Job j) {
        long remain = j.sizeBytes > 0 ? Math.max(0, j.sizeBytes - j.downloadedBytes) : 0;
        return "\u2066" + Sayl.fmtBytes(j.downloadedBytes) + " / " + Sayl.fmtBytes(j.sizeBytes) + "\u2069"
                + "   " + t("السرعة ", "speed ") + Sayl.fmtSpeed(j.speedBps)
                + "   " + t("المتبقي ", "left ") + Sayl.fmtBytes(remain)
                + "   " + t("الوقت ", "eta ") + Sayl.fmtEta(j.etaSec);
    }

    private void updateCardsInPlace(List<Sayl.Job> jobs) {
        for (LinearLayout box : new LinearLayout[]{activeBox, recentBox, jobsBox}) {
            if (box == null) continue;
            for (int i = 0; i < box.getChildCount(); i++) {
                View card = box.getChildAt(i);
                Object tag = card.getTag();
                if (!(tag instanceof String)) continue;
                for (Sayl.Job j : jobs) {
                    if (!j.id.equals(tag)) continue;
                    View ring = card.findViewWithTag("ring");
                    if (ring instanceof Ui.Ring) ((Ui.Ring) ring).setPercent(j.progress);
                    View stats = card.findViewWithTag("stats");
                    if (stats instanceof TextView) ((TextView) stats).setText(statsLine(j));
                }
            }
        }
    }
    private void refreshDynamic() {
        int running = 0;
        for (Sayl.Job j : Sayl.loadJobs(this)) if ("running".equals(j.status)) running++;
        if (running != navRunning) { navRunning = running; buildNav(); }
        List<Sayl.Job> jobs = Sayl.loadJobs(this);
        // إعلان الاكتمال/الفشل فقط، لا كل نسبة
        for (Sayl.Job j : jobs) {
            String prev = prevStatus.get(j.id);
            if (prev != null && !prev.equals(j.status)
                    && ("done".equals(j.status) || "failed".equals(j.status))
                    && content != null)
                content.announceForAccessibility(statusText(j.status) + ": "
                        + (j.title == null || j.title.isEmpty() ? Sayl.hostOf(j.url) : j.title));
            prevStatus.put(j.id, j.status);
        }
        StringBuilder sig = new StringBuilder(tab + filter);
        for (Sayl.Job j : jobs)
            sig.append(j.id).append(j.status).append(j.output).append(j.error).append(';');
        if (sig.toString().equals(jobsSig)) {
            updateCardsInPlace(jobs); // تقدم فقط: تحديث الحلقة والأرقام دون هدم البطاقة أو فقدان تركيز
            return;
        }
        jobsSig = sig.toString();
        int scrollY = mainScroll != null ? mainScroll.getScrollY() : 0;
        if (tab == 0) {
            if (activeBox != null) {
                activeBox.removeAllViews();
                for (Sayl.Job j : jobs)
                    if ("running".equals(j.status)) {
                        TextView h = tx(t("جارٍ الآن", "Downloading now"), 17, th.ink, true);
                        h.setPadding(0, dp(20), 0, dp(8));
                        activeBox.addView(h);
                        activeBox.addView(jobCard(j));
                        break;
                    }
            }
            if (recentBox != null) {
                recentBox.removeAllViews();
                if (jobs.isEmpty()) {
                    recentBox.addView(emptyState());
                } else {
                    int shown = 0;
                    for (int i = jobs.size() - 1; i >= 0 && shown < 3; i--, shown++)
                        recentBox.addView(jobCard(jobs.get(i)));
                }
            }
        } else if (tab == 1 && jobsBox != null) {
            jobsBox.removeAllViews();
            boolean any = false;
            for (int i = jobs.size() - 1; i >= 0; i--) {
                Sayl.Job j = jobs.get(i);
                if (!"all".equals(filter) && !filter.equals(j.status)
                        && !("failed".equals(filter) && "cancelled".equals(j.status))) continue;
                any = true;
                jobsBox.addView(jobCard(j));
            }
            if (!any) jobsBox.addView(emptyState());
        }
        if (mainScroll != null && scrollY > 0)
            mainScroll.post(() -> mainScroll.scrollTo(0, scrollY));
    }

    private LinearLayout emptyState() {
        LinearLayout e = col();
        e.setGravity(Gravity.CENTER_HORIZONTAL);
        e.setPadding(dp(20), dp(28), dp(20), dp(28));
        e.addView(icon(Ui.Icon.WAVE, th.faint, 44));
        TextView t1 = tx(t("لا تنزيلات بعد", "No downloads yet"), 16, th.ink, true);
        t1.setPadding(0, dp(12), 0, dp(4));
        e.addView(t1);
        e.addView(tx(t("الصق رابطًا في الرئيسية وابدأ أول سيل",
                "Paste a link on Home and start your first Sayl"), 13, th.faint, false));
        return e;
    }

    private LinearLayout jobCard(Sayl.Job j) {
        LinearLayout card = col();
        card.setTag(j.id);
        card.setBackground(Ui.card(this, th, 22));
        card.setElevation(dp(2));
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        card.setLayoutParams(lp);

        LinearLayout top = row();
        FrameLayout tile = new FrameLayout(this);
        tile.setBackground(Ui.pill(this, th.surface2, 0));
        int kindIcon = "torrent".equals(j.kind) ? Ui.Icon.MAGNET
                : "file".equals(j.kind) ? Ui.Icon.FILE
                : "audio".equals(j.quality) ? Ui.Icon.MUSIC : Ui.Icon.FILM;
        ImageView iv = icon(kindIcon, th.emerald, 24);
        tile.addView(iv, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        top.addView(tile, new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout texts = col();
        texts.setPadding(dp(12), 0, dp(12), 0);
        String title = j.title != null && !j.title.isEmpty() ? j.title
                : j.output != null && !j.output.isEmpty() ? j.output : Sayl.hostOf(j.url);
        TextView tt = tx(title, 15, th.ink, true);
        tt.setMaxLines(2);
        texts.addView(tt);
        texts.addView(tx(statusText(j.status) + "  •  " + Sayl.hostOf(j.url), 12, th.muted, false));
        top.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        if ("running".equals(j.status) || "queued".equals(j.status)) {
            Ui.Ring ring = new Ui.Ring(this, th);
            ring.setTag("ring");
            ring.setContentDescription(t("التقدم ", "Progress ") + j.progress + "%");
            ring.setStateDescription(j.progress + "%");
            ring.setPercent(j.progress);
            top.addView(ring, new LinearLayout.LayoutParams(dp(54), dp(54)));
        } else if ("done".equals(j.status)) {
            top.addView(icon(Ui.Icon.CHECK, th.ok, 26));
        } else {
            top.addView(icon(Ui.Icon.ALERT, th.danger, 24));
        }
        card.addView(top);

        if ("running".equals(j.status) || "queued".equals(j.status)) {
            TextView stats = tx(statsLine(j), 13, th.muted, true);
            stats.setTag("stats");
            stats.setPadding(0, dp(10), 0, 0);
            card.addView(stats);
        }
        if ("done".equals(j.status) && j.output != null && !j.output.isEmpty()) {
            TextView out = tx(j.output + "  •  " + Sayl.fmtBytes(j.sizeBytes), 13, th.ok, false);
            out.setPadding(0, dp(8), 0, 0);
            card.addView(out);
        }
        if (j.error != null && !j.error.isEmpty()) {
            TextView err = tx(j.error, 13, th.danger, false);
            err.setPadding(0, dp(8), 0, 0);
            card.addView(err);
        }

        LinearLayout actions = row();
        actions.setPadding(0, dp(12), 0, 0);
        if ("done".equals(j.status) && j.output != null && !j.output.isEmpty()) {
            TextView play = tx(t("تشغيل", "Play"), 14, th.onGold, true);
            play.setGravity(Gravity.CENTER);
            play.setBackground(Ui.goldGradient(this, th));
            play.setPadding(dp(18), dp(12), dp(18), dp(12));
            play.setMinHeight(dp(48));
            Ui.a11y(play, t("تشغيل ", "Play ") + title, null);
            Ui.ripple(play, th);
            play.setOnClickListener(v -> startActivity(new Intent(this, PlayerActivity.class)
                    .putExtra("name", j.output)));
            actions.addView(play);
        }
        if ("failed".equals(j.status) || "cancelled".equals(j.status)) {
            TextView retry = chip(t("استئناف", "Resume"), true, v -> {
                j.status = "queued"; j.error = "";
                Sayl.upsert(this, j);
                DownloadService.start(this);
                jobsSig = "";
                refreshDynamic();
            });
            actions.addView(retry);
        }
        if ("queued".equals(j.status) || "running".equals(j.status)) {
            TextView cancel = chip(t("إلغاء", "Cancel"), false, v -> {
                startService(new Intent(this, DownloadService.class)
                        .setAction(DownloadService.ACTION_CANCEL).putExtra(DownloadService.EXTRA_ID, j.id));
                handler.postDelayed(() -> { jobsSig = ""; refreshDynamic(); }, 600);
            });
            actions.addView(cancel);
        }
        View spacer = new View(this);
        actions.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
        actions.addView(iconBtn(Ui.Icon.TRASH, th.muted, th.surface2,
                t("حذف من القائمة", "Remove"), v ->
                    new AlertDialog.Builder(this, th.dark ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert)
                            .setTitle(t("حذف من القائمة؟", "Remove from list?"))
                            .setMessage(t("يبقى الملف المنزّل في Downloads/Sayl.",
                                    "The downloaded file stays in Downloads/Sayl."))
                            .setPositiveButton(t("حذف", "Remove"), (d, w) -> {
                                List<Sayl.Job> all = Sayl.loadJobs(this);
                                all.removeIf(x -> x.id.equals(j.id));
                                Sayl.saveJobs(this, all);
                                jobsSig = "";
                                refreshDynamic();
                            })
                            .setNegativeButton(t("إلغاء", "Cancel"), null)
                            .show()));
        card.addView(actions);
        return card;
    }

    private String statusText(String s) {
        switch (s) {
            case "queued": return t("في الانتظار", "Queued");
            case "running": return t("جارٍ التنزيل", "Downloading");
            case "done": return t("اكتمل", "Done");
            case "failed": return t("فشل", "Failed");
            case "cancelled": return t("أُلغي", "Cancelled");
            default: return s;
        }
    }
}
