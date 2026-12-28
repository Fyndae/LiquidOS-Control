package io.liquidos.control

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.tanh

@Composable
fun RowScope.LiquidBottomTab(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .weight(1f)
            .fillMaxHeight()
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        content = content
    )
}

@Composable
fun LiquidBottomTabs(
    selectedTabIndex: () -> Int,
    onTabSelected: (Int) -> Unit,
    backdrop: Backdrop,
    tabsCount: Int,
    isDark: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val latestOnSelect by rememberUpdatedState(onTabSelected)

    val containerBg = if (isDark) Color(0xCC18181B) else Color(0xD9FFFFFF)
    val pillBg = if (isDark) Color(0x34FFFFFF) else Color(0x66FFFFFF)
    val tabsBackdrop = rememberLayerBackdrop()
    val combinedBackdrop = rememberCombinedBackdrop(backdrop, tabsBackdrop)

    BoxWithConstraints(
        modifier = modifier
            .height(64.dp)
            .fillMaxWidth(),
        contentAlignment = Alignment.CenterStart
    ) {
        val totalWidthPx = with(density) { maxWidth.toPx() }
        val padPx = with(density) { 4.dp.toPx() }
        val innerWidthPx = (totalWidthPx - padPx * 2f).coerceAtLeast(1f)
        val tabWidthPx = innerWidthPx / tabsCount.coerceAtLeast(1)

        val offsetAnimation = remember { Animatable(0f) }
        val maxPanelShiftPx = with(density) { 4.dp.toPx() }
        val computePanelOffsetPx: () -> Float = {
            val frac = (offsetAnimation.value / totalWidthPx.coerceAtLeast(1f)).coerceIn(-1f, 1f)
            maxPanelShiftPx * frac.sign * EaseOut.transform(abs(frac))
        }

        var currentIndex by remember { mutableIntStateOf(selectedTabIndex()) }
        val dampedDrag = remember(scope, tabsCount, tabWidthPx) {
            DampedDragAnimation(
                animationScope = scope,
                initialValue = selectedTabIndex().toFloat(),
                valueRange = 0f..(tabsCount - 1).coerceAtLeast(1).toFloat(),
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = 1.24f,
                onDragStarted = {},
                onDragStopped = {
                    val target = targetValue.roundToInt().coerceIn(0, tabsCount - 1)
                    if (target != currentIndex) {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    currentIndex = target
                    animateToValue(target.toFloat())
                    scope.launch {
                        offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f))
                    }
                },
                onDrag = { _, dragAmount ->
                    val delta = (dragAmount.x / tabWidthPx) * if (isLtr) 1f else -1f
                    updateValue((targetValue + delta).coerceIn(0f, (tabsCount - 1).toFloat()))
                    scope.launch {
                        offsetAnimation.snapTo(offsetAnimation.value + dragAmount.x)
                    }
                }
            )
        }

        LaunchedEffect(selectedTabIndex) {
            snapshotFlow { selectedTabIndex() }
                .collectLatest { idx ->
                    currentIndex = idx
                    dampedDrag.animateToValue(idx.toFloat())
                }
        }
        LaunchedEffect(dampedDrag) {
            snapshotFlow { currentIndex }
                .drop(1)
                .collectLatest { idx ->
                    latestOnSelect(idx)
                }
        }

        val interactiveHighlight = remember(scope, tabWidthPx, isLtr) {
            InteractiveHighlight(
                animationScope = scope,
                position = { sz, _ ->
                    val panelShift = computePanelOffsetPx()
                    Offset(
                        x = if (isLtr) (dampedDrag.value + 0.5f) * tabWidthPx + panelShift
                        else sz.width - (dampedDrag.value + 0.5f) * tabWidthPx + panelShift,
                        y = sz.height / 2f
                    )
                }
            )
        }

        // Outer Kyant AndroidLiquidGlass capsule shell
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = computePanelOffsetPx()
                    val p = dampedDrag.pressProgress
                    val s = lerp(1f, 1f + 12.dp.toPx() / size.width.coerceAtLeast(1f), p)
                    scaleX = s
                    scaleY = s
                }
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    effects = {
                        vibrancy()
                        blur(8.dp.toPx())
                        val minDim = size.minDimension
                        if (minDim > 8f) {
                            val maxR = minDim * 0.45f
                            lens(
                                refractionHeight = 22.dp.toPx().coerceAtMost(maxR),
                                refractionAmount = 24.dp.toPx().coerceAtMost(maxR),
                                depthEffect = true
                            )
                        }
                    },
                    highlight = { Highlight.Default.copy(alpha = if (isDark) 0.58f else 0.78f) },
                    shadow = {
                        Shadow(
                            radius = 14.dp,
                            color = Color.Black.copy(alpha = if (isDark) 0.45f else 0.16f)
                        )
                    },
                    onDrawSurface = { drawRect(containerBg) }
                )
                .then(interactiveHighlight.modifier)
                .padding(4.dp)
        ) {
            // Sliding refractive Liquid Glass lens with damped velocity stretch (deferred offset = zero recomposition!)
            val pillWidthDp = with(density) { tabWidthPx.toDp() }
            Box(
                modifier = Modifier
                    .offset {
                        val xOffsetPx = ((if (isLtr) dampedDrag.value else (tabsCount - 1 - dampedDrag.value)) * tabWidthPx).roundToInt()
                        IntOffset(xOffsetPx, 0)
                    }
                    .width(pillWidthDp)
                    .height(56.dp)
                    .graphicsLayer {
                        val vel = (dampedDrag.velocity / 12f).coerceIn(-0.22f, 0.22f)
                        scaleX = dampedDrag.scaleX / (1f - vel * 0.65f)
                        scaleY = dampedDrag.scaleY * (1f - vel * 0.22f)
                    }
                    .then(interactiveHighlight.gestureModifier)
                    .then(dampedDrag.modifier)
                    .drawBackdrop(
                        backdrop = combinedBackdrop,
                        shape = { CircleShape },
                        effects = {
                            val p = dampedDrag.pressProgress
                            blur(8.dp.toPx() * (1f - 0.5f * p))
                            val minDim = size.minDimension
                            if (minDim > 8f) {
                                val maxR = minDim * 0.45f
                                lens(
                                    refractionHeight = lerp(7.dp.toPx(), 12.dp.toPx(), p).coerceAtMost(maxR),
                                    refractionAmount = lerp(9.dp.toPx(), 16.dp.toPx(), p).coerceAtMost(maxR),
                                    chromaticAberration = p > 0.05f
                                )
                            }
                        },
                        highlight = { Highlight.Default.copy(alpha = lerp(0.70f, 0.96f, dampedDrag.pressProgress)) },
                        shadow = { Shadow(radius = 8.dp, color = Color.Black.copy(alpha = if (isDark) 0.30f else 0.14f)) },
                        innerShadow = {
                            val p = dampedDrag.pressProgress
                            InnerShadow(radius = lerp(3.dp.value, 7.dp.value, p).dp, alpha = lerp(0.22f, 0.45f, p))
                        },
                        onDrawSurface = {
                            val p = dampedDrag.pressProgress
                            drawRect(pillBg.copy(alpha = pillBg.alpha * (1f - 0.35f * p)))
                        }
                    )
            )

            // Tab icons + labels rendered above and captured into tabsBackdrop
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(tabsBackdrop),
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
    }
}

