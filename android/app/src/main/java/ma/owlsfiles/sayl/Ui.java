package ma.owlsfiles.sayl;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.TextView;

/**
 * نظام تصميم سيل 2027: هوية زمردية ذهبية أصلية، أيقونات مرسومة بالشيفرة
 * (لا أصول خارجية، فكل بايت شيفرة سيل)، موجة هوية، وحلقة تقدم.
 * ألوان متباينة WCAG: نص رئيسي >12:1 وثانوي >7:1 في الوضعين.
 */
final class Ui {
    /**
     * ألوان شريطي النظام ومظهرهما. لا يُلمس WindowInsetsController قبل
     * وجود DecorView: على MIUI ينهار getInsetsController() نفسه بـNPE
     * داخلي إن استُدعي قبل setContentView (انهيار بدء 0.7.0). لذلك
     * يُستدعى هذا بعد setContentView، ويؤجَّل لما بعد attach، وبحارس null.
     */
    static void applySystemBars(android.app.Activity act, Theme th) {
        android.view.Window w = act.getWindow();
        if (w == null) return;
        w.setStatusBarColor(th.bg);
        w.setNavigationBarColor(th.bg);
        if (th.dark) return;
        View decor = w.peekDecorView();
        if (decor == null) return; // لم تُنشأ بعد؛ الاستدعاء بعد setContentView يضمنها
        Runnable apply = () -> {
            android.view.WindowInsetsController ic = w.getInsetsController();
            if (ic == null) return;
            int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            ic.setSystemBarsAppearance(mask, mask);
        };
        if (decor.isAttachedToWindow()) decor.post(apply);
        else decor.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {
                v.removeOnAttachStateChangeListener(this);
                v.post(apply);
            }
            @Override public void onViewDetachedFromWindow(View v) { }
        });
    }

    /** متحكم insets آمن: null إن لم توجد DecorView بعد، فلا NPE داخلي. */
    static android.view.WindowInsetsController insetsController(android.app.Activity act) {
        android.view.Window w = act.getWindow();
        if (w == null || w.peekDecorView() == null) return null;
        return w.getInsetsController();
    }

    static void ripple(View v, Theme th) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(v.getContext(), 24));
        android.graphics.drawable.StateListDrawable fg =
                new android.graphics.drawable.StateListDrawable();
        GradientDrawable ring = new GradientDrawable();
        ring.setColor(Color.TRANSPARENT);
        ring.setCornerRadius(dp(v.getContext(), 24));
        ring.setStroke(dp(v.getContext(), 2), th.gold);
        fg.addState(new int[]{android.R.attr.state_focused}, ring);
        fg.addState(new int[]{}, new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Color.argb(70, 227, 179, 65)), null, mask));
        v.setForeground(fg);
        v.setClickable(true);
        v.setFocusable(true);
    }

    /** دلالات وصولية: زر قابل للتركيز مع وصف وحالة اختيار منطوقة. */
    static void a11y(View v, String desc, Boolean selected) {
        v.setContentDescription(desc);
        v.setFocusable(true);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        if (selected != null) v.setSelected(selected);
        role(v, "android.widget.Button", selected, null);
    }

    /** دور وصولية حقيقي: Button/Tab/Switch/RadioButton مع حالة. */
    static void role(View v, String cls, Boolean selected, Boolean checked) {
        v.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(cls);
                if (selected != null) info.setSelected(selected);
                if (checked != null) { info.setCheckable(true); info.setChecked(checked); }
            }
        });
        if (selected != null) v.setSelected(selected);
    }

    /** خلفية اختيار موحدة: سطح زمردي بحد ذهبي ونصف قطر ثابت لا يتشوه. */
    static GradientDrawable selBg(Context ctx, Theme th) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(th.goldSoft);
        g.setCornerRadius(dp(ctx, 18));
        g.setStroke(Math.max(1, dp(ctx, 1)), th.gold);
        return g;
    }

    static void heading(TextView tv) {
        tv.setAccessibilityHeading(true);
    }

    static boolean reducedMotion(Context ctx) {
        try {
            return android.provider.Settings.Global.getFloat(ctx.getContentResolver(),
                    android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
        } catch (Exception e) { return false; }
    }

    private Ui() {}

    static final class Theme {
        final boolean dark;
        final int bg, surface, surface2, ink, muted, faint, line;
        final int emerald, emeraldDeep, gold, goldSoft, onGold, danger, dangerBg, ok;

        Theme(boolean dark) {
            this.dark = dark;
            if (dark) {
                bg = c("#07120E"); surface = c("#10201A"); surface2 = c("#172B22");
                ink = c("#F4F8F4"); muted = c("#B7CDBE"); faint = c("#8FA99A");
                line = c("#4A7A5F");
                emerald = c("#35B98A"); emeraldDeep = c("#06392B");
                gold = c("#F2B93B"); goldSoft = c("#173D2E"); onGold = c("#1C1300");
                danger = c("#FFB4A2"); dangerBg = c("#3A1D16"); ok = c("#7FE3B1");
            } else {
                bg = c("#F4F1E6"); surface = c("#FFFFFF"); surface2 = c("#EAF2EC");
                ink = c("#0C1F17"); muted = c("#2E4A3C"); faint = c("#3D574A");
                line = c("#7FA38C");
                emerald = c("#0B6B4F"); emeraldDeep = c("#06392B");
                gold = c("#7A4D00"); goldSoft = c("#FBEDCB"); onGold = c("#1C1300");
                danger = c("#8F1D1D"); dangerBg = c("#FBE9E4"); ok = c("#0B6B4F");
            }
        }
        private static int c(String s) { return Color.parseColor(s); }
    }

    static int dp(Context ctx, float v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    static TextView text(Context ctx, String s, float sp, int color, boolean bold) {
        TextView tv = new TextView(ctx);
        tv.setText(s);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        tv.setLineSpacing(0, 1.3f);
        if (bold) tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        else tv.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        return tv;
    }

    /** بطاقة بسطح وحدّ شعري وظل خفيف عبر طبقة سفلية. */
    static GradientDrawable card(Context ctx, Theme th, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(th.surface);
        g.setCornerRadius(dp(ctx, radius));
        g.setStroke(Math.max(1, dp(ctx, 1)), th.line);
        return g;
    }

    static GradientDrawable pill(Context ctx, int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(ctx, 999));
        if (stroke != 0) g.setStroke(Math.max(1, dp(ctx, 1)), stroke);
        return g;
    }

    /** زر الإجراء الرئيسي: تدرّج ذهبي مائل. */
    static GradientDrawable goldGradient(Context ctx, Theme th) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{th.dark ? c2("#FFD166") : c2("#E8A90C"),
                        th.dark ? c2("#F09A1D") : c2("#B97A00")});
        g.setCornerRadius(dp(ctx, 20));
        return g;
    }

    static GradientDrawable emeraldGradient(Context ctx) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{c2("#0E7A5C"), c2("#06392B")});
        g.setCornerRadius(dp(ctx, 28));
        return g;
    }

    private static int c2(String s) { return Color.parseColor(s); }

    /** أيقونات خطية أصلية مرسومة بالشيفرة، شبكة 24. */
    static final class Icon extends Drawable {
        static final int HOME = 1, DOWNLOAD = 2, PLAY = 3, LIBRARY = 4, MORE = 5,
                SUN = 6, MOON = 7, LINK = 8, PASTE = 9, CLOSE = 10, CHECK = 11,
                ALERT = 12, MUSIC = 13, FILM = 14, IMAGE = 15, SEARCH = 16,
                GLOBE = 17, PAUSE = 18, NEXT = 19, PREV = 20, TRASH = 21,
                REFRESH = 22, BOLT = 23, FILE = 24, MAGNET = 25, LIST = 26,
                SUBS = 27, THUMB = 28, WAVE = 29, INFO = 30,
                REPEAT = 32, SHUFFLE = 33, BACK = 34;
        private final int kind, color;
        private final float width;

        Icon(int kind, int color, float widthDp) {
            this.kind = kind; this.color = color; this.width = widthDp;
        }

        @Override public void draw(Canvas cv) {
            RectF b = new RectF(getBounds());
            float u = Math.min(b.width(), b.height()) / 24f;
            float ox = b.left + (b.width() - 24 * u) / 2, oy = b.top + (b.height() - 24 * u) / 2;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1.4f, width * u));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            Path path = new Path();
            switch (kind) {
                case HOME:
                    path.moveTo(ox + 4 * u, oy + 11 * u);
                    path.lineTo(ox + 12 * u, oy + 4 * u);
                    path.lineTo(ox + 20 * u, oy + 11 * u);
                    path.moveTo(ox + 6 * u, oy + 9.5f * u);
                    path.lineTo(ox + 6 * u, oy + 20 * u);
                    path.lineTo(ox + 18 * u, oy + 20 * u);
                    path.lineTo(ox + 18 * u, oy + 9.5f * u);
                    break;
                case DOWNLOAD:
                    path.moveTo(ox + 12 * u, oy + 4 * u);
                    path.lineTo(ox + 12 * u, oy + 15 * u);
                    path.moveTo(ox + 6.5f * u, oy + 10 * u);
                    path.lineTo(ox + 12 * u, oy + 15.5f * u);
                    path.lineTo(ox + 17.5f * u, oy + 10 * u);
                    path.moveTo(ox + 4 * u, oy + 20 * u);
                    path.lineTo(ox + 20 * u, oy + 20 * u);
                    break;
                case PLAY:
                    p.setStyle(Paint.Style.FILL);
                    path.moveTo(ox + 8 * u, oy + 5 * u);
                    path.lineTo(ox + 19 * u, oy + 12 * u);
                    path.lineTo(ox + 8 * u, oy + 19 * u);
                    path.close();
                    break;
                case PAUSE:
                    p.setStyle(Paint.Style.FILL);
                    cv.drawRoundRect(ox + 7 * u, oy + 5 * u, ox + 10.5f * u, oy + 19 * u, u, u, p);
                    cv.drawRoundRect(ox + 13.5f * u, oy + 5 * u, ox + 17 * u, oy + 19 * u, u, u, p);
                    return;
                case LIBRARY:
                    path.moveTo(ox + 5 * u, oy + 4 * u);
                    path.lineTo(ox + 5 * u, oy + 20 * u);
                    path.moveTo(ox + 10 * u, oy + 4 * u);
                    path.lineTo(ox + 10 * u, oy + 20 * u);
                    path.moveTo(ox + 14.5f * u, oy + 5.5f * u);
                    path.lineTo(ox + 18.5f * u, oy + 19 * u);
                    break;
                case MORE:
                    p.setStyle(Paint.Style.FILL);
                    for (float x : new float[]{5, 12, 19})
                        cv.drawCircle(ox + x * u, oy + 12 * u, 1.7f * u, p);
                    return;
                case SUN:
                    cv.drawCircle(ox + 12 * u, oy + 12 * u, 4 * u, p);
                    for (int i = 0; i < 8; i++) {
                        double a = i * Math.PI / 4;
                        path.moveTo(ox + (float) (12 + 6.5 * Math.cos(a)) * u,
                                oy + (float) (12 + 6.5 * Math.sin(a)) * u);
                        path.lineTo(ox + (float) (12 + 8.5 * Math.cos(a)) * u,
                                oy + (float) (12 + 8.5 * Math.sin(a)) * u);
                    }
                    break;
                case MOON:
                    path.moveTo(ox + 20 * u, oy + 14.5f * u);
                    path.cubicTo(ox + 15 * u, oy + 16 * u, ox + 8.5f * u, oy + 12.5f * u,
                            ox + 9.5f * u, oy + 5 * u);
                    path.cubicTo(ox + 5 * u, oy + 7 * u, ox + 3.5f * u, oy + 12 * u,
                            ox + 6.5f * u, oy + 16.5f * u);
                    path.cubicTo(ox + 9.5f * u, oy + 20.5f * u, ox + 16 * u, oy + 20.5f * u,
                            ox + 20 * u, oy + 14.5f * u);
                    break;
                case LINK:
                    path.moveTo(ox + 10 * u, oy + 14 * u);
                    path.lineTo(ox + 14 * u, oy + 10 * u);
                    path.moveTo(ox + 8.5f * u, oy + 11.5f * u);
                    path.lineTo(ox + 6 * u, oy + 14 * u);
                    path.cubicTo(ox + 4 * u, oy + 16 * u, ox + 4 * u, oy + 19 * u,
                            ox + 6 * u, oy + 20 * u);
                    path.cubicTo(ox + 8 * u, oy + 21 * u, ox + 10 * u, oy + 20 * u,
                            ox + 11.5f * u, oy + 18.5f * u);
                    path.moveTo(ox + 15.5f * u, oy + 12.5f * u);
                    path.lineTo(ox + 18 * u, oy + 10 * u);
                    path.cubicTo(ox + 20 * u, oy + 8 * u, ox + 20 * u, oy + 5 * u,
                            ox + 18 * u, oy + 4 * u);
                    path.cubicTo(ox + 16 * u, oy + 3 * u, ox + 14 * u, oy + 4 * u,
                            ox + 12.5f * u, oy + 5.5f * u);
                    break;
                case PASTE:
                    cv.drawRoundRect(ox + 6 * u, oy + 4 * u, ox + 18 * u, oy + 21 * u,
                            2 * u, 2 * u, p);
                    path.moveTo(ox + 9.5f * u, oy + 4 * u);
                    path.lineTo(ox + 14.5f * u, oy + 4 * u);
                    break;
                case CLOSE:
                    path.moveTo(ox + 6 * u, oy + 6 * u);
                    path.lineTo(ox + 18 * u, oy + 18 * u);
                    path.moveTo(ox + 18 * u, oy + 6 * u);
                    path.lineTo(ox + 6 * u, oy + 18 * u);
                    break;
                case CHECK:
                    path.moveTo(ox + 5 * u, oy + 12.5f * u);
                    path.lineTo(ox + 10 * u, oy + 17.5f * u);
                    path.lineTo(ox + 19 * u, oy + 7 * u);
                    break;
                case ALERT:
                    path.moveTo(ox + 12 * u, oy + 4 * u);
                    path.lineTo(ox + 21 * u, oy + 20 * u);
                    path.lineTo(ox + 3 * u, oy + 20 * u);
                    path.close();
                    path.moveTo(ox + 12 * u, oy + 10 * u);
                    path.lineTo(ox + 12 * u, oy + 15 * u);
                    cv.drawPath(path, p);
                    p.setStyle(Paint.Style.FILL);
                    cv.drawCircle(ox + 12 * u, oy + 17.8f * u, 1.1f * u, p);
                    return;
                case MUSIC:
                    path.moveTo(ox + 9 * u, oy + 18 * u);
                    path.lineTo(ox + 9 * u, oy + 6 * u);
                    path.lineTo(ox + 19 * u, oy + 4 * u);
                    path.lineTo(ox + 19 * u, oy + 16 * u);
                    cv.drawPath(path, p);
                    p.setStyle(Paint.Style.FILL);
                    cv.drawCircle(ox + 6.5f * u, oy + 18 * u, 2.6f * u, p);
                    cv.drawCircle(ox + 16.5f * u, oy + 16 * u, 2.6f * u, p);
                    return;
                case FILM:
                    cv.drawRoundRect(ox + 3.5f * u, oy + 5 * u, ox + 20.5f * u, oy + 19 * u,
                            2.5f * u, 2.5f * u, p);
                    path.moveTo(ox + 7.5f * u, oy + 5 * u);
                    path.lineTo(ox + 7.5f * u, oy + 19 * u);
                    path.moveTo(ox + 16.5f * u, oy + 5 * u);
                    path.lineTo(ox + 16.5f * u, oy + 19 * u);
                    break;
                case IMAGE:
                    cv.drawRoundRect(ox + 3.5f * u, oy + 5 * u, ox + 20.5f * u, oy + 19 * u,
                            2.5f * u, 2.5f * u, p);
                    cv.drawCircle(ox + 8.5f * u, oy + 10 * u, 1.6f * u, p);
                    path.moveTo(ox + 4 * u, oy + 17 * u);
                    path.lineTo(ox + 10 * u, oy + 12 * u);
                    path.lineTo(ox + 14 * u, oy + 15.5f * u);
                    path.lineTo(ox + 17 * u, oy + 13 * u);
                    path.lineTo(ox + 20 * u, oy + 16 * u);
                    break;
                case SEARCH:
                    cv.drawCircle(ox + 10.5f * u, oy + 10.5f * u, 6 * u, p);
                    path.moveTo(ox + 15.5f * u, oy + 15.5f * u);
                    path.lineTo(ox + 20.5f * u, oy + 20.5f * u);
                    break;
                case GLOBE:
                    cv.drawCircle(ox + 12 * u, oy + 12 * u, 8.5f * u, p);
                    path.moveTo(ox + 3.5f * u, oy + 12 * u);
                    path.lineTo(ox + 20.5f * u, oy + 12 * u);
                    path.moveTo(ox + 12 * u, oy + 3.5f * u);
                    path.cubicTo(ox + 8 * u, oy + 8 * u, ox + 8 * u, oy + 16 * u,
                            ox + 12 * u, oy + 20.5f * u);
                    path.cubicTo(ox + 16 * u, oy + 16 * u, ox + 16 * u, oy + 8 * u,
                            ox + 12 * u, oy + 3.5f * u);
                    break;
                case NEXT:
                    p.setStyle(Paint.Style.FILL);
                    path.moveTo(ox + 6 * u, oy + 6 * u);
                    path.lineTo(ox + 15 * u, oy + 12 * u);
                    path.lineTo(ox + 6 * u, oy + 18 * u);
                    path.close();
                    cv.drawPath(path, p);
                    cv.drawRoundRect(ox + 16.5f * u, oy + 6 * u, ox + 19 * u, oy + 18 * u, u, u, p);
                    return;
                case PREV:
                    p.setStyle(Paint.Style.FILL);
                    path.moveTo(ox + 18 * u, oy + 6 * u);
                    path.lineTo(ox + 9 * u, oy + 12 * u);
                    path.lineTo(ox + 18 * u, oy + 18 * u);
                    path.close();
                    cv.drawPath(path, p);
                    cv.drawRoundRect(ox + 5 * u, oy + 6 * u, ox + 7.5f * u, oy + 18 * u, u, u, p);
                    return;
                case TRASH:
                    path.moveTo(ox + 4 * u, oy + 7 * u);
                    path.lineTo(ox + 20 * u, oy + 7 * u);
                    path.moveTo(ox + 9 * u, oy + 7 * u);
                    path.lineTo(ox + 10 * u, oy + 4 * u);
                    path.lineTo(ox + 14 * u, oy + 4 * u);
                    path.lineTo(ox + 15 * u, oy + 7 * u);
                    path.moveTo(ox + 6.5f * u, oy + 7 * u);
                    path.lineTo(ox + 7.5f * u, oy + 20 * u);
                    path.lineTo(ox + 16.5f * u, oy + 20 * u);
                    path.lineTo(ox + 17.5f * u, oy + 7 * u);
                    break;
                case REFRESH:
                    path.moveTo(ox + 19.5f * u, oy + 12 * u);
                    path.cubicTo(ox + 19 * u, oy + 17 * u, ox + 15.5f * u, oy + 20 * u,
                            ox + 11 * u, oy + 19.5f * u);
                    path.cubicTo(ox + 6 * u, oy + 19 * u, ox + 4 * u, oy + 15 * u,
                            ox + 5 * u, oy + 10.5f * u);
                    path.cubicTo(ox + 6 * u, oy + 6 * u, ox + 10 * u, oy + 4 * u,
                            ox + 14 * u, oy + 5 * u);
                    path.moveTo(ox + 18.5f * u, oy + 3.5f * u);
                    path.lineTo(ox + 18.5f * u, oy + 9 * u);
                    path.lineTo(ox + 13 * u, oy + 8.5f * u);
                    break;
                case BOLT:
                    p.setStyle(Paint.Style.FILL);
                    path.moveTo(ox + 13 * u, oy + 3 * u);
                    path.lineTo(ox + 5.5f * u, oy + 13.5f * u);
                    path.lineTo(ox + 11 * u, oy + 13.5f * u);
                    path.lineTo(ox + 10 * u, oy + 21 * u);
                    path.lineTo(ox + 18.5f * u, oy + 10.5f * u);
                    path.lineTo(ox + 13 * u, oy + 10.5f * u);
                    path.close();
                    break;
                case FILE:
                    path.moveTo(ox + 7 * u, oy + 3.5f * u);
                    path.lineTo(ox + 14 * u, oy + 3.5f * u);
                    path.lineTo(ox + 18 * u, oy + 8 * u);
                    path.lineTo(ox + 18 * u, oy + 20.5f * u);
                    path.lineTo(ox + 7 * u, oy + 20.5f * u);
                    path.close();
                    path.moveTo(ox + 14 * u, oy + 3.5f * u);
                    path.lineTo(ox + 14 * u, oy + 8 * u);
                    path.lineTo(ox + 18 * u, oy + 8 * u);
                    break;
                case MAGNET:
                    path.moveTo(ox + 7 * u, oy + 4 * u);
                    path.lineTo(ox + 7 * u, oy + 13 * u);
                    path.cubicTo(ox + 7 * u, oy + 17.5f * u, ox + 17 * u, oy + 17.5f * u,
                            ox + 17 * u, oy + 13 * u);
                    path.lineTo(ox + 17 * u, oy + 4 * u);
                    path.moveTo(ox + 4.5f * u, oy + 8 * u);
                    path.lineTo(ox + 9.5f * u, oy + 8 * u);
                    path.moveTo(ox + 14.5f * u, oy + 8 * u);
                    path.lineTo(ox + 19.5f * u, oy + 8 * u);
                    break;
                case LIST:
                    for (float y : new float[]{7, 12, 17}) {
                        path.moveTo(ox + 9 * u, oy + y * u);
                        path.lineTo(ox + 20 * u, oy + y * u);
                    }
                    cv.drawPath(path, p);
                    p.setStyle(Paint.Style.FILL);
                    for (float y : new float[]{7, 12, 17})
                        cv.drawCircle(ox + 5 * u, oy + y * u, 1.3f * u, p);
                    return;
                case SUBS:
                    cv.drawRoundRect(ox + 3.5f * u, oy + 6 * u, ox + 20.5f * u, oy + 18 * u,
                            2.5f * u, 2.5f * u, p);
                    path.moveTo(ox + 7 * u, oy + 15 * u);
                    path.lineTo(ox + 12 * u, oy + 15 * u);
                    path.moveTo(ox + 14.5f * u, oy + 15 * u);
                    path.lineTo(ox + 17.5f * u, oy + 15 * u);
                    path.moveTo(ox + 7 * u, oy + 11 * u);
                    path.lineTo(ox + 10 * u, oy + 11 * u);
                    break;
                case THUMB:
                    cv.drawRoundRect(ox + 3.5f * u, oy + 6 * u, ox + 20.5f * u, oy + 18 * u,
                            2.5f * u, 2.5f * u, p);
                    path.moveTo(ox + 10.5f * u, oy + 9.5f * u);
                    path.lineTo(ox + 15 * u, oy + 12 * u);
                    path.lineTo(ox + 10.5f * u, oy + 14.5f * u);
                    path.close();
                    break;
                case WAVE:
                    for (float[] w : new float[][]{{15, 5}, {12, 8}, {9, 11}}) {
                        path.moveTo(ox + 3 * u, oy + w[0] * u);
                        path.cubicTo(ox + 7 * u, oy + (w[0] - 4) * u, ox + 10 * u, oy + (w[0] + 4) * u,
                                ox + 14 * u, oy + w[0] * u);
                        path.cubicTo(ox + 17 * u, oy + (w[0] - 3) * u, ox + 19 * u, oy + (w[0] + 2) * u,
                                ox + 21 * u, oy + w[0] * u);
                    }
                    break;
                case INFO:
                    cv.drawCircle(ox + 12 * u, oy + 12 * u, 8.5f * u, p);
                    path.moveTo(ox + 12 * u, oy + 11 * u);
                    path.lineTo(ox + 12 * u, oy + 16.5f * u);
                    cv.drawPath(path, p);
                    p.setStyle(Paint.Style.FILL);
                    cv.drawCircle(ox + 12 * u, oy + 7.8f * u, 1.2f * u, p);
                    return;
                case REPEAT:
                    path.moveTo(ox + 17 * u, oy + 7 * u);
                    path.lineTo(ox + 7 * u, oy + 7 * u);
                    path.cubicTo(ox + 4 * u, oy + 7 * u, ox + 4 * u, oy + 12 * u,
                            ox + 7 * u, oy + 12 * u);
                    path.moveTo(ox + 7 * u, oy + 17 * u);
                    path.lineTo(ox + 17 * u, oy + 17 * u);
                    path.cubicTo(ox + 20 * u, oy + 17 * u, ox + 20 * u, oy + 12 * u,
                            ox + 17 * u, oy + 12 * u);
                    path.moveTo(ox + 14.5f * u, oy + 4 * u);
                    path.lineTo(ox + 17.5f * u, oy + 7 * u);
                    path.lineTo(ox + 14.5f * u, oy + 10 * u);
                    path.moveTo(ox + 9.5f * u, oy + 14 * u);
                    path.lineTo(ox + 6.5f * u, oy + 17 * u);
                    path.lineTo(ox + 9.5f * u, oy + 20 * u);
                    break;
                case SHUFFLE:
                    path.moveTo(ox + 4 * u, oy + 7 * u);
                    path.cubicTo(ox + 10 * u, oy + 7 * u, ox + 14 * u, oy + 17 * u,
                            ox + 20 * u, oy + 17 * u);
                    path.moveTo(ox + 4 * u, oy + 17 * u);
                    path.cubicTo(ox + 10 * u, oy + 17 * u, ox + 14 * u, oy + 7 * u,
                            ox + 20 * u, oy + 7 * u);
                    path.moveTo(ox + 17 * u, oy + 4 * u);
                    path.lineTo(ox + 20 * u, oy + 7 * u);
                    path.lineTo(ox + 17 * u, oy + 10 * u);
                    path.moveTo(ox + 17 * u, oy + 14 * u);
                    path.lineTo(ox + 20 * u, oy + 17 * u);
                    path.lineTo(ox + 17 * u, oy + 20 * u);
                    break;
                case BACK:
                    path.moveTo(ox + 15 * u, oy + 5 * u);
                    path.lineTo(ox + 8 * u, oy + 12 * u);
                    path.lineTo(ox + 15 * u, oy + 19 * u);
                    break;
                default:
                    break;
            }
            cv.drawPath(path, p);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(android.graphics.ColorFilter f) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** موجة هوية سيل: ثلاث طبقات متدفقة بتدرّج ذهبي/زمردي. */
    static final class WaveView extends View {
        private final boolean onDark;
        private float phase;
        private android.animation.ValueAnimator anim;
        WaveView(Context ctx, boolean onDark) {
            super(ctx); this.onDark = onDark;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (reducedMotion(getContext())) return;
            anim = android.animation.ValueAnimator.ofFloat(0f, (float) (Math.PI * 2));
            anim.setDuration(9000);
            anim.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            anim.setInterpolator(new android.view.animation.LinearInterpolator());
            anim.addUpdateListener(a -> { phase = (Float) a.getAnimatedValue(); invalidate(); });
            anim.start();
        }
        @Override protected void onDetachedFromWindow() {
            if (anim != null) anim.cancel();
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas cv) {
            super.onDraw(cv);
            float w = getWidth(), h = getHeight();
            float[][] layers = {
                    {0.30f, 0.16f, 0.55f}, {0.48f, 0.20f, 0.38f}, {0.68f, 0.24f, 0.26f}};
            int[] cols = onDark
                    ? new int[]{c2("#F2B93B"), c2("#2FA37C"), c2("#0E7A5C")}
                    : new int[]{c2("#C98A00"), c2("#0E7A5C"), c2("#06392B")};
            for (int i = 0; i < layers.length; i++) {
                float base = h * layers[i][0] + (float) Math.sin(phase + i * 1.3) * h * 0.02f;
                float amp = h * layers[i][1] * (1f + 0.18f * (float) Math.sin(phase * 0.7 + i));
                Path p = new Path();
                p.moveTo(0, base);
                p.cubicTo(w * 0.22f, base - amp, w * 0.38f, base + amp, w * 0.58f, base);
                p.cubicTo(w * 0.76f, base - amp * 0.8f, w * 0.88f, base + amp * 0.6f, w, base - amp * 0.3f);
                p.lineTo(w, h);
                p.lineTo(0, h);
                p.close();
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                paint.setShader(new LinearGradient(0, base - amp, w, h,
                        cols[i], Color.TRANSPARENT, Shader.TileMode.CLAMP));
                paint.setAlpha((int) (255 * layers[i][2]));
                cv.drawPath(p, paint);
                Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setStrokeWidth(Math.max(1.5f, h * 0.012f));
                stroke.setColor(cols[i]);
                stroke.setAlpha(200);
                Path line = new Path();
                line.moveTo(0, base);
                line.cubicTo(w * 0.22f, base - amp, w * 0.38f, base + amp, w * 0.58f, base);
                line.cubicTo(w * 0.76f, base - amp * 0.8f, w * 0.88f, base + amp * 0.6f, w, base - amp * 0.3f);
                cv.drawPath(line, stroke);
            }
        }
    }

    /** حلقة تقدم بنص النسبة في وسطها. */
    static final class Ring extends View {
        private final Theme th;
        private int percent;
        Ring(Context ctx, Theme th) { super(ctx); this.th = th; }
        void setPercent(int p) { percent = Math.max(0, Math.min(100, p)); invalidate(); }

        @Override protected void onDraw(Canvas cv) {
            super.onDraw(cv);
            float w = getWidth(), h = getHeight();
            float r = Math.min(w, h) / 2f - dp(getContext(), 4);
            RectF oval = new RectF(w / 2 - r, h / 2 - r, w / 2 + r, h / 2 + r);
            Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
            track.setStyle(Paint.Style.STROKE);
            track.setStrokeWidth(dp(getContext(), 5));
            track.setColor(th.line);
            cv.drawOval(oval, track);
            Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
            arc.setStyle(Paint.Style.STROKE);
            arc.setStrokeWidth(dp(getContext(), 5));
            arc.setStrokeCap(Paint.Cap.ROUND);
            arc.setShader(new LinearGradient(oval.left, oval.top, oval.right, oval.bottom,
                    c2("#F2B93B"), c2("#0E7A5C"), Shader.TileMode.CLAMP));
            cv.drawArc(oval, -90, percent * 3.6f, false, arc);
            Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
            tp.setColor(th.ink);
            tp.setTextAlign(Paint.Align.CENTER);
            tp.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 13, getResources().getDisplayMetrics()));
            tp.setTypeface(Typeface.DEFAULT_BOLD);
            cv.drawText(percent + "%", w / 2, h / 2 + dp(getContext(), 5), tp);
        }
    }

    /** مفتاح تبديل منزلق حقيقي: مقبض يتحرك بسلاسة، حالة منطوقة لقارئ الشاشة. */
    static final class SwitchView extends View {
        private final Theme th;
        private boolean on;
        private float pos;
        SwitchView(Context ctx, Theme th, boolean on) {
            super(ctx); this.th = th; this.on = on; this.pos = on ? 1f : 0f;
            setFocusable(true);
        }
        boolean isOn() { return on; }
        void setOn(boolean v, boolean animate) {
            on = v;
            setSelected(v);
            float target = v ? 1f : 0f;
            if (!animate || reducedMotion(getContext())) { pos = target; invalidate(); return; }
            android.animation.ValueAnimator a =
                    android.animation.ValueAnimator.ofFloat(pos, target);
            a.setDuration(220);
            a.setInterpolator(new android.view.animation.DecelerateInterpolator());
            a.addUpdateListener(x -> { pos = (Float) x.getAnimatedValue(); invalidate(); });
            a.start();
        }
        @Override protected void onDraw(Canvas cv) {
            super.onDraw(cv);
            float w = getWidth(), h = getHeight();
            float trackH = dp(getContext(), 32), trackW = dp(getContext(), 56);
            float x0 = (w - trackW) / 2f, y0 = (h - trackH) / 2f;
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
            track.setColor(on ? th.emerald : th.surface2);
            cv.drawRoundRect(x0, y0, x0 + trackW, y0 + trackH, trackH / 2, trackH / 2, track);
            if (!on) {
                Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setStrokeWidth(dp(getContext(), 1));
                stroke.setColor(th.line);
                cv.drawRoundRect(x0, y0, x0 + trackW, y0 + trackH, trackH / 2, trackH / 2, stroke);
            }
            float r = dp(getContext(), 12);
            float travel = trackW - r * 2 - dp(getContext(), 8);
            float cx = rtl ? x0 + trackW - dp(getContext(), 4) - r - travel * pos
                    : x0 + dp(getContext(), 4) + r + travel * pos;
            Paint thumb = new Paint(Paint.ANTI_ALIAS_FLAG);
            thumb.setColor(on ? Color.parseColor("#F2B93B") : th.faint);
            thumb.setShadowLayer(dp(getContext(), 3), 0, dp(getContext(), 1),
                    Color.argb(90, 0, 0, 0));
            cv.drawCircle(cx, y0 + trackH / 2, r, thumb);
        }
        @Override public void onInitializeAccessibilityNodeInfo(
                android.view.accessibility.AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName("android.widget.Switch");
            info.setCheckable(true);
            info.setChecked(on);
        }
    }

    /** معادل صوت متحرك لعمل الصوت الفني. */
    static final class EqView extends View {
        private final Theme th;
        private float phase;
        private boolean playing;
        private android.animation.ValueAnimator anim;
        EqView(Context ctx, Theme th) {
            super(ctx); this.th = th;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        void setPlaying(boolean p) { playing = p; invalidate(); }
        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (reducedMotion(getContext())) return;
            anim = android.animation.ValueAnimator.ofFloat(0f, (float) (Math.PI * 2));
            anim.setDuration(1400);
            anim.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            anim.setInterpolator(new android.view.animation.LinearInterpolator());
            anim.addUpdateListener(a -> { phase = (Float) a.getAnimatedValue(); if (playing) invalidate(); });
            anim.start();
        }
        @Override protected void onDetachedFromWindow() {
            if (anim != null) anim.cancel();
            super.onDetachedFromWindow();
        }
        @Override protected void onDraw(Canvas cv) {
            super.onDraw(cv);
            int bars = 28;
            float w = getWidth(), h = getHeight();
            float bw = w / (bars * 1.7f);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            for (int i = 0; i < bars; i++) {
                double v = playing
                        ? 0.25 + 0.7 * Math.abs(Math.sin(phase * 2 + i * 0.55)
                                * Math.cos(phase + i * 0.23))
                        : 0.18;
                float bh = (float) (h * v);
                float x = i * (w / bars) + bw * 0.35f;
                p.setColor(i % 5 == 0 ? Color.parseColor("#F2B93B") : Color.parseColor("#2FA37C"));
                cv.drawRoundRect(x, (h - bh) / 2, x + bw, (h + bh) / 2, bw / 2, bw / 2, p);
            }
        }
    }
}
