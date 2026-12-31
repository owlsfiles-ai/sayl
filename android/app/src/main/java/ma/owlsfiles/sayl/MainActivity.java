package ma.owlsfiles.sayl;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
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

/** واجهة سيل 0.3: ليلي/نهاري بزر واحد، معاينة وصيغ بأحجامها قبل التنزيل، تباين عالٍ. */
public class MainActivity extends Activity {
    // لوحتان متباينتان WCAG: نص رئيسي >12:1، ثانوي >7:1 في الوضعين
    private boolean dark;
    private int bg, card, ink, muted, accent, onAccent, chip, chipSel, line;
    private EditText urlInput;
    private LinearLayout jobsBox, probeBox;
    private CheckBox playlistBox, subsBox, thumbBox, quickBox;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresher = new Runnable() {
        @Override public void run() { refreshJobs(); handler.postDelayed(this, 1000); }
    };
    // اختيار الصيغة الحالي من المعاينة
    private String selFormatId = "", selContainer = "mp4", selAudio = "m4a", selTitle = "";
    private long selSize = 0;
    private boolean selAudioOnly = false, probed = false;
    private String filter = "all"; // مرشحات مدير التنزيلات: الكل/جارٍ/انتظار/مكتمل/خطأ
    private ScrollView mainScroll;
    private String jobsSig = "";

    private String t(String ar, String en) { return Sayl.t(this, ar, en); }

