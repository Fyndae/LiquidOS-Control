package io.liquidos.control;

import android.content.SharedPreferences;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import io.github.libxposed.api.XposedInterface;

/**
 * High-performance live config store for LiquidOS hooks.
 * Uses a lock-free in-memory cache invalidated by SharedPreferences changes so hot-path
 * UI/render hooks perform O(1) zero-reflection lookups at 120 Hz.
 */
final class Conf {
    static final String GROUP = "config";
    static final String PREFIX = "persist.land.";
    static final String TAG = "LiquidOS";
    private static final String SENTINEL_EMPTY = "\u0000";
    private static final long FALLBACK_TTL_MS = 5000L;

    private static final List<Consumer<String>> SUBS = new CopyOnWriteArrayList<>();
    private static final ConcurrentHashMap<String, String> KEY_CACHE = new ConcurrentHashMap<>(256);
    private static final ConcurrentHashMap<String, String> CACHE = new ConcurrentHashMap<>(256);
    private static final ConcurrentHashMap<String, Float> FLOAT_CACHE = new ConcurrentHashMap<>(256);
    private static final ConcurrentHashMap<String, Boolean> BOOL_CACHE = new ConcurrentHashMap<>(128);
    private static final ConcurrentHashMap<String, Long> FALLBACK_TS = new ConcurrentHashMap<>(64);
    private static final Method SYS_PROP_GET = resolveSysPropGet();

    private static final AtomicBoolean LISTENER_REGISTERED = new AtomicBoolean(false);
    private static volatile SharedPreferences prefs;
    private static volatile SharedPreferences.OnSharedPreferenceChangeListener listenerRef;

    private Conf() {}

