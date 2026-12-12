package com.estemshan.game.ui.lobby

import com.estemshan.game.ui.theme.BodyFamily
import com.estemshan.game.ui.theme.DisplayFamily
import com.estemshan.game.ui.theme.EstemshanColors
import com.estemshan.game.ui.theme.MonoFamily

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.StartOffsetType
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

// ---------------------------------------------------------------------------
// Target: Compose BOM 2024.10.01 / Kotlin 1.9.25.
//
// Fonts: shared theme families (DisplayFamily / BodyFamily / MonoFamily),
// backed by the real files in res/font.
//
// Required res/font weights:
// - DisplayFamily: 400
// - BodyFamily: 400, 500, 600, 700
// - Spline Sans Mono: 500, 600 (Note: S06 room code CSS also requests 700)
// - Noto Naskh Arabic: 400, 600, 700
// (Note: S06_CreateRoom_932x430.html pairs Cormorant Garamond 500/600/700 for
//  display serif; mapped here to DisplayFamily system fallback for theme parity.)
//
// INTEGRATOR SWAP NOTES:
// 1. Delete standalone EstemshanColors, font vals, and UiLanguage below and
//    import the shared theme/localization types from your project packages.
// 2. Wire `onCopyClick` to Android ClipboardManager (`LocalClipboardManager` or
//    ClipData) at the call site; the visual "Copied" / "اتنسخ" toast inside
//    this screen triggers immediately on click for 1400ms.
// 3. Localization defaults to system locale (`ar` -> AR else EN) with a draft
//    in-screen EN/AR pill; replace or bind to app locale on integration.
// ---------------------------------------------------------------------------



// Exact S06_CreateRoom_932x430.html :root and element stops
private object CreatedRoomPalette {
    val Bg = Color(0xFF0D0A07)
    val Panel = Color(0xFF15110B)
    val Line = Color(0xFFC9A24B).copy(alpha = 0.24f)
    val Gold = Color(0xFFC9A24B)
    val GoldHi = Color(0xFFF4E2B0)
    val GoldLo = Color(0xFF8A6A24)
    val GoldLight = Color(0xFFF7E9BF)
    val Ink = Color(0xFFDCDAD4)
    val InkDim = Color(0xFFA09D94)
    val ButtonInk = Color(0xFF1A1308)
    val CopyBg = Color(0xFF120E08)
    val ToastBg = Color(0xFF1D170D)
    val Scrim = Color.Black.copy(alpha = 0.32f)
    val Shadow = Color.Black.copy(alpha = 0.65f)
}


@Immutable
private data class CreatedRoomStrings(
    val title: String,
    val body: String,
    val copy: String,
    val copied: String,
    val done: String,
)

private val EnStrings = CreatedRoomStrings(
    title = "Room created",
    body = "Share this code with your friends:",
    copy = "Copy code",
    copied = "Copied",
    done = "Done",
)

private val ArStrings = CreatedRoomStrings(
    title = "القعدة اترست وجاهزة",
    body = "ابعت الكود للتلاتة وخليهم يلحقوا القعدة! 🃏",
    copy = "كوبي",
    copied = "اتنسخ",
    done = "تمام يا معلم! ✅",
)

private const val COPY_TOAST_DURATION_MS = 1400L