    private void palette() {
        dark = Sayl.prefs(this).getBoolean(Sayl.KEY_DARK, true);
        if (dark) {
            bg = Color.parseColor("#0B1512"); card = Color.parseColor("#16241E");
            ink = Color.parseColor("#F2F7F3"); muted = Color.parseColor("#B9CDC0");
            accent = Color.parseColor("#F0B93E"); onAccent = Color.parseColor("#1A1200");
            chip = Color.parseColor("#1E3329"); chipSel = Color.parseColor("#0B5C44");
            line = Color.parseColor("#3E5A4C");
        } else {
            bg = Color.parseColor("#F7F4EA"); card = Color.WHITE;
            ink = Color.parseColor("#10201A"); muted = Color.parseColor("#3D5247");
            accent = Color.parseColor("#B97A00"); onAccent = Color.WHITE;
            chip = Color.parseColor("#E4EFE7"); chipSel = Color.parseColor("#0B5C44");
            line = Color.parseColor("#7A9484");
        }
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        palette();
        buildUi();
        handleIntent(getIntent());
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        if (!Sayl.prefs(this).getBoolean(Sayl.KEY_LEGAL, false)) {
            new AlertDialog.Builder(this).setTitle(t("سيل — Sayl", "Sayl"))
                    .setMessage(Sayl.arabic(this) ? Sayl.LEGAL_AR : Sayl.LEGAL_EN)
                    .setPositiveButton(t("فهمت", "Understood"), (d, w) ->
                            Sayl.prefs(this).edit().putBoolean(Sayl.KEY_LEGAL, true).apply()).show();
        }
    }

    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); handleIntent(intent); }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        String shared = null;
        if (Intent.ACTION_SEND.equals(intent.getAction())) shared = intent.getStringExtra(Intent.EXTRA_TEXT);
        else if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null)
            shared = intent.getData().toString();
        if (shared != null && !shared.isBlank()) {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("(https?://\\S+|magnet:\\?\\S+)").matcher(shared);
            urlInput.setText(m.find() ? m.group(1) : shared.trim());
            Toast.makeText(this, t("راجع الرابط ثم افحص الصيغ", "Review the link, then check formats"), Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onResume() { super.onResume(); handler.post(refresher); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(refresher); }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView label(String s, float size, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s); tv.setTextSize(size); tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private GradientDrawable round(int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill); g.setCornerRadius(dp(14));
        if (stroke != 0) g.setStroke(dp(2), stroke);
        return g;
    }

    private Button btn(String s, int fill, int fg, boolean bold) {
        Button b = new Button(this);
        b.setText(s); b.setTextColor(fg); b.setTextSize(16);
        if (bold) b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(round(fill, fill == chip ? line : 0));
        b.setMinHeight(dp(52));
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        return b;
    }

    private Button chipBtn(String s, boolean selected) {
        Button b = btn(s, selected ? chipSel : chip, selected ? Color.WHITE : ink, selected);
        if (selected) b.setBackground(round(chipSel, accent));
        return b;
    }

    private void buildUi() {
        boolean ar = Sayl.arabic(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setLayoutDirection(ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setBackgroundColor(Color.parseColor("#06392B"));
        header.setPadding(dp(16), dp(14), dp(16), dp(14));
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(label(t("سيل — Sayl 🌊", "Sayl 🌊"), 25, Color.parseColor("#F0B93E"), true));
        titles.addView(label(t("الصق الرابط، اختر الصيغة، وانسَه",
                "Paste, pick a format, forget it"), 14, Color.WHITE, false));
        header.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        // زر واحد فقط يبدّل الليلي والنهاري
        Button theme = btn(dark ? "☀" : "🌙", Color.parseColor("#0B5C44"), Color.WHITE, true);
        theme.setContentDescription(t(dark ? "الوضع النهاري" : "الوضع الليلي",
                dark ? "Light mode" : "Dark mode"));
        theme.setOnClickListener(v -> {
            Sayl.prefs(this).edit().putBoolean(Sayl.KEY_DARK, !dark).apply();
            recreate();
        });
        header.addView(theme);
        Button lang = btn(ar ? "English" : "العربية", Color.parseColor("#0B5C44"), Color.WHITE, false);
        lang.setOnClickListener(v -> {
            Sayl.prefs(this).edit().putString(Sayl.KEY_LANG, ar ? "en" : "ar").apply();
            recreate();
        });
        header.addView(lang);
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        mainScroll = scroll;
        scroll.setFillViewport(true); // لا زحف للأعلى: المحتوى يملأ الشاشة دائمًا
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        // مقياس متجاوب: عمود مقروء لا يتمدد بلا حد في اللوحي/الطيّات، وهوامش آمنة في الصغير
        int widthDp = Math.round(getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density);
        int side = widthDp > 840 ? dp((widthDp - 720) / 2)
                : widthDp > 600 ? dp((widthDp - 600) / 2) : dp(16);
        body.setPadding(side, dp(16), side, dp(24));

        urlInput = new EditText(this);
        urlInput.setHint(t("الصق رابط فيديو أو ملف أو مغناطيس تورنت…",
                "Paste a video, file, or magnet link…"));
        urlInput.setTextColor(ink);
        urlInput.setHintTextColor(muted);
        urlInput.setBackground(round(card, line));
        urlInput.setPadding(dp(14), dp(12), dp(14), dp(12));
        urlInput.setMinLines(2);
        urlInput.setTextDirection(View.TEXT_DIRECTION_LTR);
        body.addView(urlInput);

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setPadding(0, dp(10), 0, 0);
        Button paste = btn(t("لصق", "Paste"), chip, ink, true);
        paste.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            ClipData clip = cm.getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0) {
                CharSequence s = clip.getItemAt(0).coerceToText(this);
                if (s != null) { urlInput.setText(s.toString().trim()); resetProbe(); }
            }
        });
        row1.addView(paste, new LinearLayout.LayoutParams(0, -2, 1));
        Button clear = btn(t("مسح", "Clear"), chip, ink, false);
        clear.setOnClickListener(v -> { urlInput.setText(""); resetProbe(); });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1);
        clp.setMarginStart(dp(10));
        row1.addView(clear, clp);
        body.addView(row1);

        Button probe = btn(t("🔎 فحص الرابط واختيار الصيغة", "🔎 Check link & pick format"), accent, onAccent, true);
        probe.setTextSize(18);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
        plp.topMargin = dp(12);
        probe.setOnClickListener(v -> probe());
        body.addView(probe, plp);

        probeBox = new LinearLayout(this);
        probeBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(probeBox);

        playlistBox = check(t("تحميل القائمة كاملة (حتى 100)", "Download full playlist (up to 100)"));
        subsBox = check(t("ترجمة عربية/إنجليزية إن وُجدت", "Arabic/English subtitles if available"));
        thumbBox = check(t("الصورة المصغرة", "Thumbnail"));
        quickBox = check(t("حفظ كتنزيل سريع (بلا فحص في المرة القادمة)",
                "Save as quick download (skip check next time)"));
        quickBox.setChecked(Sayl.prefs(this).getBoolean(Sayl.KEY_QUICK, false));
        body.addView(playlistBox); body.addView(subsBox); body.addView(thumbBox); body.addView(quickBox);

        Button download = btn(t("⬇ تحميل", "⬇ Download"), accent, onAccent, true);
        download.setTextSize(20);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, -2);
        dlp.topMargin = dp(12);
        download.setOnClickListener(v -> {
            if (!probed && !quickBox.isChecked()) { probe(); return; }
            enqueue();
        });
        body.addView(download, dlp);

        TextView legal = label(Sayl.arabic(this) ? Sayl.LEGAL_AR : Sayl.LEGAL_EN, 12, muted, false);
        legal.setPadding(0, dp(12), 0, dp(4));
        body.addView(legal);
        body.addView(label(t("⚠ التورنت: لا يمكن حجب عنوان IP؛ يظهر للأقران والمتعقّبات حتمًا.",
                "⚠ Torrent: your IP cannot be hidden; peers and trackers necessarily see it."),
                13, dark ? Color.parseColor("#FFB4A2") : Color.parseColor("#8F1D1D"), true));
        body.addView(label(t("الحفظ في Downloads/Sayl باسم عنوان الفيديو الحقيقي",
                "Saved to Downloads/Sayl with the real video title"), 13, muted, true));

        Button player = btn(t("▶ مشغّل سيل: فيديو وصوت ومرئيات", "▶ Sayl Player: video, audio, images"),
                Color.parseColor("#0B5C44"), Color.WHITE, true);
        player.setOnClickListener(v -> startActivity(new Intent(this, PlayerActivity.class)));
        body.addView(player);
        TextView qTitle = label(t("مدير التنزيلات", "Download manager"), 19, ink, true);
        qTitle.setPadding(0, dp(18), 0, dp(6));
        body.addView(qTitle);
        LinearLayout filters = new LinearLayout(this);
        filters.setOrientation(LinearLayout.HORIZONTAL);
        String[][] fs = {{"all", "الكل", "All"}, {"running", "قيد التنزيل", "Running"},
                {"queued", "في الانتظار", "Queued"}, {"done", "مكتمل", "Done"},
                {"failed", "خطأ", "Failed"}};
        for (String[] f : fs) {
            Button c = chipBtn(t(f[1], f[2]), f[0].equals(filter));
            c.setOnClickListener(v -> { filter = f[0]; buildUi(); });
            filters.addView(c, new LinearLayout.LayoutParams(0, -2, 1));
        }
        body.addView(filters);
        Button resumeAll = btn(t("▶ استئناف الكل", "▶ Resume all"), chip, ink, true);
        resumeAll.setOnClickListener(v -> {
            List<Sayl.Job> all = Sayl.loadJobs(this);
            for (Sayl.Job j : all)
                if ("failed".equals(j.status) || "cancelled".equals(j.status)) {
                    j.status = "queued"; j.error = "";
                }
            Sayl.saveJobs(this, all);
            DownloadService.start(this);
            refreshJobs();
        });
        body.addView(resumeAll);
        jobsBox = new LinearLayout(this);
        jobsBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(jobsBox);

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        refreshJobs();
    }

    private CheckBox check(String s) {
        CheckBox c = new CheckBox(this);
        c.setText(s); c.setTextColor(ink); c.setTextSize(15);
        c.setButtonTintList(android.content.res.ColorStateList.valueOf(accent));
        c.setMinHeight(dp(48));
        return c;
    }

    private void resetProbe() {
        probed = false; selFormatId = ""; selTitle = ""; selSize = 0;
        if (probeBox != null) probeBox.removeAllViews();
    }

    // ---------- معاينة الصيغ ----------
    private void probe() {
        String url;
        try { url = Sayl.validateUrl(this, urlInput.getText().toString()); }
        catch (Sayl.Refused e) { Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show(); return; }
        resetProbe();
        probeBox.addView(label(t("جارٍ فحص الرابط…", "Checking link…"), 15, muted, false));
        String kind = Sayl.detectKind(url);
        if (!"media".equals(kind)) {
            probeBox.removeAllViews();
            probed = true;
            probeBox.addView(label("torrent".equals(kind)
                    ? t("🧲 تورنت — ⚠ لا يمكن حجب عنوان IP؛ يظهر للأقران والمتعقّبات حتمًا. اضغط تحميل للمتابعة.",
                        "🧲 Torrent — ⚠ IP cannot be hidden; peers/trackers necessarily see it. Tap Download.")
                    : t("📄 ملف مباشر — اضغط تحميل، وسيظهر الحجم والسرعة أثناء التحميل.",
                        "📄 Direct file — tap Download; size and speed show while downloading."),
                    15, ink, true));
            return;
        }
        new Thread(() -> {
            try {
                YoutubeDL.getInstance().init(this);
                YoutubeDLRequest req = new YoutubeDLRequest(url);
                req.addOption("--no-playlist");
                VideoInfo info = YoutubeDL.getInstance().getInfo(req);
                Bitmap thumb = fetchThumb(info.getThumbnail());
                handler.post(() -> showProbe(info, thumb));
            } catch (Exception e) {
                handler.post(() -> {
                    probeBox.removeAllViews();
                    probed = true; // يسمح بالتحميل المباشر عند فشل المعاينة
                    probeBox.addView(label(t("تعذّرت المعاينة: ", "Preview failed: ")
                            + Sayl.friendlyError(this, String.valueOf(e.getMessage()))
                            + t(" — يمكنك الضغط على تحميل للمحاولة المباشرة.",
                                " — you can tap Download to try directly."), 14, ink, false));
                });
            }
        }).start();
    }

    private Bitmap fetchThumb(String u) {
        if (u == null || u.isEmpty()) return null;
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
            c.setConnectTimeout(8000); c.setReadTimeout(8000);
            try (InputStream in = c.getInputStream()) { return BitmapFactory.decodeStream(in); }
        } catch (Exception e) { return null; }
    }

    private static long sizeOf(VideoFormat f) {
        long s = f.getFileSize();
        return s > 0 ? s : f.getFileSizeApproximate();
    }

    private void showProbe(VideoInfo info, Bitmap thumb) {
        probed = true;
        selTitle = info.getTitle() == null ? "" : info.getTitle();
        probeBox.removeAllViews();
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(round(card, line));
        panel.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
        pp.topMargin = dp(12);
        panel.setLayoutParams(pp);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        if (thumb != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(thumb);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            head.addView(iv, new LinearLayout.LayoutParams(dp(120), dp(68)));
        }
        LinearLayout ht = new LinearLayout(this);
        ht.setOrientation(LinearLayout.VERTICAL);
        ht.setPadding(dp(10), 0, dp(10), 0);
        ht.addView(label(selTitle, 16, ink, true));
        int d = info.getDuration();
        ht.addView(label((info.getUploader() == null ? "" : info.getUploader() + " • ")
                + (d > 0 ? String.format(Locale.US, "%d:%02d", d / 60, d % 60) : ""), 13, muted, false));
        head.addView(ht, new LinearLayout.LayoutParams(0, -2, 1));
        panel.addView(head);

        // تجميع الصيغ: فيديو حسب الارتفاع، صوت حسب الحاوية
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

        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        modeRow.setPadding(0, dp(12), 0, dp(4));
        Button vMode = chipBtn(t("🎬 فيديو", "🎬 Video"), !selAudioOnly);
        Button aMode = chipBtn(t("🎧 صوت فقط", "🎧 Audio only"), selAudioOnly);
        vMode.setOnClickListener(v -> { selAudioOnly = false; showProbe(info, thumb); });
        aMode.setOnClickListener(v -> { selAudioOnly = true; showProbe(info, thumb); });
        modeRow.addView(vMode, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, -2, 1);
        alp.setMarginStart(dp(10));
        modeRow.addView(aMode, alp);
        panel.addView(modeRow);

        if (!selAudioOnly) {
            panel.addView(label(t("الجودة", "Quality"), 15, ink, true));
            LinearLayout grid = new LinearLayout(this);
            grid.setOrientation(LinearLayout.VERTICAL);
            LinearLayout row = null;
            int i = 0;
            if (selFormatId.isEmpty() && !heights.isEmpty()) {
                VideoFormat f = vids.get(heights.get(0));
                selFormatId = f.getFormatId(); selSize = sizeOf(f) + audioSize;
            }
            for (int h : heights) {
                if (i % 3 == 0) {
                    row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    grid.addView(row);
                }
                VideoFormat f = vids.get(h);
                long total = sizeOf(f) + audioSize;
                Button c = chipBtn(h + "p\n" + Sayl.fmtBytes(total), f.getFormatId().equals(selFormatId));
                c.setOnClickListener(v -> { selFormatId = f.getFormatId(); selSize = total; showProbe(info, thumb); });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
                lp.setMargins(dp(3), dp(3), dp(3), dp(3));
                row.addView(c, lp);
                i++;
            }
            panel.addView(grid);
            panel.addView(label(t("الحاوية", "Container"), 15, ink, true));
            LinearLayout crow = new LinearLayout(this);
            crow.setOrientation(LinearLayout.HORIZONTAL);
            for (String cont : new String[]{"mp4", "webm", "mkv"}) {
                Button c = chipBtn(cont.toUpperCase(Locale.ROOT), cont.equals(selContainer));
                c.setOnClickListener(v -> { selContainer = cont; showProbe(info, thumb); });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
                lp.setMargins(dp(3), dp(3), dp(3), dp(3));
                crow.addView(c, lp);
            }
            panel.addView(crow);
        } else {
            panel.addView(label(t("التنسيق", "Format"), 15, ink, true));
            String[][] opts = {{"opus", "Opus"}, {"m4a", "M4A"}, {"mp3", "MP3"}};
            for (String[] o : opts) {
                VideoFormat f = auds.get(o[0]);
                long sz = f != null ? sizeOf(f) : ("mp3".equals(o[0]) && info.getDuration() > 0
                        ? info.getDuration() * 40000L : 0);
                String note = "opus".equals(o[0]) ? t("البث الأصلي · Opus", "Original stream · Opus")
                        : "m4a".equals(o[0]) ? t("البث الأصلي · AAC", "Original stream · AAC")
                        : t("يعمل في كل مكان", "Works everywhere");
                Button c = chipBtn(o[1] + "  •  " + note + "  •  " + Sayl.fmtBytes(sz), o[0].equals(selAudio));
                c.setGravity(Gravity.CENTER);
                final long fsz = sz;
                c.setOnClickListener(v -> { selAudio = o[0]; selSize = fsz; showProbe(info, thumb); });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.setMargins(0, dp(3), 0, dp(3));
                panel.addView(c, lp);
            }
        }
        panel.addView(label(t("الحفظ في: Downloads/Sayl • المسار الصوتي: افتراضي",
                "Save to: Downloads/Sayl • Audio track: default"), 13, muted, false));
        panel.addView(label(t("الحجم المختار: ", "Selected size: ") + Sayl.fmtBytes(selSize)
                + t(" — اضغط «تحميل» للبدء", " — tap Download to start"), 15, ink, true));
        probeBox.addView(panel);
    }

    private void enqueue() {
        String url;
        try { url = Sayl.validateUrl(this, urlInput.getText().toString()); }
        catch (Sayl.Refused e) { Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show(); return; }
        Sayl.prefs(this).edit().putBoolean(Sayl.KEY_QUICK, quickBox.isChecked()).apply();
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
        job.playlist = playlistBox.isChecked();
        job.subtitles = subsBox.isChecked();
        job.thumbnail = thumbBox.isChecked();
        job.status = "queued"; job.error = ""; job.output = "";
        job.created = System.currentTimeMillis();
        Sayl.upsert(this, job);
        urlInput.setText("");
        resetProbe();
        DownloadService.start(this);
        refreshJobs();
        Toast.makeText(this, t("أُضيف إلى قائمة الانتظار", "Added to queue"), Toast.LENGTH_SHORT).show();
    }

    private void refreshJobs() {
        if (jobsBox == null) return;
        List<Sayl.Job> jobs = Sayl.loadJobs(this);
        // لا إعادة بناء كل ثانية بلا تغيّر: كانت تزحف بالمحتوى وتقفز بالتمرير للأعلى
        StringBuilder sig = new StringBuilder(filter);
        for (Sayl.Job j : jobs)
            sig.append(j.id).append(j.status).append(j.progress).append(j.downloadedBytes)
               .append(j.speedBps).append(j.output).append(j.error).append(';');
        if (sig.toString().equals(jobsSig)) return;
        jobsSig = sig.toString();
        int scrollY = mainScroll != null ? mainScroll.getScrollY() : 0;
        jobsBox.removeAllViews();
        if (jobs.isEmpty()) {
            jobsBox.addView(label(t("لا تحميلات بعد.", "No downloads yet."), 14, muted, false));
            return;
        }
        for (int i = jobs.size() - 1; i >= 0; i--) {
            Sayl.Job j = jobs.get(i);
            if (!"all".equals(filter) && !filter.equals(j.status)
                    && !("failed".equals(filter) && "cancelled".equals(j.status))) continue;
            LinearLayout cardV = new LinearLayout(this);
            cardV.setOrientation(LinearLayout.VERTICAL);
            cardV.setBackground(round(card, line));
            cardV.setPadding(dp(12), dp(10), dp(12), dp(10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(8);
            cardV.setLayoutParams(lp);
            String kindAr = "media".equals(j.kind) ? "وسائط" : "file".equals(j.kind) ? "ملف" : "تورنت";
            String kindEn = "media".equals(j.kind) ? "Media" : "file".equals(j.kind) ? "File" : "Torrent";
            String head = (j.title != null && !j.title.isEmpty() ? j.title
                    : t(kindAr, kindEn) + " • " + Sayl.hostOf(j.url)) + " • " + statusText(j.status);
            cardV.addView(label(head, 15, ink, true));
            TextView urlTv = label(j.url, 12, muted, false);
            urlTv.setTextDirection(View.TEXT_DIRECTION_LTR);
            urlTv.setMaxLines(2);
            cardV.addView(urlTv);
            if ("running".equals(j.status) || "queued".equals(j.status)) {
                ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
                pb.setMax(100); pb.setProgress(j.progress);
                pb.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
                cardV.addView(pb);
                long remain = j.sizeBytes > 0 && j.downloadedBytes > 0
                        ? Math.max(0, j.sizeBytes - j.downloadedBytes) : 0;
                cardV.addView(label(String.format(Locale.US, "%d%%", j.progress)
                        + "  •  " + Sayl.fmtBytes(j.downloadedBytes) + " / " + Sayl.fmtBytes(j.sizeBytes)
                        + "  •  ⬇ " + Sayl.fmtSpeed(j.speedBps)
                        + "  •  " + t("المتبقي ", "left ") + Sayl.fmtBytes(remain)
                        + "  •  ⏳ " + Sayl.fmtEta(j.etaSec), 13, ink, false));
            }
            if (j.output != null && !j.output.isEmpty())
                cardV.addView(label("✓ " + j.output + "  •  " + Sayl.fmtBytes(j.sizeBytes), 13,
                        dark ? Color.parseColor("#7FE3B1") : Color.parseColor("#0B5C44"), false));
            if (j.error != null && !j.error.isEmpty())
                cardV.addView(label(j.error, 13,
                        dark ? Color.parseColor("#FFB4A2") : Color.parseColor("#8F1D1D"), false));
            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            if ("queued".equals(j.status) || "running".equals(j.status)) {
                Button cancel = btn(t("إلغاء", "Cancel"), chip, ink, false);
                cancel.setOnClickListener(v -> {
                    startService(new Intent(this, DownloadService.class)
                            .setAction(DownloadService.ACTION_CANCEL).putExtra(DownloadService.EXTRA_ID, j.id));
                    handler.postDelayed(this::refreshJobs, 600);
                });
                actions.addView(cancel);
            }
            if ("failed".equals(j.status) || "cancelled".equals(j.status)) {
                Button retry = btn(t("إعادة محاولة / استئناف", "Retry / resume"), chip, ink, false);
                retry.setOnClickListener(v -> {
                    j.status = "queued"; j.error = "";
                    Sayl.upsert(this, j); DownloadService.start(this); refreshJobs();
                });
                actions.addView(retry);
            }
            if ("done".equals(j.status) && j.output != null && !j.output.isEmpty()) {
                Button play = btn(t("▶ تشغيل", "▶ Play"), accent, onAccent, true);
                play.setOnClickListener(v -> startActivity(new Intent(this, PlayerActivity.class)
                        .putExtra("name", j.output)));
                actions.addView(play);
            }
            Button remove = btn(t("حذف من القائمة", "Remove"), chip, ink, false);
            remove.setOnClickListener(v -> {
                List<Sayl.Job> all = Sayl.loadJobs(this);
                all.removeIf(x -> x.id.equals(j.id));
                Sayl.saveJobs(this, all); refreshJobs();
            });
            actions.addView(remove);
            cardV.addView(actions);
            jobsBox.addView(cardV);
        }
        if (mainScroll != null && scrollY > 0)
            mainScroll.post(() -> mainScroll.scrollTo(0, scrollY)); // تثبيت موضع التمرير
    }

    private String statusText(String s) {
        switch (s) {
            case "queued": return t("في الانتظار", "Queued");
            case "running": return t("جارٍ التحميل", "Downloading");
            case "done": return t("اكتمل", "Done");
            case "failed": return t("فشل", "Failed");
            case "cancelled": return t("أُلغي", "Cancelled");
            default: return s;
        }
    }
}
