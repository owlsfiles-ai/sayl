package ma.owlsfiles.sayl;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.os.PowerManager;
import android.provider.MediaStore;

import com.yausername.aria2c.Aria2c;
import com.yausername.ffmpeg.FFmpeg;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** خدمة أمامية تنفذ قائمة الانتظار تتابعيًا: yt-dlp للوسائط، aria2 للتورنت، محرك مباشر مجزأ للملفات. */
public class DownloadService extends Service {
    static final String ACTION_START = "ma.owlsfiles.sayl.START";
    static final String ACTION_CANCEL = "ma.owlsfiles.sayl.CANCEL";
    static final String EXTRA_ID = "id";
    private static final String CHANNEL = "downloads";
    private static final int NOTIF_ID = 7;

    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile String currentId = "";
    private volatile Process ariaProcess;
    private volatile boolean cancelDirect;
    private PowerManager.WakeLock wakeLock;

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        createChannel();
        startForeground(NOTIF_ID, notification(Sayl.t(this, "سيل يستعد…", "Sayl is preparing…"), 0, ""));
        if (intent != null && ACTION_CANCEL.equals(intent.getAction())) {
            cancel(intent.getStringExtra(EXTRA_ID));
        }
        if (running.compareAndSet(false, true)) {
            exec.execute(this::drainQueue);
        }
        return START_STICKY;
    }

    @Override
    public void onTimeout(int startId) {
        // حد خدمة dataSync: احفظ الحالة وأوقف نظيفًا قابلًا للاستئناف
        Sayl.Job j = find(currentId);
        if (j != null && "running".equals(j.status)) {
            j.status = "queued";
            j.error = Sayl.t(this, "أوقف النظام الخدمة مؤقتًا؛ سيُستأنف التحميل", "System paused the service; download will resume");
            Sayl.upsert(this, j);
        }
        cancel(currentId);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private Sayl.Job find(String id) {
        if (id == null) return null;
        for (Sayl.Job j : Sayl.loadJobs(this)) if (j.id.equals(id)) return j;
        return null;
    }

    private void cancel(String id) {
        if (id == null || id.isEmpty()) return;
        Sayl.Job j = find(id);
        if (j != null && ("queued".equals(j.status) || "running".equals(j.status))) {
            j.status = "cancelled";
            Sayl.upsert(this, j);
        }
        if (id.equals(currentId)) {
            cancelDirect = true;
            try { YoutubeDL.getInstance().destroyProcessById(id); } catch (Exception ignored) {}
            Process p = ariaProcess;
            if (p != null) p.destroy();
        }
    }

    private void drainQueue() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Sayl:download");
        wakeLock.acquire(6 * 60 * 60 * 1000L);
        try {
            Sayl.Job job;
            while ((job = Sayl.nextQueued(this)) != null) {
                currentId = job.id;
                cancelDirect = false;
                job.status = "running";
                job.error = "";
                Sayl.upsert(this, job);
                try {
                    String output = runJob(job);
                    Sayl.Job after = find(job.id);
                    if (after != null && "cancelled".equals(after.status)) {
                        // لا نشر لملف ملغي
                    } else {
                        job.status = "done";
                        job.progress = 100;
                        job.output = output;
                        Sayl.upsert(this, job);
                        notifyDone(job, true);
                    }
                } catch (Exception e) {
                    Sayl.Job after = find(job.id);
                    if (after == null || !"cancelled".equals(after.status)) {
                        job.status = "failed";
                        job.error = Sayl.friendlyError(this, String.valueOf(e.getMessage()));
                        Sayl.upsert(this, job);
                        notifyDone(job, false);
                    }
                }
            }
        } finally {
            currentId = "";
            running.set(false);
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    private String runJob(Sayl.Job job) throws Exception {
        File work = new File(getFilesDir(), "work/" + job.id);
        if (!work.exists() && !work.mkdirs()) throw new Exception("work dir");
        List<File> produced;
        switch (job.kind) {
            case "torrent": produced = runTorrent(job, work); break;
            case "file": produced = runDirect(job, work); break;
            default: produced = runMedia(job, work); break;
        }
        if (produced.isEmpty()) throw new Exception(Sayl.t(this, "لم يُنتج أي ملف", "No file was produced"));
        StringBuilder names = new StringBuilder();
        long totalSize = 0;
        for (File f : produced) totalSize += f.length();
        job.sizeBytes = totalSize;
        job.downloadedBytes = totalSize;
        job.speedBps = 0; job.etaSec = 0;
        for (File f : produced) {
            publishToDownloads(f);
            if (names.length() > 0) names.append("، ");
            names.append(f.getName());
        }
        // تنظيف المؤقت بعد النشر
        deleteRec(work);
        return names.toString();
    }

    // ---------- وسائط عبر yt-dlp ----------
    private List<File> runMedia(Sayl.Job job, File work) throws Exception {
        // سلسلة متتابعة كالمعاينة: عملاء بديلة حتى ينتج ملف، لا فشل من أول عميل
        job.url = Sayl.normalizeYouTube(job.url);
        int attempts = Sayl.isYouTube(job.url) ? Sayl.YT_CLIENTS.length : 1;
        Exception last = null;
        for (int a = 0; a < attempts; a++) {
            try {
                List<File> out = runMediaOnce(job, work, a);
                if (hasMedia(out)) return out;
                last = new Exception("no file from this client");
            } catch (Exception e) {
                last = e;
                if (hasMedia(listProduced(work))) return listProduced(work);
            }
        }
        throw last == null ? new Exception("download failed") : last;
    }

    private boolean hasMedia(List<File> files) {
        for (File f : files) {
            String n = f.getName().toLowerCase(java.util.Locale.ROOT);
            if (f.length() > 0 && (n.endsWith(".mp4") || n.endsWith(".mkv") || n.endsWith(".webm")
                    || n.endsWith(".m4a") || n.endsWith(".mp3") || n.endsWith(".opus")
                    || n.endsWith(".ogg") || n.endsWith(".mov") || n.endsWith(".avi")))
                return true;
        }
        return false;
    }

    private List<File> runMediaOnce(Sayl.Job job, File work, int attempt) throws Exception {
        YoutubeDL.getInstance().init(this);
        FFmpeg.getInstance().init(this);
        try { Aria2c.getInstance().init(this); } catch (Exception ignored) {}
        YoutubeDLRequest req = new YoutubeDLRequest(job.url);
        java.io.File jar = (job.useSession && Sayl.sessionFor(job.url)) ? Sayl.cookieJar(this) : null;
        if (jar != null) req.addOption("--cookies", jar.getAbsolutePath());
        Sayl.applyAttempt(this, req, job.url, attempt, null);
        req.addOption("--no-warnings");
        req.addOption("--continue");
        req.addOption("--no-overwrites");
        // بلا --restrict-filenames: كان يحذف العربية فينزل الفيديو بلا اسم
        req.addOption("--match-filter", "!is_live");
        req.addOption("-o", new File(work, "%(title).150B [%(id)s].%(ext)s").getAbsolutePath());
        if (job.playlist) {
            req.addOption("--yes-playlist");
            req.addOption("--playlist-end", "100");
        } else {
            req.addOption("--no-playlist");
        }
        if ("audio".equals(job.quality)) {
            req.addOption("-x");
            String af = job.audioFormat == null || job.audioFormat.isEmpty() ? "m4a" : job.audioFormat;
            req.addOption("--audio-format", af);
            req.addOption("--audio-quality", "0");
        } else if (job.formatId != null && !job.formatId.isEmpty()) {
                        req.addOption("-f", job.formatId + "+ba/bv*+ba/b");
            if (job.container != null && !job.container.isEmpty())
                req.addOption("--merge-output-format", job.container);
        } else if ("best".equals(job.quality)) {
            req.addOption("-f", "bv*+ba/b");
        } else {
            req.addOption("-f", "bv*[height<=" + job.quality + "]+ba/b[height<=" + job.quality + "]/b");
        }
        if (job.subtitles) {
            req.addOption("--write-subs");
            req.addOption("--write-auto-subs");
            req.addOption("--sub-langs", "ar,en");
            req.addOption("--convert-subs", "srt");
        }
        if (job.thumbnail) req.addOption("--write-thumbnail");
        // خيارات قائمة بيضاء فقط؛ لا نص من المستخدم يصل كخيار، والرابط وسيط أخير داخل المكتبة
        YoutubeDL.getInstance().execute(req, job.id, (progress, eta, line) -> {
            int p = Math.max(0, Math.min(100, Math.round(progress)));
            parseMediaLine(job, line);
            if (eta != null && eta >= 0) job.etaSec = eta;
            if (p != job.progress || job.speedBps > 0) {
                job.progress = p;
                if (job.sizeBytes > 0) job.downloadedBytes = job.sizeBytes * p / 100;
                Sayl.upsert(this, job);
                updateNotification(job);
            }
            return kotlin.Unit.INSTANCE;
        });
        if (jar != null) jar.delete();
        return listProduced(work);
    }

    // ---------- تورنت عبر aria2 ----------
    private List<File> runTorrent(Sayl.Job job, File work) throws Exception {
        Aria2c.getInstance().init(this);
        File bin = new File(getApplicationInfo().nativeLibraryDir, "libaria2c.so");
        if (!bin.exists()) throw new Exception(Sayl.t(this, "محرك aria2 غير متاح في هذه النسخة", "aria2 engine unavailable in this build"));
        List<String> cmd = new ArrayList<>();
        cmd.add(bin.getAbsolutePath());
        cmd.add("--continue=true");
        cmd.add("--seed-time=0");            // لا بذر افتراضيًا
        cmd.add("--enable-rpc=false");
        cmd.add("--bt-enable-lpd=false");    // لا اكتشاف أقران محلي
        cmd.add("--auto-file-renaming=false");
        cmd.add("--file-allocation=none");
        cmd.add("--dir=" + work.getAbsolutePath());
        cmd.add("--summary-interval=1");
        cmd.add("--");
        cmd.add(job.url);
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        ariaProcess = pb.start();
        Pattern pct = Pattern.compile("\\((\\d+)%\\)");
        try (BufferedReader r = new BufferedReader(new InputStreamReader(ariaProcess.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            StringBuilder tail = new StringBuilder();
            while ((line = r.readLine()) != null) {
                Matcher sm = Pattern.compile("DL:([0-9.]+)(KiB|MiB|GiB)").matcher(line);
                if (sm.find()) job.speedBps = toBytes(Double.parseDouble(sm.group(1)), sm.group(2));
                Matcher tm = Pattern.compile("([0-9.]+)(KiB|MiB|GiB)/([0-9.]+)(KiB|MiB|GiB)").matcher(line);
                if (tm.find()) {
                    job.downloadedBytes = toBytes(Double.parseDouble(tm.group(1)), tm.group(2));
                    job.sizeBytes = toBytes(Double.parseDouble(tm.group(3)), tm.group(4));
                    if (job.speedBps > 0 && job.sizeBytes > job.downloadedBytes)
                        job.etaSec = (job.sizeBytes - job.downloadedBytes) / job.speedBps;
                }
                Matcher m = pct.matcher(line);
                if (m.find()) {
                    int p = Integer.parseInt(m.group(1));
                    if (p != job.progress || job.speedBps > 0) {
                        job.progress = p;
                        Sayl.upsert(this, job);
                        updateNotification(job);
                    }
                }
                tail.append(line).append('\n');
                if (tail.length() > 4000) tail.delete(0, tail.length() - 4000);
            }
            int rc = ariaProcess.waitFor();
            if (rc != 0) throw new Exception(tail.toString());
        } finally {
            ariaProcess = null;
        }
        List<File> out = listProduced(work);
        out.removeIf(f -> f.getName().endsWith(".aria2") || f.getName().endsWith(".torrent"));
        return out;
    }

    // ---------- ملف مباشر مجزأ مستأنف ----------
    private List<File> runDirect(Sayl.Job job, File work) throws Exception {
        URL url = new URL(job.url);
        HttpURLConnection head = (HttpURLConnection) url.openConnection();
        head.setRequestMethod("HEAD");
        head.setConnectTimeout(20000);
        head.setReadTimeout(20000);
        head.setRequestProperty("User-Agent", "Sayl/0.3.0");
        String name = "";
        String cd = head.getHeaderField("Content-Disposition");
        if (cd != null) {
            Matcher m = Pattern.compile("filename\\*?=(?:UTF-8'')?\"?([^\";]+)").matcher(cd);
            if (m.find()) name = URLDecoder.decode(m.group(1), StandardCharsets.UTF_8);
        }
        long total = head.getContentLengthLong();
        boolean ranges = "bytes".equalsIgnoreCase(String.valueOf(head.getHeaderField("Accept-Ranges")));
        String finalPath = head.getURL().getPath();
        head.disconnect();
        if (name.isEmpty()) name = URLDecoder.decode(finalPath.substring(finalPath.lastIndexOf('/') + 1), StandardCharsets.UTF_8);
        name = Sayl.safeName(name, "download.bin");
        File target = new File(work, name);
        File part = new File(work, name + ".part");
        long[] done = {0};
        if (total > 0 && ranges) {
            int conns = 4;
            long seg = (total + conns - 1) / conns;
            try (RandomAccessFile raf = new RandomAccessFile(part, "rw")) {
                if (raf.length() != total) raf.setLength(total);
            }
            List<Thread> threads = new ArrayList<>();
            List<Exception> errors = new ArrayList<>();
            for (int i = 0; i < conns; i++) {
                long start = i * seg;
                long end = Math.min(total, start + seg) - 1;
                if (start > end) continue;
                Thread th = new Thread(() -> {
                    try {
                        HttpURLConnection c = (HttpURLConnection) new URL(job.url).openConnection();
                        c.setRequestProperty("User-Agent", "Sayl/0.3.0");
                        c.setRequestProperty("Range", "bytes=" + start + "-" + end);
                        c.setConnectTimeout(20000);
                        c.setReadTimeout(60000);
                        try (InputStream in = c.getInputStream();
                             RandomAccessFile raf = new RandomAccessFile(part, "rw")) {
                            raf.seek(start);
                            byte[] buf = new byte[128 * 1024];
                            int n;
                            while ((n = in.read(buf)) > 0) {
                                if (cancelDirect) throw new Exception("cancelled");
                                raf.write(buf, 0, n);
                                synchronized (done) {
                                    done[0] += n;
                                    reportDirect(job, done[0], total);
                                }
                            }
                        }
                    } catch (Exception e) {
                        synchronized (errors) { errors.add(e); }
                    }
                });
                threads.add(th);
                th.start();
            }
            for (Thread th : threads) th.join();
            if (!errors.isEmpty()) throw errors.get(0);
        } else {
            long offset = part.exists() ? part.length() : 0;
            HttpURLConnection c = (HttpURLConnection) new URL(job.url).openConnection();
            c.setRequestProperty("User-Agent", "Sayl/0.3.0");
            if (offset > 0) c.setRequestProperty("Range", "bytes=" + offset + "-");
            c.setConnectTimeout(20000);
            c.setReadTimeout(60000);
            if (offset > 0 && c.getResponseCode() != 206) offset = 0;
            done[0] = offset;
            try (InputStream in = c.getInputStream();
                 RandomAccessFile raf = new RandomAccessFile(part, "rw")) {
                raf.seek(offset);
                byte[] buf = new byte[128 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (cancelDirect) throw new Exception("cancelled");
                    raf.write(buf, 0, n);
                    done[0] += n;
                    reportDirect(job, done[0], total);
                }
            }
        }
        if (total > 0 && part.length() != total) {
            throw new Exception(Sayl.t(this, "حجم ناقص؛ الجزئي محفوظ للاستئناف", "Incomplete size; partial kept for resume"));
        }
        if (target.exists()) target.delete();
        if (!part.renameTo(target)) throw new Exception("rename");
        List<File> out = new ArrayList<>();
        out.add(target);
        return out;
    }

    private long lastReportMs = 0, lastReportBytes = 0;
    private void reportDirect(Sayl.Job job, long done, long total) {
        if (total > 0) job.sizeBytes = total;
        job.downloadedBytes = done;
        long now = System.currentTimeMillis();
        if (lastReportMs > 0 && now > lastReportMs && done >= lastReportBytes) {
            job.speedBps = (done - lastReportBytes) * 1000 / (now - lastReportMs);
            if (job.speedBps > 0 && total > done) job.etaSec = (total - done) / job.speedBps;
        }
        lastReportMs = now; lastReportBytes = done;
        int p = total > 0 ? (int) Math.min(100, done * 100 / total) : job.progress;
        if (p != job.progress || job.speedBps > 0) {
            job.progress = p;
            Sayl.upsert(this, job);
            updateNotification(job);
        }
    }

    /** سطر yt-dlp: [download] 45.2% of ~ 12.34MiB at 1.23MiB/s ETA 00:07 */
    private void parseMediaLine(Sayl.Job job, String line) {
        if (line == null) return;
        Matcher m = Pattern.compile("of ~?\\s*([0-9.]+)(KiB|MiB|GiB|KB|MB|GB)").matcher(line);
        if (m.find()) job.sizeBytes = toBytes(Double.parseDouble(m.group(1)), m.group(2));
        m = Pattern.compile("at\\s+([0-9.]+)(KiB|MiB|GiB|KB|MB|GB)/s").matcher(line);
        if (m.find()) job.speedBps = toBytes(Double.parseDouble(m.group(1)), m.group(2));
    }

    private static long toBytes(double v, String u) {
        double mult = switch (u) {
            case "KiB" -> 1024d; case "MiB" -> 1048576d; case "GiB" -> 1073741824d;
            case "KB" -> 1000d; case "MB" -> 1000000d; default -> 1000000000d;
        };
        return (long) (v * mult);
    }

    private List<File> listProduced(File dir) {
        List<File> out = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && !f.getName().endsWith(".part") && !f.getName().endsWith(".ytdl")) out.add(f);
                else if (f.isDirectory()) out.addAll(listProduced(f));
            }
        }
        return out;
    }

    /** نشر المكتمل فقط إلى Downloads/Sayl عبر MediaStore بحالة معلقة حتى اكتمال النسخ. */
    private void publishToDownloads(File f) throws Exception {
        String name = Sayl.safeName(f.getName(), "download.bin");
        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, name);
        v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Sayl");
        v.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new Exception("MediaStore");
        try (InputStream in = new FileInputStream(f);
             OutputStream out = getContentResolver().openOutputStream(uri)) {
            byte[] buf = new byte[256 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        ContentValues done = new ContentValues();
        done.put(MediaStore.Downloads.IS_PENDING, 0);
        getContentResolver().update(uri, done, null, null);
    }

    private void deleteRec(File f) {
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteRec(k);
        }
        f.delete();
    }

    // ---------- إشعارات ----------
    private void createChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL,
                    Sayl.t(this, "تحميلات سيل", "Sayl downloads"), NotificationManager.IMPORTANCE_LOW));
        }
    }

    private Notification notification(String text, int progress, String jobId) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(Sayl.t(this, "سيل — Sayl", "Sayl"))
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE);
        if (progress > 0 && progress < 100) b.setProgress(100, progress, false);
        if (jobId != null && !jobId.isEmpty()) {
            Intent cancel = new Intent(this, DownloadService.class)
                    .setAction(ACTION_CANCEL).putExtra(EXTRA_ID, jobId);
            PendingIntent ci = PendingIntent.getService(this, jobId.hashCode(), cancel,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            b.addAction(new Notification.Action.Builder(null,
                    Sayl.t(this, "إلغاء", "Cancel"), ci).build());
        }
        return b.build();
    }

    private void updateNotification(Sayl.Job job) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        String text = Sayl.hostOf(job.url) + " — " + job.progress + "% • " + Sayl.fmtBytes(job.downloadedBytes) + "/" + Sayl.fmtBytes(job.sizeBytes) + " • " + Sayl.fmtSpeed(job.speedBps);
        nm.notify(NOTIF_ID, notification(text, job.progress, job.id));
    }

    private void notifyDone(Sayl.Job job, boolean ok) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        String text = ok
                ? Sayl.t(this, "اكتمل: ", "Done: ") + job.output
                : Sayl.t(this, "فشل: ", "Failed: ") + job.error;
        Intent open = new Intent(this, ok && job.output != null && !job.output.isEmpty()
                ? PlayerActivity.class : MainActivity.class);
        if (ok && job.output != null) open.putExtra("name", job.output);
        PendingIntent pi = PendingIntent.getActivity(this, job.id.hashCode(), open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(ok ? android.R.drawable.stat_sys_download_done : android.R.drawable.stat_notify_error)
                .setContentTitle(Sayl.t(this, "سيل — Sayl", "Sayl"))
                .setContentIntent(pi)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .build();
        nm.notify(NOTIF_ID + 1 + Math.abs(job.id.hashCode() % 1000), n);
    }

    static void start(Context c) {
        Intent i = new Intent(c, DownloadService.class).setAction(ACTION_START);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }
}
