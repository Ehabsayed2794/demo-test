package com.estemshan.game.ui.lobby

import com.estemshan.game.R
import com.estemshan.game.ui.theme.BodyFamily
import com.estemshan.game.ui.theme.DisplayFamily
import com.estemshan.game.ui.theme.EstemshanColors
import com.estemshan.game.ui.theme.MonoFamily

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------------------
// REQUIRES Compose BOM 2024.06.00 (UI >= 1.6) pinned by the integrator in
// build.gradle.kts.
//
// Fonts: shared theme families (DisplayFamily / BodyFamily / MonoFamily),
// backed by the real files in res/font.
//
// Required font weights to supply in res/font:
// - Marcellus: 400
// - Saira: 400, 500, 600, 700
// - Spline Sans Mono: 500, 600
// - Noto Naskh Arabic: 400, 600, 700
//
// NOTE: EstemshanColors and font families are included directly in this file
// so it compiles standalone; the integrator should dedupe them into a shared
// theme package alongside LoginScreen.kt.
//
// CARD ARTWORK RESOURCES:
// Copy ranked-art-lantern.jpg -> res/drawable-nodpi/ranked_art.jpg
// Copy friends-art-4men.jpg   -> res/drawable-nodpi/friends_art.jpg
// Copy ai-art-cyborg-sphinx.jpg -> res/drawable-nodpi/ai_art.jpg
// When artworkRes <= 0 (previews without Android resources), the card draws
// a ColorPainter/gradient placeholder matching the HTML fallback stops.
// ---------------------------------------------------------------------------



private object LobbyPalette {
    val ScreenGradTop = Color(0xFF171008)
    val ScreenGradBottom = Color(0xFF080604)
    val TopRadialGlow = Color(0xFF8D5420)
    val AvatarText = Color(0xFF3D2708)
    val OnlinePillBg = EstemshanColors.Gold.copy(alpha = 0.14f)
    val OnlinePillBorder = EstemshanColors.Gold.copy(alpha = 0.32f)
    val BadgeBg = Color(0xFF0A0806).copy(alpha = 0.72f)
    val BadgeBorder = Color(0xFFFFF0D2).copy(alpha = 0.10f)
    val CtaBg = Color(0xFF1A1713).copy(alpha = 0.88f)
    val CtaPressedBg = Color(0xFF2C2720).copy(alpha = 0.92f)
    val CtaBorder = Color(0xFFFFF0D2).copy(alpha = 0.12f)
    val LockedInk = Color(0xFFC9C2B4)
    val RankedInnerGlow = Color(0xFFE88228)
    val NavPressedBg = Color(0xFFFFF0D2).copy(alpha = 0.05f)
    val ScrimBottom = Color(0xFF080604)

    // Fallback card gradient stops from Estimation_Lobby_AR.html (.fb-ranked / .fb-friends / .fb-ai)
    val RankedFallbackTop = Color(0xFF8A5A30)
    val RankedFallbackMid = Color(0xFF5A3719)
    val RankedFallbackBottom = Color(0xFF2A180A)

    val FriendsFallbackTop = Color(0xFF1F6A72)
    val FriendsFallbackMid = Color(0xFFB8743A)
    val FriendsFallbackBottom = Color(0xFF3A2412)

    val AiFallbackTop = Color(0xFF0F3A3E)
    val AiFallbackMid = Color(0xFF1A4A4A)
    val AiFallbackBottom = Color(0xFF8A6A24)
}

// ---------------------------------------------------------------------------
// State & Language Presets
// ---------------------------------------------------------------------------

enum class UiLanguage { EN, AR }

@Immutable
data class ModeCardUiState(
    val title: String,
    val subtitle: String,
    val badgeText: String?,
    val ctaText: String?,
    val artworkRes: Int,
    val eyebrow: String? = null,
    val showCardsTitleIcon: Boolean = false,
    val locked: Boolean = false,
    val featured: Boolean = false,
)

