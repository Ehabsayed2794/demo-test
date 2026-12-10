package com.estemshan.game.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.StartOffsetType
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.estemshan.game.ui.theme.DisplayFamily
import com.estemshan.game.ui.theme.EstemshanColors
import com.estemshan.game.ui.theme.MonoFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------------------------------------------------------------------------
// Target: Compose BOM 2024.10.01 / Kotlin 1.9.25.
// Uses project theme tokens (EstemshanColors, DisplayFamily, MonoFamily) from
// com.estemshan.game.ui.theme. Splash-specific metallic/backdrop stops from
// "MADE - Logo & Loading.html" are scoped privately below.
//
// Note: DisplayFamily (Marcellus in theme) substitutes the reference Cormorant
// serif display family from the HTML prototype.
// ---------------------------------------------------------------------------

private object SplashPalette {
    // Stage backdrop radial gradient stops
    val BgTop = Color(0xFF17150F)
    val BgMid = Color(0xFF0A0908)
    val BgEdge = Color(0xFF040404)

    // Reference metallic golds
    val GoldLight = Color(0xFFF7E9BF)
    val GoldTrackHighlight = Color(0xFFF4E2B0)
    val Gold = Color(0xFFC9A24B)
    val GoldDeep = Color(0xFF8A6A24)

    // Reference metallic silvers
    val SilverTop = Color(0xFFFFFFFF)
    val SilverMid = Color(0xFFC9CCD2)
    val SilverBottom = Color(0xFF7D828B)

    // Track surface
    val ProgressTrack = Color.White.copy(alpha = 0.08f)
}

private const val SPADE_SVG_PATH =
    "M50,7 C50,7 18,37 18,59 C18,73 29,82 40,79 C45,78 48,74 49,69 " +
        "C49,69 47,87 37,93 L63,93 C53,87 51,69 51,69 C52,74 55,78 60,79 " +
        "C71,82 82,73 82,59 C82,37 50,7 50,7 Z"

private data class SoundwaveBarSpec(
    val x: Float,
    val y: Float,
    val height: Float,
    val entranceDelayMs: Int,
    val pulseDelayMs: Int,
)

private val SOUNDWAVE_BARS = listOf(
    SoundwaveBarSpec(x = 35.0f, y = 47.0f, height = 18.0f, entranceDelayMs = 1600, pulseDelayMs = 1600),
    SoundwaveBarSpec(x = 40.0f, y = 42.0f, height = 28.0f, entranceDelayMs = 1680, pulseDelayMs = 1720),
    SoundwaveBarSpec(x = 45.0f, y = 37.0f, height = 38.0f, entranceDelayMs = 1760, pulseDelayMs = 1500),
    SoundwaveBarSpec(x = 49.5f, y = 33.0f, height = 46.0f, entranceDelayMs = 1840, pulseDelayMs = 1800),
    SoundwaveBarSpec(x = 54.0f, y = 37.0f, height = 38.0f, entranceDelayMs = 1920, pulseDelayMs = 1620),
    SoundwaveBarSpec(x = 59.0f, y = 42.0f, height = 28.0f, entranceDelayMs = 2000, pulseDelayMs = 1900),
    SoundwaveBarSpec(x = 64.0f, y = 47.0f, height = 18.0f, entranceDelayMs = 2080, pulseDelayMs = 1550),
)

private val OutlineEasing = CubicBezierEasing(0.65f, 0.02f, 0.30f, 1.0f)
private val ProgressEasing = CubicBezierEasing(0.40f, 0.00f, 0.10f, 1.0f)

