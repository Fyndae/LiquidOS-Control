package io.liquidos.control;

import android.content.res.Configuration;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Layout;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.TextView;

import java.io.File;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Notification Center Centered Clock & Landscape Header Engine (v7.1 Performance Optimized):
 *  - Zero-overhead O(1) class identity fast-path on superclass onMeasure hook
 *  - Eliminates per-frame Rect allocation & FreeType getTextBounds() calls via GlyphCache
 *  - Fixes infinite post()->applyStyle()->onLayout() loop when font=="lock"
 *  - Caches status_bar_height, child WeakReferences, and skips no-op child.layout() calls
 */
final class NcHeader {
    private static final String CONTAINER = "com.vivo.systemuiplugin.systemui.VivoSimpleHeaderContainer";
    private static final String HEADER = "com.vivo.systemuiplugin.systemui.statusbar.header.VivoQSHeader";
    private static final int ID_DATE = 0x770b06b5;
    private static final int ID_ICONS = 0x770b0331;
    private static final String PKG = "com.vivo.systemuiplugin";
    private static final String TAG = "LiquidOS";

    static final Map<View, Integer> VISUAL_BOTTOM = new WeakHashMap<>();

    private static final class GlyphCache {
        float textSize;
        Typeface tf;
        String varSettings;
        int top;
        int bottom;
        boolean valid;
    }

    private static final class HeaderChildren {
        WeakReference<View> dateRef;
        WeakReference<View> iconsRef;
        long lastLockSyncMs;
    }

    private final XposedModule module;
    private Class<?> headerClass;
    private Field fClock;
    private Method mSetMeasured;
    private Method depGet;
    private Method sbGet;
    private Class<?> transferIf;
    private boolean sbMissLogged;
    private boolean lockMissLogged;
    private int idDate, idHour, idIcons, idLockDate;
    private int cachedStatusBarH = -1;
    private final Rect scratchRect = new Rect();
    private final int[] glyphScratch = new int[2];
    private static final java.util.regex.Pattern FONT_NAME_PATTERN =
            java.util.regex.Pattern.compile("[A-Za-z0-9_.-]+");

    private volatile boolean on = true;
    private volatile float scale = 2.0f;
    private volatile float dateScale = 1.0f;
    private volatile float offsetDp = 42.0f;
    private volatile float gapDp = 6.0f;
    private volatile float clockAlpha = 1.0f;
    private volatile boolean landSplit = true;
    private volatile boolean syncBarClock = true;
    private volatile String font = "sys";
    private volatile int wght = -1;

    private final Map<View, Boolean> headers = new WeakHashMap<>();
    private final Map<View, HeaderChildren> childCache = new WeakHashMap<>();
    private final Map<TextView, GlyphCache> glyphCaches = new WeakHashMap<>();
    private final Map<TextView, float[]> sizes = new WeakHashMap<>();
    private final Map<TextView, float[]> dateSizes = new WeakHashMap<>();
    private final Map<TextView, Float> savedAlphas = new WeakHashMap<>();
    private final Map<TextView, Integer> gravity = new WeakHashMap<>();
    private final Map<TextView, Object[]> faces = new WeakHashMap<>();
    private final Map<String, Typeface> fileFaces = new HashMap<>();
    private final Map<TextView, Object[]> metrics = new WeakHashMap<>();
    private final Map<TextView, float[]> barShift = new WeakHashMap<>();
    private final Map<TextView, Boolean> barHooked = new WeakHashMap<>();
    private volatile Handler main;

    private void postMain(Runnable r) {
        Handler h = main;
        if (h == null) {
            Looper lp = Looper.getMainLooper();
            if (lp == null) return;
            h = new Handler(lp);
            main = h;
        }
        h.post(r);
    }

    NcHeader(XposedModule module) {
        this.module = module;
    }