@Immutable
data class LobbyDesignUiState(
    val language: UiLanguage = UiLanguage.EN,
    val playerName: String = "Khaled_X",
    val onlineCountText: String = "128,400",
    val cards: List<ModeCardUiState> = defaultCards(language),
)

/**
 * Default cards per language. [artworkRes] defaults to `0` (HTML gradient/ColorPainter
 * fallback) so previews render safely without Android resources; pass
 * `R.drawable.ranked_art`, `R.drawable.friends_art`, and `R.drawable.ai_art` in production.
 */
fun defaultCards(
    language: UiLanguage,
    rankedArtRes: Int = 0,
    friendsArtRes: Int = 0,
    aiArtRes: Int = 0,
): List<ModeCardUiState> = when (language) {
    UiLanguage.EN -> listOf(
        ModeCardUiState(
            title = "Ranked Match",
            subtitle = "Climb the divisions. Earn your crown.",
            badgeText = null,
            ctaText = null,
            artworkRes = rankedArtRes,
            locked = true,
            featured = true,
        ),
        ModeCardUiState(
            title = "Play with Friends",
            subtitle = "Private room. Your rules, your table.",
            badgeText = "4 online",
            ctaText = "Create Room",
            artworkRes = friendsArtRes,
        ),
        ModeCardUiState(
            title = "Play vs AI",
            subtitle = "Sharpen your strategy against the Sphinx.",
            badgeText = "4 levels",
            ctaText = "Choose Level",
            artworkRes = aiArtRes,
        ),
    )

    UiLanguage.AR -> listOf(
        ModeCardUiState(
            eyebrow = "التصنيف",
            title = "طريق الملوك",
            subtitle = "اصعد بين المستويات واكسب تاجك",
            badgeText = null,
            ctaText = null,
            artworkRes = rankedArtRes,
            locked = true,
            featured = true,
        ),
        ModeCardUiState(
            title = "لمّ القعدة",
            subtitle = "اختار قعدتك، وابعت الكود والعب على مزاجك",
            badgeText = "4 متصلون",
            ctaText = "إنشاء غرفة",
            artworkRes = friendsArtRes,
            showCardsTitleIcon = true,
        ),
        ModeCardUiState(
            title = "مين قدّك؟",
            subtitle = "أربع مستويات من الغلبان للمعلم.. اختار مين ينافسك",
            badgeText = "4 مستويات",
            ctaText = "اختار البوت",
            artworkRes = aiArtRes,
        ),
    )
}

private data class LobbyStrings(
    val tagline: String,
    val onlineLabel: String,
    val lockedLabel: String,
    val chevron: String,
    val shopLabel: String,
    val profileLabel: String,
    val settingsLabel: String,
)

private fun lobbyStrings(language: UiLanguage, onlineCountText: String): LobbyStrings =
    when (language) {
        UiLanguage.EN -> LobbyStrings(
            tagline = "The Competitive Egyptian Strategy Card Game",
            onlineLabel = "$onlineCountText players online",
            lockedLabel = "Coming Soon",
            chevron = "›",
            shopLabel = "Shop",
            profileLabel = "Profile",
            settingsLabel = "Settings",
        )

        UiLanguage.AR -> LobbyStrings(
            tagline = "القهوة نورت.. واللمة كملت",
            onlineLabel = "\u2066$onlineCountText\u2069 لاعب متصل الآن",
            lockedLabel = "قريبًا",
            chevron = "‹",
            shopLabel = "السوق",
            profileLabel = "بروفايلك",
            settingsLabel = "الإعدادات",
        )
    }

// ---------------------------------------------------------------------------
// Screen Composable (Stateless)
// ---------------------------------------------------------------------------

