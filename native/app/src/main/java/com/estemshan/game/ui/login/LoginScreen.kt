package com.estemshan.game.ui.login

import com.estemshan.game.ui.theme.BodyFamily
import com.estemshan.game.ui.theme.DisplayFamily
import com.estemshan.game.ui.theme.EstemshanColors
import com.estemshan.game.ui.theme.MonoFamily

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------------------
// REQUIRES Compose BOM 2024.06.00 pinned by the integrator in build.gradle.kts
// — with an older BOM the text heights grow (font padding) and the Error
// state can clip.
// Theme Tokens & Font Declarations (minimum required for standalone file)
// ---------------------------------------------------------------------------


/* Fonts: shared theme families (DisplayFamily / BodyFamily / MonoFamily),\n * backed by the real files in res/font. */

// ---------------------------------------------------------------------------
// State & Local Validation
// ---------------------------------------------------------------------------

enum class LoginTab {
    CREATE_ACCOUNT,
    SIGN_IN,
}

@Immutable
data class LoginUiState(
    val displayName: String = "",
    val displayNameError: String? = null,
    val selectedTab: LoginTab = LoginTab.CREATE_ACCOUNT,
    val createEmail: String = "",
    val createEmailError: String? = null,
    val createPassword: String = "",
    val createPasswordError: String? = null,
    val signInEmail: String = "",
    val signInEmailError: String? = null,
    val signInPassword: String = "",
    val signInPasswordError: String? = null,
)

data class ValidCreatePayload(
    val displayName: String,
    val email: String,
    val password: String,
)

data class ValidSignInPayload(
    val displayName: String,
    val email: String,
    val password: String,
)

object LoginValidation {
    const val MAX_DISPLAY_NAME_LENGTH = 18
    private val EMAIL_REGEX = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

    fun isValidEmail(value: String): Boolean = EMAIL_REGEX.matches(value)

    fun validateDisplayName(state: LoginUiState): Pair<LoginUiState, String?> {
        val trimmed = state.displayName.trim()
        return if (trimmed.isEmpty()) {
            state.copy(displayNameError = "Enter a display name.") to null
        } else {
            state.copy(displayNameError = null) to trimmed
        }
    }

    fun validateCreateAccount(state: LoginUiState): Pair<LoginUiState, ValidCreatePayload?> {
        val (afterName, validName) = validateDisplayName(state)
        if (validName == null) return afterName to null

        val trimmedEmail = afterName.createEmail.trim()
        val emailErr = if (!isValidEmail(trimmedEmail)) "Enter a valid email." else null
        val passErr = if (afterName.createPassword.length < 8) "At least 8 characters." else null

        val updated = afterName.copy(
            createEmailError = emailErr,
            createPasswordError = passErr,
        )
        return if (emailErr == null && passErr == null) {
            updated to ValidCreatePayload(
                displayName = validName,
                email = trimmedEmail,
                password = afterName.createPassword,
            )
        } else {
            updated to null
        }
    }

    fun validateSignIn(state: LoginUiState): Pair<LoginUiState, ValidSignInPayload?> {
        val (afterName, validName) = validateDisplayName(state)
        if (validName == null) return afterName to null

        val trimmedEmail = afterName.signInEmail.trim()
        val emailErr = if (!isValidEmail(trimmedEmail)) "Enter a valid email." else null
        val passErr = if (afterName.signInPassword.isEmpty()) "Enter your password." else null

        val updated = afterName.copy(
            signInEmailError = emailErr,
            signInPasswordError = passErr,
        )
        return if (emailErr == null && passErr == null) {
            updated to ValidSignInPayload(
                displayName = validName,
                email = trimmedEmail,
                password = afterName.signInPassword,
            )
        } else {
            updated to null
        }
    }
}

// ---------------------------------------------------------------------------
// Screen Composable (Stateless)
// ---------------------------------------------------------------------------