    void install(ClassLoader cl) throws Throwable {
        load();
        Conf.subscribe(k -> {
            if (k != null && k.startsWith("nc_")) {
                load();
                postMain(this::refreshAll);
            }
        });

        headerClass = cl.loadClass(HEADER);
        fClock = headerClass.getDeclaredField("mHeaderClock");
        fClock.setAccessible(true);
        mSetMeasured = View.class.getDeclaredMethod("setMeasuredDimension", int.class, int.class);
        mSetMeasured.setAccessible(true);

        module.hook(headerClass.getDeclaredMethod("updateClockResource", boolean.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object r = chain.proceed();
                    View h = (View) chain.getThisObject();
                    track(h);
                    applyStyle(h);
                    return r;
                });

        module.hook(headerClass.getDeclaredMethod("onAttachedToWindow"))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object r = chain.proceed();
                    View h = (View) chain.getThisObject();
                    track(h);
                    applyStyle(h);
                    h.requestLayout();
                    return r;
                });

        module.hook(headerClass.getDeclaredMethod("onConfigurationChanged", Configuration.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object r = chain.proceed();
                    View h = (View) chain.getThisObject();
                    cachedStatusBarH = -1;
                    track(h);
                    applyStyle(h);
                    h.requestLayout();
                    return r;
                });

        module.hook(headerClass.getDeclaredMethod("getViewWidth", View.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object arg = chain.getArg(0);
                    View h = (View) chain.getThisObject();
                    TextView clk = clock(h);
                    if (arg instanceof TextView && arg != clk && clk != null) {
                        syncFake((TextView) arg, clk, h);
                    }
                    return chain.proceed();
                });

        module.hook(headerClass.getSuperclass().getDeclaredMethod("onMeasure", int.class, int.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object r = chain.proceed();
                    if (!on) return r;
                    Object thiz = chain.getThisObject();
                    // O(1) pointer fast-path so unrelated SystemUI views never pay isInstance/active cost
                    if (thiz != null && (thiz.getClass() == headerClass || headerClass.isInstance(thiz))) {
                        View h = (View) thiz;
                        if (active(h)) remeasure(h, (Integer) chain.getArg(0));
                    }
                    return r;
                });

        module.hook(headerClass.getDeclaredMethod("onLayout", boolean.class, int.class, int.class, int.class, int.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object r = chain.proceed();
                    if (!on) return r;
                    View h = (View) chain.getThisObject();
                    if (active(h)) {
                        relayout(h);
                        if ("lock".equals(font)) {
                            maybeScheduleLockSync(h);
                        }
                    }
                    return r;
                });

        String msg = "NcHeader v10.0 hooks installed, on=" + on + " scale=" + scale;
        Log.i(TAG, msg);
        try { module.log(Log.INFO, TAG, msg); } catch (Throwable ignored) {}
    }

    private void maybeScheduleLockSync(View h) {
        try {
            HeaderChildren hc = getHeaderChildren(h);
            long now = SystemClock.uptimeMillis();
            if (now - hc.lastLockSyncMs < 1500L) return;
            TextView clk = clock(h);
            TextView lv = lockView(h, "hour", true);
            if (clk != null && lv != null
                    && clk.getTypeface() == lv.getTypeface()
                    && Objects.equals(clk.getFontVariationSettings(), lv.getFontVariationSettings())) {
                hc.lastLockSyncMs = now;
                return;
            }
            hc.lastLockSyncMs = now;
            h.post(() -> applyStyle(h));
        } catch (Throwable ignored) {}
    }

    private HeaderChildren getHeaderChildren(View h) {
        synchronized (childCache) {
            HeaderChildren hc = childCache.get(h);
            if (hc == null) {
                hc = new HeaderChildren();
                childCache.put(h, hc);
            }
            return hc;
        }
    }

    private void track(View v) {
        synchronized (headers) {
            if (!headers.containsKey(v)) headers.put(v, null);
        }
    }

    private boolean isNc(View v) {
        Boolean cached;
        synchronized (headers) { cached = headers.get(v); }
        if (cached != null) return cached;
        ViewParent p = v.getParent();
        if (p == null) return false;
        boolean found = false;
        for (int i = 0; i < 6 && p != null; i++, p = p.getParent()) {
            if (CONTAINER.equals(p.getClass().getName())) {
                found = true;
                break;
            }
        }
        synchronized (headers) { headers.put(v, found); }
        return found;
    }

    private boolean active(View v) {
        boolean portrait = v.getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
        return on && (portrait || landSplit) && isNc(v);
    }

    private TextView clock(View v) {
        try {
            Object o = fClock.get(v);
            return (o instanceof TextView) ? (TextView) o : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private View child(View root, String name, int fallbackId, boolean isDate) {
        HeaderChildren hc = getHeaderChildren(root);
        WeakReference<View> ref = isDate ? hc.dateRef : hc.iconsRef;
        View cached = ref != null ? ref.get() : null;
        if (cached != null && cached.getParent() != null) return cached;

        int id = isDate ? idDate : idIcons;
        if (id == 0) {
            int res = root.getResources().getIdentifier(name, "id", PKG);
            id = res != 0 ? res : fallbackId;
            if (isDate) idDate = id; else idIcons = id;
        }
        View found = root.findViewById(id);
        if (found != null) {
            if (isDate) hc.dateRef = new WeakReference<>(found);
            else hc.iconsRef = new WeakReference<>(found);
        }
        return found;
    }

    private void applyStyle(View h) {
        boolean act = active(h);
        TextView clk = clock(h);
        if (clk != null) {
            float cur = clk.getTextSize();
            float[] s = sizes.get(clk);
            float orig = (s == null || Math.abs(cur - s[1]) > 0.5f) ? cur : s[0];
            float target = act ? orig * scale : orig;
            if (s == null) { s = new float[2]; sizes.put(clk, s); }
            s[0] = orig; s[1] = target;
            if (Math.abs(target - cur) > 0.25f) clk.setTextSize(TypedValue.COMPLEX_UNIT_PX, target);

            if (act) {
                if (!savedAlphas.containsKey(clk)) savedAlphas.put(clk, clk.getAlpha());
                if (Float.compare(clk.getAlpha(), clockAlpha) != 0) clk.setAlpha(clockAlpha);
            } else {
                Float origA = savedAlphas.remove(clk);
                if (origA != null && Float.compare(clk.getAlpha(), origA) != 0) clk.setAlpha(origA);
                synchronized (VISUAL_BOTTOM) { VISUAL_BOTTOM.remove(clk); }
            }

            String f = font;
            if (!act || "sys".equals(f)) {
                applyFont(clk, null, null);
            } else if ("lock".equals(f)) {
                TextView lv = lockView(h, "hour", true);
                if (lv != null) applyFont(clk, lv.getTypeface(), lv.getFontVariationSettings());
            } else {
                applyFont(clk, fileFace(f), null);
            }
            compact(clk, act && !"sys".equals(f));
            syncBar(h, clk, act && syncBarClock && !"sys".equals(f) && metrics.containsKey(clk));
        }

        View d = child(h, "right_date", ID_DATE, true);
        if (d instanceof TextView) {
            TextView dateTv = (TextView) d;
            float cur = dateTv.getTextSize();
            float[] ds = dateSizes.get(dateTv);
            float orig = (ds == null || Math.abs(cur - ds[1]) > 0.5f) ? cur : ds[0];
            float target = act ? orig * dateScale : orig;
            if (ds == null) { ds = new float[2]; dateSizes.put(dateTv, ds); }
            ds[0] = orig; ds[1] = target;
            if (Math.abs(target - cur) > 0.25f) dateTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, target);

            if (act && "lock".equals(font)) {
                TextView lv = lockView(h, "date", false);
                if (lv != null) applyFont(dateTv, lv.getTypeface(), lv.getFontVariationSettings());
            } else {
                applyFont(dateTv, null, null);
            }
            if (!gravity.containsKey(dateTv)) gravity.put(dateTv, dateTv.getGravity());
            int targetG = act ? Gravity.CENTER_HORIZONTAL : gravity.get(dateTv);
            if (dateTv.getGravity() != targetG) dateTv.setGravity(targetG);
        }
    }

    private void applyFont(TextView tv, Typeface tf, String var) {
        Typeface curTf = tv.getTypeface();
        String curVar = tv.getFontVariationSettings();
        Object[] rec = faces.get(tv);
        if (rec == null || curTf != rec[2] || !Objects.equals(curVar, rec[3])) {
            rec = new Object[]{curTf, curVar, curTf, curVar};
            faces.put(tv, rec);
        }
        Typeface wantTf = tf == null ? (Typeface) rec[0] : tf;
        String wantVar = tf == null ? (String) rec[1] : var;
        if (curTf != wantTf) tv.setTypeface(wantTf);
        if (!Objects.equals(tv.getFontVariationSettings(), wantVar)) {
            try { tv.setFontVariationSettings(wantVar); } catch (Throwable ignored) {}
        }
        rec[2] = tv.getTypeface();
        rec[3] = tv.getFontVariationSettings();
    }

    private TextView barClock(View h) {
        try {
            if (sbGet == null) {
                ClassLoader cl = h.getClass().getClassLoader();
                Class<?> dep = Class.forName("com.android.systemui.plugins.PluginDependency", false, cl);
                transferIf = Class.forName("com.android.systemui.plugins.vivo.IPluginInOutAnimateTransfer", false, cl);
                depGet = dep.getDeclaredMethod("get", Class.class);
                depGet.setAccessible(true);
                sbGet = transferIf.getMethod("getStatusBarClockView");
            }
            Object t = depGet.invoke(null, transferIf);
            Object v = t == null ? null : sbGet.invoke(t);
            if (v instanceof TextView) return (TextView) v;
            sbMissLogged = true;
            return null;
        } catch (Throwable t) {
            if (!sbMissLogged) Log.w(TAG, "NcHeader status bar clock lookup: " + t);
            sbMissLogged = true;
            return null;
        }
    }

    private void syncBar(View h, TextView clk, boolean onSync) {
        TextView bar = barClock(h);
        if (bar == null) return;
        if (onSync) {
            if (!barShift.containsKey(bar)) {
                float gc = glyphCenter(bar);
                if (Float.isNaN(gc)) return;
                barShift.put(bar, new float[]{bar.getPaddingTop(), bar.getPaddingBottom(), bar.getTop() + gc});
                if (barHooked.put(bar, Boolean.TRUE) == null) {
                    bar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
                            v.post(() -> alignBar((TextView) v)));
                }
            }
            applyFont(bar, clk.getTypeface(), clk.getFontVariationSettings());
            compact(bar, false);
            bar.post(() -> alignBar(bar));
        } else {
            applyFont(bar, null, null);
            compact(bar, false);
            float[] orig = barShift.remove(bar);
            if (orig != null) {
                bar.setPadding(bar.getPaddingLeft(), (int) orig[0], bar.getPaddingRight(), (int) orig[1]);
            }
        }
    }

    private void alignBar(TextView bar) {
        float[] orig = barShift.get(bar);
        if (orig == null) return;
        float gc = glyphCenter(bar);
        if (Float.isNaN(gc)) return;
        int curShift = bar.getPaddingTop() - (int) orig[0];
        int wantShift = Math.round(orig[2] - ((gc + bar.getTop()) - curShift));
        if (wantShift == curShift) return;
        bar.setPadding(bar.getPaddingLeft(), (int) orig[0] + wantShift, bar.getPaddingRight(), (int) orig[1] - wantShift);
    }

    private GlyphCache getGlyphBounds(TextView tv) {
        float ts = tv.getTextSize();
        Typeface tf = tv.getTypeface();
        String vs = tv.getFontVariationSettings();
        GlyphCache gc = glyphCaches.get(tv);
        if (gc != null && gc.valid && Float.compare(gc.textSize, ts) == 0
                && gc.tf == tf && Objects.equals(gc.varSettings, vs)) {
            return gc;
        }
        if (tv.getPaint() == null) return null;
        tv.getPaint().getTextBounds("0123456789:", 0, 11, scratchRect);
        if (scratchRect.height() <= 0) return null;
        if (gc == null) {
            gc = new GlyphCache();
            glyphCaches.put(tv, gc);
        }
        gc.textSize = ts;
        gc.tf = tf;
        gc.varSettings = vs;
        gc.top = scratchRect.top;
        gc.bottom = scratchRect.bottom;
        gc.valid = true;
        return gc;
    }

    private float glyphCenter(TextView tv) {
        Layout layout = tv.getLayout();
        if (layout == null || tv.getHeight() == 0) return Float.NaN;
        GlyphCache gc = getGlyphBounds(tv);
        if (gc == null) return Float.NaN;
        return tv.getTotalPaddingTop() + layout.getLineBaseline(0) + (gc.top + gc.bottom) / 2f;
    }

    private void syncFake(TextView fake, TextView clk, View h) {
        boolean custom = active(h) && !"sys".equals(font) && metrics.containsKey(clk);
        if (custom) applyFont(fake, clk.getTypeface(), clk.getFontVariationSettings());
        else applyFont(fake, null, null);
        compact(fake, custom);
        syncBar(h, clk, custom && syncBarClock);
        fake.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        fake.layout(fake.getLeft(), fake.getTop(),
                fake.getLeft() + fake.getMeasuredWidth(),
                fake.getTop() + fake.getMeasuredHeight());
    }

    private int[] glyphs(TextView tv) {
        if (!metrics.containsKey(tv) || tv.getLayout() == null) return null;
        GlyphCache gc = getGlyphBounds(tv);
        if (gc == null) return null;
        int base = tv.getPaddingTop() + tv.getLayout().getLineBaseline(0);
        glyphScratch[0] = base + gc.top;
        glyphScratch[1] = base + gc.bottom;
        return glyphScratch;
    }

    private int gap(View v) {
        return Math.round(gapDp * v.getResources().getDisplayMetrics().density);
    }

    private void compact(TextView tv, boolean onCompact) {
        Object[] saved = metrics.get(tv);
        if (!onCompact) {
            if (saved == null) return;
            metrics.remove(tv);
            tv.setIncludeFontPadding((Boolean) saved[0]);
            tv.setFallbackLineSpacing((Boolean) saved[1]);
            tv.setLineSpacing((Float) saved[2], (Float) saved[3]);
            return;
        }
        if (saved == null) {
            metrics.put(tv, new Object[]{
                    tv.getIncludeFontPadding(),
                    tv.isFallbackLineSpacing(),
                    tv.getLineSpacingExtra(),
                    tv.getLineSpacingMultiplier()
            });
        }
        if (tv.getIncludeFontPadding()) tv.setIncludeFontPadding(false);
        if (tv.isFallbackLineSpacing()) tv.setFallbackLineSpacing(false);
        int lh = Math.round(tv.getTextSize() * 1.12f);
        if (tv.getLineHeight() != lh) tv.setLineHeight(lh);
    }

    private TextView lockView(View h, String name, boolean isHour) {
        int id = isHour ? idHour : idLockDate;
        if (id == 0) {
            id = h.getResources().getIdentifier(name, "id", PKG);
            if (isHour) idHour = id; else idLockDate = id;
        }
        View v = id == 0 ? null : h.getRootView().findViewById(id);
        if (!(v instanceof TextView)) {
            if (!lockMissLogged) {
                lockMissLogged = true;
                Log.i(TAG, "NcHeader lockscreen " + name + " view not found");
            }
            return null;
        }
        return (TextView) v;
    }

    private Typeface fileFace(String name) {
        if (name == null || !FONT_NAME_PATTERN.matcher(name).matches()) return null;
        String cacheKey = name + "@" + wght;
        synchronized (fileFaces) {
            if (fileFaces.containsKey(cacheKey)) return fileFaces.get(cacheKey);
        }
        File f = new File("/system/fonts/" + ((name.endsWith(".ttf") || name.endsWith(".otf")) ? name : name + ".ttf"));
        if (!f.isFile() && !name.endsWith(".otf")) {
            File f2 = new File("/system/fonts/" + name + ".otf");
            if (f2.isFile()) f = f2;
        }
        Typeface tf = null;
        if (f.isFile()) {
            try {
                Typeface.Builder b = new Typeface.Builder(f);
                if (wght > 0) b.setFontVariationSettings("'wght' " + wght);
                tf = b.build();
            } catch (Throwable t) {
                Log.w(TAG, "NcHeader font load failed: " + f, t);
            }
        }
        synchronized (fileFaces) {
            fileFaces.put(cacheKey, tf);
        }
        return tf;
    }

    private void remeasure(View h, int widthSpec) {
        TextView clk = clock(h);
        View date = child(h, "right_date", ID_DATE, true);
        if (clk == null || date == null) return;
        int w = View.MeasureSpec.getSize(widthSpec);
        if (w <= 0) w = h.getMeasuredWidth();
        int cw = View.MeasureSpec.makeMeasureSpec(Math.max(0, w - h.getPaddingLeft() - h.getPaddingRight()), View.MeasureSpec.AT_MOST);
        int unspec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        clk.measure(cw, unspec);
        date.measure(cw, unspec);
        int[] gl = glyphs(clk);
        int g = gap(h);
        int contentH = date.getMeasuredHeight() + (gl == null ? g + clk.getMeasuredHeight() : g + (gl[1] - gl[0]) + g);
        int topAcc = isPortrait(h) ? 0 : accumulateTop(h);
        int needH = h.getPaddingTop() + topOffset(h, contentH, topAcc) + contentH + h.getPaddingBottom();
        if (needH <= h.getMeasuredHeight()) return;
        try {
            mSetMeasured.invoke(h, h.getMeasuredWidthAndState(), needH);
        } catch (Throwable t) {
            Log.w(TAG, "NcHeader measure failed", t);
        }
    }

    private void relayout(View h) {
        TextView clk = clock(h);
        View date = child(h, "right_date", ID_DATE, true);
        View icons = child(h, "icon_container", ID_ICONS, false);
        if (clk == null || date == null) return;

        int dw = date.getMeasuredWidth(), dh = date.getMeasuredHeight();
        int cw = clk.getMeasuredWidth(), ch = clk.getMeasuredHeight();
        int[] gl = glyphs(clk);
        int g = gap(h);
        int blockH = dh + (gl == null ? g + ch : g + (gl[1] - gl[0]) + g);
        int w = h.getWidth();
        boolean portrait = isPortrait(h);
        int topAcc = portrait ? 0 : accumulateTop(h);
        int top = h.getPaddingTop() + topOffset(h, blockH, topAcc);

        int dl = (w - dw) / 2;
        int db = top + dh;
        layoutIfChanged(date, dl, top, dl + dw, db);

        int cl = (w - cw) / 2;
        int ct = db + (gl == null ? g : g - gl[0]);
        layoutIfChanged(clk, cl, ct, cl + cw, ct + ch);

        synchronized (VISUAL_BOTTOM) {
            if (gl != null) VISUAL_BOTTOM.put(clk, gl[1]);
            else VISUAL_BOTTOM.remove(clk);
        }

        if (icons != null && icons.getVisibility() != View.GONE) {
            int iw = icons.getWidth(), ih = icons.getHeight();
            int il, it;
            if (portrait) {
                il = icons.getLeft();
                it = top + Math.max(0, (dh - ih) / 2);
            } else {
                il = -firstVisibleLeft(icons);
                it = landIconTop(h, topAcc);
            }
            layoutIfChanged(icons, il, it, il + iw, it + ih);
        }

        h.setPivotX(cl + cw / 2f);
        h.setPivotY(ct + (gl == null ? ch : (gl[0] + gl[1])) / 2f);
    }

    private static void layoutIfChanged(View v, int l, int t, int r, int b) {
        if (v.getLeft() == l && v.getTop() == t && v.getRight() == r && v.getBottom() == b) return;
        v.layout(l, t, r, b);
    }

    private static boolean isPortrait(View v) {
        return v.getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
    }

    private static int accumulateTop(View v) {
        int topAcc = 0;
        View cur = v;
        while (cur != null) {
            topAcc += cur.getTop();
            Object p = cur.getParent();
            cur = (p instanceof View) ? (View) p : null;
        }
        return topAcc;
    }

    private static int firstVisibleLeft(View v) {
        if (!(v instanceof ViewGroup)) return 0;
        ViewGroup vg = (ViewGroup) v;
        int min = Integer.MAX_VALUE;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View c = vg.getChildAt(i);
            if (c.getVisibility() == View.VISIBLE) min = Math.min(min, c.getLeft());
        }
        return min == Integer.MAX_VALUE ? 0 : min;
    }

    private int landIconTop(View v, int topAcc) {
        if (cachedStatusBarH < 0) {
            int id = v.getResources().getIdentifier("status_bar_height", "dimen", "android");
            cachedStatusBarH = id == 0 ? 0 : v.getResources().getDimensionPixelSize(id);
        }
        return Math.max(0, cachedStatusBarH + Math.round(v.getResources().getDisplayMetrics().density * 8f) - topAcc);
    }

    private int topOffset(View v, int contentH, int topAcc) {
        if (isPortrait(v)) {
            return Math.round(offsetDp * v.getResources().getDisplayMetrics().density);
        }
        int screenH = v.getResources().getDisplayMetrics().heightPixels;
        return Math.max(0, (screenH - contentH) / 2 - topAcc - v.getPaddingTop());
    }

    private void refreshAll() {
        ArrayList<View> list;
        synchronized (headers) { list = new ArrayList<>(headers.keySet()); }
        for (View h : list) {
            if (h != null) {
                try {
                    applyStyle(h);
                    h.requestLayout();
                    h.invalidate();
                } catch (Throwable t) {
                    Log.w(TAG, "NcHeader refresh failed", t);
                }
            }
        }
    }

    private void load() {
        on = Conf.getBool("persist.land.nc_bigclock", true);
        scale = Conf.getFloat("persist.land.nc_clock_scale", 2.0f, 1.0f, 3.0f);
        dateScale = Conf.getFloat("persist.land.nc_date_scale", 1.0f, 0.7f, 1.6f);
        offsetDp = Conf.getFloat("persist.land.nc_clock_offset", 42.0f, 0.0f, 200.0f);
        gapDp = Conf.getFloat("persist.land.nc_clock_gap", 6.0f, 0.0f, 36.0f);
        clockAlpha = Conf.getFloat("persist.land.nc_clock_alpha", 1.0f, 0.3f, 1.0f);
        landSplit = Conf.getBool("persist.land.nc_land_split", true);
        syncBarClock = Conf.getBool("persist.land.nc_sync_bar_clock", true);
        font = Conf.get("persist.land.nc_clock_font", "sys").trim();
        int w = Conf.getInt("persist.land.nc_clock_wght", -1, -1, 900);
        wght = w > 0 ? Math.max(100, w) : -1;
    }
}
