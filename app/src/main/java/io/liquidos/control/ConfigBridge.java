package io.liquidos.control;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

final class ConfigBridge {
    private static final String PREFIX = "persist.land.";
    private static final String TAG = "LiquidOS";
    private static final java.util.regex.Pattern KEY_PATTERN =
            java.util.regex.Pattern.compile("persist\\.land\\.[a-z0-9_]+");
    private static final java.util.regex.Pattern VAL_PATTERN =
            java.util.regex.Pattern.compile("[A-Za-z0-9._#xX-]{1,64}");

    private static boolean isValidKeyVal(String k, String v) {
        return k != null && v != null && KEY_PATTERN.matcher(k).matches() && VAL_PATTERN.matcher(v).matches();
    }

    static final String[] AREA_IDS = {
            "shade", "lockscreen", "cc", "volume", "power",
            "launcher", "widgets", "recents", "search", "sidebar",
            "dialogs", "settings", "media", "tools", "comms",
            "extras", "any"
    };

    static final String[] ALL_KEYS = buildAllKeys();

    private static String[] buildAllKeys() {
        java.util.ArrayList<String> keys = new java.util.ArrayList<>(220);
        java.util.Collections.addAll(keys,
                // Dynamic Island
                "persist.land.island_glass_enable",
                "persist.land.island_glass",
                "persist.land.island_glass_trans",
                "persist.land.island_glass_sync",
                "persist.land.island_glass_invert",
                "persist.land.island_glass_invert_hi",
                "persist.land.island_glass_invert_lo",
                "persist.land.island_glass_ct",
                "persist.land.island_glass_fps",
                "persist.land.island_glass_blur",
                "persist.land.island_glass_refr",
                "persist.land.island_glass_refr_r",
                "persist.land.island_glass_light",
                "persist.land.island_glass_light_sat",
                "persist.land.island_glass_light_w",
                "persist.land.island_glass_stroke",
                "persist.land.island_glass_music_bg",
                "persist.land.island_glass_hide_lights",
                "persist.land.island_glass_pag_unblack",
                "persist.land.island_glass_dot_black",
                "persist.land.island_glass_debug",
                // System-Wide Liquid Glass Master + Global Optics
                "persist.land.sysglass",
                "persist.land.sysglass_mode",
                "persist.land.sysglass_active_glass",
                "persist.land.sysglass_upgrade_blur",
                "persist.land.sysglass_hq_blur",
                "persist.land.sysglass_extended",
                "persist.land.sysglass_volume",
                "persist.land.sysglass_tint",
                "persist.land.sysglass_blur",
                "persist.land.sysglass_sat",
                "persist.land.sysglass_alpha",
                "persist.land.sysglass_refr",
                "persist.land.sysglass_refr_r",
                "persist.land.sysglass_light",
                "persist.land.sysglass_light_w",
                "persist.land.sysglass_light_sat",
                "persist.land.sysglass_light_angle",
                "persist.land.sysglass_disp",
                "persist.land.sysglass_disp_sat",
                "persist.land.sysglass_lens",
                "persist.land.sysglass_zero_tint",
                "persist.land.sysglass_zero_blur",
                "persist.land.sysglass_bg_blur",
                "persist.land.sysglass_bg_dim",
                "persist.land.sysglass_exposure",
                "persist.land.sysglass_contrast",
                "persist.land.sysglass_dark_floor",
                "persist.land.sysglass_glare_cut",
                "persist.land.sysglass_bg_zoom_disable",
                "persist.land.sysglass_bg_zoom_amount",
                "persist.land.sysglass_slider_opacity",
                "persist.land.sysglass_slider_lum",
                "persist.land.sysglass_slider_dark_mode",
                // Notification Center Clock & Landscape Split
                "persist.land.nc_bigclock",
                "persist.land.nc_clock_scale",
                "persist.land.nc_date_scale",
                "persist.land.nc_clock_offset",
                "persist.land.nc_clock_gap",
                "persist.land.nc_clock_alpha",
                "persist.land.nc_clock_font",
                "persist.land.nc_clock_wght",
                "persist.land.nc_sync_bar_clock",
                "persist.land.nc_land_split",
                // Status Bar Tweaks (v7.1)
                "persist.land.sb_enable",
                "persist.land.sb_clock_seconds",
                "persist.land.sb_clock_date",
                "persist.land.sb_clock_ampm",
                "persist.land.sb_clock_scale",
                "persist.land.sb_clock_bold",
                "persist.land.sb_batt_percent",
                "persist.land.sb_batt_scale",
                "persist.land.sb_batt_hide_icon",
                "persist.land.sb_batt_ios_color",
                "persist.land.sb_netspeed_hide_zero",
                "persist.land.sb_netspeed_scale",
                "persist.land.sb_carrier_hide",
                "persist.land.sb_carrier_custom",
                "persist.land.sb_hide_vpn",
                "persist.land.sb_hide_alarm",
                "persist.land.sb_hide_bt",
                "persist.land.sb_hide_nfc",
                "persist.land.sb_hide_headset",
                "persist.land.sb_hide_volte",
                "persist.land.sb_hide_location",
                "persist.land.sb_hide_work",
                "persist.land.sb_hide_dnd",
                // Quick Settings & Control Center Tweaks (v7.1)
                "persist.land.qs_enable",
                "persist.land.qs_hide_edit",
                "persist.land.qs_hide_settings",
                "persist.land.qs_hide_more",
                "persist.land.qs_hide_footer",
                "persist.land.qs_hide_tile_tips",
                "persist.land.qs_music_glass",
                "persist.land.qs_grad_alpha",
                "persist.land.qs_header_alpha",
                // Settings Entry
                "persist.land.settings_entry"
        );
        for (String a : AREA_IDS) {
            keys.add("persist.land.sysglass_area_" + a);
            keys.add("persist.land.sysglass_prof_" + a);
            keys.add("persist.land.sysglass_blur_" + a);
            keys.add("persist.land.sysglass_tint_" + a);
            keys.add("persist.land.sysglass_refr_" + a);
            keys.add("persist.land.sysglass_light_" + a);
            keys.add("persist.land.sysglass_upg_" + a);
            keys.add("persist.land.sysglass_bgdim_" + a);
            keys.add("persist.land.sysglass_exp_" + a);
            keys.add("persist.land.sysglass_darkfloor_" + a);
        }
        return keys.toArray(new String[0]);
    }

