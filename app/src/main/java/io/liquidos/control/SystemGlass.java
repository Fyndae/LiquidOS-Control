package io.liquidos.control;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * OriginOS 7 System-Wide Liquid Glass Engine (v7.1)
 *
 * Key v7.1 Fixes & Upgrades:
 *  - Fixed Dark Mode Volume & Brightness slider "empty / invisible fill" bug:
 *    Verified against OriginOS 7 VivoQsSeekBar & BlurEffectApplier: ProgressView uses Style 0
 *    3-layer custom material (mask1 WHITE fusion=6 ColorDodge, mask2 WHITE fusion=0 SrcOver)
 *    with customRadius=(0,0) inside a glass-refracting VivoQsSeekBar parent. Calling
 *    setGlassEffectCustomized on ProgressView broke VivoBlurRender's mask2 compositing on dark
 *    backdrops and slashing op2 to 0.30 made filled bars & active tiles look dark/empty.
 *    v7.1 preserves crisp luminous crystal fill (op2 0.70..0.88 on sliders, 0.64..0.84 on active
 *    ON tiles) and lets the parent seekbar handle outer glass refraction cleanly.
 *  - Fixed Floating Side Volume Bar (VivoVolumeSeekbarProgress) visibility on dark wallpapers.
 *  - Fixed SystemUI viewAreaCache premature classification & separated Lock Screen / AOD area.
 *  - Added full per-area Blur, Tint, Refraction, Rim Highlight & Frosted->Glass overrides across
 *    17 supported areas (60+ OriginOS system packages).
 */
final class SystemGlass {
    private static final String TAG = "LiquidOS";
    private static final String SYSUI = "com.android.systemui";
    private static final String PLUGIN_PKG = "com.vivo.systemuiplugin";
    private static final float BG_BLUR_MIN = 0.0f;
    private static final int TYPE_VOLUME_OVERLAY = 2020;

    // Safe shader bounds verified against OriginOS 7 VivoBlurRender
    private static final float MAX_REFR_INTENSITY = 195f;
    private static final float MAX_REFR_RANGE = 64f;
    private static final float MAX_DISPERSION = 0.28f;
    private static final float MAX_LENS_SCALE = 0.35f;

    enum Area {
        SHADE("shade"),
        LOCKSCREEN("lockscreen"),
        CC("cc"),
        VOLUME("volume"),
        POWER("power"),
        LAUNCHER("launcher"),
        WIDGETS("widgets"),
        RECENTS("recents"),
        SEARCH("search"),
        SIDEBAR("sidebar"),
        DIALOGS("dialogs"),
        SETTINGS("settings"),
        MEDIA("media"),
        TOOLS("tools"),
        COMMS("comms"),
        EXTRAS("extras"),
        ANY("any");

        final String key;
        Area(String key) { this.key = key; }
    }

    static final class Params {
        final float tint, blur, sat, alpha;
        final float refr, refrR, light, lightW, lightSat;
        final float disp, dispSat, lens;
        final float zeroTint, zeroBlur;
        final float bgDim, exposure, contrast, darkFloor, glareCut;

        Params(float tint, float blur, float sat, float alpha,
               float refr, float refrR, float light, float lightW, float lightSat,
               float disp, float dispSat, float lens,
               float zeroTint, float zeroBlur,
               float bgDim, float exposure, float contrast, float darkFloor, float glareCut) {
            this.tint = tint;
            this.blur = blur;
            this.sat = sat;
            this.alpha = alpha;
            this.refr = refr;
            this.refrR = refrR;
            this.light = light;
            this.lightW = lightW;
            this.lightSat = lightSat;
            this.disp = disp;
            this.dispSat = dispSat;
            this.lens = lens;
            this.zeroTint = zeroTint;
            this.zeroBlur = zeroBlur;
            this.bgDim = bgDim;
            this.exposure = exposure;
            this.contrast = contrast;
            this.darkFloor = darkFloor;
            this.glareCut = glareCut;
        }
    }

    private final XposedModule module;
    private final String processName;
    private final boolean isSysuiLike;
    private final Area defaultArea;

    // Master & Global parameters (default = stock OriginOS 7)
    private volatile boolean masterOn = true;
    private volatile boolean activeGlass = true;
    private volatile boolean upgradeBlur = false;
    private volatile boolean hqBlur = true; // High-Res Blur Quality: native blurLevel=12 (0.50x = 25x pixels vs 0.10x), mScale=1.0f, no 128px NPU downsample
    private volatile float gTint = 1f, gBlur = 1f, gSat = 1f, gAlpha = 1f;
    private volatile float gRefr = 1f, gRefrR = 1f, gLight = 1f, gLightW = 1f, gLightSat = 1f, gLightAngle = 0f;
    private volatile float gDisp = 0f, gDispSat = 1f, gLens = 0f;
    private volatile float gZeroTint = 1f, gZeroBlur = 1f, gBgBlur = 1f;
    private volatile float gSliderFillOpacity = 0.92f; // 0.00 (transparent) .. 1.00 (solid opaque) for CC Volume/Brightness & Floating Volume fill bars
    private volatile float gSliderFillLum = 0.98f;     // 0.00 (dark charcoal) .. 1.00 (bright pure white) for slider fill bars
    private volatile boolean sliderDarkInNight = false; // Optional: auto dark fill in Dark Mode, bright white in Light Mode
    private volatile float gBgDim = 0.0f;       // -0.80 (dim bright bg) .. 0.0 (stock) .. +0.60 (lift dark bg)
    private volatile float gExposure = 0.0f;    // -0.55 .. +0.80 HWUI HDR exposure gain (mGainExposure)
    private volatile float gContrast = 0.0f;    // -0.50 .. +0.60 HWUI backdrop contrast (mGainContrast)
    private volatile float gDarkFloor = 0.24f;  // 0.00 (pure crystal clear) .. 0.85 (deep dark glass floor)
    private volatile float gGlareCut = 0.70f;   // 0.00 (raw glare) .. 1.00 (full ColorDodge/glare suppression)
    private volatile boolean bgZoomDisable = false;
    private volatile float gBgZoomAmount = 0.08f; // 0.00 = no zoom (1.00x), 0.08 = stock 8%, max 0.12 (12%)
    private volatile boolean qsMusicGlass = true;
    private final AtomicInteger configGen = new AtomicInteger(1);

    // O(1) zero-allocation class -> Area and class trait bitmask caches
    private static final ConcurrentHashMap<Class<?>, Area> CLASS_AREA_CACHE = new ConcurrentHashMap<>(128);
    private static final ConcurrentHashMap<Class<?>, Integer> CLASS_FLAGS_CACHE = new ConcurrentHashMap<>(256);
    private static final ConcurrentHashMap<Integer, Boolean> MEDIA_ID_CACHE = new ConcurrentHashMap<>(64);
    private static final Area SENTINEL_NONE = Area.ANY;

    private static final int CF_SENSITIVE          = 1 << 0;
    private static final int CF_FULL_BG            = 1 << 1;
    private static final int CF_LAUNCHER_POPUP     = 1 << 2;
    private static final int CF_POPUP_FUSION_ROOT  = 1 << 3;
    private static final int CF_VTIP               = 1 << 4;
    private static final int CF_CC_TRACK           = 1 << 5;
    private static final int CF_SIMPLE_EFFECT      = 1 << 6;
    private static final int CF_FLOAT_VOL          = 1 << 7;
    private static final int CF_VOL_SUB            = 1 << 8;
    private static final int CF_CC_MEDIA           = 1 << 9;
    private static final int CF_LAUNCHER_FOLDER_BG = 1 << 10;
    private static final int CF_VOL_SEEKBAR_BG     = 1 << 11;
    private static final int CF_GRADIENT_BLUR      = 1 << 12;

    // Per-area controls: enable, profile, blur/tint/refr/light multipliers, frosted->glass mode, bg light/exposure/darkFloor
    private final EnumMap<Area, Boolean> areaEnabled = new EnumMap<>(Area.class);
    private final EnumMap<Area, String> areaProfile = new EnumMap<>(Area.class);
    private final EnumMap<Area, Float> areaBlurMult = new EnumMap<>(Area.class);
    private final EnumMap<Area, Float> areaTintMult = new EnumMap<>(Area.class);
    private final EnumMap<Area, Float> areaRefrMult = new EnumMap<>(Area.class);
    private final EnumMap<Area, Float> areaLightMult = new EnumMap<>(Area.class);
    private final EnumMap<Area, String> areaUpgradeMode = new EnumMap<>(Area.class); // global, on, off
    private final EnumMap<Area, Float> areaBgDimOffset = new EnumMap<>(Area.class);
    private final EnumMap<Area, Float> areaExposureOffset = new EnumMap<>(Area.class);
    private final EnumMap<Area, Float> areaDarkFloorMult = new EnumMap<>(Area.class);
    private volatile EnumMap<Area, Params> cachedParams = new EnumMap<>(Area.class);

    // Reflection cache for BlurGeometry
    static final class GeoFields {
        Field needGlass, drawOnHwUnderlay, blur, sat, col1, col2, col3, op1, op2, op3, fus1, fus2, fus3, finalOp;
        Field darken, gainExp, gainCon, gainSat, blackAlpha;
        Field refr, refrR, lightColor, l1, l1Rot, l1LenL, l1LenR, l1W, l1Sat;
        Field l2, l2W;
        Field disp, dispSat, lens;
        Field scale, useNpu, blurLevel, optKawase, vibrancyType, hasLiquidFusion;
        Field useBlurLayersX, useBlurLayersY;
    }

    private volatile boolean fReady;
    private volatile GeoFields geoFields;
    private Field fNeedGlass, fDrawOnHwUnderlay, fBlur, fSat, fCol1, fCol2, fCol3, fOp1, fOp2, fOp3, fFus1, fFus2, fFus3, fFinalOp;
    private Field fDarken, fGainExp, fGainCon, fGainSat, fBlackAlpha;
    private Field fRefr, fRefrR, fLightColor, fL1, fL1Rot, fL1LenL, fL1LenR, fL1W, fL1Sat;
    private Field fL2, fL2W;
    private Field fDisp, fDispSat, fLens;
    private Field fScale, fUseNpu, fBlurLevel, fOptKawase, fVibrancyType, fHasLiquidFusion;
    private Field fUseBlurLayersX, fUseBlurLayersY;

    // Reflection cache for View / VivoViewImpl
    private Field fView, fViewVivo, fMaterialContentType;
    private Method mSetMaterial;
    private Method mForce, mForce2, mSetBackdrop;
    private Method mSetDisp, mSetDispSat, mSetLens, mSetLiquidGlass;
    private Method mSetColorGain, mSetGrayRatio, mSetWinCornerRadius, mEnableWinG2;
    private Method mGlassCustom, mSetGlass2, mSetWinGlass2;
    private Method mInnerLight, mHighLight;
    private Method mCust10, mCust13, mCust14;
    private Method mSetBlurRadius, mSetWinBlurRadius, mSetWinBlurEffect;
    private Method mSetBlurScale, mSetWinBlurScale, mSetMaterialUseNpu;
    private Method mChooseMaterialBlurIter, mChooseBlurIter, mChooseWinBlurIter;

    // Reflection cache for Volume dialog & Launcher2 popup scoped hooks
    private volatile boolean volHookInstalled = false;
    private volatile boolean qsColorHookInstalled = false;
    private static volatile Field fVolIsBriefSeekbar;
    private final ThreadLocal<Integer> inVolumeHook = ThreadLocal.withInitial(() -> 0);
    private final ThreadLocal<Integer> inVolResetReplay = ThreadLocal.withInitial(() -> 0);
    private final Map<Object, Boolean> volDialogImpls = Collections.synchronizedMap(new WeakHashMap<>());
    private Method mVolResetAllView;
    private static final Map<View, Boolean> GRADIENT_BLUR_VIEWS = Collections.synchronizedMap(new WeakHashMap<>());
    private final Set<ClassLoader> originUiHookedLoaders = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<ClassLoader> launcherHookedLoaders = Collections.newSetFromMap(new WeakHashMap<>());
    private final ThreadLocal<Integer> inLauncherPopupScope = ThreadLocal.withInitial(() -> 0);

    // Active view tracking & O(1) area classification cache
    private final Map<View, Area> viewAreaCache = new WeakHashMap<>();
    private final Map<View, Integer> viewContentTypes = new WeakHashMap<>();
    private final Map<View, int[]> materialViews = new WeakHashMap<>();
    private final Map<View, int[]> windowBlurViews = new WeakHashMap<>();
    private final Map<View, Object[]> custom10Views = new WeakHashMap<>();
    private final Map<View, Object[]> custom13Views = new WeakHashMap<>();
    private final Map<View, Object[]> custom14Views = new WeakHashMap<>();
    private final Map<View, Float> blurRadiusViews = new WeakHashMap<>();
    private final Map<View, Float> winBlurRadiusViews = new WeakHashMap<>();
    private final Map<View, Float> liquidGlassViews = new WeakHashMap<>();
    private final Map<View, Integer> upgradedCustomViews = new WeakHashMap<>();
    private final Map<View, float[]> glassCustomViews = new WeakHashMap<>();
    private final Map<View, Object[]> innerLightViews = new WeakHashMap<>();
    private final Map<View, Object[]> highLightViews = new WeakHashMap<>();
    private final Map<View, Boolean> attachWatched = new WeakHashMap<>();
    private final Map<Object, BgBlurState> bgBlurInstances = new WeakHashMap<>();
    private final Map<Object, BgScaleState> bgScaleInstances = new WeakHashMap<>();
    private final Map<Class<?>, Boolean> hookedBgClasses = new WeakHashMap<>();
    private final Map<Object, float[]> implLightCache = new WeakHashMap<>();
    private final Map<Object, float[]> implOpticsCache = new WeakHashMap<>();
    private final Map<Object, Integer> implHqGenCache = new WeakHashMap<>();
    private volatile Class<?> cachedPairCls;
    private volatile Field fPairFirst, fPairSecond;
    private volatile java.lang.reflect.Constructor<?> cPairCtor;
    private final ConcurrentHashMap<String, Boolean> warnedKeys = new ConcurrentHashMap<>();

    private static final class BgBlurState {
        final Method setBlurMethod;
        float rawBlur;
        BgBlurState(Method setBlurMethod, float rawBlur) {
            this.setBlurMethod = setBlurMethod;
            this.rawBlur = rawBlur;
        }
    }

    private static final class BgScaleState {
        final Method setScaleMethod;
        final Field lastAlphaField;
        float lastProgress;
        BgScaleState(Method setScaleMethod, Field lastAlphaField, float lastProgress) {
            this.setScaleMethod = setScaleMethod;
            this.lastAlphaField = lastAlphaField;
            this.lastProgress = lastProgress;
        }
    }

    private final ThreadLocal<Area> currentArea = new ThreadLocal<>();
    private final ThreadLocal<View> currentView = new ThreadLocal<>();
    private final ThreadLocal<Integer> inParamsQuery = ThreadLocal.withInitial(() -> 0);
    private final ThreadLocal<Integer> forceDepth = ThreadLocal.withInitial(() -> 0);
    private final ThreadLocal<Integer> blurRadiusDepth = ThreadLocal.withInitial(() -> 0);
    private final ThreadLocal<Integer> bgBlurHookDepth = ThreadLocal.withInitial(() -> 0);
    private final ThreadLocal<Integer> custDepth = ThreadLocal.withInitial(() -> 0);
    private final ThreadLocal<Integer> glassDepth = ThreadLocal.withInitial(() -> 0);
    private final ThreadLocal<Integer> blurIterDepth = ThreadLocal.withInitial(() -> 0);
    private final ThreadLocal<Boolean> bgSelf = ThreadLocal.withInitial(() -> false);
    private final ThreadLocal<Boolean> bgScaleSelf = ThreadLocal.withInitial(() -> false);
    private final ThreadLocal<Boolean> replaying = ThreadLocal.withInitial(() -> false);

    private volatile Handler main;
    private final Runnable debouncedRefresh = this::refreshAll;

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

    private final View.OnAttachStateChangeListener attachWatch = new View.OnAttachStateChangeListener() {
        @Override
        public void onViewAttachedToWindow(View v) {
            v.removeOnAttachStateChangeListener(this);
            synchronized (attachWatched) { attachWatched.remove(v); }
            synchronized (viewAreaCache) { viewAreaCache.remove(v); }
            v.post(() -> replaySingleView(v));
        }

        @Override
        public void onViewDetachedFromWindow(View v) {}
    };

    SystemGlass(XposedModule module, String processName) {
        this.module = module;
        this.processName = processName != null ? processName : "";
        String base = this.processName;
        int colon = base.indexOf(':');
        if (colon > 0) base = base.substring(0, colon);
        this.isSysuiLike = SYSUI.equals(base) || PLUGIN_PKG.equals(base);
        this.defaultArea = areaForProcess(this.processName);
        for (Area a : Area.values()) {
            areaEnabled.put(a, Boolean.TRUE);
            areaProfile.put(a, "default");
            areaBlurMult.put(a, 1.0f);
            areaTintMult.put(a, 1.0f);
            areaRefrMult.put(a, 1.0f);
            areaLightMult.put(a, 1.0f);
            areaUpgradeMode.put(a, "global");
            areaBgDimOffset.put(a, 0.0f);
            areaExposureOffset.put(a, 0.0f);
            areaDarkFloorMult.put(a, 1.0f);
        }
    }

    static boolean wants(String processName) {
        if (processName == null || processName.isEmpty()) return false;
        if ("android".equals(processName) || "system".equals(processName)
                || "system_server".equals(processName) || "com.android.shell".equals(processName)) {
            return false;
        }
        String low = processName.toLowerCase(Locale.US);
        if (low.contains("lsposed") || low.contains("xposed") || low.contains("zygote")) return false;
        if (processName.endsWith(":island")) return false;
        if ("io.liquidos.control".equals(processName)) return false;
        if (processName.startsWith("com.vivo.gamecube") || processName.startsWith("com.vivo.gamespace")) {
            return false;
        }
        return true;
    }

    static Area areaForProcess(String proc) {
        if (proc == null || proc.isEmpty()) return Area.ANY;
        String p = proc;
        int colon = p.indexOf(':');
        if (colon > 0) p = p.substring(0, colon);

        if (SYSUI.equals(p) || PLUGIN_PKG.equals(p)) return Area.SHADE;
        if ("com.vivo.fingerprintui".equals(p) || "com.vivo.faceui".equals(p)
                || "com.vivo.nightpearl".equals(p) || "com.vivo.magazine".equals(p)) {
            return Area.LOCKSCREEN;
        }
        if ("com.vivo.upslide".equals(p)) return Area.CC;
        if ("com.bbk.launcher2".equals(p) || "com.vivo.privacylauncher".equals(p)) {
            return Area.LAUNCHER;
        }
        if ("com.vivo.card".equals(p) || "com.vivo.musicwidgetmix".equals(p)
                || "com.vivo.musicmixcard".equals(p) || "com.bbk.photoframewidget".equals(p)
                || "com.vivo.quickfunction".equals(p) || "com.vivo.ai.widget.component".equals(p)
                || "com.vivo.cardstore".equals(p)) {
            return Area.WIDGETS;
        }
        if ("com.vivo.recents".equals(p)) return Area.RECENTS;
        if ("com.vivo.globalsearch".equals(p) || "com.vivo.hiboard".equals(p)) return Area.SEARCH;
        if ("com.vivo.smartmultiwindow".equals(p) || "com.vivo.multifreeform".equals(p)
                || "com.vivo.floatingball".equals(p)
                || "com.vivo.globaldragdrop".equals(p) || "com.vivo.smartshot".equals(p)
                || "com.vivo.minscreen".equals(p) || "com.vivo.hover".equals(p)
                || "com.vivo.video.floating".equals(p)) {
            return Area.SIDEBAR;
        }
        if ("com.vivo.share".equals(p) || "com.android.intentresolver".equals(p)
                || "com.android.packageinstaller".equals(p) || "com.vivo.permissionmanager".equals(p)
                || "com.vivo.frameworkui".equals(p) || "com.vivo.credentialmanager".equals(p)
                || "com.vivo.biometrics".equals(p) || "com.android.credentialmanager".equals(p)
                || "com.vivo.doubleinstance".equals(p)) {
            return Area.DIALOGS;
        }
        if ("com.android.settings".equals(p) || "com.vivo.safecenter".equals(p)
                || "com.bbk.lite.theme".equals(p) || "com.vivo.connbase.connectcenter".equals(p)
                || "com.vivo.connbase.sysui".equals(p) || "com.bbk.account".equals(p)
                || "com.bbk.updater".equals(p)) {
            return Area.SETTINGS;
        }
        if ("com.vivo.base.gallery".equals(p) || "com.vivo.gallery".equals(p)
                || "com.android.camera".equals(p) || "com.android.bbkmusic".equals(p)
                || "com.vivo.base.player".equals(p) || "com.vivo.defaultPlayer".equals(p)
                || "com.android.bbksoundrecorder".equals(p) || "com.vivo.audiofx".equals(p)) {
            return Area.MEDIA;
        }
        if ("com.android.BBKClock".equals(p) || "com.android.notes".equals(p)
                || "com.android.filemanager".equals(p) || "com.android.documentsui".equals(p)
                || "com.android.bbkcalculator".equals(p) || "com.vivo.weather".equals(p)
                || "com.bbk.calendar".equals(p) || "com.vivo.compass".equals(p)
                || "com.vivo.browser".equals(p)) {
            return Area.TOOLS;
        }
        if ("com.android.contacts".equals(p) || "com.android.mms".equals(p)
                || "com.android.incallui".equals(p) || "com.bbk.appstore".equals(p)) {
            return Area.COMMS;
        }
        if ("com.vivo.ai.ime.nex".equals(p) || "com.android.vivo.tws.vivotws".equals(p)
                || "com.vivo.assistant".equals(p) || "com.vivo.agent".equals(p)
                || "com.vivo.ai.base.copilot".equals(p) || "com.vivo.ai.gptagent".equals(p)) {
            return Area.EXTRAS;
        }
        return Area.ANY;
    }

    private static Area classifyByClassName(String cn) {
        if (cn == null || cn.isEmpty()) return null;
        if (cn.contains("systemui.volume.") || cn.contains("volumedialog") || cn.contains("vivobigvolume")
                || cn.contains("vivovolumeseekbar")) {
            return Area.VOLUME;
        }
        if (cn.contains("biometric") || cn.contains("authcontainer") || cn.contains("credential")
                || cn.contains("alertdialog") || cn.contains("vivodialog") || cn.contains("uninstall")
                || cn.contains("deletedialog") || cn.contains("confirmdialog")) {
            return Area.DIALOGS;
        }
        if (cn.contains("globalaction") || cn.contains("power") || cn.contains("shutdown")
                || cn.contains("vivoalphabackgroundframelayout")
                || cn.contains("vivoslideanimframelayout") || cn.contains("vivoslidemaskview")) {
            return Area.POWER;
        }
        if (cn.contains("keyguard") || cn.contains("bouncer") || cn.contains("lockscreen")
                || cn.contains(".aod.") || cn.contains("aodview") || cn.contains("nightpearl")
                || cn.contains("faceui") || cn.contains("lockicon") || cn.contains("fingerprint")) {
            return Area.LOCKSCREEN;
        }
        if (cn.contains(".qs.") || cn.contains("vivoqscenter") || cn.contains("qstile")
                || cn.contains("qsseekbar") || cn.contains("controlcenter")
                || cn.contains("upslide") || cn.contains("brightnessslider")
                || cn.contains("qsvolume") || cn.contains("vivoeffectsimpleview")) {
            return Area.CC;
        }
        return null;
    }

    private static int classFlags(Class<?> cls) {
        if (cls == null) return 0;
        Integer cached = CLASS_FLAGS_CACHE.get(cls);
        if (cached != null) return cached;
        String cn = cls.getName().toLowerCase(Locale.US);
        int flags = 0;
        if (cn.contains("biometric") || cn.contains("authcontainer") || cn.contains("credential")
                || cn.contains("alertdialog") || cn.contains("alertcontroller") || cn.contains("bottomsheet")
                || cn.contains("vivodialog") || cn.contains("dialogtitle") || cn.contains("uninstall")
                || cn.contains("deletedialog") || cn.contains("confirmdialog") || cn.contains("promptview")) {
            flags |= CF_SENSITIVE;
        }
        if (cn.contains("popupbgblurview") || cn.contains("newvivodynamicblurview")
                || cn.contains("newvivodynamicnativeblurview") || cn.contains("vivodynamicblurbg")
                || cn.contains("vivodynamicblurview") || cn.contains("transitionblurview")) {
            flags |= CF_FULL_BG;
        }
        if (cn.contains("popupbgblurview") || cn.contains("newvivodynamicblurview")
                || cn.contains("newvivodynamicnativeblurview")) {
            flags |= CF_LAUNCHER_FOLDER_BG;
        }
        if (cn.contains("popupfusionlayout")) {
            flags |= CF_LAUNCHER_POPUP | CF_POPUP_FUSION_ROOT;
        } else if (cn.contains("arrowpopup") || cn.contains("popupcontainerwitharrow")
                || cn.contains("popupcontainerfunctionview") || cn.contains("customdeepshortcutview")) {
            flags |= CF_LAUNCHER_POPUP;
        }
        if (cn.contains("vtip")) {
            flags |= CF_VTIP;
        }
        if (cn.contains("vivoqsseekbar")) {
            flags |= CF_CC_TRACK;
        }
        if (cn.contains("vivoeffectsimpleview")) {
            flags |= CF_SIMPLE_EFFECT;
        }
        if (cn.contains("vivovolumeseekbarprogress")) {
            flags |= CF_FLOAT_VOL;
        } else if (cn.contains("vivovolumeseekbarbackground")) {
            flags |= CF_VOL_SEEKBAR_BG;
        } else if (cn.contains("vivovolumemusicview") || cn.contains("volumeicon") || cn.contains("volumemute")) {
            flags |= CF_VOL_SUB;
        }
        if (cn.contains("vblurlinearlayout") || cn.contains("gradientblur")
                || cn.contains("headertopblur") || cn.contains("topblurview")
                || cn.contains("bottomblurview")) {
            flags |= CF_GRADIENT_BLUR;
        }
        if (cn.contains("mediacontrol") || cn.contains("qsmedia") || cn.contains("musiccard")
                || cn.contains("mediapanel") || cn.contains("vivomediaview") || cn.contains("mediacontainer")) {
            flags |= CF_CC_MEDIA;
        }
        if (CLASS_FLAGS_CACHE.size() < 4096) {
            CLASS_FLAGS_CACHE.put(cls, flags);
        }
        return flags;
    }

