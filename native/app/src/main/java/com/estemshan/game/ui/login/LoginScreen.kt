package com.estemshan.game.ui.login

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
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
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
import kotlin.math.cos
import kotlin.math.sin

// ---------------------------------------------------------------------------
// Target: Compose BOM 2024.10.01 (Kotlin 1.9.25+).
//
// Fonts: shared theme families (DisplayFamily / BodyFamily / MonoFamily),
// backed by the real files in res/font.
//
// NOTE: EstemshanColors and font families are declared here so this file
// compiles standalone. The integrator should dedupe EstemshanColors and font
// families into the shared com.estemshan.game.ui.theme package alongside
// LobbyScreen.kt and SplashScreen.kt.
//
// VALIDATION NOTE (matches S02_Login_932x430.html JS):
// The reference HTML <form novalidate> performs no client-side regex or
// password-length blocking; submitting invokes onSignIn(email, password) or
// onCreateAccount(email, password), switching mode clears errorMessage, busy
// states disable all form controls and action buttons, and server/auth errors
// arrive via state.errorMessage.
// ---------------------------------------------------------------------------



// Exact S02_Login_932x430.html visual palette stops for 1:1 frame fidelity.
// Integrator may retain these screen-specific metallic stops or unify onto EstemshanColors.
private object LoginPalette {
    val Gold = Color(0xFFC9A24B)
    val GoldHi = Color(0xFFF4E2B0)
    val GoldLo = Color(0xFF8A6A24)
    val GoldLight = Color(0xFFF7E9BF)
    val Ink = Color(0xFFDCDAD4)
    val InkDim = Color(0xFFA09D94)
    val Panel = Color(0xFF15110B)
    val ButtonSurface = Color(0xFF14100A)
    val ButtonInk = Color(0xFF1A1308)
    val Line = Color(0xFFC9A24B).copy(alpha = 0.24f)
    val GoogleBorder = Color(0xFFDCDAD4).copy(alpha = 0.45f)
    val ErrorInk = Color(0xFFE58B7C)
    val ErrorBg = Color(0xFFA03424).copy(alpha = 0.16f)
    val ErrorBorder = Color(0xFFE58B7C).copy(alpha = 0.45f)

    // Google G mark brand colors
    val GoogleBlue = Color(0xFF4285F4)
    val GoogleGreen = Color(0xFF34A853)
    val GoogleYellow = Color(0xFFFBBC05)
    val GoogleRed = Color(0xFFEA4335)
}

// ---------------------------------------------------------------------------
// State & Localization Strings
// ---------------------------------------------------------------------------

enum class UiLanguage { EN, AR }

enum class LoginMode { SIGN_IN, CREATE }

enum class LoginBusy { NONE, SIGNING_IN, CREATING }

@Immutable
data class LoginUiState(
    val language: UiLanguage = UiLanguage.EN,
    val mode: LoginMode = LoginMode.SIGN_IN,
    val email: String = "",
    val password: String = "",
    val busy: LoginBusy = LoginBusy.NONE,
    val errorMessage: String? = null,
    val signedInLabel: String? = null,
    val googleEnabled: Boolean = true,
)

@Immutable
private data class LoginStrings(
    val emailLabel: String,
    val passwordLabel: String,
    val signIn: String,
    val createAccount: String,
    val newHereToggle: String,
    val alreadyHaveToggle: String,
    val playAnonymously: String,
    val signingIn: String,
    val creatingAccount: String,
    val signedInTitle: String,
    val signedInAsFormat: String,
    val enterButton: String,
    val errorFormat: String,
    val signInWithGoogle: String,
    val googleDisabledNotice: String,
)

private val EnLoginStrings = LoginStrings(
    emailLabel = "Email",
    passwordLabel = "Password",
    signIn = "Sign in",
    createAccount = "Create account",
    newHereToggle = "New here? Create an account",
    alreadyHaveToggle = "Already have an account? Sign in",
    playAnonymously = "Play anonymously",
    signingIn = "Signing in\u2026",
    creatingAccount = "Creating account\u2026",
    signedInTitle = "Signed in",
    signedInAsFormat = "Signed in as %1\$s",
    enterButton = "Enter",
    errorFormat = "Error: %1\$s",
    signInWithGoogle = "Sign in with Google",
    googleDisabledNotice =
        "Google sign-in is not configured yet. Ask the app owner to add the Web client ID and register this build's SHA-1 fingerprint.",
)