@Composable
fun SplashScreen() {
    val outlineProgress = remember { Animatable(0f) }
    val fillAlpha = remember { Animatable(0f) }
    val barAlphas = remember { List(SOUNDWAVE_BARS.size) { Animatable(0f) } }
    val wordProgress = remember { Animatable(0f) }
    val tagProgress = remember { Animatable(0f) }
    val progressEntrance = remember { Animatable(0f) }
    val loadFraction = remember { Animatable(0f) }
    val shimmerActive = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        // 1) Outline draw-in: 0% -> 100% over 2100ms
        launch {
            outlineProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 2100, easing = OutlineEasing),
            )
        }
        // 2) Spade interior fill: 0 -> 1 over 1100ms starting at 1500ms
        launch {
            fillAlpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 1100,
                    delayMillis = 1500,
                    easing = FastOutSlowInEasing,
                ),
            )
        }
        // 3) Soundwave bar fade-ins: 400ms each starting at 1600ms (+80ms stagger)
        SOUNDWAVE_BARS.forEachIndexed { index, spec ->
            launch {
                barAlphas[index].animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = 400,
                        delayMillis = spec.entranceDelayMs,
                        easing = FastOutSlowInEasing,
                    ),
                )
            }
        }
        // 4) Shimmer sweep begins after 1800ms
        launch {
            delay(1800L)
            shimmerActive.snapTo(1f)
        }
        // 5) "MADE" wordmark rise+fade at 2000ms (900ms)
        launch {
            wordProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 900,
                    delayMillis = 2000,
                    easing = FastOutSlowInEasing,
                ),
            )
        }
        // 6) Tagline rise+fade at 2350ms (900ms)
        launch {
            tagProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 900,
                    delayMillis = 2350,
                    easing = FastOutSlowInEasing,
                ),
            )
        }
        // 7) Progress container fade-in at 2500ms (800ms)
        launch {
            progressEntrance.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 800,
                    delayMillis = 2500,
                    easing = FastOutSlowInEasing,
                ),
            )
        }
        // 8) Progress bar fill: 2500ms delay -> 82% at 70% of 2600ms -> 100% at end
        launch {
            delay(2500L)
            loadFraction.animateTo(
                targetValue = 1f,
                animationSpec = keyframes {
                    durationMillis = 2600
                    0f at 0 using ProgressEasing
                    0.82f at 1820 using ProgressEasing
                    1f at 2600
                },
            )
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "splashLoop")

    // Soundwave bar Y-scale pulse: 1150ms period, .35f <-> 1.0f, staggered phases
    val barScaleValues = SOUNDWAVE_BARS.mapIndexed { index, spec ->
        val animatedScale by infiniteTransition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 575, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
                initialStartOffset = StartOffset(
                    offsetMillis = spec.pulseDelayMs % 1150,
                    offsetType = StartOffsetType.FastForward,
                ),
            ),
            label = "barPulse$index",
        )
        animatedScale
    }

    // Shimmer sweep: 2600ms cycle, sweeps across first ~40% of cycle (-60 -> +60)
    val shimmerCycle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmerCycle",
    )

    val density = LocalDensity.current
    val risePx = remember(density) { with(density) { 8.dp.toPx() } }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(EstemshanColors.Background),
        contentAlignment = Alignment.Center,
    ) {
        val scale = if (maxWidth == Dp.Infinity || maxHeight == Dp.Infinity) {
            1f
        } else {
            minOf(maxWidth / 932.dp, maxHeight / 430.dp).coerceAtLeast(0f)
        }

        Box(
            modifier = Modifier
                .requiredSize(width = 932.dp, height = 430.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin.Center
                }
                .drawBehind {
                    drawSplashBackdrop()
                },
        ) {
            // Centered Hero Stack (slightly offset upward for bottom progress bar breathing room)
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = 44.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                SplashSpadeMark(
                    outlineProgress = outlineProgress.value,
                    fillAlpha = fillAlpha.value,
                    barAlphas = barAlphas.map { it.value },
                    barScaleYs = barScaleValues,
                    shimmerCycle = shimmerCycle,
                    shimmerEnabled = shimmerActive.value,
                    modifier = Modifier.size(150.dp),
                )

                Spacer(modifier = Modifier.height(14.dp))

                // MADE Wordmark: ~44sp DisplayFamily, .42em tracking, silver vertical gradient
                Text(
                    text = "MADE",
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .padding(start = 18.5.dp) // compensates trailing .42em tracking for optical centering
                        .graphicsLayer {
                            val p = wordProgress.value
                            alpha = p
                            translationY = risePx * (1f - p)
                        },
                    style = TextStyle(
                        fontFamily = DisplayFamily,
                        fontSize = 44.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.42.em,
                        lineHeight = 44.sp,
                        brush = Brush.verticalGradient(
                            0.00f to SplashPalette.SilverTop,
                            0.42f to SplashPalette.SilverMid,
                            1.00f to SplashPalette.SilverBottom,
                        ),
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.60f),
                            offset = Offset(0f, 1f),
                            blurRadius = 2f,
                        ),
                    ),
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Tagline: ~13sp DisplayFamily, .34em tracking, #C9A24B
                Text(
                    text = "SMART BOTS · REAL VOICES",
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .padding(start = 4.4.dp) // compensates trailing .34em tracking
                        .graphicsLayer {
                            val p = tagProgress.value
                            alpha = p
                            translationY = risePx * (1f - p)
                        },
                    style = TextStyle(
                        fontFamily = DisplayFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.34.em,
                        lineHeight = 16.sp,
                        color = SplashPalette.Gold,
                    ),
                )
            }

            // Bottom-pinned Progress Indicator (150dp wide, bottom padding 28dp)
            SplashProgressSection(
                entranceAlpha = progressEntrance.value,
                progressFraction = loadFraction.value,
                risePx = risePx,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 28.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Stage Backdrop
// ---------------------------------------------------------------------------

private fun DrawScope.drawSplashBackdrop() {
    // 1) Base radial gradient centered at (50%, 6%): #17150F 0% -> #0A0908 46% -> #040404 100%
    val baseCenterX = size.width * 0.50f
    val baseCenterY = size.height * 0.06f
    // CSS radial size 120% x 80% is the ending-shape DIAMETER, so the
    // ellipse radii are halved (60% x 40%) — same correction as the
    // lobby glow.
    val baseRadiusX = (size.width * 0.60f).coerceAtLeast(1f)
    val baseRadiusY = (size.height * 0.40f).coerceAtLeast(1f)

    withTransform({
        scale(
            scaleX = 1f,
            scaleY = baseRadiusY / baseRadiusX,
            pivot = Offset(baseCenterX, baseCenterY),
        )
    }) {
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to SplashPalette.BgTop,
                0.46f to SplashPalette.BgMid,
                1.00f to SplashPalette.BgEdge,
                center = Offset(baseCenterX, baseCenterY),
                radius = baseRadiusX,
            ),
            radius = baseRadiusX,
            center = Offset(baseCenterX, baseCenterY),
        )
    }

    // 2) Faint gold vignette radial at (50%, 42%): gold alpha .10 fading to transparent by 70%
    val vigCenterX = size.width * 0.50f
    val vigCenterY = size.height * 0.42f
    // CSS radial size 60% x 40% is likewise a diameter: radii are 30% x 20%.
    val vigRadiusX = (size.width * 0.30f).coerceAtLeast(1f)
    val vigRadiusY = (size.height * 0.20f).coerceAtLeast(1f)

    withTransform({
        scale(
            scaleX = 1f,
            scaleY = vigRadiusY / vigRadiusX,
            pivot = Offset(vigCenterX, vigCenterY),
        )
    }) {
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to SplashPalette.Gold.copy(alpha = 0.10f),
                0.70f to Color.Transparent,
                1.00f to Color.Transparent,
                center = Offset(vigCenterX, vigCenterY),
                radius = vigRadiusX,
            ),
            radius = vigRadiusX,
            center = Offset(vigCenterX, vigCenterY),
        )
    }
}

