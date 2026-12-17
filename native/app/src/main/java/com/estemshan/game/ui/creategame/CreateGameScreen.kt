package com.estemshan.game.ui.creategame

import com.estemshan.engine.GameType
import com.estemshan.engine.ScoringMode
import com.estemshan.engine.bot.BotPersonality
import com.estemshan.engine.bot.BotTier
import com.estemshan.game.ui.theme.BodyFamily
import com.estemshan.game.ui.theme.DisplayFamily
import com.estemshan.game.ui.theme.EstemshanColors
import com.estemshan.game.ui.theme.MonoFamily
import androidx.compose.ui.platform.LocalConfiguration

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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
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

// ---------------------------------------------------------------------------
// Target: Compose BOM 2024.10.01 / Kotlin 1.9.25.
//
// Fonts: shared theme families (DisplayFamily / BodyFamily / MonoFamily),
// backed by the real files in res/font.
//
// Required res/font weights (from S36_CreateGame_932x430.html):
// - Cormorant Garamond: 500, 600, 700 (wordmark "MADE" & EN title)
// - BodyFamily: 400, 500, 600, 700 (EN body, controls, timers)
// - Noto Naskh Arabic: 400, 500, 600, 700 (AR title, body, controls, timers)
//
// INTEGRATOR SWAP NOTES:
// 1. Delete the standalone EstemshanColors object and font family vals below
//    and import them from com.estemshan.game.ui.theme.
// 2. Delete the standalone copies of GameType, ScoringMode, BotTier,
//    BotPersonality, PhaseDecisionSeconds, TIMER_CHOICES, CreateGameUiState,
//    and UiLanguage, and import the real engine/UI models instead.
// 3. `CreateGameUiState.language` and the in-screen EN/AR pill state are
//    draft-only; bind localization to system locale / string resources when
//    integrating into the app.
// ---------------------------------------------------------------------------



// Exact screen-specific color stops from S36_CreateGame_932x430.html :root
private object CreateGamePalette {
    val Bg = Color(0xFF0D0A07)
    val Gold = Color(0xFFC9A24B)
    val GoldHi = Color(0xFFF4E2B0)
    val GoldLo = Color(0xFF8A6A24)
    val GoldLight = Color(0xFFF7E9BF)
    val Ink = Color(0xFFDCDAD4)
    val InkDim = Color(0xFFA09D94)
    val Panel = Color(0xFF15110B)
    val Panel2 = Color(0xFF1D170D)
    val ControlBg = Color(0xFF14100A)
    val ButtonInk = Color(0xFF1A1308)
    val Line = Color(0xFFC9A24B).copy(alpha = 0.24f)
    val Err = Color(0xFFE58B7C)
    val ErrBg = Color(0xFFA03424).copy(alpha = 0.16f)
    val ErrBorder = Color(0xFFE58B7C).copy(alpha = 0.45f)
}

// ---------------------------------------------------------------------------
// Standalone Domain & UI State Copies (Swap with Project Imports on Integrate)
// ---------------------------------------------------------------------------

enum class UiLanguage { EN, AR }

@Immutable
data class PhaseDecisionSeconds(
    val dash: Int,
    val bidding: Int,
    val estimates: Int,
    val cardPlay: Int,
)

// ---------------------------------------------------------------------------
// Localized Copy (Verbatim from S36_CreateGame_932x430.html including emojis;
// Eastern Arabic numerals normalized to Western digits)
// ---------------------------------------------------------------------------

@Immutable
private data class PersonalityCopy(
    val personality: BotPersonality,
    val name: String,
    val blurb: String,
)

@Immutable
private data class CreateGameStrings(
    val title: String,
    val subtitle: String,
    val gameTypeLabel: String,
    val calculationLabel: String,
    val botDifficultyLabel: String,
    val botPersonalityLabel: String,
    val decisionTimerLabel: String,
    val fullName: String,
    val fullDetail: String,
    val miniName: String,
    val miniDetail: String,
    val normalName: String,
    val normalDetail: String,
    val classicName: String,
    val classicDetail: String,
    val secondsFormat: String,
    val summaryLabel: String,
    val hint: String,
    val dashLabel: String,
    val biddingLabel: String,
    val estimatesLabel: String,
    val cardPlayLabel: String,
    val confirm: String,
    val cancel: String,
    val error: String,
    val tiers: Map<BotTier, String>,
    val personalities: List<PersonalityCopy>,
)

