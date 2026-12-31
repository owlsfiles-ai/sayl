package ma.owlsfiles.sayl;

import android.app.Activity;
import android.content.ContentUris;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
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
 * مشغّل سيل الأصيل: فيديو وصوت ومرئيات من Downloads/Sayl،
 * بلا أي مكتبة خارجية (VideoView/MediaPlayer من النظام) فكل بايت مضاف شيفرة سيل وحدها.
 */
public class PlayerActivity extends Activity {
    private boolean dark;
    private int bg, card, ink, muted, accent, onAccent, chip, line;
    private final List<Item> items = new ArrayList<>();
    private int index = -1;
    private VideoView video;
    private ImageView image;
    private TextView titleTv, timeTv;
    private SeekBar seek;
    private Button playBtn;
    private MediaPlayer audio;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean seeking;

    private static final class Item {
        Uri uri; String name; String mime; long size;
    }

    private String t(String ar, String en) { return Sayl.t(this, ar, en); }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void palette() {
        dark = Sayl.prefs(this).getBoolean(Sayl.KEY_DARK, true);
        if (dark) {
            bg = Color.parseColor("#0B1512"); card = Color.parseColor("#16241E");
            ink = Color.parseColor("#F2F7F3"); muted = Color.parseColor("#B9CDC0");
            accent = Color.parseColor("#F0B93E"); onAccent = Color.parseColor("#1A1200");
            chip = Color.parseColor("#1E3329"); line = Color.parseColor("#3E5A4C");
        } else {
            bg = Color.parseColor("#F7F4EA"); card = Color.WHITE;
            ink = Color.parseColor("#10201A"); muted = Color.parseColor("#3D5247");
            accent = Color.parseColor("#B97A00"); onAccent = Color.WHITE;
            chip = Color.parseColor("#E4EFE7"); line = Color.parseColor("#7A9484");
        }
    }

