package com.estemshan.game.ui.lobby

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.StartOffsetType
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.SolidColor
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.estemshan.game.ui.theme.BodyFamily
import com.estemshan.game.ui.theme.DisplayFamily
import com.estemshan.game.ui.theme.EstemshanColors
import com.estemshan.game.ui.theme.MonoFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

// ---------------------------------------------------------------------------
// Target: Compose BOM 2024.10.01 / Kotlin 1.9.25.
//
// Fonts: shared theme families (DisplayFamily / BodyFamily / MonoFamily),
// backed by the real files in res/font. Uses the package-shared `UiLanguage`
// from `LobbyDesignScreen.kt` (matching `CreatedRoomDialogDesign.kt`).
//
// Required res/font weights:
// - DisplayFamily: 400 (Cormorant Garamond 600 serif in mock; mapped to DisplayFamily)
// - BodyFamily: 400, 500, 600, 700
// - Spline Sans Mono: 700 (MonoFamily)
// - Noto Naskh Arabic: 400, 600, 700 (via DisplayFamily/BodyFamily fallbacks)
//
// INTEGRATOR SWAP NOTES:
// 1. Replace the old `JoinRoomDialog` call site in `LobbyScreen.kt` (the
//    `if (showJoin)` block) with `JoinRoomDialogDesign`:
//    - `busy = state.busy`
//    - `error = state.joinError?.toJoinRoomErrorUi()` where `LobbyJoinError`
//      maps 1:1 by name (`EMPTY`, `NOT_FOUND`, `FULL`, `CLOSED`, `GENERIC`).
//    - `onJoin = onJoinRoom` (the lobby's existing `onJoinRoom(code)`).
//    - `onDismiss = { showJoin = false; onClearJoinError() }`
//    - `onPasteRequest = { readRoomCodeClipboard(context) }` — add a small
//      helper next to `copyRoomCode(context, code)` reading
//      `ClipboardManager.primaryClip` (`coerceToText(context)?.toString()`) and
//      returning null on failure/empty.
// 2. Bind or replace the draft in-frame EN/AR pill (`activeLanguage`) with app
//    locale on integration.
// 3. `AnimatedSpadeMark`, `LanguagePill`, and `JoinRoomPalette` mirror sibling
//    file-private helpers in `CreatedRoomDialogDesign.kt` so this file stays
//    standalone; deduplicate into shared package internals when desired.
// 4. `BackHandler` (`androidx.activity:activity-compose`) blocks back dismissal
//    while `busy` and invokes `onDismiss` when `!busy`, matching the old
//    `AlertDialog.onDismissRequest` semantics alongside scrim tap.
// ---------------------------------------------------------------------------

enum class JoinRoomErrorUi { EMPTY, NOT_FOUND, FULL, CLOSED, GENERIC }

// Exact S07_JoinRoom_932x430.html :root and element stops
private object JoinRoomPalette {
    val Bg = Color(0xFF0D0A07)
    val Panel = Color(0xFF15110B)
    val Line = Color(0xFFC9A24B).copy(alpha = 0.24f)
    val Gold = Color(0xFFC9A24B)
    val GoldHi = Color(0xFFF4E2B0)
    val GoldLo = Color(0xFF8A6A24)
    val GoldLight = Color(0xFFF7E9BF)
    val InkDim = Color(0xFFA09D94)
    val Err = Color(0xFFE58B7C)
    val ButtonInk = Color(0xFF1A1308)
    val SecondaryBtnBg = Color(0xFF120E08)
    val Scrim = Color.Black.copy(alpha = 0.32f)
    val Shadow = Color.Black.copy(alpha = 0.65f)
}

@Immutable
private data class JoinRoomStrings(
    val title: String,
    val fieldLabel: String,
    val join: String,
    val cancel: String,
    val paste: String,
    val errEmpty: String,
    val errNotFound: String,
    val errFull: String,
    val errClosed: String,
    val errGeneric: String,
)