@Composable
fun LoginScreen(
    state: LoginUiState,
    onStateChange: (LoginUiState) -> Unit,
    onCreateAccount: (displayName: String, email: String, password: String) -> Unit,
    onSignIn: (displayName: String, email: String, password: String) -> Unit,
    onGoogleClick: (displayName: String) -> Unit,
    onGuestClick: (displayName: String) -> Unit,
    onForgotPassword: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(EstemshanColors.Background),
        contentAlignment = Alignment.Center,
    ) {
        val scale = minOf(maxWidth / 932.dp, maxHeight / 430.dp).coerceAtLeast(0f)

        Box(
            modifier = Modifier
                .requiredSize(width = 932.dp, height = 430.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin.Center
                }
                .drawBehind {
                    // Linear vertical backdrop: #181209 -> #0D0A07 at 70%
                    drawRect(
                        brush = Brush.verticalGradient(
                            0.0f to EstemshanColors.BackgroundTop,
                            0.70f to EstemshanColors.Background,
                            1.0f to EstemshanColors.Background,
                        ),
                    )
                    // Soft radial gold glow centered at (50%, -10%), CSS 120% x 90% diameter -> 0.60f x 0.45f radii
                    val centerX = size.width * 0.5f
                    val centerY = -size.height * 0.10f
                    val radiusX = size.width * 0.60f
                    val radiusY = size.height * 0.45f
                    withTransform({
                        scale(
                            scaleX = 1f,
                            scaleY = radiusY / radiusX.coerceAtLeast(1f),
                            pivot = Offset(centerX, centerY),
                        )
                    }) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                0.0f to EstemshanColors.Gold.copy(alpha = 0.096f),
                                0.55f to Color.Transparent,
                                1.0f to Color.Transparent,
                                center = Offset(centerX, centerY),
                                radius = radiusX.coerceAtLeast(1f),
                            ),
                            radius = radiusX.coerceAtLeast(1f),
                            center = Offset(centerX, centerY),
                        )
                    }
                }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                LoginMasthead()

                LoginCard(
                    state = state,
                    onStateChange = onStateChange,
                    onCreateAccount = onCreateAccount,
                    onSignIn = onSignIn,
                    onGoogleClick = onGoogleClick,
                    onGuestClick = onGuestClick,
                    onForgotPassword = onForgotPassword,
                )
            }
        }
    }
}

@Composable
private fun LoginMasthead() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(
            text = "♛",
            color = EstemshanColors.Gold.copy(alpha = 0.90f),
            style = TextStyle(
                fontFamily = BodyFamily,
                fontSize = 14.sp,
                lineHeight = 14.sp,
            ),
        )
        Text(
            text = "ESTIMATION",
            color = EstemshanColors.Ink,
            style = TextStyle(
                fontFamily = DisplayFamily,
                fontSize = 18.sp,
                fontWeight = FontWeight.Normal,
                letterSpacing = 0.08.em,
                lineHeight = 21.6.sp,
                shadow = Shadow(
                    color = EstemshanColors.Gold.copy(alpha = 0.21f),
                    offset = Offset(0f, 2f),
                    blurRadius = 18f,
                ),
            ),
        )
        Text(
            text = "Bid boldly. Play sharp.",
            color = EstemshanColors.InkDim,
            style = TextStyle(
                fontFamily = MonoFamily,
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.03.em,
                lineHeight = 10.8.sp,
            ),
        )
    }
}