private val ArLoginStrings = LoginStrings(
    emailLabel = "الإيميل",
    passwordLabel = "الباسورد",
    signIn = "الدخول",
    createAccount = "اعمل حساب",
    newHereToggle = "جديد هنا؟ اعمل حساب",
    alreadyHaveToggle = "عندك حساب؟ ادخل",
    playAnonymously = "اللعب كضيف",
    signingIn = "جاري الدخول...",
    creatingAccount = "جاري إنشاء الحساب\u2026",
    signedInTitle = "تم الدخول بنجاح ✅",
    signedInAsFormat = "إنت داخل بحساب %1\$s",
    enterButton = "دخل بياناتك",
    errorFormat = "حصلت مشكلة في الدخول: \u2068%1\$s\u2069",
    signInWithGoogle = "الدخول بـ Google",
    googleDisabledNotice =
        "الدخول بـ Google مش متاح لسه. اطلب من صاحب التطبيق يضيف معرّف عميل الويب ويسجّل بصمة SHA-1 للنسخة دي.",
)

private fun stringsFor(language: UiLanguage): LoginStrings =
    when (language) {
        UiLanguage.EN -> EnLoginStrings
        UiLanguage.AR -> ArLoginStrings
    }

// ---------------------------------------------------------------------------
// Screen Entry Point (932 x 430 Landscape Stage)
// ---------------------------------------------------------------------------

