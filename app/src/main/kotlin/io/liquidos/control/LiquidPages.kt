package io.liquidos.control

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.SuperDialog
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.util.Locale
import kotlin.math.roundToInt

@Composable
private fun LiquidScreen(
    title: String,
    onRefreshClick: () -> Unit,
    content: LazyListScope.() -> Unit
) {
    val isDark = LocalIsDark.current
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LiquidPalette.screenBg(isDark))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, top = topInset + 14.dp, end = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                color = LiquidPalette.title(isDark),
                fontSize = 23.sp,
                fontWeight = FontWeight.SemiBold
            )
            IconButton(onClick = onRefreshClick) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Quick Restart",
                    modifier = Modifier.size(23.dp),
                    tint = LiquidPalette.title(isDark).copy(alpha = 0.85f)
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .scrollEndHaptic()
                .overScrollVertical(),
            contentPadding = PaddingValues(top = 6.dp, bottom = bottomInset + 140.dp),
            content = content
        )
    }
}

@Composable
private fun SubtleFooter(text: String) {
    val isDark = LocalIsDark.current
    Text(
        text = text,
        color = LiquidPalette.summary(isDark),
        fontSize = 12.5.sp,
        lineHeight = 17.sp,
        modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp)
    )
}

/**
 * Merged Dynamic Island & Shade Clock page.
 */
