package io.liquidos.control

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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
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

/**
 * Organized Status Bar & Quick Settings / Control Center Tweaks page (v7.0).
 */
@Composable
fun StatusQsPage(
    state: LiquidState,
    onOpenRestartDialog: () -> Unit
) {
    val isDark = LocalIsDark.current
    val accent = LiquidPalette.accent(isDark)
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var subTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Status Bar, 1 = Quick Settings
    val showCarrierDialog = remember { mutableStateOf(false) }
    var carrierDraft by remember { mutableStateOf("") }

    val currentCarrierRaw = state.getString("persist.land.sb_carrier_custom", "none")
    val currentCarrierDisplay = if (currentCarrierRaw.equals("none", ignoreCase = true) || currentCarrierRaw.isEmpty()) {
        "Stock"
    } else {
        currentCarrierRaw.replace('_', ' ')
    }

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
                text = "Status & QS",
                color = LiquidPalette.title(isDark),
                fontSize = 23.sp,
                fontWeight = FontWeight.SemiBold
            )
            IconButton(onClick = onOpenRestartDialog) {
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
            contentPadding = PaddingValues(top = 6.dp, bottom = bottomInset + 140.dp)
        ) {
            item(key = "sq_switcher") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(LiquidPalette.cardBg(isDark))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("Status Bar", "Quick Settings").forEachIndexed { idx, label ->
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
                // ---------- STATUS BAR TAB ----------
                item(key = "sb_master") {
                    SectionHeader("Status Bar Engine")
                    SettingsGroupCard {
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.sb_enable",
                            defaultValue = true,
                            title = "Enable Status Bar Tweaks",
                            summary = "Live-customize clock, battery, speed, carrier & icons in SystemUI",
                            showDivider = false
                        )
                    }
                }

                item(key = "sb_bg_zoom") {
                    val zoomDisabled = state.getBool("persist.land.sysglass_bg_zoom_disable", false)
                    SectionHeader("Notification Center & Shade Zoom")
                    SettingsGroupCard {
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.sysglass_bg_zoom_disable",
                            defaultValue = false,
                            title = "Disable Background Zoom",
                            summary = "Locks blurred backdrop at 1.00x (eliminates status bar & edge zoom glitch)",
                            showDivider = false
                        )
                        LiquidSliderRow(
                            state = state,
                            key = "persist.land.sysglass_bg_zoom_amount",
                            defaultValue = 0.08f,
                            valueRange = 0.00f..0.12f,
                            title = "Background Zoom Amount",
                            summary = if (zoomDisabled) {
                                "Paused while Disable Background Zoom is ON"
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
                }

                item(key = "sb_clock") {
                    SectionHeader("Status Bar Clock")
                    SettingsGroupCard {
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.sb_clock_seconds",
                            defaultValue = false,
                            title = "Show Seconds (HH:mm:ss)",
                            summary = "Uses native SystemUI 1-second ticker with minimal battery impact",
                            showDivider = false
                        )
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.sb_clock_bold",
                            defaultValue = false,
                            title = "Bold Clock Font",
                            summary = "Crisp bold weight for higher readability on bright wallpapers"
                        )
                        LiquidSegmentedRow(
                            state = state,
                            key = "persist.land.sb_clock_date",
                            defaultValue = "off",
                            title = "Date / Weekday Prefix",
                            values = listOf("off", "weekday", "md", "weekday_md"),
                            labels = listOf("Off", "Day", "M/D", "Day M/D")
                        )
                        LiquidSegmentedRow(
                            state = state,
                            key = "persist.land.sb_clock_ampm",
                            defaultValue = "default",
                            title = "AM / PM Indicator",
                            values = listOf("default", "compact", "full"),
                            labels = listOf("Default", "A / P", "AM / PM")
                        )
                        LiquidSliderRow(
                            state = state,
                            key = "persist.land.sb_clock_scale",
                            defaultValue = 1.00f,
                            valueRange = 0.80f..1.35f,
                            title = "Clock Size Scale",
                            valueFormatter = { String.format(Locale.US, "%.2fx", it) },
                            propFormatter = { String.format(Locale.US, "%.2f", it) }
                        )
                    }
                }

                item(key = "sb_battery") {
                    SectionHeader("Battery Indicator")
                    SettingsGroupCard {
                        LiquidSegmentedRow(
                            state = state,
                            key = "persist.land.sb_batt_percent",
                            defaultValue = "default",
                            title = "Battery Percentage",
                            values = listOf("default", "always", "hide"),
                            labels = listOf("Default", "Always", "Hide %"),
                            showDivider = false
                        )
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.sb_batt_ios_color",
                            defaultValue = false,
                            title = "Vibrant iOS Battery Colors",
                            summary = "Vivid green when charging, yellow on battery saver, red at 20% or below"
                        )
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.sb_batt_hide_icon",
                            defaultValue = false,
                            title = "Text-Only Battery",
                            summary = "Hide battery pill icon and show clean percentage text only"
                        )
                        LiquidSliderRow(
                            state = state,
                            key = "persist.land.sb_batt_scale",
                            defaultValue = 1.00f,
                            valueRange = 0.75f..1.25f,
                            title = "Battery Icon Scale",
                            valueFormatter = { String.format(Locale.US, "%.2fx", it) },
                            propFormatter = { String.format(Locale.US, "%.2f", it) }
                        )
                    }
                }

                item(key = "sb_net_carrier") {
                    SectionHeader("Network Speed & Carrier")
                    SettingsGroupCard {
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.sb_netspeed_hide_zero",
                            defaultValue = false,
                            title = "Auto-Hide Idle 0 KB/s Speed",
                            summary = "Hides network traffic meter when idle and shows automatically during activity",
                            showDivider = false
                        )
                        LiquidSliderRow(
                            state = state,
                            key = "persist.land.sb_netspeed_scale",
                            defaultValue = 1.00f,
                            valueRange = 0.80f..1.25f,
                            title = "Network Speed Scale",
                            valueFormatter = { String.format(Locale.US, "%.2fx", it) },
                            propFormatter = { String.format(Locale.US, "%.2f", it) }
                        )
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.sb_carrier_hide",
                            defaultValue = false,
                            title = "Hide Carrier Name",
                            summary = "Remove carrier label from status bar & lockscreen header"
                        )
                        LiquidActionRow(
                            title = "Custom Carrier Label",
                            summary = "Tap to set a custom tag or revert to stock carrier",
                            trailing = currentCarrierDisplay,
                            trailingColor = accent,
                            onClick = {
                                carrierDraft = if (currentCarrierDisplay == "Stock") "" else currentCarrierDisplay
                                showCarrierDialog.value = true
                            }
                        )
                    }
                }

                item(key = "sb_cleaner") {
                    SectionHeader("Status Bar Icon Cleaner")
                    SettingsGroupCard {
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.sb_hide_volte",
                            defaultValue = false,
                            title = "Hide VoLTE / HD / VoWiFi",
                            summary = "Removes HD, VoLTE & IMS status icons",
                            showDivider = false
                        )
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.sb_hide_vpn",
                            defaultValue = false,
                            title = "Hide VPN Icon"
                        )
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.sb_hide_alarm",
                            defaultValue = false,
                            title = "Hide Alarm Clock Icon"
                        )
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.sb_hide_bt",
                            defaultValue = false,
                            title = "Hide Bluetooth Icon"
                        )
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.sb_hide_nfc",
                            defaultValue = false,
                            title = "Hide NFC Icon"
                        )
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.sb_hide_headset",
                            defaultValue = false,
                            title = "Hide Headset / Earphones Icon"
                        )
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.sb_hide_location",
                            defaultValue = false,
                            title = "Hide Location / GPS Icon"
                        )
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.sb_hide_work",
                            defaultValue = false,
                            title = "Hide Work Profile Icon"
                        )
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.sb_hide_dnd",
                            defaultValue = false,
                            title = "Hide Do Not Disturb Icon"
                        )
                    }
                }
            } else {
                // ---------- QUICK SETTINGS & CONTROL CENTER TAB ----------
                item(key = "qs_master") {
                    SectionHeader("Control Center Engine")
                    SettingsGroupCard {
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.qs_enable",
                            defaultValue = true,
                            title = "Enable Quick Settings Tweaks",
                            summary = "Customize OriginOS Control Center header, footer, backdrop & media card",
                            showDivider = false
                        )
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.sysglass_active_glass",
                            defaultValue = true,
                            title = "Active Tiles & Sliders Liquid Glass",
                            summary = "Luminous refractive Liquid Glass on ON tiles, Volume & Brightness sliders"
                        )
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.qs_music_glass",
                            defaultValue = true,
                            title = "Media Player Liquid Glass",
                            summary = "Upgrade Control Center media player card with Liquid Glass refraction & rim bevel"
                        )
                    }
                }

                item(key = "qs_header") {
                    SectionHeader("Header & Footer Cleanup")
                    SettingsGroupCard {
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.qs_hide_edit",
                            defaultValue = false,
                            title = "Hide Edit Pencil Button",
                            summary = "Remove tile-edit button from top of Control Center",
                            showDivider = false
                        )
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.qs_hide_settings",
                            defaultValue = false,
                            title = "Hide Settings Gear Button",
                            summary = "Remove Settings shortcut from Control Center header"
                        )
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.qs_hide_more",
                            defaultValue = false,
                            title = "Hide More Menu Button",
                            summary = "Remove overflow menu button from header"
                        )
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.qs_hide_footer",
                            defaultValue = false,
                            title = "Hide Bottom Footer Bar",
                            summary = "Minimal edge-to-edge Control Center without footer area"
                        )
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.qs_hide_tile_tips",
                            defaultValue = false,
                            title = "Suppress Tile Tip Toasts",
                            summary = "Hide inline hint popups inside Control Center"
                        )
                    }
                }

                item(key = "qs_visuals") {
                    val zoomDisabled = state.getBool("persist.land.sysglass_bg_zoom_disable", false)
                    SectionHeader("Backdrop & Transparency")
                    SettingsGroupCard {
                        LiquidSliderRow(
                            state = state,
                            key = "persist.land.qs_header_alpha",
                            defaultValue = 1.00f,
                            valueRange = 0.30f..1.00f,
                            title = "Header Opacity",
                            valueFormatter = { "${(it * 100f).roundToInt()}%" },
                            propFormatter = { String.format(Locale.US, "%.2f", it) },
                            showDivider = false
                        )
                        LiquidSliderRow(
                            state = state,
                            key = "persist.land.qs_grad_alpha",
                            defaultValue = 1.00f,
                            valueRange = 0.00f..1.00f,
                            title = "Gradient Backdrop Scrim",
                            summary = "Lower for a clearer wallpaper behind Control Center tiles",
                            valueFormatter = { "${(it * 100f).roundToInt()}%" },
                            propFormatter = { String.format(Locale.US, "%.2f", it) }
                        )
                        LiquidSliderRow(
                            state = state,
                            key = "persist.land.sysglass_slider_opacity",
                            defaultValue = 0.88f,
                            valueRange = 0.00f..1.00f,
                            title = "Slider Fill Opacity",
                            summary = "Transparency of Control Center & Floating Volume fill bars (0% = clear, 100% = solid)",
                            valueFormatter = { "${(it * 100f).roundToInt()}%" },
                            propFormatter = { String.format(Locale.US, "%.2f", it) }
                        )
                        LiquidSliderRow(
                            state = state,
                            key = "persist.land.sysglass_slider_lum",
                            defaultValue = 0.95f,
                            valueRange = 0.00f..1.00f,
                            title = "Slider Fill Luminance",
                            summary = "Fill bar brightness from dark (0%) to crisp white (100%)",
                            valueFormatter = { "${(it * 100f).roundToInt()}%" },
                            propFormatter = { String.format(Locale.US, "%.2f", it) }
                        )
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.sysglass_slider_dark_mode",
                            defaultValue = false,
                            title = "Dark Slider Fill in Dark Mode",
                            summary = "Switch slider fill to sleek dark in Dark Mode and crisp white in Light Mode"
                        )
                        LiquidSliderRow(
                            state = state,
                            key = "persist.land.sysglass_bg_blur",
                            defaultValue = 1.00f,
                            valueRange = 0.00f..2.00f,
                            title = "Shade & CC Backdrop Blur",
                            valueFormatter = { String.format(Locale.US, "%.2fx", it) },
                            propFormatter = { String.format(Locale.US, "%.2f", it) }
                        )
                        LiquidToggleRow(
                            state = state,
                            key = "persist.land.sysglass_bg_zoom_disable",
                            defaultValue = false,
                            title = "Disable Background Zoom",
                            summary = "Locks backdrop at 1.00x (eliminates status bar & edge zoom glitch)"
                        )
                        LiquidSliderRow(
                            state = state,
                            key = "persist.land.sysglass_bg_zoom_amount",
                            defaultValue = 0.08f,
                            valueRange = 0.00f..0.12f,
                            title = "Background Zoom Amount",
                            summary = if (zoomDisabled) {
                                "Paused while Disable Background Zoom is ON"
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
                }

                item(key = "qs_apply") {
                    SectionHeader("Apply Immediately")
                    SettingsGroupCard {
                        Box(modifier = Modifier.padding(16.dp)) {
                            CompactPillButton(
                                label = "Restart SystemUI & Control Center",
                                highlighted = true,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    state.restartProcess(
                                        "cmd_restart_systemui,cmd_restart_upslide",
                                        "pkill -f '[c]om.vivo.upslide'; pkill -x com.android.systemui || killall com.android.systemui",
                                        "SystemUI & Control Center"
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    SuperDialog(
        title = "Custom Carrier Label",
        summary = "Leave empty for stock carrier name (letters, numbers & spaces)",
        show = showCarrierDialog,
        onDismissRequest = { showCarrierDialog.value = false }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(LiquidPalette.chipBg(isDark))
                    .border(0.5.dp, LiquidPalette.divider(isDark), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                if (carrierDraft.isEmpty()) {
                    Text(
                        text = "e.g. LiquidOS",
                        color = LiquidPalette.summary(isDark),
                        fontSize = 14.sp
                    )
                }
                BasicTextField(
                    value = carrierDraft,
                    onValueChange = { s ->
                        carrierDraft = s.filter { it.isLetterOrDigit() || it == ' ' || it == '-' || it == '.' }.take(24)
                    },
                    singleLine = true,
                    textStyle = TextStyle(color = LiquidPalette.title(isDark), fontSize = 15.sp),
                    cursorBrush = SolidColor(accent),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("LiquidOS", "5G-A", "Origin").forEach { preset ->
                    CompactPillButton(
                        label = preset,
                        modifier = Modifier.weight(1f),
                        onClick = { carrierDraft = preset }
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        state.setString("persist.land.sb_carrier_custom", "none")
                        showCarrierDialog.value = false
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Stock")
                }
                Button(
                    onClick = {
                        val cleaned = carrierDraft.trim().replace(' ', '_')
                        state.setString(
                            "persist.land.sb_carrier_custom",
                            cleaned.ifEmpty { "none" }
                        )
                        showCarrierDialog.value = false
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColorsPrimary()
                ) {
                    Text("Apply")
                }
            }
        }
    }
}
