package com.estemshan.game.ui.room

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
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
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.estemshan.game.ui.theme.BodyFamily
import com.estemshan.game.ui.theme.DisplayFamily
import com.estemshan.game.ui.theme.EstemshanColors
import com.estemshan.game.ui.theme.EstemshanTheme
import com.estemshan.game.ui.theme.MonoFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------
// Target: Compose BOM 2024.10.01 / Kotlin 1.9.25.
//
// Fonts & Brand Tokens: imported directly from com.estemshan.game.ui.theme
// (EstemshanColors, DisplayFamily, BodyFamily, MonoFamily).
// Exact S08_WaitingRoom_932x430.html artboard stops live in WaitingRoomPalette.
//
// INTEGRATOR SWAP NOTES:
// 1. `UiLanguage`, `WaitingRoomSeatUiState`, `WaitingRoomUiState` match the
//    public composable signature (`public` consistent with sibling screens at
//    `560064c` — `LobbyDesignScreen`, `CreateGameScreen`). Delete `UiLanguage`
//    and import your shared enum (or mark all 4 `internal` if all callers stay
//    inside `:app`) when wiring `AppNav`.
// 2. Map `RoomUiState` onto `WaitingRoomUiState`:
//    - `others = room.players.filter { it != uid }.take(3)` mapped via `resolveSeatLabel`
//      and `room.isReady(player)` / `room.creator == player` / `voiceState.peerMicOn[player] ?: false`.
//    - `you = WaitingRoomSeatUiState(name = ownDisplayName, ready = room.isReady(uid),
//      isHost = room.creator == uid, micOn = voiceState.ownMicOn)`.
//    - `youMicEnabled = voiceState is RoomVoiceUiState.Ready` (false dims & disables own mic).
//    - `muteAllActive = (voiceState as? RoomVoiceUiState.Ready)?.muteAllActive ?: false`.
//      NOTE: Mute All is a LOCAL-ONLY remote audio playback mute (`voiceVm.setMuteAllActive`),
//      never sent to peers and never muting the local mic.
//    - `starting = room.canStart` (full 4/4 table AND all ready; server starts match).
//    - `busy = roomState.busy` (disables Leave, Copy, Share/Invite, Mute All, Ready, and PTT).
// 3. Callbacks:
//    - `onLeaveClick`: voice close + `roomVm.leave(uid)` + navigate lobby.
//    - `onCopyClick`: existing `copyRoomCode(context, roomCode)` clipboard helper.
//    - `onShareClick`: Android `ACTION_SEND` chooser sharing the room code (invoked by
//      both header Share pill and open-chair INVITE labels).
//    - `onMuteAllClick`: `voiceVm.setMuteAllActive(!muteAllActive)`.
//    - `onReadyToggleClick`: `roomVm.toggleReady(uid)` (+ tap SFX).
//    - `onPushToTalk`: `voiceVm.setPushToTalk(active)` (press-and-hold only).
// 4. Keep the legacy `RoomScreen` fallback whenever `roomState.room == null` (loading / gone).
// 5. Owner-approved layout refinements vs. initial `S08_WaitingRoom_932x430.html`:
//    - Unified 32px header pills (`y=18`, `code w=124`, `mute w=88`, `copy/share w=80`)
//      with single `y=66` hairline divider.
//    - Centered `P3` seat (`y=79`), aligned open-chair silhouettes (`P2(186,212)`,
//      `P3(485,96)`, `P4(784,212)`), tighter starting rings (`r=34/41` behind deck),
//      aligned footer rail (`25..945`), and PTT-idle `you.micOn = false` default.
// ---------------------------------------------------------------------------

enum class UiLanguage { EN, AR }

@Immutable
data class WaitingRoomSeatUiState(
    val name: String,
    val ready: Boolean,
    val isHost: Boolean,
    val micOn: Boolean,
)

@Immutable
data class WaitingRoomUiState(
    val language: UiLanguage = UiLanguage.EN,
    val roomCode: String = "X7K2PQ",
    val you: WaitingRoomSeatUiState,
    val others: List<WaitingRoomSeatUiState> = emptyList(),
    val youMicEnabled: Boolean = true,
    val muteAllActive: Boolean = false,
    val starting: Boolean = false,
    val busy: Boolean = false,
)

// Exact S08_WaitingRoom_932x430.html color palette
private object WaitingRoomPalette {
    val Bg = Color(0xFF0D0A07)
    val Panel = Color(0xFF17130E)
    val Raised = Color(0xFF241B10)
    val ReadyCancelBg = Color(0xFF20180F)
    val ReadyInk = Color(0xFF211608)
    val AvatarBg = Color(0xFF29231A)
    val Gold = Color(0xFFE8A33D)
    val Brass = Color(0xFFA8742A)
    val Ivory = Color(0xFFF0EADA)
    val Muted = Color(0xFFA89F8E)
    val CardStroke = Color(0xFF8D6429)
    val HeaderStroke = Color(0xFF574122)
    val LeaveStroke = Color(0xFF765526)
    val FrameBorder = Color(0xFF6D512B)
    val Slash = Color(0xFFD98873)
    val LabelGold = Color(0xFFD9B97E)
    val InnerEllipseGold = Color(0xFFD6B06E)
    val TableWoodTop = Color(0xFF4A2B17)
    val TableWoodMid = Color(0xFF2A1A10)
    val TableWoodBottom = Color(0xFF120E0A)
    val GoldEdgeLight = Color(0xFFF2CF83)
    val GoldEdgeDark = Color(0xFF8B5A25)
    val DeckTopFill = Color(0xFF21180E)
    val DeckBackFill = Color(0xFF1B140D)
    val ChairSeatFill = Color(0xFF23190F)
    val AmbientCenter = Color(0xFF75451E)
    val AmbientMid = Color(0xFF27190F)
}

// Artboard (970 x 450) -> Stage (932 x 430) exact scaling factors
private const val ART_W = 970f
private const val ART_H = 450f
private const val STAGE_W = 932f
private const val STAGE_H = 430f
private const val SX = STAGE_W / ART_W
private const val SY = STAGE_H / ART_H
private const val FONT_SCALE = (SX + SY) * 0.5f

private fun artWidthDp(artPx: Float): Dp = (artPx * SX).dp
private fun artHeightDp(artPx: Float): Dp = (artPx * SY).dp
private fun artFontSp(artPx: Float): Float = artPx * FONT_SCALE

@Immutable
private data class ArtBounds(
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val cornerRadius: Float = 8f,
)

private data class ChairVectorPair(
    val back: Path,
    val seat: Path,
)

@Immutable
private data class WaitingRoomRenderCtx(
    val isArabic: Boolean,
    val strings: WaitingRoomStrings,
    val vectors: WaitingRoomVectorCache,
    val busy: Boolean,
) {
    val contentDir: LayoutDirection
        get() = if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr
}

private fun pillLabelStyle(
    isArabic: Boolean,
    enSize: Float = 8f,
    arSize: Float = 10f,
    enTracking: Float = 0.06f,
    fontWeight: FontWeight = FontWeight.SemiBold,
    color: Color = WaitingRoomPalette.Ivory,
): TextStyle = TextStyle(
    fontFamily = if (isArabic) BodyFamily else MonoFamily,
    fontSize = artFontSp(if (isArabic) arSize else enSize).sp,
    fontWeight = fontWeight,
    letterSpacing = if (isArabic || enTracking == 0f) 0.em else enTracking.em,
    color = color,
)

private enum class SeatSlot(
    val tag: String,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val chairCx: Float,
    val chairCy: Float,
) {
    P2("P2", 38f, 198f, 188f, 54f, 186f, 212f),
    P3("P3", 394f, 79f, 182f, 52f, 485f, 96f),
    P4("P4", 744f, 198f, 188f, 54f, 784f, 212f),
    YOU("YOU", 369f, 318f, 234f, 54f, 485f, 345f),
}

// Deck fan & render order from S08_WaitingRoom_932x430.html: deckOf() & roomScreen()
private val DECK_ORDER = listOf(SeatSlot.YOU, SeatSlot.P2, SeatSlot.P3, SeatSlot.P4)
private val CHAIR_RENDER_ORDER = listOf(SeatSlot.P3, SeatSlot.P2, SeatSlot.P4, SeatSlot.YOU)
private val JoinFlyEasing = CubicBezierEasing(0.20f, 0.80f, 0.25f, 1.00f)