@Composable
fun LoginScreen(
    state: LoginUiState,
    onStateChange: (LoginUiState) -> Unit,
    onSignIn: (email: String, password: String) -> Unit,
    onCreateAccount: (email: String, password: String) -> Unit,
    onGoogleClick: () -> Unit,
    onGuestClick: () -> Unit,
    onEnter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = stringsFor(state.language)
    val isArabic = state.language == UiLanguage.AR
    val layoutDirection = if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr
    val isBusy = state.busy != LoginBusy.NONE

    val submitPrimary: () -> Unit = {
        if (!isBusy) {
            when (state.mode) {
                LoginMode.SIGN_IN -> onSignIn(state.email, state.password)
                LoginMode.CREATE -> onCreateAccount(state.email, state.password)
            }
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

        Box(
            modifier = Modifier
                .requiredSize(width = 932.dp, height = 430.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin.Center
                }
                .drawBehind {
                    drawLoginBackdrop()
                },
        ) {
            // Fixed top-right LTR language toggle (matches .langpill top: 12px; right: 16px)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                LanguageSegmentedToggle(
                    selectedLanguage = state.language,
                    onLanguageSelected = { lang ->
                        if (state.language != lang) {
                            onStateChange(state.copy(language = lang))
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 12.dp, end = 16.dp),
                )
            }

            // Main horizontal stage: mirrors automatically in AR (RTL)
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 36.dp, top = 52.dp, end = 36.dp, bottom = 28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(36.dp),
                ) {
                    // Brand side stays LTR internally (spade + MADE + tagline)
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        BrandColumn(
                            modifier = Modifier.width(232.dp),
                        )
                    }

                    val signedInLabel = state.signedInLabel
                    if (signedInLabel != null) {
                        SignedInCard(
                            signedInLabel = signedInLabel,
                            strings = strings,
                            isArabic = isArabic,
                            onEnter = onEnter,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        AuthFormCard(
                            state = state,
                            strings = strings,
                            isArabic = isArabic,
                            isBusy = isBusy,
                            onEmailChange = { next ->
                                onStateChange(state.copy(email = next))
                            },
                            onPasswordChange = { next ->
                                onStateChange(state.copy(password = next))
                            },
                            onPrimarySubmit = submitPrimary,
                            onToggleMode = {
                                if (!isBusy) {
                                    val nextMode = if (state.mode == LoginMode.SIGN_IN) {
                                        LoginMode.CREATE
                                    } else {
                                        LoginMode.SIGN_IN
                                    }
                                    onStateChange(
                                        state.copy(
                                            mode = nextMode,
                                            errorMessage = null,
                                        ),
                                    )
                                }
                            },
                            onGoogleClick = {
                                if (!isBusy && state.googleEnabled) {
                                    onGoogleClick()
                                }
                            },
                            onGuestClick = {
                                if (!isBusy) {
                                    onGuestClick()
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Stage Backdrop
// ---------------------------------------------------------------------------

private fun DrawScope.drawLoginBackdrop() {
    drawRect(color = EstemshanColors.Background)

    // radial-gradient(90% 80% at 50% -10%, rgba(201,162,75,.10), transparent 60%)
    val centerX = size.width * 0.50f
    val centerY = -size.height * 0.10f
    val radiusX = (size.width * 0.90f).coerceAtLeast(1f)
    val radiusY = (size.height * 0.80f).coerceAtLeast(1f)

    withTransform({
        scale(
            scaleX = 1f,
            scaleY = radiusY / radiusX,
            pivot = Offset(centerX, centerY),
        )
    }) {
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to LoginPalette.Gold.copy(alpha = 0.10f),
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
// Segmented EN / AR Language Toggle
// ---------------------------------------------------------------------------

@Composable
private fun LanguageSegmentedToggle(
    selectedLanguage: UiLanguage,
    onLanguageSelected: (UiLanguage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .border(width = 1.dp, color = LoginPalette.Line, shape = shape)
            .selectableGroup(),
    ) {
        LanguageSegmentButton(
            label = "EN",
            selected = selectedLanguage == UiLanguage.EN,
            onClick = { onLanguageSelected(UiLanguage.EN) },
        )
        LanguageSegmentButton(
            label = "AR",
            selected = selectedLanguage == UiLanguage.AR,
            onClick = { onLanguageSelected(UiLanguage.AR) },
        )
    }
}

@Composable
private fun LanguageSegmentButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(width = 44.dp, height = 30.dp)
            .background(if (selected) LoginPalette.Gold else Color.Transparent)
            .selectable(
                selected = selected,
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
                color = if (selected) LoginPalette.ButtonInk else LoginPalette.InkDim,
            ),
        )
    }
}

// ---------------------------------------------------------------------------
// Brand Side: Animated Spade+Soundwave Mark, MADE Wordmark & Tagline
// ---------------------------------------------------------------------------

private const val SPADE_SVG_PATH =
    "M50,7 C50,7 18,37 18,59 C18,73 29,82 40,79 C45,78 48,74 49,69 " +
        "C49,69 47,87 37,93 L63,93 C53,87 51,69 51,69 C52,74 55,78 60,79 " +
        "C71,82 82,73 82,59 C82,37 50,7 50,7 Z"

private data class AnimatedWaveBar(
    val x: Float,
    val y: Float,
    val height: Float,
    val entranceDelayMs: Int,
    val pulseDelayMs: Int,
)

private val ANIMATED_WAVE_BARS = listOf(
    AnimatedWaveBar(x = 35.0f, y = 47.0f, height = 18.0f, entranceDelayMs = 1600, pulseDelayMs = 1600),
    AnimatedWaveBar(x = 40.0f, y = 42.0f, height = 28.0f, entranceDelayMs = 1680, pulseDelayMs = 1720),
    AnimatedWaveBar(x = 45.0f, y = 37.0f, height = 38.0f, entranceDelayMs = 1760, pulseDelayMs = 1500),
    AnimatedWaveBar(x = 49.5f, y = 33.0f, height = 46.0f, entranceDelayMs = 1840, pulseDelayMs = 1800),
    AnimatedWaveBar(x = 54.0f, y = 37.0f, height = 38.0f, entranceDelayMs = 1920, pulseDelayMs = 1620),
    AnimatedWaveBar(x = 59.0f, y = 42.0f, height = 28.0f, entranceDelayMs = 2000, pulseDelayMs = 1900),
    AnimatedWaveBar(x = 64.0f, y = 47.0f, height = 18.0f, entranceDelayMs = 2080, pulseDelayMs = 1550),
)

private val OutlineDrawEasing = CubicBezierEasing(0.65f, 0.02f, 0.30f, 1.0f)

@Composable
private fun BrandColumn(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AnimatedSpadeMark(modifier = Modifier.size(96.dp))

        Text(
            text = "MADE",
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(start = 9.6.dp), // optical centering for .20em tracking
            style = TextStyle(
                fontFamily = DisplayFamily,
                fontSize = 48.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.20.em,
                lineHeight = 48.sp,
                color = LoginPalette.GoldHi,
            ),
        )

        Text(
            text = "SMART BOTS · REAL VOICES",
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(start = 2.4.dp), // optical centering for .22em tracking
            style = TextStyle(
                fontFamily = BodyFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.22.em,
                lineHeight = 14.sp,
                color = LoginPalette.Gold,
            ),
        )
    }
}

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

    val infiniteTransition = rememberInfiniteTransition(label = "loginMarkLoop")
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
            label = "loginBarPulse$index",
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
        label = "loginShimmerCycle",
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
            0.00f to LoginPalette.GoldLight,
            0.45f to LoginPalette.Gold,
            1.00f to LoginPalette.GoldLo,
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
                        0.00f to LoginPalette.Gold.copy(alpha = 0.16f * fAlpha),
                        1.00f to LoginPalette.GoldLo.copy(alpha = 0.04f * fAlpha),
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
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Auth Form Card (Two-Column Split + Optional Error Banner)
// ---------------------------------------------------------------------------

@Composable
private fun AuthFormCard(
    state: LoginUiState,
    strings: LoginStrings,
    isArabic: Boolean,
    isBusy: Boolean,
    onEmailChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onPrimarySubmit: () -> Unit,
    onToggleMode: () -> Unit,
    onGoogleClick: () -> Unit,
    onGuestClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardShape = RoundedCornerShape(14.dp)
    val labelFont = if (isArabic) BodyFamily else BodyFamily

    Column(
        modifier = modifier
            .shadow(elevation = 16.dp, shape = cardShape, clip = false)
            .clip(cardShape)
            .background(LoginPalette.Panel)
            .border(width = 1.dp, color = LoginPalette.Line, shape = cardShape)
            .padding(horizontal = 22.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val errorMessage = state.errorMessage
        if (errorMessage != null) {
            ErrorBanner(
                formattedText = strings.errorFormat.replace("%1\$s", errorMessage),
                isArabic = isArabic,
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.Top,
        ) {
            // Main form column (Email + Password + Primary button + Mode toggle)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LoginInputField(
                    label = strings.emailLabel,
                    value = state.email,
                    onValueChange = onEmailChange,
                    enabled = !isBusy,
                    isPassword = false,
                    isArabic = isArabic,
                    imeAction = ImeAction.Next,
                    onDone = {},
                )

                LoginInputField(
                    label = strings.passwordLabel,
                    value = state.password,
                    onValueChange = onPasswordChange,
                    enabled = !isBusy,
                    isPassword = true,
                    isArabic = isArabic,
                    imeAction = ImeAction.Done,
                    onDone = onPrimarySubmit,
                )

                val primaryLabel = when {
                    state.busy == LoginBusy.SIGNING_IN -> strings.signingIn
                    state.busy == LoginBusy.CREATING -> strings.creatingAccount
                    state.mode == LoginMode.SIGN_IN -> strings.signIn
                    else -> strings.createAccount
                }
                PrimaryGoldButton(
                    text = primaryLabel,
                    enabled = !isBusy,
                    showSpinner = isBusy,
                    isArabic = isArabic,
                    onClick = onPrimarySubmit,
                )

                val toggleText = if (state.mode == LoginMode.SIGN_IN) {
                    strings.newHereToggle
                } else {
                    strings.alreadyHaveToggle
                }
                ModeToggleLinkButton(
                    text = toggleText,
                    enabled = !isBusy,
                    fontFamily = labelFont,
                    onClick = onToggleMode,
                )
            }

            // Inline-start divider separating main column and alternative providers
            Spacer(modifier = Modifier.width(26.dp))
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(LoginPalette.Line),
            )
            Spacer(modifier = Modifier.width(26.dp))

            // Alternative actions column (Google + optional disabled notice + Play anonymously)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                GoogleAuthButton(
                    text = strings.signInWithGoogle,
                    enabled = !isBusy && state.googleEnabled,
                    dashedBorder = !state.googleEnabled,
                    isArabic = isArabic,
                    onClick = onGoogleClick,
                )

                if (!state.googleEnabled) {
                    GoogleDisabledNotice(
                        text = strings.googleDisabledNotice,
                        isArabic = isArabic,
                    )
                }

                GhostAuthButton(
                    text = strings.playAnonymously,
                    enabled = !isBusy,
                    isArabic = isArabic,
                    onClick = onGuestClick,
                )
            }
        }
    }
}

@Composable
private fun ErrorBanner(
    formattedText: String,
    isArabic: Boolean,
) {
    val shape = RoundedCornerShape(9.dp)
    val fontFamily = if (isArabic) BodyFamily else BodyFamily
    val annotated = remember(formattedText) { styledWithMonoNumerals(formattedText) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 36.dp)
            .clip(shape)
            .background(LoginPalette.ErrorBg)
            .border(width = 1.dp, color = LoginPalette.ErrorBorder, shape = shape)
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .semantics {
                liveRegion = LiveRegionMode.Polite
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = annotated,
            style = TextStyle(
                fontFamily = fontFamily,
                fontSize = if (isArabic) 14.sp else 13.sp,
                lineHeight = if (isArabic) 21.sp else 19.5.sp,
                color = LoginPalette.ErrorInk,
            ),
        )
    }
}

@Composable
private fun LoginInputField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    isPassword: Boolean,
    isArabic: Boolean,
    imeAction: ImeAction,
    onDone: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val fieldShape = RoundedCornerShape(9.dp)
    val borderColor = if (isFocused && enabled) LoginPalette.Gold else LoginPalette.Line

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = label,
            style = TextStyle(
                fontFamily = if (isArabic) BodyFamily else BodyFamily,
                fontSize = if (isArabic) 13.5.sp else 12.sp,
                lineHeight = if (isArabic) 19.sp else 16.8.sp,
                letterSpacing = if (isArabic) 0.em else 0.04.em,
                color = LoginPalette.Gold,
            ),
        )

        // Input text is always LTR (.field input { direction: ltr })
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = true,
                interactionSource = interactionSource,
                visualTransformation = if (isPassword) {
                    PasswordVisualTransformation()
                } else {
                    VisualTransformation.None
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (isPassword) KeyboardType.Password else KeyboardType.Email,
                    imeAction = imeAction,
                ),
                keyboardActions = KeyboardActions(
                    onDone = { onDone() },
                ),
                textStyle = TextStyle(
                    fontFamily = BodyFamily,
                    fontSize = 14.sp,
                    color = LoginPalette.Ink.copy(alpha = if (enabled) 1f else 0.55f),
                ),
                cursorBrush = SolidColor(LoginPalette.GoldHi),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(fieldShape)
                    .background(EstemshanColors.Background)
                    .border(width = 1.dp, color = borderColor, shape = fieldShape)
                    .padding(horizontal = 12.dp)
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
        }
    }
}