@Composable
fun LobbyDesignScreen(
    state: LobbyDesignUiState,
    onFriendsClick: () -> Unit,
    onAiClick: () -> Unit,
    onShopClick: () -> Unit,
    onProfileClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isRtl = state.language == UiLanguage.AR
    val layoutDirection = if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    val strings = lobbyStrings(state.language, state.onlineCountText)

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

        CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
            Box(
                modifier = Modifier
                    .requiredSize(width = 932.dp, height = 430.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin.Center
                    }
                    .drawBehind {
                        drawLobbyBackdrop()
                    },
            ) {
                // 1) Topbar: top 16dp, sides 26dp (display-only avatar + name; end empty)
                LobbyTopBar(
                    playerName = state.playerName,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp, start = 26.dp, end = 26.dp),
                )

                // 2) Masthead: top 80dp, sides 26dp
                LobbyMasthead(
                    language = state.language,
                    tagline = strings.tagline,
                    onlineLabel = strings.onlineLabel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 80.dp, start = 26.dp, end = 26.dp),
                )

                // 3) Main row: top 168dp, bottom 48dp => height 214dp, sides 26dp, gap 15dp
                Row(
                    modifier = Modifier
                        .padding(top = 168.dp, start = 26.dp, end = 26.dp)
                        .fillMaxWidth()
                        .height(214.dp),
                    horizontalArrangement = Arrangement.spacedBy(15.dp),
                ) {
                    state.cards.take(3).forEachIndexed { index, card ->
                        val onCtaClick: (() -> Unit)? = when {
                            card.locked -> null
                            index == 1 -> onFriendsClick
                            else -> onAiClick
                        }
                        LobbyModeCard(
                            card = card,
                            index = index,
                            language = state.language,
                            lockedLabel = strings.lockedLabel,
                            chevron = strings.chevron,
                            onCtaClick = onCtaClick,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }
                }

                // 4) Bottom nav: height 40dp, 1dp top border PanelLine, sides 26dp
                LobbyBottomNav(
                    shopLabel = strings.shopLabel,
                    profileLabel = strings.profileLabel,
                    settingsLabel = strings.settingsLabel,
                    language = state.language,
                    onShopClick = onShopClick,
                    onProfileClick = onProfileClick,
                    onSettingsClick = onSettingsClick,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 26.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Backdrop (Vertical Gradient + Radial Gold Glow + Top Wood-Grain Stripes)
// ---------------------------------------------------------------------------

private fun DrawScope.drawLobbyBackdrop() {
    // Vertical gradient: #171008 -> #0D0A07 (48%) -> #080604 (100%)
    drawRect(
        brush = Brush.verticalGradient(
            0.00f to LobbyPalette.ScreenGradTop,
            0.48f to EstemshanColors.Background,
            1.00f to LobbyPalette.ScreenGradBottom,
        ),
    )

    // Radial gold glow top-center (alpha 0.33 fading by 70%)
    val glowCenterX = size.width * 0.5f
    val glowCenterY = -size.height * 0.18f
    val glowRadiusX = (size.width * 0.70f).coerceAtLeast(1f)
    val glowRadiusY = (size.height * 0.325f).coerceAtLeast(1f)
    withTransform({
        scale(
            scaleX = 1f,
            scaleY = glowRadiusY / glowRadiusX,
            pivot = Offset(glowCenterX, glowCenterY),
        )
    }) {
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to LobbyPalette.TopRadialGlow.copy(alpha = 0.33f),
                0.70f to Color.Transparent,
                1.00f to Color.Transparent,
                center = Offset(glowCenterX, glowCenterY),
                radius = glowRadiusX,
            ),
            radius = glowRadiusX,
            center = Offset(glowCenterX, glowCenterY),
        )
    }

    // Faint vertical wood-grain stripes (alpha 0.16 / 0.10), masked by vertical alpha fade after 75% height
    val canvas = drawContext.canvas
    val fadeHeight = size.height * 0.75f
    canvas.saveLayer(Rect(0f, 0f, size.width, fadeHeight), Paint())

    val stripePeriod = 26.dp.toPx()
    val darkWidth = 9.dp.toPx()
    val midOffset = 15.dp.toPx()
    val midWidth = 11.dp.toPx()
    val darkColor = Color.Black.copy(alpha = 0.16f)
    val midColor = Color.Black.copy(alpha = 0.10f)

    var x = 0f
    while (x < size.width) {
        drawRect(
            color = darkColor,
            topLeft = Offset(x, 0f),
            size = Size(darkWidth, fadeHeight),
        )
        drawRect(
            color = midColor,
            topLeft = Offset(x + midOffset, 0f),
            size = Size(midWidth, fadeHeight),
        )
        x += stripePeriod
    }

    drawRect(
        brush = Brush.verticalGradient(
            0.00f to Color.Black,
            0.55f to Color.Black.copy(alpha = 0.55f),
            1.00f to Color.Transparent,
            startY = 0f,
            endY = fadeHeight,
        ),
        topLeft = Offset.Zero,
        size = Size(size.width, fadeHeight),
        blendMode = BlendMode.DstIn,
    )

    canvas.restore()
}