private val EnStrings = CreateGameStrings(
    title = "Create Game",
    subtitle = "Configure · Private room",
    gameTypeLabel = "Game Type",
    calculationLabel = "Calculation",
    botDifficultyLabel = "Bot Difficulty",
    botPersonalityLabel = "Bot Personality",
    decisionTimerLabel = "Decision Timer",
    fullName = "Full",
    fullDetail = "${GameType.FULL.baseRounds} rounds · Quick Rounds from ${GameType.FULL.firstFastRound} · up to ${GameType.FULL.maxExtensions} extensions",
    miniName = "Mini",
    miniDetail = "${GameType.MINI.baseRounds} rounds · Quick Rounds from ${GameType.MINI.firstFastRound} · one extension only",
    normalName = "Normal",
    normalDetail = "Escalation cap ×8",
    classicName = "Classic",
    classicDetail = "Escalation cap ×2",
    secondsFormat = "%1\$d s",
    summaryLabel = "Time per decision",
    hint = "Card play uses the selected time; Dash, Bidding, and Estimates get an extra ${CreateGameUiState.TIMER_BONUS_SECONDS} s.",
    dashLabel = "Dash",
    biddingLabel = "Bidding",
    estimatesLabel = "Estimates",
    cardPlayLabel = "Card Play",
    confirm = "Confirm · Create Room",
    cancel = "Cancel",
    error = "Couldn't create the room. Check your connection and try again.",
    tiers = mapOf(
        BotTier.EASY to "Easy",
        BotTier.MEDIUM to "Medium",
        BotTier.HARD to "Hard",
        BotTier.EXPERT to "Expert",
    ),
    personalities = listOf(
        PersonalityCopy(
            personality = BotPersonality.BALANCED,
            name = "Steady",
            blurb = "Plays it straight. Bids what the hand is worth.",
        ),
        PersonalityCopy(
            personality = BotPersonality.AGGRESSIVE,
            name = "The Shark",
            blurb = "Bids a touch high, hunts Super Calls, pressures the table.",
        ),
        PersonalityCopy(
            personality = BotPersonality.CONSERVATIVE,
            name = "The Fox",
            blurb = "Underbids for safety and loves a clean Dash.",
        ),
        PersonalityCopy(
            personality = BotPersonality.TRICKSTER,
            name = "The Joker",
            blurb = "High variance — unpredictable Dashes and bold calls.",
        ),
    ),
)