// ---------------------------------------------------------------------------
// Animated Spade & Soundwave Canvas Mark (100x100 viewBox scaled to 150dp)
// ---------------------------------------------------------------------------

@Composable
private fun SplashSpadeMark(
    outlineProgress: Float,
    fillAlpha: Float,
    barAlphas: List<Float>,
    barScaleYs: List<Float>,
    shimmerCycle: Float,
    shimmerEnabled: Float,
    modifier: Modifier = Modifier,
) {
    val spadePath = remember {
        PathParser().parsePathString(SPADE_SVG_PATH).toPath()
    }
    val pathMeasure = remember(spadePath) {
        PathMeasure().apply { setPath(spadePath, false) }
    }
    val outlineSegmentPath = remember { Path() }
    val shimmerBandPath = remember { Path() }

    val goldDiagonalBrush = remember {
        Brush.linearGradient(
            0.00f to SplashPalette.GoldLight,
            0.45f to SplashPalette.Gold,
            1.00f to SplashPalette.GoldDeep,
            start = Offset(0f, 0f),
            end = Offset(100f, 100f),
        )
    }

    Canvas(
        modifier = modifier.semantics {
            contentDescription = "MADE emblem"
        },
    ) {
        withTransform({
            scale(
                scaleX = size.width / 100f,
                scaleY = size.height / 100f,
                pivot = Offset.Zero,
            )
        }) {
            // 1) Spade fill (vertical gold gradient, alpha 0.16 top -> 0.04 bottom)
            if (fillAlpha > 0f) {
                drawPath(
                    path = spadePath,
                    brush = Brush.verticalGradient(
                        0.0f to SplashPalette.Gold.copy(alpha = 0.16f * fillAlpha),
                        1.0f to SplashPalette.GoldDeep.copy(alpha = 0.04f * fillAlpha),
                        startY = 0f,
                        endY = 100f,
                    ),
                )
            }

            // 2) Soundwave bars clipped inside the spade path
            clipPath(spadePath) {
                SOUNDWAVE_BARS.forEachIndexed { index, spec ->
                    val barAlpha = barAlphas.getOrElse(index) { 0f }
                    if (barAlpha > 0f) {
                        val scaleY = barScaleYs.getOrElse(index) { 1f }
                        val barCenterX = spec.x + 1.5f
                        val barCenterY = spec.y + spec.height * 0.5f

                        withTransform({
                            scale(
                                scaleX = 1f,
                                scaleY = scaleY,
                                pivot = Offset(barCenterX, barCenterY),
                            )
                        }) {
                            drawRoundRect(
                                brush = goldDiagonalBrush,
                                topLeft = Offset(spec.x, spec.y),
                                size = Size(width = 3f, height = spec.height),
                                cornerRadius = CornerRadius(1.5f, 1.5f),
                                alpha = barAlpha,
                            )
                        }
                    }
                }
            }

            // 3) Outline draw-in via PathMeasure.getSegment
            val progress = outlineProgress.coerceIn(0f, 1f)
            if (progress > 0f) {
                outlineSegmentPath.reset()
                pathMeasure.getSegment(
                    startDistance = 0f,
                    stopDistance = pathMeasure.length * progress,
                    destination = outlineSegmentPath,
                    startWithMoveTo = true,
                )
                drawPath(
                    path = outlineSegmentPath,
                    brush = goldDiagonalBrush,
                    style = Stroke(
                        width = 3f,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }

            // 4) Skewed (-18 deg) translucent white shimmer band inside spade clip
            if (shimmerEnabled > 0f && shimmerCycle <= 0.40f) {
                val sweepFraction = (shimmerCycle / 0.40f).coerceIn(0f, 1f)
                val translateX = -60f + 120f * sweepFraction
                val shimmerAlpha = if (shimmerCycle <= 0.18f) {
                    (shimmerCycle / 0.18f) * 0.90f
                } else {
                    ((0.40f - shimmerCycle) / 0.22f).coerceIn(0f, 1f) * 0.90f
                } * shimmerEnabled

                if (shimmerAlpha > 0.005f) {
                    val skewOffset = -32.49197f // 100 * tan(-18 deg)
                    val bandWidth = 26f
                    val cos18 = cos(Math.toRadians(18.0)).toFloat()
                    val sin18 = sin(Math.toRadians(18.0)).toFloat()

                    shimmerBandPath.reset()
                    shimmerBandPath.moveTo(translateX, 0f)
                    shimmerBandPath.lineTo(translateX + bandWidth, 0f)
                    shimmerBandPath.lineTo(translateX + bandWidth + skewOffset, 100f)
                    shimmerBandPath.lineTo(translateX + skewOffset, 100f)
                    shimmerBandPath.close()

                    clipPath(spadePath) {
                        drawPath(
                            path = shimmerBandPath,
                            brush = Brush.linearGradient(
                                0.0f to Color.Transparent,
                                0.5f to Color.White.copy(alpha = 0.55f * shimmerAlpha),
                                1.0f to Color.Transparent,
                                start = Offset(translateX, 0f),
                                end = Offset(
                                    translateX + bandWidth * cos18 * cos18,
                                    bandWidth * cos18 * sin18,
                                ),
                            ),
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Progress Track & Percent Text
// ---------------------------------------------------------------------------

@Composable
private fun SplashProgressSection(
    entranceAlpha: Float,
    progressFraction: Float,
    risePx: Float,
    modifier: Modifier = Modifier,
) {
    val clamped = progressFraction.coerceIn(0f, 1f)
    val percent = (clamped * 100f).roundToInt().coerceIn(0, 100)

    Column(
        modifier = modifier
            .width(150.dp)
            .graphicsLayer {
                alpha = entranceAlpha
                translationY = risePx * (1f - entranceAlpha)
            }
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = clamped,
                    range = 0f..1f,
                )
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(SplashPalette.ProgressTrack),
        ) {
            if (clamped > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(clamped)
                        .fillMaxHeight()
                        .background(
                            Brush.horizontalGradient(
                                0.0f to SplashPalette.GoldDeep,
                                0.5f to SplashPalette.GoldTrackHighlight,
                                1.0f to SplashPalette.Gold,
                            ),
                        ),
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = "$percent%",
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(start = 3.3.dp), // optical centering for .30em tracking
            style = TextStyle(
                fontFamily = MonoFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Normal,
                letterSpacing = 0.30.em,
                lineHeight = 14.sp,
                color = SplashPalette.SilverBottom,
            ),
        )
    }
}

// ---------------------------------------------------------------------------
// Preview (932 x 430 Landscape)
// ---------------------------------------------------------------------------

@Preview(
    name = "Splash Screen",
    widthDp = 932,
    heightDp = 430,
    showBackground = true,
    backgroundColor = 0xFF0D0A07,
)
@Composable
private fun SplashScreenPreview() {
    SplashScreen()
}