@Composable
fun LiquidGlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    surfaceColor: Color,
    isDark: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val latestChecked by rememberUpdatedState(checked)
    val latestOnChange by rememberUpdatedState(onCheckedChange)

    val trackOff = if (isDark) Color(0xFF343438) else Color(0xFFD6D6DC)
    val trackW = 54.dp
    val trackH = 30.dp
    val thumbW = 28.dp
    val thumbH = 24.dp
    val density = LocalDensity.current
    val maxTravelPx = with(density) { (trackW - thumbW - 6.dp).toPx() }

    var didDrag by remember { mutableStateOf(false) }
    var fraction by remember { mutableFloatStateOf(if (checked) 1f else 0f) }

    val damped = remember(scope, maxTravelPx) {
        DampedDragAnimation(
            animationScope = scope,
            initialValue = if (checked) 1f else 0f,
            valueRange = 0f..1f,
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = 1.32f,
            onDragStarted = {},
            onDragStopped = {
                val target = if (didDrag) targetValue >= 0.5f else !latestChecked
                didDrag = false
                fraction = if (target) 1f else 0f
                animateToValue(fraction)
                if (target != latestChecked) {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    latestOnChange(target)
                }
            },
            onDrag = { _, dragAmount ->
                if (!didDrag && abs(dragAmount.x) > 0.25f) didDrag = true
                val delta = dragAmount.x / maxTravelPx.coerceAtLeast(1f)
                fraction = (if (isLtr) fraction + delta else fraction - delta).coerceIn(0f, 1f)
            }
        )
    }

    LaunchedEffect(fraction) {
        damped.updateValue(fraction)
    }
    LaunchedEffect(checked) {
        val target = if (checked) 1f else 0f
        if (target != fraction) {
            fraction = target
            damped.animateToValue(target)
        }
    }

    Box(
        modifier = modifier
            .size(trackW, trackH),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .drawBehind {
                    val f = damped.value.coerceIn(0f, 1f)
                    drawRect(
                        Color(
                            red = lerp(trackOff.red, accentColor.red, f),
                            green = lerp(trackOff.green, accentColor.green, f),
                            blue = lerp(trackOff.blue, accentColor.blue, f),
                            alpha = 1f
                        )
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        latestOnChange(!latestChecked)
                    }
                }
        )

        // Zero-offscreen-RenderNode 120Hz Liquid Glass Switch Thumb
        Box(
            modifier = Modifier
                .padding(start = 3.dp)
                .offset {
                    val xPx = (damped.value.coerceIn(0f, 1f) * maxTravelPx).roundToInt()
                    IntOffset(if (isLtr) xPx else -xPx, 0)
                }
                .size(thumbW, thumbH)
                .graphicsLayer {
                    val vel = (damped.velocity / 50f).coerceIn(-0.2f, 0.2f)
                    scaleX = damped.scaleX / (1f - vel * 0.75f)
                    scaleY = damped.scaleY * (1f - vel * 0.25f)
                    shadowElevation = 3.dp.toPx() * (1f + 0.4f * damped.pressProgress)
                    shape = CircleShape
                    clip = false
                }
                .then(damped.modifier)
                .drawBehind {
                    val p = damped.pressProgress.coerceIn(0f, 1f)
                    val cr = CornerRadius(size.height / 2f, size.height / 2f)
                    val f = damped.value.coerceIn(0f, 1f)
                    val tintBeneath = Color(
                        red = lerp(trackOff.red, accentColor.red, f),
                        green = lerp(trackOff.green, accentColor.green, f),
                        blue = lerp(trackOff.blue, accentColor.blue, f),
                        alpha = 1f
                    )
                    // Translucent water-glass body when pressed, crisp pearl-white when resting
                    if (p > 0.01f) {
                        drawRoundRect(
                            color = tintBeneath.copy(alpha = 0.24f * p),
                            cornerRadius = cr
                        )
                    }
                    drawRoundRect(
                        color = Color.White.copy(alpha = lerp(0.97f, 0.48f, p)),
                        cornerRadius = cr
                    )
                    // Specular directional rim bevel
                    val strokePx = lerp(1.0.dp.toPx(), 1.5.dp.toPx(), p)
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = lerp(0.95f, 1.0f, p)),
                                Color.White.copy(alpha = lerp(0.30f, 0.65f, p))
                            ),
                            start = Offset.Zero,
                            end = Offset(size.width, size.height)
                        ),
                        cornerRadius = cr,
                        style = Stroke(width = strokePx)
                    )
                }
        )
    }
}