private val JoinRoomEnStrings = JoinRoomStrings(
    title = "Join a room",
    fieldLabel = "Room code",
    join = "Join",
    cancel = "Cancel",
    paste = "Paste",
    errEmpty = "Enter a room code.",
    errNotFound = "No room with that code.",
    errFull = "That room is full.",
    errClosed = "That room is closed.",
    errGeneric = "Couldn't join that room. Try again.",
)

private val JoinRoomArStrings = JoinRoomStrings(
    title = "معاك كود البولة؟ 🃏",
    fieldLabel = "حط الكود هنا 🎴",
    join = "يلا بينا! 🔥",
    cancel = "إلغاء",
    paste = "بيست",
    errEmpty = "طب فين الكود؟ 😅",
    errNotFound = "الكود ده مش موجود يا نجم! 😅",
    errFull = "مفيش كرسي فاضي يا معلم! 😅",
    errClosed = "القعدة اتقفلت يا معلم! 🔒",
    errGeneric = "مقدرناش ندخّلك البولة يا نجم، جرّب تاني! 😅",
)

@Immutable
private data class JoinRoomLocaleSpec(
    val layoutDirection: LayoutDirection,
    val strings: JoinRoomStrings,
    val titleFontFamily: FontFamily,
    val titleSize: TextUnit,
    val titleWeight: FontWeight,
    val titleLineHeight: TextUnit,
    val fieldLabelBaseSp: Float,
    val fieldLabelFloatSp: Float,
    val fieldLabelLineHeightRatio: Float,
    val errorSize: TextUnit,
    val errorLineHeight: TextUnit,
    val buttonSize: TextUnit,
    val buttonWeight: FontWeight,
    val buttonLineHeight: TextUnit,
)

private val JoinRoomEnSpec = JoinRoomLocaleSpec(
    layoutDirection = LayoutDirection.Ltr,
    strings = JoinRoomEnStrings,
    titleFontFamily = DisplayFamily,
    titleSize = 30.sp,
    titleWeight = FontWeight.SemiBold,
    titleLineHeight = 34.5.sp,
    fieldLabelBaseSp = 15f,
    fieldLabelFloatSp = 12f,
    fieldLabelLineHeightRatio = 1.3f,
    errorSize = 15.sp,
    errorLineHeight = 22.5.sp,
    buttonSize = 16.sp,
    buttonWeight = FontWeight.SemiBold,
    buttonLineHeight = 20.8.sp,
)

private val JoinRoomArSpec = JoinRoomLocaleSpec(
    layoutDirection = LayoutDirection.Rtl,
    strings = JoinRoomArStrings,
    titleFontFamily = BodyFamily,
    titleSize = 26.sp,
    titleWeight = FontWeight.Bold,
    titleLineHeight = 39.sp,
    fieldLabelBaseSp = 16f,
    fieldLabelFloatSp = 13f,
    fieldLabelLineHeightRatio = 1.7f,
    errorSize = 16.sp,
    errorLineHeight = 28.8.sp,
    buttonSize = 17.sp,
    buttonWeight = FontWeight.Bold,
    buttonLineHeight = 22.1.sp,
)

private fun UiLanguage.toLocaleSpec(): JoinRoomLocaleSpec =
    if (this == UiLanguage.AR) JoinRoomArSpec else JoinRoomEnSpec

private fun JoinRoomErrorUi.message(strings: JoinRoomStrings): String = when (this) {
    JoinRoomErrorUi.EMPTY -> strings.errEmpty
    JoinRoomErrorUi.NOT_FOUND -> strings.errNotFound
    JoinRoomErrorUi.FULL -> strings.errFull
    JoinRoomErrorUi.CLOSED -> strings.errClosed
    JoinRoomErrorUi.GENERIC -> strings.errGeneric
}

private fun normalizeTypedCode(raw: String): String = raw.uppercase(Locale.ROOT)

