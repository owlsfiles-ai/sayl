package ma.owlsfiles.sayl;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** نواة سيل: تحقق الروابط، مخزن قائمة الانتظار، ونصوص عربية/إنجليزية. */
final class Sayl {
    static final String PREFS = "sayl";
    static final String KEY_JOBS = "jobs";
    static final String KEY_LANG = "lang";
    static final String KEY_LEGAL = "legal_seen";
    static final String KEY_DARK = "dark";
    static final String KEY_QUICK = "quick_download";
    static final String KEY_PROXY = "proxy_url"; // وكيل اختياري يفعّله المستخدم (VPN/وكيل محلي)

    // جلسة تأكيد داخل التطبيق: بموافقة صريحة، في الذاكرة فقط، لا تُحفظ على القرص
    static volatile String sessionCookie = "";
    static volatile String sessionUrl = ""; // لهذا الرابط وحده
    static volatile long sessionUntil = 0;   // تنتهي بعد 30 دقيقة أو عند إغلاق التطبيق

    static boolean sessionFor(String url) {
        return !sessionCookie.isEmpty() && System.currentTimeMillis() < sessionUntil
                && normalizeYouTube(url).equals(sessionUrl);
    }

    /** جرة كوكيز مؤقتة مقيدة بنطاق يوتيوب في مخزن التطبيق الخاص؛ يحذفها المستدعي بعد الاستعمال. */
    static java.io.File cookieJar(Context c) throws Exception {
        java.io.File f = java.io.File.createTempFile("sayl-cookies", ".txt", c.getCacheDir());
        StringBuilder b = new StringBuilder("# Netscape HTTP Cookie File\n");
        for (String kv : sessionCookie.split(";")) {
            int eq = kv.indexOf('=');
            if (eq <= 0) continue;
            b.append(".youtube.com\tTRUE\t/\tTRUE\t")
             .append(sessionUntil / 1000).append('\t')
             .append(kv.substring(0, eq).trim()).append('\t')
             .append(kv.substring(eq + 1).trim()).append('\n');
        }
        java.nio.file.Files.write(f.toPath(), b.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return f;
    }

    static final String LEGAL_AR = "تنبيه قانوني: حمّل فقط ما تملك حق تحميله أو ما يسمح به صاحب الحق وشروط المنصة. "
            + "لا يتجاوز سيل حماية DRM ولا جدران الدفع ولا ضوابط الوصول، ولا يمنحك أي حق في المحتوى المحمّل. "
            + "في التورنت لا يمكن حجب عنوان IP الخاص بك؛ يظهر حتمًا للأقران والمتعقّبات. لا قيود عمرية في سيل: حمّل ما تريد، أنت حر ومسؤول.";
    static final String LEGAL_EN = "Legal notice: download only what you have the right to download or what the rights "
            + "holder and platform terms allow. Sayl does not circumvent DRM, paywalls, or access controls, and grants "
            + "no rights in downloaded content. In torrents your IP address cannot be hidden; it is necessarily visible to peers and trackers. Sayl has no age gates: download what you want, you are free and responsible.";

    private Sayl() {}

    static boolean arabic(Context c) {
        return !"en".equals(prefs(c).getString(KEY_LANG, "ar"));
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String t(Context c, String ar, String en) {
        return arabic(c) ? ar : en;
    }

    // ---------- تحقق الروابط ----------
    static final class Refused extends Exception {
        Refused(String m) { super(m); }
    }

    private static final Pattern IPV4 = Pattern.compile("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$");

    static String validateUrl(Context c, String raw) throws Refused {
        String url = raw == null ? "" : raw.trim();
        if (url.isEmpty() || url.chars().anyMatch(ch -> ch < 0x20 || ch == 0x7f)) {
            throw new Refused(t(c, "رابط فارغ أو فيه محارف تحكم", "Empty link or control characters"));
        }
        String lower = url.toLowerCase(Locale.ROOT);
        if (lower.startsWith("magnet:")) {
            if (!lower.contains("xt=urn:btih:")) {
                throw new Refused(t(c, "رابط مغناطيس بلا بصمة تورنت صالحة", "Magnet link without a valid torrent hash"));
            }
            return url;
        }
        URI uri;
        try {
            uri = new URI(url);
        } catch (Exception e) {
            throw new Refused(t(c, "رابط غير صالح", "Invalid link"));
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new Refused(t(c, "يسمح بـ http وhttps وmagnet فقط", "Only http, https and magnet are allowed"));
        }
        if (uri.getUserInfo() != null) {
            throw new Refused(t(c, "روابط فيها بيانات اعتماد مضمنة مرفوضة", "Links with embedded credentials are refused"));
        }
        String host = uri.getHost();
        if (host == null || host.isEmpty()) {
            throw new Refused(t(c, "رابط بلا مضيف صالح", "Link without a valid host"));
        }
        if (isPrivateHost(host.toLowerCase(Locale.ROOT))) {
            throw new Refused(t(c, "روابط الشبكة المحلية/الخاصة مرفوضة", "Local/private network links are refused"));
        }
        return url;
    }

    static boolean isPrivateHost(String host) {
        if (host.equals("localhost") || host.endsWith(".local") || host.endsWith(".internal")
                || host.equals("::1") || host.startsWith("fe80:") || host.startsWith("fc") && host.contains(":")
                || host.startsWith("fd") && host.contains(":")) {
            return true;
        }
        // صيغ مموّهة: عدد صحيح واحد أو سداسي
        if (host.matches("^\\d+$") || host.matches("^0x[0-9a-f]+$")) return true;
        java.util.regex.Matcher m = IPV4.matcher(host);
        if (m.matches()) {
            int a = Integer.parseInt(m.group(1)), b = Integer.parseInt(m.group(2));
            if (a == 0 || a == 10 || a == 127 || (a == 169 && b == 254) || (a == 172 && b >= 16 && b <= 31)
                    || (a == 192 && b == 168) || (a == 100 && b >= 64 && b <= 127) || a >= 224) {
                return true;
            }
        }
        return false;
    }

    // ---------- يوتيوب: تطبيع وسلسلة عملاء استخراج متتابعة ----------
    static boolean isYouTube(String url) {
        String h = hostOf(url).toLowerCase(Locale.ROOT);
        return h.equals("youtube.com") || h.endsWith(".youtube.com")
                || h.equals("youtu.be") || h.endsWith(".youtu.be")
                || h.equals("youtube-nocookie.com") || h.endsWith(".youtube-nocookie.com");
    }

    /** قصير/بث/مضمّن ← رابط مشاهدة نظيف بلا معلمات تتبع (si/feature). */
    static String normalizeYouTube(String url) {
        if (!isYouTube(url)) return url;
        try {
            URI u = new URI(url);
            String path = u.getPath() == null ? "" : u.getPath();
            String id = null;
            java.util.regex.Matcher m = Pattern.compile("^/(?:shorts|live|embed|v)/([A-Za-z0-9_-]{6,})").matcher(path);
            if (m.find()) id = m.group(1);
            else if (hostOf(url).endsWith("youtu.be") && path.length() > 1) id = path.substring(1).split("/")[0];
            else if (u.getQuery() != null) {
                for (String kv : u.getQuery().split("&"))
                    if (kv.startsWith("v=")) id = kv.substring(2);
            }
            if (id != null && id.matches("[A-Za-z0-9_-]{6,}")) {
                String out = "https://www.youtube.com/watch?v=" + id;
                if (u.getQuery() != null)
                    for (String kv : u.getQuery().split("&"))
                        if (kv.startsWith("list=") && kv.substring(5).matches("[A-Za-z0-9_-]+"))
                            out += "&list=" + kv.substring(5);
                return out;
            }
        } catch (Exception ignored) {}
        return url;
    }

    /**
     * عملاء استخراج يوتيوب بالترتيب المختبر: الافتراضي أولًا (ينزّل فعلًا)،
     * ثم بدائل قد تنجح حيث يطلب الافتراضي تأكيدًا أو يفرض SABR.
     * null = بلا وسيط (افتراضي yt-dlp).
     */
    static final String[] YT_CLIENTS = {null, "android_vr", "ios", "tv", "web_safari", "mweb", "web_embedded"};

    static String proxyUrl(Context c) {
        String p = prefs(c).getString(KEY_PROXY, "");
        if (p == null) return "";
        p = p.trim();
        // قائمة بيضاء صارمة: وكيل محلي/شبكي بصيغة معروفة فقط، بلا بيانات اعتماد
        if (!p.matches("^(socks5|socks5h|socks4|https?)://[A-Za-z0-9.\\-]+:\\d{1,5}$")) return "";
        int port = Integer.parseInt(p.substring(p.lastIndexOf(':') + 1));
        return port >= 1 && port <= 65535 ? p : "";
    }

    /** يضيف خيارات المحاولة: عميل بديل، وكيل المستخدم إن فعّله، جلسة تأكيد بموافقته. */
    static void applyAttempt(Context c, com.yausername.youtubedl_android.YoutubeDLRequest req,
                             String url, int attempt, java.io.File cookieJar) {
        req.addOption("--retries", "2");
        req.addOption("--socket-timeout", "20");
        String proxy = proxyUrl(c);
        if (!proxy.isEmpty()) req.addOption("--proxy", proxy);
        if (isYouTube(url)) {
            String client = YT_CLIENTS[Math.min(attempt, YT_CLIENTS.length - 1)];
            if (client != null)
                req.addOption("--extractor-args", "youtube:player_client=" + client);
            if (cookieJar != null && sessionFor(url))
                req.addOption("--cookies", cookieJar.getAbsolutePath());
        }
    }

    static String detectKind(String url) {
        String lower = url.toLowerCase(Locale.ROOT);
        if (lower.startsWith("magnet:") || lower.split("\\?")[0].endsWith(".torrent")) return "torrent";
        return "media";
    }

    static String safeName(String name, String fallback) {
        String n = name == null ? "" : name;
        int slash = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
        if (slash >= 0) n = n.substring(slash + 1);
        n = n.replaceAll("[\\u0000-\\u001f\\u007f<>:\"/\\\\|?*\\u202a-\\u202e\\u2066-\\u2069]", "_").trim();
        while (n.startsWith(".") || n.startsWith(" ")) n = n.substring(1);
        while (n.endsWith(".") || n.endsWith(" ")) n = n.substring(0, n.length() - 1);
        if (n.isEmpty()) n = fallback;
        // قص بحد البايتات مع حفظ الامتداد
        String ext = "";
        int dot = n.lastIndexOf('.');
        if (dot > 0 && n.length() - dot <= 10) { ext = n.substring(dot); n = n.substring(0, dot); }
        while (n.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 150 && !n.isEmpty()) {
            n = n.substring(0, n.length() - 1);
        }
        return n + ext;
    }

    // ---------- قائمة الانتظار ----------
    static final class Job {
        String id, url, kind, quality, status, error, output;
        String formatId = "", container = "mp4", audioFormat = "m4a", title = "";
        boolean playlist, subtitles, thumbnail, useSession;
        int progress;
        long created, sizeBytes, downloadedBytes, speedBps, etaSec = -1;

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id); o.put("url", url); o.put("kind", kind); o.put("quality", quality);
                o.put("status", status); o.put("error", error); o.put("output", output);
                o.put("playlist", playlist); o.put("useSession", useSession); o.put("subtitles", subtitles); o.put("thumbnail", thumbnail);
                o.put("progress", progress); o.put("created", created);
                o.put("formatId", formatId); o.put("container", container);
                o.put("audioFormat", audioFormat); o.put("title", title);
                o.put("sizeBytes", sizeBytes); o.put("downloadedBytes", downloadedBytes);
                o.put("speedBps", speedBps); o.put("etaSec", etaSec);
            } catch (JSONException ignored) {}
            return o;
        }

