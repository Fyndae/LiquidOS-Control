package io.liquidos.control

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.Locale

data class FontItem(val value: String, val label: String)

data class SystemAreaSpec(
    val id: String,
    val title: String,
    val subtitle: String,
    val group: String
)

@Stable
class LiquidState(private val appContext: Context) {

    var isLspActive by mutableStateOf(false)
        private set
    var frameworkInfo by mutableStateOf("Not Active")
        private set
    var isRootChecked by mutableStateOf(false)
        private set
    var isRootAvailable by mutableStateOf(false)
        private set
    var rootLabel by mutableStateOf("Checking...")
        private set
    var animScale by mutableFloatStateOf(1.0f)
        private set
    var isLauncherHidden by mutableStateOf(false)
        private set
    var revision by mutableIntStateOf(0)
        private set
    var fonts by mutableStateOf<List<FontItem>>(BUILTIN_FONTS)
        private set
    private var fontsScanned = false

    private val cache = mutableStateMapOf<String, String>()
    private val lastWriteAt = HashMap<String, Long>()
    private val fontCache = HashMap<String, Typeface?>()

    init {
        // Seed defaults immediately so initial Compose frames never mutate SnapshotStateMap during composition
        try {
            val defs = ConfigBridge.buildResetDefaults()
            for ((k, v) in defs) {
                cache[k] = v
            }
        } catch (_: Throwable) {}
    }

    companion object {
        private const val LAUNCHER_ALIAS = "io.liquidos.control.LauncherAlias"
        private val FONT_NAME_REGEX = Regex("[A-Za-z0-9_.-]+")

        private val BUILTIN_FONTS: List<FontItem> = listOf(
            FontItem("sys", "System Default"),
            FontItem("lock", "Follow Lock"),
            FontItem("vivoSansClockVF", "Clock Regular"),
            FontItem("vivoSansClock-Bold", "Clock Bold"),
            FontItem("vivoSansClock-Light", "Clock Light"),
            FontItem("vivoSansClockHAVF-OS7", "HA OS7"),
            FontItem("vivoSansClockHASerifVF-OS7", "HA Serif"),
            FontItem("vivoSansClockHASquareVF", "HA Square"),
            FontItem("vivoSansClockRoundedVF", "Rounded"),
            FontItem("vivoSansClockSerifVF", "Serif"),
            FontItem("vivoSansClockSlabVF", "Bold Serif"),
            FontItem("vivoSansClockStencilVF", "Stencil"),
            FontItem("vivoSansClockInlineVF", "Inline"),
            FontItem("vivoSansClockSilkVF", "Silk"),
            FontItem("vivoSansCondVF", "Condensed"),
            FontItem("vivoSansCompVF", "Compact")
        )

        val SYSTEM_AREAS: List<SystemAreaSpec> = listOf(
            // System UI & Overlays
            SystemAreaSpec("shade", "Notification Shade", "Notifications, shade cards & header (com.android.systemui)", "System UI & Overlays"),
            SystemAreaSpec("lockscreen", "Lock Screen, AOD & Biometrics", "Keyguard, Bouncer, FingerprintUI, FaceUI, NightPearl & Magazine", "System UI & Overlays"),
            SystemAreaSpec("cc", "Control Center & Quick Settings", "UpSlide tiles, brightness/volume sliders & QS detail cards", "System UI & Overlays"),
            SystemAreaSpec("volume", "Volume Panel & Side Slider", "Floating hardware volume bar & expanded sound panel", "System UI & Overlays"),
            SystemAreaSpec("power", "Power Menu & System Dialogs", "GlobalActions, shutdown & SystemUI alert dialogs", "System UI & Overlays"),
            // Home, Widgets & Multitasking
            SystemAreaSpec("launcher", "Home Launcher & Folders", "OriginOS Launcher, folders, dock & Privacy Launcher", "Home, Widgets & Multitasking"),
            SystemAreaSpec("widgets", "Origin Widgets & Smart Cards", "SuperCard, Music Mix, PhotoFrame, QuickFunction & AI Widgets", "Home, Widgets & Multitasking"),
            SystemAreaSpec("recents", "Recents & Task Switcher", "QuickstepPlugin recent apps switcher & cards", "Home, Widgets & Multitasking"),
            SystemAreaSpec("search", "Global Search & HiBoard", "OriginOS Global Search & negative-one HiBoard feed", "Home, Widgets & Multitasking"),
            SystemAreaSpec("sidebar", "Smart Sidebar, Freeform & Mini", "SmartMultiWindow, Floating Ball, DragDrop, MiniScreen, Hover & SmartShot", "Home, Widgets & Multitasking"),
            // Core System Apps
            SystemAreaSpec("dialogs", "Share, Permissions & Popups", "Share sheet, IntentResolver, Installer, Permissions, Credential & FrameworkUI", "Core System Apps"),
            SystemAreaSpec("settings", "Settings, Themes & Connect Center", "Settings, SafeCenter, Themes, Connect Center, Account & Updater", "Core System Apps"),
            SystemAreaSpec("media", "Gallery, Camera, Player & Music", "Gallery, Camera, Music, Video Player, Sound Recorder & AudioFX", "Core System Apps"),
            SystemAreaSpec("tools", "Clock, Notes, Files & Browser", "Clock, Notes, File Manager, DocumentsUI, Calculator, Weather, Calendar, Compass & Browser", "Core System Apps"),
            SystemAreaSpec("comms", "Phone, Contacts, Messages & Store", "Contacts, Messages, InCallUI & OriginOS App Store", "Core System Apps"),
            // Extras & Third-Party
            SystemAreaSpec("extras", "Keyboard, TWS & AI", "Jovi IME, TWS popups, Jovi Assistant & Copilot", "Extras & Third-Party"),
            SystemAreaSpec("any", "Other Scoped Apps", "Any additional app you enable in LSPosed scope", "Extras & Third-Party")
        )
    }