@Composable
fun CreatedRoomDialogDesign(
    code: String,
    busy: Boolean,
    onCopyClick: () -> Unit,
    onDismiss: () -> Unit,
    initialLanguage: UiLanguage? = null,
    modifier: Modifier = Modifier,
) {
    val resolvedInitialLanguage = remember(initialLanguage) {
        initialLanguage ?: if (Locale.getDefault().language.equals("ar", ignoreCase = true)) {
            UiLanguage.AR
        } else {
            UiLanguage.EN
        }
    }
    var activeLanguage by remember(resolvedInitialLanguage) {
        mutableStateOf(resolvedInitialLanguage)
    }

    val isArabic = activeLanguage == UiLanguage.AR
    val strings = if (isArabic) ArStrings else EnStrings
    val contentLayoutDirection = if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr

    var toastVisible by remember { mutableStateOf(false) }
    var toastTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(toastTrigger) {
        if (toastTrigger > 0) {
            toastVisible = true
            delay(COPY_TOAST_DURATION_MS)
            toastVisible = false
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(EstemshanColors.Background),
        contentAlignment = Alignment.Center,
    ) {
        val scale = if (maxWidth == Dp.Infinity || maxHeight == Dp.Infinity) {
            1f
        } else {
            minOf(maxWidth / 932.dp, maxHeight / 430.dp).coerceAtLeast(0f)
        }

        // Physical LTR coordinates on the 932x430 stage keep the language pill
        // (top-right), dialog card (left 176dp, top 52dp), and toast (left 22dp,
        // bottom 14dp) pinned at identical physical screen coordinates in EN & AR.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(
                modifier = Modifier
                    .requiredSize(width = 932.dp, height = 430.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin.Center
                    }
                    .drawBehind {
                        drawCreatedRoomBackdrop()
                    },
            ) {
                // Full-stage modal scrim: blocks touches behind the dialog without
                // exposing a clickable TalkBack node.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(CreatedRoomPalette.Scrim)
                        .pointerInput(Unit) {},
                )

                // Dialog panel: left 176dp, top 52dp, width 580dp, height 344dp
                val panelShape = RoundedCornerShape(16.dp)
                Box(
                    modifier = Modifier
                        .offset(x = 176.dp, y = 52.dp)
                        .size(width = 580.dp, height = 344.dp)
                        .semantics { dialog() }
                        .shadow(
                            elevation = 24.dp,
                            shape = panelShape,
                            clip = false,
                            ambientColor = CreatedRoomPalette.Shadow,
                            spotColor = CreatedRoomPalette.Shadow,
                        )
                        .clip(panelShape)
                        .background(CreatedRoomPalette.Panel)
                        .border(width = 1.dp, color = CreatedRoomPalette.Line, shape = panelShape)
                        .padding(start = 28.dp, top = 16.dp, end = 28.dp, bottom = 22.dp),
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides contentLayoutDirection) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            // Brand row (always LTR, height 36dp)
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Row(
                                    modifier = Modifier.height(36.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    AnimatedSpadeMark(modifier = Modifier.size(32.dp))
                                    Text(
                                        text = "MADE",
                                        modifier = Modifier.padding(start = 4.4.dp), // .2em tracking optical compensation
                                        style = TextStyle(
                                            fontFamily = DisplayFamily,
                                            fontSize = 22.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            letterSpacing = 0.20.em,
                                            lineHeight = 22.sp,
                                            color = CreatedRoomPalette.GoldHi,
                                        ),
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            // Title
                            Text(
                                text = strings.title,
                                textAlign = TextAlign.Center,
                                style = TextStyle(
                                    fontFamily = if (isArabic) BodyFamily else DisplayFamily,
                                    fontSize = if (isArabic) 27.sp else 30.sp,
                                    fontWeight = if (isArabic) FontWeight.Bold else FontWeight.SemiBold,
                                    lineHeight = if (isArabic) 37.8.sp else 34.5.sp,
                                    color = CreatedRoomPalette.GoldHi,
                                ),
                            )

                            Spacer(modifier = Modifier.height(4.dp))

                            // Body
                            Text(
                                text = strings.body,
                                textAlign = TextAlign.Center,
                                style = TextStyle(
                                    fontFamily = if (isArabic) BodyFamily else BodyFamily,
                                    fontSize = if (isArabic) 15.5.sp else 14.sp,
                                    lineHeight = if (isArabic) 24.8.sp else 21.sp,
                                    color = CreatedRoomPalette.InkDim,
                                ),
                            )

                            Spacer(modifier = Modifier.height(if (isArabic) 10.dp else 14.dp))

                            // Code pill (container always LTR; selectable & TalkBack-readable as-is)
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                val codeShape = RoundedCornerShape(12.dp)
                                Box(
                                    modifier = Modifier
                                        .clip(codeShape)
                                        .background(CreatedRoomPalette.Bg)
                                        .border(
                                            width = 1.dp,
                                            color = CreatedRoomPalette.Line,
                                            shape = codeShape,
                                        )
                                        .padding(
                                            start = 26.dp,
                                            top = 10.dp,
                                            end = 20.dp,
                                            bottom = 10.dp,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    SelectionContainer {
                                        Text(
                                            text = code,
                                            maxLines = 1,
                                            softWrap = false,
                                            style = TextStyle(
                                                fontFamily = MonoFamily,
                                                fontSize = 46.sp,
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 0.20.em,
                                                lineHeight = 50.6.sp,
                                                color = CreatedRoomPalette.Gold,
                                            ),
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            // Copy code button (300 x 40dp)
                            CopyCodeButton(
                                label = strings.copy,
                                isArabic = isArabic,
                                onClick = {
                                    onCopyClick()
                                    toastTrigger++
                                },
                            )

                            Spacer(modifier = Modifier.weight(1f))

                            // Done button (pinned to bottom via Spacer weight(1f), 300 x 46dp)
                            DoneActionButton(
                                label = strings.done,
                                busy = busy,
                                isArabic = isArabic,
                                onClick = onDismiss,
                            )
                        }
                    }
                }

                // Language pill: physical top 12dp, physical right 16dp (always LTR)
                LanguagePill(
                    selectedLanguage = activeLanguage,
                    onLanguageSelected = { activeLanguage = it },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 12.dp, end = 16.dp),
                )

                // Copied toast: physical left 22dp, bottom 14dp of the stage
                if (toastVisible) {
                    CompositionLocalProvider(LocalLayoutDirection provides contentLayoutDirection) {
                        CopiedToast(
                            text = strings.copied,
                            isArabic = isArabic,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 22.dp, bottom = 14.dp),
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Backdrop: radial-gradient(70% 75% at 50% 42%, gold@.12, transparent 62%)
// CSS percentage diameters 70% x 75% -> radii 35% x 37.5%.
// ---------------------------------------------------------------------------

private fun DrawScope.drawCreatedRoomBackdrop() {
    drawRect(color = CreatedRoomPalette.Bg)

    val centerX = size.width * 0.50f
    val centerY = size.height * 0.42f
    val radiusX = (size.width * 0.35f).coerceAtLeast(1f)
    val radiusY = (size.height * 0.375f).coerceAtLeast(1f)

    withTransform({
        scale(
            scaleX = 1f,
            scaleY = radiusY / radiusX,
            pivot = Offset(centerX, centerY),
        )
    }) {
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to CreatedRoomPalette.Gold.copy(alpha = 0.12f),
                0.62f to Color.Transparent,
                1.00f to Color.Transparent,
                center = Offset(centerX, centerY),
                radius = radiusX,
            ),
            radius = radiusX,
            center = Offset(centerX, centerY),
        )
    }
}

// ---------------------------------------------------------------------------
// Language Pill (44 x 30dp tabs, Role.Tab + selectableGroup)
// ---------------------------------------------------------------------------

@Composable
private fun LanguagePill(
    selectedLanguage: UiLanguage,
    onLanguageSelected: (UiLanguage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .border(width = 1.dp, color = CreatedRoomPalette.Line, shape = shape)
            .selectableGroup(),
    ) {
        LanguagePillTab(
            label = "EN",
            isSelected = selectedLanguage == UiLanguage.EN,
            onClick = { onLanguageSelected(UiLanguage.EN) },
        )
        LanguagePillTab(
            label = "AR",
            isSelected = selectedLanguage == UiLanguage.AR,
            onClick = { onLanguageSelected(UiLanguage.AR) },
        )
    }
}

@Composable
private fun LanguagePillTab(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Box(
        modifier = Modifier
            .size(width = 44.dp, height = 30.dp)
            .background(if (isSelected) CreatedRoomPalette.Gold else Color.Transparent)
            .then(
                if (isFocused) {
                    Modifier.border(width = 2.dp, color = CreatedRoomPalette.GoldHi)
                } else {
                    Modifier
                },
            )
            .selectable(
                selected = isSelected,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Tab,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = TextStyle(
                fontFamily = BodyFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.08.em,
                color = if (isSelected) CreatedRoomPalette.ButtonInk else CreatedRoomPalette.InkDim,
            ),
        )
    }
}

// ---------------------------------------------------------------------------
// Action Buttons & Toast
// ---------------------------------------------------------------------------

@Composable
private fun CopyCodeButton(
    label: String,
    isArabic: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Box(
        modifier = Modifier
            .size(width = 300.dp, height = 40.dp)
            .clip(shape)
            .background(CreatedRoomPalette.CopyBg)
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) CreatedRoomPalette.GoldHi else CreatedRoomPalette.Gold,
                shape = shape,
            )
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                contentDescription = label
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = TextStyle(
                fontFamily = if (isArabic) BodyFamily else BodyFamily,
                fontSize = if (isArabic) 15.sp else 13.sp,
                fontWeight = if (isArabic) FontWeight.Bold else FontWeight.SemiBold,
                letterSpacing = if (isArabic) 0.em else 0.03.em,
                color = CreatedRoomPalette.Gold,
            ),
        )
    }
}

@Composable
private fun DoneActionButton(
    label: String,
    busy: Boolean,
    isArabic: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(11.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val gradient = remember {
        Brush.verticalGradient(
            0.0f to CreatedRoomPalette.GoldHi,
            1.0f to CreatedRoomPalette.Gold,
        )
    }

    Box(
        modifier = Modifier
            .size(width = 300.dp, height = 46.dp)
            .alpha(if (busy) 0.50f else 1f)
            .clip(shape)
            .background(brush = gradient)
            .then(
                if (isFocused && !busy) {
                    Modifier.border(width = 2.dp, color = CreatedRoomPalette.GoldHi, shape = shape)
                } else {
                    Modifier
                },
            )
            .clickable(
                enabled = !busy,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                contentDescription = label
            }
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = CreatedRoomPalette.ButtonInk,
                    trackColor = CreatedRoomPalette.ButtonInk.copy(alpha = 0.30f),
                    strokeWidth = 2.dp,
                )
            }
            Text(
                text = label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                style = TextStyle(
                    fontFamily = if (isArabic) BodyFamily else BodyFamily,
                    fontSize = if (isArabic) 17.sp else 16.sp,
                    fontWeight = if (isArabic) FontWeight.Bold else FontWeight.SemiBold,
                    lineHeight = if (isArabic) 22.1.sp else 20.8.sp,
                    color = CreatedRoomPalette.ButtonInk,
                ),
            )
        }
    }
}

