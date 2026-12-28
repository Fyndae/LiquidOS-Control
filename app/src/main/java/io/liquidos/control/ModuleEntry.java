package io.liquidos.control;

import android.app.Application;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.CompositionSamplingListener;
import android.view.Display;
import android.view.SurfaceControl;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import dalvik.system.BaseDexClassLoader;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

public class ModuleEntry extends XposedModule {
    private static final String TAG = "LiquidOS";
    private static final String SYSUI = "com.android.systemui";
    private static final String PLUGIN_APK = "SystemUIPlugin";
    private static final String PLUGIN_PKG = "com.vivo.systemuiplugin";
    private static final String LAUNCHER_PKG = "com.bbk.launcher2";
    private static final String CONTAINER = "com.vivo.island.view.DynamicCapsuleContainer";
    private static final String ANIMATOR = "com.vivo.island.animation.ContainerAnimatorCommon";
    private static final int STROKE_ORIG = 0x26FFFFFF;
    private static final RectF EMPTY_RECTF = new RectF();
    private static final ConcurrentHashMap<Class<?>, Boolean> CONTAINER_CLASS_CACHE = new ConcurrentHashMap<>(64);
    static final int STYLE_FOLDER = 0;

    private static volatile boolean DEBUG = false;
    private static final ThreadLocal<Boolean> IN_RECIPE = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<Boolean> IN_ISLAND_APPLY = ThreadLocal.withInitial(() -> false);
    private static final AtomicBoolean MODULE_LOADED = new AtomicBoolean(false);
    private static final AtomicBoolean BASE_HOOKS_INSTALLED = new AtomicBoolean(false);

    private static final String UNBLACK_AGSL =
            "uniform shader content;\n"
            + "half4 main(float2 p) {\n"
            + "  half4 c = content.eval(p);\n"
            + "  half m = max(max(c.r, c.g), c.b);\n"
            + "  if (m < 0.004) return half4(0.0);\n"
            + "  return half4(c.rgb, m);\n"
            + "}\n";

    private volatile boolean islandEnabled = true;
    private volatile boolean dotBlack = true;
    private volatile boolean syncEnabled = true;
    private volatile boolean transEnabled = true;
    private volatile boolean invertEnabled = true;
    private volatile boolean musicBgEnabled = true;
    private volatile boolean hideLightsEnabled = true;
    private volatile boolean pagUnblackEnabled = true;
    private volatile int cachedStrokeColor = 0;
    private volatile String islandStyleMode = "strong";
    private volatile int islandContentType = 2;
    private volatile int islandFps = 0;
    private volatile float islandBlur = 0f;
    private volatile boolean islandBlurExplicit = false;
    private volatile float islandRefr = -1f;
    private volatile float islandRefrR = -1f;
    private volatile float islandLight = 0.20f;
    private volatile boolean islandLightExplicit = false;
    private volatile float islandLightSat = 0.80f;
    private volatile boolean islandLightSatExplicit = false;
    private volatile int islandLightW = 2;
    private volatile boolean islandLightWExplicit = false;

    private String processName = "";
    private SystemGlass systemGlass;
    private StatusBarTweaks statusBarTweaks;
    private QsTweaks qsTweaks;

    private Method setMaterial;
    private Method mSetMaterialFps;
    private Method mGetSurfaceControl;
    private final int[] locScratch = new int[2];
    private final Rect wantScratch = new Rect();
    private volatile boolean configHooked;
    private volatile boolean fxHooked;
    private final Map<View, Integer> applied = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<View, Boolean> seenContainers = Collections.synchronizedMap(new WeakHashMap<>());
    private final Set<ClassLoader> hookedLoaders = Collections.newSetFromMap(new WeakHashMap<>());
    private final Map<View, Boolean> folderNight = Collections.synchronizedMap(new WeakHashMap<>());
    private volatile boolean ncHeaderInstalled;
    private volatile boolean sysuiPluginGlassInstalled;
    private volatile boolean qsTweaksInstalled;
    private volatile boolean islandAnimatorInstalled;
    private volatile boolean allPluginHooksDone;
    private volatile boolean sysuiReadyInstalled;
    private volatile boolean settingsHookInstalled;

    // Cached BlurGeometry reflection fields for island geometry hook
    private volatile Class<?> cachedGeoCls;
    private volatile Field fGeoBlur, fGeoRefr, fGeoRefrR;

    // ContainerAnimatorCommon & DynamicCapsuleContainer reflection cache
    private volatile Field fContainerAnimator;
    private Field fBlurVisible, fPaint, fMainCapsule, fContainer;
    private Field fSmallLight, fBigLight, fStroke;
    private Method mSysNeedBlur, mGetDisplayRect, mGetDisplayRadius, mIsAppTransition, mUpdateBlur;
    private Method mSetRegion, mBlurRadius, mGlassCustom, mInnerLight, mCustom13, mTimelineEnable, mTimelineLight;

    // Text inversion & luma sampling
    private CompositionSamplingListener sampler;
    private View samplerHost;
    private final Rect sampleRect = new Rect();
    private long lastSampleReg, lastTextScan;
    private volatile boolean lightBg;
    private boolean invertBroken;
    private volatile float invHi = 0.6f, invLo = 0.5f;
    private Paint invertPaint;
    private final Map<View, Integer> inverted = new WeakHashMap<>();
    private final Map<Integer, String> idNames = new HashMap<>();

    // Region sync & opaque/light fixes
    private final RectF lastRegion = new RectF();
    private final RectF regionArgScratch = new RectF();
    private float lastRadius = -1f;
    private final Map<View, Drawable> hiddenBg = new WeakHashMap<>();
    private final Map<View, Float> hiddenLight = new WeakHashMap<>();
    private long lastBgScan, lastPagScan, lastRevive;
    private volatile String forceWhy = "";

    // PAG unblack AGSL
    private RenderEffect unblackFx;
    private final Map<View, RenderEffect> theirFx = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<View, Integer> keyed = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<View, Boolean> pagViews = Collections.synchronizedMap(new WeakHashMap<>());
    private volatile boolean selfFx;

    private String lastDiag;
    private long diagWindow;
    private int diagCount;

    private volatile Handler islandMain;
    private final Runnable debouncedIslandReapply = () -> {
        View[] views;
        synchronized (seenContainers) {
            views = seenContainers.keySet().toArray(new View[0]);
        }
        for (View v : views) {
            if (v != null) {
                v.post(() -> {
                    try { reapply(v); }
                    catch (Throwable t) { warn("live reapply failed", t); }
                });
            }
        }
    };