    private TextView label(String s, float size, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s); tv.setTextSize(size); tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private Button btn(String s, int fill, int fg, boolean bold) {
        Button b = new Button(this);
        b.setText(s); b.setTextColor(fg); b.setTextSize(16);
        if (bold) b.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill); g.setCornerRadius(dp(14));
        if (fill == chip) g.setStroke(dp(2), line);
        b.setBackground(g);
        b.setMinHeight(dp(52));
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        return b;
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        palette();
        loadLibrary();
        buildUi();
        String want = getIntent() != null ? getIntent().getStringExtra("name") : null;
        if (want != null) {
            for (int i = 0; i < items.size(); i++)
                if (want.equals(items.get(i).name)) { play(i); break; }
        }
    }

    /** مكتبة Downloads/Sayl عبر MediaStore دون إذن تخزين. */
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

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(24));
        scroll.addView(root);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView h = label(t("▶ مشغّل سيل", "▶ Sayl Player"), 22, ink, true);
        head.addView(h, new LinearLayout.LayoutParams(0, -2, 1));
        Button theme = btn(dark ? "☀" : "🌙", Color.parseColor("#0B5C44"), Color.WHITE, true);
        theme.setContentDescription(t("الوضع الليلي/النهاري", "Dark/light mode"));
        theme.setOnClickListener(v -> {
            Sayl.prefs(this).edit().putBoolean(Sayl.KEY_DARK, !dark).apply();
            recreate();
        });
        head.addView(theme);
        root.addView(head);
        root.addView(label(t("فيديو وصوت ومرئيات من Downloads/Sayl، بمشغّل النظام الأصيل دون مكتبات إضافية.",
                "Video, audio and images from Downloads/Sayl, with the native system player."), 13, muted, false));

        video = new VideoView(this);
        video.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(220)));
        video.setBackgroundColor(Color.BLACK);
        video.setVisibility(View.GONE);
        root.addView(video);

        image = new ImageView(this);
        image.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(300)));
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setVisibility(View.GONE);
        root.addView(image);

        titleTv = label(t("اختر ملفًا للتشغيل", "Pick a file to play"), 16, ink, true);
        root.addView(titleTv);
        timeTv = label("", 13, muted, false);
        root.addView(timeTv);

        seek = new SeekBar(this);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (user) seekTo(p);
            }
            @Override public void onStartTrackingTouch(SeekBar s) { seeking = true; }
            @Override public void onStopTrackingTouch(SeekBar s) { seeking = false; }
        });
        root.addView(seek);

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        Button prev = btn("⏮", chip, ink, true);
        prev.setOnClickListener(v -> step(-1));
        playBtn = btn("▶", accent, onAccent, true);
        playBtn.setOnClickListener(v -> toggle());
        Button next = btn("⏭", chip, ink, true);
        next.setOnClickListener(v -> step(1));
        controls.addView(prev, new LinearLayout.LayoutParams(0, -2, 1));
        controls.addView(playBtn, new LinearLayout.LayoutParams(0, -2, 1));
        controls.addView(next, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(controls);

        // سرعة التشغيل كما في لقطات YMusic مرجعًا لا نسخًا
        LinearLayout speeds = new LinearLayout(this);
        speeds.setOrientation(LinearLayout.HORIZONTAL);
        for (float sp : new float[]{0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f}) {
            Button c = btn(sp + "×", chip, ink, sp == 1f);
            c.setOnClickListener(v -> setSpeed(sp));
            speeds.addView(c, new LinearLayout.LayoutParams(0, -2, 1));
        }
        root.addView(speeds);

        root.addView(label(t("المكتبة", "Library") + " (" + items.size() + ")", 18, ink, true));
        if (items.isEmpty())
            root.addView(label(t("لا وسائط بعد في Downloads/Sayl. حمّل أولًا ثم عد للتشغيل.",
                    "No media yet in Downloads/Sayl. Download first, then come back to play."), 14, muted, false));
        for (int i = 0; i < items.size(); i++) {
            final int idx = i;
            Item it = items.get(i);
            String icon = it.mime.startsWith("video/") ? "🎬 " : it.mime.startsWith("audio/") ? "🎧 " : "🖼 ";
            Button row = btn(icon + it.name + "\n" + Sayl.fmtBytes(it.size), card, ink, false);
            row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(8);
            row.setLayoutParams(lp);
            row.setOnClickListener(v -> play(idx));
            root.addView(row);
        }
        setContentView(scroll);
        handler.post(ticker);
    }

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
            timeTv.setText(fmtTime(pos) + " / " + fmtTime(dur));
        }
        playBtn.setText(playing ? "⏸" : "▶");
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
        timeTv.setText(Sayl.fmtBytes(it.size));
        seek.setProgress(0);
        try {
            if (it.mime.startsWith("video/")) {
                image.setVisibility(View.GONE);
                video.setVisibility(View.VISIBLE);
                video.setVideoURI(it.uri);
                video.setOnPreparedListener(mp -> { video.start(); playBtn.setText("⏸"); });
                video.setOnCompletionListener(mp -> step(1));
                video.setOnErrorListener((mp, what, extra) -> { err(); return true; });
            } else if (it.mime.startsWith("audio/")) {
                video.setVisibility(View.GONE);
                image.setVisibility(View.GONE);
                audio = new MediaPlayer();
                audio.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
                audio.setDataSource(this, it.uri);
                audio.setOnPreparedListener(mp -> { mp.start(); playBtn.setText("⏸"); });
                audio.setOnCompletionListener(mp -> step(1));
                audio.setOnErrorListener((mp, what, extra) -> { err(); return true; });
                audio.prepareAsync();
            } else {
                video.setVisibility(View.GONE);
                image.setVisibility(View.VISIBLE);
                try (InputStream in = getContentResolver().openInputStream(it.uri)) {
                    Bitmap bmp = BitmapFactory.decodeStream(in);
                    image.setImageBitmap(bmp);
                }
                playBtn.setText("▶");
            }
        } catch (Exception e) {
            err();
        }
    }

    private void err() {
        Toast.makeText(this, t("تعذّر تشغيل هذا الملف بصيغته الحالية",
                "This file could not be played in its current format"), Toast.LENGTH_LONG).show();
        playBtn.setText("▶");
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
    }

    private void step(int d) {
        if (items.isEmpty()) return;
        int n = index + d;
        if (n < 0) n = items.size() - 1;
        if (n >= items.size()) n = 0;
        play(n);
    }

    private void setSpeed(float sp) {
        try {
            android.media.PlaybackParams pp = new android.media.PlaybackParams().setSpeed(sp);
            if (audio != null) audio.setPlaybackParams(pp);
            else if (video.getVisibility() == View.VISIBLE)
                video.setOnPreparedListener(mp -> { mp.setPlaybackParams(pp); video.start(); });
        } catch (Exception ignored) {}
        Toast.makeText(this, sp + "×", Toast.LENGTH_SHORT).show();
    }

    private void seekTo(int ms) {
        if (video.getVisibility() == View.VISIBLE) video.seekTo(ms);
        else if (audio != null) { try { audio.seekTo(ms); } catch (Exception ignored) {} }
    }

    @Override protected void onPause() {
        super.onPause();
        if (video != null && video.isPlaying()) video.pause();
        if (audio != null) { try { if (audio.isPlaying()) audio.pause(); } catch (Exception ignored) {} }
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(ticker);
        stopAll();
        super.onDestroy();
    }
}
