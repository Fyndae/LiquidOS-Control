package io.liquidos.control;

import android.content.res.Configuration;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.DisplayCutout;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Landscape Split-Shade Engine for Notification Center (v7.1 Performance Optimized):
 *  - Zero-overhead O(1) class identity fast-path on superclass onLayout hooks
 *  - Eliminates redundant measure()/layout() cascades on NotificationStackScrollLayout
 *    when bounds haven't changed (fixes landscape scroll/pull-down jank!)
 *  - Caches status_bar_height, display cutout safe inset, and child WeakReferences
 */
final class NcLand {
    private static final int ID_CLOCK = 0x770b030d;
    private static final String SYSUI = "com.android.systemui";
    private static final String TAG = "LiquidOS";

    private static final class ContainerCache {
        WeakReference<View> qsRef;
        WeakReference<View> nsRef;
        int lastW = -1;
        int lastPad = -1;
    }

    private static final class PanelCache {
        WeakReference<View> clearRef;
        WeakReference<View> clockRef;
    }

    private final XposedModule module;
    private Class<?> container;
    private int idClear;
    private int idNs;
    private int idQs;
    private int cachedStatusBarH = -1;
    private float cachedDensity = -1f;
    private volatile boolean on = true;
    private final Map<View, ContainerCache> containers = new WeakHashMap<>();
    private final Map<View, PanelCache> panels = new WeakHashMap<>();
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

    NcLand(XposedModule module) {
        this.module = module;
    }