@Composable
private fun CopiedToast(
    text: String,
    isArabic: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(CreatedRoomPalette.ToastBg)
            .border(width = 1.dp, color = CreatedRoomPalette.Gold, shape = shape)
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .semantics {
                liveRegion = LiveRegionMode.Polite
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            maxLines = 1,
            style = TextStyle(
                fontFamily = if (isArabic) BodyFamily else BodyFamily,
                fontSize = if (isArabic) 15.sp else 13.sp,
                fontWeight = if (isArabic) FontWeight.Bold else FontWeight.SemiBold,
                color = CreatedRoomPalette.GoldHi,
            ),
        )
    }
}

// ---------------------------------------------------------------------------
// Animated MADE Spade Mark (32dp in brand row; exact splash mark timings)
// ---------------------------------------------------------------------------

private const val SPADE_SVG_PATH =
    "M50,7 C50,7 18,37 18,59 C18,73 29,82 40,79 C45,78 48,74 49,69 " +
        "C49,69 47,87 37,93 L63,93 C53,87 51,69 51,69 C52,74 55,78 60,79 " +
        "C71,82 82,73 82,59 C82,37 50,7 50,7 Z"

private val OutlineDrawEasing = CubicBezierEasing(0.65f, 0.02f, 0.30f, 1.0f)