@Composable
fun LiquidGlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    surfaceColor: Color,
    isDark: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)

    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-5f)
    var lastHapticStep by remember { mutableIntStateOf(-1) }
    var didDrag by remember { mutableStateOf(false) }

    val trackBg = if (isDark) Color(0xFF2C2C30) else Color(0xFFE0E0E6)
    val thumbW = 34.dp
    val thumbH = 22.dp

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        val totalPx = with(density) { maxWidth.toPx() }
        val thumbPx = with(density) { thumbW.toPx() }
        val usablePx = (totalPx - thumbPx).coerceAtLeast(1f)

        val damped = remember(scope, valueRange, usablePx) {
            DampedDragAnimation(
                animationScope = scope,
                initialValue = value.coerceIn(valueRange),
                valueRange = valueRange,
                visibilityThreshold = span * 0.002f,
                initialScale = 1f,
                pressedScale = 1.32f,
                onDragStarted = {},
                onDragStopped = {
                    if (didDrag) {
                        latestOnChange(targetValue)
                    }
                    didDrag = false
                    latestOnFinished()
                },
                onDrag = { _, dragAmount ->
                    if (!didDrag && abs(dragAmount.x) > 0.15f) didDrag = true
                    val delta = span * (dragAmount.x / usablePx)
                    val next = (if (isLtr) targetValue + delta else targetValue - delta).coerceIn(valueRange)
                    val frac = ((next - valueRange.start) / span).coerceIn(0f, 1f)
                    val step = (frac * 20f).roundToInt()
                    if (step != lastHapticStep) {
                        lastHapticStep = step
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    latestOnChange(next)
                }
            )
        }

        LaunchedEffect(value) {
            val clamped = value.coerceIn(valueRange)
            if (abs(damped.targetValue - clamped) > span * 0.004f) {
                damped.updateValue(clamped)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(valueRange, usablePx) {
                    detectTapGestures { offset ->
                        val f = ((offset.x - thumbPx / 2f) / usablePx).coerceIn(0f, 1f)
                        val target = (if (isLtr) valueRange.start + f * span else valueRange.endInclusive - f * span)
                            .coerceIn(valueRange)
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        damped.animateToValue(target)
                        latestOnChange(target)
                        latestOnFinished()
                    }
                },
            contentAlignment = Alignment.CenterStart
        ) {
            // Track (drawn in drawBehind phase for zero-recomposition 120Hz dragging!)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .drawBehind {
                        drawRect(trackBg)
                        val prog = damped.progress.coerceIn(0f, 1f)
                        val fillW = size.width * prog
                        if (fillW > 0f) {
                            val left = if (isLtr) 0f else (size.width - fillW)
                            val cr = size.height / 2f
                            drawRoundRect(
                                color = accentColor,
                                topLeft = Offset(left, 0f),
                                size = Size(fillW, size.height),
                                cornerRadius = CornerRadius(cr, cr)
                            )
                        }
                    }
            )

            // Zero-offscreen-RenderNode 120Hz Liquid Glass Slider Thumb
            Box(
                modifier = Modifier
                    .offset {
                        val xOffset = (damped.progress.coerceIn(0f, 1f) * usablePx).roundToInt()
                        IntOffset(if (isLtr) xOffset else -xOffset, 0)
                    }
                    .size(thumbW, thumbH)
                    .graphicsLayer {
                        val vel = (damped.velocity / 12f).coerceIn(-0.22f, 0.22f)
                        scaleX = damped.scaleX / (1f - vel * 0.72f)
                        scaleY = damped.scaleY * (1f - vel * 0.24f)
                        shadowElevation = 3.5.dp.toPx() * (1f + 0.45f * damped.pressProgress)
                        shape = CircleShape
                        clip = false
                    }
                    .then(damped.modifier)
                    .drawBehind {
                        val p = damped.pressProgress.coerceIn(0f, 1f)
                        val cr = CornerRadius(size.height / 2f, size.height / 2f)
                        if (p > 0.01f) {
                            drawRoundRect(
                                color = accentColor.copy(alpha = 0.22f * p),
                                cornerRadius = cr
                            )
                        }
                        drawRoundRect(
                            color = Color.White.copy(alpha = lerp(0.97f, 0.44f, p)),
                            cornerRadius = cr
                        )
                        val strokePx = lerp(1.0.dp.toPx(), 1.6.dp.toPx(), p)
                        drawRoundRect(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 1.0f),
                                    accentColor.copy(alpha = lerp(0.15f, 0.55f, p)),
                                    Color.White.copy(alpha = lerp(0.35f, 0.78f, p))
                                ),
                                start = Offset.Zero,
                                end = Offset(size.width, size.height)
                            ),
                            cornerRadius = cr,
                            style = Stroke(width = strokePx)
                        )
                    }
            )
        }
    }
}