    void install(ClassLoader cl) throws Throwable {
        load();
        Conf.subscribe(k -> {
            if (k != null && k.startsWith("nc_")) {
                load();
                postMain(this::refresh);
            }
        });

        Class<?> contCls = cl.loadClass("com.android.systemui.shade.NotificationsQuickSettingsContainer");
        this.container = contCls;
        module.hook(contCls.getSuperclass().getDeclaredMethod(
                "onLayout", boolean.class, int.class, int.class, int.class, int.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object r = chain.proceed();
                    Object thiz = chain.getThisObject();
                    if (thiz == null) return r;
                    // O(1) pointer-equality fast-path: skips 99.9% of FrameLayout/ConstraintLayout calls in 1ns
                    if (thiz.getClass() == container || container.isInstance(thiz)) {
                        ViewGroup root = (ViewGroup) thiz;
                        ContainerCache cc;
                        synchronized (containers) {
                            cc = containers.get(root);
                            if (cc == null) {
                                cc = new ContainerCache();
                                containers.put(root, cc);
                            }
                        }
                        if (on && isLandscapeFast(root)) {
                            split(root, cc);
                        }
                    }
                    return r;
                });

        final Class<?> panelCls = cl.loadClass("com.android.systemui.shade.NotificationPanelView");
        Method mLayout = null;
        for (Class<?> c = panelCls; c != null && mLayout == null; c = c.getSuperclass()) {
            try {
                mLayout = c.getDeclaredMethod("onLayout", boolean.class, int.class, int.class, int.class, int.class);
            } catch (NoSuchMethodException ignored) {}
        }
        if (mLayout != null) {
            module.hook(mLayout)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object r = chain.proceed();
                        if (!on) return r;
                        Object thiz = chain.getThisObject();
                        if (thiz != null && (thiz.getClass() == panelCls || panelCls.isInstance(thiz))) {
                            ViewGroup root = (ViewGroup) thiz;
                            if (isLandscapeFast(root)) {
                                placeClear(root);
                            }
                        }
                        return r;
                    });
        }

        module.hook(cl.loadClass("com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout")
                .getDeclaredMethod("updateTopPadding", float.class, boolean.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    if (!on) return chain.proceed();
                    View v = (View) chain.getThisObject();
                    if (!landscape(v)) return chain.proceed();
                    return chain.proceed(new Object[]{(float) topPadding(v), chain.getArg(1)});
                });

        String msg = "NcLand v10.0 hooks installed, on=" + on;
        Log.i(TAG, msg);
        try { module.log(Log.INFO, TAG, msg); } catch (Throwable ignored) {}
    }

    static boolean landscape(View v) {
        return v.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    private static boolean isLandscapeFast(View v) {
        int w = v.getWidth();
        int h = v.getHeight();
        if (w > 0 && h > 0) return w > h;
        return landscape(v);
    }

    private View resolveChild(ViewGroup root, WeakReference<View> ref, String name, boolean isQs) {
        View v = ref != null ? ref.get() : null;
        if (v != null && v.getParent() != null) return v;
        int id = isQs ? idQs : idNs;
        if (id == 0) {
            id = root.getResources().getIdentifier(name, "id", SYSUI);
            if (isQs) idQs = id; else idNs = id;
        }
        return id == 0 ? null : root.findViewById(id);
    }

    private void split(ViewGroup root, ContainerCache cc) {
        int w = root.getWidth();
        if (w <= root.getHeight() || w <= 0) return;

        View qs = resolveChild(root, cc.qsRef, "qs_frame", true);
        View ns = resolveChild(root, cc.nsRef, "notification_stack_scroller", false);
        if (qs == null || ns == null) return;
        if (cc.qsRef == null || cc.qsRef.get() != qs) cc.qsRef = new WeakReference<>(qs);
        if (cc.nsRef == null || cc.nsRef.get() != ns) cc.nsRef = new WeakReference<>(ns);

        int pad;
        if (cc.lastW == w && cc.lastPad >= 0) {
            pad = cc.lastPad;
        } else {
            WindowInsets insets = root.getRootWindowInsets();
            DisplayCutout cutout = insets == null ? null : insets.getDisplayCutout();
            int safeL = cutout != null ? cutout.getSafeInsetLeft() : 0;
            int safeR = cutout != null ? cutout.getSafeInsetRight() : 0;
            pad = Math.max(safeL, safeR);
            cc.lastW = w;
            cc.lastPad = pad;
        }

        int half = w / 2;
        place(qs, pad, half - pad);
        place(ns, half, (w - pad) - half);
    }

    private void placeClear(ViewGroup root) {
        if (root.getWidth() <= root.getHeight()) return;

        PanelCache pc;
        synchronized (panels) {
            pc = panels.get(root);
            if (pc == null) {
                pc = new PanelCache();
                panels.put(root, pc);
            }
        }

        View clear = pc.clearRef != null ? pc.clearRef.get() : null;
        if (clear == null || clear.getParent() == null) {
            if (idClear == 0) {
                idClear = root.getResources().getIdentifier("vivo_notification_clear_all", "id", SYSUI);
            }
            clear = idClear == 0 ? null : root.findViewById(idClear);
            if (clear != null) pc.clearRef = new WeakReference<>(clear);
        }

        View clock = pc.clockRef != null ? pc.clockRef.get() : null;
        if (clock == null || clock.getParent() == null) {
            clock = root.findViewById(ID_CLOCK);
            if (clock != null) pc.clockRef = new WeakReference<>(clock);
        }

        if (clear == null || clock == null || clock.getWidth() == 0) return;

        int offX = 0, offY = 0;
        View cur = clock;
        while (cur != null && cur != root) {
            offX += cur.getLeft();
            offY += cur.getTop();
            Object p = cur.getParent();
            cur = (p instanceof View) ? (View) p : null;
        }
        if (cur != root) return;

        int cw = clear.getMeasuredWidth() > 0 ? clear.getMeasuredWidth() : clear.getWidth();
        int ch = clear.getMeasuredHeight() > 0 ? clear.getMeasuredHeight() : clear.getHeight();
        int left = offX + clock.getWidth() / 2 - cw / 2;
        Integer vb;
        synchronized (NcHeader.VISUAL_BOTTOM) {
            vb = NcHeader.VISUAL_BOTTOM.get(clock);
        }
        float density = cachedDensity > 0f ? cachedDensity : (cachedDensity = root.getResources().getDisplayMetrics().density);
        int top = offY + (vb == null ? clock.getHeight() : vb) + Math.round(density * 12f);

        // Skip redundant layout pass if Clear button is already in exact target position!
        if (clear.getLeft() == left && clear.getTop() == top
                && clear.getRight() == left + cw && clear.getBottom() == top + ch) {
            return;
        }
        clear.layout(left, top, left + cw, top + ch);
    }

    private static void place(View v, int left, int width) {
        if (width <= 0) return;
        int top = v.getTop();
        int h = v.getHeight();
        // Fast-path: avoid expensive measure() & recursive layout() on every landscape scroll/animation frame!
        if (v.getLeft() == left && v.getRight() == left + width
                && v.getMeasuredWidth() == width && v.getMeasuredHeight() == h) {
            return;
        }
        if (v.getMeasuredWidth() != width || v.getMeasuredHeight() != h) {
            v.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        }
        v.layout(left, top, left + width, top + h);
    }

    private int topPadding(View v) {
        if (cachedStatusBarH < 0) {
            int id = v.getResources().getIdentifier("status_bar_height", "dimen", "android");
            cachedStatusBarH = id == 0 ? 0 : v.getResources().getDimensionPixelSize(id);
            cachedDensity = v.getResources().getDisplayMetrics().density;
        }
        return cachedStatusBarH + Math.round(cachedDensity * 8f);
    }

    private void refresh() {
        ArrayList<View> list;
        synchronized (containers) {
            list = new ArrayList<>(containers.keySet());
            for (ContainerCache cc : containers.values()) {
                if (cc != null) { cc.lastW = -1; cc.lastPad = -1; }
            }
        }
        for (View v : list) {
            if (v != null) v.requestLayout();
        }
    }

    private void load() {
        on = Conf.getBool("persist.land.nc_land_split", true);
    }
}