    private static Area classifyClassFast(Class<?> cls) {
        if (cls == null) return null;
        Area cached = CLASS_AREA_CACHE.get(cls);
        if (cached != null) return cached == SENTINEL_NONE ? null : cached;
        Area matched = classifyByClassName(cls.getName().toLowerCase(Locale.US));
        if (CLASS_AREA_CACHE.size() < 2048) {
            CLASS_AREA_CACHE.put(cls, matched != null ? matched : SENTINEL_NONE);
        }
        return matched;
    }

    private Area resolveAreaForView(View v) {
        if (!isSysuiLike) {
            if (v != null && isSensitiveDialogOrBiometric(v, defaultArea)) return Area.DIALOGS;
            return defaultArea;
        }
        if (v == null) return Area.SHADE;

        // Fast-path exact tag check (ProgressView is always Control Center)
        if (isCcSliderProgress(v)) return Area.CC;

        boolean attached = v.isAttachedToWindow();
        if (attached) {
            synchronized (viewAreaCache) {
                Area cached = viewAreaCache.get(v);
                if (cached != null) return cached;
            }
        }

        Area resolved = null;
        boolean hasWindowLp = false;
        try {
            // 1. O(1) cached class check across view & ancestors (zero String allocation on hot path!)
            Object cur = v;
            for (int depth = 0; depth < 9 && cur != null; depth++) {
                Area match = classifyClassFast(cur.getClass());
                if (match != null) {
                    resolved = match;
                    break;
                }
                cur = (cur instanceof View) ? ((View) cur).getParent() : null;
            }

            // 2. Check Root Window type & title
            if (resolved == null) {
                View root = v.getRootView();
                if (root != null) {
                    ViewGroup.LayoutParams lp = root.getLayoutParams();
                    if (lp instanceof WindowManager.LayoutParams) {
                        hasWindowLp = true;
                        WindowManager.LayoutParams wlp = (WindowManager.LayoutParams) lp;
                        int type = wlp.type;
                        CharSequence titleCs = wlp.getTitle();
                        String title = titleCs != null ? titleCs.toString().toLowerCase(Locale.US) : "";
                        if (type == TYPE_VOLUME_OVERLAY || title.contains("volume")) resolved = Area.VOLUME;
                        else if (title.contains("biometric") || title.contains("credential")
                                || title.contains("dialog") || title.contains("alert")
                                || title.contains("uninstall")) resolved = Area.DIALOGS;
                        else if (title.contains("keyguard") || title.contains("bouncer")
                                || title.contains("lockscreen") || title.contains("aod")) resolved = Area.LOCKSCREEN;
                        else if (title.contains("globalactions") || title.contains("power")
                                || title.contains("shutdown")) resolved = Area.POWER;
                        else if (title.contains("upslide") || title.contains("controlcenter")
                                || title.contains("control_center") || title.contains("quicksettings")) resolved = Area.CC;
                        else if (type == 2009 || type == 2008 || type == 2003 || type == 2010
                                || type == 2015 || type == 2017 || type == 2024) resolved = Area.POWER;
                    }
                    if (resolved == null) {
                        resolved = classifyClassFast(root.getClass());
                    }
                }
            }
        } catch (Throwable ignored) {}

        Area finalArea = resolved != null ? resolved : Area.SHADE;
        // Only cache SHADE fallback if the window layout params were actually attached & inspected
        if (attached && (resolved != null || hasWindowLp)) {
            synchronized (viewAreaCache) {
                viewAreaCache.put(v, finalArea);
            }
        }
        return finalArea;
    }

    private boolean isAreaActive(Area area) {
        if (!masterOn) return false;
        Boolean en = areaEnabled.get(area);
        return en == null || en;
    }

    private boolean shouldUpgradeBlurFor(Area area) {
        String mode = areaUpgradeMode.get(area);
        if ("on".equals(mode)) return true;
        if ("off".equals(mode)) return false;
        return upgradeBlur;
    }

    private Params paramsFor(Area area) {
        Params p = cachedParams.get(area);
        return p != null ? p : computeParamsFor(area);
    }

    /**
     * 4 clean calibrated profiles + per-area Blur / Tint / Refraction / Rim multipliers:
     *  - "default": follows user's global sliders from the Glass tab
     *  - "realistic": crisp natural physical glass, minimal distortion, zero RGB artifacts
     *  - "liquid": smooth fluid iOS 26 / OS7 liquid glass with clean refraction & subtle dispersion
     *  - "frosted": soft matte frosted velvet glass
     */
    private Params computeParamsFor(Area area) {
        String prof = areaProfile.get(area);
        float tint, blur, sat, alpha, refr, refrR, light, lightW, lightSat, disp, dispSat, lens, zTint, zBlur;
        if ("realistic".equals(prof)) {
            tint = 0.65f; blur = 0.72f; sat = 1.15f; alpha = 1.00f;
            refr = 1.20f; refrR = 1.08f; light = 1.18f; lightW = 1.00f; lightSat = 1.05f;
            disp = 0.05f; dispSat = 0.90f; lens = 0.00f;
            zTint = 0.88f; zBlur = 0.85f;
        } else if ("liquid".equals(prof)) {
            tint = 0.48f; blur = 0.55f; sat = 1.30f; alpha = 1.00f;
            refr = 1.22f; refrR = 1.05f; light = 1.24f; lightW = 1.00f; lightSat = 1.08f;
            disp = 0.08f; dispSat = 1.10f; lens = 0.00f;
            zTint = 0.86f; zBlur = 0.85f;
        } else if ("frosted".equals(prof)) {
            tint = 1.10f; blur = 1.55f; sat = 1.15f; alpha = 1.00f;
            refr = 0.72f; refrR = 0.82f; light = 0.92f; lightW = 1.00f; lightSat = 0.95f;
            disp = 0.00f; dispSat = 1.00f; lens = 0.00f;
            zTint = 1.06f; zBlur = 1.38f;
        } else {
            tint = gTint; blur = gBlur; sat = gSat; alpha = gAlpha;
            refr = gRefr; refrR = gRefrR; light = gLight; lightW = gLightW; lightSat = gLightSat;
            disp = gDisp; dispSat = gDispSat; lens = gLens;
            zTint = gZeroTint; zBlur = gZeroBlur;
        }

        // Apply per-area Blur, Tint, Refraction, Edge Light & Background Light/Exposure/DarkFloor controls
        Float bmObj = areaBlurMult.get(area);
        Float tmObj = areaTintMult.get(area);
        Float rmObj = areaRefrMult.get(area);
        Float lmObj = areaLightMult.get(area);
        Float dimOffObj = areaBgDimOffset.get(area);
        Float expOffObj = areaExposureOffset.get(area);
        Float dfMultObj = areaDarkFloorMult.get(area);
        float bm = bmObj != null ? bmObj : 1.0f;
        float tm = tmObj != null ? tmObj : 1.0f;
        float rm = rmObj != null ? rmObj : 1.0f;
        float lm = lmObj != null ? lmObj : 1.0f;
        float dimOff = dimOffObj != null ? dimOffObj : 0.0f;
        float expOff = expOffObj != null ? expOffObj : 0.0f;
        float dfMult = dfMultObj != null ? dfMultObj : 1.0f;

        // Smart per-area calibration across all 17 areas:
        //  - Area.DIALOGS: direct override when user customizes Dialogs Blur/Tint so low global values never crush dialogs
        //  - All other areas: exact multiplicative scaling below/at 1.00x, plus smooth upward boost above 1.00x so
        //    raising any area's Blur/Tint/Refraction/Light slider (e.g. Power 2.50x, Sidebar 2.50x) reaches rich
        //    visible strength even when global Glass Blur or Tint is set low (e.g. 0.20x)!
        float effTint;
        if (area == Area.DIALOGS && Math.abs(tm - 1.0f) > 0.02f) {
            effTint = clamp(tm, 0f, 2.5f);
        } else if (tm > 1.0f) {
            effTint = clamp(Math.max(tint * tm, tint + (tm - 1.0f) * 0.85f), 0f, 2.5f);
        } else {
            effTint = clamp(tint * tm, 0f, 2.5f);
        }

        float effBlur;
        if (area == Area.DIALOGS && Math.abs(bm - 1.0f) > 0.02f) {
            effBlur = clamp(bm, 0f, 3.0f);
        } else if (bm > 1.0f) {
            effBlur = clamp(Math.max(blur * bm, blur + (bm - 1.0f) * 1.15f), 0f, 3.0f);
        } else {
            effBlur = clamp(blur * bm, 0f, 3.0f);
        }

        float effRefr = (rm > 1.0f)
                ? clamp(Math.max(refr * rm, refr + (rm - 1.0f) * 0.90f), 0f, 2.2f)
                : clamp(refr * rm, 0f, 2.2f);
        float effLight = (lm > 1.0f)
                ? clamp(Math.max(light * lm, light + (lm - 1.0f) * 0.90f), 0f, 2.2f)
                : clamp(light * lm, 0f, 2.2f);

        return new Params(
                effTint,
                effBlur,
                sat,
                alpha,
                effRefr,
                clamp(refrR * (0.65f + 0.35f * rm), 0f, 1.8f),
                effLight,
                lightW,
                lightSat,
                disp,
                dispSat,
                lens,
                clamp(zTint * tm, 0.50f, 1.80f),
                clamp(zBlur * bm, 0.25f, 3.0f),
                clamp(gBgDim + dimOff, -0.85f, 0.65f),
                clamp(gExposure + expOff, -0.55f, 0.80f),
                clamp(gContrast, -0.50f, 0.60f),
                clamp(gDarkFloor * dfMult, 0.0f, 0.85f),
                clamp(gGlareCut, 0.0f, 1.0f)
        );
    }

    private static boolean isGlassStyle(int style) {
        return style >= 401 && style <= 434;
    }

    private static boolean isDarkGlassStyle(int style, View view) {
        if (style >= 401 && style <= 407) {
            return isDarkMode(view);
        }
        switch (style) {
            case 411: case 412:
            case 417: case 418: case 419: case 420:
            case 423: case 424:
            case 427: case 428:
            case 431: case 432:
                return true;
            default:
                return false;
        }
    }

    private static boolean isTextHeavyArea(Area area) {
        return area == Area.SETTINGS
                || area == Area.DIALOGS
                || area == Area.TOOLS
                || area == Area.COMMS
                || area == Area.SIDEBAR
                || area == Area.SEARCH
                || area == Area.ANY;
    }