@Composable
fun IslandPage(
    state: LiquidState,
    onOpenRestartDialog: () -> Unit
) {
    val isDark = LocalIsDark.current
    val accent = LiquidPalette.accent(isDark)
    var subTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Dynamic Island, 1 = Shade Clock
    val showFontDialog = remember { mutableStateOf(false) }
    val currentFont = state.getString("persist.land.nc_clock_font", "sys")
    val fontLabel = state.fonts.firstOrNull { it.value == currentFont }?.label ?: currentFont

    LiquidScreen("Island & Clock", onOpenRestartDialog) {
        item(key = "island_clock_switcher") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(LiquidPalette.cardBg(isDark))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("Dynamic Island", "Shade Clock").forEachIndexed { idx, label ->
                    val sel = subTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (sel) accent else Color.Transparent)
                            .clickable { subTab = idx }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (sel) Color.White else LiquidPalette.title(isDark).copy(alpha = 0.78f),
                            fontSize = 13.5.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium
                        )
                    }
                }
            }
        }

        if (subTab == 0) {
            item(key = "island_core") {
                SettingsGroupCard {
                    LiquidToggleRow(
                        state = state,
                        key = "persist.land.island_glass_enable",
                        defaultValue = true,
                        title = "Liquid Glass Capsule",
                        summary = "Apply OriginOS 7 liquid glass material to the Dynamic Island capsule in real time",
                        showDivider = false
                    )
                    LiquidSegmentedRow(
                        state = state,
                        key = "persist.land.island_glass",
                        defaultValue = "strong",
                        title = "Material Style",
                        summary = "Follows system light and dark mode automatically",
                        values = listOf("strong", "medium", "folder"),
                        labels = listOf("Strong", "Medium", "T0 Folder")
                    )
                    LiquidToggleRow(
                        state = state,
                        key = "persist.land.island_glass_trans",
                        defaultValue = true,
                        title = "Keep Glass in Transitions",
                        summary = "Preserve glass material when opening or collapsing apps into the island"
                    )
                    LiquidToggleRow(
                        state = state,
                        key = "persist.land.island_glass_sync",
                        defaultValue = true,
                        title = "Frame-by-Frame Region Sync",
                        summary = "Synchronize material bounds every frame during interpolation animations"
                    )
                }
            }

            item(key = "island_optics") {
                SectionHeader("Optical Tuning")
                SettingsGroupCard {
                    LiquidSliderRow(
                        state = state,
                        key = "persist.land.island_glass_blur",
                        defaultValue = 0.004f,
                        valueRange = 0.0f..0.25f,
                        title = "Blur Radius",
                        summary = "Low values give clear glass; raise for frosted depth",
                        valueFormatter = { String.format(Locale.US, "%.3f", it) },
                        propFormatter = { String.format(Locale.US, "%.3f", it) },
                        showDivider = false
                    )
                    LiquidSliderRow(
                        state = state,
                        key = "persist.land.island_glass_refr",
                        defaultValue = 120f,
                        valueRange = 0f..200f,
                        title = "Refraction Intensity",
                        summary = "Edge bending displacement in pixels",
                        valueFormatter = { "${it.roundToInt()} px" },
                        propFormatter = { "${it.roundToInt()}" }
                    )
                    LiquidSliderRow(
                        state = state,
                        key = "persist.land.island_glass_refr_r",
                        defaultValue = 32f,
                        valueRange = 0f..64f,
                        title = "Refraction Edge Width",
                        summary = "Distance from capsule border where refraction bends light",
                        valueFormatter = { "${it.roundToInt()} px" },
                        propFormatter = { "${it.roundToInt()}" }
                    )
                    LiquidSliderRow(
                        state = state,
                        key = "persist.land.island_glass_light",
                        defaultValue = 0.20f,
                        valueRange = 0.0f..0.9f,
                        title = "Edge Rim Highlight",
                        summary = "Specular inner stroke brightness around the glass capsule",
                        valueFormatter = { "${(it * 100).roundToInt()}%" },
                        propFormatter = { String.format(Locale.US, "%.2f", it) }
                    )
                    LiquidSliderRow(
                        state = state,
                        key = "persist.land.island_glass_light_sat",
                        defaultValue = 0.80f,
                        valueRange = 0.0f..1.0f,
                        title = "Rim Color Saturation",
                        summary = "Blend background wallpaper tint into the rim light",
                        valueFormatter = { "${(it * 100).roundToInt()}%" },
                        propFormatter = { String.format(Locale.US, "%.2f", it) }
                    )
                    LiquidSliderRow(
                        state = state,
                        key = "persist.land.island_glass_light_w",
                        defaultValue = 2f,
                        valueRange = 0f..6f,
                        title = "Rim Stroke Thickness",
                        valueFormatter = { "${it.roundToInt()} px" },
                        propFormatter = { "${it.roundToInt()}" }
                    )
                    LiquidSegmentedRow(
                        state = state,
                        key = "persist.land.island_glass_stroke",
                        defaultValue = "0",
                        title = "Outer Border Stroke",
                        values = listOf("0", "0x12FFFFFF", "0x1EFFFFFF", "0x26FFFFFF"),
                        labels = listOf("None", "Subtle", "Soft", "Stock")
                    )
                }
            }

            item(key = "island_contrast") {
                SectionHeader("Adaptive Contrast")
                SettingsGroupCard {
                    LiquidToggleRow(
                        state = state,
                        key = "persist.land.island_glass_invert",
                        defaultValue = true,
                        title = "Auto-Invert Text on Light BG",
                        summary = "Sample wallpaper luminance behind the capsule and invert white text when bright",
                        showDivider = false
                    )
                    LiquidSliderRow(
                        state = state,
                        key = "persist.land.island_glass_invert_hi",
                        defaultValue = 0.60f,
                        valueRange = 0.30f..0.90f,
                        title = "Bright Trigger Threshold",
                        valueFormatter = { String.format(Locale.US, "%.2f", it) },
                        propFormatter = { String.format(Locale.US, "%.2f", it) }
                    )
                    LiquidSliderRow(
                        state = state,
                        key = "persist.land.island_glass_invert_lo",
                        defaultValue = 0.50f,
                        valueRange = 0.20f..0.85f,
                        title = "Dark Restore Threshold",
                        valueFormatter = { String.format(Locale.US, "%.2f", it) },
                        propFormatter = { String.format(Locale.US, "%.2f", it) }
                    )
                }
            }

            item(key = "island_advanced") {
                SectionHeader("Visual Fixes & Rendering")
                SettingsGroupCard {
                    LiquidToggleRow(
                        state = state,
                        key = "persist.land.island_glass_music_bg",
                        defaultValue = true,
                        title = "Clear Music Card Black Backdrop",
                        showDivider = false
                    )
                    LiquidToggleRow(
                        state = state,
                        key = "persist.land.island_glass_hide_lights",
                        defaultValue = true,
                        title = "Hide Opaque Effect Glow Layers"
                    )
                    LiquidToggleRow(
                        state = state,
                        key = "persist.land.island_glass_pag_unblack",
                        defaultValue = true,
                        title = "AGSL Unblack Charging Animations",
                        summary = "Remove solid black background from PAG capsule animations"
                    )
                    LiquidToggleRow(
                        state = state,
                        key = "persist.land.island_glass_dot_black",
                        defaultValue = true,
                        title = "Hide Glass on Camera Dot",
                        summary = "Keep the tiny camera punch-hole dot solid black"
                    )
                    LiquidSegmentedRow(
                        state = state,
                        key = "persist.land.island_glass_ct",
                        defaultValue = "2",
                        title = "Material Content Type",
                        values = listOf("0", "1", "2"),
                        labels = listOf("Window (0)", "View (1)", "Hybrid (2)")
                    )
                    LiquidSegmentedRow(
                        state = state,
                        key = "persist.land.island_glass_fps",
                        defaultValue = "0",
                        title = "Backdrop Refresh Rate",
                        values = listOf("0", "60", "90", "120", "144"),
                        labels = listOf("Auto", "60", "90", "120", "144")
                    )
                }
                SubtleFooter("Changes sync live via LSPosed RemotePreferences. Tap the top-right refresh button if you toggle the master Dynamic Island switch.")
            }
        } else {
            item(key = "clock_main") {
                SettingsGroupCard {
                    LiquidToggleRow(
                        state = state,
                        key = "persist.land.nc_bigclock",
                        defaultValue = true,
                        title = "Centered Big Shade Clock",
                        summary = "iOS-style centered date & enlarged time in Notification Center",
                        showDivider = false
                    )
                    LiquidToggleRow(
                        state = state,
                        key = "persist.land.nc_land_split",
                        defaultValue = true,
                        title = "Landscape Split Shade",
                        summary = "Keep centered clock on the left and notifications on the right in landscape"
                    )
                    LiquidToggleRow(
                        state = state,
                        key = "persist.land.nc_sync_bar_clock",
                        defaultValue = true,
                        title = "Sync Status Bar Clock Font",
                        summary = "Match the status bar clock font during pull-down transition"
                    )
                }
            }

            item(key = "clock_typography") {
                SectionHeader("Typography & Layout")
                SettingsGroupCard {
                    LiquidActionRow(
                        title = "Clock Font",
                        summary = "Select from OriginOS 7 variable clock fonts or follow Lock Screen",
                        trailing = fontLabel,
                        trailingColor = accent,
                        showDivider = false,
                        onClick = { showFontDialog.value = true }
                    )
                    LiquidSliderRow(
                        state = state,
                        key = "persist.land.nc_clock_scale",
                        defaultValue = 2.00f,
                        valueRange = 1.0f..3.0f,
                        title = "Time Size Scale",
                        valueFormatter = { String.format(Locale.US, "%.2fx", it) },
                        propFormatter = { String.format(Locale.US, "%.2f", it) }
                    )
                    LiquidSliderRow(
                        state = state,
                        key = "persist.land.nc_date_scale",
                        defaultValue = 1.00f,
                        valueRange = 0.7f..1.6f,
                        title = "Date Size Scale",
                        valueFormatter = { String.format(Locale.US, "%.2fx", it) },
                        propFormatter = { String.format(Locale.US, "%.2f", it) }
                    )
                    LiquidSliderRow(
                        state = state,
                        key = "persist.land.nc_clock_offset",
                        defaultValue = 42f,
                        valueRange = 0f..200f,
                        title = "Top Offset",
                        valueFormatter = { "${it.roundToInt()} dp" },
                        propFormatter = { "${it.roundToInt()}" }
                    )
                    LiquidSliderRow(
                        state = state,
                        key = "persist.land.nc_clock_gap",
                        defaultValue = 6f,
                        valueRange = 0f..36f,
                        title = "Date–Time Gap",
                        valueFormatter = { "${it.roundToInt()} dp" },
                        propFormatter = { "${it.roundToInt()}" }
                    )
                    LiquidSliderRow(
                        state = state,
                        key = "persist.land.nc_clock_alpha",
                        defaultValue = 1.00f,
                        valueRange = 0.30f..1.00f,
                        title = "Clock Opacity",
                        valueFormatter = { "${(it * 100).roundToInt()}%" },
                        propFormatter = { String.format(Locale.US, "%.2f", it) }
                    )
                    LiquidSegmentedRow(
                        state = state,
                        key = "persist.land.nc_clock_wght",
                        defaultValue = "-1",
                        title = "Variable Font Weight",
                        values = listOf("-1", "300", "500", "700", "900"),
                        labels = listOf("Auto", "300", "500", "700", "900")
                    )
                }
            }
        }
    }

    SuperDialog(
        title = "Clock Font",
        show = showFontDialog,
        onDismissRequest = { showFontDialog.value = false }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            state.fonts.forEach { item ->
                val sel = item.value == currentFont
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (sel) accent.copy(alpha = 0.16f) else LiquidPalette.chipBg(isDark))
                        .clickable {
                            state.setString("persist.land.nc_clock_font", item.value)
                            showFontDialog.value = false
                        }
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = item.label,
                        color = if (sel) accent else LiquidPalette.title(isDark),
                        fontSize = 14.5.sp,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal
                    )
                    if (sel) {
                        Text("✓", color = accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun GlassPage(
    state: LiquidState,
    onOpenRestartDialog: () -> Unit
) {
    val rawMode = state.getString("persist.land.sysglass_mode", "default").lowercase()
    val activeMode = if (rawMode == "kyant") "liquid" else rawMode

    LiquidScreen("System Glass", onOpenRestartDialog) {
        item(key = "glass_modes") {
            SectionHeader("Glass Style Mode")
            SettingsGroupCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompactPillButton(
                            label = "Default",
                            modifier = Modifier.weight(1f),
                            highlighted = activeMode == "default",
                            onClick = { state.applyModeDefault() }
                        )
                        CompactPillButton(
                            label = "Realistic",
                            modifier = Modifier.weight(1f),
                            highlighted = activeMode == "realistic",
                            onClick = { state.applyModeRealistic() }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompactPillButton(
                            label = "Liquid Glass",
                            modifier = Modifier.weight(1f),
                            highlighted = activeMode == "liquid",
                            onClick = { state.applyModeLiquidGlass() }
                        )
                        CompactPillButton(
                            label = "Frosted",
                            modifier = Modifier.weight(1f),
                            highlighted = activeMode == "frosted",
                            onClick = { state.applyModeFrosted() }
                        )
                    }
                }
            }
        }

        item(key = "glass_preview") {
            LiquidGlassPreviewCard(state = state)
        }

        item(key = "glass_master") {
            SectionHeader("Engine Controls")
            SettingsGroupCard {
                LiquidToggleRow(
                    state = state,
                    key = "persist.land.sysglass",
                    defaultValue = true,
                    title = "System-Wide Liquid Glass Engine",
                    summary = "Live-tune native OriginOS 7 Liquid Glass across all enabled system areas",
                    showDivider = false
                )
                LiquidToggleRow(
                    state = state,
                    key = "persist.land.sysglass_active_glass",
                    defaultValue = true,
                    title = "Active Tiles & Volume Slider Glass",
                    summary = "Luminous translucent Liquid Glass on ON tiles, Volume & Brightness sliders, and side volume bar"
                )
                LiquidToggleRow(
                    state = state,
                    key = "persist.land.sysglass_upgrade_blur",
                    defaultValue = false,
                    title = "Upgrade Frosted Blur → Liquid Glass",
                    summary = "Promote legacy frosted surfaces (styles 1–11, 51–59, 201–265) into refracting glass"
                )
                LiquidToggleRow(
                    state = state,
                    key = "persist.land.sysglass_hq_blur",
                    defaultValue = true,
                    title = "High-Res Blur Quality (Anti-Pixelation)",
                    summary = "Native OriginOS 7 blurLevel=12 (0.50x = 25x pixels vs 0.10x default in SurfaceFlinger & HWUI), full 1.0x blur scale, disables 128px NPU downsampling & 2x tap subsampling"
                )
            }
        }

        item(key = "glass_surface") {
            SectionHeader("Surface Clarity & Blur")
            SettingsGroupCard {
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_tint",
                    defaultValue = 1.00f,
                    valueRange = 0.0f..2.0f,
                    title = "Tint Opacity",
                    summary = "Lower values give clearer glass; 1.00x is stock",
                    valueFormatter = { String.format(Locale.US, "%.2fx", it) },
                    propFormatter = { String.format(Locale.US, "%.2f", it) },
                    showDivider = false
                )
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_blur",
                    defaultValue = 1.00f,
                    valueRange = 0.0f..2.5f,
                    title = "Glass Blur Radius",
                    summary = "Adjusts normal Liquid Glass blur across tiles, cards, dialogs, folders, dock & widgets (0.00x = clear → 2.50x = max)",
                    valueFormatter = { String.format(Locale.US, "%.2fx", it) },
                    propFormatter = { String.format(Locale.US, "%.2f", it) }
                )
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_sat",
                    defaultValue = 1.00f,
                    valueRange = 0.0f..2.0f,
                    title = "Color Saturation",
                    valueFormatter = { String.format(Locale.US, "%.2fx", it) },
                    propFormatter = { String.format(Locale.US, "%.2f", it) }
                )
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_alpha",
                    defaultValue = 1.00f,
                    valueRange = 0.35f..1.0f,
                    title = "Final Alpha",
                    valueFormatter = { "${(it * 100).roundToInt()}%" },
                    propFormatter = { String.format(Locale.US, "%.2f", it) }
                )
            }
        }

        item(key = "glass_backdrop_light") {
            SectionHeader("Background Light, Dimming & Contrast")
            SettingsGroupCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CompactPillButton(
                        label = "Crystal Clear",
                        modifier = Modifier.weight(1f),
                        onClick = { state.applyLightPresetCrystal() }
                    )
                    CompactPillButton(
                        label = "Balanced",
                        modifier = Modifier.weight(1f),
                        onClick = { state.applyLightPresetBalanced() }
                    )
                    CompactPillButton(
                        label = "Dim Bright BG",
                        modifier = Modifier.weight(1f),
                        onClick = { state.applyLightPresetDimBright() }
                    )
                }
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_bg_dim",
                    defaultValue = 0.00f,
                    valueRange = -0.80f..0.60f,
                    title = "Background Brightness / Dim",
                    summary = "Slide left (-%) to dim overly bright photos/lights behind liquid blur; slide right (+%) to brighten dark backgrounds",
                    valueFormatter = { v ->
                        val pct = (v * 100f).roundToInt()
                        when {
                            pct < 0 -> "${pct}% Dim"
                            pct > 0 -> "+${pct}% Bright"
                            else -> "0% (Stock)"
                        }
                    },
                    propFormatter = { String.format(Locale.US, "%.2f", it) }
                )
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_exposure",
                    defaultValue = 0.00f,
                    valueRange = -0.55f..0.80f,
                    title = "HDR Light Exposure",
                    summary = "Hardware linear-space HDR tone-map behind glass — tame harsh bright lights or lift dim shadows",
                    valueFormatter = { v ->
                        val pct = (v * 100f).roundToInt()
                        when {
                            pct < 0 -> "${pct}%"
                            pct > 0 -> "+${pct}%"
                            else -> "0% (Stock)"
                        }
                    },
                    propFormatter = { String.format(Locale.US, "%.2f", it) }
                )
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_contrast",
                    defaultValue = 0.00f,
                    valueRange = -0.50f..0.60f,
                    title = "Backdrop Contrast",
                    summary = "Lower to soften busy text behind glass; raise for vivid high-contrast liquid bokeh",
                    valueFormatter = { v ->
                        val pct = (v * 100f).roundToInt()
                        when {
                            pct < 0 -> "${pct}%"
                            pct > 0 -> "+${pct}%"
                            else -> "0% (Stock)"
                        }
                    },
                    propFormatter = { String.format(Locale.US, "%.2f", it) }
                )
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_dark_floor",
                    defaultValue = 0.24f,
                    valueRange = 0.00f..0.85f,
                    title = "Dark Glass Readability Floor",
                    summary = "Minimum smoky dark tint on dark sheets (Gallery, tooltips, dialogs). 0% = pure crystal clear following Glass Tint",
                    valueFormatter = { v ->
                        val pct = (v * 100f).roundToInt()
                        if (pct <= 0) "0% (Off)" else "$pct%"
                    },
                    propFormatter = { String.format(Locale.US, "%.2f", it) }
                )
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_glare_cut",
                    defaultValue = 0.70f,
                    valueRange = 0.00f..1.00f,
                    title = "Bright Glare Suppression",
                    summary = "Tames ColorDodge/Screen light-bleed layers on dark glass so bright backgrounds don't wash out white text",
                    valueFormatter = { "${(it * 100f).roundToInt()}%" },
                    propFormatter = { String.format(Locale.US, "%.2f", it) }
                )
            }
        }

        item(key = "glass_refraction") {
            SectionHeader("Refraction & Edge Highlight")
            SettingsGroupCard {
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_refr",
                    defaultValue = 1.00f,
                    valueRange = 0.0f..2.0f,
                    title = "Refraction Intensity",
                    valueFormatter = { String.format(Locale.US, "%.2fx", it) },
                    propFormatter = { String.format(Locale.US, "%.2f", it) },
                    showDivider = false
                )
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_refr_r",
                    defaultValue = 1.00f,
                    valueRange = 0.0f..1.6f,
                    title = "Refraction Edge Width",
                    valueFormatter = { String.format(Locale.US, "%.2fx", it) },
                    propFormatter = { String.format(Locale.US, "%.2f", it) }
                )
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_light",
                    defaultValue = 1.00f,
                    valueRange = 0.0f..2.0f,
                    title = "Rim Highlight Brightness",
                    valueFormatter = { String.format(Locale.US, "%.2fx", it) },
                    propFormatter = { String.format(Locale.US, "%.2f", it) }
                )
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_light_w",
                    defaultValue = 1.00f,
                    valueRange = 0.0f..2.0f,
                    title = "Rim Stroke Thickness",
                    valueFormatter = { String.format(Locale.US, "%.2fx", it) },
                    propFormatter = { String.format(Locale.US, "%.2f", it) }
                )
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_light_sat",
                    defaultValue = 1.00f,
                    valueRange = 0.0f..1.8f,
                    title = "Rim Highlight Saturation",
                    valueFormatter = { String.format(Locale.US, "%.2fx", it) },
                    propFormatter = { String.format(Locale.US, "%.2f", it) }
                )
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_light_angle",
                    defaultValue = 0f,
                    valueRange = 0f..360f,
                    title = "Rim Light Angle",
                    valueFormatter = { if (it < 1f) "Stock" else "${it.roundToInt()}°" },
                    propFormatter = { "${it.roundToInt()}" }
                )
            }
        }

        item(key = "glass_hw_optics") {
            SectionHeader("Hardware Optics (Safe Range)")
            SettingsGroupCard {
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_disp",
                    defaultValue = 0.00f,
                    valueRange = 0.0f..0.28f,
                    title = "Prismatic Dispersion",
                    summary = "Subtle chromatic edge refraction (0% = stock off; capped at 28% to prevent dark-mode fringes)",
                    valueFormatter = { "${(it * 100).roundToInt()}%" },
                    propFormatter = { String.format(Locale.US, "%.2f", it) },
                    showDivider = false
                )
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_disp_sat",
                    defaultValue = 1.00f,
                    valueRange = 0.0f..1.5f,
                    title = "Dispersion Color Saturation",
                    valueFormatter = { String.format(Locale.US, "%.2fx", it) },
                    propFormatter = { String.format(Locale.US, "%.2f", it) }
                )
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_lens",
                    defaultValue = 0.00f,
                    valueRange = 0.0f..0.35f,
                    title = "Lens Refraction",
                    summary = "Subtle convex edge lens (0.00 = stock off; safely capped to prevent folder/dock distortion)",
                    valueFormatter = { String.format(Locale.US, "%.2f", it) },
                    propFormatter = { String.format(Locale.US, "%.2f", it) }
                )
            }
        }

        item(key = "glass_cc_backdrop") {
            val zoomDisabled = state.getBool("persist.land.sysglass_bg_zoom_disable", false)
            SectionHeader("Volume & Brightness Slider Fill")
            SettingsGroupCard {
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_slider_opacity",
                    defaultValue = 0.92f,
                    valueRange = 0.00f..1.00f,
                    title = "Slider Fill Opacity",
                    summary = "Controls transparency of Control Center Volume & Brightness slider fill bars (0% = clear glass, 100% = solid)",
                    valueFormatter = { "${(it * 100f).roundToInt()}%" },
                    propFormatter = { String.format(Locale.US, "%.2f", it) },
                    showDivider = false
                )
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_slider_lum",
                    defaultValue = 0.98f,
                    valueRange = 0.00f..1.00f,
                    title = "Slider Fill Luminance",
                    summary = "Controls fill bar brightness from deep dark (0%) to crisp pure white (100%)",
                    valueFormatter = { "${(it * 100f).roundToInt()}%" },
                    propFormatter = { String.format(Locale.US, "%.2f", it) }
                )
                LiquidToggleRow(
                    state = state,
                    key = "persist.land.sysglass_slider_dark_mode",
                    defaultValue = false,
                    title = "Dark Slider Fill in Dark Mode",
                    summary = "Automatically uses sleek dark fill in dark scenarios and white in light mode (still tuned by Opacity & Luminance)"
                )
            }
            SectionHeader("Control Center & Shade Backdrop")
            SettingsGroupCard {
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_zero_tint",
                    defaultValue = 1.00f,
                    valueRange = 0.5f..1.6f,
                    title = "Active Tile Luminance",
                    summary = "Adjust brightness of active ON tiles in Control Center",
                    valueFormatter = { String.format(Locale.US, "%.2fx", it) },
                    propFormatter = { String.format(Locale.US, "%.2f", it) },
                    showDivider = false
                )
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_zero_blur",
                    defaultValue = 1.00f,
                    valueRange = 0.3f..2.5f,
                    title = "Active Tile & Slider Blur",
                    valueFormatter = { String.format(Locale.US, "%.2fx", it) },
                    propFormatter = { String.format(Locale.US, "%.2f", it) }
                )
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_bg_blur",
                    defaultValue = 1.00f,
                    valueRange = 0.0f..2.0f,
                    title = "Notification & Shade Backdrop Blur",
                    summary = "Controls ONLY the full-screen background blur behind Notification Center & Control Center (0.00x = clear, 0.30x = transparent, 1.00x = stock)",
                    valueFormatter = { String.format(Locale.US, "%.2fx", it) },
                    propFormatter = { String.format(Locale.US, "%.2f", it) }
                )
                LiquidToggleRow(
                    state = state,
                    key = "persist.land.sysglass_bg_zoom_disable",
                    defaultValue = false,
                    title = "Disable Shade Background Zoom",
                    summary = "Locks backdrop at 1.00x (eliminates status bar & edge zoom glitch)"
                )
                LiquidSliderRow(
                    state = state,
                    key = "persist.land.sysglass_bg_zoom_amount",
                    defaultValue = 0.08f,
                    valueRange = 0.00f..0.12f,
                    title = "Shade Background Zoom Amount",
                    summary = if (zoomDisabled) {
                        "Paused while Disable Shade Background Zoom is ON"
                    } else {
                        "Stock shrink amount when pulling down (0% = off, 8% = stock)"
                    },
                    valueFormatter = { v ->
                        val pct = (v * 100f).roundToInt()
                        when {
                            zoomDisabled -> "Off"
                            pct <= 0 -> "0% (Off)"
                            pct == 8 -> "8% (Stock)"
                            else -> "$pct%"
                        }
                    },
                    propFormatter = { String.format(Locale.US, "%.2f", it) }
                )
            }
            SubtleFooter("Tip: Pick Default, Realistic, Liquid Glass, or Frosted above, then fine-tune any slider — or override individual areas in the Areas tab.")
        }
    }
}