@Composable
private fun PrimaryGoldButton(
    text: String,
    enabled: Boolean,
    showSpinner: Boolean,
    isArabic: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val gradient = remember {
        Brush.verticalGradient(
            0.0f to LoginPalette.GoldHi,
            1.0f to LoginPalette.Gold,
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .alpha(if (enabled) 1f else 0.50f)
            .clip(shape)
            .background(brush = gradient)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
        ) {
            if (showSpinner) {
                CircularProgressIndicator(
                    modifier = Modifier.size(15.dp),
                    color = LoginPalette.ButtonInk,
                    trackColor = LoginPalette.ButtonInk.copy(alpha = 0.30f),
                    strokeWidth = 2.dp,
                )
            }
            Text(
                text = text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    fontFamily = if (isArabic) BodyFamily else BodyFamily,
                    fontSize = if (isArabic) 16.sp else 15.sp,
                    fontWeight = if (isArabic) FontWeight.Bold else FontWeight.SemiBold,
                    color = LoginPalette.ButtonInk,
                ),
            )
        }
    }
}

@Composable
private fun ModeToggleLinkButton(
    text: String,
    enabled: Boolean,
    fontFamily: FontFamily,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .alpha(if (enabled) 1f else 0.50f)
            .clip(shape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                fontFamily = fontFamily,
                fontSize = 13.sp,
                color = if (isPressed && enabled) LoginPalette.Gold else LoginPalette.GoldHi,
            ),
        )
    }
}