    private static Method resolveSysPropGet() {
        try {
            return Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class, String.class);
        } catch (Throwable ignored) {
            return null;
        }
    }

    static boolean isBound() {
        return prefs != null;
    }

    private static void clearAllCaches() {
        CACHE.clear();
        FLOAT_CACHE.clear();
        BOOL_CACHE.clear();
        FALLBACK_TS.clear();
    }

    private static void clearKeyCache(String k) {
        CACHE.remove(k);
        FLOAT_CACHE.remove(k);
        BOOL_CACHE.remove(k);
        FALLBACK_TS.remove(k);
    }

    static synchronized void init(XposedInterface xposed, final String processName) {
        if (xposed == null) return;
        try {
            SharedPreferences rp = xposed.getRemotePreferences(GROUP);
            if (rp == null) return;
            boolean samePrefs = (rp == prefs);
            prefs = rp;
            if (!samePrefs) {
                clearAllCaches();
            }
            if (processName == null) {
                if (!samePrefs) notifyAllSubscribers();
                return;
            }
            if (!samePrefs || LISTENER_REGISTERED.compareAndSet(false, true)) {
                final String restartCmd = restartCommandFor(processName);
                SharedPreferences.OnSharedPreferenceChangeListener listener = (sp, changedKey) -> {
                    if (changedKey == null) {
                        clearAllCaches();
                        notifyAllSubscribers();
                        return;
                    }
                    String norm = key(changedKey);
                    clearKeyCache(norm);
                    if (!norm.equals(changedKey)) clearKeyCache(changedKey);
                    if (restartCmd != null && changedKey.equals(restartCmd)) {
                        Log.i(TAG, "restart requested by LiquidOS Control UI, exiting " + processName);
                        Process.killProcess(Process.myPid());
                        return;
                    }
                    if ("cmd_restart_all_glass".equals(changedKey) && SystemGlass.wants(processName)
                            && !"com.android.systemui".equals(processName)) {
                        Log.i(TAG, "glass refresh requested by LiquidOS Control UI, exiting " + processName);
                        Process.killProcess(Process.myPid());
                        return;
                    }
                    for (Consumer<String> sub : SUBS) {
                        try {
                            sub.accept(changedKey);
                        } catch (Throwable t) {
                            Log.w(TAG, "conf subscriber error for " + changedKey + ": " + t);
                        }
                    }
                };
                listenerRef = listener;
                try {
                    rp.registerOnSharedPreferenceChangeListener(listener);
                    LISTENER_REGISTERED.set(true);
                    FALLBACK_TS.clear();
                } catch (Throwable t) {
                    LISTENER_REGISTERED.set(false);
                    Log.w(TAG, "registerOnSharedPreferenceChangeListener failed: " + t);
                }
            }
            if (!samePrefs) {
                notifyAllSubscribers();
            }
        } catch (Throwable t) {
            Log.w(TAG, "remote prefs unavailable in " + processName + ": " + t);
        }
    }

    private static String restartCommandFor(String proc) {
        if (proc.endsWith(":island")) return "cmd_restart_island";
        if (proc.startsWith("com.android.settings") || proc.startsWith("com.vivo.safecenter")
                || proc.startsWith("com.bbk.lite.theme")) {
            return "cmd_restart_settings";
        }
        if ("com.android.systemui".equals(proc) || proc.startsWith("com.vivo.systemuiplugin")) {
            return "cmd_restart_systemui";
        }
        if ("com.bbk.launcher2".equals(proc) || proc.startsWith("com.vivo.privacylauncher")
                || proc.startsWith("com.vivo.card") || proc.startsWith("com.vivo.musicwidgetmix")
                || proc.startsWith("com.bbk.photoframewidget")) {
            return "cmd_restart_launcher";
        }
        if (proc.startsWith("com.vivo.recents")) return "cmd_restart_recents";
        if (proc.startsWith("com.vivo.upslide")) return "cmd_restart_upslide";
        if (proc.startsWith("com.vivo.smartmultiwindow") || proc.startsWith("com.vivo.multifreeform")
                || proc.startsWith("com.vivo.floatingball") || proc.startsWith("com.vivo.minscreen")
                || proc.startsWith("com.vivo.smartshot")) {
            return "cmd_restart_sidebar";
        }
        if (proc.startsWith("com.vivo.globalsearch") || proc.startsWith("com.vivo.hiboard")) {
            return "cmd_restart_search";
        }
        if (proc.startsWith("com.vivo.biometrics") || proc.startsWith("com.vivo.fingerprintui")
                || proc.startsWith("com.vivo.faceui") || proc.startsWith("com.vivo.share")
                || proc.startsWith("com.android.intentresolver") || proc.startsWith("com.vivo.frameworkui")
                || proc.startsWith("com.android.packageinstaller") || proc.startsWith("com.vivo.permissionmanager")
                || proc.startsWith("com.vivo.credentialmanager") || proc.startsWith("com.android.credentialmanager")) {
            return "cmd_restart_dialogs";
        }
        return null;
    }

    static void subscribe(Consumer<String> consumer) {
        if (consumer != null) SUBS.add(consumer);
    }

    static void notifyAllSubscribers() {
        final String[] syncKeys = {"sysglass", "island_glass", "nc_", "sb_", "qs_"};
        for (String key : syncKeys) {
            for (Consumer<String> sub : SUBS) {
                try {
                    sub.accept(key);
                } catch (Throwable t) {
                    Log.w(TAG, "conf subscriber error on sync(" + key + "): " + t);
                }
            }
        }
    }

    static String key(String prop) {
        if (prop == null) return "";
        String k = KEY_CACHE.get(prop);
        if (k != null) return k;
        k = prop.startsWith(PREFIX) ? prop.substring(PREFIX.length()) : prop;
        if (KEY_CACHE.size() < 512) KEY_CACHE.put(prop, k);
        return k;
    }

    private static String rawOrSentinel(String prop, String k) {
        String cached = CACHE.get(k);
        boolean livePrefs = (prefs != null && LISTENER_REGISTERED.get());
        if (cached != null) {
            if (livePrefs) return cached;
            Long fallbackTs = FALLBACK_TS.get(k);
            if (fallbackTs == null || (SystemClock.uptimeMillis() - fallbackTs) < FALLBACK_TTL_MS) {
                return cached;
            }
        }
        String resolved = null;
        SharedPreferences rp = prefs;
        if (rp != null) {
            try {
                String v = rp.getString(k, null);
                if (v != null && !v.isEmpty()) {
                    resolved = v;
                }
            } catch (Throwable ignored) {}
        }
        if (resolved == null && SYS_PROP_GET != null) {
            try {
                String fullKey = prop.startsWith(PREFIX) ? prop : (PREFIX + prop);
                String v = (String) SYS_PROP_GET.invoke(null, fullKey, "");
                if (v != null && !v.isEmpty()) resolved = v;
            } catch (Throwable ignored) {}
        }
        String store = resolved != null ? resolved : SENTINEL_EMPTY;
        CACHE.put(k, store);
        if (livePrefs) {
            FALLBACK_TS.remove(k);
        } else {
            FALLBACK_TS.put(k, SystemClock.uptimeMillis());
        }
        return store;
    }

    static String get(String prop, String def) {
        String k = key(prop);
        String s = rawOrSentinel(prop, k);
        return SENTINEL_EMPTY.equals(s) ? def : s;
    }

    static boolean getBool(String prop, boolean def) {
        String k = key(prop);
        Boolean bc = BOOL_CACHE.get(k);
        if (bc != null) return bc;
        String raw = rawOrSentinel(prop, k);
        if (SENTINEL_EMPTY.equals(raw)) return def;
        String s = raw.trim();
        boolean val = !("0".equals(s) || "false".equalsIgnoreCase(s));
        BOOL_CACHE.put(k, val);
        return val;
    }

    static float getFloat(String prop, float def, float min, float max) {
        String k = key(prop);
        Float fc = FLOAT_CACHE.get(k);
        if (fc != null) {
            float v = fc;
            return Math.max(min, Math.min(max, v));
        }
        String raw = rawOrSentinel(prop, k);
        if (SENTINEL_EMPTY.equals(raw)) {
            return Math.max(min, Math.min(max, def));
        }
        try {
            float v = Float.parseFloat(raw.trim());
            if (!Float.isNaN(v) && !Float.isInfinite(v)) {
                FLOAT_CACHE.put(k, v);
                return Math.max(min, Math.min(max, v));
            }
        } catch (Throwable ignored) {}
        return Math.max(min, Math.min(max, def));
    }

    static float getFloatRaw(String prop, float def) {
        String k = key(prop);
        Float fc = FLOAT_CACHE.get(k);
        if (fc != null) return fc;
        String raw = rawOrSentinel(prop, k);
        if (SENTINEL_EMPTY.equals(raw)) return def;
        try {
            float v = Float.parseFloat(raw.trim());
            if (!Float.isNaN(v) && !Float.isInfinite(v)) {
                FLOAT_CACHE.put(k, v);
                return v;
            }
        } catch (Throwable ignored) {}
        return def;
    }

    static int getInt(String prop, int def, int min, int max) {
        String k = key(prop);
        Float fc = FLOAT_CACHE.get(k);
        if (fc != null) {
            return Math.max(min, Math.min(max, Math.round(fc)));
        }
        String raw = rawOrSentinel(prop, k);
        if (SENTINEL_EMPTY.equals(raw)) {
            return Math.max(min, Math.min(max, def));
        }
        try {
            float fv = Float.parseFloat(raw.trim());
            if (!Float.isNaN(fv) && !Float.isInfinite(fv)) {
                FLOAT_CACHE.put(k, fv);
                return Math.max(min, Math.min(max, Math.round(fv)));
            }
        } catch (Throwable ignored) {}
        return Math.max(min, Math.min(max, def));
    }
}