private data class SoundwaveBarSpec(
    val x: Float,
    val y: Float,
    val height: Float,
    val entranceDelayMs: Int,
    val pulseDelayMs: Int,
)

private val ANIMATED_WAVE_BARS = listOf(
    SoundwaveBarSpec(x = 35.0f, y = 47.0f, height = 18.0f, entranceDelayMs = 1600, pulseDelayMs = 1600),
    SoundwaveBarSpec(x = 40.0f, y = 42.0f, height = 28.0f, entranceDelayMs = 1680, pulseDelayMs = 1720),
    SoundwaveBarSpec(x = 45.0f, y = 37.0f, height = 38.0f, entranceDelayMs = 1760, pulseDelayMs = 1500),
    SoundwaveBarSpec(x = 49.5f, y = 33.0f, height = 46.0f, entranceDelayMs = 1840, pulseDelayMs = 1800),
    SoundwaveBarSpec(x = 54.0f, y = 37.0f, height = 38.0f, entranceDelayMs = 1920, pulseDelayMs = 1620),
    SoundwaveBarSpec(x = 59.0f, y = 42.0f, height = 28.0f, entranceDelayMs = 2000, pulseDelayMs = 1900),
    SoundwaveBarSpec(x = 64.0f, y = 47.0f, height = 18.0f, entranceDelayMs = 2080, pulseDelayMs = 1550),
)