@Immutable
private data class WaitingRoomStrings(
    val leave: String,
    val title: String,
    val sub: String,
    val codeLabel: String,
    val copy: String,
    val share: String,
    val muteAll: String,
    val tableLabel: String,
    val motto: String,
    val open: String,
    val invite: String,
    val youTag: String,
    val notReady: String,
    val ready: String,
    val readyUp: String,
    val cancel: String,
    val starting: String,
    val hintFriends: String,
    val hintAll: String,
    val everyone: String,
    val pttActionDescription: String,
    val seatMicActiveDescription: String,
    val seatMicMutedDescription: String,
    val hostCrownDescription: String,
    val inviteSeatDescription: String,
    val counter: (ready: Int, occupied: Int) -> String,
)

private val EnStrings = WaitingRoomStrings(
    leave = "LEAVE",
    title = "WAITING ROOM",
    sub = "PRIVATE CAIRO TABLE",
    codeLabel = "ROOM CODE",
    copy = "COPY",
    share = "SHARE",
    muteAll = "MUTE ALL",
    tableLabel = "PRIVATE TABLE",
    motto = "GOOD COMPANY · GREAT HANDS",
    open = "OPEN",
    invite = "INVITE",
    youTag = "YOU",
    notReady = "NOT READY",
    ready = "✓ READY",
    readyUp = "READY UP",
    cancel = "CANCEL READY",
    starting = "Starting the match…",
    hintFriends = "Waiting for friends to join your table.",
    hintAll = "Waiting for everyone at the table.",
    everyone = "Everyone currently seated is ready.",
    pttActionDescription = "Hold to talk",
    seatMicActiveDescription = "Microphone active",
    seatMicMutedDescription = "Microphone muted",
    hostCrownDescription = "Room host",
    inviteSeatDescription = "Invite player",
    counter = { ready, occupied -> "$ready/$occupied players ready" },
)

private val ArStrings = WaitingRoomStrings(
    leave = "تسيب القعدة 🎴",
    title = "القاعدة 🎴",
    sub = "قعدة خاصة من قلب القهوة",
    codeLabel = "كود القعدة",
    copy = "كوبي",
    share = "ابعت",
    muteAll = "كتم الكل",
    tableLabel = "روم مقفولة",
    motto = "صحبة رايقة · لعب تقيل",
    open = "كرسي فاضي",
    invite = "لمّ صاحبك",
    youTag = "إنت",
    notReady = "مش جاهز",
    ready = "جاهز",
    readyUp = "جاهز 🎴",
    cancel = "مش جاهز",
    starting = "استعدوا ... البولة هتبدأ! 🔥",
    hintFriends = "القعدة ناقصها صحابك.. ابعتلهم الكود!",
    hintAll = "مستنيين الكل يقول جاهز.",
    everyone = "كل اللي على القعدة جاهزين.. يلا بينا!",
    pttActionDescription = "اضغط مطوّل للتحدث",
    seatMicActiveDescription = "الميكروفون مفتوح",
    seatMicMutedDescription = "الميكروفون مكتوم",
    hostCrownDescription = "صاحب القعدة",
    inviteSeatDescription = "دعوة لاعب",
    // Fixed Eastern Arabic denominator ٤ by owner ruling; U+2068 isolate matches HTML mock
    counter = { ready, _ -> "\u2068$ready\u2069/٤ جاهزين" },
)

// ---------------------------------------------------------------------------
// Shared SVG Path Data (Canvas + PathParser — zero font glyphs or drawables)
// ---------------------------------------------------------------------------

private const val FLOURISH_SVG_PATH =
    "M312,225 C362,199 413,186 485,186 C557,186 608,199 658,225 " +
        "C608,250 557,263 485,263 C413,263 362,250 312,225 Z"

private const val DECK_DIAMOND_PATH = "M0,-9 L7,-2 L0,5 L-7,-2 Z"

// Unified mic glyph shared identically by Header Mute All (0.85x) & Seat Cards (0.80x)
private const val MIC_CAPSULE_SVG_PATH =
    "M-2.6,-6.5 H2.6 A1.3,1.3 0 0,1 3.9,-5.2 V-0.8 A3.9,3.9 0 0,1 -3.9,-0.8 V-5.2 A1.3,1.3 0 0,1 -2.6,-6.5 Z"
private const val MIC_CRADLE_SVG_PATH =
    "M-5,-0.8 A5,5 0 0,0 5,-0.8 M0,4.2 V7.2 M-2.8,7.2 H2.8"

private const val CROWN_SVG_PATH =
    "M-9,6 L-7.8,-3.5 L-4,1.5 L0,-7 L4,1.5 L7.8,-3.5 L9,6 Z"

private const val LEAVE_ARROW_PATH = "M12.5,7 H1.5 M1.5,7 L6.5,2 M1.5,7 L6.5,12"
private const val COPY_ICON_PATH = "M2,4 H11 V13 H2 Z M4,2 H13 V11"
private const val SHARE_ICON_PATH =
    "M2,6 L9,2 L16,6 V12 L9,16 L2,12 Z M9,2 V11 M2,6 L9,10 L16,6"

private class WaitingRoomVectorCache {
    val flourishPath = PathParser().parsePathString(FLOURISH_SVG_PATH).toPath()
    val deckDiamondPath = PathParser().parsePathString(DECK_DIAMOND_PATH).toPath()
    val micCapsulePath = PathParser().parsePathString(MIC_CAPSULE_SVG_PATH).toPath()
    val micCradlePath = PathParser().parsePathString(MIC_CRADLE_SVG_PATH).toPath()
    val crownPath = PathParser().parsePathString(CROWN_SVG_PATH).toPath()
    val leaveArrowPath = PathParser().parsePathString(LEAVE_ARROW_PATH).toPath()
    val copyIconPath = PathParser().parsePathString(COPY_ICON_PATH).toPath()
    val shareIconPath = PathParser().parsePathString(SHARE_ICON_PATH).toPath()

    val chairPaths: Map<SeatSlot, ChairVectorPair> = CHAIR_RENDER_ORDER.associateWith { slot ->
        val cx = slot.chairCx
        val cy = slot.chairCy
        val backStr = "M${cx - 10f},${cy - 17f} v10 q0,4 4,4 h12 q4,0 4,-4 v-10 q0,-4 -4,-4 h-12 q-4,0 -4,4 Z"
        val seatStr = "M${cx - 14f},${cy - 2f} q0,-3 3,-3 h22 q3,0 3,3 v5 q0,3 -3,3 h-22 q-3,0 -3,-3 Z"
        ChairVectorPair(
            back = PathParser().parsePathString(backStr).toPath(),
            seat = PathParser().parsePathString(seatStr).toPath(),
        )
    }
}