        static Job fromJson(JSONObject o) {
            Job j = new Job();
            j.id = o.optString("id"); j.url = o.optString("url"); j.kind = o.optString("kind", "media");
            j.quality = o.optString("quality", "best"); j.status = o.optString("status", "queued");
            j.error = o.optString("error"); j.output = o.optString("output");
            j.playlist = o.optBoolean("playlist"); j.useSession = o.optBoolean("useSession"); j.subtitles = o.optBoolean("subtitles");
            j.thumbnail = o.optBoolean("thumbnail"); j.progress = o.optInt("progress");
            j.created = o.optLong("created");
            j.formatId = o.optString("formatId"); j.container = o.optString("container", "mp4");
            j.audioFormat = o.optString("audioFormat", "m4a"); j.title = o.optString("title");
            j.sizeBytes = o.optLong("sizeBytes"); j.downloadedBytes = o.optLong("downloadedBytes");
            j.speedBps = o.optLong("speedBps"); j.etaSec = o.optLong("etaSec", -1);
            return j;
        }
    }

    static synchronized List<Job> loadJobs(Context c) {
        List<Job> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString(KEY_JOBS, "[]"));
            for (int i = 0; i < a.length(); i++) out.add(Job.fromJson(a.getJSONObject(i)));
        } catch (Exception ignored) {}
        return out;
    }

    static synchronized void saveJobs(Context c, List<Job> jobs) {
        JSONArray a = new JSONArray();
        for (Job j : jobs) a.put(j.toJson());
        prefs(c).edit().putString(KEY_JOBS, a.toString()).apply();
    }

    static synchronized void upsert(Context c, Job job) {
        List<Job> jobs = loadJobs(c);
        boolean found = false;
        for (int i = 0; i < jobs.size(); i++) {
            if (jobs.get(i).id.equals(job.id)) { jobs.set(i, job); found = true; break; }
        }
        if (!found) jobs.add(job);
        saveJobs(c, jobs);
    }

    static synchronized Job nextQueued(Context c) {
        for (Job j : loadJobs(c)) if ("queued".equals(j.status)) return j;
        return null;
    }

    static String fmtBytes(long b) {
        if (b <= 0) return "—";
        if (b < 1024) return b + " B";
        double v = b; String[] u = {"KB", "MB", "GB", "TB"}; int i = -1;
        while (v >= 1024 && i < 3) { v /= 1024; i++; }
        return String.format(Locale.US, v >= 100 ? "%.0f %s" : "%.1f %s", v, u[i]);
    }

    static String fmtSpeed(long bps) { return bps <= 0 ? "—" : fmtBytes(bps) + "/s"; }

    static String fmtEta(long sec) {
        if (sec < 0) return "—";
        if (sec < 60) return sec + "s";
        if (sec < 3600) return (sec / 60) + "m " + (sec % 60) + "s";
        return (sec / 3600) + "h " + ((sec % 3600) / 60) + "m";
    }

    static String hostOf(String url) {
        try {
            String h = new URI(url).getHost();
            return h == null ? "magnet" : h;
        } catch (Exception e) {
            return url.startsWith("magnet:") ? "magnet" : "";
        }
    }

    /** نوع التأكيد الإضافي الذي يطلبه الموقع، أو null إن لم يكن تأكيدًا. */
    static String classifyConfirm(String raw) {
        String l = raw == null ? "" : raw.toLowerCase(Locale.ROOT);
        if (l.contains("not a bot") || l.contains("captcha") || l.contains("unusual traffic")
                || l.contains("confirm you're") || l.contains("confirm you’re"))
            return "bot";
        if (l.contains("confirm your age") || l.contains("age-restricted") || l.contains("age restricted") || l.contains("inappropriate for some")
                || l.contains("confirm your age"))
            return "age";
        if (l.contains("sign in") || l.contains("login") || l.contains("log in")
                || l.contains("cookies") || l.contains("authentication"))
            return "login";
        if (l.contains("403") || l.contains("forbidden"))
            return "forbidden";
        if (l.contains("unavailable") || l.contains("private video")
                || l.contains("removed") || l.contains("not available"))
            return "unavailable";
        return null;
    }

    static String friendlyError(Context c, String raw) {
        String s = raw == null ? "" : raw;
        String l = s.toLowerCase(Locale.ROOT);
        if (l.contains("drm")) return t(c, "المحتوى محمي بـ DRM ولا يتجاوزه سيل", "Content is DRM-protected; Sayl does not circumvent it");
        if (l.contains("sign in") || l.contains("login") || l.contains("cookies"))
            return t(c, "يتطلب الموقع تسجيل دخول؛ سيل لا يستخرج كوكيز المتصفح", "Site requires sign-in; Sayl does not extract browser cookies");
        if (l.contains("confirm your age") || l.contains("age-restricted")) return t(c, "الموقع يطلب تأكيدًا إضافيًا؛ سيل لا يقيّد بالعمر ولا يستخرج كوكيز", "Site asks for extra confirmation; Sayl has no age gates and extracts no cookies");
        if (l.contains("not available") || l.contains("unavailable") || l.contains("private"))
            return t(c, "المحتوى غير متاح أو خاص", "Content unavailable or private");
        if (l.contains("429") || l.contains("too many"))
            return t(c, "الموقع يحدّ الطلبات مؤقتًا؛ حاول لاحقًا", "Site is rate-limiting; try later");
        String first = s.lines().filter(x -> !x.isBlank()).findFirst().orElse("");
        if (first.length() > 220) first = first.substring(0, 220);
        return first.isEmpty() ? t(c, "فشل التحميل", "Download failed") : first;
    }
}