private val ArStrings = CreateGameStrings(
    title = "ظبّط البولة 🎴",
    subtitle = "ظبط البولة زي ما تحب",
    gameTypeLabel = "طول البولة 🎴",
    calculationLabel = "طريقة الحساب",
    botDifficultyLabel = "مستوى الـ AI 🤖",
    botPersonalityLabel = "ستايل الـ AI",
    decisionTimerLabel = "وقت الرمية ⏱️",
    fullName = "بولة كاملة",
    fullDetail = "بولة كاملة، ${GameType.FULL.baseRounds} راوند إلا لو في صعايدة",
    miniName = "ميني",
    miniDetail = "بولة ميني، ${GameType.MINI.baseRounds} راوند إلا لو في صعايدة، مرة واحدة بس",
    normalName = "حسبة عادية",
    normalDetail = "حد الضرب×8",
    classicName = "كلاسيك",
    classicDetail = "حد الضرب×2",
    secondsFormat = "الثانية %1\$d",
    summaryLabel = "ملخص وقت الرامية",
    hint = "وقت الرمية، تزيد ${CreateGameUiState.TIMER_BONUS_SECONDS} ثواني في الداش، المزاد والتخمين",
    dashLabel = "داش كول",
    biddingLabel = "مرحلة المزاد",
    estimatesLabel = "مرحلة التقدير",
    cardPlayLabel = "مرحلة رمي الورق",
    confirm = "تأكيد وبدء القعدة",
    cancel = "إلغاء",
    error = "معرفناش نظبط القعدة، اتأكد من النت وجرّب تاني! 😅",
    tiers = mapOf(
        BotTier.EASY to "غلبان",
        BotTier.MEDIUM to "عادى",
        BotTier.HARD to "خبير",
        BotTier.EXPERT to "معلم",
    ),
    personalities = listOf(
        PersonalityCopy(
            personality = BotPersonality.BALANCED,
            name = "الرزين",
            blurb = "لا بيزوّدها ولا يفرّط فيها… يوزن إيده ويطلب على قدّها. مفيش مغامرات مالهاش لازمة.",
        ),
        PersonalityCopy(
            personality = BotPersonality.AGGRESSIVE,
            name = "القرش",
            blurb = "بيشمّ ريحة الفرصة من بعيد! يعلي الكول، ويطارد السوبر كول، ويخلّي كل اللي على الترابيزة بيعملوله ألف حساب.",
        ),
        PersonalityCopy(
            personality = BotPersonality.CONSERVATIVE,
            name = "التعلب",
            blurb = "مش بتاع مخاطرة! يقلّل طلبه ويلعبها على المضمون، ويستنى فرصته يعمل داش نضيف ويخرج منها كسبان.",
        ),
        PersonalityCopy(
            personality = BotPersonality.TRICKSTER,
            name = "الجوكر",
            blurb = "محدش عارف هيفكر في إيه! مرة داش تقلب الترابيزة، ومرة كول جريء يخليك تعيد حساباتك كلها. معاه مفيش حاجة مضمونة!",
        ),
    ),
)

private fun formatSeconds(template: String, seconds: Int): String =
    template.replace("%1\$d", seconds.toString())

// ---------------------------------------------------------------------------
// Screen Entry Point (Fixed 932 x 430 Landscape Stage)
// ---------------------------------------------------------------------------

