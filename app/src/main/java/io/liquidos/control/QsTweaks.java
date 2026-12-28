package io.liquidos.control;

import android.content.res.Configuration;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * OriginOS 7 Quick Settings & Control Center Tweaks (v7.2 Crash-Safe):
 *  - Only hooks concrete, non-synthetic, non-bridge methods declared directly on target classes
 *    (never walks up to android.view.View!)
 *  - Tracks views hidden by LiquidOS so disabled toggles never force normally-GONE stock views visible
 *  - Re-entrancy guarded on visibility/alpha hooks to eliminate SystemUI recursion loops
 */
final class QsTweaks {
    private static final String TAG = "LiquidOS";

    private final XposedModule module;
    private volatile Handler main;
    private final Runnable debouncedRefresh = this::refreshAll;
    private volatile boolean installed = false;

    private volatile boolean qsEnabled = true;
    private volatile boolean hideEdit = false;
    private volatile boolean hideSettings = false;
    private volatile boolean hideMore = false;
    private volatile boolean hideFooter = false;
    private volatile boolean hideTileTips = false;
    private volatile float gradAlpha = 1.0f;
    private volatile float headerAlpha = 1.0f;

    private Field fHeaderEdit, fHeaderSetting, fHeaderMore, fHeaderTip;

    private final Map<View, Boolean> headerViews = new WeakHashMap<>();
    private final Map<View, Boolean> footerViews = new WeakHashMap<>();
    private final Map<View, Boolean> gradViews = new WeakHashMap<>();
    private final Map<View, Boolean> hiddenByUs = new WeakHashMap<>();

    private final ThreadLocal<Boolean> inSelf = ThreadLocal.withInitial(() -> false);

    QsTweaks(XposedModule module) {
        this.module = module;
    }

    private void postMainDebounced() {
        Handler h = main;
        if (h == null) {
            Looper lp = Looper.getMainLooper();
            if (lp == null) return;
            h = new Handler(lp);
            main = h;
        }
        h.removeCallbacks(debouncedRefresh);
        h.postDelayed(debouncedRefresh, 32L);
    }

    boolean installPlugin(ClassLoader cl) {
        if (installed || cl == null) return installed;
        load();
        int hooked = 0;
        if (hookSuperHeader(cl)) hooked++;
        if (hookSuperFooter(cl)) hooked++;
        if (hookGradientBlur(cl)) hooked++;
        if (hooked == 0) return false;

        installed = true;
        Conf.subscribe(k -> {
            if (k != null && k.startsWith("qs_")) {
                load();
                postMainDebounced();
            }
        });

        String msg = "QsTweaks v10.0 installed (on=" + qsEnabled + ", targets=" + hooked + ")";
        Log.i(TAG, msg);
        try { module.log(Log.INFO, TAG, msg); } catch (Throwable ignored) {}
        return true;
    }

    private boolean hookSuperHeader(ClassLoader cl) {
        try {
            final Class<?> cls = cl.loadClass("com.vivo.systemuiplugin.systemui.vivoqscenter.view.VivoSuperQSHeader");
            fHeaderEdit = findField(cls, "mEdit");
            fHeaderSetting = findField(cls, "mSetting");
            fHeaderMore = findField(cls, "mMoreMenu");
            fHeaderTip = findField(cls, "mVivoQsTileTip");

            for (Method m : new Method[]{
                    findDeclaredHookable(cls, "onFinishInflate"),
                    findDeclaredHookable(cls, "onAttachedToWindow"),
                    findDeclaredHookable(cls, "onConfigurationChanged", Configuration.class),
                    findDeclaredHookable(cls, "updateHeaderResources", boolean.class)
            }) {
                if (m == null) continue;
                module.hook(m)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object r = chain.proceed();
                            Object self = chain.getThisObject();
                            if (cls.isInstance(self) && self instanceof View) {
                                View v = (View) self;
                                synchronized (headerViews) { headerViews.put(v, Boolean.TRUE); }
                                applyHeaderTweaks(v);
                            }
                            return r;
                        });
            }