    /**
     * Detects BiometricPrompt ("Open Locked Folder"), Credential prompts, AlertDialogs,
     * BottomSheets, and modal system dialogs that MUST keep smooth high-quality frosted blur
     * and gentle perimeter-only bevel (never aggressive refraction or low-blur text smearing).
     */
    private boolean isBiometricView(View view) {
        if (view == null) return false;
        try {
            Object cur = view;
            for (int d = 0; d < 7 && cur != null; d++) {
                String cn = cur.getClass().getName().toLowerCase(Locale.US);
                if (cn.contains("biometric") || cn.contains("authcontainer")
                        || cn.contains("credential") || cn.contains("fingerprint") || cn.contains("faceui")) {
                    return true;
                }
                cur = (cur instanceof View) ? ((View) cur).getParent() : null;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private boolean isSensitiveDialogOrBiometric(View view, Area area) {
        if (isBiometricView(view)) return true;
        boolean forceDialogGlass = "on".equals(areaUpgradeMode.get(Area.DIALOGS));
        if (area == Area.DIALOGS) return !forceDialogGlass;
        if (view != null) {
            try {
                Object cur = view;
                for (int d = 0; d < 7 && cur != null; d++) {
                    if ((classFlags(cur.getClass()) & CF_SENSITIVE) != 0) {
                        return !forceDialogGlass;
                    }
                    cur = (cur instanceof View) ? ((View) cur).getParent() : null;
                }
                View root = view.getRootView();
                if (root != null) {
                    ViewGroup.LayoutParams lp = root.getLayoutParams();
                    if (lp instanceof WindowManager.LayoutParams) {
                        WindowManager.LayoutParams wlp = (WindowManager.LayoutParams) lp;
                        CharSequence tcs = wlp.getTitle();
                        if (tcs != null && tcs.length() > 0) {
                            String t = tcs.toString().toLowerCase(Locale.US);
                            if (t.contains("biometric") || t.contains("credential")) return true;
                            if (t.contains("dialog") || t.contains("alert")
                                    || t.contains("uninstall") || t.contains("delete")) {
                                return !forceDialogGlass;
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        return area == Area.POWER && !isFullScreenBackdrop(null, view);
    }

    /** Foreground translucent glass tiles (Control Center, Launcher, Widgets, Shade) that benefit from Kyant0 vibrancy. */
    private static boolean isGlassTileArea(Area area) {
        return area == Area.CC || area == Area.LAUNCHER || area == Area.WIDGETS || area == Area.SHADE;
    }

    private static boolean isUpgradableFrostedStyle(int style) {
        return (style >= 1 && style <= 11)
                || (style >= 51 && style <= 59)
                || (style >= 101 && style <= 113)
                || (style >= 151 && style <= 163)
                || (style >= 201 && style <= 216)
                || (style >= 251 && style <= 266)
                || (style >= 301 && style <= 303)
                || (style >= 311 && style <= 313)
                || (style >= 321 && style <= 323)
                || style == 331
                || (style >= 351 && style <= 353)
                || (style >= 361 && style <= 363)
                || (style >= 371 && style <= 373)
                || style == 381;
    }

    /**
     * Styles with dark masks carrying white text (including Light-Mode style 211 used by
     * OriginOS Help Tips / VTipsContainer, Snackbars, and Toasts where maskColor_1 == 0x000000!).
     */
    private static boolean isDarkFrostedStyle(int style) {
        return (style >= 51 && style <= 59)
                || (style >= 151 && style <= 163)
                || style == 211
                || (style >= 251 && style <= 266)
                || (style >= 351 && style <= 353)
                || (style >= 361 && style <= 363)
                || (style >= 371 && style <= 373)
                || style == 381;
    }

    /**
     * Detects full-screen window/wallpaper backdrop blur views (OriginOS contentType == 3, such as
     * Power Menu ShutdownMaterialStrategy.mVivoFlBlur, Launcher/Recents/Search backdrops) that MUST
     * NEVER receive card-level glass refraction/rim shaders (which kills their full-screen blur!).
     */
    private static boolean isLauncherFolderBackdrop(View view) {
        return view != null && (classFlags(view.getClass()) & CF_LAUNCHER_FOLDER_BG) != 0;
    }

    private float computeLauncherBackdropBlurMult(Params p) {
        // Keep open-folder & long-press backdrop blur rich even if user lowered closed-folder icon blur
        float base = Math.max(p.blur, gBlur);
        if (base <= 0.01f) return 0f;
        return clamp(Math.max(base, 0.85f + 0.55f * base), 0.65f, 2.5f);
    }

    private static boolean isGradientBlurView(View v) {
        return v != null && ((classFlags(v.getClass()) & CF_GRADIENT_BLUR) != 0
                || Boolean.TRUE.equals(GRADIENT_BLUR_VIEWS.get(v)));
    }

    private boolean isGradientBlurGeometry(Object geo) {
        if (geo == null) return false;
        try {
            GeoFields gf = this.geoFields;
            if (gf == null) {
                ensureGeoFields(geo.getClass());
                gf = this.geoFields;
            }
            if (gf != null) {
                if (gf.useBlurLayersX != null && gf.useBlurLayersX.getBoolean(geo)) return true;
                if (gf.useBlurLayersY != null && gf.useBlurLayersY.getBoolean(geo)) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private float computeGradientBlurMult(Params p) {
        if (p.blur <= 0.01f && gBlur <= 0.01f) return 0f;
        return clamp(Math.max(p.blur, 0.95f), 0.75f, 1.85f);
    }

    private boolean isFullScreenBackdrop(Object impl, View view) {
        if (view != null) {
            // PopupFusionLayout / ArrowPopup wrappers can span the DragLayer bounds but are
            // foreground liquid-fusion popups, NEVER full-screen backdrop blur layers!
            if (isLauncherPopupMenu(view)) return false;
            if ((classFlags(view.getClass()) & CF_FULL_BG) != 0) {
                return true;
            }
            synchronized (viewContentTypes) {
                Integer ct = viewContentTypes.get(view);
                if (ct != null && ct == 3) return true;
            }
        }
        if (impl != null && fMaterialContentType != null) {
            try {
                int[] cts = (int[]) fMaterialContentType.get(impl);
                if (cts != null && cts.length > 0 && cts[0] == 3) return true;
            } catch (Throwable ignored) {}
        }
        if (view != null) {
            try {
                int vw = view.getWidth();
                int vh = view.getHeight();
                if (vw > 0 && vh > 0) {
                    android.util.DisplayMetrics dm = view.getResources().getDisplayMetrics();
                    if (dm != null && vw >= dm.widthPixels * 0.90f && vh >= dm.heightPixels * 0.85f) {
                        return true;
                    }
                }
            } catch (Throwable ignored) {}
        }
        return false;
    }

    /**
     * Detects Launcher2 long-press shortcut popup views (PopupFusionLayout / ArrowPopup /
     * PopupContainerWithArrow) and their child shortcut cards (especially when opened inside an
     * open Folder where DragLayer uses a HW layer and triggers non-fusion child fallback!).
     */
    private static boolean isLauncherPopupMenu(View view) {
        if (view == null) return false;
        try {
            Object cur = view;
            for (int d = 0; d < 6 && cur != null; d++) {
                if ((classFlags(cur.getClass()) & CF_LAUNCHER_POPUP) != 0) {
                    return true;
                }
                cur = (cur instanceof View) ? ((View) cur).getParent() : null;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean isPopupFusionRoot(View view) {
        return view != null && (classFlags(view.getClass()) & CF_POPUP_FUSION_ROOT) != 0;
    }

    private static boolean isCcMediaCard(Area area, View view) {
        if (area != Area.CC || view == null) return false;
        try {
            Object cur = view;
            for (int d = 0; d < 5 && cur != null; d++) {
                if ((classFlags(cur.getClass()) & CF_CC_MEDIA) != 0) return true;
                if (cur instanceof View) {
                    View cv = (View) cur;
                    int id = cv.getId();
                    if (id != View.NO_ID) {
                        Boolean hit = MEDIA_ID_CACHE.get(id);
                        if (hit == null) {
                            boolean m = false;
                            try {
                                String en = cv.getResources().getResourceEntryName(id).toLowerCase(Locale.US);
                                m = en.contains("media") || en.contains("music");
                            } catch (Throwable ignored) {}
                            if (MEDIA_ID_CACHE.size() < 512) MEDIA_ID_CACHE.put(id, m);
                            hit = m;
                        }
                        if (hit) return true;
                    }
                    cur = cv.getParent();
                } else {
                    break;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    /** Dark sheets/bottom-sheets/menus that carry white text over photos or bright content. */
    private static boolean isDarkSheetStyle(int style) {
        return style == 251 || style == 252 || style == 253 || style == 254
                || style == 256 || style == 257 || style == 258 || style == 260
                || style == 261 || style == 263 || style == 265 || style == 211;
    }

    private static boolean isDarkPromptStyle(int style) {
        return style == 211 || style == 261;
    }

    /**
     * Detects PopupWindow / VTipsLayout / HW-underlay overlay windows (e.g. SmartMultiWindow's
     * "Drag to the Delete button to close the small window" tooltip, type=2002 / sub-windows 1000..1999).
     * Verified via live logcat & libhwui.so: these windows use contentType=2 + setMaterialDrawOnHwUnderlay(true)
     * + blurLevel=4. Setting mNeedGlassEffect=true triggers libhwui's
     * "fallbackRendering & isLiquidGlassEffect, do not applyAlgorithm" and renders 0px blur / 100% transparent.
     * Keeping them on mNeedGlassEffect=false with lush dark smoky blur guarantees real-time blur on every frame!
     */
    private boolean isPopupOrUnderlayBlur(Object geo, View view) {
        // Launcher2 long-press shortcut popups (PopupFusionLayout / ArrowPopup) live inside the
        // Launcher Activity window and use native LiquidFusion / LiquidGlass — never block them!
        if (isLauncherPopupMenu(view)) return false;
        if (geo != null && fDrawOnHwUnderlay != null) {
            try {
                if (fDrawOnHwUnderlay.getBoolean(geo)) return true;
            } catch (Throwable ignored) {}
        }
        return isPopupOrTipsOverlay(view);
    }

    private static boolean isPopupOrTipsOverlay(View view) {
        if (view == null) return false;
        try {
            if ((classFlags(view.getClass()) & CF_VTIP) != 0) return true;
            Object parent = view.getParent();
            if (parent != null && (classFlags(parent.getClass()) & CF_VTIP) != 0) {
                return true;
            }
            View root = view.getRootView();
            if (root != null) {
                ViewGroup.LayoutParams lp = root.getLayoutParams();
                if (lp instanceof WindowManager.LayoutParams) {
                    WindowManager.LayoutParams wlp = (WindowManager.LayoutParams) lp;
                    int type = wlp.type;
                    if (type == 2002 || (type >= 1000 && type <= 1999)) return true;
                    CharSequence tcs = wlp.getTitle();
                    if (tcs != null && tcs.length() > 0 && tcs.toString().toLowerCase(Locale.US).contains("popupwindow")) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    /**
     * True ONLY for Notification Center / Control Center full-screen backdrop views so
     * "Notification & Shade Backdrop Blur" (sysglass_bg_blur) ONLY controls shade backdrop blur
     * and never hijacks normal liquid glass surfaces (Power Menu, Launcher, Dialogs, etc.).
     */
    private boolean isNotificationShadeBackdrop(Object impl, View view, Area area) {
        if (!isSysuiLike) return false;
        if (area != Area.SHADE && area != Area.CC) return false;
        return isFullScreenBackdrop(impl, view);
    }

    /**
     * Calibrated full-range blur scaling (0.00x minimum crystal-clear -> 2.50x maximum silky frosted):
     *  - Respects explicit zero (mult <= 0.01f -> 0f) and preserves 0f close/hide animations
     *  - Smoothly scales low/medium blur without collapsing native glass styles prematurely
     *  - Smoothly boosts above 1.00x so even low-orig Liquid Glass styles reach rich frosted blur at 2.50x
     */
    private static float computeEffectiveBlur(float orig, float mult, boolean dark, boolean isGlass) {
        if (mult <= 0.01f) return 0f;
        float maxBlur = isGlass ? 1.0f : 1.5f;
        if (orig <= 0.001f) {
            if (isGlass && mult > 1.05f) {
                return clamp((mult - 1.0f) * 0.14f, 0f, maxBlur);
            }
            return 0f;
        }
        float scaled = orig * mult;
        if (mult > 1.0f && orig < 0.25f) {
            // Smoothly lift low-orig native glass styles so 1.0x -> 2.5x gives a clear, full-range frosted ramp
            float extra = (mult - 1.0f) * (0.25f - orig) * 0.85f;
            scaled += extra;
        }
        if (orig > 0.004f && mult >= 0.05f) {
            float minVis = isGlass ? 0.005f : 0.008f;
            scaled = Math.max(scaled, Math.min(orig, minVis));
        }
        return clamp(scaled, 0f, maxBlur);
    }

    private static boolean isDarkMode(View v) {
        if (v == null) return false;
        try {
            return (v.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    == Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Control Center Volume & Brightness slider fill view (VivoQsSeekBar.mProgressView). */
    private static boolean isCcSliderProgress(View v) {
        if (v == null) return false;
        if ("ProgressView".equals(v.getTag())) return true;
        if ((classFlags(v.getClass()) & CF_SIMPLE_EFFECT) != 0) {
            Object p = v.getParent();
            if (p != null && (classFlags(p.getClass()) & CF_CC_TRACK) != 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * Computes exact slider fill bar RGB color (used by BOTH Control Center Volume/Brightness
     * ProgressView and Floating Side Volume Bar VivoVolumeSeekbarProgress):
     *  - gSliderFillLum (0.00..1.00): 0.00 = sleek dark charcoal (#1A1D24), 1.00 = pure crisp white (#FFFFFF)
     *  - When sliderDarkInNight is ON and Dark Mode is active: dark smoked fill scaled by gSliderFillLum
     */
    private int computeSliderFillRgb(boolean dark) {
        float lum = clamp(gSliderFillLum, 0f, 1f);
        if (sliderDarkInNight && dark) {
            // Adaptive dark fill in dark mode: legible smoked graphite (#282D36) -> cool slate (#8892A4)
            int r = Math.round(40f + lum * 96f);
            int g = Math.round(45f + lum * 101f);
            int b = Math.round(54f + lum * 110f);
            return Color.rgb(Math.min(255, r), Math.min(255, g), Math.min(255, b));
        }
        // Manual direct luminance ramp: 0% -> #1A1D24 (dark), 50% -> #9499A3 (neutral), 100% -> #FFFFFF (pure white)
        int r = Math.round(26f + lum * 229f);
        int g = Math.round(29f + lum * 226f);
        int b = Math.round(36f + lum * 219f);
        return Color.rgb(Math.min(255, Math.max(0, r)), Math.min(255, Math.max(0, g)), Math.min(255, Math.max(0, b)));
    }

    /** Exact slider fill opacity (0.00 = crystal transparent .. 1.00 = solid opaque). */
    private float computeSliderFillOpacity() {
        return clamp(gSliderFillOpacity, 0f, 1f);
    }

    /** Control Center Volume & Brightness slider empty track container (VivoQsSeekBar). */
    private static boolean isCcSliderTrack(View v) {
        return v != null && (classFlags(v.getClass()) & CF_CC_TRACK) != 0;
    }

    /** Floating hardware-button volume slider progress bar (VivoVolumeSeekbarProgress). */
    private static boolean isFloatingVolumeProgress(View v) {
        return v != null && (classFlags(v.getClass()) & CF_FLOAT_VOL) != 0;
    }

    /**
     * Volume panel sub-controls (vertical/side slider tracks, progress fills, circular mute/expand buttons)
     * that must NEVER receive aggressive liquid refraction (which causes background bleed & square corner cuts).
     */
    private static boolean isVolumeSubControl(Area area, View v) {
        if (area != Area.VOLUME || v == null) return false;
        int flags = classFlags(v.getClass());
        if ((flags & CF_VOL_SEEKBAR_BG) != 0) {
            try {
                Field f = fVolIsBriefSeekbar;
                if (f == null) {
                    f = findField(v.getClass(), "mIsBriefSeekbar");
                    if (f != null) fVolIsBriefSeekbar = f;
                }
                if (f != null) {
                    // Collapsed side bar background (mIsBriefSeekbar == true) gets FULL Liquid Glass;
                    // Expanded 4-slider inner grooves (mIsBriefSeekbar == false) stay clean frosted grooves!
                    return !f.getBoolean(v);
                }
            } catch (Throwable ignored) {}
            return false;
        }
        return (flags & CF_VOL_SUB) != 0;
    }

    /**
     * Detects OriginOS 7 Style 0 active/luminous Control Center tiles (getQsActiveMaterialParam:
     * white 0.90 fusion=6 + white 0.86 fusion=0) and Volume/Brightness slider progress views.
     */
    private static boolean isActiveOpaqueCustom(Area area, View view, Object[] raw) {
        if (isCcSliderProgress(view)) return true;
        // Generic light-mask heuristic only applies to Control Center so Volume / Home Launcher /
        // Widgets / Apps never get falsely hijacked as CC active ON tiles
        if (area != Area.CC) return false;
        if (raw == null || raw.length < 10) return false;
        float blur = (raw[0] instanceof Float) ? (Float) raw[0] : -1f;
        int col1 = (raw[2] instanceof Integer) ? (Integer) raw[2] : 0;
        float op1 = (raw[3] instanceof Float) ? (Float) raw[3] : 0f;
        int fus1 = (raw[4] instanceof Integer) ? (Integer) raw[4] : 0;
        int col2 = (raw[5] instanceof Integer) ? (Integer) raw[5] : 0;
        float op2 = (raw[6] instanceof Float) ? (Float) raw[6] : 0f;
        boolean lightMasks = isLightColor(col1) && isLightColor(col2);
        // Active ON tiles in OriginOS 7 (getQsActiveMaterialParam) use bright ColorDodge (fus1==6) + high op1/op2
        if (lightMasks && fus1 == 6 && op1 >= 0.68f && op2 >= 0.55f) return true;
        if (lightMasks && blur <= 0.005f && fus1 == 6 && (op1 >= 0.72f || op2 >= 0.72f)) return true;
        return false;
    }

    private static boolean isLightColor(int c) {
        int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
        return (r * 299 + g * 587 + b * 114) >= 175000;
    }

    /** True dark charcoal/black mask color (luminance <= 90/255) safe to boost for smoky dark glass. */
    private static boolean isDarkColor(int c) {
        int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
        return (r * 299 + g * 587 + b * 114) <= 90000;
    }

    /** OriginOS VivoBlurRender brightening blend modes (PlusLighter=1, ColorDodge=6, LinearDodge=9, Screen=10). */
    private static boolean isBrighteningFusion(int fusion) {
        return fusion == 6 || fusion == 9 || fusion == 10 || fusion == 1;
    }

    private void warnOnce(String key, String msg, Throwable t) {
        if (warnedKeys.putIfAbsent(key, Boolean.TRUE) == null) {
            Log.w(TAG, msg + (t != null ? (": " + t) : ""));
        }
    }

    private boolean isIslandBypass(View view) {
        return ModuleEntry.isInIslandApply() || (isSysuiLike && ModuleEntry.isIslandContainerView(view));
    }

    void reloadFromConf() {
        load();
        postMainDebounced();
    }

    void install() throws Throwable {
        load();
        Conf.subscribe(k -> {
            if (k != null && (k.startsWith("sysglass") || "qs_music_glass".equals(k))) {
                load();
                postMainDebounced();
            }
        });

        Class<?> bmCls = Class.forName("android.view.blur.BlurMaterial");
        Class<?> vviCls = Class.forName("android.view.VivoViewImpl");
        int hookCount = 0;

        // 0. Guard BlurMaterial.getGlassEffectParamsByStyle & getBlurGeometryParamsByStyle
        //    so Launcher / MaterialSDK Bundle queries return raw stock values and are NOT double-scaled
        //    when passed into setMaterialCustomized / setGlassEffectCustomized!
        for (String queryName : new String[]{"getGlassEffectParamsByStyle", "getBlurGeometryParamsByStyle"}) {
            Method mQuery = findMethod(bmCls, queryName, int.class);
            if (mQuery != null) {
                module.hook(mQuery)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            inParamsQuery.set(inParamsQuery.get() + 1);
                            try {
                                return chain.proceed();
                            } finally {
                                inParamsQuery.set(inParamsQuery.get() - 1);
                            }
                        });
                hookCount++;
            }
        }

        // 1. Hook BlurMaterial.resolveGlassEffectBlurGeometryByStyle(BlurGeometry, int)
        Method mResolveGlass = findMethod(bmCls, "resolveGlassEffectBlurGeometryByStyle", 2);
        if (mResolveGlass != null) {
            module.hook(mResolveGlass)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object r = chain.proceed();
                        if (inParamsQuery.get() > 0 || ModuleEntry.isInIslandApply()) return r;
                        View curV = currentView.get();
                        if (isSysuiLike && ModuleEntry.isIslandContainerView(curV)) return r;
                        Object geo = chain.getArg(0);
                        Object stObj = chain.getArg(1);
                        if (geo != null && stObj instanceof Integer) {
                            int style = (Integer) stObj;
                            if (isGlassStyle(style)) {
                                Area area = currentArea.get();
                                if (area == null) area = defaultArea;
                                if (isAreaActive(area)) {
                                    scaleGlassGeometry(geo, style, area, curV, paramsFor(area));
                                }
                            }
                        }
                        return r;
                    });
            hookCount++;
        }

        // 2. Hook BlurMaterial.resolveBlurGeometryByStyle(BlurGeometry, int) for frosted -> Liquid Glass upgrade
        Method mResolveBlur = findMethod(bmCls, "resolveBlurGeometryByStyle", 2);
        if (mResolveBlur != null) {
            module.hook(mResolveBlur)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object r = chain.proceed();
                        if (inParamsQuery.get() > 0 || ModuleEntry.isInIslandApply()) return r;
                        View curV = currentView.get();
                        if (isSysuiLike && ModuleEntry.isIslandContainerView(curV)) return r;
                        Object geo = chain.getArg(0);
                        Object stObj = chain.getArg(1);
                        if (geo != null && stObj instanceof Integer) {
                            int style = (Integer) stObj;
                            if (isUpgradableFrostedStyle(style)) {
                                Area area = currentArea.get();
                                if (area == null) area = defaultArea;
                                if (isAreaActive(area)) {
                                    ensureGeoFields(geo.getClass());
                                    boolean ccMedia = isCcMediaCard(area, curV);
                                    boolean gradBlur = isGradientBlurView(curV) || isGradientBlurGeometry(geo);
                                    boolean floatVol = isFloatingVolumeProgress(curV);
                                    boolean volSub = isVolumeSubControl(area, curV);
                                    if (floatVol || volSub) return r;
                                    boolean wantUpgrade = !gradBlur && (ccMedia ? qsMusicGlass : shouldUpgradeBlurFor(area));
                                    if (wantUpgrade && !isPopupOrUnderlayBlur(geo, curV)) {
                                        upgradeFrostedToGlass(geo, style, area, curV, paramsFor(area));
                                    } else {
                                        scaleFrostedGeometry(geo, style, area, paramsFor(area));
                                    }
                                }
                            }
                        }
                        return r;
                    });
            hookCount++;
        }

        // Cache View & VivoViewImpl fields & optical methods once
        fViewVivo = findField(View.class, "mVivoView");
        mSetMaterial = findMethod(View.class, "setMaterial", int.class, int.class);
        fView = findField(vviCls, "mView");
        fMaterialContentType = findField(vviCls, "mMaterialContentType");
        mSetDisp = findMethod(vviCls, "setGlassEffectDispersion", float.class);
        mSetDispSat = findMethod(vviCls, "setGlassEffectDispersionSaturation", float.class);
        mSetLens = findMethod(vviCls, "setGlassEffectLensRefraction", float.class);
        mSetColorGain = findMethod(vviCls, "setMaterialColorGain", float.class, float.class, float.class);
        mSetGrayRatio = findMethod(vviCls, "setMaterialGrayRatio", float.class, float.class, float.class);
        mSetWinCornerRadius = findMethod(vviCls, "setWindowBlurCornerRadius",
                float.class, float.class, float.class, float.class,
                float.class, float.class, float.class, float.class);
        mEnableWinG2 = findMethod(vviCls, "enableWindowBlurG2Style", boolean.class);

        // 3. Hook canonical VivoViewImpl.setMaterialForce(int, int, int) (and 2-arg only if 3-arg absent)
        //    Verified on OriginOS 7 VivoViewImpl:
        //      setMaterial(Bundle) -> setMaterial(II) -> setMaterial(III) -> setMaterialForce(III)
        //      setMaterialForce(II) -> setMaterialForce(III)
        //    Hooking ONLY the canonical sink guarantees ALL callers (int-args & Bundle) flow through ONE
        //    hook without forceDepth blocking inner calls or double-scaling!
        mForce = findSetMaterialForce(vviCls);
        mForce2 = findMethod(vviCls, "setMaterialForce", int.class, int.class);
        if (mForce != null) {
            hookMaterialIntEntry(mForce, mForce.getParameterCount() >= 3);
            hookCount++;
        } else if (mForce2 != null) {
            mForce = mForce2;
            hookMaterialIntEntry(mForce2, false);
            hookCount++;
        }

        // 3a. Hook VivoViewImpl.setBackdropBlurEffect(...) so direct callers (bypassing setMaterialForce)
        //     still establish currentArea/currentView before BlurMaterial.resolveBlurGeometryByStyle!
        for (Method m : vviCls.getDeclaredMethods()) {
            if (!"setBackdropBlurEffect".equals(m.getName())) continue;
            if (m.isSynthetic() || m.isBridge() || Modifier.isAbstract(m.getModifiers()) || Modifier.isNative(m.getModifiers())) continue;
            if (m.getParameterCount() == 9 || (m.getParameterCount() == 8 && mSetBackdrop == null)) {
                mSetBackdrop = m;
                m.setAccessible(true);
            }
        }
        if (mSetBackdrop != null) {
            module.hook(mSetBackdrop)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (forceDepth.get() > 0) return chain.proceed();
                        Object impl = chain.getThisObject();
                        View view = getViewFromImpl(impl);
                        if (isIslandBypass(view)) return chain.proceed();
                        Area prev = currentArea.get();
                        View prevView = currentView.get();
                        Area area = prev != null ? prev : resolveAreaForView(view);
                        currentArea.set(area);
                        currentView.set(view);
                        try {
                            return chain.proceed();
                        } finally {
                            if (prev == null) currentArea.remove();
                            else currentArea.set(prev);
                            if (prevView == null) currentView.remove();
                            else currentView.set(prevView);
                        }
                    });
            hookCount++;
        }

        // 3b. Hook VivoViewImpl.setWindowBlurEffect(int, boolean) for direct window-blur callers
        mSetWinBlurEffect = findMethod(vviCls, "setWindowBlurEffect", int.class, boolean.class);
        if (mSetWinBlurEffect != null) {
            module.hook(mSetWinBlurEffect)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object impl = chain.getThisObject();
                        View view = getViewFromImpl(impl);
                        int style = (chain.getArg(0) instanceof Integer) ? (Integer) chain.getArg(0) : -99;
                        boolean noDelay = Boolean.TRUE.equals(chain.getArg(1));
                        boolean direct = forceDepth.get() == 0;

                        Area prev = currentArea.get();
                        View prevView = currentView.get();
                        Area area = prev != null ? prev : resolveAreaForView(view);
                        currentArea.set(area);
                        currentView.set(view);
                        try {
                            Object r = chain.proceed();
                            if (direct && view != null) {
                                if (isGlassStyle(style) || isUpgradableFrostedStyle(style)) {
                                    synchronized (winBlurRadiusViews) { winBlurRadiusViews.remove(view); }
                                    synchronized (windowBlurViews) {
                                        windowBlurViews.put(view, new int[]{style, noDelay ? 1 : 0});
                                    }
                                    if (isSysuiLike && !view.isAttachedToWindow()) watchAttach(view);
                                    if (isAreaActive(area)) {
                                        Params p = paramsFor(area);
                                        boolean dark = isGlassStyle(style) ? isDarkGlassStyle(style, view) : isDarkFrostedStyle(style);
                                        boolean sensitive = isSensitiveDialogOrBiometric(view, area);
                                        if (!sensitive && (isGlassStyle(style) || (!isPopupOrTipsOverlay(view) && shouldUpgradeBlurFor(area)))) {
                                            pushExtraOptics(impl, area, dark, !isGlassStyle(style), p);
                                        }
                                        pushBackdropLightToImpl(impl, 0, dark, isFullScreenBackdrop(impl, view), p);
                                        pushHighResQualityToImpl(impl);
                                    }
                                } else if (style < -1) {
                                    synchronized (windowBlurViews) { windowBlurViews.remove(view); }
                                }
                            }
                            return r;
                        } finally {
                            if (prev == null) currentArea.remove();
                            else currentArea.set(prev);
                            if (prevView == null) currentView.remove();
                            else currentView.set(prevView);
                        }
                    });
            hookCount++;
        }

        // 3c. Hook VivoViewImpl.clearMaterial() / clearMaterial(int) to purge stale tracked state
        for (Method mClear : new Method[]{
                findMethod(vviCls, "clearMaterial"),
                findMethod(vviCls, "clearMaterial", int.class)
        }) {
            if (mClear == null) continue;
            module.hook(mClear)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        View view = getViewFromImpl(chain.getThisObject());
                        if (view != null) {
                            clearTrackedView(view);
                            synchronized (viewContentTypes) { viewContentTypes.remove(view); }
                        }
                        return chain.proceed();
                    });
        }

        // 3d. Hook VivoViewImpl.setBlurRadius(float) & setWindowBlurRadius(float)
        //     Covers setMaterialBlurRadius(float) and direct Launcher/Drawer/Search/Recents dynamic blur.
        //     Skip calls originating inside VivoDynamicBlurBg (bgBlurHookDepth > 0) so backdrop blur is
        //     scaled cleanly once, and NEVER enforce hidden blur floors above the user's slider value!
        mSetBlurRadius = findMethod(vviCls, "setBlurRadius", float.class);
        if (mSetBlurRadius != null) {
            module.hook(mSetBlurRadius)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (blurRadiusDepth.get() > 0 || bgBlurHookDepth.get() > 0) return chain.proceed();
                        Object impl = chain.getThisObject();
                        View view = getViewFromImpl(impl);
                        if (isIslandBypass(view)) return chain.proceed();
                        float raw = (Float) chain.getArg(0);
                        if (view != null) {
                            synchronized (blurRadiusViews) { blurRadiusViews.put(view, raw); }
                            if (isSysuiLike && !view.isAttachedToWindow()) watchAttach(view);
                        }
                        if (raw <= 0.001f) return chain.proceed();
                        Area area = resolveAreaForView(view);
                        if (!isAreaActive(area)) return chain.proceed();
                        boolean shadeBg = isNotificationShadeBackdrop(impl, view, area);
                        float scaled;
                        if (shadeBg) {
                            float mult = clamp(gBgBlur, BG_BLUR_MIN, 2.0f);
                            scaled = raw > 2.0f
                                    ? clamp(raw * mult, 0f, Math.max(raw * 2.2f, 250f))
                                    : computeEffectiveBlur(raw, mult, isDarkMode(view), false);
                        } else {
                            Params p = paramsFor(area);
                            float mult = isGradientBlurView(view)
                                    ? computeGradientBlurMult(p)
                                    : ((area == Area.LAUNCHER && isLauncherFolderBackdrop(view))
                                            ? computeLauncherBackdropBlurMult(p)
                                            : p.blur);
                            scaled = raw > 2.0f
                                    ? clamp(raw * mult, 0f, Math.max(raw * 2.5f, 250f))
                                    : computeEffectiveBlur(raw, mult, isDarkMode(view), false);
                        }
                        if (Math.abs(scaled - raw) < 1e-4f) return chain.proceed();
                        blurRadiusDepth.set(blurRadiusDepth.get() + 1);
                        try {
                            return chain.proceed(new Object[]{scaled});
                        } finally {
                            blurRadiusDepth.set(blurRadiusDepth.get() - 1);
                        }
                    });
            hookCount++;
        }

        mSetWinBlurRadius = findMethod(vviCls, "setWindowBlurRadius", float.class);
        if (mSetWinBlurRadius != null) {
            module.hook(mSetWinBlurRadius)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (blurRadiusDepth.get() > 0 || bgBlurHookDepth.get() > 0) return chain.proceed();
                        Object impl = chain.getThisObject();
                        View view = getViewFromImpl(impl);
                        if (isIslandBypass(view)) return chain.proceed();
                        float raw = (Float) chain.getArg(0);
                        if (view != null) {
                            synchronized (winBlurRadiusViews) { winBlurRadiusViews.put(view, raw); }
                            if (isSysuiLike && !view.isAttachedToWindow()) watchAttach(view);
                        }
                        if (raw <= 0.001f) return chain.proceed();
                        Area area = resolveAreaForView(view);
                        if (!isAreaActive(area)) return chain.proceed();
                        boolean shadeBg = isNotificationShadeBackdrop(impl, view, area);
                        float scaled;
                        if (shadeBg) {
                            float mult = clamp(gBgBlur, BG_BLUR_MIN, 2.0f);
                            scaled = raw > 2.0f
                                    ? clamp(raw * mult, 0f, Math.max(raw * 2.2f, 250f))
                                    : computeEffectiveBlur(raw, mult, isDarkMode(view), false);
                        } else {
                            Params p = paramsFor(area);
                            float mult = isGradientBlurView(view)
                                    ? computeGradientBlurMult(p)
                                    : ((area == Area.LAUNCHER && isLauncherFolderBackdrop(view))
                                            ? computeLauncherBackdropBlurMult(p)
                                            : p.blur);
                            scaled = raw > 2.0f
                                    ? clamp(raw * mult, 0f, Math.max(raw * 2.5f, 250f))
                                    : computeEffectiveBlur(raw, mult, isDarkMode(view), false);
                        }
                        if (Math.abs(scaled - raw) < 1e-4f) return chain.proceed();
                        blurRadiusDepth.set(blurRadiusDepth.get() + 1);
                        try {
                            return chain.proceed(new Object[]{scaled});
                        } finally {
                            blurRadiusDepth.set(blurRadiusDepth.get() - 1);
                        }
                    });
            hookCount++;
        }

        // 3d-grad. Track gradient blur views via VivoViewImpl gradient methods so progressive blur
        //          bars keep smooth multi-layer alpha/radius gradients without 3D glass distortion.
        for (Method mg : vviCls.getDeclaredMethods()) {
            String mn = mg.getName();
            if (!"setGradientHeight".equals(mn)
                    && !"setMaterialGradient".equals(mn)
                    && !"setMaterialGradientAdd".equals(mn)
                    && !"setMaterialGradientLayers".equals(mn)
                    && !"setMaterialGradientLevel".equals(mn)
                    && !"setBlurGradient".equals(mn)
                    && !"setBlurGradientAdd".equals(mn)
                    && !"setBlurGradientLayers".equals(mn)
                    && !"setWindowBlurGradient".equals(mn)
                    && !"setWindowBlurGradientAdd".equals(mn)
                    && !"setWindowBlurGradientLayers".equals(mn)) {
                continue;
            }
            if (mg.isSynthetic() || mg.isBridge() || Modifier.isAbstract(mg.getModifiers()) || Modifier.isNative(mg.getModifiers())) {
                continue;
            }
            mg.setAccessible(true);
            module.hook(mg)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object impl = chain.getThisObject();
                        View view = getViewFromImpl(impl);
                        if (view != null) {
                            boolean firstMark = (GRADIENT_BLUR_VIEWS.put(view, Boolean.TRUE) == null);
                            if (firstMark && !Boolean.TRUE.equals(replaying.get())) {
                                maybeClearUpgradedCustomGlass(impl, view);
                                boolean hasMat;
                                synchronized (materialViews) { hasMat = materialViews.containsKey(view); }
                                if (!hasMat) {
                                    synchronized (custom10Views) { hasMat = custom10Views.containsKey(view); }
                                }
                                if (!hasMat) {
                                    synchronized (custom13Views) { hasMat = custom13Views.containsKey(view); }
                                }
                                if (!hasMat) {
                                    synchronized (custom14Views) { hasMat = custom14Views.containsKey(view); }
                                }
                                if (hasMat) {
                                    if (view.isAttachedToWindow()) replaySingleView(view);
                                    else watchAttach(view);
                                }
                            }
                        }
                        return chain.proceed();
                    });
            hookCount++;
        }

        // 3e. Native High-Res Blur Quality Engine (v8.5):
        //     Verified directly in OriginOS 7 /system/bin/surfaceflinger (ExtensionBlurFilter)
        //     and /system/lib64/libhwui.so + FtSlidePanelLayout.chooseMaterialBlurIteration(12):
        //      - mBlurLevel = 12 (0xC): switches BOTH SurfaceFlinger ((lvl & 0xC) == 0xC) and HWUI
        //        (optimizedKawase && (lvl & 4) != 0) from 0.10x (108x240 blocky 10x10 pixels) to
        //        0.50x (540x1200 = 5x linear / 25x pixel resolution!)
        //      - mOptimizedKawaseBlurEnabled = true so HWUI enters the 0.50x high-res branch
        //      - mScale = 1.0f (native 100% scale, never downscaled below 1.0f)
        //      - mUseNpu = false (never drop into OriginOS's 128px-wide NPU downsample buffer)
        //      - VivoBlurRender.isDownsampleTarget() = false (no Launcher LayerRecorder downsample)
        //     NOTE: Never clamp mWindowBlurPerfLevel to 0 (it controls GPU boost freq, not blur quality!)
        mSetBlurScale = findMethod(vviCls, "setBlurScale", float.class);
        if (mSetBlurScale != null) {
            module.hook(mSetBlurScale)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (masterOn && hqBlur) {
                            float raw = (Float) chain.getArg(0);
                            if (raw > 0f && raw < 1.0f) {
                                return chain.proceed(new Object[]{1.0f});
                            }
                        }
                        return chain.proceed();
                    });
            hookCount++;
        }

        mSetWinBlurScale = findMethod(vviCls, "setWindowBlurScale", float.class);
        if (mSetWinBlurScale != null) {
            module.hook(mSetWinBlurScale)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (masterOn && hqBlur) {
                            float raw = (Float) chain.getArg(0);
                            if (raw > 0f && raw < 1.0f) {
                                return chain.proceed(new Object[]{1.0f});
                            }
                        }
                        return chain.proceed();
                    });
            hookCount++;
        }

        mSetMaterialUseNpu = findMethod(vviCls, "setMaterialUseNpu", boolean.class);
        if (mSetMaterialUseNpu != null) {
            module.hook(mSetMaterialUseNpu)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (masterOn && hqBlur && Boolean.TRUE.equals(chain.getArg(0))) {
                            return chain.proceed(new Object[]{Boolean.FALSE});
                        }
                        return chain.proceed();
                    });
            hookCount++;
        }

        mChooseMaterialBlurIter = findMethod(vviCls, "chooseMaterialBlurIteration", int.class);
        mChooseBlurIter = findMethod(vviCls, "chooseBlurIteration", int.class);
        mChooseWinBlurIter = findMethod(vviCls, "chooseWindowBlurIteration", int.class);
        for (Method mIter : new Method[]{mChooseMaterialBlurIter, mChooseBlurIter, mChooseWinBlurIter}) {
            if (mIter == null) continue;
            module.hook(mIter)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (blurIterDepth.get() > 0) return chain.proceed();
                        if (masterOn && hqBlur) {
                            int lvl = (Integer) chain.getArg(0);
                            // CRITICAL: NEVER touch blurLevel=2 (bit 1 = OriginOS Vibrancy shader used by
                            // Volume slider fill & icons), Launcher LiquidFusion popups, or GradientBlur!
                            if ((lvl & 2) != 0) return chain.proceed();
                            View v = getViewFromImpl(chain.getThisObject());
                            if (v != null && (isPopupFusionRoot(v) || isLauncherPopupMenu(v)
                                    || isGradientBlurView(v) || isFloatingVolumeProgress(v)
                                    || isVolumeSubControl(resolveAreaForView(v), v))) {
                                return chain.proceed();
                            }
                            int hi = lvl | 12;
                            if (hi != lvl) {
                                blurIterDepth.set(blurIterDepth.get() + 1);
                                try {
                                    return chain.proceed(new Object[]{hi});
                                } finally {
                                    blurIterDepth.set(blurIterDepth.get() - 1);
                                }
                            }
                        }
                        return chain.proceed();
                    });
            hookCount++;
        }

        hookCount += installBlurQualityRenderHooks();

        // 4. Hook canonical VivoViewImpl.setMaterialCustomized (10-arg & 14-arg; 13-arg only if 14-arg absent)
        //    Verified on OriginOS 7 VivoViewImpl:
        //      setMaterialCustomized(Bundle) -> setMaterialCustomized(13-arg) -> setMaterialCustomized(14-arg)
        //    Do NOT increment custDepth on Bundle/13-arg wrappers or they block the 14-arg hook!
        //    Also hook direct setBlurCustomized / setWindowBlurCustomized guarded by custDepth for direct callers.
        for (Method m : vviCls.getDeclaredMethods()) {
            if (!"setMaterialCustomized".equals(m.getName())) continue;
            if (m.isSynthetic() || m.isBridge() || Modifier.isAbstract(m.getModifiers()) || Modifier.isNative(m.getModifiers())) continue;
            int pc = m.getParameterCount();
            if (pc == 10) {
                mCust10 = m;
                mCust10.setAccessible(true);
            } else if (pc == 13) {
                mCust13 = m;
                mCust13.setAccessible(true);
            } else if (pc == 14) {
                mCust14 = m;
                mCust14.setAccessible(true);
            }
        }
        if (mCust10 != null) {
            hookCustomMaterial(mCust10, 10, true);
            hookCount++;
        }
        if (mCust14 != null) {
            hookCustomMaterial(mCust14, 14, true);
            hookCount++;
        } else if (mCust13 != null) {
            hookCustomMaterial(mCust13, 13, true);
            hookCount++;
        }
        for (Method m : vviCls.getDeclaredMethods()) {
            String n = m.getName();
            if (!"setBlurCustomized".equals(n) && !"setWindowBlurCustomized".equals(n)) continue;
            if (m.isSynthetic() || m.isBridge() || Modifier.isAbstract(m.getModifiers()) || Modifier.isNative(m.getModifiers())) continue;
            int pc = m.getParameterCount();
            if (pc == 10 || pc == 13 || pc == 14) {
                m.setAccessible(true);
                hookCustomMaterial(m, pc, false);
                hookCount++;
            }
        }

        // 5. Hook canonical VivoViewImpl glass & stroke methods:
        //    Verified on OriginOS 7 VivoViewImpl:
        //      setGlassEffectCustomized(Bundle) -> setGlassEffectCustomized(float, float) -> setGlassEffect / setWindowGlassEffect
        //      setGlassEffectInnerStrokeLight(Bundle) -> setGlassEffectInnerStrokeLight(7-arg)
        //      setGlassEffectHighInnerStrokeLight(Bundle) -> setGlassEffectHighInnerStrokeLight(4-arg)
        //    Never block Bundle wrappers with glassDepth so Launcher/SystemUIPlugin Bundle calls always tune!
        mGlassCustom = findMethod(vviCls, "setGlassEffectCustomized", float.class, float.class);
        if (mGlassCustom != null) {
            mGlassCustom.setAccessible(true);
            module.hook(mGlassCustom)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (glassDepth.get() > 0) return chain.proceed();
                        Object impl = chain.getThisObject();
                        View view = getViewFromImpl(impl);
                        if (isIslandBypass(view)) return chain.proceed();
                        float rawRefr = (Float) chain.getArg(0);
                        float rawRange = (Float) chain.getArg(1);
                        if (view != null) {
                            synchronized (glassCustomViews) {
                                glassCustomViews.put(view, new float[]{rawRefr, rawRange});
                            }
                            if (isSysuiLike && !view.isAttachedToWindow()) watchAttach(view);
                        }
                        Area area = resolveAreaForView(view);
                        if (!isAreaActive(area)) {
                            return chain.proceed();
                        }
                        Params p = paramsFor(area);
                        glassDepth.set(glassDepth.get() + 1);
                        try {
                            boolean dark = isDarkMode(view);
                            boolean textHeavy = isTextHeavyArea(area);
                            boolean sensitive = isSensitiveDialogOrBiometric(view, area);
                            float maxR = sensitive ? 46f : ((textHeavy && !dark) ? 115f : MAX_REFR_INTENSITY);
                            float maxRg = sensitive ? 14f : ((textHeavy && !dark) ? 28f : MAX_REFR_RANGE);
                            float wantRefr = rawRefr * (sensitive ? Math.min(p.refr, 0.85f) : p.refr);
                            float wantRange = rawRange * (sensitive ? Math.min(p.refrR, 0.75f) : p.refrR);
                            Object r = chain.proceed(new Object[]{
                                    clamp(wantRefr, 0f, maxR),
                                    clamp(wantRange, 0f, maxRg)
                            });
                            if (!sensitive) {
                                pushExtraOptics(impl, area, dark, false, p);
                            }
                            return r;
                        } finally {
                            glassDepth.set(glassDepth.get() - 1);
                        }
                    });
            hookCount++;
        }

        mSetGlass2 = findMethod(vviCls, "setGlassEffect", float.class, float.class);
        mSetWinGlass2 = findMethod(vviCls, "setWindowGlassEffect", float.class, float.class);
        for (Method mg : new Method[]{mSetGlass2, mSetWinGlass2}) {
            if (mg == null) continue;
            mg.setAccessible(true);
            module.hook(mg)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (glassDepth.get() > 0) return chain.proceed();
                        Object impl = chain.getThisObject();
                        View view = getViewFromImpl(impl);
                        if (isIslandBypass(view)) return chain.proceed();
                        float rawRefr = (Float) chain.getArg(0);
                        float rawRange = (Float) chain.getArg(1);
                        Area area = resolveAreaForView(view);
                        if (!isAreaActive(area)) return chain.proceed();
                        Params p = paramsFor(area);
                        glassDepth.set(glassDepth.get() + 1);
                        try {
                            boolean dark = isDarkMode(view);
                            boolean textHeavy = isTextHeavyArea(area);
                            boolean sensitive = isSensitiveDialogOrBiometric(view, area);
                            float maxR = sensitive ? 46f : ((textHeavy && !dark) ? 115f : MAX_REFR_INTENSITY);
                            float maxRg = sensitive ? 14f : ((textHeavy && !dark) ? 28f : MAX_REFR_RANGE);
                            Object r = chain.proceed(new Object[]{
                                    clamp(rawRefr * (sensitive ? Math.min(p.refr, 0.85f) : p.refr), 0f, maxR),
                                    clamp(rawRange * (sensitive ? Math.min(p.refrR, 0.75f) : p.refrR), 0f, maxRg)
                            });
                            return r;
                        } finally {
                            glassDepth.set(glassDepth.get() - 1);
                        }
                    });
            hookCount++;
        }

        mInnerLight = findMethod(vviCls, "setGlassEffectInnerStrokeLight",
                int.class, float.class, float.class, float.class, float.class, int.class, float.class);
        if (mInnerLight != null) {
            mInnerLight.setAccessible(true);
            module.hook(mInnerLight)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (glassDepth.get() > 0) return chain.proceed();
                        Object impl = chain.getThisObject();
                        View view = getViewFromImpl(impl);
                        Object[] raw = new Object[]{
                                chain.getArg(0), chain.getArg(1), chain.getArg(2),
                                chain.getArg(3), chain.getArg(4), chain.getArg(5), chain.getArg(6)
                        };
                        if (view != null) {
                            synchronized (innerLightViews) {
                                innerLightViews.put(view, raw);
                            }
                        }
                        Area area = resolveAreaForView(view);
                        if (!isAreaActive(area)) return chain.proceed();
                        Params p = paramsFor(area);
                        Object[] mod = scaleInnerLightArgs(raw, p);
                        glassDepth.set(glassDepth.get() + 1);
                        try {
                            return chain.proceed(mod);
                        } finally {
                            glassDepth.set(glassDepth.get() - 1);
                        }
                    });
            hookCount++;
        }

        mHighLight = findMethod(vviCls, "setGlassEffectHighInnerStrokeLight",
                float.class, float.class, float.class, int.class);
        if (mHighLight != null) {
            mHighLight.setAccessible(true);
            module.hook(mHighLight)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (glassDepth.get() > 0) return chain.proceed();
                        Object impl = chain.getThisObject();
                        View view = getViewFromImpl(impl);
                        Object[] raw = new Object[]{
                                chain.getArg(0), chain.getArg(1), chain.getArg(2), chain.getArg(3)
                        };
                        if (view != null) {
                            synchronized (highLightViews) {
                                highLightViews.put(view, raw);
                            }
                        }
                        Area area = resolveAreaForView(view);
                        if (!isAreaActive(area)) return chain.proceed();
                        Params p = paramsFor(area);
                        Object[] mod = scaleHighLightArgs(raw, p);
                        glassDepth.set(glassDepth.get() + 1);
                        try {
                            return chain.proceed(mod);
                        } finally {
                            glassDepth.set(glassDepth.get() - 1);
                        }
                    });
            hookCount++;
        }

        // 5b. Hook OriginOS 7 Android 17 native AGSL Liquid Glass RuntimeShader path
        mSetLiquidGlass = findMethod(vviCls, "setLiquidGlassEffect", float.class);
        if (mSetLiquidGlass != null) {
            mSetLiquidGlass.setAccessible(true);
            module.hook(mSetLiquidGlass)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (glassDepth.get() > 0) return chain.proceed();
                        Object impl = chain.getThisObject();
                        View view = getViewFromImpl(impl);
                        if (isIslandBypass(view)) return chain.proceed();
                        float raw = (Float) chain.getArg(0);
                        if (view != null) {
                            synchronized (liquidGlassViews) {
                                liquidGlassViews.put(view, raw);
                            }
                            if (isSysuiLike && !view.isAttachedToWindow()) watchAttach(view);
                        }
                        Area area = resolveAreaForView(view);
                        if (!isAreaActive(area)) return chain.proceed();
                        Params p = paramsFor(area);
                        float scaled = raw <= 0.001f ? raw : clamp(raw * p.refr, 0f, 2.0f);
                        if (Math.abs(scaled - raw) < 1e-4f) return chain.proceed();
                        glassDepth.set(glassDepth.get() + 1);
                        try {
                            return chain.proceed(new Object[]{scaled});
                        } finally {
                            glassDepth.set(glassDepth.get() - 1);
                        }
                    });
            hookCount++;
        }

        String msg = "SystemGlass v10.1 installed in " + processName
                + " (defaultArea=" + defaultArea.key + ", on=" + masterOn
                + ", activeGlass=" + activeGlass + ", upgradeBlur=" + upgradeBlur
                + ", hqBlur=" + hqBlur + ", hooks=" + hookCount + ")";
        Log.i(TAG, msg);
        try { module.log(Log.INFO, TAG, msg); } catch (Throwable ignored) {}
    }

    /**
     * Hooks VivoBlurRender & BackgroundBlurDrawable directly so EVERY blur surface in OriginOS 7
     * uses native high-resolution blurLevel=12 (0.50x = 5x linear / 25x pixel count vs default 0.10x),
     * full mScale=1.0f, GPU shader path (no 128px NPU buffer), and disables Launcher LayerRecorder downsample.
     */
    private int installBlurQualityRenderHooks() {
        int added = 0;
        try {
            Class<?> vbrCls = Class.forName("android.view.blur.VivoBlurRender");

            Method mVbrScale = findMethod(vbrCls, "setBlurScale", View.class, float.class);
            if (mVbrScale != null) {
                module.hook(mVbrScale)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            if (masterOn && hqBlur) {
                                float s = (Float) chain.getArg(1);
                                if (s > 0f && s < 1.0f) {
                                    return chain.proceed(new Object[]{chain.getArg(0), 1.0f});
                                }
                            }
                            return chain.proceed();
                        });
                added++;
            }

            Method mVbrIter = findMethod(vbrCls, "chooseBlurIteration", View.class, int.class);
            if (mVbrIter != null) {
                module.hook(mVbrIter)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            if (masterOn && hqBlur) {
                                int lvl = (Integer) chain.getArg(1);
                                // Preserve Vibrancy bit 1 (blurLevel=2), LiquidFusion popups, GradientBlur, and Volume sub-controls!
                                if ((lvl & 2) != 0) return chain.proceed();
                                View v = (chain.getArg(0) instanceof View) ? (View) chain.getArg(0) : null;
                                if (v != null && (isPopupFusionRoot(v) || isLauncherPopupMenu(v)
                                        || isGradientBlurView(v) || isFloatingVolumeProgress(v)
                                        || isVolumeSubControl(resolveAreaForView(v), v))) {
                                    return chain.proceed();
                                }
                                if ((lvl & 12) != 12) {
                                    return chain.proceed(new Object[]{chain.getArg(0), lvl | 12});
                                }
                            }
                            return chain.proceed();
                        });
                added++;
            }

            Method mVbrMatNpu = findMethod(vbrCls, "setMaterialUseNpu", View.class, boolean.class);
            if (mVbrMatNpu != null) {
                module.hook(mVbrMatNpu)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            if (masterOn && hqBlur && Boolean.TRUE.equals(chain.getArg(1))) {
                                return chain.proceed(new Object[]{chain.getArg(0), Boolean.FALSE});
                            }
                            return chain.proceed();
                        });
                added++;
            }

            Method mVbrWinNpu = findMethod(vbrCls, "setWindowBlurUseNpu", boolean.class);
            if (mVbrWinNpu != null) {
                module.hook(mVbrWinNpu)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            if (masterOn && hqBlur && Boolean.TRUE.equals(chain.getArg(0))) {
                                return chain.proceed(new Object[]{Boolean.FALSE});
                            }
                            return chain.proceed();
                        });
                added++;
            }

            Method mDownsample = findMethod(vbrCls, "isDownsampleTarget");
            if (mDownsample != null) {
                module.hook(mDownsample)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> (masterOn && hqBlur) ? Boolean.FALSE : chain.proceed());
                added++;
            }

            // Catch-all static RenderNode upload hook: ensures even custom views bypassing BlurMaterial
            // get native blurLevel=12 (0.50x = 25x pixels), mOptimizedKawaseBlurEnabled=true, mScale=1.0f, and mUseNpu=false!
            for (Method m : vbrCls.getDeclaredMethods()) {
                if (!"setBlurGeometryToRenderNode".equals(m.getName())) continue;
                if (m.getParameterCount() != 3) continue;
                Class<?>[] pts = m.getParameterTypes();
                if ("android.graphics.RenderNode".equals(pts[0].getName()) && pts[2] == boolean.class) {
                    m.setAccessible(true);
                    module.hook(m)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                if (masterOn && hqBlur) {
                                    Object geo = chain.getArg(1);
                                    if (geo != null) applyHighResBlurQuality(geo);
                                }
                                return chain.proceed();
                            });
                    added++;
                    break;
                }
            }
        } catch (Throwable t) {
            warnOnce("installBlurQualityRenderHooks", "VivoBlurRender HQ hooks skipped", t);
        }

        // Hook SurfaceFlinger BackgroundBlurDrawable.chooseWindowBlurIteration(int) directly so
        // BiometricPrompt, Uninstall Dialogs, AlertDialogs, Volume, Power Menu & all WindowBlur
        // surfaces use SurfaceFlinger's 0.50x high-res branch ((blurLevel & 0xC) == 0xC)!
        try {
            Class<?> bbdCls = Class.forName("com.android.internal.graphics.drawable.BackgroundBlurDrawable");
            Method mBbdIter = findMethod(bbdCls, "chooseWindowBlurIteration", int.class);
            if (mBbdIter != null) {
                module.hook(mBbdIter)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            if (masterOn && hqBlur) {
                                int lvl = (Integer) chain.getArg(0);
                                if ((lvl & 2) != 0) return chain.proceed();
                                if ((lvl & 12) != 12) {
                                    return chain.proceed(new Object[]{lvl | 12});
                                }
                            }
                            return chain.proceed();
                        });
                added++;
            }
        } catch (Throwable t) {
            warnOnce("bbdBlurIterHook", "BackgroundBlurDrawable.chooseWindowBlurIteration hook skipped", t);
        }
        return added;
    }

    private void applyHighResBlurQuality(Object geo) {
        if (!masterOn || !hqBlur || geo == null) return;
        try {
            GeoFields gf = this.geoFields;
            if (gf == null) {
                ensureGeoFields(geo.getClass());
                gf = this.geoFields;
                if (gf == null) return;
            }
            boolean isVibrancy = gf.vibrancyType != null && gf.vibrancyType.getInt(geo) != 0;
            View curV = currentView.get();
            boolean isLiquidFusion = (gf.hasLiquidFusion != null && gf.hasLiquidFusion.getBoolean(geo))
                    || isLauncherPopupMenu(curV);
            boolean isGradGeo = (gf.useBlurLayersX != null && gf.useBlurLayersX.getBoolean(geo))
                    || (gf.useBlurLayersY != null && gf.useBlurLayersY.getBoolean(geo))
                    || isGradientBlurView(curV);
            if (gf.blurLevel != null) {
                int cur = gf.blurLevel.getInt(geo);
                // NEVER overwrite Vibrancy blurLevel (bit 1 = 2), LiquidFusion, or GradientBlur!
                if (!isVibrancy && !isLiquidFusion && !isGradGeo && (cur & 2) == 0 && (cur & 12) != 12) {
                    gf.blurLevel.setInt(geo, cur | 12);
                }
            }
            if (!isVibrancy && !isLiquidFusion && !isGradGeo && gf.optKawase != null && !gf.optKawase.getBoolean(geo)) {
                gf.optKawase.setBoolean(geo, true);
            }
            if (gf.scale != null) {
                float cur = gf.scale.getFloat(geo);
                if (cur <= 0f || cur < 1.0f) gf.scale.setFloat(geo, 1.0f);
            }
            if (gf.useNpu != null && gf.useNpu.getBoolean(geo)) {
                gf.useNpu.setBoolean(geo, false);
            }
        } catch (Throwable ignored) {}
    }

    private void pushHighResQualityToImpl(Object impl) {
        if (!masterOn || !hqBlur || impl == null) return;
        int gen = configGen.get();
        synchronized (implHqGenCache) {
            Integer prev = implHqGenCache.get(impl);
            if (prev != null && prev == gen) return;
            implHqGenCache.put(impl, gen);
        }
        // Never overwrite Vibrancy blurLevel=2 on floating Volume slider fill/sub-controls
        // or LiquidFusion blurLevel on Launcher2 PopupFusionLayout / shortcut popup menus!
        View v = getViewFromImpl(impl);
        if (v != null && (isFloatingVolumeProgress(v) || isVolumeSubControl(resolveAreaForView(v), v)
                || isPopupFusionRoot(v) || isLauncherPopupMenu(v) || isGradientBlurView(v))) {
            try {
                if (mSetMaterialUseNpu != null) mSetMaterialUseNpu.invoke(impl, false);
            } catch (Throwable ignored) {}
            return;
        }
        blurIterDepth.set(blurIterDepth.get() + 1);
        try {
            if (mSetMaterialUseNpu != null) mSetMaterialUseNpu.invoke(impl, false);
            if (mChooseBlurIter != null) mChooseBlurIter.invoke(impl, 12);
            if (mChooseWinBlurIter != null) mChooseWinBlurIter.invoke(impl, 12);
        } catch (Throwable ignored) {
        } finally {
            blurIterDepth.set(blurIterDepth.get() - 1);
        }
    }

    private void hookMaterialIntEntry(Method m, boolean hasPosArg) {
        module.hook(m)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object impl = chain.getThisObject();
                    View view = getViewFromImpl(impl);
                    if (isIslandBypass(view)) return chain.proceed();
                    boolean outerCall = (forceDepth.get() == 0);
                    int style = (chain.getArg(0) instanceof Integer) ? (Integer) chain.getArg(0) : -99;
                    int ct = (chain.getArg(1) instanceof Integer) ? (Integer) chain.getArg(1) : 0;
                    int pos = (hasPosArg && chain.getArg(2) instanceof Integer) ? (Integer) chain.getArg(2) : 0;

                    Area prev = currentArea.get();
                    View prevView = currentView.get();
                    Area area = resolveAreaForView(view);
                    currentArea.set(area);
                    currentView.set(view);
                    forceDepth.set(forceDepth.get() + 1);
                    try {
                        Object r = chain.proceed();
                        if (outerCall && view != null) {
                            synchronized (viewContentTypes) {
                                viewContentTypes.put(view, ct);
                            }
                            if (isGlassStyle(style) || isUpgradableFrostedStyle(style)) {
                                if (!Boolean.TRUE.equals(replaying.get())) {
                                    clearCustomAndRadiusForView(view);
                                }
                                synchronized (materialViews) {
                                    materialViews.put(view, new int[]{style, ct, pos});
                                }
                                if (isSysuiLike && !view.isAttachedToWindow()) {
                                    watchAttach(view);
                                }
                                boolean dark = isGlassStyle(style) ? isDarkGlassStyle(style, view) : isDarkFrostedStyle(style);
                                boolean gradBlur = isGradientBlurView(view);
                                boolean popupOverlay = isPopupOrTipsOverlay(view);
                                boolean sensitive = isSensitiveDialogOrBiometric(view, area);
                                boolean willGlass = !gradBlur && (isGlassStyle(style)
                                        || (!popupOverlay && shouldUpgradeBlurFor(area)));
                                if (isAreaActive(area)) {
                                    Params p = paramsFor(area);
                                    boolean ccSlider = isCcSliderProgress(view);
                                    boolean ccTrack = !ccSlider && isCcSliderTrack(view);
                                    boolean floatVol = isFloatingVolumeProgress(view);
                                    boolean volSub = isVolumeSubControl(area, view);
                                    boolean launcherPop = isLauncherPopupMenu(view);
                                    if (!floatVol && !volSub) {
                                        if (willGlass && !sensitive && !ccSlider && area != Area.VOLUME) {
                                            pushExtraOptics(impl, area, dark, !isGlassStyle(style), p);
                                        }
                                        if (!ccSlider && !ccTrack && area != Area.VOLUME && !launcherPop) {
                                            pushBackdropLightToImpl(impl, ct, dark, isFullScreenBackdrop(impl, view), p);
                                        }
                                        if (!gradBlur && !launcherPop) {
                                            pushHighResQualityToImpl(impl);
                                        }
                                    }
                                }
                            } else if (style < 0) {
                                if (!Boolean.TRUE.equals(replaying.get())) {
                                    clearTrackedView(view);
                                }
                            }
                        }
                        return r;
                    } finally {
                        forceDepth.set(forceDepth.get() - 1);
                        if (prev == null) currentArea.remove();
                        else currentArea.set(prev);
                        if (prevView == null) currentView.remove();
                        else currentView.set(prevView);
                    }
                });
    }

    private float targetBgScale() {
        if (bgZoomDisable || gBgZoomAmount <= 0.001f) return 1.0f;
        return clamp(1.0f - gBgZoomAmount, 0.85f, 1.0f);
    }

    /** Hook SystemUI backdrop blur, zoom, and upper notification gradient blur. */
    void installSysui(ClassLoader cl) {
        if (cl == null) return;
        hookDynamicBlurBg(cl, "SystemUI",
                "com.vivo.systemui.statusbar.panel.background.VivoDynamicBlurBg",
                "com.vivo.systemui.statusbar.blur.VivoDynamicBlurBg");
        hookShadeDepthZoom(cl);
        installOriginUiBlurHooks(cl);

        try {
            Class<?> htCls = cl.loadClass("com.vivo.blur.VivoHeaderTopBlurViewController");
            final Field fBlurView = findField(htCls, "mBlurView");
            if (fBlurView != null) {
                for (Constructor<?> ctor : htCls.getDeclaredConstructors()) {
                    ctor.setAccessible(true);
                    module.hook(ctor)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object r = chain.proceed();
                                Object v = fBlurView.get(chain.getThisObject());
                                if (v instanceof View) GRADIENT_BLUR_VIEWS.put((View) v, Boolean.TRUE);
                                return r;
                            });
                }
                for (Method m : htCls.getDeclaredMethods()) {
                    if (m.isSynthetic() || m.isBridge() || Modifier.isAbstract(m.getModifiers())) continue;
                    String mn = m.getName();
                    if (!"invalidateBlur".equals(mn) && !mn.startsWith("init") && !mn.startsWith("set")) continue;
                    m.setAccessible(true);
                    module.hook(m)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object bv = fBlurView.get(chain.getThisObject());
                                if (bv instanceof View) GRADIENT_BLUR_VIEWS.put((View) bv, Boolean.TRUE);
                                Object r = chain.proceed();
                                Object bv2 = fBlurView.get(chain.getThisObject());
                                if (bv2 instanceof View) GRADIENT_BLUR_VIEWS.put((View) bv2, Boolean.TRUE);
                                return r;
                            });
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "VivoHeaderTopBlurViewController hook skipped: " + t.getMessage());
        }

        try {
            Class<?> nbcCls = cl.loadClass("com.vivo.blur.VivoNotificationBlurController");
            final Field fHolder = findField(nbcCls, "mPanelViewHolder");
            for (String mName : new String[]{"supportNormalMaterialBlur", "supportBlurBackground"}) {
                Method m = findMethod(nbcCls, mName);
                if (m == null) continue;
                m.setAccessible(true);
                module.hook(m)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object r = chain.proceed();
                            if (Boolean.FALSE.equals(r) && masterOn && isAreaActive(Area.SHADE)) {
                                if (fHolder == null) return true;
                                Object holder = fHolder.get(chain.getThisObject());
                                if (holder instanceof View && ((View) holder).getWindowVisibility() == View.VISIBLE) {
                                    return true;
                                }
                            }
                            return r;
                        });
            }
        } catch (Throwable t) {
            Log.w(TAG, "VivoNotificationBlurController hook skipped: " + t.getMessage());
        }

        try {
            Class<?> sysOacCls = cl.loadClass("com.vivo.systemui.animation.OriginOSAnimationController");
            Method mLvl = findMethod(sysOacCls, "getGlassMaterialLevel");
            if (mLvl != null) {
                mLvl.setAccessible(true);
                module.hook(mLvl)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object r = chain.proceed();
                            if (inVolumeHook.get() > 0 && masterOn && isAreaActive(Area.VOLUME)) {
                                // Verified in VivoVolumeDialogImpl: 0 = full native Liquid Glass (style 421), 1 = medium (422/424), 2 = legacy non-glass fallback!
                                return 0;
                            }
                            return r;
                        });
            }
        } catch (Throwable ignored) {}
    }

    private boolean shouldEnableOriginBlur() {
        return masterOn && (isSysuiLike
                ? (isAreaActive(Area.SHADE) || isAreaActive(Area.CC) || isAreaActive(Area.VOLUME) || isAreaActive(Area.LOCKSCREEN))
                : isAreaActive(defaultArea));
    }

    /** Hook OriginUI global theme & blur gates so OriginOS apps & SystemUI keep progressive blur under .itz themes. */
    void installOriginUiBlurHooks(ClassLoader cl) {
        if (cl == null) return;
        synchronized (originUiHookedLoaders) {
            if (!originUiHookedLoaders.add(cl)) return;
        }
        int hits = 0;

        boolean foundUnobfTheme = false;
        try {
            Class<?> gtCls = cl.loadClass("com.originui.core.utils.VGlobalThemeUtils");
            foundUnobfTheme = true;
            for (String mn : new String[]{"isApplyGlobalTheme", "isApplyGlobalThemeDirect", "getApplyGlobalTheme"}) {
                Method m = findMethod(gtCls, mn, Context.class);
                if (m == null) continue;
                m.setAccessible(true);
                module.hook(m)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> shouldEnableOriginBlur() ? Boolean.FALSE : chain.proceed());
                hits++;
            }
        } catch (Throwable ignored) {}

        if (!foundUnobfTheme) {
            try {
                Class<?> pCls = cl.loadClass("com.originui.core.utils.p");
                boolean hasStaticMethod = false;
                boolean hasStaticWeakRef = false;
                for (Field f : pCls.getDeclaredFields()) {
                    if (!Modifier.isStatic(f.getModifiers())) continue;
                    if (f.getType() == Method.class) hasStaticMethod = true;
                    if (f.getType() == WeakReference.class) hasStaticWeakRef = true;
                }
                if (hasStaticMethod && hasStaticWeakRef) {
                    for (String mn : new String[]{"b", "g"}) {
                        Method m = findMethod(pCls, mn, Context.class);
                        if (m == null || m.getReturnType() != boolean.class) continue;
                        m.setAccessible(true);
                        module.hook(m)
                                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                                .intercept(chain -> shouldEnableOriginBlur() ? Boolean.FALSE : chain.proceed());
                        hits++;
                    }
                }
            } catch (Throwable ignored) {}
        }

        for (String clsName : new String[]{"com.originui.core.utils.VBlurUtils", "com.originui.core.utils.h"}) {
            try {
                Class<?> vbCls = cl.loadClass(clsName);
                if (clsName.endsWith("VBlurUtils")) {
                    for (Method m : new Method[]{
                            findMethod(vbCls, "getGlobalBlurEnabled"),
                            findMethod(vbCls, "getGlobalBlurEnabled", Context.class)
                    }) {
                        if (m == null) continue;
                        m.setAccessible(true);
                        module.hook(m)
                                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                                .intercept(chain -> shouldEnableOriginBlur() ? Boolean.TRUE : chain.proceed());
                        hits++;
                    }
                }
                for (Method m : vbCls.getDeclaredMethods()) {
                    if (!Modifier.isStatic(m.getModifiers()) || m.getParameterCount() != 12) continue;
                    Class<?>[] pts = m.getParameterTypes();
                    if (pts[0] == Context.class && pts[1] == View.class && pts[2] == int.class
                            && pts[4] == boolean.class && pts[5] == boolean.class
                            && pts[6] == boolean.class && pts[7] == boolean.class
                            && pts[8] == int.class && pts[9] == int.class && pts[10] == int.class) {
                        m.setAccessible(true);
                        module.hook(m)
                                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                                .intercept(chain -> {
                                    if (!shouldEnableOriginBlur()) return chain.proceed();
                                    Object[] args = new Object[12];
                                    for (int i = 0; i < 12; i++) args[i] = chain.getArg(i);
                                    args[5] = Boolean.TRUE;
                                    args[6] = Boolean.FALSE;
                                    if (args[1] instanceof View && isGradientBlurView((View) args[1])) {
                                        args[7] = Boolean.FALSE;
                                    }
                                    return chain.proceed(args);
                                });
                        hits++;
                    }
                }
            } catch (Throwable ignored) {}
        }

        try {
            Class<?> vblCls = cl.loadClass("com.originui.core.blur.VBlurLinearLayout");
            final Field fGlobalTheme = findField(vblCls, "mIsGlobalTheme");
            for (Constructor<?> ctor : vblCls.getDeclaredConstructors()) {
                ctor.setAccessible(true);
                module.hook(ctor)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object r = chain.proceed();
                            Object self = chain.getThisObject();
                            if (self instanceof View) GRADIENT_BLUR_VIEWS.put((View) self, Boolean.TRUE);
                            if (fGlobalTheme != null && self != null && shouldEnableOriginBlur()) {
                                try { fGlobalTheme.setBoolean(self, false); } catch (Throwable ignored) {}
                            }
                            return r;
                        });
                hits++;
            }
        } catch (Throwable ignored) {}

        if (hits > 0) {
            Log.i(TAG, "OriginUI blur hooks (" + hits + ") installed in " + processName);
        }
    }

    private void styleLauncherPopupDividersOnly(View root, boolean dark) {
        if (root == null) return;
        try {
            // Soften harsh opaque divider hairlines inside popup menus without touching PopupFusionLayout or text colors
            int h = root.getHeight();
            int lpH = root.getLayoutParams() != null ? root.getLayoutParams().height : -99;
            if (!(root instanceof TextView) && !(root instanceof ImageView) && !(root instanceof ViewGroup)
                    && ((h > 0 && h <= 6) || (lpH > 0 && lpH <= 6))) {
                root.setBackgroundColor(dark ? 0x22FFFFFF : 0x16000000);
                return;
            }
            if (root instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) root;
                for (int i = 0; i < vg.getChildCount(); i++) {
                    styleLauncherPopupDividersOnly(vg.getChildAt(i), dark);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void unclipOpenFolderContainer(View v) {
        if (!(v instanceof ViewGroup)) return;
        ViewGroup vg = (ViewGroup) v;
        vg.setClipChildren(false);
        vg.setClipToPadding(false);
        Object p = vg.getParent();
        if (p instanceof ViewGroup && p.getClass().getName().toLowerCase(Locale.US).contains("folder")) {
            ((ViewGroup) p).setClipChildren(false);
            ((ViewGroup) p).setClipToPadding(false);
        }
    }

    /** Hook Launcher2 open folder & long-press shortcut popups ONLY (never closed FolderIcon or dock). */
    void installLauncher(ClassLoader cl) {
        if (cl == null) return;
        synchronized (launcherHookedLoaders) {
            if (!launcherHookedLoaders.add(cl)) return;
        }
        installOriginUiBlurHooks(cl);
        int hits = 0;

        try {
            Class<?> lemCls = cl.loadClass("com.bbk.launcher2.environment.LauncherEnvironmentManagerMain");
            // j9() = whole-theme (.itz) gate; T() = non-workspace/open-folder gate inside g2() & ArrowPopup.v0().
            // Returning FALSE strictly inside inLauncherPopupScope lets PopupFusionLayout use native Liquid Glass
            // both on Home Screen and inside Open Folders (where PopupFusionLayout.Y0() switches to contentType=1)!
            for (String mn : new String[]{"j9", "T"}) {
                Method m = findMethod(lemCls, mn);
                if (m != null && m.getReturnType() == boolean.class) {
                    m.setAccessible(true);
                    module.hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> (inLauncherPopupScope.get() > 0 && masterOn && isAreaActive(Area.LAUNCHER))
                                    ? Boolean.FALSE : chain.proceed());
                    hits++;
                }
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> mjCls = cl.loadClass("m4.j");
            for (String mn : new String[]{"s", "t"}) {
                Method m = findMethod(mjCls, mn);
                if (m == null || m.getReturnType() != boolean.class) continue;
                m.setAccessible(true);
                module.hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> (inLauncherPopupScope.get() > 0 && masterOn && isAreaActive(Area.LAUNCHER))
                                ? Boolean.TRUE : chain.proceed());
                hits++;
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> cdCls = cl.loadClass("c9.d");
            Method ms = findMethod(cdCls, "s");
            if (ms != null && ms.getReturnType() == boolean.class) {
                ms.setAccessible(true);
                module.hook(ms).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> (inLauncherPopupScope.get() > 0 && masterOn && isAreaActive(Area.LAUNCHER))
                                ? Boolean.TRUE : chain.proceed());
                hits++;
            }
            Method mo = findMethod(cdCls, "o");
            if (mo != null && mo.getReturnType() == int.class) {
                mo.setAccessible(true);
                module.hook(mo).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object r = chain.proceed();
                            if (inLauncherPopupScope.get() > 0 && masterOn && isAreaActive(Area.LAUNCHER)) {
                                // Verified in Launcher2 c9.d: o()==0 is full native Liquid Glass, o()==1 is medium, o()==2 is non-glass fallback!
                                return 0;
                            }
                            return r;
                        });
                hits++;
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> apCls = cl.loadClass("com.bbk.launcher2.launcherBasic.popup.ArrowPopup");
            for (Method m : new Method[]{
                    findLauncherMethod(apCls, "v0", Rect.class),
                    findLauncherMethod(apCls, "q0"),
                    findLauncherMethod(apCls, "p1", boolean.class, float.class)
            }) {
                if (m == null) continue;
                final boolean styleDividers = "v0".equals(m.getName());
                m.setAccessible(true);
                module.hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            inLauncherPopupScope.set(inLauncherPopupScope.get() + 1);
                            try {
                                Object r = chain.proceed();
                                if (styleDividers && masterOn && isAreaActive(Area.LAUNCHER) && chain.getThisObject() instanceof View) {
                                    View rootV = (View) chain.getThisObject();
                                    styleLauncherPopupDividersOnly(rootV, isDarkMode(rootV));
                                }
                                return r;
                            } finally { inLauncherPopupScope.set(inLauncherPopupScope.get() - 1); }
                        });
                hits++;
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> pflCls = cl.loadClass("com.bbk.launcher2.launcherBasic.popup.PopupFusionLayout");
            Method mX0 = findLauncherMethod(pflCls, "x0");
            if (mX0 != null) {
                mX0.setAccessible(true);
                module.hook(mX0).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            inLauncherPopupScope.set(inLauncherPopupScope.get() + 1);
                            try {
                                return chain.proceed();
                            } finally { inLauncherPopupScope.set(inLauncherPopupScope.get() - 1); }
                        });
                hits++;
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> fvCls = cl.loadClass("com.bbk.launcher2.launcherBasic.shortcut.PopupContainerFunctionView");
            for (Method m : new Method[]{
                    findLauncherMethod(fvCls, "a"),
                    findLauncherMethod(fvCls, "onFinishInflate"),
                    findLauncherMethod(fvCls, "onAttachedToWindow")
            }) {
                if (m == null) continue;
                m.setAccessible(true);
                module.hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            inLauncherPopupScope.set(inLauncherPopupScope.get() + 1);
                            try {
                                Object r = chain.proceed();
                                if (masterOn && isAreaActive(Area.LAUNCHER) && chain.getThisObject() instanceof View) {
                                    View v = (View) chain.getThisObject();
                                    styleLauncherPopupDividersOnly(v, isDarkMode(v));
                                }
                                return r;
                            } finally { inLauncherPopupScope.set(inLauncherPopupScope.get() - 1); }
                        });
                hits++;
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> cdsCls = cl.loadClass("com.bbk.launcher2.launcherBasic.shortcut.CustomDeepShortcutView");
            for (Method m : cdsCls.getDeclaredMethods()) {
                if (m.isSynthetic() || m.isBridge()) continue;
                String mn = m.getName();
                if (!("o".equals(mn) && m.getParameterCount() == 0)
                        && !("p".equals(mn) && m.getParameterCount() == 0)
                        && !("onAttachedToWindow".equals(mn) && m.getParameterCount() == 0)
                        && !("r".equals(mn) && m.getParameterCount() == 4)
                        && !("l".equals(mn) && m.getParameterCount() >= 5)) {
                    continue;
                }
                m.setAccessible(true);
                module.hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            inLauncherPopupScope.set(inLauncherPopupScope.get() + 1);
                            try {
                                Object r = chain.proceed();
                                if (masterOn && isAreaActive(Area.LAUNCHER) && chain.getThisObject() instanceof View) {
                                    View v = (View) chain.getThisObject();
                                    styleLauncherPopupDividersOnly(v, isDarkMode(v));
                                }
                                return r;
                            } finally { inLauncherPopupScope.set(inLauncherPopupScope.get() - 1); }
                        });
                hits++;
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> ofcCls = cl.loadClass("com.bbk.launcher2.folder.OriginFolderCellLayout");
            Method mLay = findLauncherMethod(ofcCls, "onLayout", boolean.class, int.class, int.class, int.class, int.class);
            if (mLay != null) {
                mLay.setAccessible(true);
                module.hook(mLay).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object r = chain.proceed();
                            if (masterOn && isAreaActive(Area.LAUNCHER) && chain.getThisObject() instanceof View) {
                                unclipOpenFolderContainer((View) chain.getThisObject());
                            }
                            return r;
                        });
                hits++;
            }
        } catch (Throwable ignored) {}

        for (String fc : new String[]{
                "com.bbk.launcher2.folder.OriginFolderMain",
                "com.bbk.launcher2.folder.FolderMain"
        }) {
            try {
                Class<?> fmCls = cl.loadClass(fc);
                for (Method m : new Method[]{findLauncherMethod(fmCls, "onFinishInflate"), findLauncherMethod(fmCls, "onAttachedToWindow")}) {
                    if (m == null) continue;
                    m.setAccessible(true);
                    module.hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                inLauncherPopupScope.set(inLauncherPopupScope.get() + 1);
                                try {
                                    Object r = chain.proceed();
                                    if (masterOn && isAreaActive(Area.LAUNCHER) && chain.getThisObject() instanceof View) {
                                        View v = (View) chain.getThisObject();
                                        unclipOpenFolderContainer(v);
                                        if (v instanceof ViewGroup) {
                                            ViewGroup vg = (ViewGroup) v;
                                            for (int i = 0; i < vg.getChildCount(); i++) {
                                                unclipOpenFolderContainer(vg.getChildAt(i));
                                            }
                                        }
                                    }
                                    return r;
                                } finally { inLauncherPopupScope.set(inLauncherPopupScope.get() - 1); }
                            });
                    hits++;
                }
            } catch (Throwable ignored) {}
        }

        try {
            Class<?> dbvCls = cl.loadClass("com.bbk.launcher2.ui.blur.NewVivoDynamicBlurView");
            final Field fScrim = findField(dbvCls, "b");
            Method mRad = findMethod(dbvCls, "setVivoBlurRadius", float.class);
            if (mRad != null) {
                mRad.setAccessible(true);
                module.hook(mRad).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            inLauncherPopupScope.set(inLauncherPopupScope.get() + 1);
                            try {
                                Object r = chain.proceed();
                                if (masterOn && isAreaActive(Area.LAUNCHER) && chain.getThisObject() instanceof View) {
                                    View v = (View) chain.getThisObject();
                                    if (fScrim != null && fScrim.get(v) instanceof ColorDrawable) {
                                        ColorDrawable cd = (ColorDrawable) fScrim.get(v);
                                        int cap = isDarkMode(v) ? 88 : 40;
                                        if (cd.getAlpha() > cap) {
                                            cd.setAlpha(cap);
                                            v.invalidate();
                                        }
                                    }
                                }
                                return r;
                            } finally { inLauncherPopupScope.set(inLauncherPopupScope.get() - 1); }
                        });
                hits++;
            }
        } catch (Throwable ignored) {}

        Log.i(TAG, "Launcher2 open-folder & popup hooks (" + hits + ") installed");
    }

    private boolean hookDynamicBlurBg(ClassLoader cl, String label, String... candidates) {
        try {
            Class<?> bgCls = null;
            for (String candidate : candidates) {
                try {
                    bgCls = cl.loadClass(candidate);
                    break;
                } catch (ClassNotFoundException ignored) {}
            }
            if (bgCls == null) {
                Log.w(TAG, "VivoDynamicBlurBg class not found in " + label);
                return false;
            }
            synchronized (hookedBgClasses) {
                if (hookedBgClasses.containsKey(bgCls)) return true;
                hookedBgClasses.put(bgCls, Boolean.TRUE);
            }

            final Field fBlurScale = findField(bgCls, "mBlurScale");
            final Field fLastAlpha = findField(bgCls, "mLastAlpha");

            final Method mBlur = findMethod(bgCls, "setBlurRadius", float.class);
            if (mBlur != null && !mBlur.isSynthetic() && !mBlur.isBridge()) {
                module.hook(mBlur)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            if (Boolean.TRUE.equals(bgSelf.get())) return chain.proceed();
                            Object inst = chain.getThisObject();
                            float raw = (Float) chain.getArg(0);
                            if (inst != null) {
                                synchronized (bgBlurInstances) {
                                    BgBlurState st = bgBlurInstances.get(inst);
                                    if (st == null) bgBlurInstances.put(inst, new BgBlurState(mBlur, raw));
                                    else st.rawBlur = raw;
                                }
                            }
                            if (!masterOn || raw <= 0f) return chain.proceed();
                            float scaled = Math.max(raw * BG_BLUR_MIN, raw * gBgBlur);
                            if (Math.abs(scaled - raw) < 1e-4f) return chain.proceed();
                            bgBlurHookDepth.set(bgBlurHookDepth.get() + 1);
                            try {
                                return chain.proceed(new Object[]{scaled});
                            } finally {
                                bgBlurHookDepth.set(bgBlurHookDepth.get() - 1);
                            }
                        });
            }

            final Method mScale = findMethod(bgCls, "setMaterialScale", float.class);
            if (mScale != null && !mScale.isSynthetic() && !mScale.isBridge()) {
                module.hook(mScale)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            if (Boolean.TRUE.equals(bgScaleSelf.get())) return chain.proceed();
                            Object inst = chain.getThisObject();
                            float rawScale = (Float) chain.getArg(0);
                            float stockMin = 0.92f;
                            if (inst != null && fBlurScale != null) {
                                try {
                                    float ms = fBlurScale.getFloat(inst);
                                    if (ms > 0.10f && ms < 0.999f) stockMin = ms;
                                } catch (Throwable ignored) {}
                            }
                            float denom = Math.max(0.001f, 1.0f - stockMin);
                            float progress = clamp((1.0f - rawScale) / denom, 0.0f, 1.0f);
                            if (inst != null) {
                                synchronized (bgScaleInstances) {
                                    BgScaleState st = bgScaleInstances.get(inst);
                                    if (st == null) {
                                        bgScaleInstances.put(inst, new BgScaleState(mScale, fLastAlpha, progress));
                                    } else {
                                        st.lastProgress = progress;
                                    }
                                }
                            }
                            float targetScale = targetBgScale();
                            float outScale = clamp(1.0f + (targetScale - 1.0f) * progress, 0.85f, 1.0f);
                            if (Math.abs(outScale - rawScale) < 1e-4f) return chain.proceed();
                            return chain.proceed(new Object[]{outScale});
                        });
            }

            String msg = "SystemGlass VivoDynamicBlurBg hooked in " + label
                    + " (blur=" + (mBlur != null) + ", zoom=" + (mScale != null)
                    + ", disableZoom=" + bgZoomDisable + ", zoomAmt=" + gBgZoomAmount + ")";
            Log.i(TAG, msg);
            try { module.log(Log.INFO, TAG, msg); } catch (Throwable ignored) {}
            return mBlur != null || mScale != null;
        } catch (Throwable t) {
            Log.w(TAG, "VivoDynamicBlurBg hook skipped in " + label + ": " + t.getMessage());
            return false;
        }
    }

    /** Hook AOSP NotificationShadeDepthController wallpaper zoom-out so home wallpaper stays aligned too. */
    private void hookShadeDepthZoom(ClassLoader cl) {
        try {
            Class<?> dcCls = cl.loadClass("com.android.systemui.statusbar.NotificationShadeDepthController");
            Method mCompute = findMethod(dcCls, "computeBlurAndZoomOut");
            if (mCompute == null || mCompute.isSynthetic() || mCompute.isBridge()) return;
            module.hook(mCompute)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object r = chain.proceed();
                        if (r == null) return null;
                        if (!bgZoomDisable && Math.abs(gBgZoomAmount - 0.08f) < 0.004f) {
                            return r;
                        }
                        try {
                            Class<?> pairCls = r.getClass();
                            if (pairCls != cachedPairCls) {
                                fPairFirst = findField(pairCls, "first");
                                fPairSecond = findField(pairCls, "second");
                                cPairCtor = pairCls.getConstructor(Object.class, Object.class);
                                cachedPairCls = pairCls;
                            }
                            Field fFirst = fPairFirst;
                            Field fSecond = fPairSecond;
                            java.lang.reflect.Constructor<?> ctor = cPairCtor;
                            if (fFirst == null || fSecond == null || ctor == null) return r;
                            Object first = fFirst.get(r);
                            Object second = fSecond.get(r);
                            if (!(second instanceof Number)) return r;
                            float rawZoom = ((Number) second).floatValue();
                            if (rawZoom <= 0f) return r;
                            float newZoom = (bgZoomDisable || gBgZoomAmount <= 0.001f)
                                    ? 0f
                                    : clamp(rawZoom * (gBgZoomAmount / 0.08f), 0f, 1.0f);
                            return ctor.newInstance(first, Float.valueOf(newZoom));
                        } catch (Throwable ignored) {
                            return r;
                        }
                    });
            String msg = "SystemGlass NotificationShadeDepthController zoom hook installed";
            Log.i(TAG, msg);
            try { module.log(Log.INFO, TAG, msg); } catch (Throwable ignored) {}
        } catch (Throwable t) {
            Log.w(TAG, "NotificationShadeDepthController zoom hook skipped: " + t.getMessage());
        }
    }

    /**
     * Hook SystemUIPlugin's VivoDynamicBlurBg (Notification Center / Control Center backdrop blur & zoom)
     * and floating hardware-button Volume slider progress bar (VivoVolumeSeekbarProgress).
     */
    boolean installSysuiPlugin(ClassLoader cl) {
        if (cl == null) return false;
        boolean bgOk = hookDynamicBlurBg(cl, "SystemUIPlugin",
                "com.vivo.systemuiplugin.systemui.statusbar.panel.background.VivoDynamicBlurBg",
                "com.vivo.systemuiplugin.systemui.statusbar.blur.VivoDynamicBlurBg");
        installOriginUiBlurHooks(cl);
        try {
            Class<?> beaCls = cl.loadClass("com.vivo.systemuiplugin.systemui.qs.utils.effect.BlurEffectApplier");
            Method mGrad = findMethod(beaCls, "applyGradientBlur", View.class);
            if (mGrad != null) {
                mGrad.setAccessible(true);
                module.hook(mGrad)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            if (chain.getArg(0) instanceof View) {
                                GRADIENT_BLUR_VIEWS.put((View) chain.getArg(0), Boolean.TRUE);
                            }
                            return chain.proceed();
                        });
            }
        } catch (Throwable ignored) {}
        if (!qsColorHookInstalled) {
            try {
                Class<?> qsUtilsCls = cl.loadClass("com.vivo.systemuiplugin.systemui.qs.utils.QsUtils");
                Method mColorBlur = findMethod(qsUtilsCls, "colorSupportBlur", int.class, android.content.Context.class);
                if (mColorBlur != null) {
                    module.hook(mColorBlur)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                if (masterOn && isAreaActive(Area.CC)) {
                                    return true;
                                }
                                return chain.proceed();
                            });
                    qsColorHookInstalled = true;
                    Log.i(TAG, "SystemGlass QsUtils.colorSupportBlur hooked in SystemUIPlugin");
                }
            } catch (Throwable t) {
                Log.w(TAG, "QsUtils.colorSupportBlur hook skipped: " + t.getMessage());
            }
        }
        if (volHookInstalled) return bgOk || qsColorHookInstalled || true;
        try {
            // Keep Volume bar 100% default stock OriginOS (native liquid blur, native vibrancy filler bar,
            // native expanded grooves, native ringer button & icons — NO custom drawables, strokes, or paint overrides)
            // while bypassing .itz whole-theme suppression so native liquid blur always works like normal!
            hookVolumeThemeAndPanel(cl);
            volHookInstalled = true;
            String msg = "SystemGlass default native Volume Liquid Blur hooks installed";
            Log.i(TAG, msg);
            try { module.log(Log.INFO, TAG, msg); } catch (Throwable ignored) {}
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "Volume native Liquid Blur hooks skipped: " + t.getMessage());
            return bgOk;
        }
    }

    private void hookVolumeThemeAndPanel(ClassLoader cl) {
        try {
            Class<?> fcCls = cl.loadClass("com.vivo.systemuiplugin.systemui.statusbar.utils.FunctionConfig");
            Method mWhole = findMethod(fcCls, "isWholeThemeStyle", Context.class);
            if (mWhole != null) {
                mWhole.setAccessible(true);
                module.hook(mWhole)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> (inVolumeHook.get() > 0 && masterOn && isAreaActive(Area.VOLUME))
                                ? Boolean.FALSE : chain.proceed());
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> oacCls = cl.loadClass("com.vivo.systemuiplugin.systemui.animation.OriginOSAnimationController");
            Method mLvl = findMethod(oacCls, "getGlassMaterialLevel");
            if (mLvl != null) {
                mLvl.setAccessible(true);
                module.hook(mLvl)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object r = chain.proceed();
                            if (inVolumeHook.get() > 0 && masterOn && isAreaActive(Area.VOLUME)) {
                                // Verified in VivoVolumeDialogImpl: 0 = full native Liquid Glass, 1 = medium, 2 = non-glass fallback
                                return 0;
                            }
                            return r;
                        });
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> vuCls = cl.loadClass("com.vivo.systemuiplugin.systemui.volume.VivoVolumeUtils");
            final Field fNewWhole = findField(vuCls, "mIsNewWholeTheme");
            for (Constructor<?> ctor : vuCls.getDeclaredConstructors()) {
                ctor.setAccessible(true);
                module.hook(ctor)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            inVolumeHook.set(inVolumeHook.get() + 1);
                            try {
                                Object r = chain.proceed();
                                if (masterOn && isAreaActive(Area.VOLUME) && fNewWhole != null) {
                                    fNewWhole.setBoolean(chain.getThisObject(), false);
                                }
                                return r;
                            } finally { inVolumeHook.set(inVolumeHook.get() - 1); }
                        });
            }
            Method mSetWhole = findMethod(vuCls, "setNewWholeThemeAndColor");
            if (mSetWhole != null) {
                mSetWhole.setAccessible(true);
                module.hook(mSetWhole)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            inVolumeHook.set(inVolumeHook.get() + 1);
                            try {
                                Object r = chain.proceed();
                                if (masterOn && isAreaActive(Area.VOLUME) && fNewWhole != null) {
                                    fNewWhole.setBoolean(chain.getThisObject(), false);
                                }
                                return r;
                            } finally { inVolumeHook.set(inVolumeHook.get() - 1); }
                        });
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> ctrlCls = cl.loadClass("com.vivo.systemuiplugin.systemui.volume.VivoVolumeDialogController");
            for (String mn : new String[]{
                    "isEnableForGlassOrBlur", "isEnableForGlassOrBlurForRow",
                    "isEnableForGlassOrBlurAndIsNotWholeThemeStyle", "isSupportGlassOrBlur"
            }) {
                Method m = findMethod(ctrlCls, mn);
                if (m == null) continue;
                m.setAccessible(true);
                module.hook(m)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> (masterOn && isAreaActive(Area.VOLUME)) ? Boolean.TRUE : chain.proceed());
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> dlgCls = cl.loadClass("com.vivo.systemuiplugin.systemui.volume.VivoVolumeDialogImpl");
            mVolResetAllView = findVolumeMethod(dlgCls, "resetAllView");
            for (Constructor<?> ctor : dlgCls.getDeclaredConstructors()) {
                ctor.setAccessible(true);
                module.hook(ctor)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            inVolumeHook.set(inVolumeHook.get() + 1);
                            try {
                                Object r = chain.proceed();
                                if (chain.getThisObject() != null) synchronized (volDialogImpls) { volDialogImpls.put(chain.getThisObject(), Boolean.TRUE); }
                                return r;
                            } finally { inVolumeHook.set(inVolumeHook.get() - 1); }
                        });
            }
            for (Method m : dlgCls.getDeclaredMethods()) {
                if (m.isSynthetic() || m.isBridge() || Modifier.isAbstract(m.getModifiers()) || Modifier.isNative(m.getModifiers())) continue;
                String mn = m.getName();
                if (!"resetAllView".equals(mn) && !mn.contains("Ringer") && !mn.contains("ringer")
                        && !"initDialog".equals(mn) && !"showH".equals(mn) && !"getHeadTextColor".equals(mn)) {
                    continue;
                }
                m.setAccessible(true);
                module.hook(m)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object self = chain.getThisObject();
                            if (self != null) synchronized (volDialogImpls) { volDialogImpls.put(self, Boolean.TRUE); }
                            inVolumeHook.set(inVolumeHook.get() + 1);
                            try {
                                return chain.proceed();
                            } finally { inVolumeHook.set(inVolumeHook.get() - 1); }
                        });
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> expCls = cl.loadClass("com.vivo.systemuiplugin.systemui.volume.VivoVolumeDialogImpl$ExpandableDialog");
            for (Method m : new Method[]{
                    findVolumeMethod(expCls, "changeVolumeBackground"),
                    findVolumeMethod(expCls, "setDialogRowsViewTextColor"),
                    findVolumeMethod(expCls, "initDialog")
            }) {
                if (m == null) continue;
                m.setAccessible(true);
                module.hook(m)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            inVolumeHook.set(inVolumeHook.get() + 1);
                            try {
                                return chain.proceed();
                            } finally { inVolumeHook.set(inVolumeHook.get() - 1); }
                        });
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> sfCls = cl.loadClass("com.vivo.systemuiplugin.systemui.volume.VivoVolumeScaleFrameForNew");
            for (Method m : sfCls.getDeclaredMethods()) {
                if (m.isSynthetic() || m.isBridge() || Modifier.isAbstract(m.getModifiers()) || Modifier.isNative(m.getModifiers())) continue;
                String mn = m.getName();
                if (!"resetView".equals(mn) && !"onFinishInflate".equals(mn) && !"onAttachedToWindow".equals(mn)
                        && !mn.startsWith("update") && !mn.startsWith("setRinger") && !mn.startsWith("init")) {
                    continue;
                }
                m.setAccessible(true);
                module.hook(m)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            inVolumeHook.set(inVolumeHook.get() + 1);
                            try {
                                return chain.proceed();
                            } finally { inVolumeHook.set(inVolumeHook.get() - 1); }
                        });
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> sbBgCls = cl.loadClass("com.vivo.systemuiplugin.systemui.volume.VivoVolumeSeekbarBackground");
            if (fVolIsBriefSeekbar == null) fVolIsBriefSeekbar = findField(sbBgCls, "mIsBriefSeekbar");
            for (Method m : new Method[]{
                    findVolumeMethod(sbBgCls, "resetView"),
                    findVolumeMethod(sbBgCls, "onFinishInflate"),
                    findVolumeMethod(sbBgCls, "onAttachedToWindow")
            }) {
                if (m == null) continue;
                m.setAccessible(true);
                module.hook(m)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            inVolumeHook.set(inVolumeHook.get() + 1);
                            try {
                                return chain.proceed();
                            } finally { inVolumeHook.set(inVolumeHook.get() - 1); }
                        });
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> progCls = cl.loadClass("com.vivo.systemuiplugin.systemui.volume.VivoVolumeSeekbarProgress");
            for (Method m : new Method[]{
                    findVolumeMethod(progCls, "resetView"),
                    findVolumeMethod(progCls, "onFinishInflate"),
                    findVolumeMethod(progCls, "onAttachedToWindow")
            }) {
                if (m == null) continue;
                m.setAccessible(true);
                module.hook(m)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            inVolumeHook.set(inVolumeHook.get() + 1);
                            try {
                                return chain.proceed();
                            } finally { inVolumeHook.set(inVolumeHook.get() - 1); }
                        });
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> sbCls = cl.loadClass("com.vivo.systemuiplugin.systemui.volume.VivoVolumeSeekbar");
            for (Method m : new Method[]{
                    findVolumeMethod(sbCls, "resetView"),
                    findVolumeMethod(sbCls, "setVibrancyEffectForIcon")
            }) {
                if (m == null) continue;
                m.setAccessible(true);
                module.hook(m)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            inVolumeHook.set(inVolumeHook.get() + 1);
                            try {
                                return chain.proceed();
                            } finally { inVolumeHook.set(inVolumeHook.get() - 1); }
                        });
            }
        } catch (Throwable ignored) {}
    }

    private void hookCustomMaterial(Method method, int argCount, boolean trackForReplay) {
        final boolean has3Masks = argCount >= 13;
        module.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    if (custDepth.get() > 0) return chain.proceed();
                    Object impl = chain.getThisObject();
                    View view = getViewFromImpl(impl);
                    if (isIslandBypass(view)) return chain.proceed();
                    Object[] raw = new Object[argCount];
                    for (int i = 0; i < argCount; i++) raw[i] = chain.getArg(i);
                    if (trackForReplay && view != null) {
                        if (argCount == 14) {
                            synchronized (custom14Views) { custom14Views.put(view, raw); }
                        } else if (argCount == 13) {
                            synchronized (custom13Views) { custom13Views.put(view, raw); }
                        } else {
                            synchronized (custom10Views) { custom10Views.put(view, raw); }
                        }
                        if (isSysuiLike && !view.isAttachedToWindow()) watchAttach(view);
                    }
                    Area area = resolveAreaForView(view);
                    if (!isAreaActive(area)) {
                        Object r = chain.proceed();
                        maybeClearUpgradedCustomGlass(impl, view);
                        return r;
                    }
                    Params p = paramsFor(area);
                    boolean ccSlider = isCcSliderProgress(view);
                    boolean ccSliderTrack = !ccSlider && isCcSliderTrack(view);
                    boolean floatVol = isFloatingVolumeProgress(view);
                    boolean volSub = isVolumeSubControl(area, view);
                    // Keep Volume filler bar (VivoVolumeSeekbarProgress) & expanded grooves/icons 100% default stock OriginOS!
                    if (floatVol || volSub) {
                        return chain.proceed();
                    }
                    boolean gradBlur = isGradientBlurView(view);
                    boolean fullBg = isFullScreenBackdrop(impl, view);
                    boolean shadeBg = isNotificationShadeBackdrop(impl, view, area);
                    boolean launcherFolderBg = fullBg && area == Area.LAUNCHER && isLauncherFolderBackdrop(view);
                    boolean sensitive = !fullBg && isSensitiveDialogOrBiometric(view, area);
                    boolean popupTips = !fullBg && isPopupOrTipsOverlay(view);
                    boolean launcherPopup = !fullBg && isLauncherPopupMenu(view);
                    boolean popupFusionRoot = launcherPopup && isPopupFusionRoot(view);
                    boolean ccMedia = !fullBg && !ccSlider && !ccSliderTrack && isCcMediaCard(area, view);
                    boolean activeOpaque = !fullBg && !gradBlur && !ccSliderTrack && isActiveOpaqueCustom(area, view, raw);
                    boolean areaUpg = ccMedia ? qsMusicGlass : shouldUpgradeBlurFor(area);
                    boolean promoteToGlass = (!ccSlider && !gradBlur && !fullBg && !sensitive && !popupTips && !launcherPopup && area != Area.VOLUME)
                            && ((activeGlass && activeOpaque) || (areaUpg && !activeOpaque));
                    boolean dark = isDarkMode(view);
                    Object[] mod = scaleCustomArgs(raw, has3Masks, area, p, activeOpaque && activeGlass,
                            ccSlider, ccSliderTrack, false, false, gradBlur, shadeBg, launcherFolderBg, fullBg, sensitive, launcherPopup, dark);
                    custDepth.set(custDepth.get() + 1);
                    try {
                        Object r = chain.proceed(mod);
                        if (promoteToGlass) {
                            applyLiquidGlassToCustomImpl(impl, view, area, dark, p, activeOpaque);
                        } else {
                            maybeClearUpgradedCustomGlass(impl, view);
                        }
                        if (!ccSlider && !ccSliderTrack && !gradBlur && !fullBg && !launcherPopup && area != Area.VOLUME) {
                            pushBackdropLightToImpl(impl, 1, dark, false, p);
                        }
                        if (!gradBlur && !popupFusionRoot && !launcherPopup) {
                            pushHighResQualityToImpl(impl);
                        }
                        return r;
                    } finally {
                        custDepth.set(custDepth.get() - 1);
                    }
                });
    }

    private void applyLiquidGlassToCustomImpl(Object impl, View view, Area area, boolean dark, Params p, boolean isActiveSurface) {
        if (impl == null) return;
        int gen = configGen.get();
        // Never overwrite apps like Launcher Folders that already call setGlassEffectCustomized natively,
        // and skip redundant reflection calls across repeated animation frames at the same config generation!
        if (view != null) {
            synchronized (glassCustomViews) {
                if (glassCustomViews.containsKey(view)) return;
            }
            synchronized (upgradedCustomViews) {
                Integer prevGen = upgradedCustomViews.get(view);
                if (prevGen != null && prevGen == gen) return;
                upgradedCustomViews.put(view, gen);
            }
        }
        glassDepth.set(glassDepth.get() + 1);
        try {
            boolean textHeavy = isTextHeavyArea(area);
            if (mGlassCustom != null) {
                float baseRefr = isActiveSurface ? 72f : (textHeavy && !dark ? 64f : 100f);
                float baseRange = isActiveSurface ? 22f : (textHeavy && !dark ? 18f : 30f);
                float maxR = isActiveSurface ? 115f : (textHeavy && !dark ? 92f : MAX_REFR_INTENSITY);
                float maxRg = isActiveSurface ? 32f : (textHeavy && !dark ? 24f : MAX_REFR_RANGE);
                mGlassCustom.invoke(impl,
                        clamp(baseRefr * p.refr, 0f, maxR),
                        clamp(baseRange * p.refrR, 0f, maxRg));
            }
            if (mInnerLight != null) {
                float baseLight = isActiveSurface ? 0.42f : (dark ? 0.36f : 0.26f);
                float maxLight = dark ? 0.68f : 0.46f;
                int baseStrokeW = Math.max(1, Math.min(dark ? 4 : 3, Math.round((dark ? 2.5f : 2.0f) * p.lightW)));
                mInnerLight.invoke(impl,
                        -1,
                        clamp(baseLight * p.light, 0f, maxLight),
                        0f, -1f, -1f,
                        baseStrokeW,
                        clamp(0.34f * p.lightSat, 0f, dark ? 0.76f : 0.54f));
            }
            // Never push chromatic dispersion/lens distortion onto Active ON tiles or Volume panels
            if (!isActiveSurface && area != Area.VOLUME) {
                pushExtraOptics(impl, area, dark, true, p);
            }
        } catch (Throwable ignored) {
        } finally {
            glassDepth.set(glassDepth.get() - 1);
        }
    }

    private void maybeClearUpgradedCustomGlass(Object impl, View view) {
        if (impl == null || view == null) return;
        boolean wasUpgraded;
        synchronized (upgradedCustomViews) {
            wasUpgraded = upgradedCustomViews.remove(view) != null;
        }
        if (!wasUpgraded) return;
        glassDepth.set(glassDepth.get() + 1);
        try {
            if (mGlassCustom != null) mGlassCustom.invoke(impl, 0f, 0f);
            if (mInnerLight != null) mInnerLight.invoke(impl, 0, 0f, 0f, 0f, 0f, 0, 0f);
            if (mSetDisp != null) mSetDisp.invoke(impl, 0f);
            if (mSetLens != null) mSetLens.invoke(impl, 0f);
        } catch (Throwable ignored) {
        } finally {
            glassDepth.set(glassDepth.get() - 1);
        }
    }

    private Object[] scaleCustomArgs(Object[] raw, boolean is14, Area area, Params p,
                                     boolean isActiveLiquid, boolean isCcSlider, boolean isCcSliderTrack,
                                     boolean isFloatVol, boolean isVolSub, boolean isGradBlur, boolean isShadeBg, boolean isLauncherFolderBg,
                                     boolean isFullBg, boolean isSensitive, boolean isLauncherPopup, boolean dark) {
        Object[] out = raw.clone();

        if (isGradBlur && !isFullBg) {
            if (out[0] instanceof Float) {
                out[0] = computeEffectiveBlur((Float) out[0], computeGradientBlurMult(p), dark, false);
            }
            if (out[1] instanceof Float) out[1] = clamp((Float) out[1] * p.sat, -100f, 100f);
            if (out[3] instanceof Float) out[3] = clamp((Float) out[3] * p.tint, 0f, 1.0f);
            if (out[6] instanceof Float) out[6] = clamp((Float) out[6] * p.tint, 0f, 1.0f);
            if (is14) {
                if (out[9] instanceof Float) out[9] = clamp((Float) out[9] * p.tint, 0f, 1.0f);
                if (out[11] instanceof Float) out[11] = clamp((Float) out[11] * p.alpha, 0.35f, 1.0f);
            } else {
                if (out[8] instanceof Float) out[8] = clamp((Float) out[8] * p.alpha, 0.35f, 1.0f);
            }
            return out;
        }

        // Full-screen backdrop blur:
        //  - Notification Center / Control Center shade backdrop (isShadeBg) uses gBgBlur ONLY
        //  - Launcher open-folder / long-press backdrop (isLauncherFolderBg) stays rich even when folder icon blur is low
        //  - Other full-screen overlays (e.g. Power Menu backdrop) follow normal Glass Blur Radius (p.blur)!
        if (isFullBg) {
            if (out[0] instanceof Float) {
                float orig = (Float) out[0];
                if (orig <= 0.001f) {
                    out[0] = 0f;
                } else {
                    float mult = isShadeBg
                            ? clamp(gBgBlur, BG_BLUR_MIN, 2.0f)
                            : (isLauncherFolderBg ? computeLauncherBackdropBlurMult(p) : p.blur);
                    out[0] = computeEffectiveBlur(orig, mult, dark, false);
                }
            }
            if (out[1] instanceof Float) {
                out[1] = clamp((Float) out[1] * p.sat, -100f, 100f);
            }
            if (out[3] instanceof Float) out[3] = clamp((Float) out[3] * p.tint, 0f, 1.0f);
            if (out[6] instanceof Float) out[6] = clamp((Float) out[6] * p.tint, 0f, 1.0f);
            if (is14) {
                if (out[9] instanceof Float) out[9] = clamp((Float) out[9] * p.tint, 0f, 1.0f);
                if (out[11] instanceof Float) out[11] = clamp((Float) out[11] * p.alpha, 0.35f, 1.0f);
            } else {
                if (out[8] instanceof Float) out[8] = clamp((Float) out[8] * p.alpha, 0.35f, 1.0f);
            }
            return out;
        }

        // Sensitive BiometricPrompt / AlertDialog / BottomSheet: honor user's Dialogs blur & tint sliders
        // with gentle light-mode readability floor (only when user tint > 0.02) and zero fisheye warp.
        if (isSensitive) {
            if (out[0] instanceof Float) {
                float orig = (Float) out[0];
                out[0] = computeEffectiveBlur(orig, p.blur, dark, false);
            }
            if (out[1] instanceof Float) {
                out[1] = clamp((Float) out[1] * p.sat, -100f, 100f);
            }
            float minLightVeil = (!dark && p.tint > 0.02f) ? 0.22f : 0f;
            if (out[3] instanceof Float) {
                float origOp = (Float) out[3];
                float scaled = clamp(origOp * p.tint, 0f, 1.0f);
                out[3] = (origOp >= 0.40f && minLightVeil > 0f) ? Math.max(scaled, minLightVeil) : scaled;
            }
            if (out[6] instanceof Float) out[6] = clamp((Float) out[6] * p.tint, 0f, 1.0f);
            if (is14) {
                if (out[9] instanceof Float) out[9] = clamp((Float) out[9] * p.tint, 0f, 1.0f);
                if (out[11] instanceof Float) out[11] = clamp((Float) out[11] * p.alpha, 0.35f, 1.0f);
            } else {
                if (out[8] instanceof Float) out[8] = clamp((Float) out[8] * p.alpha, 0.35f, 1.0f);
            }
            return out;
        }

        // Volume panel sub-controls (side volume bar track/fill, expanded 4-slider tracks, mute button):
        // Verified directly in /system/lib64/libhwui.so vibrancyEffect(s, d):
        //   B = mix(vibrancy, mask1, uOpacity[0]) (when uOpacity[2] < 1.0)
        //   D = FUNC_2(uFusion[1], B, mask2, uOpacity[1])
        //   vibrancy = FUNC_3(uFusion[2], vibrancy, D, uOpacity[2])
        // Stock VivoVolumeSeekbarProgress passed mask2=#121212 (burn) & mask3 fusion=10 (ignoring mask3 color!),
        // which made the volume fill disappear over dark wallpapers. Writing exact fillRgb onto mask1 with
        // uOpacity[0]=sliderFillOpacity, uOpacity[1]=0, uOpacity[2]=0.99, uFusion[2]=0 (SrcOver) gives
        // 100% accurate user-controlled transparency (0%..100%) and luminance (dark <-> crisp white)!
        if (isFloatVol || isVolSub) {
            if (out[0] instanceof Float) {
                float orig = (Float) out[0];
                out[0] = isFloatVol
                        ? clamp(Math.max(orig, 0.14f) * clamp(p.zeroBlur, 0.6f, 1.5f), 0.10f, 0.70f)
                        : computeEffectiveBlur(orig, clamp(p.blur, 0f, 2.5f), dark, false);
            }
            if (out[1] instanceof Float) {
                out[1] = clamp((Float) out[1], -100f, isFloatVol ? 24f : 38f);
            }
            if (isFloatVol) {
                int fillRgb = computeSliderFillRgb(dark);
                float fillOp = computeSliderFillOpacity();
                out[2] = fillRgb;
                out[3] = fillOp;
                out[4] = 0; // SrcOver
                out[5] = fillRgb;
                out[6] = 0.0f; // Disable stock #121212 dark-burn mask2!
                out[7] = 0;
                if (is14) {
                    out[8] = fillRgb;
                    out[9] = 0.99f; // < 1.0f -> triggers exact mix(vibrancy, mask1, fillOp) in libhwui vibrancyEffect!
                    out[10] = 0;    // SrcOver -> outputs exact B without losing luminance!
                    out[11] = 1.0f;
                } else {
                    out[8] = 1.0f;
                }
                return out;
            } else {
                float volTint = clamp(p.tint * p.zeroTint * 0.52f, 0.16f, 0.46f);
                if (out[3] instanceof Float) {
                    float orig = (Float) out[3];
                    out[3] = orig > 0.05f ? clamp(orig * volTint, Math.min(orig, 0.16f), 0.46f) : orig;
                }
                if (out[6] instanceof Float) {
                    float orig = (Float) out[6];
                    out[6] = orig > 0.05f ? clamp(orig * volTint, Math.min(orig, 0.16f), 0.46f) : orig;
                }
                if (is14 && out[9] instanceof Float) {
                    float orig = (Float) out[9];
                    out[9] = orig > 0.05f ? clamp(orig * volTint, Math.min(orig, 0.14f), 0.42f) : orig;
                }
            }
            if (is14 && out[11] instanceof Float) out[11] = clamp((Float) out[11] * p.alpha, 0.82f, 1.0f);
            else if (!is14 && out[8] instanceof Float) out[8] = clamp((Float) out[8] * p.alpha, 0.82f, 1.0f);
            return out;
        }

        // Control Center Volume & Brightness empty slider track (VivoQsSeekBar):
        // Keep crisp dark-glass empty track with natural saturation (prevents neon purple/blue washout)
        // so the filled bar level is 100% distinct from 0% to 100% maxed!
        if (isCcSliderTrack) {
            if (out[0] instanceof Float) {
                float orig = (Float) out[0];
                out[0] = computeEffectiveBlur(orig, clamp(p.blur * p.zeroBlur, 0f, 2.5f), dark, true);
            }
            if (out[1] instanceof Float) {
                out[1] = clamp((Float) out[1] * Math.min(p.sat, 1.15f), -100f, 36f);
            }
            float trackTint = clamp(0.18f + p.tint * 0.62f, 0.16f, 0.88f);
            if (out[3] instanceof Float) out[3] = clamp((Float) out[3] * trackTint, 0.14f, 0.82f);
            if (out[6] instanceof Float) out[6] = clamp((Float) out[6] * trackTint, 0.14f, 0.82f);
            if (is14) {
                if (out[9] instanceof Float) out[9] = clamp((Float) out[9] * trackTint, 0.12f, 0.82f);
                if (out[11] instanceof Float) out[11] = clamp((Float) out[11] * p.alpha, 0.78f, 1.0f);
            } else {
                if (out[8] instanceof Float) out[8] = clamp((Float) out[8] * p.alpha, 0.78f, 1.0f);
            }
            return out;
        }

        // Control Center Volume & Brightness filled bar (ProgressView) via Style 0 custom path:
        // Directly obey user's Slider Fill Opacity (0%..100%) & Slider Fill Luminance (dark <-> bright white)!
        if (isCcSlider) {
            float origBlur = (out[0] instanceof Float) ? (Float) out[0] : 0f;
            float effBlurMult = clamp(p.blur * p.zeroBlur, 0f, 2.5f);
            float baseBlur = origBlur < 0.02f ? 0.10f : origBlur;
            out[0] = clamp(baseBlur * effBlurMult, 0.05f, 0.45f);
            if (out[1] instanceof Float) {
                out[1] = clamp((Float) out[1], -100f, 24f);
            }
            int fillRgb = computeSliderFillRgb(dark);
            float fillOp = computeSliderFillOpacity();
            out[2] = fillRgb;
            out[3] = fillOp;
            out[4] = 0; // SrcOver
            out[5] = fillRgb;
            out[6] = 0.0f;
            out[7] = 0;
            if (is14) {
                out[8] = 0;
                out[9] = 0.0f;
                out[10] = 0;
                out[11] = 1.0f;
            } else {
                out[8] = 1.0f;
            }
            return out;
        }

        if (isActiveLiquid) {
            // Active ON Control Center tiles:
            // True translucent luminous iOS-style glass (clearly brighter than OFF tiles, never opaque grey!)
            float origBlur = (out[0] instanceof Float) ? (Float) out[0] : 0f;
            float effBlurMult = clamp(p.blur * p.zeroBlur, 0f, 2.5f);
            float baseBlur = origBlur < 0.02f ? 0.06f : origBlur;
            out[0] = clamp(baseBlur * effBlurMult, 0f, 0.45f);
            if (out[1] instanceof Float) {
                float baseSat = Math.max((Float) out[1], 24f);
                out[1] = clamp(baseSat * p.sat, -100f, 65f);
            }
            float effTint = clamp(p.tint * p.zeroTint, 0f, 1.5f);
            float tileTint = clamp(0.24f + effTint * 0.62f, 0.22f, 0.86f);
            if (out[3] instanceof Float) out[3] = clamp((Float) out[3] * tileTint, 0.20f, 0.86f);
            if (out[6] instanceof Float) out[6] = clamp((Float) out[6] * tileTint, 0.22f, 0.84f);
            if (is14) {
                if (out[9] instanceof Float) out[9] = clamp((Float) out[9] * effTint, 0f, 0.60f);
                if (out[11] instanceof Float) out[11] = clamp((Float) out[11] * p.alpha, 0.65f, 1.0f);
            } else {
                if (out[8] instanceof Float) out[8] = clamp((Float) out[8] * p.alpha, 0.65f, 1.0f);
            }
            return out;
        }

        // Standard Style 0 custom material (Control Center tiles/tracks, Volume outer glass, Launcher folders/popups/dock, widgets)
        // Honors user's Glass Blur & Glass Tint (+ per-area multipliers) cleanly without overriding native colors.
        boolean useZeroSliders = (area == Area.CC);
        float blurMult = useZeroSliders ? (p.blur * p.zeroBlur) : p.blur;
        float tintMult = useZeroSliders ? (p.tint * p.zeroTint) : p.tint;
        if (out[0] instanceof Float) {
            float orig = (Float) out[0];
            out[0] = computeEffectiveBlur(orig, blurMult, dark, true);
        }
        if (out[1] instanceof Float) {
            out[1] = clamp((Float) out[1] * p.sat, -100f, dark ? 65f : 80f);
        }
        if (out[3] instanceof Float) {
            out[3] = clamp((Float) out[3] * tintMult, 0f, 1.0f);
        }
        if (out[6] instanceof Float) {
            out[6] = clamp((Float) out[6] * tintMult, 0f, 1.0f);
        }
        if (is14) {
            if (out[9] instanceof Float) out[9] = clamp((Float) out[9] * tintMult, 0f, 1.0f);
            if (out[11] instanceof Float) out[11] = clamp((Float) out[11] * p.alpha, 0f, 1.0f);
        } else {
            if (out[8] instanceof Float) out[8] = clamp((Float) out[8] * p.alpha, 0f, 1.0f);
        }
        // Protect dark custom sheets/cards (e.g. Gallery/Media/Dialogs) using user's manual Dark Floor & Glare Cut;
        // gently attenuate on foreground glass tiles (Launcher folders/popups, Widgets, CC, Shade) so native luminosity stays vibrant.
        if ((dark || area == Area.MEDIA) && !useZeroSliders && area != Area.VOLUME) {
            int c1 = (out[2] instanceof Integer) ? (Integer) out[2] : -1;
            int f1 = (out[4] instanceof Integer) ? (Integer) out[4] : 0;
            int c2 = (out[5] instanceof Integer) ? (Integer) out[5] : -1;
            int f2 = (out[7] instanceof Integer) ? (Integer) out[7] : 0;
            boolean hasDarkLayer = (isDarkColor(c1) && !isBrighteningFusion(f1) && (Float) raw[3] > 0.10f)
                    || (isDarkColor(c2) && !isBrighteningFusion(f2) && (Float) raw[6] > 0.10f);
            if (dark || hasDarkLayer) {
                if (p.glareCut > 0.01f) {
                    float effectiveCut = isGlassTileArea(area) ? (p.glareCut * 0.32f) : p.glareCut;
                    float glareScale = 1.0f - 0.85f * effectiveCut;
                    if (isBrighteningFusion(f1) && out[3] instanceof Float) {
                        out[3] = clamp((Float) out[3] * glareScale, 0f, 1.0f);
                    }
                    if (isBrighteningFusion(f2) && out[6] instanceof Float) {
                        out[6] = clamp((Float) out[6] * glareScale, 0f, 1.0f);
                    }
                }
                if (p.darkFloor > 0.005f && (area == Area.MEDIA || isTextHeavyArea(area))) {
                    float darkFloor = clamp(p.darkFloor, 0f, 0.85f);
                    if (isDarkColor(c1) && !isBrighteningFusion(f1) && out[3] instanceof Float && (Float) raw[3] > 0.10f) {
                        out[3] = Math.max((Float) out[3], darkFloor);
                    } else if (isDarkColor(c2) && !isBrighteningFusion(f2) && out[6] instanceof Float && (Float) raw[6] > 0.10f) {
                        out[6] = Math.max((Float) out[6], darkFloor);
                    }
                }
            }
        }
        // Protect light-theme sheets/dialogs (e.g. Gallery "More" sheet) so black text never sits on dark glass
        if (!dark && !useZeroSliders && (p.tint > 0.02f || gTint > 0.02f)
                && (area == Area.MEDIA || area == Area.DIALOGS || area == Area.SETTINGS)) {
            int c1 = (out[2] instanceof Integer) ? (Integer) out[2] : 0;
            int c2 = (out[5] instanceof Integer) ? (Integer) out[5] : 0;
            float r1 = (raw[3] instanceof Float) ? (Float) raw[3] : 0f;
            float r2 = (raw[6] instanceof Float) ? (Float) raw[6] : 0f;
            if (isLightColor(c1) && r1 >= 0.35f && out[3] instanceof Float) {
                out[3] = Math.max((Float) out[3], Math.min(r1, 0.62f));
            }
            if (isLightColor(c2) && r2 >= 0.35f && out[6] instanceof Float) {
                out[6] = Math.max((Float) out[6], Math.min(r2, 0.62f));
            }
        }
        return out;
    }

    private Object[] scaleInnerLightArgs(Object[] raw, Params p) {
        Object[] out = raw.clone();
        if (out[1] instanceof Float) out[1] = clamp((Float) out[1] * p.light, 0f, 0.90f);
        if (out[5] instanceof Integer) out[5] = Math.max(0, Math.min(8, Math.round((Integer) out[5] * p.lightW)));
        if (out[6] instanceof Float) out[6] = clamp((Float) out[6] * p.lightSat, 0f, 0.90f);
        return out;
    }

    private Object[] scaleHighLightArgs(Object[] raw, Params p) {
        Object[] out = raw.clone();
        if (out[0] instanceof Float) out[0] = clamp((Float) out[0] * p.light, 0f, 0.90f);
        if (out[3] instanceof Integer) out[3] = Math.max(0, Math.min(8, Math.round((Integer) out[3] * p.lightW)));
        return out;
    }

    private void ensureGeoFields(Class<?> cls) {
        if (fReady) return;
        synchronized (this) {
            if (fReady) return;
            fNeedGlass = findField(cls, "mNeedGlassEffect");
            fDrawOnHwUnderlay = findField(cls, "mDrawEffectOnUnderLay");
            fBlur = findField(cls, "mBlurRadius");
            fSat = findField(cls, "mSaturation");
            fCol1 = findField(cls, "mMaskColor_1");
            fCol2 = findField(cls, "mMaskColor_2");
            fCol3 = findField(cls, "mMaskColor_3");
            fOp1 = findField(cls, "mMaskOpacity_1");
            fOp2 = findField(cls, "mMaskOpacity_2");
            fOp3 = findField(cls, "mMaskOpacity_3");
            fFus1 = findField(cls, "mMaskFusion_1");
            fFus2 = findField(cls, "mMaskFusion_2");
            fFus3 = findField(cls, "mMaskFusion_3");
            fFinalOp = findField(cls, "mFinalOpacity");
            fDarken = findField(cls, "mDarkenPercent");
            fGainExp = findField(cls, "mGainExposure");
            fGainCon = findField(cls, "mGainContrast");
            fGainSat = findField(cls, "mGainSaturate");
            fBlackAlpha = findField(cls, "mBlackAlpha");
            fRefr = findField(cls, "mRefractionIntensity");
            fRefrR = findField(cls, "mRefractionRange");
            fLightColor = findField(cls, "mLightColor");
            fL1 = findField(cls, "mLight1Intensity");
            fL1Rot = findField(cls, "mLight1Rotation");
            fL1LenL = findField(cls, "mLight1LengthL");
            fL1LenR = findField(cls, "mLight1LengthR");
            fL1W = findField(cls, "mLight1StrokeWidth");
            fL1Sat = findField(cls, "mLight1Saturation");
            fL2 = findField(cls, "mLight2Intensity");
            fL2W = findField(cls, "mLight2StrokeWidth");
            fDisp = findField(cls, "mDispersionIntensity");
            fDispSat = findField(cls, "mDispersionSaturation");
            fLens = findField(cls, "mLensRefractionScale");
            fScale = findField(cls, "mScale");
            fUseNpu = findField(cls, "mUseNpu");
            fBlurLevel = findField(cls, "mBlurLevel");
            fOptKawase = findField(cls, "mOptimizedKawaseBlurEnabled");
            fVibrancyType = findField(cls, "mVibrancyEffectType");
            fHasLiquidFusion = findField(cls, "mHasLiquidFusion");
            fUseBlurLayersX = findField(cls, "mIsUseBlurLayersX");
            fUseBlurLayersY = findField(cls, "mIsUseBlurLayersY");
            fReady = true;
            GeoFields gf = new GeoFields();
            gf.needGlass = fNeedGlass; gf.drawOnHwUnderlay = fDrawOnHwUnderlay;
            gf.blur = fBlur; gf.sat = fSat;
            gf.col1 = fCol1; gf.col2 = fCol2; gf.col3 = fCol3;
            gf.op1 = fOp1; gf.op2 = fOp2; gf.op3 = fOp3;
            gf.fus1 = fFus1; gf.fus2 = fFus2; gf.fus3 = fFus3;
            gf.finalOp = fFinalOp;
            gf.darken = fDarken; gf.gainExp = fGainExp; gf.gainCon = fGainCon;
            gf.gainSat = fGainSat; gf.blackAlpha = fBlackAlpha;
            gf.refr = fRefr; gf.refrR = fRefrR; gf.lightColor = fLightColor;
            gf.l1 = fL1; gf.l1Rot = fL1Rot; gf.l1LenL = fL1LenL; gf.l1LenR = fL1LenR;
            gf.l1W = fL1W; gf.l1Sat = fL1Sat;
            gf.l2 = fL2; gf.l2W = fL2W;
            gf.disp = fDisp; gf.dispSat = fDispSat; gf.lens = fLens;
            gf.scale = fScale; gf.useNpu = fUseNpu; gf.blurLevel = fBlurLevel; gf.optKawase = fOptKawase;
            gf.vibrancyType = fVibrancyType; gf.hasLiquidFusion = fHasLiquidFusion;
            gf.useBlurLayersX = fUseBlurLayersX; gf.useBlurLayersY = fUseBlurLayersY;
            geoFields = gf;
        }
    }

    /**
     * Hardware GPU Backdrop Light, Dimming, HDR Exposure & Contrast tuner (verified directly from
     * OriginOS 7 libhwui.so setColorEnchant + uDarkenPercent & SurfaceFlinger BackgroundBlurDrawable):
     *  - bgDim < 0: smoothly dims overly bright photos/lights (uDarkenPercent = -bgDim, toward black)
     *               while keeping crystal-clear liquid glass refraction & silky bokeh!
     *  - bgDim > 0: smoothly lifts overly dark backgrounds (uDarkenPercent = 1.0 + bgDim, toward white)
     *  - exposure : linear-space HDR Reinhard exposure gain (mGainExposure)
     *  - contrast : backdrop contrast gain (mGainContrast)
     */
    private void applyBackdropLightTuning(Object geo, Area area, boolean dark, boolean isFullBg, Params p) throws IllegalAccessException {
        // 1. Bidirectional Background Dim (-0.85..0) / Lift (0..+0.65)
        //    v8.3 fix: On dark-mode foreground glass tiles (Control Center, Launcher, Widgets, Shade),
        //    attenuate negative bgDim so dark glass stays luminous & translucent instead of crushed charcoal!
        boolean darkTile = dark && !isFullBg && isGlassTileArea(area);
        if (fDarken != null) {
            if (p.bgDim < -0.005f) {
                float effDim = darkTile ? (-p.bgDim * 0.28f) : (-p.bgDim);
                float dimAmt = clamp(effDim, 0f, darkTile ? 0.24f : 0.85f);
                fDarken.setFloat(geo, dimAmt);
                if (fBlackAlpha != null) {
                    float maxBlack = darkTile ? 0.12f : 0.65f;
                    fBlackAlpha.setFloat(geo, clamp(dimAmt * (darkTile ? 0.42f : 0.72f), 0f, maxBlack));
                }
            } else if (p.bgDim > 0.005f) {
                fDarken.setFloat(geo, 1.0f + clamp(p.bgDim, 0f, 0.65f));
                if (fBlackAlpha != null) fBlackAlpha.setFloat(geo, 0f);
            } else {
                fDarken.setFloat(geo, 0f);
                if (fBlackAlpha != null) fBlackAlpha.setFloat(geo, 0f);
            }
        }
        // 2. Linear-space HDR Exposure, Contrast & Vibrancy Saturation Gain
        if (fGainExp != null) {
            fGainExp.setFloat(geo, Math.abs(p.exposure) > 0.005f ? clamp(p.exposure, -0.55f, 0.80f) : 0f);
        }
        if (fGainCon != null) {
            fGainCon.setFloat(geo, Math.abs(p.contrast) > 0.005f ? clamp(p.contrast, -0.50f, 0.60f) : 0f);
        }
        if (fGainSat != null) {
            // Subtle HDR vibrancy boost matching Kyant0's 1.5x vibrant color matrix on glass tiles
            float satGain = darkTile
                    ? clamp((p.sat - 1.0f) * 0.40f + 0.12f, -0.35f, 0.48f)
                    : clamp((p.sat - 1.0f) * 0.35f, -0.35f, 0.42f);
            fGainSat.setFloat(geo, satGain);
        }
    }

    /**
     * Smooth, user-controlled dark-glass glare suppression & optional dark-tint readability floor:
     *  - v8.3 fix: Preserve native inner glass glow on dark Control Center / Launcher / Widget tiles
     *    instead of crushing ColorDodge/Screen brightening layers into flat muddy charcoal!
     */
    private void applyDarkSurfaceShading(Object geo, Area area, Params p,
                                         boolean darkPrompt, boolean darkSheet,
                                         float origOp1, float origOp2, float origOp3) throws IllegalAccessException {
        int c1 = fCol1 != null ? fCol1.getInt(geo) : -1;
        int c2 = fCol2 != null ? fCol2.getInt(geo) : -1;
        int c3 = fCol3 != null ? fCol3.getInt(geo) : -1;
        int fus1 = fFus1 != null ? fFus1.getInt(geo) : 0;
        int fus2 = fFus2 != null ? fFus2.getInt(geo) : 0;
        int fus3 = fFus3 != null ? fFus3.getInt(geo) : 0;

        boolean glassTile = isGlassTileArea(area) && !darkPrompt && !darkSheet;

        // 1. Glare Suppression: full strength on dark text sheets/media, gentle on translucent glass tiles
        if (p.glareCut > 0.01f) {
            float effectiveCut = glassTile ? (p.glareCut * 0.32f) : p.glareCut;
            float dodgeScale = 1.0f - 0.88f * effectiveCut;
            float lightScale = 1.0f - 0.78f * effectiveCut;
            if (fOp1 != null) {
                float v1 = fOp1.getFloat(geo);
                if (isBrighteningFusion(fus1)) fOp1.setFloat(geo, clamp(v1 * dodgeScale, 0f, 1.0f));
                else if (!isDarkColor(c1)) fOp1.setFloat(geo, clamp(v1 * lightScale, 0f, 1.0f));
            }
            if (fOp2 != null) {
                float v2 = fOp2.getFloat(geo);
                if (isBrighteningFusion(fus2)) fOp2.setFloat(geo, clamp(v2 * dodgeScale, 0f, 1.0f));
                else if (!isDarkColor(c2)) fOp2.setFloat(geo, clamp(v2 * lightScale, 0f, 1.0f));
            }
            if (fOp3 != null) {
                float v3 = fOp3.getFloat(geo);
                if (isBrighteningFusion(fus3)) fOp3.setFloat(geo, clamp(v3 * dodgeScale, 0f, 1.0f));
                else if (!isDarkColor(c3)) fOp3.setFloat(geo, clamp(v3 * lightScale, 0f, 1.0f));
            }
        }

        // 2. Smooth user-controlled Dark Glass Floor (strictly 0 when user sets darkFloor == 0!)
        boolean applyFloor = p.darkFloor > 0.005f
                && (darkPrompt || darkSheet || area == Area.MEDIA || isTextHeavyArea(area));
        float targetFloor = !applyFloor
                ? 0f
                : (darkPrompt
                        ? clamp(p.darkFloor * 1.15f, 0f, 0.86f)
                        : clamp(p.darkFloor, 0f, 0.85f));
        if (targetFloor > 0.005f) {
            boolean appliedDarkMask = false;
            if (fOp1 != null && isDarkColor(c1) && !isBrighteningFusion(fus1) && origOp1 > 0.08f) {
                if (fOp1.getFloat(geo) < targetFloor) fOp1.setFloat(geo, targetFloor);
                appliedDarkMask = true;
            }
            if (!appliedDarkMask && fOp2 != null && isDarkColor(c2) && !isBrighteningFusion(fus2) && origOp2 > 0.08f) {
                if (fOp2.getFloat(geo) < targetFloor) fOp2.setFloat(geo, targetFloor);
                appliedDarkMask = true;
            }
            if (!appliedDarkMask && fOp3 != null && isDarkColor(c3) && !isBrighteningFusion(fus3) && origOp3 > 0.08f) {
                if (fOp3.getFloat(geo) < targetFloor) fOp3.setFloat(geo, targetFloor);
                appliedDarkMask = true;
            }
            if (!appliedDarkMask && (darkSheet || darkPrompt) && fCol3 != null && fOp3 != null && fFus3 != null && origOp3 <= 0.01f) {
                fCol3.setInt(geo, 0xFF101014);
                fFus3.setInt(geo, 0);
                fOp3.setFloat(geo, clamp(targetFloor * 0.90f, 0f, 0.78f));
            }
        }
    }

    private void scaleFrostedGeometry(Object geo, int style, Area area, Params p) {
        try {
            ensureGeoFields(geo.getClass());
            View curV = currentView.get();
            boolean gradBlur = isGradientBlurView(curV) || isGradientBlurGeometry(geo);
            if (!gradBlur) {
                applyHighResBlurQuality(geo);
            }
            if (fNeedGlass != null) fNeedGlass.setBoolean(geo, false);
            boolean darkPrompt = isDarkPromptStyle(style);
            boolean darkSheet = isDarkSheetStyle(style);
            boolean dark = isDarkFrostedStyle(style);
            float origOp1 = fOp1 != null ? fOp1.getFloat(geo) : 0f;
            float origOp2 = fOp2 != null ? fOp2.getFloat(geo) : 0f;
            float origOp3 = fOp3 != null ? fOp3.getFloat(geo) : 0f;
            if (fBlur != null) {
                float orig = fBlur.getFloat(geo);
                float mult = gradBlur ? computeGradientBlurMult(p) : p.blur;
                fBlur.setFloat(geo, computeEffectiveBlur(orig, mult, dark, false));
            }
            scaleFloat(fSat, geo, p.sat, -100f, 100f);
            scaleFloat(fOp1, geo, p.tint, 0f, 1.0f);
            scaleFloat(fOp2, geo, p.tint, 0f, 1.0f);
            scaleFloat(fOp3, geo, p.tint, 0f, 1.0f);
            scaleFloat(fFinalOp, geo, p.alpha, 0.35f, 1.0f);
            if (!gradBlur) {
                if (dark) {
                    applyDarkSurfaceShading(geo, area, p, darkPrompt, darkSheet, origOp1, origOp2, origOp3);
                }
                applyBackdropLightTuning(geo, area, dark, isFullScreenBackdrop(null, curV), p);
            }
        } catch (Throwable ignored) {}
    }

    private void scaleGlassGeometry(Object geo, int style, Area area, View view, Params p) {
        try {
            ensureGeoFields(geo.getClass());
            boolean floatVol = isFloatingVolumeProgress(view);
            boolean volSub = isVolumeSubControl(area, view);
            // Leave Volume filler bar & sub-controls 100% default stock OriginOS
            if (floatVol || volSub) return;
            applyHighResBlurQuality(geo);
            boolean dark = isDarkGlassStyle(style, view);
            boolean textHeavy = isTextHeavyArea(area);
            boolean sensitive = isSensitiveDialogOrBiometric(view, area);
            boolean glassTile = isGlassTileArea(area) && !sensitive;
            boolean ccSlider = isCcSliderProgress(view);
            boolean ccSliderTrack = !ccSlider && isCcSliderTrack(view);
            boolean ccMedia = !ccSlider && !ccSliderTrack && isCcMediaCard(area, view);
            boolean launcherPopup = isLauncherPopupMenu(view);
            float origOp1 = fOp1 != null ? fOp1.getFloat(geo) : 0f;
            float origOp2 = fOp2 != null ? fOp2.getFloat(geo) : 0f;
            float origOp3 = fOp3 != null ? fOp3.getFloat(geo) : 0f;
            if (fBlur != null) {
                float orig = fBlur.getFloat(geo);
                float b = computeEffectiveBlur(orig, ccSlider ? clamp(p.blur * p.zeroBlur, 0f, 2.5f) : p.blur, dark, true);
                fBlur.setFloat(geo, b);
            }
            // Control Center fill bar (ProgressView) via MaterialSdkBridgeImpl:
            // Directly honor user's Slider Fill Opacity (0%..100%) and Slider Fill Luminance (dark <-> white)!
            if (ccSlider) {
                int fillRgb = computeSliderFillRgb(dark);
                float fillOp = computeSliderFillOpacity();
                if (fNeedGlass != null) fNeedGlass.setBoolean(geo, false);
                if (fRefr != null) fRefr.setFloat(geo, 0f);
                if (fRefrR != null) fRefrR.setFloat(geo, 0f);
                if (fDisp != null) fDisp.setFloat(geo, 0f);
                if (fLens != null) fLens.setFloat(geo, 0f);
                if (fSat != null) fSat.setFloat(geo, clamp(fSat.getFloat(geo), -100f, 24f));
                if (fCol1 != null) fCol1.setInt(geo, fillRgb);
                if (fOp1 != null) fOp1.setFloat(geo, fillOp);
                if (fFus1 != null) fFus1.setInt(geo, 0); // SrcOver
                if (fCol2 != null) fCol2.setInt(geo, fillRgb);
                if (fOp2 != null) fOp2.setFloat(geo, 0.0f);
                if (fFus2 != null) fFus2.setInt(geo, 0);
                if (fOp3 != null) fOp3.setFloat(geo, 0.0f);
                if (fFus3 != null) fFus3.setInt(geo, 0);
                if (fFinalOp != null) fFinalOp.setFloat(geo, 1.0f);
                return;
            }
            if (fSat != null) {
                float origSat = fSat.getFloat(geo);
                float baseSat = glassTile ? Math.max(origSat, 24f) : origSat;
                float maxSat = ccSliderTrack ? 36f : (dark ? 68f : 85f);
                fSat.setFloat(geo, clamp(baseSat * p.sat, -100f, maxSat));
            }
            if (ccSliderTrack) {
                float trackTint = clamp(0.18f + p.tint * 0.62f, 0.16f, 0.88f);
                scaleFloat(fOp1, geo, trackTint, 0.14f, 0.82f);
                scaleFloat(fOp2, geo, trackTint, 0f, 0.82f);
                scaleFloat(fOp3, geo, trackTint, 0f, 0.82f);
                scaleFloat(fFinalOp, geo, p.alpha, 0.78f, 1.0f);
            } else {
                scaleFloat(fOp1, geo, p.tint, 0f, 1.0f);
                if (fOp2 != null) {
                    float op2Max = (!dark && fCol2 != null && !isLightColor(fCol2.getInt(geo))) ? 0.22f : 1.0f;
                    scaleFloat(fOp2, geo, p.tint, 0f, op2Max);
                }
                scaleFloat(fOp3, geo, p.tint, 0f, 1.0f);
                scaleFloat(fFinalOp, geo, p.alpha, 0.35f, 1.0f);
            }

            if (dark && area != Area.VOLUME) {
                applyDarkSurfaceShading(geo, area, p, false, !glassTile && (area == Area.MEDIA || textHeavy || sensitive),
                        origOp1, origOp2, origOp3);
            } else if (!dark && (p.tint > 0.02f || gTint > 0.02f)
                    && (area == Area.MEDIA || area == Area.DIALOGS || area == Area.SETTINGS)) {
                // Keep light-theme sheets/dialogs readable for stock dark text over dark photos
                if (fCol1 != null && fOp1 != null && isLightColor(fCol1.getInt(geo)) && origOp1 >= 0.35f) {
                    float floor = Math.min(origOp1, 0.62f);
                    if (fOp1.getFloat(geo) < floor) fOp1.setFloat(geo, floor);
                }
                if (fCol2 != null && fOp2 != null && isLightColor(fCol2.getInt(geo)) && origOp2 >= 0.35f) {
                    float floor = Math.min(origOp2, 0.62f);
                    if (fOp2.getFloat(geo) < floor) fOp2.setFloat(geo, floor);
                }
            }
            if (!launcherPopup && area != Area.VOLUME) {
                applyBackdropLightTuning(geo, area, dark, false, p);
            }

            // Honor "Media Player Liquid Glass" toggle when OriginOS applies native glass style to CC Media card
            if (ccMedia && !qsMusicGlass) {
                if (fRefr != null) fRefr.setFloat(geo, 0f);
                if (fRefrR != null) fRefrR.setFloat(geo, 0f);
                if (fDisp != null) fDisp.setFloat(geo, 0f);
                if (fLens != null) fLens.setFloat(geo, 0f);
                return;
            }

            // Clean native scaling for refraction & rim light (zero hardcoded artificial floors)
            boolean isVol = (area == Area.VOLUME);
            float maxRefr = sensitive ? 46f : ((textHeavy && !dark) ? 120f : MAX_REFR_INTENSITY);
            float maxRefrR = sensitive ? 14f : ((textHeavy && !dark) ? 30f : MAX_REFR_RANGE);
            scaleFloat(fRefr, geo, p.refr, 0f, maxRefr);
            scaleFloat(fRefrR, geo, p.refrR, 0f, maxRefrR);

            // Crisp directional specular bevel highlight
            float maxLight = !dark ? (textHeavy || sensitive ? 0.50f : 0.72f) : 0.88f;
            float maxLightW = !dark ? (textHeavy || sensitive ? 2.6f : 3.4f) : 4.0f;
            scaleFloat(fL1, geo, p.light, 0f, maxLight);
            scaleFloat(fL2, geo, p.light, 0f, maxLight);
            scaleFloat(fL1W, geo, p.lightW, 0f, maxLightW);
            scaleFloat(fL2W, geo, p.lightW, 0f, maxLightW);
            scaleFloat(fL1Sat, geo, p.lightSat, 0f, !dark ? 0.65f : 0.92f);
            if (fL1Rot != null && gLightAngle > 0.5f) {
                fL1Rot.setFloat(geo, gLightAngle);
            }

            float maxDisp = (sensitive || isVol) ? 0.00f : (textHeavy ? (!dark ? 0.06f : 0.12f) : MAX_DISPERSION);
            float maxLens = (sensitive || isVol) ? 0.00f : (textHeavy ? (!dark ? 0.02f : 0.05f) : MAX_LENS_SCALE);
            if (fDisp != null) {
                fDisp.setFloat(geo, clamp(p.disp, 0f, maxDisp));
            }
            if (fDispSat != null && p.disp > 0.001f && maxDisp > 0.001f) {
                fDispSat.setFloat(geo, clamp(p.dispSat, 0f, 1.5f));
            }
            if (fLens != null) {
                fLens.setFloat(geo, clamp(p.lens, 0f, maxLens));
            }
        } catch (Throwable t) {
            warnOnce("scaleGlassGeometry", "scaleGlassGeometry failed", t);
        }
    }

    private void upgradeFrostedToGlass(Object geo, int style, Area area, View view, Params p) {
        try {
            ensureGeoFields(geo.getClass());
            applyHighResBlurQuality(geo);
            if (fNeedGlass == null) return;
            boolean darkPrompt = isDarkPromptStyle(style);
            boolean darkSheet = isDarkSheetStyle(style);
            float origOp1 = fOp1 != null ? fOp1.getFloat(geo) : 0f;
            float origOp2 = fOp2 != null ? fOp2.getFloat(geo) : 0f;
            float origOp3 = fOp3 != null ? fOp3.getFloat(geo) : 0f;
            boolean darkMask = fCol1 != null && isDarkColor(fCol1.getInt(geo)) && origOp1 >= 0.45f;
            boolean dark = isDarkFrostedStyle(style) || darkMask;
            boolean textHeavy = isTextHeavyArea(area);
            boolean sensitive = isSensitiveDialogOrBiometric(view, area);
            boolean launcherPopup = isLauncherPopupMenu(view);
            boolean glassTile = isGlassTileArea(area) && !sensitive && !darkPrompt && !darkSheet;
            fNeedGlass.setBoolean(geo, true);
            boolean isVol = (area == Area.VOLUME);
            if (fBlur != null) {
                float origBlur = fBlur.getFloat(geo);
                fBlur.setFloat(geo, computeEffectiveBlur(origBlur, p.blur, dark, true));
            }
            if (fSat != null) {
                float origSat = fSat.getFloat(geo);
                float baseSat = origSat < 20f ? (glassTile ? 32f : 26f) : origSat;
                fSat.setFloat(geo, clamp(baseSat * p.sat, -100f, dark ? 65f : 85f));
            }
            scaleFloat(fOp1, geo, p.tint, 0f, 1.0f);
            if (!dark && sensitive && p.tint > 0.02f && fOp1 != null && origOp1 >= 0.40f) {
                if (fOp1.getFloat(geo) < 0.22f) fOp1.setFloat(geo, 0.22f);
            }
            if (fOp2 != null) {
                float op2Max = (!dark && fCol2 != null && !isLightColor(fCol2.getInt(geo))) ? 0.22f : 1.0f;
                scaleFloat(fOp2, geo, p.tint, 0f, op2Max);
            }
            scaleFloat(fOp3, geo, p.tint, 0f, 1.0f);
            scaleFloat(fFinalOp, geo, p.alpha, 0.35f, 1.0f);

            if (dark && !isVol) {
                applyDarkSurfaceShading(geo, area, p, darkPrompt, darkSheet || sensitive, origOp1, origOp2, origOp3);
            }
            if (!launcherPopup && !isVol) {
                applyBackdropLightTuning(geo, area, dark, false, p);
            }

            // Clean perimeter-only glass refraction
            float baseRefr = sensitive ? 38f : (darkPrompt ? 86f : (!dark ? 68f : 92f));
            float maxRefr = sensitive ? 46f : (darkPrompt ? 120f : (!dark ? 105f : 130f));
            float baseRange = sensitive ? 12f : (darkPrompt ? 24f : (!dark ? 18f : 26f));
            float maxRange = sensitive ? 14f : (darkPrompt ? 34f : (!dark ? 28f : 36f));
            if (fRefr != null) fRefr.setFloat(geo, clamp(baseRefr * p.refr, 0f, maxRefr));
            if (fRefrR != null) fRefrR.setFloat(geo, clamp(baseRange * p.refrR, 0f, maxRange));

            // Crisp specular rim highlight
            if (fLightColor != null) fLightColor.setInt(geo, -1);
            float baseLight = sensitive ? (dark ? 0.34f : 0.24f) : (dark ? 0.48f : 0.32f);
            float maxLight = sensitive ? (dark ? 0.54f : 0.40f) : (dark ? 0.80f : 0.56f);
            float baseLightW = sensitive ? 1.8f : (dark ? 2.4f : 2.0f);
            float maxLightW = sensitive ? 2.6f : (dark ? 3.8f : 3.2f);
            if (fL1 != null) fL1.setFloat(geo, clamp(baseLight * p.light, 0f, maxLight));
            if (fL1Rot != null && gLightAngle > 0.5f) fL1Rot.setFloat(geo, gLightAngle);
            if (fL1LenL != null) fL1LenL.setFloat(geo, -1f);
            if (fL1LenR != null) fL1LenR.setFloat(geo, -1f);
            if (fL1W != null) fL1W.setFloat(geo, clamp(baseLightW * p.lightW, 0f, maxLightW));
            if (fL1Sat != null) fL1Sat.setFloat(geo, clamp(0.42f * p.lightSat, 0f, !dark ? 0.58f : 0.78f));

            float dispMax = (sensitive || isVol) ? 0.00f : (!dark ? 0.06f : 0.12f);
            float dispVal = clamp(p.disp * ((sensitive || isVol) ? 0.0f : (!dark ? 0.35f : 0.55f)), 0f, dispMax);
            if (fDisp != null) fDisp.setFloat(geo, dispVal);
            if (fDispSat != null && dispVal > 0.001f) fDispSat.setFloat(geo, clamp(p.dispSat, 0f, 1.35f));
            // Zero fisheye lens on upgraded frosted sheets/dialogs so text & edges never warp
            if (fLens != null) fLens.setFloat(geo, 0f);
        } catch (Throwable t) {
            warnOnce("upgradeFrostedToGlass", "upgradeFrostedToGlass failed", t);
        }
    }

    private void pushBackdropLightToImpl(Object vivoViewImpl, int effCt, boolean dark, boolean isFullBg, Params p) {
        if (vivoViewImpl == null) return;
        try {
            boolean darkTile = dark && !isFullBg;
            float exp = Math.abs(p.exposure) > 0.005f ? clamp(p.exposure, -0.55f, 0.80f) : 0f;
            float con = Math.abs(p.contrast) > 0.005f ? clamp(p.contrast, -0.50f, 0.60f) : 0f;
            float satGain = darkTile
                    ? clamp((p.sat - 1.0f) * 0.40f + 0.12f, -0.35f, 0.48f)
                    : clamp((p.sat - 1.0f) * 0.35f, -0.35f, 0.42f);
            boolean applyGray = (effCt == 0 || effCt == 4) && mSetGrayRatio != null;
            float blackAlpha = 0f;
            if (applyGray && p.bgDim < -0.005f) {
                blackAlpha = darkTile
                        ? clamp(-p.bgDim * 0.18f, 0f, 0.12f)
                        : clamp(-p.bgDim * 0.72f, 0f, 0.65f);
            }
            float grayFlag = applyGray ? blackAlpha : -1f;
            boolean needGain = true;
            boolean needGray = applyGray;
            synchronized (implLightCache) {
                float[] prev = implLightCache.get(vivoViewImpl);
                if (prev != null) {
                    needGain = Math.abs(prev[0] - exp) > 1e-3f
                            || Math.abs(prev[1] - con) > 1e-3f
                            || Math.abs(prev[2] - satGain) > 1e-3f;
                    needGray = applyGray && Math.abs(prev[3] - grayFlag) > 1e-3f;
                    prev[0] = exp; prev[1] = con; prev[2] = satGain;
                    if (applyGray) prev[3] = grayFlag;
                } else {
                    implLightCache.put(vivoViewImpl, new float[]{exp, con, satGain, grayFlag});
                }
            }
            if (needGain && mSetColorGain != null) {
                mSetColorGain.invoke(vivoViewImpl, exp, con, satGain);
            }
            if (needGray) {
                mSetGrayRatio.invoke(vivoViewImpl, 0f, 1.0f, blackAlpha);
            }
        } catch (Throwable ignored) {}
    }

    private void pushExtraOptics(Object vivoViewImpl, Area area, boolean dark, boolean isUpgradedFrosted, Params p) {
        if (vivoViewImpl == null) return;
        try {
            boolean textHeavy = isTextHeavyArea(area);
            float maxDisp = isUpgradedFrosted ? (!dark ? 0.05f : 0.10f)
                    : (textHeavy ? (!dark ? 0.05f : 0.10f) : MAX_DISPERSION);
            float maxLens = isUpgradedFrosted ? 0f
                    : (textHeavy ? (!dark ? 0.03f : 0.08f) : MAX_LENS_SCALE);
            float dispVal = clamp(isUpgradedFrosted ? p.disp * (!dark ? 0.25f : 0.50f) : p.disp, 0f, maxDisp);
            float dispSatVal = (dispVal > 0.001f) ? clamp(p.dispSat, 0f, 1.5f) : -1f;
            float lensVal = clamp(p.lens, 0f, maxLens);
            boolean needDisp = true, needDispSat = (dispVal > 0.001f), needLens = true;
            synchronized (implOpticsCache) {
                float[] prev = implOpticsCache.get(vivoViewImpl);
                if (prev != null) {
                    needDisp = Math.abs(prev[0] - dispVal) > 1e-3f;
                    needDispSat = (dispVal > 0.001f) && Math.abs(prev[1] - dispSatVal) > 1e-3f;
                    needLens = Math.abs(prev[2] - lensVal) > 1e-3f;
                    prev[0] = dispVal;
                    if (dispVal > 0.001f) prev[1] = dispSatVal;
                    prev[2] = lensVal;
                } else {
                    implOpticsCache.put(vivoViewImpl, new float[]{dispVal, dispSatVal, lensVal});
                }
            }
            if (needDisp && mSetDisp != null) {
                mSetDisp.invoke(vivoViewImpl, dispVal);
            }
            if (needDispSat && mSetDispSat != null) {
                mSetDispSat.invoke(vivoViewImpl, dispSatVal);
            }
            if (needLens && mSetLens != null) {
                mSetLens.invoke(vivoViewImpl, lensVal);
            }
        } catch (Throwable ignored) {}
    }

    private void watchAttach(View v) {
        synchronized (attachWatched) {
            if (attachWatched.containsKey(v)) return;
            attachWatched.put(v, Boolean.TRUE);
        }
        v.addOnAttachStateChangeListener(attachWatch);
    }

    private View getViewFromImpl(Object impl) {
        if (impl == null || fView == null) return null;
        try {
            Object v = fView.get(impl);
            return (v instanceof View) ? (View) v : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private Object getVivoViewImpl(View v) {
        if (v == null || fViewVivo == null) return null;
        try {
            return fViewVivo.get(v);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void clearCustomAndRadiusForView(View v) {
        if (v == null) return;
        synchronized (custom10Views) { custom10Views.remove(v); }
        synchronized (custom13Views) { custom13Views.remove(v); }
        synchronized (custom14Views) { custom14Views.remove(v); }
        synchronized (blurRadiusViews) { blurRadiusViews.remove(v); }
        synchronized (winBlurRadiusViews) { winBlurRadiusViews.remove(v); }
        synchronized (windowBlurViews) { windowBlurViews.remove(v); }
        synchronized (upgradedCustomViews) { upgradedCustomViews.remove(v); }
    }

    private void clearTrackedView(View v) {
        if (v == null) return;
        synchronized (materialViews) { materialViews.remove(v); }
        clearCustomAndRadiusForView(v);
        synchronized (glassCustomViews) { glassCustomViews.remove(v); }
        synchronized (liquidGlassViews) { liquidGlassViews.remove(v); }
        synchronized (innerLightViews) { innerLightViews.remove(v); }
        synchronized (highLightViews) { highLightViews.remove(v); }
    }

    private void replaySingleView(View v) {
        if (v == null || !v.isAttachedToWindow() || isIslandBypass(v)) return;
        boolean prevRep = Boolean.TRUE.equals(replaying.get());
        replaying.set(true);
        try {
            Object impl = getVivoViewImpl(v);
            int[] sc;
            synchronized (materialViews) { sc = materialViews.get(v); }
            if (sc != null) {
                if (impl != null && mForce != null) {
                    if (mForce.getParameterCount() >= 3) {
                        mForce.invoke(impl, sc[0], sc[1], sc.length >= 3 ? sc[2] : 0);
                    } else {
                        mForce.invoke(impl, sc[0], sc[1]);
                    }
                } else if (mSetMaterial != null) {
                    mSetMaterial.invoke(v, sc[0], sc[1]);
                }
            }
            if (impl != null) {
                int[] wb;
                synchronized (windowBlurViews) { wb = windowBlurViews.get(v); }
                if (wb != null && mSetWinBlurEffect != null) {
                    mSetWinBlurEffect.invoke(impl, wb[0], wb.length >= 2 && wb[1] != 0);
                }

                Object[] c10;
                synchronized (custom10Views) { c10 = custom10Views.get(v); }
                if (c10 != null && mCust10 != null) mCust10.invoke(impl, c10);

                Object[] c13;
                synchronized (custom13Views) { c13 = custom13Views.get(v); }
                if (c13 != null && mCust13 != null) mCust13.invoke(impl, c13);

                Object[] c14;
                synchronized (custom14Views) { c14 = custom14Views.get(v); }
                if (c14 != null && mCust14 != null) mCust14.invoke(impl, c14);

                Float br;
                synchronized (blurRadiusViews) { br = blurRadiusViews.get(v); }
                if (br != null && mSetBlurRadius != null) mSetBlurRadius.invoke(impl, br);

                Float wbr;
                synchronized (winBlurRadiusViews) { wbr = winBlurRadiusViews.get(v); }
                if (wbr != null && mSetWinBlurRadius != null) mSetWinBlurRadius.invoke(impl, wbr);

                float[] gc;
                synchronized (glassCustomViews) { gc = glassCustomViews.get(v); }
                if (gc != null && mGlassCustom != null) mGlassCustom.invoke(impl, gc[0], gc[1]);

                Float lg;
                synchronized (liquidGlassViews) { lg = liquidGlassViews.get(v); }
                if (lg != null && mSetLiquidGlass != null) mSetLiquidGlass.invoke(impl, lg);

                Object[] il;
                synchronized (innerLightViews) { il = innerLightViews.get(v); }
                if (il != null && mInnerLight != null) mInnerLight.invoke(impl, il);

                Object[] hl;
                synchronized (highLightViews) { hl = highLightViews.get(v); }
                if (hl != null && mHighLight != null) mHighLight.invoke(impl, hl);
            }
            v.invalidate();
        } catch (Throwable t) {
            warnOnce("replaySingleView", "replaySingleView failed", t);
        } finally {
            replaying.set(prevRep);
        }
    }

    private void refreshAll() {
        synchronized (viewAreaCache) {
            viewAreaCache.clear();
        }
        synchronized (implLightCache) {
            implLightCache.clear();
        }
        synchronized (implOpticsCache) {
            implOpticsCache.clear();
        }
        synchronized (implHqGenCache) {
            implHqGenCache.clear();
        }
        java.util.IdentityHashMap<View, Boolean> seen = new java.util.IdentityHashMap<>();
        synchronized (materialViews) {
            for (View v : materialViews.keySet()) if (v != null) seen.put(v, Boolean.TRUE);
        }
        synchronized (windowBlurViews) {
            for (View v : windowBlurViews.keySet()) if (v != null) seen.put(v, Boolean.TRUE);
        }
        synchronized (custom10Views) {
            for (View v : custom10Views.keySet()) if (v != null) seen.put(v, Boolean.TRUE);
        }
        synchronized (custom13Views) {
            for (View v : custom13Views.keySet()) if (v != null) seen.put(v, Boolean.TRUE);
        }
        synchronized (custom14Views) {
            for (View v : custom14Views.keySet()) if (v != null) seen.put(v, Boolean.TRUE);
        }
        synchronized (blurRadiusViews) {
            for (View v : blurRadiusViews.keySet()) if (v != null) seen.put(v, Boolean.TRUE);
        }
        synchronized (winBlurRadiusViews) {
            for (View v : winBlurRadiusViews.keySet()) if (v != null) seen.put(v, Boolean.TRUE);
        }
        synchronized (glassCustomViews) {
            for (View v : glassCustomViews.keySet()) if (v != null) seen.put(v, Boolean.TRUE);
        }
        synchronized (liquidGlassViews) {
            for (View v : liquidGlassViews.keySet()) if (v != null) seen.put(v, Boolean.TRUE);
        }
        for (View v : seen.keySet()) {
            if (v == null) continue;
            if (v.isAttachedToWindow()) {
                replaySingleView(v);
            } else {
                // Re-arm attach listener so pooled/detached views (Volume dialog, CC, sheets)
                // immediately pick up updated slider opacity/luminance on next open!
                watchAttach(v);
            }
        }
        if (mVolResetAllView != null && inVolResetReplay.get() == 0) {
            List<Object> dlgs;
            synchronized (volDialogImpls) { dlgs = new ArrayList<>(volDialogImpls.keySet()); }
            inVolResetReplay.set(1);
            try {
                for (Object dlg : dlgs) {
                    if (dlg != null) {
                        try { mVolResetAllView.invoke(dlg); } catch (Throwable ignored) {}
                    }
                }
            } finally {
                inVolResetReplay.set(0);
            }
        }
        List<Map.Entry<Object, BgBlurState>> bgs;
        synchronized (bgBlurInstances) {
            bgs = new ArrayList<>(bgBlurInstances.entrySet());
        }
        if (!bgs.isEmpty()) {
            bgSelf.set(true);
            bgBlurHookDepth.set(bgBlurHookDepth.get() + 1);
            try {
                for (Map.Entry<Object, BgBlurState> e : bgs) {
                    Object inst = e.getKey();
                    BgBlurState st = e.getValue();
                    if (inst != null && st != null && st.setBlurMethod != null && st.rawBlur > 0f) {
                        float v = masterOn ? Math.max(st.rawBlur * BG_BLUR_MIN, st.rawBlur * gBgBlur) : st.rawBlur;
                        try { st.setBlurMethod.invoke(inst, v); } catch (Throwable ignored) {}
                    }
                }
            } finally {
                bgBlurHookDepth.set(bgBlurHookDepth.get() - 1);
                bgSelf.set(false);
            }
        }
        List<Map.Entry<Object, BgScaleState>> bgScales;
        synchronized (bgScaleInstances) {
            bgScales = new ArrayList<>(bgScaleInstances.entrySet());
        }
        if (!bgScales.isEmpty()) {
            float targetScale = targetBgScale();
            bgScaleSelf.set(true);
            try {
                for (Map.Entry<Object, BgScaleState> e : bgScales) {
                    Object inst = e.getKey();
                    BgScaleState st = e.getValue();
                    if (inst == null || st == null || st.setScaleMethod == null) continue;
                    float progress = st.lastProgress;
                    if (st.lastAlphaField != null) {
                        try {
                            float alpha = st.lastAlphaField.getFloat(inst);
                            if (alpha <= 0.001f) continue;
                            if (progress <= 0.001f) progress = clamp(alpha, 0f, 1f);
                        } catch (Throwable ignored) {}
                    }
                    if (progress > 0.001f) {
                        float outScale = clamp(1.0f + (targetScale - 1.0f) * progress, 0.85f, 1.0f);
                        try { st.setScaleMethod.invoke(inst, outScale); } catch (Throwable ignored) {}
                    }
                }
            } finally {
                bgScaleSelf.set(false);
            }
        }
    }

    private void load() {
        masterOn = Conf.getBool("persist.land.sysglass", true);
        activeGlass = Conf.getBool("persist.land.sysglass_active_glass", true);
        upgradeBlur = Conf.getBool("persist.land.sysglass_upgrade_blur", false);
        hqBlur = Conf.getBool("persist.land.sysglass_hq_blur", true);
        gTint = Conf.getFloat("persist.land.sysglass_tint", 1.0f, 0f, 2.0f);
        gBlur = Conf.getFloat("persist.land.sysglass_blur", 1.0f, 0f, 3.0f);
        gSat = Conf.getFloat("persist.land.sysglass_sat", 1.0f, 0f, 2.0f);
        gAlpha = Conf.getFloat("persist.land.sysglass_alpha", 1.0f, 0.35f, 1.0f);
        gRefr = Conf.getFloat("persist.land.sysglass_refr", 1.0f, 0f, 2.0f);
        gRefrR = Conf.getFloat("persist.land.sysglass_refr_r", 1.0f, 0f, 1.6f);
        gLight = Conf.getFloat("persist.land.sysglass_light", 1.0f, 0f, 2.0f);
        gLightW = Conf.getFloat("persist.land.sysglass_light_w", 1.0f, 0f, 2.0f);
        gLightSat = Conf.getFloat("persist.land.sysglass_light_sat", 1.0f, 0f, 1.8f);
        gLightAngle = Conf.getFloat("persist.land.sysglass_light_angle", 0.0f, 0.0f, 360.0f);
        gDisp = Conf.getFloat("persist.land.sysglass_disp", 0.0f, 0f, MAX_DISPERSION);
        gDispSat = Conf.getFloat("persist.land.sysglass_disp_sat", 1.0f, 0f, 1.5f);
        float rawLens = Conf.getFloatRaw("persist.land.sysglass_lens", 0.0f);
        gLens = (rawLens >= 0.90f || rawLens < 0f) ? 0.0f : clamp(rawLens, 0f, MAX_LENS_SCALE);
        gZeroTint = Conf.getFloat("persist.land.sysglass_zero_tint", 1.0f, 0f, 2.0f);
        gZeroBlur = Conf.getFloat("persist.land.sysglass_zero_blur", 1.0f, 0f, 3.0f);
        gBgBlur = Conf.getFloat("persist.land.sysglass_bg_blur", 1.0f, 0f, 2.0f);
        gSliderFillOpacity = Conf.getFloat("persist.land.sysglass_slider_opacity", 0.92f, 0.0f, 1.0f);
        gSliderFillLum = Conf.getFloat("persist.land.sysglass_slider_lum", 0.98f, 0.0f, 1.0f);
        sliderDarkInNight = Conf.getBool("persist.land.sysglass_slider_dark_mode", false);
        gBgDim = Conf.getFloat("persist.land.sysglass_bg_dim", 0.0f, -0.80f, 0.60f);
        gExposure = Conf.getFloat("persist.land.sysglass_exposure", 0.0f, -0.55f, 0.80f);
        gContrast = Conf.getFloat("persist.land.sysglass_contrast", 0.0f, -0.50f, 0.60f);
        gDarkFloor = Conf.getFloat("persist.land.sysglass_dark_floor", 0.24f, 0.0f, 0.85f);
        gGlareCut = Conf.getFloat("persist.land.sysglass_glare_cut", 0.70f, 0.0f, 1.0f);
        bgZoomDisable = Conf.getBool("persist.land.sysglass_bg_zoom_disable", false);
        gBgZoomAmount = Conf.getFloat("persist.land.sysglass_bg_zoom_amount", 0.08f, 0.0f, 0.15f);
        qsMusicGlass = Conf.getBool("persist.land.qs_music_glass", true);
        configGen.incrementAndGet();

        EnumMap<Area, Params> nextParams = new EnumMap<>(Area.class);
        for (Area a : Area.values()) {
            boolean en = Conf.getBool("persist.land.sysglass_area_" + a.key, true);
            areaEnabled.put(a, en);
            String prof = Conf.get("persist.land.sysglass_prof_" + a.key, "default").trim().toLowerCase(Locale.US);
            if ("global".equals(prof)) prof = "default";
            else if ("clear".equals(prof)) prof = "realistic";
            else if ("kyant".equals(prof)) prof = "liquid";
            if (!"realistic".equals(prof) && !"liquid".equals(prof) && !"frosted".equals(prof)) {
                prof = "default";
            }
            areaProfile.put(a, prof);
            areaBlurMult.put(a, Conf.getFloat("persist.land.sysglass_blur_" + a.key, 1.0f, 0.0f, 2.5f));
            areaTintMult.put(a, Conf.getFloat("persist.land.sysglass_tint_" + a.key, 1.0f, 0.0f, 2.0f));
            areaRefrMult.put(a, Conf.getFloat("persist.land.sysglass_refr_" + a.key, 1.0f, 0.0f, 2.0f));
            areaLightMult.put(a, Conf.getFloat("persist.land.sysglass_light_" + a.key, 1.0f, 0.0f, 2.0f));
            String upg = Conf.get("persist.land.sysglass_upg_" + a.key, "global").trim().toLowerCase(Locale.US);
            if (!"on".equals(upg) && !"off".equals(upg)) upg = "global";
            areaUpgradeMode.put(a, upg);
            areaBgDimOffset.put(a, Conf.getFloat("persist.land.sysglass_bgdim_" + a.key, 0.0f, -0.80f, 0.60f));
            areaExposureOffset.put(a, Conf.getFloat("persist.land.sysglass_exp_" + a.key, 0.0f, -0.55f, 0.80f));
            areaDarkFloorMult.put(a, Conf.getFloat("persist.land.sysglass_darkfloor_" + a.key, 1.0f, 0.0f, 2.0f));
            nextParams.put(a, computeParamsFor(a));
        }
        cachedParams = nextParams;
    }

    private static void scaleFloat(Field f, Object obj, float mult, float min, float max) throws IllegalAccessException {
        if (f == null) return;
        float v = f.getFloat(obj);
        f.setFloat(obj, clamp(v * mult, min, max));
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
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

    private static Method findMethod(Class<?> cls, String name, int paramCount) {
        for (Method m : cls.getDeclaredMethods()) {
            if (name.equals(m.getName()) && m.getParameterCount() == paramCount) {
                m.setAccessible(true);
                return m;
            }
        }
        return null;
    }

    private static Method findLauncherMethod(Class<?> cls, String name, Class<?>... params) {
        return findAppHierarchyMethod(cls, name, params);
    }

    private static Method findVolumeMethod(Class<?> cls, String name, Class<?>... params) {
        return findAppHierarchyMethod(cls, name, params);
    }

    private static Method findAppHierarchyMethod(Class<?> cls, String name, Class<?>... params) {
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            String cn = c.getName();
            if (cn.startsWith("android.view.") || cn.startsWith("android.widget.") || cn.startsWith("java.")) {
                break;
            }
            try {
                Method m = c.getDeclaredMethod(name, params);
                int mod = m.getModifiers();
                if (m.isSynthetic() || m.isBridge() || Modifier.isAbstract(mod) || Modifier.isNative(mod)) {
                    continue;
                }
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {}
        }
        return null;
    }

    private static Method findMethod(Class<?> cls, String name, Class<?>... params) {
        try {
            Method m = cls.getDeclaredMethod(name, params);
            m.setAccessible(true);
            return m;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Method findSetMaterialForce(Class<?> cls) {
        Method best = null;
        for (Method m : cls.getDeclaredMethods()) {
            if ("setMaterialForce".equals(m.getName()) && m.getParameterCount() >= 2) {
                Class<?>[] pts = m.getParameterTypes();
                if (pts[0] == int.class && pts[1] == int.class) {
                    if (best == null || m.getParameterCount() > best.getParameterCount()) {
                        best = m;
                    }
                }
            }
        }
        if (best != null) best.setAccessible(true);
        return best;
    }
}