@Composable
fun AreasPage(
    state: LiquidState,
    onOpenRestartDialog: () -> Unit
) {
    val grouped = remember {
        LiquidState.SYSTEM_AREAS.groupBy { it.group }
    }

    LiquidScreen("System Areas", onOpenRestartDialog) {
        item(key = "areas_quick") {
            SettingsGroupCard {
                LiquidToggleRow(
                    state = state,
                    key = "persist.land.sysglass_active_glass",
                    defaultValue = true,
                    title = "Active Tiles & Volume Slider Glass",
                    summary = "Luminous refracting Liquid Glass on ON tiles, Control Center sliders & side volume bar",
                    showDivider = false
                )
                LiquidToggleRow(
                    state = state,
                    key = "persist.land.sysglass_upgrade_blur",
                    defaultValue = false,
                    title = "Upgrade Frosted Blur → Liquid Glass",
                    summary = "Converts frosted surfaces (Settings, Recents, Sidebar, Share, Keyboard, Dialogs) into refracting Liquid Glass"
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val rawMode = state.getString("persist.land.sysglass_mode", "default").lowercase()
                    val activeMode = if (rawMode == "kyant") "liquid" else rawMode
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompactPillButton(
                            label = "All Follow Global",
                            modifier = Modifier.weight(1f),
                            highlighted = activeMode == "default",
                            onClick = { state.setAllAreasProfile("default") }
                        )
                        CompactPillButton(
                            label = "All Realistic",
                            modifier = Modifier.weight(1f),
                            highlighted = activeMode == "realistic",
                            onClick = { state.applyModeRealistic() }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompactPillButton(
                            label = "All Liquid Glass",
                            modifier = Modifier.weight(1f),
                            highlighted = activeMode == "liquid",
                            onClick = { state.applyModeLiquidGlass() }
                        )
                        CompactPillButton(
                            label = "All Frosted",
                            modifier = Modifier.weight(1f),
                            highlighted = activeMode == "frosted",
                            onClick = { state.applyModeFrosted() }
                        )
                    }
                }
            }
        }

        grouped.forEach { (groupName, specs) ->
            item(key = "group_$groupName") {
                SectionHeader(groupName)
                SettingsGroupCard {
                    specs.forEachIndexed { idx, spec ->
                        LiquidAreaControlRow(
                            state = state,
                            spec = spec,
                            showDivider = idx > 0
                        )
                    }
                }
            }
        }

        item(key = "areas_footer") {
            SubtleFooter(
                "Tap 'Blur & Liquid Glass Controls' inside any of the 17 areas to independently tune Blur Strength, Glass Tint, Refraction, Rim Highlight, Background Dim/Bright, HDR Exposure, Dark Glass Floor, and Frosted → Liquid Glass upgrades live. " +
                        "Enable target system apps in LSPosed scope and restart them via the top-right refresh button."
            )
        }
    }
}

