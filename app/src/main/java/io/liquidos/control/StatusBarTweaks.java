package io.liquidos.control;

import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * OriginOS 7 Status Bar Customization Engine (v7.2 Crash-Safe):
 *  - Only hooks verified concrete non-synthetic methods declared directly on target classes
 *  - Tracks views hidden by LiquidOS so disabled toggles never fight SystemUI visibility
 *  - Zero-overhead fast-path when tweaks are at stock defaults
 */
final class StatusBarTweaks {
    private static final String TAG = "LiquidOS";

    private final XposedModule module;
    private volatile Handler main;
    private final Runnable debouncedRefresh = this::refreshAll;

    // Master & Clock settings
    private volatile boolean sbEnabled = true;
    private volatile boolean clockSeconds = false;
    private volatile String clockDateMode = "off"; // off, weekday, md, weekday_md
    private volatile String clockAmPm = "default"; // default, compact, full
    private volatile float clockScale = 1.0f;
    private volatile boolean clockBold = false;

    // Battery settings
    private volatile String battPercentMode = "default"; // default, always, hide
    private volatile float battScale = 1.0f;
    private volatile boolean battHideIcon = false;
    private volatile boolean battIosColors = false;

    // Network speed & carrier
    private volatile boolean netHideZero = false;
    private volatile float netScale = 1.0f;
    private volatile boolean carrierHide = false;
    private volatile String carrierCustom = "";

    // Icon cleaner toggles
    private volatile Set<String> hiddenSlots = new HashSet<>();
    private final Set<String> hiddenSlotsByUs = new HashSet<>();

    // Cached reflection handles
    private Field fShowSeconds;
    private Method mUpdateClock, mUpdateShowSeconds;
    private Field fBattIconView, fBattPercentView, fBmLevel, fBmPluggedIn, fBmPowerSave;
    private Method mBattUpdateShowPercent;
    private Field fHorLevelPaint, fHorLevel, fHorCharging, fHorPowerSave;
    private Field fHorInCharge, fHorPluggedIn, fHorDarkIntensity, fHorIconTint;
    private Method mCarrierUpdateName;
    private Method mSetIconVisibility;
    private Method mHolderSetVisible;

    // Live view registries
    private final Map<TextView, float[]> clockBaseSizes = new WeakHashMap<>();
    private final Map<TextView, Typeface> clockBaseFaces = new WeakHashMap<>();
    private final Map<TextView, Typeface> clockBoldFaces = new WeakHashMap<>();
    private final Map<View, Boolean> batteryViews = new WeakHashMap<>();
    private final Map<View, Boolean> horBatteryViews = new WeakHashMap<>();
    private final Map<View, Integer> horBaseColors = new WeakHashMap<>();
    private final Map<View, String> netSpeedViews = new WeakHashMap<>();
    private final Map<TextView, Boolean> carrierViews = new WeakHashMap<>();
    private final Map<Object, Boolean> iconControllers = new WeakHashMap<>();
    private final Map<View, Boolean> hiddenByUs = new WeakHashMap<>();

    private final ThreadLocal<Boolean> inSelf = ThreadLocal.withInitial(() -> false);

    // Zero-GC cached formatters for 1-second clock ticks
    private SimpleDateFormat cachedDateFmt;
    private String cachedDatePat = "";
    private Locale cachedDateLocale;
    private SimpleDateFormat cachedAmPmFmt;
    private final Date reusableNow = new Date();