            // Proportionally scale header button alpha during OriginOS spring animations
            Method mSetViewAlpha = findDeclaredHookable(cls, "setViewAlpha", float.class);
            if (mSetViewAlpha != null) {
                module.hook(mSetViewAlpha)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object self = chain.getThisObject();
                            if (cls.isInstance(self) && self instanceof View) {
                                synchronized (headerViews) { headerViews.put((View) self, Boolean.TRUE); }
                                if (qsEnabled && headerAlpha < 0.999f && chain.getArg(0) instanceof Float) {
                                    float raw = (Float) chain.getArg(0);
                                    return chain.proceed(new Object[]{raw * headerAlpha});
                                }
                            }
                            return chain.proceed();
                        });
            }
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "QsTweaks VivoSuperQSHeader skipped: " + t.getMessage());
            return false;
        }
    }

    private void applyHeaderTweaks(View header) {
        if (Boolean.TRUE.equals(inSelf.get())) return;
        inSelf.set(true);
        try {
            float alpha = qsEnabled ? headerAlpha : 1.0f;
            if (alpha < 0.999f || Float.compare(header.getAlpha(), 1.0f) != 0) {
                if (Float.compare(header.getAlpha(), alpha) != 0) header.setAlpha(alpha);
            }
            setManagedVisibility(header, fHeaderEdit, qsEnabled && hideEdit);
            setManagedVisibility(header, fHeaderSetting, qsEnabled && hideSettings);
            setManagedVisibility(header, fHeaderMore, qsEnabled && hideMore);
            setManagedVisibility(header, fHeaderTip, qsEnabled && hideTileTips);
        } catch (Throwable ignored) {
        } finally {
            inSelf.set(false);
        }
    }

    private void setManagedVisibility(Object owner, Field f, boolean hide) {
        if (f == null || owner == null) return;
        try {
            Object obj = f.get(owner);
            if (!(obj instanceof View)) return;
            View v = (View) obj;
            if (hide) {
                synchronized (hiddenByUs) { hiddenByUs.put(v, Boolean.TRUE); }
                if (v.getVisibility() != View.GONE) v.setVisibility(View.GONE);
            } else {
                boolean wasHiddenByUs;
                synchronized (hiddenByUs) { wasHiddenByUs = hiddenByUs.remove(v) != null; }
                if (wasHiddenByUs && v.getVisibility() == View.GONE) {
                    v.setVisibility(View.VISIBLE);
                }
            }
        } catch (Throwable ignored) {}
    }

    private boolean hookSuperFooter(ClassLoader cl) {
        try {
            final Class<?> cls = cl.loadClass("com.vivo.systemuiplugin.systemui.vivoqscenter.view.VivoSuperQsFooterContainer");
            Method mVis = findDeclaredHookable(cls, "onVisibilityChanged", View.class, int.class);
            if (mVis != null) {
                module.hook(mVis)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object r = chain.proceed();
                            if (Boolean.TRUE.equals(inSelf.get())) return r;
                            Object self = chain.getThisObject();
                            if (cls.isInstance(self) && self instanceof View && chain.getArg(0) == self) {
                                View v = (View) self;
                                synchronized (footerViews) { footerViews.put(v, Boolean.TRUE); }
                                if (qsEnabled && hideFooter) {
                                    applyFooterTweaks(v);
                                }
                            }
                            return r;
                        });
            }
            Method mAlpha = findDeclaredHookable(cls, "setViewAlpha", float.class);
            if (mAlpha != null) {
                module.hook(mAlpha)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object self = chain.getThisObject();
                            if (cls.isInstance(self) && self instanceof View) {
                                synchronized (footerViews) { footerViews.put((View) self, Boolean.TRUE); }
                                if (qsEnabled && hideFooter) {
                                    return chain.proceed(new Object[]{0f});
                                }
                            }
                            return chain.proceed();
                        });
            }
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "QsTweaks VivoSuperQsFooterContainer skipped: " + t.getMessage());
            return false;
        }
    }

    private void applyFooterTweaks(View footer) {
        if (Boolean.TRUE.equals(inSelf.get())) return;
        inSelf.set(true);
        try {
            if (qsEnabled && hideFooter) {
                synchronized (hiddenByUs) { hiddenByUs.put(footer, Boolean.TRUE); }
                if (footer.getVisibility() != View.GONE) footer.setVisibility(View.GONE);
                if (footer.getAlpha() != 0f) footer.setAlpha(0f);
            } else {
                boolean wasHiddenByUs;
                synchronized (hiddenByUs) { wasHiddenByUs = hiddenByUs.remove(footer) != null; }
                if (wasHiddenByUs) {
                    if (footer.getVisibility() == View.GONE) footer.setVisibility(View.VISIBLE);
                    footer.setAlpha(1f);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            inSelf.set(false);
        }
    }

    private boolean hookGradientBlur(ClassLoader cl) {
        try {
            final Class<?> cls = cl.loadClass("com.vivo.systemuiplugin.systemui.vivoqscenter.view.VivoQSGradientBlurView");
            for (Method m : new Method[]{
                    findDeclaredHookable(cls, "onAttachedToWindow"),
                    findDeclaredHookable(cls, "resetSpringItemState", boolean.class),
                    findDeclaredHookable(cls, "runAppearScaleAnimate")
            }) {
                if (m == null) continue;
                module.hook(m)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object r = chain.proceed();
                            Object self = chain.getThisObject();
                            if (cls.isInstance(self) && self instanceof View) {
                                View v = (View) self;
                                synchronized (gradViews) { gradViews.put(v, Boolean.TRUE); }
                                if (qsEnabled && gradAlpha < 0.999f) {
                                    applyGradTweaks(v);
                                }
                            }
                            return r;
                        });
            }
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "QsTweaks VivoQSGradientBlurView skipped: " + t.getMessage());
            return false;
        }
    }

    private void applyGradTweaks(View grad) {
        try {
            float want = qsEnabled ? gradAlpha : 1.0f;
            if (Float.compare(grad.getAlpha(), want) != 0) grad.setAlpha(want);
        } catch (Throwable ignored) {}
    }

    private void refreshAll() {
        ArrayList<View> headers;
        synchronized (headerViews) { headers = new ArrayList<>(headerViews.keySet()); }
        for (View v : headers) if (v != null) applyHeaderTweaks(v);

        ArrayList<View> footers;
        synchronized (footerViews) { footers = new ArrayList<>(footerViews.keySet()); }
        for (View v : footers) if (v != null) applyFooterTweaks(v);

        ArrayList<View> grads;
        synchronized (gradViews) { grads = new ArrayList<>(gradViews.keySet()); }
        for (View v : grads) if (v != null) applyGradTweaks(v);
    }

    private void load() {
        qsEnabled = Conf.getBool("persist.land.qs_enable", true);
        hideEdit = Conf.getBool("persist.land.qs_hide_edit", false);
        hideSettings = Conf.getBool("persist.land.qs_hide_settings", false);
        hideMore = Conf.getBool("persist.land.qs_hide_more", false);
        hideFooter = Conf.getBool("persist.land.qs_hide_footer", false);
        hideTileTips = Conf.getBool("persist.land.qs_hide_tile_tips", false);
        gradAlpha = Conf.getFloat("persist.land.qs_grad_alpha", 1.0f, 0.0f, 1.0f);
        headerAlpha = Conf.getFloat("persist.land.qs_header_alpha", 1.0f, 0.3f, 1.0f);
    }

    private static boolean isHookable(Method m) {
        if (m == null) return false;
        int mod = m.getModifiers();
        return !m.isSynthetic() && !m.isBridge()
                && !Modifier.isAbstract(mod) && !Modifier.isNative(mod);
    }

    private static Method findDeclaredHookable(Class<?> cls, String name, Class<?>... params) {
        try {
            Method m = cls.getDeclaredMethod(name, params);
            if (!isHookable(m)) return null;
            m.setAccessible(true);
            return m;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Field findField(Class<?> cls, String name) {
        for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {}
        }
        return null;
    }
}