    private void postIslandReapply() {
        Handler h = islandMain;
        if (h == null) {
            Looper lp = Looper.getMainLooper();
            if (lp == null) return;
            h = new Handler(lp);
            islandMain = h;
        }
        h.removeCallbacks(debouncedIslandReapply);
        h.postDelayed(debouncedIslandReapply, 40L);
    }

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        this.processName = param.getProcessName();
        Conf.init(this, this.processName);
        if (!MODULE_LOADED.compareAndSet(false, true)) {
            return;
        }
        loadIslandFlags();
        Conf.subscribe(this::onConfChanged);

        if (SystemGlass.wants(this.processName)) {
            boolean shouldInstallGlass = false;
            synchronized (System.getProperties()) {
                if (!"1".equals(System.getProperty("io.liquidos.sysglass.installed"))) {
                    System.setProperty("io.liquidos.sysglass.installed", "1");
                    shouldInstallGlass = true;
                }
            }
            if (shouldInstallGlass) {
                try {
                    this.systemGlass = new SystemGlass(this, this.processName);
                    this.systemGlass.install();
                } catch (Throwable t) {
                    synchronized (System.getProperties()) {
                        System.clearProperty("io.liquidos.sysglass.installed");
                    }
                    error("SystemGlass install failed in " + this.processName, t);
                }
            } else {
                info("SystemGlass already installed in shared process " + this.processName + ", skipping duplicate hooks");
            }
        }
        info("onModuleLoaded process=" + this.processName);
    }

    static boolean isInIslandApply() {
        return Boolean.TRUE.equals(IN_ISLAND_APPLY.get());
    }

    static boolean isIslandContainerView(View v) {
        return v != null && isContainer(v.getClass());
    }

    @Override
    public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        if (!Conf.isBound()) {
            Conf.init(this, this.processName);
            loadIslandFlags();
            if (this.systemGlass != null) this.systemGlass.reloadFromConf();
        }
        String pkg = param.getPackageName();
        boolean isIslandProc = this.processName != null && this.processName.endsWith(":island");
        boolean isSysui = SYSUI.equals(pkg) && (SYSUI.equals(this.processName) || isIslandProc);
        boolean isPlugin = PLUGIN_PKG.equals(pkg);
        // Note: SystemUIPlugin is often loaded as a secondary package (isFirstPackage() == false)
        // inside com.android.systemui — NEVER drop it on !isFirstPackage()!
        if (isPlugin) {
            try {
                install();
                ClassLoader defCl = param.getDefaultClassLoader();
                if (defCl != null) onPluginLoader(defCl);
                info("onPackageLoaded plugin in " + this.processName + " (first=" + param.isFirstPackage() + ")");
            } catch (Throwable t) {
                error("plugin onPackageLoaded failed in " + this.processName, t);
            }
            return;
        }
        if (!param.isFirstPackage()) return;
        if (isSysui) {
            try {
                install();
                info("installed in " + this.processName + " (pkg=" + pkg + ")");
            } catch (Throwable t) {
                error("install failed in " + this.processName, t);
            }
        }
        if (this.systemGlass != null && !isIslandProc && param.getDefaultClassLoader() != null) {
            try {
                this.systemGlass.installOriginUiBlurHooks(param.getDefaultClassLoader());
            } catch (Throwable ignored) {}
            if (LAUNCHER_PKG.equals(pkg)) {
                try {
                    this.systemGlass.installLauncher(param.getDefaultClassLoader());
                } catch (Throwable t) {
                    error("Launcher glass onPackageLoaded failed", t);
                }
            }
        }
    }

    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        if (!Conf.isBound()) {
            Conf.init(this, this.processName);
            loadIslandFlags();
            if (this.systemGlass != null) this.systemGlass.reloadFromConf();
        }
        String pkg = param.getPackageName();
        // Always hook SystemUIPlugin even when loaded as a secondary package inside com.android.systemui!
        if (PLUGIN_PKG.equals(pkg)) {
            try {
                install();
                onPluginLoader(param.getClassLoader());
                if (this.systemGlass != null) {
                    this.systemGlass.installOriginUiBlurHooks(param.getClassLoader());
                }
            } catch (Throwable t) {
                error("plugin onPackageReady failed in " + this.processName, t);
            }
            return;
        }
        if (!param.isFirstPackage()) return;
        boolean isIslandProc = this.processName != null && this.processName.endsWith(":island");
        if (this.systemGlass != null && !isIslandProc) {
            try {
                this.systemGlass.installOriginUiBlurHooks(param.getClassLoader());
            } catch (Throwable ignored) {}
            if (LAUNCHER_PKG.equals(pkg)) {
                try {
                    this.systemGlass.installLauncher(param.getClassLoader());
                } catch (Throwable t) {
                    error("Launcher glass install failed", t);
                }
            }
        }
        if (SYSUI.equals(pkg) && SYSUI.equals(this.processName) && !sysuiReadyInstalled) {
            sysuiReadyInstalled = true;
            if (this.systemGlass != null) {
                try {
                    this.systemGlass.installSysui(param.getClassLoader());
                } catch (Throwable t) {
                    error("SystemGlass backdrop blur install failed", t);
                }
            }
            try {
                new NcLand(this).install(param.getClassLoader());
            } catch (Throwable t) {
                error("NcLand install failed", t);
            }
            try {
                this.statusBarTweaks = new StatusBarTweaks(this);
                this.statusBarTweaks.install(param.getClassLoader());
            } catch (Throwable t) {
                error("StatusBarTweaks install failed", t);
            }
        }
        if (SettingsHook.PKG.equals(pkg) && SettingsHook.PKG.equals(this.processName) && !settingsHookInstalled) {
            settingsHookInstalled = true;
            try {
                new SettingsHook(this).install(param.getClassLoader());
            } catch (Throwable t) {
                error("SettingsHook install failed", t);
            }
        }
    }

    private void loadIslandFlags() {
        this.islandEnabled = Conf.getBool("persist.land.island_glass_enable", true);
        GlassPaint.enabled = this.islandEnabled;
        DEBUG = Conf.getBool("persist.land.island_glass_debug", false);
        this.invHi = Conf.getFloat("persist.land.island_glass_invert_hi", 0.60f, 0.20f, 0.95f);
        this.invLo = Conf.getFloat("persist.land.island_glass_invert_lo", 0.50f, 0.10f, this.invHi);
        this.dotBlack = Conf.getBool("persist.land.island_glass_dot_black", true);
        this.syncEnabled = Conf.getBool("persist.land.island_glass_sync", true);
        this.transEnabled = Conf.getBool("persist.land.island_glass_trans", true);
        this.invertEnabled = Conf.getBool("persist.land.island_glass_invert", true);
        this.musicBgEnabled = Conf.getBool("persist.land.island_glass_music_bg", true);
        this.hideLightsEnabled = Conf.getBool("persist.land.island_glass_hide_lights", true);
        this.pagUnblackEnabled = Conf.getBool("persist.land.island_glass_pag_unblack", true);
        this.cachedStrokeColor = strokeColor();
        this.islandStyleMode = Conf.get("persist.land.island_glass", "strong");
        this.islandContentType = Conf.getInt("persist.land.island_glass_ct", 2, 0, 2);
        this.islandFps = Conf.getInt("persist.land.island_glass_fps", 0, 0, 144);
        String rawBlur = Conf.get("persist.land.island_glass_blur", "");
        this.islandBlurExplicit = !rawBlur.isEmpty();
        this.islandBlur = Conf.getFloat("persist.land.island_glass_blur", 0f, 0f, 1f);
        this.islandRefr = Conf.getFloatRaw("persist.land.island_glass_refr", -1f);
        this.islandRefrR = Conf.getFloatRaw("persist.land.island_glass_refr_r", -1f);
        String rawLight = Conf.get("persist.land.island_glass_light", "");
        this.islandLightExplicit = !rawLight.isEmpty();
        this.islandLight = Conf.getFloatRaw("persist.land.island_glass_light", 0.20f);
        String rawLightSat = Conf.get("persist.land.island_glass_light_sat", "");
        this.islandLightSatExplicit = !rawLightSat.isEmpty();
        this.islandLightSat = Conf.getFloat("persist.land.island_glass_light_sat", 0.80f, 0f, 1f);
        String rawLightW = Conf.get("persist.land.island_glass_light_w", "");
        this.islandLightWExplicit = !rawLightW.isEmpty();
        this.islandLightW = Conf.getInt("persist.land.island_glass_light_w", 2, 0, 12);
    }

    private void ensureGeoFields(Class<?> gc) {
        if (gc == cachedGeoCls) return;
        fGeoBlur = findField(gc, "mBlurRadius");
        fGeoRefr = findField(gc, "mRefractionIntensity");
        fGeoRefrR = findField(gc, "mRefractionRange");
        cachedGeoCls = gc;
    }

    private void installGeometryHook() {
        try {
            String proc = this.processName;
            if (proc == null || proc.isEmpty()) proc = Application.getProcessName();
            if (proc == null) return;
            final boolean isIslandProc = proc.endsWith(":island");
            if (!isIslandProc && !SYSUI.equals(proc) && !PLUGIN_PKG.equals(proc)) return;
            Method target = null;
            for (Method m : Class.forName("android.view.blur.BlurMaterial").getDeclaredMethods()) {
                if ("resolveGlassEffectBlurGeometryByStyle".equals(m.getName()) && m.getParameterCount() == 2) {
                    target = m;
                    break;
                }
            }
            if (target == null) return;
            hook(target).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object r = chain.proceed();
                if (!islandEnabled) return r;
                if (!isIslandProc && !Boolean.TRUE.equals(IN_ISLAND_APPLY.get())) return r;
                Object geo = chain.getArg(0);
                Object st = chain.getArg(1);
                if (geo != null && st instanceof Integer) {
                    int style = (Integer) st;
                    if (style >= 409 && style <= 412) {
                        try {
                            ensureGeoFields(geo.getClass());
                            float blur = this.islandBlur;
                            float ri = this.islandRefr;
                            float rr = this.islandRefrR;
                            Field fb = fGeoBlur;
                            Field fri = fGeoRefr;
                            Field frr = fGeoRefrR;
                            if (blur >= 0f && fb != null) fb.setFloat(geo, blur);
                            if (ri >= 0f && fri != null) fri.setFloat(geo, ri);
                            if (rr >= 0f && frr != null) frr.setFloat(geo, rr);
                        } catch (Throwable t) {
                            warn("island geometry override failed", t);
                        }
                    }
                }
                return r;
            });
            info("island geometry hook installed in " + proc);
        } catch (Throwable t) {
            warn("island geometry hook failed", t);
        }
    }

    private void install() throws Throwable {
        if (!BASE_HOOKS_INSTALLED.compareAndSet(false, true)) return;
        installGeometryHook();
        this.setMaterial = View.class.getMethod("setMaterial", int.class, int.class);
        int hookedCustomized = 0;
        for (Method m : View.class.getDeclaredMethods()) {
            if (!"setMaterialCustomized".equals(m.getName())) continue;
            int mod = m.getModifiers();
            if (m.isSynthetic() || m.isBridge() || Modifier.isAbstract(mod) || Modifier.isNative(mod)) continue;
            m.setAccessible(true);
            final Class<?> ret = m.getReturnType();
            hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object self = chain.getThisObject();
                if (self instanceof View && isContainer(self.getClass())) {
                    View v = (View) self;
                    seenContainers.put(v, Boolean.TRUE);
                    if (!islandEnabled || IN_RECIPE.get()) {
                        return chain.proceed();
                    }
                    ensureConfigHook(v.getClass());
                    if (!applyStyle(v, styleFor(v.getResources().getConfiguration()))) {
                        return chain.proceed();
                    }
                    if (ret == boolean.class) return Boolean.TRUE;
                    if (ret == Boolean.class) return Boolean.TRUE;
                    return null;
                }
                return chain.proceed();
            });
            hookedCustomized++;
        }
        info("hooked View.setMaterialCustomized count=" + hookedCustomized);

        try {
            hook(View.class.getMethod("setMaterialRegion", RectF.class, float.class))
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object self = chain.getThisObject();
                        if (!islandEnabled || !(self instanceof View) || !isContainer(self.getClass())) {
                            return chain.proceed();
                        }
                        Object a0 = chain.getArg(0);
                        if (dotBlack && (a0 instanceof RectF) && isDot((RectF) a0)) {
                            return chain.proceed(new Object[]{EMPTY_RECTF, 0f});
                        }
                        return chain.proceed();
                    });
        } catch (Throwable t) {
            warn("setMaterialRegion hook failed", t);
        }

        for (Constructor<?> k : BaseDexClassLoader.class.getDeclaredConstructors()) {
            Class<?>[] ps = k.getParameterTypes();
            if (ps.length == 0 || ps[0] != String.class) continue;
            try {
                hook(k).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object r = chain.proceed();
                    if (allPluginHooksDone) return r;
                    Object dex = chain.getArg(0);
                    if (dex instanceof String && isPluginDex((String) dex)) {
                        onPluginLoader((ClassLoader) chain.getThisObject());
                    }
                    return r;
                });
            } catch (Throwable t) {
                warn("hook BaseDexClassLoader ctor failed", t);
            }
        }

        // Rock-solid fallback for Android 17 / OriginOS 7: catch SystemUIPlugin via LoadedApk.getClassLoader()
        if (SYSUI.equals(this.processName)) {
            try {
                Class<?> laCls = Class.forName("android.app.LoadedApk");
                final Field fPkgName = findField(laCls, "mPackageName");
                Method mGetCl = findMethod(laCls, "getClassLoader");
                if (fPkgName != null && mGetCl != null) {
                    hook(mGetCl).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                        Object r = chain.proceed();
                        if (allPluginHooksDone) return r;
                        if (r instanceof ClassLoader) {
                            try {
                                Object pn = fPkgName.get(chain.getThisObject());
                                if (PLUGIN_PKG.equals(pn)) {
                                    onPluginLoader((ClassLoader) r);
                                }
                            } catch (Throwable ignored) {}
                        }
                        return r;
                    });
                }
            } catch (Throwable t) {
                warn("hook LoadedApk.getClassLoader failed", t);
            }
        }
    }

    private static boolean isPluginDex(String dex) {
        return dex.contains(PLUGIN_APK) || dex.contains(PLUGIN_PKG + "-") || dex.contains("/" + PLUGIN_PKG + "/");
    }

    private synchronized void onPluginLoader(ClassLoader cl) {
        if (cl == null) return;
        boolean isSysuiProc = SYSUI.equals(this.processName);
        if (isSysuiProc) {
            if (!ncHeaderInstalled) {
                try {
                    new NcHeader(this).install(cl);
                    ncHeaderInstalled = true;
                } catch (Throwable t) {
                    if (!(t instanceof ClassNotFoundException)) {
                        error("NcHeader install failed", t);
                    }
                }
            }
            if (this.systemGlass != null && !sysuiPluginGlassInstalled) {
                try {
                    if (this.systemGlass.installSysuiPlugin(cl)) {
                        sysuiPluginGlassInstalled = true;
                    }
                } catch (Throwable t) {
                    if (!(t instanceof ClassNotFoundException)) {
                        error("SystemGlass plugin hook failed", t);
                    }
                }
            }
            if (!qsTweaksInstalled) {
                try {
                    if (this.qsTweaks == null) this.qsTweaks = new QsTweaks(this);
                    if (this.qsTweaks.installPlugin(cl)) {
                        qsTweaksInstalled = true;
                    }
                } catch (Throwable t) {
                    if (!(t instanceof ClassNotFoundException)) {
                        error("QsTweaks install failed", t);
                    }
                }
            }
        }
        if (islandAnimatorInstalled) return;
        try {
            Class<?> cac = Class.forName(ANIMATOR, false, cl);
            fBlurVisible = findField(cac, "mBlurVisible");
            fPaint = findField(cac, "mPaint");
            fMainCapsule = findField(cac, "mMainCapsule");
            fContainer = findField(cac, "mContainer");
            mSysNeedBlur = findMethod(cac, "isSystemNeedEnableBlur");
            if (fBlurVisible == null || fPaint == null || fMainCapsule == null) {
                warn("ContainerAnimatorCommon fields missing", null);
                return;
            }

            for (Constructor<?> k : cac.getDeclaredConstructors()) {
                hook(k).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object r = chain.proceed();
                    try { wrapPaint(chain.getThisObject()); }
                    catch (Throwable t) { warn("wrap paint failed", t); }
                    return r;
                });
            }

            Method uba = cac.getDeclaredMethod("updateBlurAppearance", boolean.class);
            uba.setAccessible(true);
            mUpdateBlur = uba;
            fSmallLight = findField(cac, "smallEffectLightView");
            fBigLight = findField(cac, "bigEffectLightView");
            fStroke = findField(cac, "mStrokePaint");
            hook(uba).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object anim = chain.getThisObject();
                Object want = chain.getArg(0);
                boolean force = islandEnabled && Boolean.FALSE.equals(want) && shouldForce(anim);
                if (DEBUG) diag("updateBlurAppearance(" + want + ") force=" + force + " why=" + forceWhy);
                return force ? chain.proceed(new Object[]{Boolean.TRUE}) : chain.proceed();
            });

            installFxHook();

            Method db = cac.getDeclaredMethod("drawBounds", Canvas.class);
            hook(db).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object anim = chain.getThisObject();
                if (!islandEnabled) {
                    View cOff = null;
                    try {
                        if (fContainer != null) {
                            Object co = fContainer.get(anim);
                            if (co instanceof View) cOff = (View) co;
                        }
                    } catch (Throwable ignored) {}
                    stopSampler();
                    if (cOff != null) {
                        applyInvert(cOff, false);
                        fixOpaqueBackgrounds(cOff, false);
                        fixLumaKey(cOff, false);
                    }
                    fixEffectLights(anim, false);
                    updateStroke(anim, false);
                    return chain.proceed();
                }
                boolean blurVis = false;
                Object cap = null;
                RectF dispRect = null;
                View container = null;
                try {
                    blurVis = fBlurVisible.getBoolean(anim);
                    cap = fMainCapsule.get(anim);
                    if (cap != null) {
                        if (mGetDisplayRect == null) {
                            Class<?> capCls = cap.getClass();
                            mGetDisplayRect = capCls.getMethod("getDisplayRect");
                            mIsAppTransition = capCls.getMethod("isAppTransitionRunning");
                        }
                        dispRect = (RectF) mGetDisplayRect.invoke(cap);
                    }
                    if (fContainer != null) {
                        Object co = fContainer.get(anim);
                        if (co instanceof View) container = (View) co;
                    }
                } catch (Throwable ignored) {}
                updateDot(anim, dispRect, blurVis);
                updateStroke(anim, blurVis);
                syncRegion(cap, container, dispRect, blurVis);
                Object r = chain.proceed();
                fixOpaqueBackgrounds(container, blurVis);
                fixEffectLights(anim, blurVis);
                fixLumaKey(container, blurVis);
                reviveStuckBlur(anim, container, blurVis);
                updateTextInvert(container, dispRect, blurVis);
                return r;
            });

            islandAnimatorInstalled = true;
            if (!isSysuiProc || (ncHeaderInstalled && (this.systemGlass == null || sysuiPluginGlassInstalled) && qsTweaksInstalled)) {
                allPluginHooksDone = true;
            }
            hookedLoaders.add(cl);
            info("plugin hooks installed (" + cl + ")");
        } catch (ClassNotFoundException ignored) {
            // Early loader before plugin dex is attached — will succeed on onPackageReady/LoadedApk
        } catch (Throwable t) {
            warn("plugin hook failed, capsule glass disabled", t);
        }
    }

    private void updateTextInvert(View c, RectF dispRect, boolean blurVis) {
        if (invertBroken || c == null) return;
        try {
            RectF r = (invertEnabled && blurVis && !GlassPaint.dot) ? dispRect : null;
            if (r == null || r.isEmpty()) {
                stopSampler();
                applyInvert(c, false);
                return;
            }
            ensureSampler(c, r);
            applyInvert(c, lightBg);
        } catch (Throwable t) {
            invertBroken = true;
            warn("text invert disabled", t);
        }
    }

    private void ensureSampler(View c, RectF r) throws Throwable {
        c.getLocationOnScreen(locScratch);
        wantScratch.set(
                locScratch[0] + Math.round(r.left), locScratch[1] + Math.round(r.top),
                locScratch[0] + Math.round(r.right), locScratch[1] + Math.round(r.bottom));
        if (sampler != null && samplerHost == c
                && Math.abs(wantScratch.left - sampleRect.left) <= 8 && Math.abs(wantScratch.right - sampleRect.right) <= 8
                && Math.abs(wantScratch.top - sampleRect.top) <= 8 && Math.abs(wantScratch.bottom - sampleRect.bottom) <= 8) return;
        long now = SystemClock.uptimeMillis();
        if (samplerHost != null && now - lastSampleReg < 200) return;
        Object root = c.getRootSurfaceControl();
        if (root == null || c.getDisplay() == null) return;
        if (mGetSurfaceControl == null) mGetSurfaceControl = root.getClass().getMethod("getSurfaceControl");
        SurfaceControl sc = (SurfaceControl) mGetSurfaceControl.invoke(root);
        if (sc == null || !sc.isValid()) return;
        if (sampler == null) {
            sampler = new CompositionSamplingListener(c.getContext().getMainExecutor()) {
                @Override
                public void onSampleCollected(float luma) {
                    onLuma(luma);
                }
            };
        } else if (samplerHost != null) {
            CompositionSamplingListener.unregister(sampler);
        }
        CompositionSamplingListener.register(sampler, c.getDisplay().getDisplayId(), sc, new Rect(wantScratch));
        sampleRect.set(wantScratch);
        samplerHost = c;
        lastSampleReg = now;
    }

    private void onLuma(float luma) {
        boolean nl = lightBg ? luma > invLo : luma > invHi;
        if (nl == lightBg) return;
        lightBg = nl;
        View h = samplerHost;
        if (h != null) h.postInvalidateOnAnimation();
    }

    private void stopSampler() {
        if (sampler != null && samplerHost != null) {
            try { CompositionSamplingListener.unregister(sampler); } catch (Throwable ignored) {}
        }
        samplerHost = null;
        sampleRect.setEmpty();
        lightBg = false;
    }

    private void applyInvert(View c, boolean on) {
        if (!on) {
            if (inverted.isEmpty()) return;
            for (Map.Entry<View, Integer> e : new ArrayList<>(inverted.entrySet())) {
                if (e.getKey() != null) e.getKey().setLayerType(e.getValue(), null);
            }
            inverted.clear();
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (now - lastTextScan < 250 && !inverted.isEmpty()) return;
        lastTextScan = now;
        if (invertPaint == null) {
            invertPaint = new Paint();
            invertPaint.setColorFilter(new ColorMatrixColorFilter(new float[]{
                    -1, 0, 0, 0, 255,
                    0, -1, 0, 0, 255,
                    0, 0, -1, 0, 255,
                    0, 0, 0, 1, 0
            }));
        }
        scanText(c, 0);
    }

    private String idName(View v) {
        int id = v.getId();
        if (id == View.NO_ID) return "";
        String n = idNames.get(id);
        if (n == null) {
            try { n = v.getResources().getResourceEntryName(id); }
            catch (Throwable ignored) { n = ""; }
            idNames.put(id, n);
        }
        return n;
    }

    private static boolean endsWithCs(CharSequence cs, String suffix) {
        int len = cs.length();
        int slen = suffix.length();
        if (len < slen) return false;
        int off = len - slen;
        for (int i = 0; i < slen; i++) {
            if (cs.charAt(off + i) != suffix.charAt(i)) return false;
        }
        return true;
    }

    private static boolean isProgress(View v) {
        if (v instanceof ProgressBar) return true;
        CharSequence cn = v.getAccessibilityClassName();
        return cn != null && (endsWithCs(cn, "SeekBar") || endsWithCs(cn, "ProgressBar"));
    }

    private void scanText(View v, int d) {
        if (d > 16 || v.getVisibility() != View.VISIBLE) return;
        String name = idName(v);
        if ("menu_media".equals(name) || "album_view".equals(name)) return;
        if (v instanceof TextView || isProgress(v)
                || (v instanceof ImageView && "iv_menu_item".equals(name))) {
            if (!inverted.containsKey(v)) {
                inverted.put(v, v.getLayerType());
                v.setLayerType(View.LAYER_TYPE_HARDWARE, invertPaint);
            }
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) scanText(g.getChildAt(i), d + 1);
        }
    }

    private void syncRegion(Object cap, View c, RectF r, boolean blurVis) {
        try {
            if (!blurVis) { lastRadius = -1f; return; }
            if (!syncEnabled || cap == null || c == null) return;
            if (r == null || r.width() < 2f || r.height() < 2f) return;
            if (mGetDisplayRadius == null) mGetDisplayRadius = cap.getClass().getMethod("getDisplayRadius");
            if (mSetRegion == null) mSetRegion = View.class.getMethod("setMaterialRegion", RectF.class, float.class);
            float rad = (Float) mGetDisplayRadius.invoke(cap);
            if (r.equals(lastRegion) && rad == lastRadius) return;
            lastRegion.set(r);
            lastRadius = rad;
            regionArgScratch.set(r);
            mSetRegion.invoke(c, regionArgScratch, rad);
        } catch (Throwable t) {
            Log.w(TAG, "syncRegion failed", t);
        }
    }

    private void wrapPaint(Object anim) throws IllegalAccessException {
        Object p = fPaint.get(anim);
        if (p instanceof GlassPaint || !(p instanceof Paint)) return;
        fPaint.set(anim, new GlassPaint((Paint) p, anim, fBlurVisible));
    }

    private void updateStroke(Object anim, boolean blurVis) {
        try {
            if (fStroke == null) return;
            Object p = fStroke.get(anim);
            if (!(p instanceof Paint)) return;
            boolean glass = blurVis && !GlassPaint.dot;
            int want = glass ? cachedStrokeColor : STROKE_ORIG;
            if (((Paint) p).getColor() != want) ((Paint) p).setColor(want);
        } catch (Throwable ignored) {}
    }

    private static int strokeColor() {
        try {
            return (int) Long.decode(Conf.get("persist.land.island_glass_stroke", "0").trim()).longValue();
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static boolean isDot(RectF r) {
        if (r == null || r.isEmpty()) return false;
        return r.height() < 104f && r.width() <= r.height() * 1.2f;
    }

    private void updateDot(Object anim, RectF dispRect, boolean blurVis) {
        try {
            boolean d = dotBlack && isDot(dispRect);
            if (d != GlassPaint.dot) {
                GlassPaint.dot = d;
                Object p = fPaint.get(anim);
                if (p instanceof Paint && !d && blurVis) ((Paint) p).setColor(0);
            }
        } catch (Throwable ignored) {}
    }

    private boolean shouldForce(Object anim) {
        try {
            Object cap = fMainCapsule.get(anim);
            if (cap == null) return false;
            if (mGetDisplayRect == null) {
                mGetDisplayRect = cap.getClass().getMethod("getDisplayRect");
                mIsAppTransition = cap.getClass().getMethod("isAppTransitionRunning");
            }
            RectF r = (RectF) mGetDisplayRect.invoke(cap);
            if (r == null || r.width() < 2f || r.height() < 2f) { forceWhy = "rect=" + r; return false; }
            if (!transEnabled && Boolean.TRUE.equals(mIsAppTransition.invoke(cap))) {
                forceWhy = "appTransition";
                return false;
            }
            boolean ok = mSysNeedBlur == null || Boolean.TRUE.equals(mSysNeedBlur.invoke(anim));
            forceWhy = ok ? "ok" : "sysNoBlur";
            return ok;
        } catch (Throwable t) {
            forceWhy = "err " + t;
            return false;
        }
    }

    private void ensureConfigHook(Class<?> cls) {
        if (configHooked) return;
        synchronized (this) {
            if (configHooked) return;
            configHooked = true;
            try {
                Class<?> c = cls;
                while (c != null && !CONTAINER.equals(c.getName())) c = c.getSuperclass();
                if (c == null) return;
                Method m = c.getDeclaredMethod("onConfigurationChanged", Configuration.class);
                hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object r = chain.proceed();
                    try { onConfig((View) chain.getThisObject(), (Configuration) chain.getArg(0)); }
                    catch (Throwable t) { warn("onConfig failed", t); }
                    return r;
                });
            } catch (Throwable t) {
                warn("config hook failed", t);
            }
        }
    }

    private Object getContainerAnimator(View v) throws IllegalAccessException {
        Field f = fContainerAnimator;
        if (f == null) {
            f = findField(v.getClass(), "mContainerAnimator");
            fContainerAnimator = f;
        }
        return f == null ? null : f.get(v);
    }

    private void invokeUpdateBlur(Object anim, boolean val) throws Throwable {
        Method m = mUpdateBlur;
        if (m == null) {
            m = findMethod(anim.getClass(), "updateBlurAppearance", boolean.class);
            if (m != null) mUpdateBlur = m;
        }
        if (m != null) m.invoke(anim, val);
    }

    private void onConfig(View v, Configuration cfg) throws Throwable {
        Integer cur = applied.get(v);
        if (cur == null) return;
        int want = styleFor(cfg);
        boolean night = (cfg.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        Boolean wasNight;
        synchronized (folderNight) { wasNight = folderNight.get(v); }
        boolean folderFlip = want == STYLE_FOLDER && wasNight != null && wasNight != night;
        if (cur == want && !folderFlip) return;

        Object anim = getContainerAnimator(v);
        Field visible = anim == null ? null : (fBlurVisible != null ? fBlurVisible : findField(anim.getClass(), "mBlurVisible"));
        if (visible == null) { applyStyle(v, want); return; }
        if (!visible.getBoolean(anim)) { applied.remove(v); return; }
        visible.setBoolean(anim, false);
        invokeUpdateBlur(anim, true);
    }

    private void onConfChanged(String key) {
        if (key == null) return;
        if ("island_glass_debug".equals(key)) {
            DEBUG = Conf.getBool("persist.land.island_glass_debug", false);
            return;
        }
        if ("island_glass_enable".equals(key) || "island_glass_on".equals(key)) {
            boolean prev = islandEnabled;
            loadIslandFlags();
            if (prev != islandEnabled) {
                if (processName != null && processName.endsWith(":island")) {
                    android.os.Process.killProcess(android.os.Process.myPid());
                } else {
                    postIslandReapply();
                }
            }
            return;
        }
        if (!key.startsWith("island_glass")) return;
        loadIslandFlags();
        postIslandReapply();
    }

    private void reapply(View v) throws Throwable {
        if (!islandEnabled && !applied.containsKey(v)) return;
        Object anim = getContainerAnimator(v);
        Field visible = anim == null ? null : (fBlurVisible != null ? fBlurVisible : findField(anim.getClass(), "mBlurVisible"));
        if (visible == null) {
            if (islandEnabled) applyStyle(v, styleFor(v.getResources().getConfiguration()));
            return;
        }
        if (!visible.getBoolean(anim)) {
            if (islandEnabled && shouldForce(anim)) {
                invokeUpdateBlur(anim, true);
            }
            return;
        }
        visible.setBoolean(anim, false);
        invokeUpdateBlur(anim, true);
    }

    private boolean applyStyle(View v, int style) {
        boolean prev = Boolean.TRUE.equals(IN_ISLAND_APPLY.get());
        IN_ISLAND_APPLY.set(true);
        try {
            Object ok = setMaterial.invoke(v, style, islandContentType);
            if (Boolean.TRUE.equals(ok)) {
                applyFps(v);
                if (style == STYLE_FOLDER) applyFolderRecipe(v);
                else tuneEdgeLight(v);
                applied.put(v, style);
                return true;
            }
        } catch (Throwable t) {
            warn("setMaterial(" + style + ") failed", t);
        } finally {
            IN_ISLAND_APPLY.set(prev);
        }
        applied.remove(v);
        return false;
    }

    private void tuneBlurRefraction(View v) {
        try {
            float blur = this.islandBlur;
            if (blur >= 0f) {
                if (mBlurRadius == null) mBlurRadius = View.class.getMethod("setMaterialBlurRadius", float.class);
                mBlurRadius.invoke(v, blur);
            }
            float ri = this.islandRefr;
            float rr = this.islandRefrR;
            if (ri >= 0f || rr >= 0f) {
                if (ri < 0f) ri = 120f;
                if (rr < 0f) rr = 32f;
                if (mGlassCustom == null) mGlassCustom = View.class.getMethod("setGlassEffectCustomized", float.class, float.class);
                mGlassCustom.invoke(v, ri, rr);
            }
        } catch (Throwable t) {
            warn("tune blur/refraction failed", t);
        }
    }

    private void tuneEdgeLight(View v) {
        tuneBlurRefraction(v);
        try {
            float intensity = this.islandLight;
            if (intensity < 0f) return;
            float sat = this.islandLightSat;
            int w = this.islandLightW;
            if (mInnerLight == null) {
                mInnerLight = View.class.getMethod("setGlassEffectInnerStrokeLight",
                        int.class, float.class, float.class, float.class, float.class, int.class, float.class);
            }
            mInnerLight.invoke(v, -1, intensity, 0f, -1f, -1f, w, sat);
        } catch (Throwable t) {
            warn("tune edge light failed", t);
        }
    }

    private void applyFolderRecipe(View v) {
        boolean night = (v.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        synchronized (folderNight) { folderNight.put(v, night); }
        IN_RECIPE.set(true);
        try {
            float ri = this.islandRefr;
            float rr = this.islandRefrR;
            if (mGlassCustom == null) mGlassCustom = View.class.getMethod("setGlassEffectCustomized", float.class, float.class);
            mGlassCustom.invoke(v, ri >= 0f ? ri : 140f, rr >= 0f ? rr : 60f);
            float light = this.islandLightExplicit ? this.islandLight : 0.45f;
            float sat = this.islandLightSatExplicit ? this.islandLightSat : 0.40f;
            int w = this.islandLightWExplicit ? this.islandLightW : 4;
            if (mInnerLight == null) {
                mInnerLight = View.class.getMethod("setGlassEffectInnerStrokeLight",
                        int.class, float.class, float.class, float.class, float.class, int.class, float.class);
            }
            mInnerLight.invoke(v, -1, light >= 0f ? light : 0.45f, 0f, 1f, 1f, w, sat);
            float blur = this.islandBlurExplicit ? this.islandBlur : 0.02f;
            if (mCustom13 == null) {
                for (Method m : View.class.getMethods()) {
                    if ("setMaterialCustomized".equals(m.getName()) && m.getParameterCount() == 13) {
                        mCustom13 = m;
                        break;
                    }
                }
            }
            if (mCustom13 != null) {
                if (night) {
                    mCustom13.invoke(v, blur, 40f, 0x000000, 0.35f, 2, 0xBFBFBF, 0.08f, 0, 0xFFFFFF, 0f, 0, 1f, 0);
                } else {
                    mCustom13.invoke(v, blur, 20f, 0xE6E6E6, 0.1f, 0, 0x262626, 0.1f, 7, 0xFFFFFF, 0f, 0, 1f, 0);
                }
            }
            if (mTimelineEnable == null) mTimelineEnable = View.class.getMethod("setGlassEffectTimelineEnable", boolean.class);
            if (mTimelineLight == null) mTimelineLight = View.class.getMethod("setGlassEffectTimelineLight", int.class, float.class, float.class, float.class);
            mTimelineEnable.invoke(v, true);
            mTimelineLight.invoke(v, 0x19b3c6ff, 0f, -5.955f, 11.91f);
        } catch (Throwable t) {
            warn("folder recipe failed", t);
        } finally {
            IN_RECIPE.set(false);
        }
    }

    private void applyFps(View v) {
        int fps = this.islandFps;
        if (fps <= 0) {
            Display d = v.getDisplay();
            fps = d == null ? 120 : Math.round(d.getMode().getRefreshRate());
        }
        fps = Math.max(30, Math.min(144, fps));
        try {
            if (mSetMaterialFps == null) mSetMaterialFps = View.class.getMethod("setMaterialFPS", int.class);
            mSetMaterialFps.invoke(v, fps);
        } catch (Throwable t) {
            warn("setMaterialFPS failed", t);
        }
    }

    private int styleFor(Configuration cfg) {
        boolean night = (cfg.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        String mode = this.islandStyleMode;
        if ("folder".equalsIgnoreCase(mode)) return STYLE_FOLDER;
        boolean strong = !"medium".equalsIgnoreCase(mode);
        return night ? (strong ? 411 : 412) : (strong ? 409 : 410);
    }

    private static boolean isContainer(Class<?> c) {
        if (c == null || c == View.class) return false;
        Boolean cached = CONTAINER_CLASS_CACHE.get(c);
        if (cached != null) return cached;
        boolean match = false;
        for (Class<?> cur = c; cur != null && cur != View.class; cur = cur.getSuperclass()) {
            if (CONTAINER.equals(cur.getName())) {
                match = true;
                break;
            }
        }
        if (CONTAINER_CLASS_CACHE.size() < 2048) {
            CONTAINER_CLASS_CACHE.put(c, match);
        }
        return match;
    }

    private void fixOpaqueBackgrounds(View c, boolean blurVis) {
        if (c == null) return;
        try {
            boolean wantClear = musicBgEnabled && blurVis;
            if (!wantClear) {
                if (hiddenBg.isEmpty()) return;
                for (Map.Entry<View, Drawable> e : new ArrayList<>(hiddenBg.entrySet())) {
                    if (e.getKey() != null) e.getKey().setBackground(e.getValue());
                }
                hiddenBg.clear();
                return;
            }
            long now = SystemClock.uptimeMillis();
            if (now - lastBgScan < 250) return;
            lastBgScan = now;
            scanBg(c, 0);
        } catch (Throwable ignored) {}
    }

    private void scanBg(View v, int d) {
        if (d > 14) return;
        if (v.getId() != View.NO_ID && !hiddenBg.containsKey(v)) {
            Drawable bg = v.getBackground();
            if (bg instanceof ColorDrawable
                    && Color.alpha(((ColorDrawable) bg).getColor()) > 0
                    && "background_show".equals(idName(v))) {
                hiddenBg.put(v, bg);
                v.setBackground(null);
            }
        }
        if (v instanceof ViewGroup && v.getVisibility() != View.GONE) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) scanBg(g.getChildAt(i), d + 1);
        }
    }

    private void fixEffectLights(Object anim, boolean blurVis) {
        try {
            boolean hide = hideLightsEnabled && blurVis;
            applyLightField(anim, fSmallLight, hide);
            applyLightField(anim, fBigLight, hide);
        } catch (Throwable ignored) {}
    }

    private void applyLightField(Object anim, Field f, boolean hide) throws IllegalAccessException {
        if (f == null) return;
        Object o = f.get(anim);
        if (!(o instanceof View)) return;
        View v = (View) o;
        if (hide) {
            if (!hiddenLight.containsKey(v)) hiddenLight.put(v, v.getAlpha());
            if (v.getAlpha() != 0f) v.setAlpha(0f);
        } else {
            Float a = hiddenLight.remove(v);
            if (a != null) v.setAlpha(a);
        }
    }

    private void reviveStuckBlur(Object anim, View container, boolean blurVis) {
        try {
            if (mUpdateBlur == null || container == null || blurVis) return;
            long now = SystemClock.uptimeMillis();
            if (now - lastRevive < 300) return;
            if (!shouldForce(anim)) return;
            lastRevive = now;
            container.post(() -> {
                try {
                    if (!fBlurVisible.getBoolean(anim) && shouldForce(anim)) {
                        mUpdateBlur.invoke(anim, true);
                        container.invalidate();
                    }
                } catch (Throwable ignored) {}
            });
        } catch (Throwable ignored) {}
    }

    private RenderEffect unblack() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null;
        if (unblackFx == null) {
            unblackFx = RenderEffect.createRuntimeShaderEffect(new RuntimeShader(UNBLACK_AGSL), "content");
        }
        return unblackFx;
    }

    private RenderEffect composed(View v) {
        RenderEffect ub = unblack();
        if (ub == null) return theirFx.get(v);
        RenderEffect t = theirFx.get(v);
        return t == null ? ub : RenderEffect.createChainEffect(ub, t);
    }

    private void installFxHook() {
        if (fxHooked) return;
        fxHooked = true;
        try {
            Method m = View.class.getMethod("setRenderEffect", RenderEffect.class);
            hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (selfFx || !islandEnabled) return chain.proceed();
                Object thiz = chain.getThisObject();
                if (!(thiz instanceof TextureView) && (keyed.isEmpty() || !keyed.containsKey(thiz))) {
                    return chain.proceed();
                }
                View v = (View) thiz;
                RenderEffect e = (RenderEffect) chain.getArg(0);
                if (e == null) theirFx.remove(v); else theirFx.put(v, e);
                if (keyed.containsKey(v)) return chain.proceed(new Object[]{composed(v)});
                return chain.proceed();
            });
        } catch (Throwable t) {
            warn("setRenderEffect hook failed", t);
        }
    }

    private void fixLumaKey(View c, boolean blurVis) {
        try {
            boolean want = pagUnblackEnabled && blurVis;
            long now = SystemClock.uptimeMillis();
            if (c != null && now - lastPagScan > 250) {
                lastPagScan = now;
                findPag(c, 0);
            }
            if (pagViews.isEmpty()) return;
            synchronized (pagViews) {
                for (View v : pagViews.keySet()) {
                    if (v != null) setKey(v, want);
                }
            }
        } catch (Throwable ignored) {}
    }

    private void findPag(View v, int d) {
        if (d > 14) return;
        if (v instanceof TextureView && v.getClass().getName().endsWith("PAGView")) {
            pagViews.put(v, Boolean.TRUE);
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) findPag(g.getChildAt(i), d + 1);
        }
    }

    private void setKey(View v, boolean on) {
        boolean has = keyed.containsKey(v);
        if (on == has) return;
        selfFx = true;
        try {
            if (on) {
                keyed.put(v, 0);
                v.setRenderEffect(composed(v));
            } else {
                keyed.remove(v);
                v.setRenderEffect(theirFx.get(v));
            }
        } catch (Throwable ignored) {
            keyed.remove(v);
        } finally {
            selfFx = false;
        }
        v.invalidate();
    }

    private static Field findField(Class<?> c, String name) {
        for (; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {}
        }
        return null;
    }

    private static Method findMethod(Class<?> c, String name, Class<?>... types) {
        for (; c != null; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod(name, types);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {}
        }
        return null;
    }

    private synchronized void diag(String s) {
        if (!DEBUG || s.equals(lastDiag)) return;
        long now = SystemClock.uptimeMillis();
        if (now - diagWindow > 1000) { diagWindow = now; diagCount = 0; }
        if (++diagCount > 20) return;
        lastDiag = s;
        Log.i(TAG, "[diag] " + s);
    }

    private void info(String s) {
        Log.i(TAG, s);
        try { log(Log.INFO, TAG, s); } catch (Throwable ignored) {}
    }

    private void warn(String s, Throwable t) {
        Log.w(TAG, s, t);
        try { log(Log.WARN, TAG, s, t); } catch (Throwable ignored) {}
    }

    private void error(String s, Throwable t) {
        Log.e(TAG, s, t);
        try { log(Log.ERROR, TAG, s, t); } catch (Throwable ignored) {}
    }
}