    StatusBarTweaks(XposedModule module) {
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

    void install(ClassLoader cl) {
        if (cl == null) return;
        load();
        Conf.subscribe(k -> {
            if (k != null && k.startsWith("sb_")) {
                load();
                postMainDebounced();
            }
        });

        hookClock(cl);
        hookBattery(cl);
        hookNetworkSpeed(cl);
        hookCarrier(cl);
        hookIconCleaner(cl);

        String msg = "StatusBarTweaks v10.0 installed (on=" + sbEnabled + ")";
        Log.i(TAG, msg);
        try { module.log(Log.INFO, TAG, msg); } catch (Throwable ignored) {}
    }

    private void hookClock(ClassLoader cl) {
        try {
            Class<?> resolvedClk = null;
            try {
                resolvedClk = cl.loadClass("com.vivo.systemui.statusbar.policy.VivoClock");
            } catch (ClassNotFoundException ignored) {}
            if (resolvedClk == null) {
                resolvedClk = cl.loadClass("com.android.systemui.statusbar.policy.Clock");
            }
            final Class<?> clkCls = resolvedClk;
            fShowSeconds = findField(clkCls, "mShowSeconds");
            mUpdateClock = findHierarchyHookable(clkCls, TextView.class, "updateClock");
            mUpdateShowSeconds = findHierarchyHookable(clkCls, TextView.class, "updateShowSeconds");

            Method mOnAttach = findHierarchyHookable(clkCls, TextView.class, "onAttachedToWindow");
            if (mOnAttach != null) {
                module.hook(mOnAttach)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object r = chain.proceed();
                            Object self = chain.getThisObject();
                            if (clkCls.isInstance(self) && self instanceof TextView) {
                                TextView tv = (TextView) self;
                                trackClock(tv);
                                applyClockStyle(tv);
                            }
                            return r;
                        });
            }

            if (mUpdateShowSeconds != null) {
                module.hook(mUpdateShowSeconds)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object self = chain.getThisObject();
                            if (sbEnabled && clockSeconds && fShowSeconds != null && clkCls.isInstance(self)) {
                                try { fShowSeconds.setBoolean(self, true); } catch (Throwable ignored) {}
                            }
                            return chain.proceed();
                        });
            }

            Method mSmallTime = findHierarchyHookable(clkCls, TextView.class, "getSmallTime");
            if (mSmallTime != null) {
                module.hook(mSmallTime)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object r = chain.proceed();
                            if (!sbEnabled || !(r instanceof CharSequence)) return r;
                            Object self = chain.getThisObject();
                            if (clkCls.isInstance(self) && self instanceof TextView) {
                                TextView tv = (TextView) self;
                                trackClock(tv);
                                if (Math.abs(clockScale - 1.0f) > 0.004f || clockBold) {
                                    applyClockStyle(tv);
                                }
                            }
                            String dm = clockDateMode;
                            String ap = clockAmPm;
                            if ("off".equals(dm) && "default".equals(ap)) return r;

                            String base = r.toString();
                            StringBuilder sb = new StringBuilder(base.length() + 20);

                            if (!"off".equals(dm)) {
                                String pattern = null;
                                if ("weekday".equals(dm)) pattern = "EEE";
                                else if ("md".equals(dm)) pattern = "M/d";
                                else if ("weekday_md".equals(dm)) pattern = "EEE M/d";
                                if (pattern != null) {
                                    try {
                                        Locale loc = Locale.getDefault();
                                        if (cachedDateFmt == null || !pattern.equals(cachedDatePat) || !loc.equals(cachedDateLocale)) {
                                            cachedDateFmt = new SimpleDateFormat(pattern, loc);
                                            cachedDatePat = pattern;
                                            cachedDateLocale = loc;
                                        }
                                        reusableNow.setTime(System.currentTimeMillis());
                                        sb.append(cachedDateFmt.format(reusableNow));
                                        sb.append(' ');
                                    } catch (Throwable ignored) {}
                                }
                            }

                            sb.append(base);

                            if (!"default".equals(ap)) {
                                String up = base.toUpperCase(Locale.US);
                                if (!up.contains("AM") && !up.contains("PM")) {
                                    try {
                                        if (cachedAmPmFmt == null) {
                                            cachedAmPmFmt = new SimpleDateFormat("a", Locale.US);
                                        }
                                        reusableNow.setTime(System.currentTimeMillis());
                                        String ampm = cachedAmPmFmt.format(reusableNow);
                                        if ("compact".equals(ap)) {
                                            sb.append(' ').append(ampm.substring(0, 1));
                                        } else if ("full".equals(ap)) {
                                            sb.append(' ').append(ampm);
                                        }
                                    } catch (Throwable ignored) {}
                                }
                            }

                            return sb.toString();
                        });
            }
        } catch (Throwable t) {
            Log.w(TAG, "StatusBarTweaks clock hook skipped: " + t.getMessage());
        }
    }

    private void trackClock(TextView tv) {
        synchronized (clockBaseSizes) {
            if (!clockBaseSizes.containsKey(tv)) {
                float sz = tv.getTextSize();
                clockBaseSizes.put(tv, new float[]{sz, sz});
            }
        }
        synchronized (clockBaseFaces) {
            if (!clockBaseFaces.containsKey(tv)) {
                clockBaseFaces.put(tv, tv.getTypeface());
            }
        }
    }

    private void applyClockStyle(TextView tv) {
        try {
            float[] sz;
            synchronized (clockBaseSizes) { sz = clockBaseSizes.get(tv); }
            if (sz != null) {
                float cur = tv.getTextSize();
                if (Math.abs(cur - sz[1]) > 0.5f) sz[0] = cur;
                float want = sbEnabled ? sz[0] * clockScale : sz[0];
                sz[1] = want;
                if (Math.abs(cur - want) > 0.25f) {
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, want);
                }
            }
            Typeface baseTf;
            synchronized (clockBaseFaces) { baseTf = clockBaseFaces.get(tv); }
            if (sbEnabled && clockBold) {
                Typeface boldTf;
                synchronized (clockBoldFaces) {
                    boldTf = clockBoldFaces.get(tv);
                    if (boldTf == null) {
                        boldTf = Typeface.create(baseTf != null ? baseTf : Typeface.DEFAULT, Typeface.BOLD);
                        clockBoldFaces.put(tv, boldTf);
                    }
                }
                if (tv.getTypeface() != boldTf) {
                    tv.setTypeface(boldTf);
                }
            } else if (baseTf != null && tv.getTypeface() != baseTf) {
                tv.setTypeface(baseTf);
            }
        } catch (Throwable ignored) {}
    }

    private void applyClockSeconds(TextView tv) {
        if (fShowSeconds == null || mUpdateShowSeconds == null) return;
        try {
            boolean want = sbEnabled && clockSeconds;
            if (fShowSeconds.getBoolean(tv) != want) {
                fShowSeconds.setBoolean(tv, want);
                mUpdateShowSeconds.invoke(tv);
            }
        } catch (Throwable ignored) {}
    }

    private void hookBattery(ClassLoader cl) {
        try {
            final Class<?> bmvCls = cl.loadClass("com.android.systemui.battery.BatteryMeterView");
            fBattIconView = findField(bmvCls, "mBatteryIconView");
            fBattPercentView = findField(bmvCls, "mBatteryPercentView");
            fBmLevel = findField(bmvCls, "mLevel");
            fBmPluggedIn = findField(bmvCls, "mPluggedIn");
            fBmPowerSave = findField(bmvCls, "mPowerSaveEnabled");
            mBattUpdateShowPercent = findDeclaredHookable(bmvCls, "updateShowPercent");

            for (Method m : new Method[]{
                    mBattUpdateShowPercent,
                    findDeclaredHookable(bmvCls, "scaleBatteryMeterViews"),
                    findDeclaredHookable(bmvCls, "setShowPercentType", int.class)
            }) {
                if (m == null) continue;
                module.hook(m)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object r = chain.proceed();
                            Object self = chain.getThisObject();
                            if (bmvCls.isInstance(self) && self instanceof View) {
                                View v = (View) self;
                                synchronized (batteryViews) { batteryViews.put(v, Boolean.TRUE); }
                                applyBatteryTweaks(v);
                            }
                            return r;
                        });
            }
        } catch (Throwable t) {
            Log.w(TAG, "StatusBarTweaks BatteryMeterView hook skipped: " + t.getMessage());
        }

        // Vibrant iOS battery fill colors & clean iOS 26 capsule on VivoHorBatteryIconView
        try {
            final Class<?> horCls = cl.loadClass("com.vivo.systemui.battery.VivoHorBatteryIconView");
            fHorLevelPaint = findField(horCls, "mLevelPaint");
            fHorLevel = findField(horCls, "mBatteryLevel");
            fHorCharging = findField(horCls, "mCharging");
            fHorPowerSave = findField(horCls, "mIsPowerSave");
            fHorInCharge = findField(horCls, "mInCharge");
            fHorPluggedIn = findField(horCls, "mPluggedIn");
            fHorDarkIntensity = findField(horCls, "mDarkIntensity");
            fHorIconTint = findField(horCls, "mIconTint");

            for (Method m : new Method[]{
                    findDeclaredHookable(horCls, "updateBatteryColors", int.class, int.class, int.class),
                    findDeclaredHookable(horCls, "onUpdateBatteryColorsForDarkChanged", float.class)
            }) {
                if (m == null) continue;
                module.hook(m)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object r = chain.proceed();
                            Object self = chain.getThisObject();
                            if (horCls.isInstance(self) && self instanceof View) {
                                View v = (View) self;
                                synchronized (horBatteryViews) { horBatteryViews.put(v, Boolean.TRUE); }
                                if (fHorLevelPaint != null) {
                                    try {
                                        Paint lp = (Paint) fHorLevelPaint.get(v);
                                        if (lp != null) {
                                            int c = lp.getColor();
                                            if (c != 0xFF30D158 && c != 0xFFFFCC00 && c != 0xFFFF453A) {
                                                synchronized (horBaseColors) { horBaseColors.put(v, c); }
                                            }
                                        }
                                    } catch (Throwable ignored) {}
                                }
                                if (sbEnabled && battIosColors) {
                                    applyHorBatteryColor(v);
                                }
                            }
                            return r;
                        });
            }
        } catch (Throwable t) {
            Log.w(TAG, "StatusBarTweaks VivoHorBatteryIconView hook skipped: " + t.getMessage());
        }
    }

    private void applyBatteryTweaks(View bmv) {
        try {
            float sc = sbEnabled ? battScale : 1.0f;
            if (Float.compare(bmv.getScaleX(), sc) != 0) {
                bmv.setScaleX(sc);
                bmv.setScaleY(sc);
            }
            if (fBattIconView != null) {
                Object iconObj = fBattIconView.get(bmv);
                if (iconObj instanceof View) {
                    View iv = (View) iconObj;
                    if (sbEnabled && battHideIcon) {
                        synchronized (hiddenByUs) { hiddenByUs.put(iv, Boolean.TRUE); }
                        if (iv.getVisibility() != View.GONE) iv.setVisibility(View.GONE);
                    } else {
                        boolean wasHidden;
                        synchronized (hiddenByUs) { wasHidden = hiddenByUs.remove(iv) != null; }
                        if (wasHidden && iv.getVisibility() == View.GONE) iv.setVisibility(View.VISIBLE);
                    }
                }
            }
            if (fBattPercentView != null) {
                Object pctObj = fBattPercentView.get(bmv);
                if (pctObj instanceof TextView) {
                    TextView pctTv = (TextView) pctObj;
                    if (sbEnabled && "hide".equals(battPercentMode) && !battHideIcon) {
                        synchronized (hiddenByUs) { hiddenByUs.put(pctTv, Boolean.TRUE); }
                        if (pctTv.getVisibility() != View.GONE) pctTv.setVisibility(View.GONE);
                    } else if (sbEnabled && ("always".equals(battPercentMode) || battHideIcon)) {
                        synchronized (hiddenByUs) { hiddenByUs.remove(pctTv); }
                        if (pctTv.getVisibility() != View.VISIBLE) pctTv.setVisibility(View.VISIBLE);
                    } else {
                        boolean wasHidden;
                        synchronized (hiddenByUs) { wasHidden = hiddenByUs.remove(pctTv) != null; }
                        if (wasHidden && pctTv.getVisibility() == View.GONE) pctTv.setVisibility(View.VISIBLE);
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private void applyHorBatteryColor(View horView) {
        if (fHorLevelPaint == null) return;
        try {
            Paint p = (Paint) fHorLevelPaint.get(horView);
            if (p == null) return;
            int curCol = p.getColor();
            if (curCol != 0xFF30D158 && curCol != 0xFFFFCC00 && curCol != 0xFFFF453A) {
                synchronized (horBaseColors) { horBaseColors.put(horView, curCol); }
            }
            if (!sbEnabled || !battIosColors) {
                Integer base;
                synchronized (horBaseColors) { base = horBaseColors.get(horView); }
                if (base != null && curCol != base) {
                    p.setColor(base);
                    horView.invalidate();
                }
                return;
            }
            Object parent = horView.getParent();
            int level = 50;
            boolean charging = false;
            boolean powerSave = false;
            if (fHorLevel != null) level = fHorLevel.getInt(horView);
            else if (parent != null && fBmLevel != null) level = fBmLevel.getInt(parent);
            if (fHorCharging != null && fHorCharging.getBoolean(horView)) charging = true;
            if (!charging && fHorInCharge != null && fHorInCharge.getBoolean(horView)) charging = true;
            if (!charging && fHorPluggedIn != null && fHorPluggedIn.getBoolean(horView)) charging = true;
            if (!charging && parent != null && fBmPluggedIn != null) charging = fBmPluggedIn.getBoolean(parent);
            if (fHorPowerSave != null) powerSave = fHorPowerSave.getBoolean(horView);
            else if (parent != null && fBmPowerSave != null) powerSave = fBmPowerSave.getBoolean(parent);
            int targetColor = 0;
            if (charging) {
                targetColor = 0xFF30D158; // iOS vivid charging green
            } else if (powerSave) {
                targetColor = 0xFFFFCC00; // iOS low-power yellow
            } else if (level <= 20) {
                targetColor = 0xFFFF453A; // iOS low-battery red
            }
            if (targetColor != 0) {
                if (curCol != targetColor) {
                    p.setColor(targetColor);
                    horView.invalidate();
                }
            } else {
                Integer base;
                synchronized (horBaseColors) { base = horBaseColors.get(horView); }
                if (base != null && curCol != base) {
                    p.setColor(base);
                    horView.invalidate();
                }
            }
        } catch (Throwable ignored) {}
    }

    private void hookNetworkSpeed(ClassLoader cl) {
        try {
            final Class<?> nsCls = cl.loadClass("com.vivo.systemui.statusbar.network.VivoNetworkSpeedView");
            Method mUpdate = findDeclaredHookable(nsCls, "updateNetworkSpeed", String.class);
            if (mUpdate != null) {
                module.hook(mUpdate)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object r = chain.proceed();
                            Object self = chain.getThisObject();
                            String speed = (chain.getArg(0) instanceof String) ? (String) chain.getArg(0) : "";
                            if (nsCls.isInstance(self) && self instanceof View) {
                                View v = (View) self;
                                synchronized (netSpeedViews) { netSpeedViews.put(v, speed); }
                                applyNetSpeedTweaks(v, speed);
                            }
                            return r;
                        });
            }
        } catch (Throwable t) {
            Log.w(TAG, "StatusBarTweaks VivoNetworkSpeedView hook skipped: " + t.getMessage());
        }
    }

    private static boolean isZeroSpeed(String speed) {
        if (speed == null) return true;
        String s = speed.trim();
        if (s.isEmpty()) return true;
        boolean hasDigit = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '1' && c <= '9') return false;
            if (c == '0') hasDigit = true;
        }
        return hasDigit;
    }

    private void applyNetSpeedTweaks(View v, String speed) {
        try {
            float sc = sbEnabled ? netScale : 1.0f;
            if (Float.compare(v.getScaleX(), sc) != 0) {
                v.setScaleX(sc);
                v.setScaleY(sc);
            }
            if (sbEnabled && netHideZero) {
                if (isZeroSpeed(speed)) {
                    synchronized (hiddenByUs) { hiddenByUs.put(v, Boolean.TRUE); }
                    if (v.getVisibility() != View.GONE) v.setVisibility(View.GONE);
                } else {
                    boolean wasHidden;
                    synchronized (hiddenByUs) { wasHidden = hiddenByUs.remove(v) != null; }
                    if (wasHidden && v.getVisibility() != View.VISIBLE) v.setVisibility(View.VISIBLE);
                }
            } else {
                boolean wasHidden;
                synchronized (hiddenByUs) { wasHidden = hiddenByUs.remove(v) != null; }
                if (wasHidden && v.getVisibility() == View.GONE) v.setVisibility(View.VISIBLE);
            }
        } catch (Throwable ignored) {}
    }

    private void hookCarrier(ClassLoader cl) {
        try {
            final Class<?> carCls = cl.loadClass("com.vivo.systemui.statusbar.network.VivoCarrierLabel");
            mCarrierUpdateName = findDeclaredHookable(carCls, "updateNetworkName", boolean.class);
            for (Method m : new Method[]{
                    mCarrierUpdateName,
                    findDeclaredHookable(carCls, "updateCarrierLabel", boolean.class),
                    findDeclaredHookable(carCls, "onAttachedToWindow")
            }) {
                if (m == null) continue;
                module.hook(m)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object r = chain.proceed();
                            Object self = chain.getThisObject();
                            if (carCls.isInstance(self) && self instanceof TextView) {
                                TextView tv = (TextView) self;
                                synchronized (carrierViews) { carrierViews.put(tv, Boolean.TRUE); }
                                if (sbEnabled && (carrierHide || !carrierCustom.isEmpty())) {
                                    applyCarrierTweaks(tv);
                                    tv.post(() -> applyCarrierTweaks(tv));
                                }
                            }
                            return r;
                        });
            }
        } catch (Throwable t) {
            Log.w(TAG, "StatusBarTweaks VivoCarrierLabel hook skipped: " + t.getMessage());
        }
    }

    private void applyCarrierTweaks(TextView tv) {
        try {
            if (sbEnabled && carrierHide) {
                synchronized (hiddenByUs) { hiddenByUs.put(tv, Boolean.TRUE); }
                if (tv.getVisibility() != View.GONE) tv.setVisibility(View.GONE);
            } else if (sbEnabled && !carrierCustom.isEmpty()) {
                if (!carrierCustom.equals(String.valueOf(tv.getText()))) {
                    tv.setText(carrierCustom);
                }
                boolean wasHidden;
                synchronized (hiddenByUs) { wasHidden = hiddenByUs.remove(tv) != null; }
                if (wasHidden && tv.getVisibility() == View.GONE) tv.setVisibility(View.VISIBLE);
            } else {
                boolean wasHidden;
                synchronized (hiddenByUs) { wasHidden = hiddenByUs.remove(tv) != null; }
                if (wasHidden && tv.getVisibility() == View.GONE) tv.setVisibility(View.VISIBLE);
            }
        } catch (Throwable ignored) {}
    }

    private void hookIconCleaner(ClassLoader cl) {
        try {
            final Class<?> icCls = cl.loadClass("com.android.systemui.statusbar.phone.ui.StatusBarIconControllerImpl");
            mSetIconVisibility = findDeclaredHookable(icCls, "setIconVisibility", String.class, boolean.class);
            if (mSetIconVisibility != null) {
                module.hook(mSetIconVisibility)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object self = chain.getThisObject();
                            if (self != null) {
                                synchronized (iconControllers) { iconControllers.put(self, Boolean.TRUE); }
                            }
                            if (!sbEnabled || hiddenSlots.isEmpty() || Boolean.TRUE.equals(inSelf.get())) {
                                return chain.proceed();
                            }
                            String slot = (chain.getArg(0) instanceof String) ? (String) chain.getArg(0) : null;
                            if (slot != null && shouldHideSlot(slot)) {
                                if (Boolean.TRUE.equals(chain.getArg(1))) {
                                    synchronized (hiddenSlotsByUs) { hiddenSlotsByUs.add(slot); }
                                }
                                return chain.proceed(new Object[]{slot, Boolean.FALSE});
                            }
                            return chain.proceed();
                        });
            }

            for (Method m : icCls.getDeclaredMethods()) {
                if (!isHookable(m)) continue;
                String n = m.getName();
                if ((!"handleSet".equals(n) && !"setIcon".equals(n)) || m.getParameterCount() != 2) continue;
                Class<?>[] pts = m.getParameterTypes();
                if (pts[0] != String.class || pts[1].isPrimitive()) continue;
                if (!pts[1].getName().contains("StatusBarIconHolder")) continue;
                m.setAccessible(true);
                module.hook(m)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object self = chain.getThisObject();
                            if (self != null) {
                                synchronized (iconControllers) { iconControllers.put(self, Boolean.TRUE); }
                            }
                            if (!sbEnabled || hiddenSlots.isEmpty()) return chain.proceed();
                            String slot = (chain.getArg(0) instanceof String) ? (String) chain.getArg(0) : null;
                            Object holder = chain.getArg(1);
                            if (slot != null && holder != null && shouldHideSlot(slot)) {
                                try {
                                    if (mHolderSetVisible == null) {
                                        mHolderSetVisible = findDeclaredHookable(holder.getClass(), "setVisible", boolean.class);
                                    }
                                    if (mHolderSetVisible != null) {
                                        mHolderSetVisible.invoke(holder, false);
                                    }
                                } catch (Throwable ignored) {}
                            }
                            return chain.proceed();
                        });
            }
        } catch (Throwable t) {
            Log.w(TAG, "StatusBarTweaks StatusBarIconControllerImpl hook skipped: " + t.getMessage());
        }
    }

    private boolean shouldHideSlot(String slot) {
        Set<String> hs = hiddenSlots;
        if (hs.isEmpty()) return false;
        String low = slot.toLowerCase(Locale.US);
        if (hs.contains(low)) return true;
        if (hs.contains("volte") && (low.contains("volte") || low.contains("vowifi")
                || low.equals("hd") || low.contains("ims") || low.contains("vonr"))) {
            return true;
        }
        if (hs.contains("alarm_clock") && low.contains("alarm")) return true;
        if (hs.contains("bluetooth") && low.contains("bluetooth")) return true;
        if (hs.contains("headset") && (low.contains("headset") || low.contains("earphone"))) return true;
        if (hs.contains("location") && low.contains("location")) return true;
        if (hs.contains("zen") && (low.contains("zen") || low.contains("dnd"))) return true;
        return false;
    }

    private void refreshAll() {
        ArrayList<TextView> clocks;
        synchronized (clockBaseSizes) { clocks = new ArrayList<>(clockBaseSizes.keySet()); }
        for (TextView tv : clocks) {
            if (tv == null) continue;
            applyClockStyle(tv);
            applyClockSeconds(tv);
            if (mUpdateClock != null) {
                try { mUpdateClock.invoke(tv); } catch (Throwable ignored) {}
            }
        }

        ArrayList<View> batts;
        synchronized (batteryViews) { batts = new ArrayList<>(batteryViews.keySet()); }
        for (View v : batts) {
            if (v == null) continue;
            applyBatteryTweaks(v);
            if (mBattUpdateShowPercent != null) {
                try { mBattUpdateShowPercent.invoke(v); } catch (Throwable ignored) {}
            }
        }
        ArrayList<View> hors;
        synchronized (horBatteryViews) { hors = new ArrayList<>(horBatteryViews.keySet()); }
        for (View v : hors) {
            if (v != null) {
                applyHorBatteryColor(v);
                v.invalidate();
            }
        }

        ArrayList<Map.Entry<View, String>> nets;
        synchronized (netSpeedViews) { nets = new ArrayList<>(netSpeedViews.entrySet()); }
        for (Map.Entry<View, String> e : nets) {
            if (e.getKey() != null) applyNetSpeedTweaks(e.getKey(), e.getValue());
        }

        ArrayList<TextView> cars;
        synchronized (carrierViews) { cars = new ArrayList<>(carrierViews.keySet()); }
        for (TextView tv : cars) {
            if (tv == null) continue;
            applyCarrierTweaks(tv);
            if (!sbEnabled || (!carrierHide && carrierCustom.isEmpty())) {
                if (mCarrierUpdateName != null) {
                    try { mCarrierUpdateName.invoke(tv, true); } catch (Throwable ignored) {}
                }
            }
        }

        if (mSetIconVisibility != null) {
            ArrayList<Object> ctrls;
            synchronized (iconControllers) { ctrls = new ArrayList<>(iconControllers.keySet()); }
            String[] knownSlots = {
                    "vpn", "alarm_clock", "bluetooth", "nfc", "headset",
                    "volte", "ims_volte", "vowifi", "vonr", "hd", "location", "managed_profile", "zen"
            };
            ArrayList<String> toRestore = new ArrayList<>();
            synchronized (hiddenSlotsByUs) {
                for (String s : hiddenSlotsByUs) {
                    if (!sbEnabled || !shouldHideSlot(s)) toRestore.add(s);
                }
                for (String s : toRestore) hiddenSlotsByUs.remove(s);
            }
            inSelf.set(true);
            try {
                for (Object ctrl : ctrls) {
                    if (ctrl == null) continue;
                    for (String slot : toRestore) {
                        try { mSetIconVisibility.invoke(ctrl, slot, true); } catch (Throwable ignored) {}
                    }
                    if (sbEnabled && !hiddenSlots.isEmpty()) {
                        for (String slot : knownSlots) {
                            if (shouldHideSlot(slot)) {
                                synchronized (hiddenSlotsByUs) { hiddenSlotsByUs.add(slot); }
                                try { mSetIconVisibility.invoke(ctrl, slot, false); } catch (Throwable ignored) {}
                            }
                        }
                    }
                }
            } finally {
                inSelf.set(false);
            }
        }
    }

    private void load() {
        sbEnabled = Conf.getBool("persist.land.sb_enable", true);
        clockSeconds = Conf.getBool("persist.land.sb_clock_seconds", false);
        clockDateMode = Conf.get("persist.land.sb_clock_date", "off").trim().toLowerCase(Locale.US);
        clockAmPm = Conf.get("persist.land.sb_clock_ampm", "default").trim().toLowerCase(Locale.US);
        clockScale = Conf.getFloat("persist.land.sb_clock_scale", 1.0f, 0.80f, 1.35f);
        clockBold = Conf.getBool("persist.land.sb_clock_bold", false);

        battPercentMode = Conf.get("persist.land.sb_batt_percent", "default").trim().toLowerCase(Locale.US);
        battScale = Conf.getFloat("persist.land.sb_batt_scale", 1.0f, 0.75f, 1.25f);
        battHideIcon = Conf.getBool("persist.land.sb_batt_hide_icon", false);
        battIosColors = Conf.getBool("persist.land.sb_batt_ios_color", false);

        netHideZero = Conf.getBool("persist.land.sb_netspeed_hide_zero", false);
        netScale = Conf.getFloat("persist.land.sb_netspeed_scale", 1.0f, 0.80f, 1.25f);

        carrierHide = Conf.getBool("persist.land.sb_carrier_hide", false);
        String rawCar = Conf.get("persist.land.sb_carrier_custom", "").trim();
        carrierCustom = "none".equalsIgnoreCase(rawCar) ? "" : rawCar.replace('_', ' ');

        Set<String> nextHidden = new HashSet<>();
        if (Conf.getBool("persist.land.sb_hide_vpn", false)) nextHidden.add("vpn");
        if (Conf.getBool("persist.land.sb_hide_alarm", false)) nextHidden.add("alarm_clock");
        if (Conf.getBool("persist.land.sb_hide_bt", false)) nextHidden.add("bluetooth");
        if (Conf.getBool("persist.land.sb_hide_nfc", false)) nextHidden.add("nfc");
        if (Conf.getBool("persist.land.sb_hide_headset", false)) nextHidden.add("headset");
        if (Conf.getBool("persist.land.sb_hide_volte", false)) nextHidden.add("volte");
        if (Conf.getBool("persist.land.sb_hide_location", false)) nextHidden.add("location");
        if (Conf.getBool("persist.land.sb_hide_work", false)) nextHidden.add("managed_profile");
        if (Conf.getBool("persist.land.sb_hide_dnd", false)) nextHidden.add("zen");
        hiddenSlots = nextHidden;
    }

    private static boolean isHookable(Method m) {
        if (m == null) return false;
        int mod = m.getModifiers();
        return !m.isSynthetic() && !m.isBridge()
                && !Modifier.isAbstract(mod) && !Modifier.isNative(mod);
    }

    private static Method findHierarchyHookable(Class<?> cls, Class<?> stopAt, String name, Class<?>... params) {
        for (Class<?> c = cls; c != null && c != stopAt && c != View.class && c != Object.class; c = c.getSuperclass()) {
            Method m = findDeclaredHookable(c, name, params);
            if (m != null) return m;
        }
        return null;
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