@Composable
fun JoinRoomDialogDesign(
    busy: Boolean,
    error: JoinRoomErrorUi?,
    onJoin: (String) -> Unit,
    onDismiss: () -> Unit,
    onPasteRequest: () -> String? = { null },
    modifier: Modifier = Modifier,
    initialCode: String = "",
    initialLanguage: UiLanguage? = null,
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

    // Uppercased through the same transform as typed input; no filtering, no truncation.
    var code by remember { mutableStateOf(normalizeTypedCode(initialCode)) }

    BackHandler(enabled = true) {
        if (!busy) {
            onDismiss()
        }
    }

    val localeSpec = activeLanguage.toLocaleSpec()

    JoinRoomStageOverlay(
        busy = busy,
        activeLanguage = activeLanguage,
        onLanguageSelected = { activeLanguage = it },
        onScrimDismiss = onDismiss,
        modifier = modifier,
    ) {
        JoinRoomDialogCard(
            localeSpec = localeSpec,
            code = code,
            busy = busy,
            error = error,
            onCodeChange = { incoming ->
                if (!busy) {
                    code = normalizeTypedCode(incoming)
                }
            },
            onCancel = {
                if (!busy) {
                    onDismiss()
                }
            },
            onPaste = {
                if (!busy) {
                    val raw = onPasteRequest()
                    if (!raw.isNullOrBlank()) {
                        code = normalizeTypedCode(raw.trim())
                    }
                }
            },
            onJoin = {
                if (!busy) {
                    onJoin(code)
                }
            },
        )
    }
}

@Composable
private fun JoinRoomStageOverlay(
    busy: Boolean,
    activeLanguage: UiLanguage,
    onLanguageSelected: (UiLanguage) -> Unit,
    onScrimDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dialogContent: @Composable () -> Unit,
) {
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
        // (top-right) and dialog card (left 195dp, top 65dp, 540x300dp) pinned
        // at identical physical screen coordinates in EN & AR.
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
                        drawJoinRoomBackdrop()
                    },
            ) {
                // Full-stage modal scrim: blocks touches behind the dialog and
                // dismisses on tap only when !busy, without exposing a clickable TalkBack node.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(JoinRoomPalette.Scrim)
                        .pointerInput(busy) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                down.consume()
                                val up = waitForUpOrCancellation()
                                if (up != null) {
                                    up.consume()
                                    if (!busy) {
                                        onScrimDismiss()
                                    }
                                }
                            }
                        },
                )

                dialogContent()

                // Language pill: physical top 12dp, physical right 16dp (always LTR)
                LanguagePill(
                    selectedLanguage = activeLanguage,
                    onLanguageSelected = onLanguageSelected,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 12.dp, end = 16.dp),
                )
            }
        }
    }
}

@Composable
private fun JoinRoomDialogCard(
    localeSpec: JoinRoomLocaleSpec,
    code: String,
    busy: Boolean,
    error: JoinRoomErrorUi?,
    onCodeChange: (String) -> Unit,
    onCancel: () -> Unit,
    onPaste: () -> Unit,
    onJoin: () -> Unit,
) {
    val panelShape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .offset(x = 195.dp, y = 65.dp)
            .size(width = 540.dp, height = 300.dp)
            .semantics { dialog() }
            .shadow(
                elevation = 22.dp,
                shape = panelShape,
                clip = false,
                ambientColor = JoinRoomPalette.Shadow,
                spotColor = JoinRoomPalette.Shadow,
            )
            .clip(panelShape)
            .background(JoinRoomPalette.Panel)
            .border(width = 1.dp, color = JoinRoomPalette.Line, shape = panelShape)
            // Consume unconsumed card-surface taps so they never fall through to scrim.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                    }
                }
            }
            .padding(start = 28.dp, top = 16.dp, end = 28.dp, bottom = 22.dp),
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides localeSpec.layoutDirection) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                JoinRoomBrandRow()

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = localeSpec.strings.title,
                    textAlign = TextAlign.Center,
                    style = TextStyle(
                        fontFamily = localeSpec.titleFontFamily,
                        fontSize = localeSpec.titleSize,
                        fontWeight = localeSpec.titleWeight,
                        lineHeight = localeSpec.titleLineHeight,
                        color = JoinRoomPalette.GoldHi,
                    ),
                )

                Spacer(modifier = Modifier.height(16.dp))

                RoomCodeField(
                    value = code,
                    label = localeSpec.strings.fieldLabel,
                    localeSpec = localeSpec,
                    isError = error != null,
                    enabled = !busy,
                    onValueChange = onCodeChange,
                    onImeDone = onJoin,
                )

                Spacer(modifier = Modifier.height(12.dp))

                JoinRoomErrorSlot(
                    errorText = error?.message(localeSpec.strings),
                    localeSpec = localeSpec,
                )

                Spacer(modifier = Modifier.height(12.dp))

                JoinRoomActionsRow(
                    localeSpec = localeSpec,
                    busy = busy,
                    onCancel = onCancel,
                    onPaste = onPaste,
                    onJoin = onJoin,
                )
            }
        }
    }
}