// ---------------------------------------------------------------------------
// Topbar (Display-only Avatar + Player Name)
// ---------------------------------------------------------------------------

@Composable
private fun LobbyTopBar(
    playerName: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val initial = playerName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "K"
            Box(
                modifier = Modifier
                    .size(50.dp) // 46dp inner circle + 2dp gradient ring
                    .clip(CircleShape)
                    .drawBehind {
                        // CSS linear-gradient(160deg, GoldHi, Gold 40%, GoldDim)
                        val dx = size.height * 0.364f
                        drawRect(
                            brush = Brush.linearGradient(
                                0.00f to EstemshanColors.GoldHi,
                                0.40f to EstemshanColors.Gold,
                                1.00f to EstemshanColors.GoldDim,
                                start = Offset((size.width - dx) * 0.5f, 0f),
                                end = Offset((size.width + dx) * 0.5f, size.height),
                            ),
                        )
                    }
                    .padding(2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .drawBehind {
                            val dx = size.height * 0.364f
                            drawRect(
                                brush = Brush.linearGradient(
                                    0.00f to EstemshanColors.GoldHi,
                                    0.45f to EstemshanColors.Gold,
                                    1.00f to EstemshanColors.GoldDim,
                                    start = Offset((size.width - dx) * 0.5f, 0f),
                                    end = Offset((size.width + dx) * 0.5f, size.height),
                                ),
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = initial,
                            color = LobbyPalette.AvatarText,
                            maxLines = 1,
                            style = TextStyle(
                                fontFamily = DisplayFamily,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Normal,
                                lineHeight = 20.sp,
                            ),
                        )
                    }
                }
            }

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = playerName,
                    color = EstemshanColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        fontFamily = DisplayFamily,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Normal,
                        letterSpacing = 0.05.em,
                        lineHeight = 17.sp,
                    ),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Masthead ("MADE" + Tagline + Online Pill)
// ---------------------------------------------------------------------------

