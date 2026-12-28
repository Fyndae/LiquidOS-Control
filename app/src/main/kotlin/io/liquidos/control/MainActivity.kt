package io.liquidos.control

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

private data class DockTab(val label: String, val icon: ImageVector)

class MainActivity : ComponentActivity() {

    private lateinit var state: LiquidState

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        state = LiquidState(applicationContext)

        setContent {
            val isDark = isSystemInDarkTheme()
            val colors = if (isDark) darkColorScheme() else lightColorScheme()
            MiuixTheme(colors = colors) {
                LiquidControlRoot(state = state, isDark = isDark)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        state.start()
    }

    override fun onStop() {
        super.onStop()
        state.stop()
    }
}

private fun buildStatusQsIcon(): ImageVector =
    ImageVector.Builder(
        name = "StatusQs",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(4f, 7f); lineTo(20f, 7f)
            moveTo(4f, 17f); lineTo(20f, 17f)
            moveTo(9f, 4.5f); lineTo(9f, 9.5f)
            moveTo(15f, 14.5f); lineTo(15f, 19.5f)
        }
    }.build()

private fun buildDropletIcon(): ImageVector =
    ImageVector.Builder(
        name = "Droplet",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(12f, 2.8f)
            curveTo(12f, 2.8f, 5.5f, 10.2f, 5.5f, 14.5f)
            curveTo(5.5f, 18.2f, 8.4f, 21.2f, 12f, 21.2f)
            curveTo(15.6f, 21.2f, 18.5f, 18.2f, 18.5f, 14.5f)
            curveTo(18.5f, 10.2f, 12f, 2.8f, 12f, 2.8f)
            close()
        }
    }.build()

private fun buildAreasIcon(): ImageVector =
    ImageVector.Builder(
        name = "Areas",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(4f, 4f); lineTo(10f, 4f); lineTo(10f, 10f); lineTo(4f, 10f); close()
            moveTo(14f, 4f); lineTo(20f, 4f); lineTo(20f, 10f); lineTo(14f, 10f); close()
            moveTo(4f, 14f); lineTo(10f, 14f); lineTo(10f, 20f); lineTo(4f, 20f); close()
            moveTo(14f, 14f); lineTo(20f, 14f); lineTo(20f, 20f); lineTo(14f, 20f); close()
        }
    }.build()

@Composable
private fun LiquidControlRoot(state: LiquidState, isDark: Boolean) {
    val tabs = remember {
        listOf(
            DockTab("Island", Icons.Outlined.Home),
            DockTab("Status", buildStatusQsIcon()),
            DockTab("Glass", buildDropletIcon()),
            DockTab("Areas", buildAreasIcon()),
            DockTab("More", Icons.Outlined.Settings)
        )
    }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabs.size })
    val scope = rememberCoroutineScope()
    val backdrop = rememberLayerBackdrop()
    val showRestart = remember { mutableStateOf(false) }
    val accent = LiquidPalette.accent(isDark)
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    CompositionLocalProvider(
        LocalLiquidBackdrop provides backdrop,
        LocalIsDark provides isDark
    ) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0)
        ) { _ ->
            Box(modifier = Modifier.fillMaxSize()) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxSize()
                        .layerBackdrop(backdrop),
                    beyondViewportPageCount = 0,
                    userScrollEnabled = false
                ) { page ->
                    when (page) {
                        0 -> IslandPage(state = state, onOpenRestartDialog = { showRestart.value = true })
                        1 -> StatusQsPage(state = state, onOpenRestartDialog = { showRestart.value = true })
                        2 -> GlassPage(state = state, onOpenRestartDialog = { showRestart.value = true })
                        3 -> AreasPage(state = state, onOpenRestartDialog = { showRestart.value = true })
                        else -> MorePage(state = state, onOpenRestartDialog = { showRestart.value = true })
                    }
                }

                // Smooth fade scrim behind the floating dock so scrolled content never peeks under the corners
                val bgScrim = LiquidPalette.screenBg(isDark)
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(navBottom + 96.dp)
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.45f to bgScrim.copy(alpha = 0.72f),
                                1.0f to bgScrim
                            )
                        )
                )

                LiquidBottomTabs(
                    selectedTabIndex = { pagerState.currentPage },
                    onTabSelected = { idx ->
                        if (idx != pagerState.currentPage) {
                            scope.launch {
                                if (kotlin.math.abs(pagerState.currentPage - idx) > 1) {
                                    pagerState.scrollToPage(idx)
                                } else {
                                    pagerState.animateScrollToPage(idx)
                                }
                            }
                        }
                    },
                    backdrop = backdrop,
                    tabsCount = tabs.size,
                    isDark = isDark,
                    accentColor = accent,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp)
                        .padding(bottom = navBottom + 16.dp)
                ) {
                    tabs.forEachIndexed { idx, tab ->
                        val selected = pagerState.currentPage == idx
                        val tint = if (selected) accent else LiquidPalette.title(isDark).copy(alpha = 0.72f)
                        LiquidBottomTab(
                            onClick = {
                                if (idx != pagerState.currentPage) {
                                    scope.launch {
                                        if (kotlin.math.abs(pagerState.currentPage - idx) > 1) {
                                            pagerState.scrollToPage(idx)
                                        } else {
                                            pagerState.animateScrollToPage(idx)
                                        }
                                    }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                modifier = Modifier.size(20.dp),
                                tint = tint
                            )
                            Text(
                                text = tab.label,
                                color = tint,
                                fontSize = 10.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            QuickRestartDialog(state = state, show = showRestart)
        }
    }
}