@Composable
private fun GoogleAuthButton(
    text: String,
    enabled: Boolean,
    dashedBorder: Boolean,
    isArabic: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .alpha(if (enabled) 1f else 0.50f)
            .clip(shape)
            .background(LoginPalette.ButtonSurface)
            .then(
                if (dashedBorder) {
                    Modifier.drawBehind {
                        val strokePx = 1.dp.toPx()
                        val cornerPx = 10.dp.toPx()
                        val inset = strokePx * 0.5f
                        drawRoundRect(
                            color = LoginPalette.GoogleBorder,
                            topLeft = Offset(inset, inset),
                            size = Size(size.width - strokePx, size.height - strokePx),
                            cornerRadius = CornerRadius(cornerPx, cornerPx),
                            style = Stroke(
                                width = strokePx,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f),
                            ),
                        )
                    }
                } else {
                    Modifier.border(width = 1.dp, color = LoginPalette.GoogleBorder, shape = shape)
                },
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
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
        ) {
            GoogleGIcon(modifier = Modifier.size(18.dp))
            Text(
                text = text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    fontFamily = if (isArabic) BodyFamily else BodyFamily,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = LoginPalette.Ink,
                ),
            )
        }
    }
}

@Composable
private fun GoogleDisabledNotice(
    text: String,
    isArabic: Boolean,
) {
    val annotated = remember(text) { styledWithMonoNumerals(text) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(vertical = 2.dp),
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(LoginPalette.GoldLo),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = annotated,
            modifier = Modifier.weight(1f),
            style = TextStyle(
                fontFamily = if (isArabic) BodyFamily else BodyFamily,
                fontSize = if (isArabic) 12.5.sp else 11.5.sp,
                lineHeight = if (isArabic) 22.5.sp else 17.8.sp,
                color = LoginPalette.InkDim,
            ),
        )
    }
}