    fun start() {
        ConfigBridge.init {
            val wasActive = isLspActive
            refreshBridgeStatus()
            if (!wasActive && isLspActive) {
                reloadAll()
            }
        }
        refreshBridgeStatus()
        refreshLauncherHidden()
        reloadAll()
        if (!fontsScanned) {
            fontsScanned = true
            ConfigBridge.runAsync {
                val discovered = discoverFonts()
                ConfigBridge.postMain { fonts = discovered }
            }
        }
        ConfigBridge.readAnimScaleAsync { s -> animScale = s }
    }

    fun stop() {
        ConfigBridge.clearListener()
    }

    fun refreshBridgeStatus() {
        isLspActive = ConfigBridge.isLspActive()
        frameworkInfo = ConfigBridge.getFrameworkInfo()
        isRootChecked = ConfigBridge.isRootChecked()
        isRootAvailable = ConfigBridge.isRootAvailable()
        rootLabel = ConfigBridge.getRootLabel()
    }

    fun refreshLauncherHidden() {
        try {
            val cn = ComponentName(appContext.packageName, LAUNCHER_ALIAS)
            val st = appContext.packageManager.getComponentEnabledSetting(cn)
            isLauncherHidden = (st == PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
        } catch (_: Throwable) {
            isLauncherHidden = false
        }
    }

    fun toggleLauncherHidden(hide: Boolean) {
        try {
            if (hide) {
                // Ensure the Settings -> LiquidOS Tweaks entry stays enabled so the user always has access
                setBool("persist.land.settings_entry", true)
            }
            val cn = ComponentName(appContext.packageName, LAUNCHER_ALIAS)
            val newState = if (hide) {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            }
            appContext.packageManager.setComponentEnabledSetting(
                cn,
                newState,
                PackageManager.DONT_KILL_APP
            )
            isLauncherHidden = hide
            toast(
                if (hide) "Launcher icon hidden — open via Settings → LiquidOS Tweaks"
                else "Launcher icon restored to home screen"
            )
        } catch (t: Throwable) {
            toast("Failed to toggle launcher icon: ${t.message}")
        }
    }

    fun recheckRoot() {
        ConfigBridge.probeRoot { ok ->
            refreshBridgeStatus()
            toast(if (ok) "Root access verified" else "Root unavailable")
        }
    }

    fun reloadAll() {
        ConfigBridge.readAllSnapshotAsync { snap ->
            var changed = false
            for ((k, v) in snap) {
                if (cache[k] != v) {
                    cache[k] = v
                    changed = true
                }
            }
            if (changed) revision++
        }
    }

    fun getString(key: String, def: String): String {
        val cached = cache[key]
        return if (!cached.isNullOrEmpty()) cached else def
    }

    fun getBool(key: String, def: Boolean): Boolean {
        val s = getString(key, if (def) "1" else "0").trim()
        return !(s == "0" || s.equals("false", ignoreCase = true))
    }

    fun getFloat(key: String, def: Float): Float {
        val v = getString(key, def.toString()).trim().toFloatOrNull()
        return if (v == null || v.isNaN()) def else v
    }

    fun setBool(key: String, value: Boolean): Boolean {
        val str = if (value) "1" else "0"
        cache[key] = str
        val ok = ConfigBridge.set(key, str)
        if (!ok) {
            cache[key] = if (value) "0" else "1"
            toast("Write failed: LSPosed or Root required")
        }
        return ok
    }

    fun setString(key: String, value: String): Boolean {
        val prev = cache[key]
        cache[key] = value
        val ok = ConfigBridge.set(key, value)
        if (!ok) {
            if (prev != null) cache[key] = prev
            toast("Write failed: LSPosed or Root required")
        }
        return ok
    }

    fun setSliderValue(key: String, value: String, isFinal: Boolean) {
        cache[key] = value
        val now = SystemClock.uptimeMillis()
        val last = lastWriteAt[key] ?: 0L
        if (isFinal || (isLspActive && now - last >= 35L)) {
            lastWriteAt[key] = now
            if (!ConfigBridge.set(key, value) && isFinal) {
                toast("Write failed: LSPosed or Root required")
            }
        }
    }

    fun applyBatch(entries: Map<String, String>, successMsg: String) {
        if (!ConfigBridge.applyBatch(entries)) {
            toast("Failed: LSPosed or Root required")
            return
        }
        for ((k, v) in entries) {
            cache[k] = v
        }
        revision++
        toast(successMsg)
    }

    fun setAllAreasEnabled(enabled: Boolean) {
        val map = LinkedHashMap<String, String>()
        val flag = if (enabled) "1" else "0"
        for (a in SYSTEM_AREAS) {
            map["persist.land.sysglass_area_${a.id}"] = flag
        }
        applyBatch(map, if (enabled) "Enabled Liquid Glass in all ${SYSTEM_AREAS.size} system areas" else "Paused all system areas")
    }

    fun setAllAreasProfile(profile: String) {
        val norm = if (profile == "kyant") "liquid" else profile
        val map = LinkedHashMap<String, String>()
        for (a in SYSTEM_AREAS) {
            map["persist.land.sysglass_prof_${a.id}"] = norm
        }
        val label = when (norm) {
            "realistic" -> "Realistic"
            "liquid" -> "Liquid Glass"
            "frosted" -> "Frosted"
            else -> "Default"
        }
        applyBatch(map, "All ${SYSTEM_AREAS.size} areas set to $label")
    }

    fun resetAreaTuning(areaId: String, title: String) {
        applyBatch(
            linkedMapOf(
                "persist.land.sysglass_prof_$areaId" to "default",
                "persist.land.sysglass_blur_$areaId" to "1.00",
                "persist.land.sysglass_tint_$areaId" to "1.00",
                "persist.land.sysglass_refr_$areaId" to "1.00",
                "persist.land.sysglass_light_$areaId" to "1.00",
                "persist.land.sysglass_upg_$areaId" to "global",
                "persist.land.sysglass_bgdim_$areaId" to "0.00",
                "persist.land.sysglass_exp_$areaId" to "0.00",
                "persist.land.sysglass_darkfloor_$areaId" to "1.00"
            ),
            "Reset $title blur, glass & light tuning"
        )
    }

    fun applyLightPresetCrystal() {
        applyBatch(
            linkedMapOf(
                "persist.land.sysglass_bg_dim" to "0.00",
                "persist.land.sysglass_exposure" to "0.00",
                "persist.land.sysglass_contrast" to "0.00",
                "persist.land.sysglass_dark_floor" to "0.00",
                "persist.land.sysglass_glare_cut" to "0.50"
            ),
            "Applied Crystal Clear light balance"
        )
    }

    fun applyLightPresetBalanced() {
        applyBatch(
            linkedMapOf(
                "persist.land.sysglass_bg_dim" to "-0.15",
                "persist.land.sysglass_exposure" to "0.00",
                "persist.land.sysglass_contrast" to "0.00",
                "persist.land.sysglass_dark_floor" to "0.22",
                "persist.land.sysglass_glare_cut" to "0.75"
            ),
            "Applied Balanced light & contrast"
        )
    }

    fun applyLightPresetDimBright() {
        applyBatch(
            linkedMapOf(
                "persist.land.sysglass_bg_dim" to "-0.35",
                "persist.land.sysglass_exposure" to "-0.18",
                "persist.land.sysglass_contrast" to "-0.08",
                "persist.land.sysglass_dark_floor" to "0.30",
                "persist.land.sysglass_glare_cut" to "0.95"
            ),
            "Applied Bright-BG Dimming shield"
        )
    }

    private fun withGlobalAreaProfiles(entries: LinkedHashMap<String, String>): LinkedHashMap<String, String> {
        // Ensure all 17 areas follow the active global Glass Style Mode & sliders immediately
        for (a in SYSTEM_AREAS) {
            entries["persist.land.sysglass_prof_${a.id}"] = "default"
        }
        return entries
    }

    fun applyModeDefault() {
        applyBatch(
            withGlobalAreaProfiles(linkedMapOf(
                "persist.land.sysglass" to "1",
                "persist.land.sysglass_mode" to "default",
                "persist.land.sysglass_tint" to "1.00",
                "persist.land.sysglass_blur" to "1.00",
                "persist.land.sysglass_sat" to "1.00",
                "persist.land.sysglass_alpha" to "1.00",
                "persist.land.sysglass_refr" to "1.00",
                "persist.land.sysglass_refr_r" to "1.00",
                "persist.land.sysglass_light" to "1.00",
                "persist.land.sysglass_light_w" to "1.00",
                "persist.land.sysglass_light_sat" to "1.00",
                "persist.land.sysglass_light_angle" to "0",
                "persist.land.sysglass_disp" to "0.00",
                "persist.land.sysglass_disp_sat" to "1.00",
                "persist.land.sysglass_lens" to "0.00",
                "persist.land.sysglass_zero_tint" to "1.00",
                "persist.land.sysglass_zero_blur" to "1.00",
                "persist.land.sysglass_bg_blur" to "1.00",
                "persist.land.sysglass_slider_opacity" to "0.92",
                "persist.land.sysglass_slider_lum" to "0.98",
                "persist.land.sysglass_slider_dark_mode" to "0",
                "persist.land.sysglass_bg_dim" to "0.00",
                "persist.land.sysglass_exposure" to "0.00",
                "persist.land.sysglass_contrast" to "0.00",
                "persist.land.sysglass_dark_floor" to "0.24",
                "persist.land.sysglass_glare_cut" to "0.70",
                "persist.land.island_glass_enable" to "1",
                "persist.land.island_glass" to "strong",
                "persist.land.island_glass_blur" to "0.004",
                "persist.land.island_glass_refr" to "120",
                "persist.land.island_glass_refr_r" to "32",
                "persist.land.island_glass_light" to "0.20",
                "persist.land.island_glass_light_sat" to "0.80",
                "persist.land.island_glass_light_w" to "2",
                "persist.land.island_glass_stroke" to "0"
            )),
            "Applied Default mode"
        )
    }

    fun applyModeRealistic() {
        applyBatch(
            withGlobalAreaProfiles(linkedMapOf(
                "persist.land.sysglass" to "1",
                "persist.land.sysglass_mode" to "realistic",
                "persist.land.sysglass_tint" to "0.65",
                "persist.land.sysglass_blur" to "0.72",
                "persist.land.sysglass_sat" to "1.15",
                "persist.land.sysglass_alpha" to "1.00",
                "persist.land.sysglass_refr" to "1.20",
                "persist.land.sysglass_refr_r" to "1.08",
                "persist.land.sysglass_light" to "1.18",
                "persist.land.sysglass_light_w" to "1.00",
                "persist.land.sysglass_light_sat" to "1.05",
                "persist.land.sysglass_light_angle" to "0",
                "persist.land.sysglass_disp" to "0.05",
                "persist.land.sysglass_disp_sat" to "0.90",
                "persist.land.sysglass_lens" to "0.00",
                "persist.land.sysglass_zero_tint" to "0.82",
                "persist.land.sysglass_zero_blur" to "0.85",
                "persist.land.sysglass_bg_blur" to "0.90",
                "persist.land.sysglass_slider_opacity" to "0.92",
                "persist.land.sysglass_slider_lum" to "0.98",
                "persist.land.sysglass_slider_dark_mode" to "0",
                "persist.land.sysglass_bg_dim" to "0.00",
                "persist.land.sysglass_exposure" to "0.00",
                "persist.land.sysglass_contrast" to "0.00",
                "persist.land.sysglass_dark_floor" to "0.22",
                "persist.land.sysglass_glare_cut" to "0.70",
                "persist.land.island_glass_enable" to "1",
                "persist.land.island_glass" to "strong",
                "persist.land.island_glass_blur" to "0.006",
                "persist.land.island_glass_refr" to "132",
                "persist.land.island_glass_refr_r" to "32",
                "persist.land.island_glass_light" to "0.24",
                "persist.land.island_glass_light_sat" to "0.75",
                "persist.land.island_glass_light_w" to "2",
                "persist.land.island_glass_stroke" to "0"
            )),
            "Applied Realistic glass mode"
        )
    }

    fun applyModeLiquidGlass() {
        applyBatch(
            withGlobalAreaProfiles(linkedMapOf(
                "persist.land.sysglass" to "1",
                "persist.land.sysglass_mode" to "liquid",
                "persist.land.sysglass_hq_blur" to "1",
                "persist.land.sysglass_tint" to "0.48",
                "persist.land.sysglass_blur" to "0.55",
                "persist.land.sysglass_sat" to "1.30",
                "persist.land.sysglass_alpha" to "1.00",
                "persist.land.sysglass_refr" to "1.22",
                "persist.land.sysglass_refr_r" to "1.05",
                "persist.land.sysglass_light" to "1.24",
                "persist.land.sysglass_light_w" to "1.00",
                "persist.land.sysglass_light_sat" to "1.08",
                "persist.land.sysglass_light_angle" to "0",
                "persist.land.sysglass_disp" to "0.08",
                "persist.land.sysglass_disp_sat" to "1.10",
                "persist.land.sysglass_lens" to "0.00",
                "persist.land.sysglass_zero_tint" to "0.86",
                "persist.land.sysglass_zero_blur" to "0.85",
                "persist.land.sysglass_bg_blur" to "0.85",
                "persist.land.sysglass_slider_opacity" to "0.90",
                "persist.land.sysglass_slider_lum" to "0.98",
                "persist.land.sysglass_slider_dark_mode" to "0",
                "persist.land.sysglass_bg_dim" to "-0.06",
                "persist.land.sysglass_exposure" to "0.00",
                "persist.land.sysglass_contrast" to "0.00",
                "persist.land.sysglass_dark_floor" to "0.14",
                "persist.land.sysglass_glare_cut" to "0.50",
                "persist.land.island_glass_enable" to "1",
                "persist.land.island_glass" to "strong",
                "persist.land.island_glass_blur" to "0.004",
                "persist.land.island_glass_refr" to "135",
                "persist.land.island_glass_refr_r" to "32",
                "persist.land.island_glass_light" to "0.30",
                "persist.land.island_glass_light_sat" to "0.85",
                "persist.land.island_glass_light_w" to "2",
                "persist.land.island_glass_stroke" to "0",
                "persist.land.island_glass_invert" to "1"
            )),
            "Applied High-Res Liquid Glass mode"
        )
    }

    fun applyModeFrosted() {
        applyBatch(
            withGlobalAreaProfiles(linkedMapOf(
                "persist.land.sysglass" to "1",
                "persist.land.sysglass_mode" to "frosted",
                "persist.land.sysglass_tint" to "1.12",
                "persist.land.sysglass_blur" to "1.55",
                "persist.land.sysglass_sat" to "1.10",
                "persist.land.sysglass_alpha" to "1.00",
                "persist.land.sysglass_refr" to "0.75",
                "persist.land.sysglass_refr_r" to "0.85",
                "persist.land.sysglass_light" to "0.90",
                "persist.land.sysglass_light_w" to "1.00",
                "persist.land.sysglass_light_sat" to "0.95",
                "persist.land.sysglass_light_angle" to "0",
                "persist.land.sysglass_disp" to "0.00",
                "persist.land.sysglass_disp_sat" to "1.00",
                "persist.land.sysglass_lens" to "0.00",
                "persist.land.sysglass_zero_tint" to "1.08",
                "persist.land.sysglass_zero_blur" to "1.40",
                "persist.land.sysglass_bg_blur" to "1.35",
                "persist.land.sysglass_slider_opacity" to "0.92",
                "persist.land.sysglass_slider_lum" to "0.96",
                "persist.land.sysglass_slider_dark_mode" to "0",
                "persist.land.sysglass_bg_dim" to "-0.10",
                "persist.land.sysglass_exposure" to "0.00",
                "persist.land.sysglass_contrast" to "0.00",
                "persist.land.sysglass_dark_floor" to "0.32",
                "persist.land.sysglass_glare_cut" to "0.80",
                "persist.land.island_glass_enable" to "1",
                "persist.land.island_glass" to "strong",
                "persist.land.island_glass_blur" to "0.075",
                "persist.land.island_glass_refr" to "80",
                "persist.land.island_glass_refr_r" to "24",
                "persist.land.island_glass_light" to "0.20",
                "persist.land.island_glass_stroke" to "0x1EFFFFFF"
            )),
            "Applied Frosted mode"
        )
    }

    fun applyGlassMode(mode: String) {
        when (mode) {
            "realistic" -> applyModeRealistic()
            "liquid", "kyant" -> applyModeLiquidGlass()
            "frosted" -> applyModeFrosted()
            else -> applyModeDefault()
        }
    }

    fun resetToStock() {
        applyBatch(ConfigBridge.buildResetDefaults(), "Reset all settings to stock defaults")
    }

    fun restartProcess(cmdKey: String, rootCmd: String, label: String) {
        ConfigBridge.restartProcess(cmdKey, rootCmd) { ok ->
            toast(if (ok) "$label restarted" else "Failed to restart $label (LSPosed or Root required)")
        }
    }

    fun setSystemAnimScale(scale: Float) {
        animScale = scale
        ConfigBridge.setAnimScaleAsync(scale) { ok ->
            val msg = if (ok) {
                String.format(Locale.US, "Animation speed set to %.2fx", scale)
            } else {
                "Root access required for system animation speed"
            }
            toast(msg)
        }
    }

    fun backupConfig() {
        ConfigBridge.runAsync {
            val savedPath = ConfigBridge.saveBackupWithPath(appContext)
            ConfigBridge.postMain {
                toast(if (savedPath != null) "Saved $savedPath" else "Failed to save backup")
            }
        }
    }

    fun restoreConfig() {
        ConfigBridge.runAsync {
            val n = ConfigBridge.loadBackup(appContext)
            ConfigBridge.postMain {
                when {
                    n > 0 -> {
                        reloadAll()
                        toast("Restored $n settings in real time")
                    }
                    n == -1 -> toast("No backup file found in Downloads or app storage")
                    else -> toast("Restore failed")
                }
            }
        }
    }

    fun loadPreviewFace(name: String, weight: Int = -1): Typeface? {
        if (name == "sys" || name == "lock" || !FONT_NAME_REGEX.matches(name)) return null
        val key = "$name@$weight"
        if (fontCache.containsKey(key)) return fontCache[key]
        var f = File("/system/fonts/" + if (name.endsWith(".ttf") || name.endsWith(".otf")) name else "$name.ttf")
        if (!f.isFile && !name.endsWith(".otf")) {
            val alt = File("/system/fonts/$name.otf")
            if (alt.isFile) f = alt
        }
        val tf = try {
            if (f.isFile) {
                val b = Typeface.Builder(f)
                if (weight in 100..900) b.setFontVariationSettings("'wght' $weight")
                b.build()
            } else null
        } catch (_: Throwable) {
            null
        }
        fontCache[key] = tf
        return tf
    }

    private fun discoverFonts(): List<FontItem> {
        val list = BUILTIN_FONTS.toMutableList()
        val seen = list.mapTo(HashSet()) { it.value }
        try {
            val files = File("/system/fonts").listFiles()?.sortedBy { it.name } ?: return list
            for (file in files) {
                val n = file.name
                if (!n.endsWith(".ttf") && !n.endsWith(".otf")) continue
                val base = n.substring(0, n.length - 4)
                if (seen.contains(base) || !FONT_NAME_REGEX.matches(base)) continue
                val low = base.lowercase(Locale.US)
                if (low.contains("clock") || low.contains("vivosans")) {
                    val clean = base.replace("vivoSans", "").replace("Clock", "").replace("VF", "").trim()
                    list.add(FontItem(base, clean.ifEmpty { base }))
                    seen.add(base)
                }
            }
        } catch (_: Throwable) {}
        return list
    }

    fun toast(msg: String) {
        Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show()
    }
}