@Composable
private fun LobbyMasthead(
    language: UiLanguage,
    tagline: String,
    onlineLabel: String,
    modifier: Modifier = Modifier,
) {
    val isAr = language == UiLanguage.AR

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 20.dp),
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = "MADE",
                    color = EstemshanColors.Ink,
                    maxLines = 1,
                    style = TextStyle(
                        fontFamily = DisplayFamily,
                        fontSize = 38.sp,
                        fontWeight = FontWeight.Normal,
                        letterSpacing = 0.10.em,
                        lineHeight = 38.sp,
                        shadow = Shadow(
                            color = EstemshanColors.Gold.copy(alpha = 0.21f),
                            offset = Offset(0f, 2f),
                            blurRadius = 18f,
                        ),
                    ),
                )
            }

            Text(
                text = annotateMonoDigits(tagline),
                color = EstemshanColors.InkDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 9.dp),
                style = TextStyle(
                    fontFamily = if (isAr) BodyFamily else BodyFamily,
                    fontSize = if (isAr) 14.sp else 13.sp,
                    fontWeight = FontWeight.Normal,
                    lineHeight = if (isAr) 18.2.sp else 16.sp,
                ),
            )
        }

        Box(
            modifier = Modifier
                .padding(bottom = 2.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(LobbyPalette.OnlinePillBg)
                .border(1.dp, LobbyPalette.OnlinePillBorder, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = annotateMonoDigits(onlineLabel),
                color = EstemshanColors.Gold,
                maxLines = 1,
                style = TextStyle(
                    fontFamily = if (isAr) BodyFamily else BodyFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 14.sp,
                ),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Mode Cards
// ---------------------------------------------------------------------------

@Composable
private fun LobbyModeCard(
    card: ModeCardUiState,
    index: Int,
    language: UiLanguage,
    lockedLabel: String,
    chevron: String,
    onCtaClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val isAr = language == UiLanguage.AR
    val cardShape = RoundedCornerShape(14.dp)
    val borderColor = if (card.featured) {
        EstemshanColors.Gold.copy(alpha = 0.60f)
    } else {
        EstemshanColors.PanelLine
    }

    val shadowModifier = if (card.featured) {
        Modifier.shadow(
            elevation = 14.dp,
            shape = cardShape,
            ambientColor = EstemshanColors.Gold.copy(alpha = 0.45f),
            spotColor = EstemshanColors.Gold.copy(alpha = 0.45f),
        )
    } else {
        Modifier
    }

    val (fbTop, fbMid, fbBottom) = when (index) {
        0 -> Triple(
            LobbyPalette.RankedFallbackTop,
            LobbyPalette.RankedFallbackMid,
            LobbyPalette.RankedFallbackBottom,
        )
        1 -> Triple(
            LobbyPalette.FriendsFallbackTop,
            LobbyPalette.FriendsFallbackMid,
            LobbyPalette.FriendsFallbackBottom,
        )
        else -> Triple(
            LobbyPalette.AiFallbackTop,
            LobbyPalette.AiFallbackMid,
            LobbyPalette.AiFallbackBottom,
        )
    }

    Box(
        modifier = modifier
            .then(shadowModifier)
            .clip(cardShape)
            .background(EstemshanColors.Panel)
            .border(1.dp, borderColor, cardShape),
    ) {
        // Fallback gradient colors matching Estimation_Lobby_AR.html
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val dx = size.height * 0.364f
                    val midStop = if (index == 1) 0.55f else 0.45f
                    drawRect(
                        brush = Brush.linearGradient(
                            0.00f to fbTop,
                            midStop to fbMid,
                            1.00f to fbBottom,
                            start = Offset((size.width - dx) * 0.5f, 0f),
                            end = Offset((size.width + dx) * 0.5f, size.height),
                        ),
                    )
                },
        )

        // Real drawable artwork when resource ID is supplied; ColorPainter fallback otherwise
        Image(
            painter = if (card.artworkRes > 0) {
                painterResource(id = card.artworkRes)
            } else {
                ColorPainter(Color.Transparent)
            },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            modifier = Modifier.fillMaxSize(),
        )

        // Vertical bottom scrim for readability
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.30f to LobbyPalette.ScrimBottom.copy(alpha = 0.0f),
                        0.55f to LobbyPalette.ScrimBottom.copy(alpha = 0.55f),
                        0.80f to LobbyPalette.ScrimBottom.copy(alpha = 0.92f),
                        1.00f to LobbyPalette.ScrimBottom,
                    ),
                ),
        )

        // Featured inner warm glow approximation
        if (card.featured) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val radius = size.maxDimension * 0.65f
                        drawRoundRect(
                            brush = Brush.radialGradient(
                                0.55f to Color.Transparent,
                                1.00f to LobbyPalette.RankedInnerGlow.copy(alpha = 0.14f),
                                center = Offset(size.width * 0.5f, size.height * 0.5f),
                                radius = radius,
                            ),
                            cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                        )
                        drawRoundRect(
                            color = LobbyPalette.RankedInnerGlow.copy(alpha = 0.12f),
                            cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                            style = Stroke(width = 3.dp.toPx()),
                        )
                    },
            )
        }

        // Badge pill (top-end; flips to top-left automatically under LayoutDirection.Rtl)
        if (card.badgeText != null) {
            val badgeShape = RoundedCornerShape(11.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 11.dp, end = 11.dp)
                    .clip(badgeShape)
                    .background(LobbyPalette.BadgeBg)
                    .border(1.dp, LobbyPalette.BadgeBorder, badgeShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = annotateMonoDigits(card.badgeText),
                    color = EstemshanColors.InkDim,
                    maxLines = 1,
                    style = TextStyle(
                        fontFamily = if (isAr) BodyFamily else BodyFamily,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 14.sp,
                    ),
                )
            }
        }

        // Bottom content block
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
        ) {
            if (card.eyebrow != null) {
                Text(
                    text = card.eyebrow,
                    color = EstemshanColors.Gold,
                    maxLines = 1,
                    style = TextStyle(
                        fontFamily = if (isAr) BodyFamily else BodyFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 14.3.sp,
                    ),
                )
            }
            if (card.showCardsTitleIcon) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CardsTitleIcon(modifier = Modifier.size(18.dp))
                    Text(
                        text = card.title,
                        color = EstemshanColors.Ink,
                        style = TextStyle(
                            fontFamily = if (isAr) BodyFamily else DisplayFamily,
                            fontSize = 20.sp,
                            fontWeight = if (isAr) FontWeight.SemiBold else FontWeight.Normal,
                            letterSpacing = if (isAr) 0.em else 0.04.em,
                            lineHeight = if (isAr) 28.sp else 23.sp,
                        ),
                    )
                }
            } else {
                Text(
                    text = card.title,
                    color = EstemshanColors.Ink,
                    style = TextStyle(
                        fontFamily = if (isAr) BodyFamily else DisplayFamily,
                        fontSize = 20.sp,
                        fontWeight = if (isAr) FontWeight.SemiBold else FontWeight.Normal,
                        letterSpacing = if (isAr) 0.em else 0.04.em,
                        lineHeight = if (isAr) 28.sp else 23.sp,
                    ),
                )
            }
            Text(
                text = annotateMonoDigits(card.subtitle),
                color = EstemshanColors.InkDim,
                modifier = Modifier.padding(top = if (isAr) 2.dp else 4.dp),
                style = TextStyle(
                    fontFamily = if (isAr) BodyFamily else BodyFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Normal,
                    lineHeight = 17.4.sp,
                ),
            )

            if (card.locked) {
                // Non-clickable locked row (no Role.Button, no touch target)
                Row(
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .padding(horizontal = 2.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PadlockIcon(modifier = Modifier.size(15.dp))
                    Text(
                        text = lockedLabel,
                        color = LobbyPalette.LockedInk,
                        maxLines = 1,
                        style = TextStyle(
                            fontFamily = if (isAr) BodyFamily else BodyFamily,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 18.sp,
                        ),
                    )
                }
            } else if (card.ctaText != null && onCtaClick != null) {
                ModeCtaButton(
                    text = card.ctaText,
                    chevron = chevron,
                    isAr = isAr,
                    onClick = onCtaClick,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun ModeCtaButton(
    text: String,
    chevron: String,
    isAr: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val ctaShape = RoundedCornerShape(10.dp)

    Row(
        modifier = modifier
            .graphicsLayer {
                val scale = if (isPressed) 0.97f else 1f
                scaleX = scale
                scaleY = scale
            }
            .clip(ctaShape)
            .background(if (isPressed) LobbyPalette.CtaPressedBg else LobbyPalette.CtaBg)
            .border(1.dp, LobbyPalette.CtaBorder, ctaShape)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = text }
            .padding(horizontal = 16.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            color = EstemshanColors.Ink,
            maxLines = 1,
            style = TextStyle(
                fontFamily = if (isAr) BodyFamily else BodyFamily,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 17.5.sp,
            ),
        )
        Text(
            text = chevron,
            color = EstemshanColors.InkDim,
            maxLines = 1,
            style = TextStyle(
                fontFamily = if (isAr) BodyFamily else BodyFamily,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 16.sp,
            ),
        )
    }
}

@Composable
private fun CardsTitleIcon(modifier: Modifier = Modifier) {
    // Exact dual-card + diamond SVG from Estimation_Lobby_AR.html (24x24 viewBox)
    val diamondPath = remember {
        PathParser().parsePathString("M9 11.2 10.4 13.6 9 16 7.6 13.6Z").toPath()
    }
    Canvas(modifier = modifier) {
        val stroke = Stroke(
            width = 1.6f,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        withTransform({
            scale(
                scaleX = size.width / 24f,
                scaleY = size.height / 24f,
                pivot = Offset.Zero,
            )
        }) {
            withTransform({
                rotate(degrees = 10f, pivot = Offset(14f, 11f))
            }) {
                drawRoundRect(
                    color = EstemshanColors.Gold,
                    topLeft = Offset(8f, 3f),
                    size = Size(12f, 17f),
                    cornerRadius = CornerRadius(2f, 2f),
                    style = stroke,
                )
            }
            drawRoundRect(
                color = EstemshanColors.Panel,
                topLeft = Offset(3f, 6f),
                size = Size(12f, 17f),
                cornerRadius = CornerRadius(2f, 2f),
            )
            drawRoundRect(
                color = EstemshanColors.GoldHi,
                topLeft = Offset(3f, 6f),
                size = Size(12f, 17f),
                cornerRadius = CornerRadius(2f, 2f),
                style = stroke,
            )
            drawPath(
                path = diamondPath,
                color = EstemshanColors.Gold,
            )
        }
    }
}

@Composable
private fun PadlockIcon(modifier: Modifier = Modifier) {
    // Exact SVG paths from Estimation_Lobby_AR.html (24x24 viewBox, strokeWidth = 1.8)
    val shacklePath = remember {
        PathParser().parsePathString(
            "M8 10.5V7.5a4 4 0 0 1 8 0v3",
        ).toPath()
    }
    Canvas(modifier = modifier) {
        val stroke = Stroke(
            width = 1.8f,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        withTransform({
            scale(
                scaleX = size.width / 24f,
                scaleY = size.height / 24f,
                pivot = Offset.Zero,
            )
        }) {
            drawRoundRect(
                color = LobbyPalette.LockedInk,
                topLeft = Offset(4.5f, 10.5f),
                size = Size(15f, 10f),
                cornerRadius = CornerRadius(2.5f, 2.5f),
                style = stroke,
            )
            drawPath(
                path = shacklePath,
                color = LobbyPalette.LockedInk,
                style = stroke,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Bottom Navigation (Shop, Profile, Settings — SVG Icons + Labels)
// ---------------------------------------------------------------------------

private enum class NavIconKind { BAG, PERSON, GEAR }

@Composable
private fun LobbyBottomNav(
    shopLabel: String,
    profileLabel: String,
    settingsLabel: String,
    language: UiLanguage,
    onShopClick: () -> Unit,
    onProfileClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.height(40.dp)) {
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(EstemshanColors.PanelLine),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(44.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BottomNavItem(
                icon = NavIconKind.BAG,
                label = shopLabel,
                language = language,
                onClick = onShopClick,
            )
            BottomNavItem(
                icon = NavIconKind.PERSON,
                label = profileLabel,
                language = language,
                onClick = onProfileClick,
            )
            BottomNavItem(
                icon = NavIconKind.GEAR,
                label = settingsLabel,
                language = language,
                onClick = onSettingsClick,
            )
        }
    }
}

@Composable
private fun BottomNavItem(
    icon: NavIconKind,
    label: String,
    language: UiLanguage,
    onClick: () -> Unit,
) {
    val isAr = language == UiLanguage.AR
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val tint = if (isPressed) EstemshanColors.Gold else EstemshanColors.InkFaint
    val shape = RoundedCornerShape(8.dp)

    Column(
        modifier = Modifier
            .clip(shape)
            .background(if (isPressed) LobbyPalette.NavPressedBg else Color.Transparent)
            .semantics { contentDescription = label }
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp, vertical = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        NavSvgIcon(
            kind = icon,
            color = tint,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            color = tint,
            maxLines = 1,
            style = TextStyle(
                fontFamily = if (isAr) BodyFamily else BodyFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Normal,
                lineHeight = 13.sp,
            ),
        )
    }
}

@Composable
private fun NavSvgIcon(
    kind: NavIconKind,
    color: Color,
    modifier: Modifier = Modifier,
) {
    // Exact SVG paths from Estimation_Lobby_AR.html (24x24 viewBox, strokeWidth = 1.6)
    val bagBody = remember {
        PathParser().parsePathString("M5 8h14l-1 12H6L5 8z").toPath()
    }
    val bagHandle = remember {
        PathParser().parsePathString("M9 8V6.5a3 3 0 0 1 6 0V8").toPath()
    }
    val personShoulders = remember {
        PathParser().parsePathString("M4 20c0-4 3.6-6.5 8-6.5s8 2.5 8 6.5").toPath()
    }
    val gearRays = remember {
        PathParser().parsePathString(
            "M12 2.8v2.4M12 18.8v2.4M2.8 12h2.4M18.8 12h2.4M5.5 5.5l1.7 1.7M16.8 16.8l1.7 1.7M5.5 18.5l1.7-1.7M16.8 7.2l1.7-1.7",
        ).toPath()
    }

    Canvas(modifier = modifier) {
        val stroke = Stroke(
            width = 1.6f,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        withTransform({
            scale(
                scaleX = size.width / 24f,
                scaleY = size.height / 24f,
                pivot = Offset.Zero,
            )
        }) {
            when (kind) {
                NavIconKind.BAG -> {
                    drawPath(path = bagBody, color = color, style = stroke)
                    drawPath(path = bagHandle, color = color, style = stroke)
                }

                NavIconKind.PERSON -> {
                    drawCircle(
                        color = color,
                        radius = 4f,
                        center = Offset(12f, 8f),
                        style = stroke,
                    )
                    drawPath(path = personShoulders, color = color, style = stroke)
                }

                NavIconKind.GEAR -> {
                    drawCircle(
                        color = color,
                        radius = 3f,
                        center = Offset(12f, 12f),
                        style = stroke,
                    )
                    drawPath(path = gearRays, color = color, style = stroke)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Numeric Typography Helper
// ---------------------------------------------------------------------------

/** Ensures all numeric digits inside Saira/Arabic copy use Spline Sans Mono. */
private fun annotateMonoDigits(text: String): AnnotatedString = buildAnnotatedString {
    append(text)
    text.forEachIndexed { index, ch ->
        if (ch in '0'..'9') {
            addStyle(
                style = SpanStyle(fontFamily = MonoFamily),
                start = index,
                end = index + 1,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Previews (932 x 430 Landscape: English LTR & Arabic RTL)
// ---------------------------------------------------------------------------

@Preview(
    name = "Main Lobby — English (LTR)",
    widthDp = 932,
    heightDp = 430,
    showBackground = true,
    backgroundColor = 0xFF0D0A07,
)
@Composable
private fun LobbyDesignScreenEnPreview() {
    MaterialTheme {
        LobbyDesignScreen(
            state = LobbyDesignUiState(language = UiLanguage.EN, cards = defaultCards(UiLanguage.EN, R.drawable.ranked_art, R.drawable.friends_art, R.drawable.ai_art)),
            onFriendsClick = {},
            onAiClick = {},
            onShopClick = {},
            onProfileClick = {},
            onSettingsClick = {},
        )
    }
}

@Preview(
    name = "Main Lobby — Arabic (RTL)",
    widthDp = 932,
    heightDp = 430,
    showBackground = true,
    backgroundColor = 0xFF0D0A07,
)
@Composable
private fun LobbyDesignScreenArPreview() {
    MaterialTheme {
        LobbyDesignScreen(
            state = LobbyDesignUiState(language = UiLanguage.AR, cards = defaultCards(UiLanguage.AR, R.drawable.ranked_art, R.drawable.friends_art, R.drawable.ai_art)),
            onFriendsClick = {},
            onAiClick = {},
            onShopClick = {},
            onProfileClick = {},
            onSettingsClick = {},
        )
    }
}