@Composable
private fun GhostAuthButton(
    text: String,
    enabled: Boolean,
    isArabic: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .alpha(if (enabled) 1f else 0.50f)
            .clip(shape)
            .border(width = 1.dp, color = LoginPalette.Line, shape = shape)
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
            text = text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                fontFamily = if (isArabic) BodyFamily else BodyFamily,
                fontSize = 13.5.sp,
                color = LoginPalette.InkDim,
            ),
        )
    }
}

// ---------------------------------------------------------------------------
// Signed-In Card
// ---------------------------------------------------------------------------

@Composable
private fun SignedInCard(
    signedInLabel: String,
    strings: LoginStrings,
    isArabic: Boolean,
    onEnter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardShape = RoundedCornerShape(14.dp)
    val subtitleText = remember(strings.signedInAsFormat, signedInLabel) {
        styledWithMonoNumerals(strings.signedInAsFormat.replace("%1\$s", signedInLabel))
    }

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 230.dp)
            .shadow(elevation = 16.dp, shape = cardShape, clip = false)
            .clip(cardShape)
            .background(LoginPalette.Panel)
            .border(width = 1.dp, color = LoginPalette.Line, shape = cardShape)
            .padding(horizontal = 22.dp, vertical = 28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        ) {
            Text(
                text = strings.signedInTitle,
                textAlign = TextAlign.Center,
                style = TextStyle(
                    fontFamily = if (isArabic) BodyFamily else DisplayFamily,
                    fontSize = if (isArabic) 26.sp else 30.sp,
                    fontWeight = if (isArabic) FontWeight.Bold else FontWeight.SemiBold,
                    lineHeight = if (isArabic) 31.2.sp else 36.sp,
                    color = LoginPalette.GoldHi,
                ),
            )

            Text(
                text = subtitleText,
                textAlign = TextAlign.Center,
                style = TextStyle(
                    fontFamily = if (isArabic) BodyFamily else BodyFamily,
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    color = LoginPalette.Ink,
                ),
            )

            PrimaryGoldButton(
                text = strings.enterButton,
                enabled = true,
                showSpinner = false,
                isArabic = isArabic,
                onClick = onEnter,
                modifier = Modifier.width(260.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Google G Vector Icon (Exact 18x18 Paths from S02_Login_932x430.html)
// ---------------------------------------------------------------------------

@Composable
private fun GoogleGIcon(modifier: Modifier = Modifier) {
    val bluePath = remember {
        PathParser().parsePathString(
            "M17.64 9.2c0-.64-.06-1.25-.16-1.84H9v3.48h4.84a4.14 4.14 0 0 1-1.8 2.71v2.26h2.9c1.7-1.56 2.7-3.87 2.7-6.6z",
        ).toPath()
    }
    val greenPath = remember {
        PathParser().parsePathString(
            "M9 18c2.43 0 4.47-.8 5.96-2.18l-2.9-2.26c-.8.54-1.84.86-3.06.86-2.35 0-4.34-1.59-5.05-3.72H.98v2.34A9 9 0 0 0 9 18z",
        ).toPath()
    }
    val yellowPath = remember {
        PathParser().parsePathString(
            "M3.95 10.7A5.4 5.4 0 0 1 3.66 9c0-.59.1-1.17.29-1.7V4.96H.98A9 9 0 0 0 0 9c0 1.45.35 2.83.98 4.04l2.97-2.34z",
        ).toPath()
    }
    val redPath = remember {
        PathParser().parsePathString(
            "M9 3.58c1.32 0 2.51.46 3.44 1.35l2.58-2.58C13.46.9 11.42 0 9 0A9 9 0 0 0 .98 4.96l2.97 2.34C4.66 5.17 6.65 3.58 9 3.58z",
        ).toPath()
    }

    Canvas(modifier = modifier) {
        withTransform({
            scale(
                scaleX = size.width / 18f,
                scaleY = size.height / 18f,
                pivot = Offset.Zero,
            )
        }) {
            drawPath(path = bluePath, color = LoginPalette.GoogleBlue)
            drawPath(path = greenPath, color = LoginPalette.GoogleGreen)
            drawPath(path = yellowPath, color = LoginPalette.GoogleYellow)
            drawPath(path = redPath, color = LoginPalette.GoogleRed)
        }
    }
}

// ---------------------------------------------------------------------------
// Numeric Typography Helper (Spline Sans Mono for Western Digits)
// ---------------------------------------------------------------------------

private fun styledWithMonoNumerals(text: String): AnnotatedString =
    buildAnnotatedString {
        append(text)
        var i = 0
        while (i < text.length) {
            if (text[i] in '0'..'9') {
                val start = i
                while (i < text.length && text[i] in '0'..'9') {
                    i++
                }
                addStyle(
                    style = SpanStyle(fontFamily = MonoFamily),
                    start = start,
                    end = i,
                )
            } else {
                i++
            }
        }
    }

// ---------------------------------------------------------------------------
// Previews (932 x 430 Landscape — Every Screen State)
// ---------------------------------------------------------------------------

@Composable
private fun PreviewLoginWrapper(initialState: LoginUiState) {
    var state by remember { mutableStateOf(initialState) }
    MaterialTheme {
        LoginScreen(
            state = state,
            onStateChange = { state = it },
            onSignIn = { _, _ -> },
            onCreateAccount = { _, _ -> },
            onGoogleClick = {},
            onGuestClick = {},
            onEnter = {},
        )
    }
}

@Preview(name = "EN Sign-in", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun LoginScreenEnSignInPreview() {
    PreviewLoginWrapper(
        LoginUiState(
            language = UiLanguage.EN,
            mode = LoginMode.SIGN_IN,
        ),
    )
}

@Preview(name = "EN Create Account", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun LoginScreenEnCreatePreview() {
    PreviewLoginWrapper(
        LoginUiState(
            language = UiLanguage.EN,
            mode = LoginMode.CREATE,
        ),
    )
}

@Preview(name = "EN Busy", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun LoginScreenEnBusyPreview() {
    PreviewLoginWrapper(
        LoginUiState(
            language = UiLanguage.EN,
            mode = LoginMode.SIGN_IN,
            email = "omar@made.gg",
            password = "password123",
            busy = LoginBusy.SIGNING_IN,
        ),
    )
}

@Preview(name = "EN Signed In", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun LoginScreenEnSignedInPreview() {
    PreviewLoginWrapper(
        LoginUiState(
            language = UiLanguage.EN,
            signedInLabel = "Omar",
        ),
    )
}

@Preview(name = "EN Error", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun LoginScreenEnErrorPreview() {
    PreviewLoginWrapper(
        LoginUiState(
            language = UiLanguage.EN,
            mode = LoginMode.SIGN_IN,
            errorMessage = "SAMPLE",
        ),
    )
}

@Preview(name = "EN Google Disabled", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun LoginScreenEnGoogleDisabledPreview() {
    PreviewLoginWrapper(
        LoginUiState(
            language = UiLanguage.EN,
            mode = LoginMode.SIGN_IN,
            googleEnabled = false,
        ),
    )
}

@Preview(name = "AR Sign-in", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun LoginScreenArSignInPreview() {
    PreviewLoginWrapper(
        LoginUiState(
            language = UiLanguage.AR,
            mode = LoginMode.SIGN_IN,
        ),
    )
}

@Preview(name = "AR Create Account", widthDp = 932, heightDp = 430, showBackground = true, backgroundColor = 0xFF0D0A07)
@Composable
private fun LoginScreenArCreatePreview() {
    PreviewLoginWrapper(
        LoginUiState(
            language = UiLanguage.AR,
            mode = LoginMode.CREATE,
        ),
    )
}