    private static volatile Runnable onStateChanged;
    private static volatile SharedPreferences remotePrefs;
    private static volatile String frameworkName = "";
    private static volatile int frameworkApi = 0;
    private static volatile boolean rootChecked = false;
    private static volatile boolean rootAvailable = false;
    private static volatile String rootProvider = "";
    private static boolean listening = false;
    private static final ConcurrentHashMap<String, String> PENDING_WRITES = new ConcurrentHashMap<>();

    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "liquidos-root-io");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final java.lang.reflect.Method SYS_PROP_GET = resolveSysPropGet();

    private static java.lang.reflect.Method resolveSysPropGet() {
        try {
            return Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class, String.class);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private ConfigBridge() {}

    static synchronized void init(Runnable callback) {
        onStateChanged = callback;
        if (!listening) {
            listening = true;
            try {
                XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
                    @Override
                    public void onServiceBind(XposedService service) {
                        try {
                            SharedPreferences rp = service.getRemotePreferences("config");
                            remotePrefs = rp;
                            frameworkName = service.getFrameworkName();
                            frameworkApi = service.getApiVersion();
                            Log.i(TAG, "LSPosed service bound: " + frameworkName + " API " + frameworkApi);
                            if (rp != null) {
                                flushPendingWrites(rp);
                                migrateSysPropsToRemoteIfEmpty(rp);
                            }
                        } catch (Throwable t) {
                            Log.w(TAG, "getRemotePreferences failed: " + t);
                        }
                        notifyUi();
                    }

                    @Override
                    public void onServiceDied(XposedService service) {
                        remotePrefs = null;
                        notifyUi();
                    }
                });
            } catch (Throwable t) {
                Log.w(TAG, "XposedServiceHelper.registerListener failed: " + t);
            }
            probeRoot(null);
        } else if (callback != null && (remotePrefs != null || rootChecked)) {
            MAIN.post(callback);
        }
    }

    static void clearListener() {
        onStateChanged = null;
    }

    private static void flushPendingWrites(SharedPreferences rp) {
        if (rp == null || PENDING_WRITES.isEmpty()) return;
        try {
            SharedPreferences.Editor ed = rp.edit();
            int flushed = 0;
            for (Map.Entry<String, String> e : PENDING_WRITES.entrySet()) {
                ed.putString(e.getKey(), e.getValue());
                flushed++;
            }
            ed.apply();
            PENDING_WRITES.clear();
            if (flushed > 0) {
                Log.i(TAG, "Flushed " + flushed + " pending settings into LSPosed RemotePreferences");
            }
        } catch (Throwable t) {
            Log.w(TAG, "flushPendingWrites failed: " + t);
        }
    }

    private static void migrateSysPropsToRemoteIfEmpty(SharedPreferences rp) {
        IO.execute(() -> {
            try {
                Map<String, ?> existing = rp.getAll();
                if (existing != null && !existing.isEmpty()) return;
                SharedPreferences.Editor ed = rp.edit();
                int migrated = 0;
                for (String k : ALL_KEYS) {
                    String v = readSysProp(k, "");
                    if (!v.isEmpty() && VAL_PATTERN.matcher(v).matches()) {
                        ed.putString(rk(k), v);
                        migrated++;
                    }
                }
                if (migrated > 0) {
                    ed.apply();
                    Log.i(TAG, "Migrated " + migrated + " existing persist.land.* settings into LSPosed RemotePreferences");
                    notifyUi();
                }
            } catch (Throwable t) {
                Log.w(TAG, "sysprop -> remote prefs migration skipped: " + t);
            }
        });
    }

    private static void notifyUi() {
        Runnable r = onStateChanged;
        if (r != null) MAIN.post(r);
    }

    static boolean isLspActive() {
        return remotePrefs != null;
    }

    static String getFrameworkInfo() {
        if (remotePrefs == null) return "Not Active";
        String name = (frameworkName == null || frameworkName.isEmpty()) ? "LSPosed" : frameworkName;
        return frameworkApi > 0 ? name + " (API " + frameworkApi + ")" : name;
    }

    static boolean isRootChecked() {
        return rootChecked;
    }

    static boolean isRootAvailable() {
        return rootAvailable;
    }

    static String getRootLabel() {
        if (!rootChecked) return "Checking...";
        if (!rootAvailable) return "Unavailable";
        return rootProvider.isEmpty() ? "Granted" : "Granted (" + rootProvider + ")";
    }

    static void probeRoot(Consumer<Boolean> cb) {
        IO.execute(() -> {
            String out = execSuOutput("id; su -v 2>/dev/null || true", 4000L);
            boolean ok = out != null && out.contains("uid=0");
            rootAvailable = ok;
            if (ok) {
                String low = out.toLowerCase(Locale.US);
                if (low.contains("kernelsu") || low.contains("ksu")) rootProvider = "KernelSU";
                else if (low.contains("apatch")) rootProvider = "APatch";
                else if (low.contains("magisk")) rootProvider = "Magisk";
                else rootProvider = "su";
            } else {
                rootProvider = "";
            }
            rootChecked = true;
            notifyUi();
            if (cb != null) MAIN.post(() -> cb.accept(ok));
        });
    }

    private static String rk(String key) {
        return key.startsWith(PREFIX) ? key.substring(PREFIX.length()) : key;
    }

    static String get(String key, String def) {
        SharedPreferences rp = remotePrefs;
        if (rp != null) {
            try {
                String v = rp.getString(rk(key), null);
                if (v != null && !v.isEmpty()) return v;
            } catch (Throwable ignored) {}
        }
        return readSysProp(key, def);
    }

    static boolean getBool(String key, boolean def) {
        String s = get(key, def ? "1" : "0").trim();
        return !("0".equals(s) || "false".equalsIgnoreCase(s));
    }

    static float getFloat(String key, float def) {
        try {
            float v = Float.parseFloat(get(key, String.valueOf(def)).trim());
            return Float.isNaN(v) ? def : v;
        } catch (Throwable ignored) {
            return def;
        }
    }

    static boolean set(String key, String value) {
        if (!isValidKeyVal(key, value)) {
            Log.w(TAG, "rejected invalid key/value: " + key + "=" + value);
            return false;
        }
        boolean wroteLsp = false;
        SharedPreferences rp = remotePrefs;
        if (rp != null) {
            try {
                rp.edit().putString(rk(key), value).apply();
                PENDING_WRITES.remove(rk(key));
                wroteLsp = true;
            } catch (Throwable t) {
                Log.w(TAG, "remote prefs write failed: " + t);
            }
        } else {
            PENDING_WRITES.put(rk(key), value);
        }
        if (rootAvailable) {
            if ("persist.land.sysglass_hq_blur".equals(key)) {
                final boolean enableHq = !("0".equals(value) || "false".equalsIgnoreCase(value));
                IO.execute(() -> execSu("setprop " + key + " " + value + "; " + buildHwuiQualityCmd(enableHq), 5000L));
                return true;
            } else if (!wroteLsp) {
                // Only fall back to su setprop when LSPosed RemotePreferences is unavailable
                IO.execute(() -> execSu("setprop " + key + " " + value, 4000L));
                return true;
            }
        }
        return wroteLsp;
    }

    static String buildHwuiQualityCmd(boolean highQuality) {
        if (highQuality) {
            return "setprop debug.hwui.vivo_blur_subsample false; "
                    + "setprop debug.hwui.vivo_npu_blur_switch 0; "
                    + "setprop debug.hwui.vivo_blur_a3_sixteenth_blur_start_radius 2.0; "
                    + "setprop debug.hwui.vivo_blur_reduce_factor 1.0; "
                    + "setprop debug.hwui.vivo_launcher_lr_downsample false; "
                    + "setprop debug.hwui.vivo_small_view_use_normalize_size false";
        } else {
            return "setprop debug.hwui.vivo_blur_subsample true; "
                    + "setprop debug.hwui.vivo_npu_blur_switch 496; "
                    + "setprop debug.hwui.vivo_blur_a3_sixteenth_blur_start_radius \"\"; "
                    + "setprop debug.hwui.vivo_blur_reduce_factor 1.0; "
                    + "setprop debug.hwui.vivo_launcher_lr_downsample false; "
                    + "setprop debug.hwui.vivo_small_view_use_normalize_size \"\"";
        }
    }

    static boolean applyBatch(Map<String, String> entries) {
        if (entries == null || entries.isEmpty()) return true;
        boolean wroteLsp = false;
        String hqBlurVal = null;
        SharedPreferences rp = remotePrefs;
        if (rp != null) {
            try {
                SharedPreferences.Editor ed = rp.edit();
                for (Map.Entry<String, String> e : entries.entrySet()) {
                    String k = e.getKey();
                    String v = e.getValue();
                    if (isValidKeyVal(k, v)) {
                        ed.putString(rk(k), v);
                        PENDING_WRITES.remove(rk(k));
                        if ("persist.land.sysglass_hq_blur".equals(k)) hqBlurVal = v;
                    }
                }
                ed.apply();
                wroteLsp = true;
            } catch (Throwable t) {
                Log.w(TAG, "batch prefs write failed: " + t);
            }
        } else {
            for (Map.Entry<String, String> e : entries.entrySet()) {
                String k = e.getKey();
                String v = e.getValue();
                if (isValidKeyVal(k, v)) {
                    PENDING_WRITES.put(rk(k), v);
                    if ("persist.land.sysglass_hq_blur".equals(k)) hqBlurVal = v;
                }
            }
        }
        if (rootAvailable) {
            if (wroteLsp) {
                if (hqBlurVal != null) {
                    final String hv = hqBlurVal;
                    final boolean enableHq = !("0".equals(hv) || "false".equalsIgnoreCase(hv));
                    IO.execute(() -> execSu("setprop persist.land.sysglass_hq_blur " + hv + "; " + buildHwuiQualityCmd(enableHq), 5000L));
                }
                return true;
            }
            StringBuilder sb = new StringBuilder(entries.size() * 44);
            for (Map.Entry<String, String> e : entries.entrySet()) {
                String k = e.getKey();
                String v = e.getValue();
                if (isValidKeyVal(k, v)) {
                    sb.append("setprop ").append(k).append(' ').append(v).append("; ");
                }
            }
            if (hqBlurVal != null) {
                boolean enableHq = !("0".equals(hqBlurVal) || "false".equalsIgnoreCase(hqBlurVal));
                sb.append(buildHwuiQualityCmd(enableHq)).append("; ");
            }
            if (sb.length() > 0) {
                final String cmd = sb.toString();
                IO.execute(() -> execSu(cmd, 6000L));
                return true;
            }
        }
        return wroteLsp;
    }

    static void restartProcess(String cmdKeys, String rootCmd, Consumer<Boolean> cb) {
        boolean sentLsp = false;
        SharedPreferences rp = remotePrefs;
        if (rp != null && cmdKeys != null && !cmdKeys.isEmpty()) {
            try {
                SharedPreferences.Editor ed = rp.edit();
                String ts = String.valueOf(System.currentTimeMillis());
                for (String k : cmdKeys.split(",")) {
                    String t = k.trim();
                    if (!t.isEmpty()) ed.putString(t, ts);
                }
                ed.apply();
                sentLsp = true;
            } catch (Throwable t) {
                Log.w(TAG, "restart via prefs failed: " + t);
            }
        }
        final boolean lspOk = sentLsp;
        if (rootAvailable && rootCmd != null && !rootCmd.isEmpty()) {
            IO.execute(() -> {
                boolean suOk = execSu(rootCmd, 5000L);
                if (cb != null) MAIN.post(() -> cb.accept(suOk || lspOk));
            });
        } else if (!lspOk) {
            IO.execute(() -> {
                boolean suOk = rootCmd != null && !rootCmd.isEmpty() && execSu(rootCmd, 5000L);
                if (cb != null) MAIN.post(() -> cb.accept(suOk));
            });
        } else if (cb != null) {
            MAIN.post(() -> cb.accept(true));
        }
    }

    static void readHookDiagnosticsAsync(Consumer<String> cb) {
        IO.execute(() -> {
            String out = execSuOutput("logcat -d -t 800 -s LiquidOS:* | tail -n 48", 4000L);
            String res;
            if (out == null || out.trim().isEmpty()) {
                res = "No LiquidOS hook logs in recent logcat buffer.\n\nMake sure:\n"
                        + "1. LiquidOS Control is enabled in LSPosed\n"
                        + "2. Scope includes SystemUI, SystemUIPlugin, Launcher, Control Center, Settings, etc.\n"
                        + "3. Tap Quick Restart Processes to reload hooked apps";
            } else {
                res = out.trim();
            }
            if (cb != null) MAIN.post(() -> cb.accept(res));
        });
    }

    static void readAnimScaleAsync(Consumer<Float> cb) {
        IO.execute(() -> {
            String out = execSuOutput("settings get global transition_animation_scale", 3000L);
            float scale = 1.0f;
            if (out != null) {
                try {
                    float v = Float.parseFloat(out.trim());
                    if (!Float.isNaN(v) && v >= 0.0f && v <= 3.0f) scale = v;
                } catch (Throwable ignored) {}
            }
            final float finalScale = scale;
            if (cb != null) MAIN.post(() -> cb.accept(finalScale));
        });
    }

    static void setAnimScaleAsync(float scale, Consumer<Boolean> cb) {
        String s = String.format(Locale.US, "%.2f", Math.max(0.0f, Math.min(2.0f, scale)));
        String cmd = "settings put global window_animation_scale " + s
                + " && settings put global transition_animation_scale " + s
                + " && settings put global animator_duration_scale " + s;
        IO.execute(() -> {
            boolean ok = execSu(cmd, 4000L);
            if (cb != null) MAIN.post(() -> cb.accept(ok));
        });
    }

    static Map<String, String> buildResetDefaults() {
        LinkedHashMap<String, String> m = new LinkedHashMap<>();
        // Dynamic Island
        m.put("persist.land.island_glass_enable", "1");
        m.put("persist.land.island_glass", "strong");
        m.put("persist.land.island_glass_trans", "1");
        m.put("persist.land.island_glass_sync", "1");
        m.put("persist.land.island_glass_invert", "1");
        m.put("persist.land.island_glass_invert_hi", "0.60");
        m.put("persist.land.island_glass_invert_lo", "0.50");
        m.put("persist.land.island_glass_ct", "2");
        m.put("persist.land.island_glass_fps", "0");
        m.put("persist.land.island_glass_blur", "0.000");
        m.put("persist.land.island_glass_refr", "-1");
        m.put("persist.land.island_glass_refr_r", "-1");
        m.put("persist.land.island_glass_light", "0.20");
        m.put("persist.land.island_glass_light_sat", "0.80");
        m.put("persist.land.island_glass_light_w", "2");
        m.put("persist.land.island_glass_stroke", "0");
        m.put("persist.land.island_glass_music_bg", "1");
        m.put("persist.land.island_glass_hide_lights", "1");
        m.put("persist.land.island_glass_pag_unblack", "1");
        m.put("persist.land.island_glass_dot_black", "1");
        m.put("persist.land.island_glass_debug", "0");
        // System-Wide Liquid Glass
        m.put("persist.land.sysglass", "1");
        m.put("persist.land.sysglass_mode", "default");
        m.put("persist.land.sysglass_active_glass", "1");
        m.put("persist.land.sysglass_upgrade_blur", "0");
        m.put("persist.land.sysglass_hq_blur", "1");
        m.put("persist.land.sysglass_extended", "1");
        m.put("persist.land.sysglass_volume", "1");
        m.put("persist.land.sysglass_tint", "1.00");
        m.put("persist.land.sysglass_blur", "1.00");
        m.put("persist.land.sysglass_sat", "1.00");
        m.put("persist.land.sysglass_alpha", "1.00");
        m.put("persist.land.sysglass_refr", "1.00");
        m.put("persist.land.sysglass_refr_r", "1.00");
        m.put("persist.land.sysglass_light", "1.00");
        m.put("persist.land.sysglass_light_w", "1.00");
        m.put("persist.land.sysglass_light_sat", "1.00");
        m.put("persist.land.sysglass_light_angle", "0");
        m.put("persist.land.sysglass_disp", "0.00");
        m.put("persist.land.sysglass_disp_sat", "1.00");
        m.put("persist.land.sysglass_lens", "0.00");
        m.put("persist.land.sysglass_zero_tint", "1.00");
        m.put("persist.land.sysglass_zero_blur", "1.00");
        m.put("persist.land.sysglass_bg_blur", "1.00");
        m.put("persist.land.sysglass_bg_dim", "0.00");
        m.put("persist.land.sysglass_exposure", "0.00");
        m.put("persist.land.sysglass_contrast", "0.00");
        m.put("persist.land.sysglass_dark_floor", "0.24");
        m.put("persist.land.sysglass_glare_cut", "0.70");
        m.put("persist.land.sysglass_bg_zoom_disable", "0");
        m.put("persist.land.sysglass_bg_zoom_amount", "0.08");
        m.put("persist.land.sysglass_slider_opacity", "0.88");
        m.put("persist.land.sysglass_slider_lum", "0.95");
        m.put("persist.land.sysglass_slider_dark_mode", "0");
        // Per-Area Controls (17 areas with Blur, Tint, Refraction, Rim Light, Frosted->Glass & Background Light/Exposure/DarkFloor)
        for (String a : AREA_IDS) {
            m.put("persist.land.sysglass_area_" + a, "1");
            m.put("persist.land.sysglass_prof_" + a, "default");
            m.put("persist.land.sysglass_blur_" + a, "1.00");
            m.put("persist.land.sysglass_tint_" + a, "1.00");
            m.put("persist.land.sysglass_refr_" + a, "1.00");
            m.put("persist.land.sysglass_light_" + a, "1.00");
            m.put("persist.land.sysglass_upg_" + a, "global");
            m.put("persist.land.sysglass_bgdim_" + a, "0.00");
            m.put("persist.land.sysglass_exp_" + a, "0.00");
            m.put("persist.land.sysglass_darkfloor_" + a, "1.00");
        }
        // Notification Center Clock & Landscape Split
        m.put("persist.land.nc_bigclock", "1");
        m.put("persist.land.nc_clock_scale", "2.00");
        m.put("persist.land.nc_date_scale", "1.00");
        m.put("persist.land.nc_clock_offset", "42");
        m.put("persist.land.nc_clock_gap", "6");
        m.put("persist.land.nc_clock_alpha", "1.00");
        m.put("persist.land.nc_clock_font", "sys");
        m.put("persist.land.nc_clock_wght", "-1");
        m.put("persist.land.nc_sync_bar_clock", "1");
        m.put("persist.land.nc_land_split", "1");
        // Status Bar Tweaks (v7.0)
        m.put("persist.land.sb_enable", "1");
        m.put("persist.land.sb_clock_seconds", "0");
        m.put("persist.land.sb_clock_date", "off");
        m.put("persist.land.sb_clock_ampm", "default");
        m.put("persist.land.sb_clock_scale", "1.00");
        m.put("persist.land.sb_clock_bold", "0");
        m.put("persist.land.sb_batt_percent", "default");
        m.put("persist.land.sb_batt_scale", "1.00");
        m.put("persist.land.sb_batt_hide_icon", "0");
        m.put("persist.land.sb_batt_ios_color", "0");
        m.put("persist.land.sb_netspeed_hide_zero", "0");
        m.put("persist.land.sb_netspeed_scale", "1.00");
        m.put("persist.land.sb_carrier_hide", "0");
        m.put("persist.land.sb_carrier_custom", "none");
        m.put("persist.land.sb_hide_vpn", "0");
        m.put("persist.land.sb_hide_alarm", "0");
        m.put("persist.land.sb_hide_bt", "0");
        m.put("persist.land.sb_hide_nfc", "0");
        m.put("persist.land.sb_hide_headset", "0");
        m.put("persist.land.sb_hide_volte", "0");
        m.put("persist.land.sb_hide_location", "0");
        m.put("persist.land.sb_hide_work", "0");
        m.put("persist.land.sb_hide_dnd", "0");
        // Quick Settings & Control Center Tweaks (v7.0)
        m.put("persist.land.qs_enable", "1");
        m.put("persist.land.qs_hide_edit", "0");
        m.put("persist.land.qs_hide_settings", "0");
        m.put("persist.land.qs_hide_more", "0");
        m.put("persist.land.qs_hide_footer", "0");
        m.put("persist.land.qs_hide_tile_tips", "0");
        m.put("persist.land.qs_music_glass", "1");
        m.put("persist.land.qs_grad_alpha", "1.00");
        m.put("persist.land.qs_header_alpha", "1.00");
        // Settings Entry
        m.put("persist.land.settings_entry", "1");
        return m;
    }

    static String exportToJson() throws Exception {
        JSONObject jo = new JSONObject();
        Map<String, String> defs = buildResetDefaults();
        for (String k : ALL_KEYS) {
            jo.put(k, get(k, defs.getOrDefault(k, "")));
        }
        return jo.toString(2);
    }

    static int importFromJson(String json) throws Exception {
        JSONObject jo = new JSONObject(json);
        LinkedHashMap<String, String> map = new LinkedHashMap<>();
        Iterator<String> it = jo.keys();
        while (it.hasNext()) {
            String k = it.next();
            String v = jo.optString(k, "");
            if (isValidKeyVal(k, v)) {
                map.put(k, v);
            }
        }
        if (!map.isEmpty() && applyBatch(map)) return map.size();
        return 0;
    }

    static File backupFile(Context ctx) {
        File dir = ctx.getExternalFilesDir(null);
        if (dir == null) dir = ctx.getFilesDir();
        return new File(dir, "liquidos_backup.json");
    }

    static boolean saveBackup(Context ctx) {
        try {
            String json = exportToJson();
            try (FileOutputStream fos = new FileOutputStream(backupFile(ctx))) {
                fos.write(json.getBytes(StandardCharsets.UTF_8));
            }
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "saveBackup failed: " + t);
            return false;
        }
    }

    static int loadBackup(Context ctx) {
        try {
            File f = backupFile(ctx);
            if (!f.isFile()) return -1;
            byte[] buf = new byte[(int) f.length()];
            try (FileInputStream fis = new FileInputStream(f)) {
                int off = 0;
                while (off < buf.length) {
                    int n = fis.read(buf, off, buf.length - off);
                    if (n < 0) break;
                    off += n;
                }
            }
            return importFromJson(new String(buf, StandardCharsets.UTF_8));
        } catch (Throwable t) {
            Log.w(TAG, "loadBackup failed: " + t);
            return -2;
        }
    }

    private static String readSysProp(String key, String def) {
        if (SYS_PROP_GET == null) return def;
        try {
            String v = (String) SYS_PROP_GET.invoke(null, key, def);
            return (v != null && !v.isEmpty()) ? v : def;
        } catch (Throwable ignored) {
            return def;
        }
    }

    private static boolean execSu(String cmd, long timeoutMs) {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
            if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                p.destroyForcibly();
                return false;
            }
            return p.exitValue() == 0;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (p != null) {
                try { p.destroy(); } catch (Throwable ignored) {}
            }
        }
    }

    private static String execSuOutput(String cmd, long timeoutMs) {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
            final Process proc = p;
            final StringBuilder sb = new StringBuilder();
            Thread reader = new Thread(() -> {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        sb.append(line).append('\n');
                    }
                } catch (Throwable ignored) {}
            }, "liquidos-su-drain");
            reader.setDaemon(true);
            reader.start();
            if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                p.destroyForcibly();
                reader.join(250L);
                return null;
            }
            reader.join(400L);
            return sb.toString();
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (p != null) {
                try { p.destroy(); } catch (Throwable ignored) {}
            }
        }
    }
}