@Composable
fun MorePage(
    state: LiquidState,
    onOpenRestartDialog: () -> Unit
) {
    val context = LocalContext.current
    val isDark = LocalIsDark.current
    val showDiag = remember { mutableStateOf(false) }
    var diagText by remember { mutableStateOf("Reading hook logs...") }

    LiquidScreen("More", onOpenRestartDialog) {
        item(key = "more_status") {
            SectionHeader("Engine & Entry")
            SettingsGroupCard {
                LiquidInfoRow(
                    title = "LSPosed Bridge",
                    value = state.frameworkInfo,
                    valueColor = if (state.isLspActive) Color(0xFF34C759) else Color(0xFFFF9F0A),
                    showDivider = false,
                    onClick = {
                        state.refreshBridgeStatus()
                        state.toast(
                            if (state.isLspActive) "Connected to ${state.frameworkInfo}"
                            else "Enable LiquidOS Control in LSPosed Manager, then reopen this app"
                        )
                    }
                )
                LiquidInfoRow(
                    title = "Root Sync",
                    value = state.rootLabel,
                    valueColor = if (state.isRootAvailable) Color(0xFF34C759) else LiquidPalette.summary(isDark),
                    onClick = { state.recheckRoot() }
                )
                LiquidToggleRow(
                    state = state,
                    key = "persist.land.settings_entry",
                    defaultValue = true,
                    title = "Settings Shortcut (LiquidOS Tweaks)",
                    summary = "Show LiquidOS Tweaks at the top of Android Settings"
                )
                LocalToggleRow(
                    checked = state.isLauncherHidden,
                    onCheckedChange = { state.toggleLauncherHidden(it) },
                    title = "Hide App Launcher Icon",
                    summary = "Remove from home screen & app drawer so it is only accessed via Settings → LiquidOS Tweaks"
                )
            }
        }

        item(key = "more_presets") {
            SectionHeader("Quick Glass Modes")
            SettingsGroupCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val rawMode = state.getString("persist.land.sysglass_mode", "default").lowercase()
                    val activeMode = if (rawMode == "kyant") "liquid" else rawMode
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompactPillButton(
                            label = "Default",
                            modifier = Modifier.weight(1f),
                            highlighted = activeMode == "default",
                            onClick = { state.applyModeDefault() }
                        )
                        CompactPillButton(
                            label = "Realistic",
                            modifier = Modifier.weight(1f),
                            highlighted = activeMode == "realistic",
                            onClick = { state.applyModeRealistic() }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompactPillButton(
                            label = "Liquid Glass",
                            modifier = Modifier.weight(1f),
                            highlighted = activeMode == "liquid",
                            onClick = { state.applyModeLiquidGlass() }
                        )
                        CompactPillButton(
                            label = "Frosted",
                            modifier = Modifier.weight(1f),
                            highlighted = activeMode == "frosted",
                            onClick = { state.applyModeFrosted() }
                        )
                    }
                    CompactPillButton(
                        label = "Reset All to Stock Defaults",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { state.resetToStock() }
                    )
                }
            }
        }

        item(key = "more_anim") {
            SectionHeader("System Animation Speed")
            SettingsGroupCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0.5f to "0.5x", 0.75f to "0.75x", 1.0f to "1.0x", 1.25f to "1.25x").forEach { (sc, lbl) ->
                        val active = kotlin.math.abs(state.animScale - sc) < 0.05f
                        CompactPillButton(
                            label = lbl,
                            modifier = Modifier.weight(1f),
                            highlighted = active,
                            onClick = { state.setSystemAnimScale(sc) }
                        )
                    }
                }
            }
        }

        item(key = "more_tools") {
            SectionHeader("Diagnostics & Backup")
            SettingsGroupCard {
                LiquidActionRow(
                    title = "Quick Restart Processes",
                    summary = "Restart SystemUI, Island, Launcher, Control Center, Biometrics, Dialogs, Sidebar, or Settings",
                    showDivider = false,
                    onClick = onOpenRestartDialog
                )
                LiquidActionRow(
                    title = "Hook Diagnostics",
                    summary = "Inspect live LiquidOS LSPosed hook logs across processes",
                    onClick = {
                        diagText = "Reading hook logs..."
                        showDiag.value = true
                        ConfigBridge.readHookDiagnosticsAsync { diagText = it }
                    }
                )
                LiquidActionRow(
                    title = "Export Backup (JSON)",
                    summary = "Save all LiquidOS Control settings to Download/LiquidOS_Backup.json",
                    onClick = { state.backupConfig() }
                )
                LiquidActionRow(
                    title = "Restore Backup (JSON)",
                    summary = "Reload Download/LiquidOS_Backup.json and apply in real time",
                    onClick = { state.restoreConfig() }
                )
                LiquidToggleRow(
                    state = state,
                    key = "persist.land.island_glass_debug",
                    defaultValue = false,
                    title = "Verbose Diagnostic Logging",
                    summary = "Write throttled [diag] entries to logcat"
                )
            }
        }

        item(key = "more_about") {
            SectionHeader("About")
            SettingsGroupCard {
                LiquidInfoRow(
                    title = "LiquidOS Control",
                    value = "v10.1",
                    showDivider = false
                )
                LiquidInfoRow(
                    title = "Author",
                    value = "Fyndae"
                )
                LiquidActionRow(
                    title = "Telegram",
                    trailing = "@fyndaee",
                    trailingColor = LiquidPalette.accent(isDark),
                    onClick = {
                        try {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/fyndaee"))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        } catch (_: Throwable) {
                            state.toast("t.me/fyndaee")
                        }
                    }
                )
            }
        }
    }

    SuperDialog(
        title = "Hook Diagnostics",
        show = showDiag,
        onDismissRequest = { showDiag.value = false }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(LiquidPalette.chipBg(isDark))
                    .border(0.5.dp, LiquidPalette.divider(isDark), RoundedCornerShape(12.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp)
            ) {
                Text(
                    text = diagText,
                    color = LiquidPalette.title(isDark),
                    fontSize = 11.5.sp,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 16.sp
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("LiquidOS Logs", diagText))
                        state.toast("Copied diagnostics")
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Copy")
                }
                Button(
                    onClick = { showDiag.value = false },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColorsPrimary()
                ) {
                    Text("Close")
                }
            }
        }
    }
}

