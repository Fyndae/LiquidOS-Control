package io.liquidos.control

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.LayerBackdrop
import top.yukonga.miuix.kmp.basic.Text

val LocalLiquidBackdrop = compositionLocalOf<LayerBackdrop?> { null }
val LocalIsDark = compositionLocalOf { true }

object LiquidPalette {
    fun screenBg(isDark: Boolean): Color = if (isDark) Color(0xFF000000) else Color(0xFFF5F5F7)
    fun cardBg(isDark: Boolean): Color = if (isDark) Color(0xFF1A1A1C) else Color(0xFFFFFFFF)
    fun title(isDark: Boolean): Color = if (isDark) Color(0xFFF2F2F7) else Color(0xFF111113)
    fun summary(isDark: Boolean): Color = if (isDark) Color(0xFF8E8E93) else Color(0xFF6E6E73)
    fun section(isDark: Boolean): Color = if (isDark) Color(0xFF8E8E93) else Color(0xFF6E6E73)
    fun chevron(isDark: Boolean): Color = if (isDark) Color(0xFF6E6E73) else Color(0xFFB0B0B6)
    fun divider(isDark: Boolean): Color = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.07f)
    fun accent(isDark: Boolean): Color = if (isDark) Color(0xFF4B8BFF) else Color(0xFF007AFF)
    fun chipBg(isDark: Boolean): Color = if (isDark) Color(0xFF28282C) else Color(0xFFEEEEF2)
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier) {
    val isDark = LocalIsDark.current
    Text(
        text = title,
        color = LiquidPalette.section(isDark),
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 7.dp)
    )
}

@Composable
fun SettingsGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val isDark = LocalIsDark.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(LiquidPalette.cardBg(isDark)),
        content = content
    )
}

@Composable
private fun RowDivider() {
    val isDark = LocalIsDark.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
            .height(0.5.dp)
            .background(LiquidPalette.divider(isDark))
    )
}

@Composable
fun LocalToggleRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    title: String,
    summary: String? = null,
    showDivider: Boolean = true
) {
    val isDark = LocalIsDark.current
    if (showDivider) RowDivider()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = LiquidPalette.title(isDark),
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium
            )
            if (!summary.isNullOrEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = summary,
                    color = LiquidPalette.summary(isDark),
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp
                )
            }
        }
        LiquidGlassSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            surfaceColor = LiquidPalette.cardBg(isDark),
            isDark = isDark,
            accentColor = LiquidPalette.accent(isDark)
        )
    }
}

@Composable
fun LiquidToggleRow(
    state: LiquidState,
    key: String,
    defaultValue: Boolean,
    title: String,
    summary: String? = null,
    showDivider: Boolean = true
) {
    val isDark = LocalIsDark.current
    val checked = state.getBool(key, defaultValue)
    if (showDivider) RowDivider()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { state.setBool(key, !checked) }
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = LiquidPalette.title(isDark),
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium
            )
            if (!summary.isNullOrEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = summary,
                    color = LiquidPalette.summary(isDark),
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp
                )
            }
        }
        LiquidGlassSwitch(
            checked = checked,
            onCheckedChange = { state.setBool(key, it) },
            surfaceColor = LiquidPalette.cardBg(isDark),
            isDark = isDark,
            accentColor = LiquidPalette.accent(isDark)
        )
    }
}

@Composable
fun LiquidSliderRow(
    state: LiquidState,
    key: String,
    defaultValue: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    title: String,
    summary: String? = null,
    valueFormatter: (Float) -> String,
    propFormatter: (Float) -> String,
    showDivider: Boolean = true
) {
    val isDark = LocalIsDark.current
    val persisted = state.getFloat(key, defaultValue).coerceIn(valueRange.start, valueRange.endInclusive)
    var localVal by remember(key, state.revision) { mutableFloatStateOf(persisted) }
    val syncEps = ((valueRange.endInclusive - valueRange.start) * 0.015f).coerceAtLeast(0.006f)
    LaunchedEffect(persisted) {
        if (abs(localVal - persisted) > syncEps) {
            localVal = persisted
        }
    }

    if (showDivider) RowDivider()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 13.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                color = LiquidPalette.title(isDark),
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = valueFormatter(localVal),
                color = LiquidPalette.accent(isDark),
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        if (!summary.isNullOrEmpty()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = summary,
                color = LiquidPalette.summary(isDark),
                fontSize = 12.5.sp,
                lineHeight = 16.sp
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        LiquidGlassSlider(
            value = localVal,
            onValueChange = { v ->
                localVal = v
                state.setSliderValue(key, propFormatter(v), isFinal = false)
            },
            onValueChangeFinished = {
                state.setSliderValue(key, propFormatter(localVal), isFinal = true)
            },
            valueRange = valueRange,
            surfaceColor = LiquidPalette.cardBg(isDark),
            isDark = isDark,
            accentColor = LiquidPalette.accent(isDark)
        )
    }
}