@Composable
fun LiquidActionButton(
    onClick: () -> Unit,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    tint: Color = Color.Unspecified,
    surfaceColor: Color = Color.Unspecified,
    content: @Composable RowScope.() -> Unit
) {
    val scope = rememberCoroutineScope()
    val interactiveHighlight = remember(scope) { InteractiveHighlight(scope) }

    Row(
        modifier = modifier
            .drawBackdrop(
                backdrop = backdrop,
                shape = { CircleShape },
                effects = {
                    vibrancy()
                    blur(3.dp.toPx())
                    val minDim = size.minDimension
                    if (minDim > 8f) {
                        val maxR = minDim * 0.45f
                        lens(
                            refractionHeight = 12.dp.toPx().coerceAtMost(maxR),
                            refractionAmount = 22.dp.toPx().coerceAtMost(maxR)
                        )
                    }
                },
                layerBlock = {
                    val w = size.width.coerceAtLeast(1f)
                    val h = size.height.coerceAtLeast(1f)
                    val p = interactiveHighlight.pressProgress
                    val baseScale = lerp(1f, 1f + 4.dp.toPx() / h, p)
                    val maxOff = size.minDimension
                    val off = interactiveHighlight.offset
                    if (maxOff > 1f) {
                        translationX = maxOff * tanh(0.05f * off.x / maxOff)
                        translationY = maxOff * tanh(0.05f * off.y / maxOff)
                    }
                    val maxDragScale = 4.dp.toPx() / h
                    val ang = atan2(off.y, off.x)
                    scaleX = baseScale + maxDragScale * abs(cos(ang) * off.x / size.maxDimension.coerceAtLeast(1f)) * (w / h).coerceAtMost(1f)
                    scaleY = baseScale + maxDragScale * abs(sin(ang) * off.y / size.maxDimension.coerceAtLeast(1f)) * (h / w).coerceAtMost(1f)
                },
                onDrawSurface = {
                    if (tint.isSpecified) {
                        drawRect(tint, blendMode = BlendMode.Hue)
                        drawRect(tint.copy(alpha = 0.72f))
                    }
                    if (surfaceColor.isSpecified) {
                        drawRect(surfaceColor)
                    }
                }
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .then(interactiveHighlight.modifier)
            .then(interactiveHighlight.gestureModifier)
            .height(44.dp)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
fun LiquidGlassPreviewCard(
    state: LiquidState,
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDark.current
    val enabled = state.getBool("persist.land.sysglass", true)
    val blurMult = state.getFloat("persist.land.sysglass_blur", 1.0f)
    val tintMult = state.getFloat("persist.land.sysglass_tint", 1.0f)
    val refrMult = state.getFloat("persist.land.sysglass_refr", 1.0f)
    val refrRMult = state.getFloat("persist.land.sysglass_refr_r", 1.0f)
    val lightMult = state.getFloat("persist.land.sysglass_light", 1.0f)
    val lightAngle = state.getFloat("persist.land.sysglass_light_angle", 0f)
    val disp = state.getFloat("persist.land.sysglass_disp", 0.0f)
    val lens = state.getFloat("persist.land.sysglass_lens", 0.0f)
    val sat = state.getFloat("persist.land.sysglass_sat", 1.0f)

    val blurDp = (blurMult * 6f).coerceIn(0f, 22f)
    val tintAlpha = (tintMult * 0.26f).coerceIn(0f, 0.75f)
    val refrAmountDp = (refrMult * 22f).coerceIn(0f, 44f)
    val refrHeightDp = (refrRMult * 14f).coerceIn(0f, 34f)
    val highlightAlpha = (lightMult * 0.50f).coerceIn(0f, 0.92f)
    val angleDeg = if (lightAngle > 0.5f) lightAngle else 45f

    val cardBackdrop = rememberLayerBackdrop()
    var lensOffset by remember { mutableStateOf(Offset.Zero) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(LiquidPalette.cardBg(isDark))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                top.yukonga.miuix.kmp.basic.Text(
                    text = "Liquid Glass Live Preview",
                    color = LiquidPalette.title(isDark),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                top.yukonga.miuix.kmp.basic.Text(
                    text = "Drag the lens below — mirrors your active Glass sliders",
                    color = LiquidPalette.summary(isDark),
                    fontSize = 11.5.sp
                )
            }
            top.yukonga.miuix.kmp.basic.Text(
                text = if (enabled) "ACTIVE" else "OFF",
                color = if (enabled) Color(0xFF34C759) else LiquidPalette.summary(isDark),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
                .clip(RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.Center
        ) {
            val density = LocalDensity.current
            val maxDx = with(density) { ((maxWidth - 176.dp).coerceAtLeast(16.dp) * 0.5f).toPx() }
            val maxDy = with(density) { ((maxHeight - 96.dp).coerceAtLeast(16.dp) * 0.5f).toPx() }
            // Vivid mesh pattern + text behind the interactive refractive lens
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(cardBackdrop)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                Color(0xFF0A2463),
                                Color(0xFF3E92CC),
                                Color(0xFF7B2CBF),
                                Color(0xFFFF6B6B),
                                Color(0xFFFFD166)
                            )
                        )
                    )
                    .padding(14.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFFF4D6D))
                        )
                        Box(
                            modifier = Modifier
                                .size(64.dp, 36.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF2EC4B6))
                        )
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFFFBE0B))
                        )
                    }
                    top.yukonga.miuix.kmp.basic.Text(
                        text = "LIQUID OPTICS • AGSL SDF • ORIGINOS 7",
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(26.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.85f))
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(26.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF111118).copy(alpha = 0.80f))
                        )
                    }
                }
            }

            // Draggable Kyant0 Lens Disc
            Box(
                modifier = Modifier
                    .offset { IntOffset(lensOffset.x.roundToInt(), lensOffset.y.roundToInt()) }
                    .size(width = 176.dp, height = 96.dp)
                    .pointerInput(maxDx, maxDy) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            lensOffset = Offset(
                                (lensOffset.x + dragAmount.x).coerceIn(-maxDx, maxDx),
                                (lensOffset.y + dragAmount.y).coerceIn(-maxDy, maxDy)
                            )
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = { lensOffset = Offset.Zero })
                    }
                    .drawBackdrop(
                        backdrop = cardBackdrop,
                        shape = { RoundedCornerShape(28.dp) },
                        effects = {
                            if (enabled) {
                                if (sat >= 1.05f) vibrancy()
                                if (blurDp > 0.1f) blur(blurDp.dp.toPx())
                                val minDim = size.minDimension
                                if (minDim > 8f && (refrHeightDp > 0.2f || refrAmountDp > 0.2f)) {
                                    val maxR = minDim * 0.45f
                                    lens(
                                        refractionHeight = refrHeightDp.dp.toPx().coerceAtMost(maxR),
                                        refractionAmount = refrAmountDp.dp.toPx().coerceAtMost(maxR),
                                        depthEffect = lens > 0.01f,
                                        chromaticAberration = disp > 0.03f
                                    )
                                }
                            }
                        },
                        highlight = {
                            if (!enabled || highlightAlpha <= 0.01f) {
                                null
                            } else {
                                Highlight(
                                    alpha = highlightAlpha,
                                    style = HighlightStyle.Default(
                                        intensity = 0.60f,
                                        angle = angleDeg * (PI / 180f).toFloat(),
                                        falloff = 1.2f
                                    )
                                )
                            }
                        },
                        shadow = {
                            Shadow(radius = 12.dp, color = Color.Black.copy(alpha = 0.28f))
                        },
                        onDrawSurface = {
                            if (enabled && tintAlpha > 0.01f) {
                                drawRect(
                                    (if (isDark) Color(0xFF141418) else Color.White)
                                        .copy(alpha = tintAlpha)
                                )
                            }
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                top.yukonga.miuix.kmp.basic.Text(
                    text = if (enabled) "Liquid Glass" else "Disabled",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