@Composable
fun QuickRestartDialog(
    state: LiquidState,
    show: MutableState<Boolean>
) {
    SuperDialog(
        title = "Quick Restart",
        summary = "Restart target OriginOS processes to apply scope or hook changes",
        show = show,
        onDismissRequest = { show.value = false }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RestartActionBtn("Dynamic Island") {
                show.value = false
                state.restartProcess(
                    "cmd_restart_island,cmd_restart_systemui",
                    "pkill -f '[c]om.vivo.systemuiplugin:island'; pkill -x com.android.systemui || killall com.android.systemui",
                    "Dynamic Island"
                )
            }
            RestartActionBtn("SystemUI (Shade, Volume, Power)") {
                show.value = false
                state.restartProcess(
                    "cmd_restart_systemui,cmd_restart_island",
                    "pkill -f '[c]om.vivo.systemuiplugin:island'; pkill -x com.android.systemui || killall com.android.systemui",
                    "SystemUI"
                )
            }
            RestartActionBtn("Home Launcher & Recents") {
                show.value = false
                state.restartProcess(
                    "cmd_restart_launcher,cmd_restart_recents",
                    "pkill -f '[c]om.bbk.launcher2'; pkill -f '[c]om.vivo.recents'",
                    "Launcher & Recents"
                )
            }
            RestartActionBtn("Control Center & Smart Sidebar") {
                show.value = false
                state.restartProcess(
                    "cmd_restart_upslide,cmd_restart_sidebar",
                    "pkill -f '[c]om.vivo.upslide'; pkill -f '[c]om.vivo.smartmultiwindow'; pkill -f '[c]om.vivo.multifreeform'; pkill -f '[c]om.vivo.floatingball'",
                    "Control Center & Sidebar"
                )
            }
            RestartActionBtn("Global Search & HiBoard") {
                show.value = false
                state.restartProcess(
                    "cmd_restart_search",
                    "pkill -f '[c]om.vivo.globalsearch'; pkill -f '[c]om.vivo.hiboard'",
                    "Search & HiBoard"
                )
            }
            RestartActionBtn("Biometrics, Share & Dialogs") {
                show.value = false
                state.restartProcess(
                    "cmd_restart_dialogs",
                    "pkill -f '[c]om.vivo.biometrics'; pkill -f '[c]om.vivo.fingerprintui'; pkill -f '[c]om.vivo.faceui'; pkill -f '[c]om.vivo.share'; pkill -f '[c]om.android.intentresolver'; pkill -f '[c]om.vivo.frameworkui'",
                    "Biometrics & Dialogs"
                )
            }
            RestartActionBtn("Settings") {
                show.value = false
                state.restartProcess(
                    "cmd_restart_settings",
                    "am force-stop com.android.settings",
                    "Settings"
                )
            }
        }
    }
}

@Composable
private fun RestartActionBtn(label: String, onClick: () -> Unit) {
    CompactPillButton(
        label = label,
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick
    )
}