@Composable
private fun LoginCard(
    state: LoginUiState,
    onStateChange: (LoginUiState) -> Unit,
    onCreateAccount: (displayName: String, email: String, password: String) -> Unit,
    onSignIn: (displayName: String, email: String, password: String) -> Unit,
    onGoogleClick: (displayName: String) -> Unit,
    onGuestClick: (displayName: String) -> Unit,
    onForgotPassword: () -> Unit,
) {
    val cardShape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .width(336.dp)
            .shadow(
                elevation = 16.dp,
                shape = cardShape,
                ambientColor = Color.Black.copy(alpha = 0.50f),
                spotColor = Color.Black.copy(alpha = 0.50f),
            )
            .clip(cardShape)
            .background(EstemshanColors.Panel)
            .border(1.dp, EstemshanColors.PanelLine, cardShape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        val submitCreateAccount: () -> Unit = {
            val (validatedState, payload) = LoginValidation.validateCreateAccount(state)
            onStateChange(validatedState)
            if (payload != null) {
                onCreateAccount(payload.displayName, payload.email, payload.password)
            }
        }
        val submitSignIn: () -> Unit = {
            val (validatedState, payload) = LoginValidation.validateSignIn(state)
            onStateChange(validatedState)
            if (payload != null) {
                onSignIn(payload.displayName, payload.email, payload.password)
            }
        }

        // 2a) Display Name field
        LoginInputField(
            label = "DISPLAY NAME",
            value = state.displayName,
            onValueChange = { next ->
                val clipped = if (next.length <= LoginValidation.MAX_DISPLAY_NAME_LENGTH) {
                    next
                } else {
                    next.take(LoginValidation.MAX_DISPLAY_NAME_LENGTH)
                }
                onStateChange(state.copy(displayName = clipped))
            },
            placeholder = "e.g. Khaled_X",
            errorMessage = state.displayNameError,
            keyboardType = KeyboardType.Text,
            imeAction = ImeAction.Next,
        )

        // 2b) Tabs row
        AuthTabRow(
            selectedTab = state.selectedTab,
            onTabSelected = { tab ->
                onStateChange(state.copy(selectedTab = tab))
            },
        )

        // 2c / 2d) Active Form (preserves typed values across tab switches)
        when (state.selectedTab) {
            LoginTab.CREATE_ACCOUNT -> {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    LoginInputField(
                        label = "EMAIL",
                        value = state.createEmail,
                        onValueChange = { next ->
                            onStateChange(state.copy(createEmail = next))
                        },
                        placeholder = "you@example.com",
                        errorMessage = state.createEmailError,
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next,
                    )
                    LoginInputField(
                        label = "PASSWORD",
                        value = state.createPassword,
                        onValueChange = { next ->
                            onStateChange(state.copy(createPassword = next))
                        },
                        placeholder = "At least 8 characters",
                        errorMessage = state.createPasswordError,
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                        keyboardActions = KeyboardActions(onDone = { submitCreateAccount() }),
                        isPassword = true,
                    )
                    PrimaryGoldButton(
                        text = "Create Account",
                        onClick = submitCreateAccount,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
            }

            LoginTab.SIGN_IN -> {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    LoginInputField(
                        label = "EMAIL",
                        value = state.signInEmail,
                        onValueChange = { next ->
                            onStateChange(state.copy(signInEmail = next))
                        },
                        placeholder = "you@example.com",
                        errorMessage = state.signInEmailError,
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next,
                    )
                    LoginInputField(
                        label = "PASSWORD",
                        value = state.signInPassword,
                        onValueChange = { next ->
                            onStateChange(state.copy(signInPassword = next))
                        },
                        placeholder = "Your password",
                        errorMessage = state.signInPasswordError,
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                        keyboardActions = KeyboardActions(onDone = { submitSignIn() }),
                        isPassword = true,
                    )
                    Box(modifier = Modifier.fillMaxWidth()) {
                        val forgotInteractionSource = remember { MutableInteractionSource() }
                        val isForgotPressed by forgotInteractionSource.collectIsPressedAsState()
                        Text(
                            text = "Forgot password?",
                            color = if (isForgotPressed) EstemshanColors.Gold else EstemshanColors.InkDim,
                            style = TextStyle(
                                fontFamily = BodyFamily,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Normal,
                                lineHeight = 12.sp,
                            ),
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .clickable(
                                    interactionSource = forgotInteractionSource,
                                    indication = null,
                                    role = Role.Button,
                                    onClick = onForgotPassword,
                                ),
                        )
                    }
                    PrimaryGoldButton(
                        text = "Sign In",
                        onClick = submitSignIn,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
            }
        }

        // 2e) Divider
        OrDivider()

        // 2f) Google Button
        GoogleSignInButton(
            onClick = {
                val (validatedState, validName) = LoginValidation.validateDisplayName(state)
                onStateChange(validatedState)
                if (validName != null) {
                    onGoogleClick(validName)
                }
            },
        )

        // 2g) Continue as Guest link
        GuestContinueLink(
            onClick = {
                val (validatedState, validName) = LoginValidation.validateDisplayName(state)
                onStateChange(validatedState)
                if (validName != null) {
                    onGuestClick(validName)
                }
            },
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

@Composable
private fun LoginInputField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    errorMessage: String?,
    keyboardType: KeyboardType,
    imeAction: ImeAction,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    isPassword: Boolean = false,
) {
    var isFocused by remember { mutableStateOf(false) }
    val hasError = errorMessage != null
    val inputShape = RoundedCornerShape(10.dp)

    val borderColor = when {
        hasError -> EstemshanColors.ErrorBorder
        isFocused -> EstemshanColors.Gold
        else -> EstemshanColors.PanelLine
    }
    val glowColor = when {
        hasError -> EstemshanColors.ErrorBorder.copy(alpha = 0.14f)
        isFocused -> EstemshanColors.Gold.copy(alpha = 0.20f)
        else -> Color.Transparent
    }

    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = label,
            color = EstemshanColors.InkFaint,
            style = TextStyle(
                fontFamily = MonoFamily,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.10.em,
                lineHeight = 10.sp,
            ),
        )

        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(
                fontFamily = MonoFamily,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.04.em,
                color = EstemshanColors.Ink,
                lineHeight = 16.sp,
            ),
            cursorBrush = SolidColor(EstemshanColors.Gold),
            visualTransformation = if (isPassword) {
                PasswordVisualTransformation()
            } else {
                VisualTransformation.None
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = keyboardType,
                imeAction = imeAction,
            ),
            keyboardActions = keyboardActions,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = label }
                .onFocusChanged { isFocused = it.isFocused }
                .drawBehind {
                    if (glowColor != Color.Transparent) {
                        val spread = 3.dp.toPx()
                        val cornerPx = 12.dp.toPx()
                        drawRoundRect(
                            color = glowColor,
                            topLeft = Offset(-spread, -spread),
                            size = Size(size.width + spread * 2f, size.height + spread * 2f),
                            cornerRadius = CornerRadius(cornerPx, cornerPx),
                        )
                    }
                }
                .clip(inputShape)
                .background(EstemshanColors.Pill)
                .border(1.dp, borderColor, inputShape)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            text = annotateMonoDigits(placeholder),
                            color = EstemshanColors.InkFaint,
                            style = TextStyle(
                                fontFamily = MonoFamily,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                letterSpacing = 0.02.em,
                                lineHeight = 16.sp,
                            ),
                        )
                    }
                    innerTextField()
                }
            },
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (errorMessage != null) {
                Text(
                    text = annotateMonoDigits(errorMessage),
                    color = EstemshanColors.ErrorHint,
                    style = TextStyle(
                        fontFamily = BodyFamily,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Normal,
                        lineHeight = 11.sp,
                    ),
                )
            }
        }
    }
}