@Composable
private fun JoinRoomBrandRow() {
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
                    color = JoinRoomPalette.GoldHi,
                ),
            )
        }
    }
}

@Composable
private fun JoinRoomErrorSlot(
    errorText: String?,
    localeSpec: JoinRoomLocaleSpec,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 30.dp)
            .padding(horizontal = 4.dp)
            .semantics {
                liveRegion = LiveRegionMode.Assertive
            },
        contentAlignment = Alignment.TopStart,
    ) {
        if (errorText != null) {
            Text(
                text = errorText,
                style = TextStyle(
                    fontFamily = BodyFamily,
                    fontSize = localeSpec.errorSize,
                    lineHeight = localeSpec.errorLineHeight,
                    color = JoinRoomPalette.Err,
                ),
            )
        }
    }
}

@Composable
private fun JoinRoomActionsRow(
    localeSpec: JoinRoomLocaleSpec,
    busy: Boolean,
    onCancel: () -> Unit,
    onPaste: () -> Unit,
    onJoin: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DialogActionButton(
            label = localeSpec.strings.cancel,
            localeSpec = localeSpec,
            isPrimary = false,
            enabled = !busy,
            showBusySpinner = false,
            onClick = onCancel,
            modifier = Modifier.weight(1f),
        )

        DialogActionButton(
            label = localeSpec.strings.paste,
            localeSpec = localeSpec,
            isPrimary = false,
            enabled = !busy,
            showBusySpinner = false,
            onClick = onPaste,
            modifier = Modifier.weight(1f),
        )

        DialogActionButton(
            label = localeSpec.strings.join,
            localeSpec = localeSpec,
            isPrimary = true,
            enabled = !busy,
            showBusySpinner = busy,
            onClick = onJoin,
            modifier = Modifier.weight(1f),
        )
    }
}

// ---------------------------------------------------------------------------
// Backdrop: radial-gradient(70% 75% at 50% 42%, gold@.12, transparent 62%)
// CSS percentage diameters 70% x 75% -> radii 35% x 37.5%.
// ---------------------------------------------------------------------------