@Composable
fun WaitingRoomDesignScreen(
    state: WaitingRoomUiState,
    onLeaveClick: () -> Unit,
    onCopyClick: () -> Unit,
    onShareClick: () -> Unit,
    onMuteAllClick: () -> Unit,
    onReadyToggleClick: () -> Unit,
    onPushToTalk: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    // Integrator (AppNav) wiring: the room poll lives here exactly as it did
    // in the old RoomScreen, so this surface refreshes until the match lands.
    onRefresh: () -> Unit = {},
    pollMatchId: String? = null,
) {
    LaunchedEffect(state.roomCode, pollMatchId) {
        if (pollMatchId != null) return@LaunchedEffect
        while (true) {
            delay(RoomViewModel.POLL_INTERVAL_MS)
            onRefresh()
        }
    }

    val isArabic = state.language == UiLanguage.AR
    val strings = if (isArabic) ArStrings else EnStrings
    val others = state.others.take(3)

    val seatMap: Map<SeatSlot, WaitingRoomSeatUiState?> = remember(state.you, others) {
        mapOf(
            SeatSlot.YOU to state.you,
            SeatSlot.P2 to others.getOrNull(0),
            SeatSlot.P3 to others.getOrNull(1),
            SeatSlot.P4 to others.getOrNull(2),
        )
    }

    val occupied = 1 + others.size
    val readyCount = (if (state.you.ready) 1 else 0) + others.count { it.ready }
    val occupiedSlots = remember(occupied) { DECK_ORDER.take(occupied).toSet() }

    // Track newly seated slots after first composition for 650ms join-fly animation.
    var previousSeats by remember { mutableStateOf<Set<SeatSlot>?>(null) }
    val joinProgress = remember {
        DECK_ORDER.associateWith { Animatable(1f) }
    }

    LaunchedEffect(occupiedSlots) {
        val prev = previousSeats
        if (prev == null) {
            previousSeats = occupiedSlots
        } else {
            val newlyJoined = occupiedSlots - prev
            previousSeats = occupiedSlots
            newlyJoined.forEach { slot ->
                val anim = joinProgress[slot] ?: return@forEach
                launch {
                    anim.snapTo(0f)
                    anim.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 650, easing = JoinFlyEasing),
                    )
                }
            }
        }
    }

    val vectorCache = remember { WaitingRoomVectorCache() }
    val ctx = remember(isArabic, strings, vectorCache, state.busy) {
        WaitingRoomRenderCtx(
            isArabic = isArabic,
            strings = strings,
            vectors = vectorCache,
            busy = state.busy,
        )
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
            minOf(maxWidth / STAGE_W.dp, maxHeight / STAGE_H.dp).coerceAtLeast(0f)
        }

        // Physical LTR stage coordinates mirror S08_WaitingRoom_932x430.html's explicit
        // EN and AR artboard positions so seating & table remain physically fixed.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(
                modifier = Modifier
                    .requiredSize(width = STAGE_W.dp, height = STAGE_H.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin.Center
                    },
            ) {
                // Static + animated artboard Canvas layer (970x450 coordinate space)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    withTransform({
                        scale(
                            scaleX = size.width / ART_W,
                            scaleY = size.height / ART_H,
                            pivot = Offset.Zero,
                        )
                    }) {
                        drawArtboardBackground()
                        drawTabletopAndDeck(
                            occupied = occupied,
                            starting = state.starting,
                            joinProgress = joinProgress,
                            vectors = vectorCache,
                        )
                        CHAIR_RENDER_ORDER.forEach { slot ->
                            if (seatMap[slot] == null) {
                                drawOpenChair(slot = slot, vectors = vectorCache)
                            }
                        }
                    }
                }

                // Header (controls, title/sub, occupancy, code, Mute All, Copy, Share)
                WaitingRoomHeaderOverlay(
                    ctx = ctx,
                    occupied = occupied,
                    roomCode = state.roomCode,
                    muteAllActive = state.muteAllActive,
                    onLeaveClick = onLeaveClick,
                    onMuteAllClick = onMuteAllClick,
                    onCopyClick = onCopyClick,
                    onShareClick = onShareClick,
                )

                // Table labels (PRIVATE TABLE / GOOD COMPANY · GREAT HANDS)
                TableLabelsOverlay(ctx = ctx)

                // Seats (cards for occupied slots, labels + INVITE tap targets for open chairs)
                CHAIR_RENDER_ORDER.forEach { slot ->
                    val seat = seatMap[slot]
                    if (seat != null) {
                        SeatCardOverlay(
                            slot = slot,
                            seat = seat,
                            ctx = ctx,
                            youMicEnabled = state.youMicEnabled,
                            onPushToTalk = onPushToTalk,
                        )
                    } else {
                        OpenChairLabelsOverlay(
                            slot = slot,
                            ctx = ctx,
                            onInviteClick = onShareClick,
                        )
                    }
                }

                // Footer (readiness summary + local Ready toggle button)
                WaitingRoomFooterOverlay(
                    ctx = ctx,
                    occupied = occupied,
                    readyCount = readyCount,
                    youReady = state.you.ready,
                    starting = state.starting,
                    onReadyToggleClick = onReadyToggleClick,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Artboard Canvas Drawing (970 x 450 space)
// ---------------------------------------------------------------------------

private fun DrawScope.drawArtboardBackground() {
    drawRect(color = WaitingRoomPalette.Bg, size = Size(ART_W, ART_H))

    // Ambient radial gradient matching SVG objectBoundingBox (cx=50%, cy=48%, r=72%)
    val ambCx = ART_W * 0.50f
    val ambCy = ART_H * 0.48f
    val ambRx = ART_W * 0.72f
    val ambRy = ART_H * 0.72f
    withTransform({
        scale(scaleX = 1f, scaleY = ambRy / ambRx, pivot = Offset(ambCx, ambCy))
    }) {
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to WaitingRoomPalette.AmbientCenter.copy(alpha = 0.22f),
                0.70f to WaitingRoomPalette.AmbientMid.copy(alpha = 0.11f),
                1.00f to WaitingRoomPalette.Bg.copy(alpha = 0f),
                center = Offset(ambCx, ambCy),
                radius = ambRx,
            ),
            radius = ambRx,
            center = Offset(ambCx, ambCy),
        )
    }

    // Subtle 36x36 grain dots & dashes at group opacity 0.5
    val grainGold = WaitingRoomPalette.Gold.copy(alpha = 0.04f)
    val grainIvory = WaitingRoomPalette.Ivory.copy(alpha = 0.0125f)
    var gx = 0f
    while (gx < ART_W) {
        var gy = 0f
        while (gy < ART_H) {
            drawLine(grainGold, Offset(gx + 3f, gy + 7f), Offset(gx + 4f, gy + 7f), strokeWidth = 1f)
            drawLine(grainGold, Offset(gx + 19f, gy + 4f), Offset(gx + 20f, gy + 4f), strokeWidth = 1f)
            drawLine(grainGold, Offset(gx + 30f, gy + 18f), Offset(gx + 31f, gy + 18f), strokeWidth = 1f)
            drawLine(grainGold, Offset(gx + 8f, gy + 29f), Offset(gx + 9f, gy + 29f), strokeWidth = 1f)
            drawLine(grainGold, Offset(gx + 26f, gy + 32f), Offset(gx + 27f, gy + 32f), strokeWidth = 1f)

            drawLine(grainIvory, Offset(gx + 12f, gy + 17f), Offset(gx + 16f, gy + 17f), strokeWidth = 1f)
            drawLine(grainIvory, Offset(gx + 24f, gy + 10f), Offset(gx + 27f, gy + 10f), strokeWidth = 1f)
            drawLine(grainIvory, Offset(gx + 4f, gy + 22f), Offset(gx + 7f, gy + 22f), strokeWidth = 1f)
            gy += 36f
        }
        gx += 36f
    }

    // Inner stage frame border: [10, 10, 950, 430], rx=18
    drawRoundRect(
        color = WaitingRoomPalette.FrameBorder.copy(alpha = 0.36f),
        topLeft = Offset(10f, 10f),
        size = Size(950f, 430f),
        cornerRadius = CornerRadius(18f, 18f),
        style = Stroke(width = 0.9f),
    )

    // Horizontal hairlines (single crisp header & footer dividers aligned to 25..945 rail)
    drawLine(WaitingRoomPalette.Gold.copy(alpha = 0.22f), Offset(25f, 66f), Offset(945f, 66f), strokeWidth = 1f)
    drawLine(WaitingRoomPalette.Gold.copy(alpha = 0.18f), Offset(25f, 384f), Offset(945f, 384f), strokeWidth = 1f)
}