@Composable
private fun AuthTabRow(
    selectedTab: LoginTab,
    onTabSelected: (LoginTab) -> Unit,
) {
    val outerShape = RoundedCornerShape(9.dp)
    val tabShape = RoundedCornerShape(7.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(outerShape)
            .background(EstemshanColors.Pill)
            .padding(3.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        TabItem(
            title = "Create Account",
            selected = selectedTab == LoginTab.CREATE_ACCOUNT,
            shape = tabShape,
            onClick = { onTabSelected(LoginTab.CREATE_ACCOUNT) },
            modifier = Modifier.weight(1f),
        )
        TabItem(
            title = "Sign In",
            selected = selectedTab == LoginTab.SIGN_IN,
            shape = tabShape,
            onClick = { onTabSelected(LoginTab.SIGN_IN) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun TabItem(
    title: String,
    selected: Boolean,
    shape: RoundedCornerShape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (selected) EstemshanColors.PanelHi else Color.Transparent)
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title,
            color = if (selected) EstemshanColors.Gold else EstemshanColors.InkDim,
            textAlign = TextAlign.Center,
            style = TextStyle(
                fontFamily = BodyFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 13.sp,
            ),
        )
    }
}

@Composable
private fun PrimaryGoldButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .drawBehind {
                // CSS linear-gradient(160deg, GoldHi, Gold): 20deg clockwise from top-to-bottom
                val dx = size.height * 0.364f // tan(20 deg)
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(EstemshanColors.GoldHi, EstemshanColors.Gold),
                        start = Offset((size.width - dx) * 0.5f, 0f),
                        end = Offset((size.width + dx) * 0.5f, size.height),
                    ),
                )
            }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = EstemshanColors.GoldButtonText,
            style = TextStyle(
                fontFamily = BodyFamily,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.03.em,
                lineHeight = 15.sp,
            ),
        )
    }
}