@Composable
fun CreateGameScreen(
    state: CreateGameUiState,
    busy: Boolean,
    createError: Boolean,
    onGameType: (GameType) -> Unit,
    onScoringMode: (ScoringMode) -> Unit,
    onBotTier: (BotTier) -> Unit,
    onBotPersonality: (BotPersonality) -> Unit,
    onDecisionTimerSeconds: (Int) -> Unit,
    onCreateRoom: () -> Unit,
    onCancel: () -> Unit,
    initialLanguage: UiLanguage? = null,
    modifier: Modifier = Modifier,
) {
    // In-screen EN/AR pill is local UI state (draft): defaults to the
    // system locale, overridable via initialLanguage (used by previews).
    val systemLanguage =
        if (LocalConfiguration.current.locales[0].language == "ar") UiLanguage.AR else UiLanguage.EN
    var activeLanguage by remember(initialLanguage, systemLanguage) {
        mutableStateOf(initialLanguage ?: systemLanguage)
    }
    val isArabic = activeLanguage == UiLanguage.AR
    val strings = if (isArabic) ArStrings else EnStrings
    val layoutDirection = if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr
    val phases = remember(state.decisionTimerSeconds, state.phaseDecisionSeconds) {
        val byPhase = state.phaseDecisionSeconds.toMap()
        PhaseDecisionSeconds(
            dash = byPhase[CreateGameUiState.PHASE_DASH] ?: state.decisionTimerSeconds + CreateGameUiState.TIMER_BONUS_SECONDS,
            bidding = byPhase[CreateGameUiState.PHASE_BIDDING] ?: state.decisionTimerSeconds + CreateGameUiState.TIMER_BONUS_SECONDS,
            estimates = byPhase[CreateGameUiState.PHASE_ESTIMATES] ?: state.decisionTimerSeconds + CreateGameUiState.TIMER_BONUS_SECONDS,
            cardPlay = byPhase[CreateGameUiState.PHASE_CARD_PLAY] ?: state.decisionTimerSeconds,
        )
    }

    val col1Width = if (isArabic) 232.dp else 262.dp
    val col2Width = if (isArabic) 336.dp else 292.dp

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

        Box(
            modifier = Modifier
                .requiredSize(width = 932.dp, height = 430.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin.Center
                }
                .drawBehind {
                    drawCreateGameBackdrop()
                },
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 20.dp, top = 10.dp, end = 20.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CreateGameHeader(
                        title = strings.title,
                        subtitle = strings.subtitle,
                        isArabic = isArabic,
                        selectedLanguage = activeLanguage,
                        onLanguageSelected = { activeLanguage = it },
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Column 1: Game Type + Calculation
                        Column(
                            modifier = Modifier
                                .width(col1Width)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            GroupPanel(
                                label = strings.gameTypeLabel,
                                isArabic = isArabic,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    LabeledOptionCard(
                                        name = strings.fullName,
                                        detail = strings.fullDetail,
                                        selected = state.gameType == GameType.FULL,
                                        enabled = !busy,
                                        isArabic = isArabic,
                                        compactArabic = false,
                                        onClick = { onGameType(GameType.FULL) },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    LabeledOptionCard(
                                        name = strings.miniName,
                                        detail = strings.miniDetail,
                                        selected = state.gameType == GameType.MINI,
                                        enabled = !busy,
                                        isArabic = isArabic,
                                        compactArabic = false,
                                        onClick = { onGameType(GameType.MINI) },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }

                            GroupPanel(
                                label = strings.calculationLabel,
                                isArabic = isArabic,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    LabeledOptionCard(
                                        name = strings.normalName,
                                        detail = strings.normalDetail,
                                        selected = state.scoringMode == ScoringMode.NORMAL,
                                        enabled = !busy,
                                        isArabic = isArabic,
                                        compactArabic = false,
                                        onClick = { onScoringMode(ScoringMode.NORMAL) },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    LabeledOptionCard(
                                        name = strings.classicName,
                                        detail = strings.classicDetail,
                                        selected = state.scoringMode == ScoringMode.CLASSIC,
                                        enabled = !busy,
                                        isArabic = isArabic,
                                        compactArabic = false,
                                        onClick = { onScoringMode(ScoringMode.CLASSIC) },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }

                        // Column 2: Bot Difficulty + Bot Personality (2x2)
                        Column(
                            modifier = Modifier
                                .width(col2Width)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            GroupPanel(
                                label = strings.botDifficultyLabel,
                                isArabic = isArabic,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    BotTier.values().forEach { tier ->
                                        PickerSegmentButton(
                                            label = strings.tiers[tier] ?: tier.name,
                                            selected = state.botTier == tier,
                                            enabled = !busy,
                                            isArabic = isArabic,
                                            onClick = { onBotTier(tier) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }

                            GroupPanel(
                                label = strings.botPersonalityLabel,
                                isArabic = isArabic,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    strings.personalities.chunked(2).forEach { rowItems ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(IntrinsicSize.Max),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            rowItems.forEach { item ->
                                                LabeledOptionCard(
                                                    name = item.name,
                                                    detail = item.blurb,
                                                    selected = state.botPersonality == item.personality,
                                                    enabled = !busy,
                                                    isArabic = isArabic,
                                                    compactArabic = true,
                                                    onClick = { onBotPersonality(item.personality) },
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .fillMaxHeight(),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Column 3: Decision Timer + Time per decision + Error + Actions
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            GroupPanel(
                                label = strings.decisionTimerLabel,
                                isArabic = isArabic,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    CreateGameUiState.TIMER_CHOICES.forEach { seconds ->
                                        PickerSegmentButton(
                                            label = formatSeconds(strings.secondsFormat, seconds),
                                            selected = state.decisionTimerSeconds == seconds,
                                            enabled = !busy,
                                            isArabic = isArabic,
                                            onClick = { onDecisionTimerSeconds(seconds) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }

                            GroupPanel(
                                label = strings.summaryLabel,
                                isArabic = isArabic,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(IntrinsicSize.Max),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    PhaseSummaryTile(
                                        name = strings.dashLabel,
                                        value = formatSeconds(strings.secondsFormat, phases.dash),
                                        highlighted = false,
                                        isArabic = isArabic,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                    )
                                    PhaseSummaryTile(
                                        name = strings.biddingLabel,
                                        value = formatSeconds(strings.secondsFormat, phases.bidding),
                                        highlighted = false,
                                        isArabic = isArabic,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                    )
                                    PhaseSummaryTile(
                                        name = strings.estimatesLabel,
                                        value = formatSeconds(strings.secondsFormat, phases.estimates),
                                        highlighted = false,
                                        isArabic = isArabic,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                    )
                                    PhaseSummaryTile(
                                        name = strings.cardPlayLabel,
                                        value = formatSeconds(strings.secondsFormat, phases.cardPlay),
                                        highlighted = true,
                                        isArabic = isArabic,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                    )
                                }

                                Text(
                                    text = strings.hint,
                                    style = TextStyle(
                                        fontFamily = if (isArabic) BodyFamily else BodyFamily,
                                        fontSize = if (isArabic) 11.5.sp else 10.5.sp,
                                        lineHeight = if (isArabic) 18.4.sp else 14.7.sp,
                                        color = CreateGamePalette.InkDim,
                                    ),
                                )
                            }

                            Spacer(modifier = Modifier.weight(1f))

                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (createError) {
                                    ErrorBanner(
                                        message = strings.error,
                                        isArabic = isArabic,
                                    )
                                }

                                PrimaryConfirmButton(
                                    label = strings.confirm,
                                    busy = busy,
                                    isArabic = isArabic,
                                    onClick = onCreateRoom,
                                )

                                GhostCancelButton(
                                    label = strings.cancel,
                                    enabled = !busy,
                                    isArabic = isArabic,
                                    onClick = onCancel,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Backdrop (matches CSS radial-gradient(90% 80% at 50% -10%, gold@.10, transparent 60%))
// ---------------------------------------------------------------------------

private fun DrawScope.drawCreateGameBackdrop() {
    drawRect(color = CreateGamePalette.Bg)

    val centerX = size.width * 0.50f
    val centerY = -size.height * 0.10f
    val radiusX = (size.width * 0.45f).coerceAtLeast(1f) // CSS 90% is a diameter
    val radiusY = (size.height * 0.40f).coerceAtLeast(1f) // CSS 80% is a diameter

    withTransform({
        scale(
            scaleX = 1f,
            scaleY = radiusY / radiusX,
            pivot = Offset(centerX, centerY),
        )
    }) {
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to CreateGamePalette.Gold.copy(alpha = 0.10f),
                0.60f to Color.Transparent,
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
// Header (44dp height: LTR Brand + Separator + Titles + End LTR Language Pill)
// ---------------------------------------------------------------------------

@Composable
private fun CreateGameHeader(
    title: String,
    subtitle: String,
    isArabic: Boolean,
    selectedLanguage: UiLanguage,
    onLanguageSelected: (UiLanguage) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Brand stays LTR in both EN and AR
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StaticSpadeMark(modifier = Modifier.size(34.dp))
                Text(
                    text = "MADE",
                    style = TextStyle(
                        fontFamily = DisplayFamily,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.20.em,
                        lineHeight = 22.sp,
                        color = CreateGamePalette.GoldHi,
                    ),
                )
            }
        }

        Box(
            modifier = Modifier
                .width(1.dp)
                .height(30.dp)
                .background(CreateGamePalette.Line),
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    fontFamily = if (isArabic) BodyFamily else DisplayFamily,
                    fontSize = if (isArabic) 20.sp else 24.sp,
                    fontWeight = if (isArabic) FontWeight.Bold else FontWeight.SemiBold,
                    lineHeight = if (isArabic) 25.sp else 25.2.sp,
                    color = CreateGamePalette.GoldHi,
                ),
            )
            Text(
                text = subtitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    fontFamily = if (isArabic) BodyFamily else BodyFamily,
                    fontSize = if (isArabic) 12.5.sp else 11.5.sp,
                    lineHeight = if (isArabic) 16.25.sp else 14.95.sp,
                    color = CreateGamePalette.InkDim,
                ),
            )
        }

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            LanguagePill(
                selectedLanguage = selectedLanguage,
                onLanguageSelected = onLanguageSelected,
            )
        }
    }
}

@Composable
private fun LanguagePill(
    selectedLanguage: UiLanguage,
    onLanguageSelected: (UiLanguage) -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .border(width = 1.dp, color = CreateGamePalette.Line, shape = shape)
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
            .size(width = 44.dp, height = 28.dp)
            .background(if (isSelected) CreateGamePalette.Gold else Color.Transparent)
            .then(
                if (isFocused) {
                    Modifier.border(width = 2.dp, color = CreateGamePalette.GoldHi)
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
                color = if (isSelected) CreateGamePalette.ButtonInk else CreateGamePalette.InkDim,
            ),
        )
    }
}

// ---------------------------------------------------------------------------
// Static Spade + Soundwave Brand Mark (34dp in header, zero animation)
// ---------------------------------------------------------------------------

private const val SPADE_SVG_PATH =
    "M50,7 C50,7 18,37 18,59 C18,73 29,82 40,79 C45,78 48,74 49,69 " +
        "C49,69 47,87 37,93 L63,93 C53,87 51,69 51,69 C52,74 55,78 60,79 " +
        "C71,82 82,73 82,59 C82,37 50,7 50,7 Z"

private data class WaveBar(val x: Float, val y: Float, val height: Float)

private val WAVE_BARS = listOf(
    WaveBar(35.0f, 47.0f, 18.0f),
    WaveBar(40.0f, 42.0f, 28.0f),
    WaveBar(45.0f, 37.0f, 38.0f),
    WaveBar(49.5f, 33.0f, 46.0f),
    WaveBar(54.0f, 37.0f, 38.0f),
    WaveBar(59.0f, 42.0f, 28.0f),
    WaveBar(64.0f, 47.0f, 18.0f),
)

@Composable
private fun StaticSpadeMark(modifier: Modifier = Modifier) {
    val spadePath = remember {
        PathParser().parsePathString(SPADE_SVG_PATH).toPath()
    }
    val goldStrokeBrush = remember {
        Brush.linearGradient(
            0.00f to CreateGamePalette.GoldLight,
            0.45f to CreateGamePalette.Gold,
            1.00f to CreateGamePalette.GoldLo,
            start = Offset(0f, 0f),
            end = Offset(100f, 100f),
        )
    }
    val spadeFillBrush = remember {
        Brush.verticalGradient(
            0.00f to CreateGamePalette.Gold.copy(alpha = 0.16f),
            1.00f to CreateGamePalette.GoldLo.copy(alpha = 0.04f),
            startY = 0f,
            endY = 100f,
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
            drawPath(path = spadePath, brush = spadeFillBrush)
            clipPath(spadePath) {
                WAVE_BARS.forEach { bar ->
                    drawRoundRect(
                        brush = goldStrokeBrush,
                        topLeft = Offset(bar.x, bar.y),
                        size = Size(width = 3f, height = bar.height),
                        cornerRadius = CornerRadius(1.5f, 1.5f),
                    )
                }
            }
            drawPath(
                path = spadePath,
                brush = goldStrokeBrush,
                style = Stroke(
                    width = 3f,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Group Panel & Reusable Option / Picker Controls
// ---------------------------------------------------------------------------

@Composable
private fun GroupPanel(
    label: String,
    isArabic: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(11.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(CreateGamePalette.Panel)
            .border(width = 1.dp, color = CreateGamePalette.Line, shape = shape)
            .padding(start = 10.dp, top = 9.dp, end = 10.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(
            text = label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                fontFamily = if (isArabic) BodyFamily else BodyFamily,
                fontSize = if (isArabic) 12.5.sp else 11.sp,
                lineHeight = if (isArabic) 16.25.sp else 14.3.sp,
                letterSpacing = if (isArabic) 0.em else 0.07.em,
                fontWeight = FontWeight.SemiBold,
                color = CreateGamePalette.Gold,
            ),
        )
        content()
    }
}

@Composable
private fun LabeledOptionCard(
    name: String,
    detail: String,
    selected: Boolean,
    enabled: Boolean,
    isArabic: Boolean,
    compactArabic: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(9.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val borderColor = when {
        isFocused && enabled -> CreateGamePalette.GoldHi
        selected -> CreateGamePalette.Gold
        else -> CreateGamePalette.Line
    }
    val borderWidth = if (isFocused && enabled) 2.dp else 1.dp

    val horizontalPad = if (isArabic && compactArabic) 7.dp else 8.dp
    val verticalPad = if (isArabic && compactArabic) 6.dp else 7.dp
    val innerGap = if (isArabic && compactArabic) 2.dp else 3.dp
    val detailSize = when {
        isArabic && compactArabic -> 10.5.sp
        isArabic -> 11.5.sp
        else -> 10.5.sp
    }
    val detailLineHeight = when {
        isArabic && compactArabic -> 14.7.sp
        isArabic -> 17.8.sp
        else -> 14.7.sp
    }

    Column(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.50f)
            .clip(shape)
            .background(if (selected) CreateGamePalette.Panel2 else CreateGamePalette.Panel)
            .border(width = borderWidth, color = borderColor, shape = shape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                this.selected = selected
            }
            .padding(horizontal = horizontalPad, vertical = verticalPad),
        verticalArrangement = Arrangement.spacedBy(innerGap),
    ) {
        Text(
            text = name,
            style = TextStyle(
                fontFamily = if (isArabic) BodyFamily else BodyFamily,
                fontSize = if (isArabic) 14.sp else 13.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = if (isArabic) 17.5.sp else 16.25.sp,
                color = if (selected) CreateGamePalette.GoldHi else CreateGamePalette.Ink,
            ),
        )
        Text(
            text = detail,
            style = TextStyle(
                fontFamily = if (isArabic) BodyFamily else BodyFamily,
                fontSize = detailSize,
                lineHeight = detailLineHeight,
                color = CreateGamePalette.InkDim,
            ),
        )
    }
}

@Composable
private fun PickerSegmentButton(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    isArabic: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(9.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val selectedGradient = remember {
        Brush.verticalGradient(
            0.0f to CreateGamePalette.GoldHi,
            1.0f to CreateGamePalette.Gold,
        )
    }
    val borderColor = when {
        isFocused && enabled -> CreateGamePalette.GoldHi
        selected -> CreateGamePalette.Gold
        else -> CreateGamePalette.Line
    }
    val borderWidth = if (isFocused && enabled) 2.dp else 1.dp

    Box(
        modifier = modifier
            .height(34.dp)
            .alpha(if (enabled) 1f else 0.50f)
            .clip(shape)
            .then(
                if (selected) {
                    Modifier.background(brush = selectedGradient)
                } else {
                    Modifier.background(CreateGamePalette.ControlBg)
                },
            )
            .border(width = borderWidth, color = borderColor, shape = shape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                this.selected = selected
            }
            .padding(horizontal = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = TextStyle(
                fontFamily = if (isArabic) BodyFamily else BodyFamily,
                fontSize = if (isArabic) 13.5.sp else 12.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                lineHeight = if (isArabic) 16.2.sp else 15.sp,
                color = if (selected) CreateGamePalette.ButtonInk else CreateGamePalette.Ink,
            ),
        )
    }
}

// ---------------------------------------------------------------------------
// Phase Summary Tile, Error Banner & Bottom Action Buttons
// ---------------------------------------------------------------------------

@Composable
private fun PhaseSummaryTile(
    name: String,
    value: String,
    highlighted: Boolean,
    isArabic: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)

    Column(
        modifier = modifier
            .clip(shape)
            .background(CreateGamePalette.Panel2)
            .border(
                width = 1.dp,
                color = if (highlighted) CreateGamePalette.Gold else Color.Transparent,
                shape = shape,
            )
            .padding(horizontal = 3.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = name,
            textAlign = TextAlign.Center,
            style = TextStyle(
                fontFamily = if (isArabic) BodyFamily else BodyFamily,
                fontSize = if (isArabic) 11.5.sp else 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = if (isArabic) 13.8.sp else 12.6.sp,
                color = CreateGamePalette.Ink,
            ),
        )
        Text(
            text = value,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                fontFamily = if (isArabic) BodyFamily else BodyFamily,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 16.8.sp,
                color = if (highlighted) CreateGamePalette.GoldHi else CreateGamePalette.Ink,
            ),
        )
    }
}

@Composable
private fun ErrorBanner(
    message: String,
    isArabic: Boolean,
) {
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CreateGamePalette.ErrBg)
            .border(width = 1.dp, color = CreateGamePalette.ErrBorder, shape = shape)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .semantics {
                liveRegion = LiveRegionMode.Polite
            },
    ) {
        Text(
            text = message,
            style = TextStyle(
                fontFamily = if (isArabic) BodyFamily else BodyFamily,
                fontSize = if (isArabic) 12.5.sp else 11.5.sp,
                lineHeight = if (isArabic) 20.sp else 16.1.sp,
                color = CreateGamePalette.Err,
            ),
        )
    }
}

@Composable
private fun PrimaryConfirmButton(
    label: String,
    busy: Boolean,
    isArabic: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val gradient = remember {
        Brush.verticalGradient(
            0.0f to CreateGamePalette.GoldHi,
            1.0f to CreateGamePalette.Gold,
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .alpha(if (busy) 0.50f else 1f)
            .clip(shape)
            .background(brush = gradient)
            .then(
                if (isFocused && !busy) {
                    Modifier.border(width = 2.dp, color = CreateGamePalette.GoldHi, shape = shape)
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
                if (busy) {
                    contentDescription = label
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = CreateGamePalette.ButtonInk,
                trackColor = CreateGamePalette.ButtonInk.copy(alpha = 0.30f),
                strokeWidth = 2.dp,
            )
        } else {
            Text(
                text = label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                style = TextStyle(
                    fontFamily = if (isArabic) BodyFamily else BodyFamily,
                    fontSize = if (isArabic) 15.sp else 14.sp,
                    fontWeight = if (isArabic) FontWeight.Bold else FontWeight.SemiBold,
                    lineHeight = if (isArabic) 19.5.sp else 18.2.sp,
                    color = CreateGamePalette.ButtonInk,
                ),
            )
        }
    }
}

@Composable
private fun GhostCancelButton(
    label: String,
    enabled: Boolean,
    isArabic: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
            .alpha(if (enabled) 1f else 0.50f)
            .clip(shape)
            .background(CreateGamePalette.ControlBg)
            .border(
                width = if (isFocused && enabled) 2.dp else 1.dp,
                color = if (isFocused && enabled) CreateGamePalette.GoldHi else CreateGamePalette.Line,
                shape = shape,
            )
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = TextStyle(
                fontFamily = if (isArabic) BodyFamily else BodyFamily,
                fontSize = 13.sp,
                lineHeight = 16.9.sp,
                color = CreateGamePalette.InkDim,
            ),
        )
    }
}

// ---------------------------------------------------------------------------
// Previews (932 x 430 Landscape)
// ---------------------------------------------------------------------------

@Composable
private fun CreateGamePreviewHost(
    initialState: CreateGameUiState,
    busy: Boolean = false,
    createError: Boolean = false,
    initialLanguage: UiLanguage? = null,
) {
    var state by remember { mutableStateOf(initialState) }
    MaterialTheme {
        CreateGameScreen(
            state = state,
            initialLanguage = initialLanguage,
            busy = busy,
            createError = createError,
            onGameType = { state = state.copy(gameType = it) },
            onScoringMode = { state = state.copy(scoringMode = it) },
            onBotTier = { state = state.copy(botTier = it) },
            onBotPersonality = { state = state.copy(botPersonality = it) },
            onDecisionTimerSeconds = { state = state.copy(decisionTimerSeconds = it) },
            onCreateRoom = {},
            onCancel = {},
        )
    }
}

@Preview(name = "EN Defaults", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun CreateGameEnDefaultsPreview() {
    CreateGamePreviewHost(CreateGameUiState())
}

@Preview(name = "AR Defaults", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun CreateGameArDefaultsPreview() {
    CreateGamePreviewHost(CreateGameUiState())
}

@Preview(name = "EN Busy", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun CreateGameEnBusyPreview() {
    CreateGamePreviewHost(
        initialState = CreateGameUiState(),
        busy = true,
    )
}

@Preview(name = "EN Error", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun CreateGameEnErrorPreview() {
    CreateGamePreviewHost(
        initialState = CreateGameUiState(),
        createError = true,
    )
}