private fun DrawScope.drawTabletopAndDeck(
    occupied: Int,
    starting: Boolean,
    joinProgress: Map<SeatSlot, Animatable<Float, *>>,
    vectors: WaitingRoomVectorCache,
) {
    val cx = 485f
    val cy = 225f
    val woodLeft = cx - 218f
    val woodTop = cy - 80f
    val woodW = 436f
    val woodH = 160f

    drawOval(
        brush = Brush.linearGradient(
            0.00f to WaitingRoomPalette.TableWoodTop,
            0.48f to WaitingRoomPalette.TableWoodMid,
            1.00f to WaitingRoomPalette.TableWoodBottom,
            start = Offset(woodLeft, woodTop),
            end = Offset(woodLeft + woodW * 0.90f, woodTop + woodH),
        ),
        topLeft = Offset(woodLeft, woodTop),
        size = Size(woodW, woodH),
    )
    drawOval(
        brush = Brush.linearGradient(
            0.00f to WaitingRoomPalette.GoldEdgeLight,
            0.48f to WaitingRoomPalette.Gold,
            1.00f to WaitingRoomPalette.GoldEdgeDark,
            start = Offset(woodLeft, woodTop),
            end = Offset(woodLeft + woodW, woodTop + woodH),
        ),
        topLeft = Offset(woodLeft, woodTop),
        size = Size(woodW, woodH),
        style = Stroke(width = 3f),
    )

    drawOval(
        color = WaitingRoomPalette.Gold.copy(alpha = 0.36f),
        topLeft = Offset(cx - 205f, cy - 70f),
        size = Size(410f, 140f),
        style = Stroke(width = 1.1f),
    )
    drawOval(
        color = WaitingRoomPalette.InnerEllipseGold.copy(alpha = 0.13f),
        topLeft = Offset(cx - 185f, cy - 52f),
        size = Size(370f, 104f),
        style = Stroke(width = 0.9f),
    )
    drawPath(
        path = vectors.flourishPath,
        color = WaitingRoomPalette.Ivory.copy(alpha = 0.075f),
        style = Stroke(width = 1f),
    )

    // Starting overlay glow + concentric rings (only when starting == true)
    if (starting) {
        val glowRx = 224f
        val glowRy = 93f
        withTransform({
            scale(scaleX = 1f, scaleY = glowRy / glowRx, pivot = Offset(cx, cy))
        }) {
            drawCircle(
                brush = Brush.radialGradient(
                    0.00f to WaitingRoomPalette.Gold.copy(alpha = 0.24f * 0.65f),
                    0.75f to WaitingRoomPalette.Gold.copy(alpha = 0.08f * 0.65f),
                    1.00f to Color.Transparent,
                    center = Offset(cx, cy),
                    radius = glowRx * 1.15f,
                ),
                radius = glowRx * 1.15f,
                center = Offset(cx, cy),
            )
        }
        drawCircle(
            color = WaitingRoomPalette.Gold.copy(alpha = 0.32f * 0.50f),
            radius = 34f,
            center = Offset(cx, 224f),
            style = Stroke(width = 1f),
        )
        drawCircle(
            color = WaitingRoomPalette.Gold.copy(alpha = 0.12f * 0.50f),
            radius = 41f,
            center = Offset(cx, 224f),
            style = Stroke(width = 1f),
        )
    }

    // Center fanned card deck (one card per seated player in YOU, P2, P3, P4 order)
    val n = occupied.coerceIn(1, 4)
    for (i in 0 until n) {
        val seat = DECK_ORDER[i]
        val off = (i - (n - 1) / 2f) * 11f
        val rot = (i - (n - 1) / 2f) * 10f
        val isTop = i == n - 1
        val t = (joinProgress[seat]?.value ?: 1f).coerceIn(0f, 1f)

        val dx = seat.chairCx - 485f - off
        val dy = seat.chairCy - 227f
        val dr = when (seat) {
            SeatSlot.P2 -> 14f
            SeatSlot.P4 -> -14f
            else -> 0f
        }
        val animAlpha = if (t >= 0.60f) 1f else 0.30f + (t / 0.60f) * 0.70f

        withTransform({
            translate(left = 485f + off, top = 227f)
            rotate(degrees = rot, pivot = Offset.Zero)
            if (t < 1f) {
                translate(left = dx * (1f - t), top = dy * (1f - t))
                rotate(degrees = dr * (1f - t), pivot = Offset.Zero)
            }
        }) {
            val fill = (if (isTop) WaitingRoomPalette.DeckTopFill else WaitingRoomPalette.DeckBackFill)
                .copy(alpha = animAlpha)
            val strokeCol = (if (isTop) WaitingRoomPalette.Gold else WaitingRoomPalette.Brass)
                .copy(alpha = animAlpha)
            drawRoundRect(
                color = fill,
                topLeft = Offset(-14.5f, -21f),
                size = Size(29f, 42f),
                cornerRadius = CornerRadius(3f, 3f),
            )
            drawRoundRect(
                color = strokeCol,
                topLeft = Offset(-14.5f, -21f),
                size = Size(29f, 42f),
                cornerRadius = CornerRadius(3f, 3f),
                style = Stroke(width = 1.2f),
            )
            if (isTop) {
                drawPath(
                    path = vectors.deckDiamondPath,
                    color = WaitingRoomPalette.Gold.copy(alpha = animAlpha),
                    style = Stroke(width = 1.2f),
                )
                drawCircle(
                    color = WaitingRoomPalette.Gold.copy(alpha = animAlpha),
                    radius = 1.8f,
                    center = Offset(0f, -2f),
                )
            }
        }
    }
}