@Composable
private fun OrDivider() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Spacer(
            modifier = Modifier
                .weight(1f)
                .height(1.dp)
                .background(EstemshanColors.PanelLine),
        )
        Text(
            text = "OR",
            color = EstemshanColors.InkFaint,
            style = TextStyle(
                fontFamily = MonoFamily,
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.06.em,
                lineHeight = 9.sp,
            ),
        )
        Spacer(
            modifier = Modifier
                .weight(1f)
                .height(1.dp)
                .background(EstemshanColors.PanelLine),
        )
    }
}

@Composable
private fun GoogleSignInButton(
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(9.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(EstemshanColors.Pill)
            .border(1.dp, EstemshanColors.PanelLine, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 6.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        GoogleGMark(modifier = Modifier.size(13.dp))
        Text(
            text = "Continue with Google",
            color = EstemshanColors.Ink,
            style = TextStyle(
                fontFamily = BodyFamily,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 14.sp,
            ),
        )
    }
}

@Composable
private fun GoogleGMark(modifier: Modifier = Modifier) {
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
            drawPath(path = bluePath, color = EstemshanColors.GoogleBlue)
            drawPath(path = greenPath, color = EstemshanColors.GoogleGreen)
            drawPath(path = yellowPath, color = EstemshanColors.GoogleYellow)
            drawPath(path = redPath, color = EstemshanColors.GoogleRed)
        }
    }
}

@Composable
private fun GuestContinueLink(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val guestInteractionSource = remember { MutableInteractionSource() }
    val isGuestPressed by guestInteractionSource.collectIsPressedAsState()
    val label = buildAnnotatedString {
        append("Continue as Guest ")
        pushStyle(SpanStyle(color = EstemshanColors.Gold))
        append("→")
        pop()
    }
    Text(
        text = label,
        color = if (isGuestPressed) EstemshanColors.Gold else EstemshanColors.InkFaint,
        style = TextStyle(
            fontFamily = MonoFamily,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 12.sp,
        ),
        modifier = modifier
            .clickable(
                interactionSource = guestInteractionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(vertical = 1.dp),
    )
}

/** Ensures all numeric digits inside Saira copy still use Spline Sans Mono. */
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
// Previews (932 x 430 Landscape)
// ---------------------------------------------------------------------------

@Preview(
    name = "Create Account Tab",
    widthDp = 932,
    heightDp = 430,
    showBackground = true,
    backgroundColor = 0xFF0D0A07,
)
@Composable
private fun LoginScreenCreateAccountPreview() {
    var state by remember {
        mutableStateOf(LoginUiState(selectedTab = LoginTab.CREATE_ACCOUNT))
    }
    LoginScreen(
        state = state,
        onStateChange = { state = it },
        onCreateAccount = { _, _, _ -> },
        onSignIn = { _, _, _ -> },
        onGoogleClick = {},
        onGuestClick = {},
        onForgotPassword = {},
    )
}

@Preview(
    name = "Sign In Tab",
    widthDp = 932,
    heightDp = 430,
    showBackground = true,
    backgroundColor = 0xFF0D0A07,
)
@Composable
private fun LoginScreenSignInPreview() {
    var state by remember {
        mutableStateOf(LoginUiState(selectedTab = LoginTab.SIGN_IN))
    }
    LoginScreen(
        state = state,
        onStateChange = { state = it },
        onCreateAccount = { _, _, _ -> },
        onSignIn = { _, _, _ -> },
        onGoogleClick = {},
        onGuestClick = {},
        onForgotPassword = {},
    )
}

@Preview(
    name = "Error State",
    widthDp = 932,
    heightDp = 430,
    showBackground = true,
    backgroundColor = 0xFF0D0A07,
)
@Composable
private fun LoginScreenErrorPreview() {
    var state by remember {
        mutableStateOf(
            LoginUiState(
                displayName = "",
                displayNameError = "Enter a display name.",
                selectedTab = LoginTab.SIGN_IN,
                signInEmail = "bad-email",
                signInEmailError = "Enter a valid email.",
                signInPassword = "",
                signInPasswordError = "Enter your password.",
            ),
        )
    }
    LoginScreen(
        state = state,
        onStateChange = { state = it },
        onCreateAccount = { _, _, _ -> },
        onSignIn = { _, _, _ -> },
        onGoogleClick = {},
        onGuestClick = {},
        onForgotPassword = {},
    )
}