private fun DrawScope.drawJoinRoomBackdrop() {
    drawRect(color = JoinRoomPalette.Bg)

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
                0.00f to JoinRoomPalette.Gold.copy(alpha = 0.12f),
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
// Outlined Floating-Label Room Code Field (58dp, radius 10dp, border 1.5dp)
// ---------------------------------------------------------------------------

@Composable
private fun RoomCodeField(
    value: String,
    label: String,
    localeSpec: JoinRoomLocaleSpec,
    isError: Boolean,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
    onImeDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val shouldFloat = value.isNotEmpty()

    val floatProgress by animateFloatAsState(
        targetValue = if (shouldFloat) 1f else 0f,
        animationSpec = tween(durationMillis = 150),
        label = "joinFieldLabelFloat",
    )

    val targetBorderColor = when {
        isError -> JoinRoomPalette.Err
        isFocused && enabled -> JoinRoomPalette.Gold
        else -> JoinRoomPalette.GoldLo
    }
    val borderColor by animateColorAsState(
        targetValue = targetBorderColor,
        animationSpec = tween(durationMillis = 150),
        label = "joinFieldBorderColor",
    )

    val targetLabelColor = when {
        isError -> JoinRoomPalette.Err
        shouldFloat -> JoinRoomPalette.Gold
        else -> JoinRoomPalette.InkDim
    }
    val labelColor by animateColorAsState(
        targetValue = targetLabelColor,
        animationSpec = tween(durationMillis = 150),
        label = "joinFieldLabelColor",
    )

    val fieldShape = RoundedCornerShape(10.dp)
    val currentFontSize = localeSpec.fieldLabelBaseSp +
        (localeSpec.fieldLabelFloatSp - localeSpec.fieldLabelBaseSp) * floatProgress
    val currentLineHeight = currentFontSize * localeSpec.fieldLabelLineHeightRatio

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(58.dp)
            .alpha(if (enabled) 1f else 0.50f),
    ) {
        // Outlined box background + border (clipped to rounded corners)
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(fieldShape)
                .background(JoinRoomPalette.Bg)
                .border(width = 1.5.dp, color = borderColor, shape = fieldShape),
        )

        // Editable code input (LTR-isolated text, single line, capitals auto, Done submits)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            interactionSource = interactionSource,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(
                onDone = { onImeDone() },
            ),
            textStyle = TextStyle(
                fontFamily = MonoFamily,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.22.em,
                lineHeight = 31.2.sp,
                color = JoinRoomPalette.Gold,
                textDirection = TextDirection.Ltr,
                textAlign = TextAlign.Start,
            ),
            cursorBrush = SolidColor(JoinRoomPalette.GoldHi),
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .semantics {
                    contentDescription = label
                },
            decorationBox = { innerTextField ->
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    innerTextField()
                }
            },
        )

        // Floating label: centered at y=29dp when empty, floats to top border (y=0)
        // when filled on a #0D0A07 patch so the 1.5dp border does not strike through it.
        Text(
            text = label,
            maxLines = 1,
            style = TextStyle(
                fontFamily = BodyFamily,
                fontSize = currentFontSize.sp,
                lineHeight = currentLineHeight.sp,
                color = labelColor,
            ),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 14.dp)
                .offset(y = (-29f * floatProgress).dp)
                .background(JoinRoomPalette.Bg)
                .padding(horizontal = 4.dp)
                .clearAndSetSemantics {},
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
            .border(width = 1.dp, color = JoinRoomPalette.Line, shape = shape)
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
            .background(if (isSelected) JoinRoomPalette.Gold else Color.Transparent)
            .then(
                if (isFocused) {
                    Modifier.border(width = 2.dp, color = JoinRoomPalette.GoldHi)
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
                color = if (isSelected) JoinRoomPalette.ButtonInk else JoinRoomPalette.InkDim,
            ),
        )
    }
}

// ---------------------------------------------------------------------------
// Action Button (height 48dp, radius 11dp)
// ---------------------------------------------------------------------------