@Composable
fun LiquidSegmentedRow(
    state: LiquidState,
    key: String,
    defaultValue: String,
    title: String,
    summary: String? = null,
    values: List<String>,
    labels: List<String>,
    showDivider: Boolean = true
) {
    val isDark = LocalIsDark.current
    val current = state.getString(key, defaultValue)
    val accent = LiquidPalette.accent(isDark)

    if (showDivider) RowDivider()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 13.dp)
    ) {
        Text(
            text = title,
            color = LiquidPalette.title(isDark),
            fontSize = 15.5.sp,
            fontWeight = FontWeight.Medium
        )
        if (!summary.isNullOrEmpty()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = summary,
                color = LiquidPalette.summary(isDark),
                fontSize = 12.5.sp,
                lineHeight = 16.sp
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(13.dp))
                .background(LiquidPalette.chipBg(isDark))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            values.forEachIndexed { idx, v ->
                val selected = current.equals(v, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) accent else Color.Transparent)
                        .clickable { state.setString(key, v) }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = labels[idx],
                        color = if (selected) Color.White else LiquidPalette.title(isDark).copy(alpha = 0.8f),
                        fontSize = 12.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun LiquidAreaControlRow(
    state: LiquidState,
    spec: SystemAreaSpec,
    showDivider: Boolean = true
) {
    val isDark = LocalIsDark.current
    val enableKey = "persist.land.sysglass_area_${spec.id}"
    val profKey = "persist.land.sysglass_prof_${spec.id}"
    val blurKey = "persist.land.sysglass_blur_${spec.id}"
    val tintKey = "persist.land.sysglass_tint_${spec.id}"
    val refrKey = "persist.land.sysglass_refr_${spec.id}"
    val lightKey = "persist.land.sysglass_light_${spec.id}"
    val upgKey = "persist.land.sysglass_upg_${spec.id}"
    val bgDimKey = "persist.land.sysglass_bgdim_${spec.id}"
    val expKey = "persist.land.sysglass_exp_${spec.id}"
    val darkFloorKey = "persist.land.sysglass_darkfloor_${spec.id}"

    val enabled = state.getBool(enableKey, true)
    val rawProf = state.getString(profKey, "default").lowercase()
    val currentProf = when (rawProf) {
        "global" -> "default"
        "clear" -> "realistic"
        "kyant" -> "liquid"
        "realistic", "liquid", "frosted" -> rawProf
        else -> "default"
    }
    val curBlur = state.getFloat(blurKey, 1.0f).coerceIn(0.0f, 2.5f)
    val curTint = state.getFloat(tintKey, 1.0f).coerceIn(0.0f, 2.0f)
    val curRefr = state.getFloat(refrKey, 1.0f).coerceIn(0.0f, 2.0f)
    val curLight = state.getFloat(lightKey, 1.0f).coerceIn(0.0f, 2.0f)
    val curUpg = state.getString(upgKey, "global").lowercase()
    val curBgDim = state.getFloat(bgDimKey, 0.0f).coerceIn(-0.80f, 0.60f)
    val curExp = state.getFloat(expKey, 0.0f).coerceIn(-0.55f, 0.80f)
    val curDarkFloor = state.getFloat(darkFloorKey, 1.0f).coerceIn(0.0f, 2.0f)

    val hasCustomTuning = abs(curBlur - 1.0f) > 0.02f
            || abs(curTint - 1.0f) > 0.02f
            || abs(curRefr - 1.0f) > 0.02f
            || abs(curLight - 1.0f) > 0.02f
            || abs(curBgDim) > 0.02f
            || abs(curExp) > 0.02f
            || abs(curDarkFloor - 1.0f) > 0.02f
            || curUpg != "global"

    var expanded by rememberSaveable(spec.id) { mutableStateOf(false) }
    val accent = LiquidPalette.accent(isDark)

    val profValues = listOf("default", "realistic", "liquid", "frosted")
    val profLabels = listOf("Global", "Realistic", "Liquid", "Frosted")

    if (showDivider) RowDivider()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 13.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { state.setBool(enableKey, !enabled) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = spec.title,
                    color = LiquidPalette.title(isDark),
                    fontSize = 15.5.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = spec.subtitle,
                    color = LiquidPalette.summary(isDark),
                    fontSize = 12.sp,
                    lineHeight = 15.5.sp
                )
            }
            LiquidGlassSwitch(
                checked = enabled,
                onCheckedChange = { state.setBool(enableKey, it) },
                surfaceColor = LiquidPalette.cardBg(isDark),
                isDark = isDark,
                accentColor = accent
            )
        }

        AnimatedVisibility(visible = enabled) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(LiquidPalette.chipBg(isDark))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    profValues.forEachIndexed { idx, v ->
                        val sel = currentProf.equals(v, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .weight(if (idx == 2) 1.25f else 1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (sel) accent else Color.Transparent)
                                .clickable { state.setString(profKey, v) }
                                .padding(vertical = 6.dp, horizontal = 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = profLabels[idx],
                                color = if (sel) Color.White else LiquidPalette.summary(isDark),
                                fontSize = 11.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Expandable per-area Blur & Liquid Glass management toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (expanded || hasCustomTuning) accent.copy(alpha = 0.10f)
                            else LiquidPalette.chipBg(isDark).copy(alpha = 0.65f)
                        )
                        .clickable { expanded = !expanded }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (hasCustomTuning) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(accent)
                            )
                        }
                        Text(
                            text = if (hasCustomTuning) "Blur & Liquid Glass (Custom)" else "Blur & Liquid Glass Controls",
                            color = if (expanded || hasCustomTuning) accent else LiquidPalette.summary(isDark),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        text = if (expanded) "▴" else "▾",
                        color = if (expanded || hasCustomTuning) accent else LiquidPalette.summary(isDark),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                AnimatedVisibility(visible = expanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(LiquidPalette.chipBg(isDark).copy(alpha = if (isDark) 0.60f else 0.72f))
                            .border(0.5.dp, LiquidPalette.divider(isDark), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Per-area Frosted Blur -> Liquid Glass toggle
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Upgrade Frosted Blur → Liquid Glass",
                                color = LiquidPalette.title(isDark),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(LiquidPalette.cardBg(isDark))
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                val upgVals = listOf("global", "on", "off")
                                val upgLbls = listOf("Follow Global", "Force Glass", "Keep Frosted")
                                upgVals.forEachIndexed { idx, v ->
                                    val sel = curUpg == v
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (sel) accent else Color.Transparent)
                                            .clickable { state.setString(upgKey, v) }
                                            .padding(vertical = 6.dp, horizontal = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = upgLbls[idx],
                                            color = if (sel) Color.White else LiquidPalette.summary(isDark),
                                            fontSize = 11.sp,
                                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        AreaMiniSlider(
                            state = state,
                            key = blurKey,
                            defaultValue = 1.00f,
                            valueRange = 0.0f..2.5f,
                            label = "Blur Strength"
                        )
                        AreaMiniSlider(
                            state = state,
                            key = tintKey,
                            defaultValue = 1.00f,
                            valueRange = 0.0f..2.0f,
                            label = "Glass Tint / Clarity"
                        )
                        AreaMiniSlider(
                            state = state,
                            key = refrKey,
                            defaultValue = 1.00f,
                            valueRange = 0.0f..2.0f,
                            label = "Liquid Refraction"
                        )
                        AreaMiniSlider(
                            state = state,
                            key = lightKey,
                            defaultValue = 1.00f,
                            valueRange = 0.0f..2.0f,
                            label = "Edge Rim Highlight"
                        )
                        AreaMiniSlider(
                            state = state,
                            key = bgDimKey,
                            defaultValue = 0.00f,
                            valueRange = -0.80f..0.60f,
                            label = "Background Dim / Bright",
                            valueFormatter = { v ->
                                val pct = (v * 100f).roundToInt()
                                when {
                                    pct < 0 -> "${pct}% Dim"
                                    pct > 0 -> "+${pct}% Bright"
                                    else -> "Global (0%)"
                                }
                            }
                        )
                        AreaMiniSlider(
                            state = state,
                            key = expKey,
                            defaultValue = 0.00f,
                            valueRange = -0.55f..0.80f,
                            label = "HDR Light Exposure",
                            valueFormatter = { v ->
                                val pct = (v * 100f).roundToInt()
                                when {
                                    pct < 0 -> "${pct}%"
                                    pct > 0 -> "+${pct}%"
                                    else -> "Global (0%)"
                                }
                            }
                        )
                        AreaMiniSlider(
                            state = state,
                            key = darkFloorKey,
                            defaultValue = 1.00f,
                            valueRange = 0.0f..2.0f,
                            label = "Dark Glass Floor",
                            valueFormatter = { v ->
                                when {
                                    v <= 0.02f -> "0.00x (Off)"
                                    abs(v - 1.0f) < 0.03f -> "1.00x (Global)"
                                    else -> String.format(Locale.US, "%.2fx", v)
                                }
                            }
                        )

                        CompactPillButton(
                            label = "Reset Area to Defaults",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { state.resetAreaTuning(spec.id, spec.title) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AreaMiniSlider(
    state: LiquidState,
    key: String,
    defaultValue: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    label: String,
    valueFormatter: (Float) -> String = { String.format(Locale.US, "%.2fx", it) }
) {
    val isDark = LocalIsDark.current
    val persisted = state.getFloat(key, defaultValue).coerceIn(valueRange.start, valueRange.endInclusive)
    var localVal by remember(key, state.revision) { mutableFloatStateOf(persisted) }
    val syncEps = ((valueRange.endInclusive - valueRange.start) * 0.015f).coerceAtLeast(0.006f)
    LaunchedEffect(persisted) {
        if (abs(localVal - persisted) > syncEps) {
            localVal = persisted
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                color = LiquidPalette.title(isDark),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = valueFormatter(localVal),
                color = LiquidPalette.accent(isDark),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(modifier = Modifier.height(5.dp))
        LiquidGlassSlider(
            value = localVal,
            onValueChange = { v ->
                localVal = v
                state.setSliderValue(key, String.format(Locale.US, "%.2f", v), isFinal = false)
            },
            onValueChangeFinished = {
                state.setSliderValue(key, String.format(Locale.US, "%.2f", localVal), isFinal = true)
            },
            valueRange = valueRange,
            surfaceColor = LiquidPalette.chipBg(isDark),
            isDark = isDark,
            accentColor = LiquidPalette.accent(isDark)
        )
    }
}

@Composable
fun LiquidActionRow(
    title: String,
    summary: String? = null,
    trailing: String? = null,
    trailingColor: Color? = null,
    showDivider: Boolean = true,
    onClick: () -> Unit
) {
    val isDark = LocalIsDark.current
    if (showDivider) RowDivider()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = LiquidPalette.title(isDark),
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium
            )
            if (!summary.isNullOrEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = summary,
                    color = LiquidPalette.summary(isDark),
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp
                )
            }
        }
        if (!trailing.isNullOrEmpty()) {
            Text(
                text = trailing,
                color = trailingColor ?: LiquidPalette.summary(isDark),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
        }
        Text(
            text = "›",
            color = LiquidPalette.chevron(isDark),
            fontSize = 20.sp,
            fontWeight = FontWeight.Light
        )
    }
}

@Composable
fun LiquidInfoRow(
    title: String,
    value: String,
    valueColor: Color? = null,
    showDivider: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    val isDark = LocalIsDark.current
    if (showDivider) RowDivider()
    val mod = if (onClick != null) {
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp)
    } else {
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 14.dp)
    }
    Row(
        modifier = mod,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            color = LiquidPalette.title(isDark),
            fontSize = 15.5.sp,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = value,
            color = valueColor ?: LiquidPalette.summary(isDark),
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
fun CompactPillButton(
    label: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    val isDark = LocalIsDark.current
    val accent = LiquidPalette.accent(isDark)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (highlighted) accent.copy(alpha = 0.16f) else LiquidPalette.chipBg(isDark))
            .border(
                width = 0.6.dp,
                color = if (highlighted) accent.copy(alpha = 0.5f) else LiquidPalette.divider(isDark),
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (highlighted) accent else LiquidPalette.title(isDark),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