@Composable
private fun AnimatedSpadeMark(modifier: Modifier = Modifier) {
    val outlineProgress = remember { Animatable(0f) }
    val fillAlpha = remember { Animatable(0f) }
    val barAlphas = remember { List(ANIMATED_WAVE_BARS.size) { Animatable(0f) } }
    val shimmerActive = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            outlineProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 2100, easing = OutlineDrawEasing),
            )
        }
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
        ANIMATED_WAVE_BARS.forEachIndexed { index, spec ->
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
        launch {
            delay(1800L)
            shimmerActive.snapTo(1f)
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "createdRoomMarkLoop")
    val barScaleValues = ANIMATED_WAVE_BARS.mapIndexed { index, spec ->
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
            label = "createdRoomBarPulse$index",
        )
        animatedScale
    }

    val shimmerCycle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "createdRoomShimmerCycle",
    )

    val spadePath = remember {
        PathParser().parsePathString(SPADE_SVG_PATH).toPath()
    }
    val pathMeasure = remember(spadePath) {
        PathMeasure().apply { setPath(spadePath, false) }
    }
    val outlineSegmentPath = remember { Path() }
    val shimmerBandPath = remember { Path() }

    val goldStrokeBrush = remember {
        Brush.linearGradient(
            0.00f to CreatedRoomPalette.GoldLight,
            0.45f to CreatedRoomPalette.Gold,
            1.00f to CreatedRoomPalette.GoldLo,
            start = Offset(0f, 0f),
            end = Offset(100f, 100f),
        )
    }

    Canvas(
        modifier = modifier.semantics {
            contentDescription = "MADE mark"
        },
    ) {
        withTransform({
            scale(
                scaleX = size.width / 100f,
                scaleY = size.height / 100f,
                pivot = Offset.Zero,
            )
        }) {
            val fAlpha = fillAlpha.value
            if (fAlpha > 0f) {
                drawPath(
                    path = spadePath,
                    brush = Brush.verticalGradient(
                        0.00f to CreatedRoomPalette.Gold.copy(alpha = 0.16f * fAlpha),
                        1.00f to CreatedRoomPalette.GoldLo.copy(alpha = 0.04f * fAlpha),
                        startY = 0f,
                        endY = 100f,
                    ),
                )
            }

            clipPath(spadePath) {
                ANIMATED_WAVE_BARS.forEachIndexed { index, spec ->
                    val bAlpha = barAlphas.getOrElse(index) { null }?.value ?: 0f
                    if (bAlpha > 0f) {
                        val scaleY = barScaleValues.getOrElse(index) { 1f }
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
                                brush = goldStrokeBrush,
                                topLeft = Offset(spec.x, spec.y),
                                size = Size(width = 3f, height = spec.height),
                                cornerRadius = CornerRadius(1.5f, 1.5f),
                                alpha = bAlpha,
                            )
                        }
                    }
                }
            }

            val progress = outlineProgress.value.coerceIn(0f, 1f)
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
                    brush = goldStrokeBrush,
                    style = Stroke(
                        width = 3f,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }

            val shimOn = shimmerActive.value
            if (shimOn > 0f && shimmerCycle <= 0.40f) {
                val sweepFraction = (shimmerCycle / 0.40f).coerceIn(0f, 1f)
                val translateX = -60f + 120f * sweepFraction
                val shimmerAlpha = if (shimmerCycle <= 0.18f) {
                    (shimmerCycle / 0.18f) * 0.90f
                } else {
                    ((0.40f - shimmerCycle) / 0.22f).coerceIn(0f, 1f) * 0.90f
                } * shimOn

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
                            blendMode = BlendMode.Screen,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Previews (932 x 430 Landscape)
// ---------------------------------------------------------------------------

@Preview(
    name = "EN Default",
    widthDp = 932,
    heightDp = 430,
    showBackground = true,
    backgroundColor = 0xFF0D0A07,
)
@Composable
private fun CreatedRoomEnDefaultPreview() {
    MaterialTheme {
        CreatedRoomDialogDesign(
            code = "X7K2PQ",
            busy = false,
            onCopyClick = {},
            onDismiss = {},
            initialLanguage = UiLanguage.EN,
        )
    }
}

@Preview(
    name = "EN Busy",
    widthDp = 932,
    heightDp = 430,
    showBackground = true,
    backgroundColor = 0xFF0D0A07,
)
@Composable
private fun CreatedRoomEnBusyPreview() {
    MaterialTheme {
        CreatedRoomDialogDesign(
            code = "X7K2PQ",
            busy = true,
            onCopyClick = {},
            onDismiss = {},
            initialLanguage = UiLanguage.EN,
        )
    }
}

@Preview(
    name = "AR Default",
    widthDp = 932,
    heightDp = 430,
    showBackground = true,
    backgroundColor = 0xFF0D0A07,
)
@Composable
private fun CreatedRoomArDefaultPreview() {
    MaterialTheme {
        CreatedRoomDialogDesign(
            code = "X7K2PQ",
            busy = false,
            onCopyClick = {},
            onDismiss = {},
            initialLanguage = UiLanguage.AR,
        )
    }
}