@Composable
private fun DialogActionButton(
    label: String,
    localeSpec: JoinRoomLocaleSpec,
    isPrimary: Boolean,
    enabled: Boolean,
    showBusySpinner: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(11.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val primaryGradient = remember {
        Brush.verticalGradient(
            0.0f to JoinRoomPalette.GoldHi,
            1.0f to JoinRoomPalette.Gold,
        )
    }

    val backgroundModifier = if (isPrimary) {
        Modifier.background(brush = primaryGradient)
    } else {
        Modifier.background(JoinRoomPalette.SecondaryBtnBg)
    }

    val borderModifier = when {
        isFocused && enabled -> Modifier.border(2.dp, JoinRoomPalette.GoldHi, shape)
        !isPrimary -> Modifier.border(1.dp, JoinRoomPalette.GoldLo, shape)
        else -> Modifier
    }

    Box(
        modifier = modifier
            .height(48.dp)
            .alpha(if (enabled) 1f else 0.50f)
            .clip(shape)
            .then(backgroundModifier)
            .then(borderModifier)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                if (!showBusySpinner) {
                    contentDescription = label
                }
            }
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (showBusySpinner) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = JoinRoomPalette.ButtonInk,
                trackColor = JoinRoomPalette.ButtonInk.copy(alpha = 0.30f),
                strokeWidth = 2.dp,
            )
        } else {
            Text(
                text = label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                style = TextStyle(
                    fontFamily = BodyFamily,
                    fontSize = localeSpec.buttonSize,
                    fontWeight = localeSpec.buttonWeight,
                    lineHeight = localeSpec.buttonLineHeight,
                    color = if (isPrimary) JoinRoomPalette.ButtonInk else JoinRoomPalette.Gold,
                ),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Animated MADE Spade Mark (32dp in brand row; copied from CreatedRoomDialogDesign.kt)
// ---------------------------------------------------------------------------

private const val SPADE_SVG_PATH =
    "M50,7 C50,7 18,37 18,59 C18,73 29,82 40,79 C45,78 48,74 49,69 " +
        "C49,69 47,87 37,93 L63,93 C53,87 51,69 51,69 C52,74 55,78 60,79 " +
        "C71,82 82,73 82,59 C82,37 50,7 50,7 Z"

private val OutlineDrawEasing = CubicBezierEasing(0.65f, 0.02f, 0.30f, 1.0f)

private data class JoinSoundwaveBarSpec(
    val x: Float,
    val y: Float,
    val height: Float,
    val entranceDelayMs: Int,
    val pulseDelayMs: Int,
)

private val ANIMATED_WAVE_BARS = listOf(
    JoinSoundwaveBarSpec(x = 35.0f, y = 47.0f, height = 18.0f, entranceDelayMs = 1600, pulseDelayMs = 1600),
    JoinSoundwaveBarSpec(x = 40.0f, y = 42.0f, height = 28.0f, entranceDelayMs = 1680, pulseDelayMs = 1720),
    JoinSoundwaveBarSpec(x = 45.0f, y = 37.0f, height = 38.0f, entranceDelayMs = 1760, pulseDelayMs = 1500),
    JoinSoundwaveBarSpec(x = 49.5f, y = 33.0f, height = 46.0f, entranceDelayMs = 1840, pulseDelayMs = 1800),
    JoinSoundwaveBarSpec(x = 54.0f, y = 37.0f, height = 38.0f, entranceDelayMs = 1920, pulseDelayMs = 1620),
    JoinSoundwaveBarSpec(x = 59.0f, y = 42.0f, height = 28.0f, entranceDelayMs = 2000, pulseDelayMs = 1900),
    JoinSoundwaveBarSpec(x = 64.0f, y = 47.0f, height = 18.0f, entranceDelayMs = 2080, pulseDelayMs = 1550),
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

    val infiniteTransition = rememberInfiniteTransition(label = "joinRoomMarkLoop")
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
            label = "joinRoomBarPulse$index",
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
        label = "joinRoomShimmerCycle",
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
            0.00f to JoinRoomPalette.GoldLight,
            0.45f to JoinRoomPalette.Gold,
            1.00f to JoinRoomPalette.GoldLo,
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
                        0.00f to JoinRoomPalette.Gold.copy(alpha = 0.16f * fAlpha),
                        1.00f to JoinRoomPalette.GoldLo.copy(alpha = 0.04f * fAlpha),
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
// Previews (932 x 430 Landscape: EN + AR x 8 mock states)
// ---------------------------------------------------------------------------

@Composable
private fun JoinRoomPreviewHost(
    language: UiLanguage,
    initialCode: String = "",
    busy: Boolean = false,
    error: JoinRoomErrorUi? = null,
) {
    MaterialTheme {
        JoinRoomDialogDesign(
            busy = busy,
            error = error,
            onJoin = {},
            onDismiss = {},
            onPasteRequest = { "X7K2PQ" },
            initialCode = initialCode,
            initialLanguage = language,
        )
    }
}

@Preview(name = "EN 1 · Default", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun JoinRoomEnDefaultPreview() = JoinRoomPreviewHost(UiLanguage.EN)

@Preview(name = "EN 2 · Filled", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun JoinRoomEnFilledPreview() = JoinRoomPreviewHost(UiLanguage.EN, initialCode = "X7K2PQ")

@Preview(name = "EN 3 · Busy", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun JoinRoomEnBusyPreview() = JoinRoomPreviewHost(UiLanguage.EN, initialCode = "X7K2PQ", busy = true)

@Preview(name = "EN 4 · Error EMPTY", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun JoinRoomEnErrorEmptyPreview() = JoinRoomPreviewHost(UiLanguage.EN, error = JoinRoomErrorUi.EMPTY)

@Preview(name = "EN 5 · Error NOT_FOUND", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun JoinRoomEnErrorNotFoundPreview() = JoinRoomPreviewHost(UiLanguage.EN, initialCode = "X7K2PQ", error = JoinRoomErrorUi.NOT_FOUND)

@Preview(name = "EN 6 · Error FULL", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun JoinRoomEnErrorFullPreview() = JoinRoomPreviewHost(UiLanguage.EN, initialCode = "X7K2PQ", error = JoinRoomErrorUi.FULL)

@Preview(name = "EN 7 · Error CLOSED", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun JoinRoomEnErrorClosedPreview() = JoinRoomPreviewHost(UiLanguage.EN, initialCode = "X7K2PQ", error = JoinRoomErrorUi.CLOSED)

@Preview(name = "EN 8 · Error GENERIC", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun JoinRoomEnErrorGenericPreview() = JoinRoomPreviewHost(UiLanguage.EN, initialCode = "X7K2PQ", error = JoinRoomErrorUi.GENERIC)

@Preview(name = "AR 1 · Default", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun JoinRoomArDefaultPreview() = JoinRoomPreviewHost(UiLanguage.AR)

@Preview(name = "AR 2 · Filled", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun JoinRoomArFilledPreview() = JoinRoomPreviewHost(UiLanguage.AR, initialCode = "X7K2PQ")

@Preview(name = "AR 3 · Busy", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun JoinRoomArBusyPreview() = JoinRoomPreviewHost(UiLanguage.AR, initialCode = "X7K2PQ", busy = true)

@Preview(name = "AR 4 · Error EMPTY", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun JoinRoomArErrorEmptyPreview() = JoinRoomPreviewHost(UiLanguage.AR, error = JoinRoomErrorUi.EMPTY)

@Preview(name = "AR 5 · Error NOT_FOUND", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun JoinRoomArErrorNotFoundPreview() = JoinRoomPreviewHost(UiLanguage.AR, initialCode = "X7K2PQ", error = JoinRoomErrorUi.NOT_FOUND)

@Preview(name = "AR 6 · Error FULL", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun JoinRoomArErrorFullPreview() = JoinRoomPreviewHost(UiLanguage.AR, initialCode = "X7K2PQ", error = JoinRoomErrorUi.FULL)

@Preview(name = "AR 7 · Error CLOSED", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun JoinRoomArErrorClosedPreview() = JoinRoomPreviewHost(UiLanguage.AR, initialCode = "X7K2PQ", error = JoinRoomErrorUi.CLOSED)

@Preview(name = "AR 8 · Error GENERIC", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun JoinRoomArErrorGenericPreview() = JoinRoomPreviewHost(UiLanguage.AR, initialCode = "X7K2PQ", error = JoinRoomErrorUi.GENERIC)