private fun DrawScope.drawOpenChair(
    slot: SeatSlot,
    vectors: WaitingRoomVectorCache,
) {
    val cx = slot.chairCx
    val cy = slot.chairCy
    val chairPaths = vectors.chairPaths.getValue(slot)

    drawPath(path = chairPaths.back, color = WaitingRoomPalette.Panel)
    drawPath(
        path = chairPaths.back,
        color = WaitingRoomPalette.Brass,
        style = Stroke(width = 1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawPath(path = chairPaths.seat, color = WaitingRoomPalette.ChairSeatFill)
    drawPath(
        path = chairPaths.seat,
        color = WaitingRoomPalette.Gold.copy(alpha = 0.68f),
        style = Stroke(width = 1.4f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawLine(
        color = WaitingRoomPalette.Brass,
        start = Offset(cx - 10f, cy + 6f),
        end = Offset(cx - 13f, cy + 15f),
        strokeWidth = 1.5f,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = WaitingRoomPalette.Brass,
        start = Offset(cx + 10f, cy + 6f),
        end = Offset(cx + 13f, cy + 15f),
        strokeWidth = 1.5f,
        cap = StrokeCap.Round,
    )
    drawCircle(
        color = WaitingRoomPalette.Gold.copy(alpha = 0.80f),
        radius = 1.6f,
        center = Offset(cx, cy - 11f),
    )
}

// ---------------------------------------------------------------------------
// Shared Mic Glyph Drawer (used identically by Mute All & Seat Cards)
// ---------------------------------------------------------------------------

private fun DrawScope.drawSharedMicGlyph(
    cx: Float,
    cy: Float,
    glyphScale: Float,
    activeColor: Color,
    showSlash: Boolean,
    slashDx: Float,
    slashDy: Float,
    vectors: WaitingRoomVectorCache,
) {
    withTransform({
        translate(left = cx, top = cy)
        scale(scaleX = glyphScale, scaleY = glyphScale, pivot = Offset.Zero)
    }) {
        drawPath(
            path = vectors.micCapsulePath,
            color = activeColor,
            style = Stroke(width = 1.4f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path = vectors.micCradlePath,
            color = activeColor,
            style = Stroke(width = 1.3f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
    if (showSlash) {
        drawLine(
            color = WaitingRoomPalette.Slash,
            start = Offset(cx - slashDx, cy + slashDy),
            end = Offset(cx + slashDx, cy - slashDy),
            strokeWidth = 1.3f,
            cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.drawSeatMicBadge(
    cx: Float,
    cy: Float,
    ringRadius: Float,
    ringFill: Color?,
    ringStroke: Color,
    ringStrokeWidth: Float,
    micActive: Boolean,
    vectors: WaitingRoomVectorCache,
) {
    if (ringFill != null) {
        drawCircle(color = ringFill, radius = ringRadius, center = Offset(cx, cy))
    }
    drawCircle(
        color = ringStroke,
        radius = ringRadius,
        center = Offset(cx, cy),
        style = Stroke(width = ringStrokeWidth),
    )
    drawSharedMicGlyph(
        cx = cx,
        cy = cy,
        glyphScale = 0.80f,
        activeColor = if (micActive) WaitingRoomPalette.Gold else WaitingRoomPalette.Muted,
        showSlash = !micActive,
        slashDx = ringRadius * 0.62f,
        slashDy = ringRadius * 0.62f,
        vectors = vectors,
    )
}

// ---------------------------------------------------------------------------
// Header (EN & AR Exact Absolute Coordinates)
// ---------------------------------------------------------------------------

@Composable
private fun WaitingRoomHeaderOverlay(
    ctx: WaitingRoomRenderCtx,
    occupied: Int,
    roomCode: String,
    muteAllActive: Boolean,
    onLeaveClick: () -> Unit,
    onMuteAllClick: () -> Unit,
    onCopyClick: () -> Unit,
    onShareClick: () -> Unit,
) {
    val isArabic = ctx.isArabic
    val strings = ctx.strings
    val enabled = !ctx.busy

    // Leave pill: EN [25, 19, 80, 32], AR [841, 19, 104, 32]
    HeaderActionPill(
        bounds = ArtBounds(x = if (isArabic) 841f else 25f, y = 19f, w = if (isArabic) 104f else 80f, h = 32f),
        isArabic = isArabic,
        fill = WaitingRoomPalette.Panel,
        borderColor = WaitingRoomPalette.LeaveStroke.copy(alpha = 0.65f),
        borderArtWidth = 0.8f,
        horizontalPaddingArt = 10f,
        spacedByArt = 6f,
        enabled = enabled,
        label = strings.leave,
        labelStyle = pillLabelStyle(isArabic = isArabic, enSize = 8f, arSize = 10.5f, enTracking = 0.08f),
        semanticsModifier = Modifier.semantics { contentDescription = strings.leave },
        onClick = onLeaveClick,
    ) {
        MirroredHeaderIcon(
            iconPath = ctx.vectors.leaveArrowPath,
            iconWidthArt = 13f,
            iconHeightArt = 13f,
            viewportW = 14f,
            viewportH = 14f,
            mirrorInArabic = isArabic,
            stroke = Stroke(width = 1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }

    // Title + Subtitle block
    CompositionLocalProvider(LocalLayoutDirection provides ctx.contentDir) {
        Column(
            modifier = Modifier
                .offset(x = artWidthDp(if (isArabic) 648f else 118f), y = artHeightDp(if (isArabic) 14f else 16f))
                .size(width = artWidthDp(if (isArabic) 176f else 212f), height = artHeightDp(if (isArabic) 44f else 42f)),
            verticalArrangement = Arrangement.spacedBy(artHeightDp(2f), Alignment.CenterVertically),
            horizontalAlignment = Alignment.Start,
        ) {
            Text(
                text = strings.title,
                maxLines = 1,
                textAlign = TextAlign.Start,
                modifier = Modifier.fillMaxWidth(),
                style = TextStyle(
                    fontFamily = DisplayFamily,
                    fontSize = artFontSp(if (isArabic) 21f else 17.5f).sp,
                    fontWeight = FontWeight.Normal,
                    letterSpacing = if (isArabic) 0.em else 0.12.em,
                    color = WaitingRoomPalette.Ivory,
                ),
            )
            Text(
                text = strings.sub,
                maxLines = 1,
                textAlign = TextAlign.Start,
                modifier = Modifier.fillMaxWidth(),
                style = pillLabelStyle(
                    isArabic = isArabic,
                    enSize = 7f,
                    arSize = 10f,
                    enTracking = 0.14f,
                    fontWeight = FontWeight.Medium,
                    color = WaitingRoomPalette.Muted,
                ),
            )
        }
    }

    // Occupancy Pill: EN [340, 23, 42, 24], AR [590, 23, 42, 24]
    HeaderPillBox(
        bounds = ArtBounds(x = if (isArabic) 590f else 340f, y = 23f, w = 42f, h = 24f, cornerRadius = 12f),
        fill = WaitingRoomPalette.Raised,
        borderColor = WaitingRoomPalette.Brass,
        borderArtWidth = 0.8f,
        enabled = true,
        onClick = null,
    ) {
        Text(
            text = "$occupied/4",
            maxLines = 1,
            textAlign = TextAlign.Center,
            style = pillLabelStyle(
                isArabic = false,
                enSize = 9f,
                enTracking = 0.02f,
                fontWeight = FontWeight.Bold,
                color = WaitingRoomPalette.Gold,
            ),
            modifier = Modifier.align(Alignment.Center),
        )
    }

    // Room Code Box: EN [549, 19, 124, 32], AR [297, 19, 124, 32]
    HeaderPillBox(
        bounds = ArtBounds(x = if (isArabic) 297f else 549f, y = 19f, w = 124f, h = 32f),
        fill = WaitingRoomPalette.Panel,
        borderColor = WaitingRoomPalette.HeaderStroke,
        borderArtWidth = 0.75f,
        enabled = true,
        onClick = null,
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides ctx.contentDir) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = artWidthDp(12f), vertical = artHeightDp(3f)),
                verticalArrangement = Arrangement.spacedBy(artHeightDp(2f), Alignment.CenterVertically),
                horizontalAlignment = Alignment.Start,
            ) {
                Text(
                    text = strings.codeLabel,
                    maxLines = 1,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.fillMaxWidth(),
                    style = pillLabelStyle(
                        isArabic = isArabic,
                        enSize = 6f,
                        arSize = 9f,
                        enTracking = 0.10f,
                        color = WaitingRoomPalette.Muted,
                    ),
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = roomCode,
                        maxLines = 1,
                        textAlign = if (isArabic) TextAlign.End else TextAlign.Start,
                        style = pillLabelStyle(
                            isArabic = false,
                            enSize = 10f,
                            enTracking = 0.13f,
                            fontWeight = FontWeight.Bold,
                            color = WaitingRoomPalette.Gold,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }

    // Mute All Pill: EN [681, 19, 88, 32], AR [201, 19, 88, 32]
    HeaderActionPill(
        bounds = ArtBounds(x = if (isArabic) 201f else 681f, y = 19f, w = 88f, h = 32f),
        isArabic = isArabic,
        fill = if (muteAllActive) WaitingRoomPalette.Raised else WaitingRoomPalette.Panel,
        borderColor = if (muteAllActive) WaitingRoomPalette.Gold else WaitingRoomPalette.HeaderStroke,
        borderArtWidth = 0.75f,
        horizontalPaddingArt = 8f,
        spacedByArt = 5f,
        enabled = enabled,
        label = strings.muteAll,
        labelStyle = pillLabelStyle(isArabic = isArabic, enSize = 8f, arSize = 10.5f, enTracking = 0.05f),
        semanticsModifier = Modifier.semantics {
            selected = muteAllActive
            contentDescription = strings.muteAll
        },
        onClick = onMuteAllClick,
    ) {
        Canvas(modifier = Modifier.size(width = artWidthDp(14f), height = artHeightDp(15f))) {
            withTransform({
                scale(scaleX = size.width / 14f, scaleY = size.height / 15f, pivot = Offset.Zero)
            }) {
                drawSharedMicGlyph(
                    cx = 7f,
                    cy = 7.5f,
                    glyphScale = 0.85f,
                    activeColor = if (muteAllActive) WaitingRoomPalette.Muted else WaitingRoomPalette.Gold,
                    showSlash = muteAllActive,
                    slashDx = 5.5f,
                    slashDy = 5.8f,
                    vectors = ctx.vectors,
                )
            }
        }
    }

    // Copy Pill: EN [777, 19, 80, 32], AR [113, 19, 80, 32]
    HeaderActionPill(
        bounds = ArtBounds(x = if (isArabic) 113f else 777f, y = 19f, w = 80f, h = 32f),
        isArabic = isArabic,
        fill = WaitingRoomPalette.Panel,
        borderColor = WaitingRoomPalette.HeaderStroke,
        borderArtWidth = 0.75f,
        horizontalPaddingArt = 8f,
        spacedByArt = 6f,
        enabled = enabled,
        label = strings.copy,
        labelStyle = pillLabelStyle(isArabic = isArabic, enSize = 8f, arSize = 10f, enTracking = 0.06f),
        semanticsModifier = Modifier.semantics { contentDescription = strings.copy },
        onClick = onCopyClick,
    ) {
        MirroredHeaderIcon(
            iconPath = ctx.vectors.copyIconPath,
            iconWidthArt = 13f,
            iconHeightArt = 13f,
            viewportW = 15f,
            viewportH = 15f,
            mirrorInArabic = isArabic,
            stroke = Stroke(width = 1.1f),
        )
    }

    // Share Pill: EN [865, 19, 80, 32], AR [25, 19, 80, 32]
    HeaderActionPill(
        bounds = ArtBounds(x = if (isArabic) 25f else 865f, y = 19f, w = 80f, h = 32f),
        isArabic = isArabic,
        fill = WaitingRoomPalette.Panel,
        borderColor = WaitingRoomPalette.HeaderStroke,
        borderArtWidth = 0.75f,
        horizontalPaddingArt = 8f,
        spacedByArt = 6f,
        enabled = enabled,
        label = strings.share,
        labelStyle = pillLabelStyle(isArabic = isArabic, enSize = 8f, arSize = 10f, enTracking = 0.05f),
        semanticsModifier = Modifier.semantics { contentDescription = strings.share },
        onClick = onShareClick,
    ) {
        MirroredHeaderIcon(
            iconPath = ctx.vectors.shareIconPath,
            iconWidthArt = 14f,
            iconHeightArt = 14f,
            viewportW = 18f,
            viewportH = 18f,
            mirrorInArabic = isArabic,
            stroke = Stroke(width = 1.0f),
        )
    }
}

@Composable
private fun MirroredHeaderIcon(
    iconPath: Path,
    iconWidthArt: Float,
    iconHeightArt: Float,
    viewportW: Float,
    viewportH: Float,
    mirrorInArabic: Boolean,
    stroke: Stroke,
) {
    Canvas(modifier = Modifier.size(width = artWidthDp(iconWidthArt), height = artHeightDp(iconHeightArt))) {
        withTransform({
            if (mirrorInArabic) {
                translate(left = size.width, top = 0f)
                scale(scaleX = -size.width / viewportW, scaleY = size.height / viewportH, pivot = Offset.Zero)
            } else {
                scale(scaleX = size.width / viewportW, scaleY = size.height / viewportH, pivot = Offset.Zero)
            }
        }) {
            drawPath(
                path = iconPath,
                color = WaitingRoomPalette.Gold,
                style = stroke,
            )
        }
    }
}

@Composable
private fun HeaderActionPill(
    bounds: ArtBounds,
    isArabic: Boolean,
    fill: Color,
    borderColor: Color,
    borderArtWidth: Float,
    horizontalPaddingArt: Float,
    spacedByArt: Float,
    enabled: Boolean,
    label: String,
    labelStyle: TextStyle,
    semanticsModifier: Modifier,
    onClick: () -> Unit,
    iconContent: @Composable () -> Unit,
) {
    val contentDir = if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr
    HeaderPillBox(
        bounds = bounds,
        fill = fill,
        borderColor = borderColor,
        borderArtWidth = borderArtWidth,
        enabled = enabled,
        onClick = onClick,
        semanticsModifier = semanticsModifier,
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides contentDir) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = artWidthDp(horizontalPaddingArt)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(artWidthDp(spacedByArt), Alignment.CenterHorizontally),
            ) {
                iconContent()
                Text(text = label, maxLines = 1, style = labelStyle)
            }
        }
    }
}

@Composable
private fun HeaderPillBox(
    bounds: ArtBounds,
    fill: Color,
    borderColor: Color,
    borderArtWidth: Float,
    enabled: Boolean,
    onClick: (() -> Unit)?,
    semanticsModifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(artWidthDp(bounds.cornerRadius))
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val baseModifier = Modifier
        .offset(x = artWidthDp(bounds.x), y = artHeightDp(bounds.y))
        .size(width = artWidthDp(bounds.w), height = artHeightDp(bounds.h))
        .alpha(if (enabled || onClick == null) 1f else 0.50f)
        .clip(shape)
        .background(fill)
        .then(
            if (isFocused && enabled && onClick != null) {
                Modifier.artBorderStroke(WaitingRoomPalette.Gold, 1.5f / SX, shape)
            } else {
                Modifier.artBorderStroke(borderColor, borderArtWidth, shape)
            },
        )
        .then(
            if (onClick != null) {
                Modifier.clickable(
                    enabled = enabled,
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    role = Role.Button,
                    onClick = onClick,
                )
            } else {
                Modifier
            },
        )
        .then(semanticsModifier)

    Box(modifier = baseModifier, content = content)
}

private fun Modifier.artBorderStroke(
    color: Color,
    artWidth: Float,
    shape: RoundedCornerShape,
): Modifier =
    this.border(
        width = (artWidth * SX).dp,
        color = color,
        shape = shape,
    )

// ---------------------------------------------------------------------------
// Table Labels Overlay
// ---------------------------------------------------------------------------

@Composable
private fun TableLabelsOverlay(ctx: WaitingRoomRenderCtx) {
    val isArabic = ctx.isArabic
    val strings = ctx.strings
    CompositionLocalProvider(LocalLayoutDirection provides ctx.contentDir) {
        Box(
            modifier = Modifier
                .offset(x = artWidthDp(335f), y = artHeightDp(151f))
                .size(width = artWidthDp(300f), height = artHeightDp(20f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = strings.tableLabel,
                maxLines = 1,
                textAlign = TextAlign.Center,
                style = pillLabelStyle(
                    isArabic = isArabic,
                    enSize = 6f,
                    arSize = 9f,
                    enTracking = 0.22f,
                    color = WaitingRoomPalette.LabelGold,
                ),
            )
        }

        Box(
            modifier = Modifier
                .offset(x = artWidthDp(325f), y = artHeightDp(263f))
                .size(width = artWidthDp(320f), height = artHeightDp(22f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = strings.motto,
                maxLines = 1,
                textAlign = TextAlign.Center,
                style = TextStyle(
                    fontFamily = DisplayFamily,
                    fontSize = artFontSp(if (isArabic) 9.5f else 7f).sp,
                    fontWeight = FontWeight.Normal,
                    letterSpacing = if (isArabic) 0.em else 0.11.em,
                    color = WaitingRoomPalette.LabelGold,
                ),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Seat Cards & Open Chairs
// ---------------------------------------------------------------------------

@Composable
private fun SeatCardOverlay(
    slot: SeatSlot,
    seat: WaitingRoomSeatUiState,
    ctx: WaitingRoomRenderCtx,
    youMicEnabled: Boolean,
    onPushToTalk: (Boolean) -> Unit,
) {
    val isArabic = ctx.isArabic
    val strings = ctx.strings
    val isYou = slot == SeatSlot.YOU
    val tag = if (isYou) strings.youTag else slot.tag
    val dispName = if (seat.isHost) "HOST" else seat.name
    val seatLine = if (isArabic) "\u2066$tag\u2069 · \u2066$dispName\u2069" else "$tag · $dispName"
    val initial = seat.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    val statusText = if (seat.ready) strings.ready else strings.notReady
    val statusColor = if (seat.ready) WaitingRoomPalette.Gold else WaitingRoomPalette.Muted
    val shape = RoundedCornerShape(artWidthDp(11f))

    val cardModifier = Modifier
        .offset(x = artWidthDp(slot.x), y = artHeightDp(slot.y))
        .size(width = artWidthDp(slot.w), height = artHeightDp(slot.h))
        .clip(shape)
        .background(WaitingRoomPalette.Panel)
        .artBorderStroke(WaitingRoomPalette.CardStroke.copy(alpha = 0.58f), 1f, shape)

    Box(modifier = cardModifier) {
        // Avatar circle + peer status mic badge
        Canvas(modifier = Modifier.fillMaxSize()) {
            withTransform({
                scale(scaleX = size.width / slot.w, scaleY = size.height / slot.h, pivot = Offset.Zero)
            }) {
                val axLocal = if (isArabic) slot.w - 23f else 23f
                val ayLocal = slot.h / 2f
                drawCircle(
                    color = WaitingRoomPalette.AvatarBg,
                    radius = 14f,
                    center = Offset(axLocal, ayLocal),
                )
                drawCircle(
                    color = WaitingRoomPalette.Gold.copy(alpha = 0.65f),
                    radius = 14f,
                    center = Offset(axLocal, ayLocal),
                    style = Stroke(width = 1.2f),
                )

                if (!isYou) {
                    drawSeatMicBadge(
                        cx = if (isArabic) 16f else slot.w - 16f,
                        cy = slot.h / 2f,
                        ringRadius = 9.5f,
                        ringFill = null,
                        ringStroke = WaitingRoomPalette.Brass.copy(alpha = 0.55f),
                        ringStrokeWidth = 1f,
                        micActive = seat.micOn,
                        vectors = ctx.vectors,
                    )
                }
            }
        }

        // Avatar Latin uppercase initial
        val avatarCenterX = if (isArabic) slot.w - 23f else 23f
        Box(
            modifier = Modifier
                .offset(x = artWidthDp(avatarCenterX - 14f), y = artHeightDp(slot.h / 2f - 14f))
                .size(width = artWidthDp(28f), height = artHeightDp(28f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = initial,
                maxLines = 1,
                textAlign = TextAlign.Center,
                style = TextStyle(
                    fontFamily = DisplayFamily,
                    fontSize = artFontSp(11f).sp,
                    fontWeight = FontWeight.SemiBold,
                    color = WaitingRoomPalette.Ivory,
                ),
            )
        }

        // Name line + optional ball-tipped gold Canvas crown + status line
        val textStartArt = 44f
        val micReserveArt = if (isYou) 36f else 31f
        val textBoxWidth = slot.w - textStartArt - micReserveArt
        val textBoxX = if (isArabic) micReserveArt else textStartArt

        CompositionLocalProvider(LocalLayoutDirection provides ctx.contentDir) {
            Row(
                modifier = Modifier
                    .offset(x = artWidthDp(textBoxX), y = artHeightDp(8f))
                    .size(width = artWidthDp(textBoxWidth), height = artHeightDp(18f)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(
                    space = artWidthDp(5f),
                    alignment = Alignment.Start,
                ),
            ) {
                Text(
                    text = seatLine,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        fontFamily = BodyFamily,
                        fontSize = artFontSp(if (isArabic) 10.5f else 9f).sp,
                        fontWeight = if (isArabic) FontWeight.SemiBold else FontWeight.Bold,
                        letterSpacing = if (isArabic) 0.em else 0.02.em,
                        color = WaitingRoomPalette.Ivory,
                    ),
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (seat.isHost) {
                    Canvas(
                        modifier = Modifier
                            .size(width = artWidthDp(16f), height = artHeightDp(16f))
                            .semantics {
                                contentDescription = strings.hostCrownDescription
                            },
                    ) {
                        withTransform({
                            translate(left = size.width * 0.5f, top = size.height * 0.55f)
                            val s = (size.width / 18f) * 0.85f
                            scale(scaleX = s, scaleY = s, pivot = Offset.Zero)
                        }) {
                            drawCircle(WaitingRoomPalette.Gold, radius = 1.6f, center = Offset(-7.8f, -4.8f))
                            drawCircle(WaitingRoomPalette.Gold, radius = 1.9f, center = Offset(0f, -8.2f))
                            drawCircle(WaitingRoomPalette.Gold, radius = 1.6f, center = Offset(7.8f, -4.8f))
                            drawPath(path = ctx.vectors.crownPath, color = WaitingRoomPalette.Gold)
                            drawRoundRect(
                                color = WaitingRoomPalette.Gold,
                                topLeft = Offset(-9f, 7f),
                                size = Size(18f, 2.4f),
                                cornerRadius = CornerRadius(1.2f, 1.2f),
                            )
                        }
                    }
                }
            }

            // Status line (NOT READY / READY)
            Box(
                modifier = Modifier
                    .offset(x = artWidthDp(textBoxX), y = artHeightDp(26f))
                    .size(width = artWidthDp(textBoxWidth), height = artHeightDp(16f)),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = statusText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = pillLabelStyle(
                        isArabic = isArabic,
                        enSize = 7f,
                        arSize = 10f,
                        enTracking = 0.05f,
                        color = statusColor,
                    ),
                )
            }
        }

        // Mic control / status semantics
        if (isYou) {
            val mxLocal = if (isArabic) 21f else slot.w - 21f
            val myLocal = slot.h / 2f
            val hitSize = 32f
            val pttActiveEnabled = youMicEnabled && !ctx.busy

            Box(
                modifier = Modifier
                    .offset(
                        x = artWidthDp(mxLocal - hitSize * 0.5f),
                        y = artHeightDp(myLocal - hitSize * 0.5f),
                    )
                    .size(width = artWidthDp(hitSize), height = artHeightDp(hitSize))
                    .alpha(if (pttActiveEnabled) 1f else 0.50f)
                    .pointerInput(pttActiveEnabled) {
                        if (!pttActiveEnabled) return@pointerInput
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            onPushToTalk(true)
                            try {
                                waitForUpOrCancellation()
                            } finally {
                                onPushToTalk(false)
                            }
                        }
                    }
                    .semantics {
                        contentDescription = strings.pttActionDescription
                    },
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    withTransform({
                        scale(
                            scaleX = size.width / hitSize,
                            scaleY = size.height / hitSize,
                            pivot = Offset.Zero,
                        )
                    }) {
                        val c = hitSize * 0.5f
                        drawSeatMicBadge(
                            cx = c,
                            cy = c,
                            ringRadius = 9.5f,
                            ringFill = WaitingRoomPalette.Raised,
                            ringStroke = if (seat.micOn) WaitingRoomPalette.Gold else WaitingRoomPalette.Brass,
                            ringStrokeWidth = 1.2f,
                            micActive = seat.micOn,
                            vectors = ctx.vectors,
                        )
                    }
                }
            }
        } else {
            val mxLocal = if (isArabic) 16f else slot.w - 16f
            val myLocal = slot.h / 2f
            Box(
                modifier = Modifier
                    .offset(x = artWidthDp(mxLocal - 10f), y = artHeightDp(myLocal - 10f))
                    .size(width = artWidthDp(20f), height = artHeightDp(20f))
                    .semantics {
                        contentDescription = if (seat.micOn) {
                            strings.seatMicActiveDescription
                        } else {
                            strings.seatMicMutedDescription
                        }
                    },
            )
        }
    }
}

@Composable
private fun OpenChairLabelsOverlay(
    slot: SeatSlot,
    ctx: WaitingRoomRenderCtx,
    onInviteClick: () -> Unit,
) {
    val isArabic = ctx.isArabic
    val strings = ctx.strings
    val enabled = !ctx.busy
    val label = if (isArabic) "\u2066${slot.tag}\u2069 · ${strings.open}" else "${slot.tag} · ${strings.open}"
    val labelY = slot.chairCy + (if (isArabic) 15f else 17f)
    val inviteY = slot.chairCy + 29f

    CompositionLocalProvider(LocalLayoutDirection provides ctx.contentDir) {
        Box(
            modifier = Modifier
                .offset(x = artWidthDp(slot.chairCx - 80f), y = artHeightDp(labelY))
                .size(width = artWidthDp(160f), height = artHeightDp(16f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                maxLines = 1,
                textAlign = TextAlign.Center,
                style = pillLabelStyle(
                    isArabic = isArabic,
                    enSize = 8f,
                    arSize = 9.5f,
                    enTracking = 0.08f,
                ),
            )
        }

        val inviteShape = RoundedCornerShape(artWidthDp(6f))
        val interactionSource = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .offset(x = artWidthDp(slot.chairCx - 50f), y = artHeightDp(inviteY))
                .size(width = artWidthDp(100f), height = artHeightDp(18f))
                .alpha(if (enabled) 1f else 0.50f)
                .clip(inviteShape)
                .clickable(
                    enabled = enabled,
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    role = Role.Button,
                    onClick = onInviteClick,
                )
                .semantics {
                    contentDescription = "${strings.inviteSeatDescription} ${slot.tag}"
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = strings.invite,
                maxLines = 1,
                textAlign = TextAlign.Center,
                style = TextStyle(
                    fontFamily = BodyFamily,
                    fontSize = artFontSp(if (isArabic) 10f else 8f).sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = if (isArabic) 0.em else 0.07.em,
                    color = WaitingRoomPalette.Gold,
                ),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Footer (Readiness Title/Sub + 198 x 34 Ready Toggle CTA)
// ---------------------------------------------------------------------------

@Composable
private fun WaitingRoomFooterOverlay(
    ctx: WaitingRoomRenderCtx,
    occupied: Int,
    readyCount: Int,
    youReady: Boolean,
    starting: Boolean,
    onReadyToggleClick: () -> Unit,
) {
    val isArabic = ctx.isArabic
    val strings = ctx.strings
    val busy = ctx.busy
    val titleText = if (starting) strings.starting else strings.counter(readyCount, occupied)
    val subText = when {
        starting -> strings.everyone
        occupied > 1 -> strings.hintAll
        else -> strings.hintFriends
    }

    CompositionLocalProvider(LocalLayoutDirection provides ctx.contentDir) {
        Column(
            modifier = Modifier
                .offset(x = artWidthDp(if (isArabic) 255f else 25f), y = artHeightDp(389f))
                .size(width = artWidthDp(690f), height = artHeightDp(42f)),
            verticalArrangement = Arrangement.spacedBy(artHeightDp(2f), Alignment.CenterVertically),
            horizontalAlignment = Alignment.Start,
        ) {
            Text(
                text = titleText,
                maxLines = 1,
                textAlign = TextAlign.Start,
                modifier = Modifier.fillMaxWidth(),
                style = TextStyle(
                    fontFamily = DisplayFamily,
                    fontSize = artFontSp(if (isArabic) 14.5f else 11f).sp,
                    fontWeight = FontWeight.Normal,
                    letterSpacing = if (isArabic) 0.em else 0.035.em,
                    color = if (starting) WaitingRoomPalette.Gold else WaitingRoomPalette.Ivory,
                ),
            )
            Text(
                text = subText,
                maxLines = 1,
                textAlign = TextAlign.Start,
                modifier = Modifier.fillMaxWidth(),
                style = TextStyle(
                    fontFamily = BodyFamily,
                    fontSize = artFontSp(if (isArabic) 11f else 8f).sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = if (isArabic) 0.em else 0.02.em,
                    color = WaitingRoomPalette.Muted,
                ),
            )
        }
    }

    val buttonLabel = if (youReady) strings.cancel else strings.readyUp
    val btnFill = if (youReady) WaitingRoomPalette.ReadyCancelBg else WaitingRoomPalette.Gold
    val btnBorder = if (youReady) WaitingRoomPalette.Brass else WaitingRoomPalette.Gold
    val btnTextColor = if (youReady) WaitingRoomPalette.Gold else WaitingRoomPalette.ReadyInk
    val btnShape = RoundedCornerShape(artWidthDp(9f))
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Box(
        modifier = Modifier
            .offset(x = artWidthDp(if (isArabic) 25f else 747f), y = artHeightDp(393f))
            .size(width = artWidthDp(198f), height = artHeightDp(34f))
            .alpha(if (busy) 0.50f else 1f)
            .clip(btnShape)
            .background(btnFill)
            .artBorderStroke(
                color = if (isFocused && !busy) WaitingRoomPalette.Ivory else btnBorder,
                artWidth = if (isFocused && !busy) 1.5f / SX else 0.9f,
                shape = btnShape,
            )
            .clickable(
                enabled = !busy,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onReadyToggleClick,
            )
            .semantics {
                contentDescription = buttonLabel
            },
        contentAlignment = Alignment.Center,
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                color = btnTextColor,
                trackColor = btnTextColor.copy(alpha = 0.28f),
                strokeWidth = 2.dp,
            )
        } else {
            CompositionLocalProvider(LocalLayoutDirection provides ctx.contentDir) {
                Text(
                    text = buttonLabel,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    style = pillLabelStyle(
                        isArabic = isArabic,
                        enSize = 9f,
                        arSize = 12f,
                        enTracking = 0.08f,
                        fontWeight = if (isArabic) FontWeight.SemiBold else FontWeight.Bold,
                        color = btnTextColor,
                    ),
                )
            }
        }
    }
}
// ---------------------------------------------------------------------------

private enum class SamplePreset {
    HOST_ONLY,
    TWO_OF_FOUR,
    THREE_OF_FOUR,
    FOUR_OF_FOUR,
    YOU_READY,
    ALL_READY_STARTING,
}

private fun sampleState(
    preset: SamplePreset,
    language: UiLanguage,
    hostOnOtherSeat: Boolean = false,
): WaitingRoomUiState {
    val khaled = WaitingRoomSeatUiState(
        name = "Khaled_X",
        ready = false,
        isHost = !hostOnOtherSeat,
        micOn = false,
    )
    val khaledReady = khaled.copy(ready = true)
    val omar = WaitingRoomSeatUiState(
        name = "Omar_K",
        ready = false,
        isHost = hostOnOtherSeat,
        micOn = true,
    )
    val omarReady = omar.copy(ready = true)
    val nouraMuted = WaitingRoomSeatUiState("Noura_A", ready = false, isHost = false, micOn = false)
    val nouraReadyMuted = nouraMuted.copy(ready = true)
    val youssefNotReady = WaitingRoomSeatUiState("Youssef_M", ready = false, isHost = false, micOn = true)
    val youssefReady = youssefNotReady.copy(ready = true)

    return when (preset) {
        SamplePreset.HOST_ONLY -> WaitingRoomUiState(language = language, you = khaled, others = emptyList())
        SamplePreset.TWO_OF_FOUR -> WaitingRoomUiState(language = language, you = khaled, others = listOf(omar))
        SamplePreset.THREE_OF_FOUR -> WaitingRoomUiState(language = language, you = khaled, others = listOf(omarReady, nouraMuted))
        SamplePreset.FOUR_OF_FOUR -> WaitingRoomUiState(language = language, you = khaled, others = listOf(omarReady, nouraMuted, youssefReady))
        SamplePreset.YOU_READY -> WaitingRoomUiState(language = language, you = khaledReady, others = listOf(omarReady, nouraReadyMuted, youssefNotReady))
        SamplePreset.ALL_READY_STARTING -> WaitingRoomUiState(
            language = language,
            you = khaledReady,
            others = listOf(omarReady, nouraReadyMuted, youssefReady),
            starting = true,
        )
    }
}

@Composable
private fun PreviewWaitingRoomHost(state: WaitingRoomUiState) {
    EstemshanTheme {
        WaitingRoomDesignScreen(
            state = state,
            onLeaveClick = {},
            onCopyClick = {},
            onShareClick = {},
            onMuteAllClick = {},
            onReadyToggleClick = {},
            onPushToTalk = {},
        )
    }
}

@Preview(name = "01 Host Only EN", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun S08State01EnPreview() = PreviewWaitingRoomHost(sampleState(SamplePreset.HOST_ONLY, UiLanguage.EN))

@Preview(name = "01 Host Only AR", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun S08State01ArPreview() = PreviewWaitingRoomHost(sampleState(SamplePreset.HOST_ONLY, UiLanguage.AR))

@Preview(name = "02 Two of Four EN", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun S08State02EnPreview() = PreviewWaitingRoomHost(sampleState(SamplePreset.TWO_OF_FOUR, UiLanguage.EN))

@Preview(name = "02 Two of Four AR", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun S08State02ArPreview() = PreviewWaitingRoomHost(sampleState(SamplePreset.TWO_OF_FOUR, UiLanguage.AR))

@Preview(name = "03 Three of Four EN", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun S08State03EnPreview() = PreviewWaitingRoomHost(sampleState(SamplePreset.THREE_OF_FOUR, UiLanguage.EN))

@Preview(name = "03 Three of Four AR", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun S08State03ArPreview() = PreviewWaitingRoomHost(sampleState(SamplePreset.THREE_OF_FOUR, UiLanguage.AR))

@Preview(name = "04 Four of Four EN", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun S08State04EnPreview() = PreviewWaitingRoomHost(sampleState(SamplePreset.FOUR_OF_FOUR, UiLanguage.EN))

@Preview(name = "04 Four of Four AR", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun S08State04ArPreview() = PreviewWaitingRoomHost(sampleState(SamplePreset.FOUR_OF_FOUR, UiLanguage.AR))

@Preview(name = "04 Other Host (P2) EN", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun S08State04OtherHostEnPreview() = PreviewWaitingRoomHost(
    sampleState(SamplePreset.FOUR_OF_FOUR, UiLanguage.EN, hostOnOtherSeat = true),
)

@Preview(name = "04 Other Host (P2) AR", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun S08State04OtherHostArPreview() = PreviewWaitingRoomHost(
    sampleState(SamplePreset.FOUR_OF_FOUR, UiLanguage.AR, hostOnOtherSeat = true),
)

@Preview(name = "05 You Ready EN", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun S08State05EnPreview() = PreviewWaitingRoomHost(sampleState(SamplePreset.YOU_READY, UiLanguage.EN))

@Preview(name = "05 You Ready AR", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun S08State05ArPreview() = PreviewWaitingRoomHost(sampleState(SamplePreset.YOU_READY, UiLanguage.AR))

@Preview(name = "06 All Ready Starting EN", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun S08State06EnPreview() = PreviewWaitingRoomHost(sampleState(SamplePreset.ALL_READY_STARTING, UiLanguage.EN))

@Preview(name = "06 All Ready Starting AR", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun S08State06ArPreview() = PreviewWaitingRoomHost(sampleState(SamplePreset.ALL_READY_STARTING, UiLanguage.AR))
