package com.unera.social.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import com.unera.social.ui.components.FeatheredIcons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import android.net.Uri
import android.util.Patterns
import coil.compose.AsyncImage
import com.unera.social.data.PasswordResetResponse
import com.unera.social.data.ResetTokenValidationResponse
import com.unera.social.data.UserApiService
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily
import kotlinx.coroutines.launch
import java.util.Calendar

private val APP_NAME = "Feathered"
private val APP_LOGO = "https://media.featheredsocial.site/file_00000000fcd8820ebece7f0c251fccf1.png"

private val AuthBgDark: Color @Composable get() = AppColors.bgScreen
private val AuthCardDark: Color @Composable get() = if (AppColors.isLight) AppColors.bgCard else Color(0xFF1E293B)
private val AuthBorderDark: Color @Composable get() = if (AppColors.isLight) AppColors.borderStrong else Color(0xFF1E293B)
private val AuthTextPrimary: Color @Composable get() = AppColors.textPrimary
private val AuthTextSecondary: Color @Composable get() = AppColors.textSecondary
private val AuthBluePrimary = Color(0xFF1877F2)
private val AuthBlueHover = Color(0xFF166FE5)
private val AuthGreenSignup = Color(0xFF42B72A)
private val AuthGreenSubmit = Color(0xFF00A400)

data class CountryItem(val code: String, val name: String, val flag: String)

private val COUNTRIES_LIST = listOf(
    CountryItem("TZ", "Tanzania", "🇹🇿"),
    CountryItem("KE", "Kenya", "🇰🇪"),
    CountryItem("UG", "Uganda", "🇺🇬"),
    CountryItem("RW", "Rwanda", "🇷🇼"),
    CountryItem("BI", "Burundi", "🇧🇮"),
    CountryItem("CD", "DR Congo", "🇨🇩"),
    CountryItem("ZA", "South Africa", "🇿🇦"),
    CountryItem("NG", "Nigeria", "🇳🇬"),
    CountryItem("GH", "Ghana", "🇬🇭"),
    CountryItem("US", "United States", "🇺🇸"),
    CountryItem("GB", "United Kingdom", "🇬🇧"),
    CountryItem("CA", "Canada", "🇨🇦"),
    CountryItem("DE", "Germany", "🇩🇪"),
    CountryItem("FR", "France", "🇫🇷"),
    CountryItem("IN", "India", "🇮🇳"),
    CountryItem("AE", "United Arab Emirates", "🇦🇪")
)

/**
 * BrandHeader - Reusable brand logo and gradient title matching web Auth.tsx
 */
@Composable
fun BrandHeader(
    size: Int = 44,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = APP_LOGO,
            contentDescription = APP_NAME,
            modifier = Modifier
                .size(size.dp)
                .clip(CircleShape),
            contentScale = ContentScale.Fit
        )

        Spacer(modifier = Modifier.width(10.dp))

        Text(
            text = APP_NAME,
            fontSize = size.sp,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.Bold,
            style = LocalTextStyle.current.copy(
                fontFamily = InterFontFamily,
                brush = Brush.horizontalGradient(
                    listOf(Color(0xFF1877F2), Color(0xFF1D8AF2))
                )
            ),
            letterSpacing = (-0.5).sp
        )
    }
}

/**
 * AuthScreen - Top level wrapper coordinating Login, Register, ForgotPassword, and ResetPassword views
 */
@Composable
fun AuthScreen(
    initialMode: String = "login",
    onClose: () -> Unit,
    onLogin: suspend (email: String, pass: String) -> Pair<Boolean, String?>,
    onSignup: suspend (
        username: String,
        email: String,
        pass: String,
        nationality: String,
        location: String,
        birthDate: String,
        gender: String
    ) -> Pair<Boolean, String?>,
    onRequestPasswordReset: suspend (email: String) -> PasswordResetResponse = {
        UserApiService.requestPasswordReset(it)
    },
    onValidateResetToken: suspend (token: String) -> ResetTokenValidationResponse = {
        UserApiService.validatePasswordResetToken(it)
    },
    onSubmitPasswordReset: suspend (token: String, password: String, confirmPassword: String) -> PasswordResetResponse = { token, password, confirm ->
        UserApiService.submitPasswordReset(token, password, confirm)
    },
    onContinueAsGuest: () -> Unit,
    modifier: Modifier = Modifier
) {
    var mode by remember { mutableStateOf(initialMode) } // "login", "register", "forgot", "reset"
    var loginSuccessNotice by remember { mutableStateOf<String?>(null) }

    val rootBg = if (mode == "register") AppColors.bgSurface else AuthBgDark

    BackHandler(enabled = mode == "login") {
        onContinueAsGuest()
    }
    BackHandler(enabled = mode == "forgot") {
        mode = "login"
    }
    BackHandler(enabled = mode == "reset") {
        mode = "forgot"
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = rootBg
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .testTag("auth_screen")
        ) {
            when (mode) {
                "login" -> {
                    LoginView(
                        successNotice = loginSuccessNotice,
                        onClearSuccessNotice = { loginSuccessNotice = null },
                        onNavigateToRegister = {
                            loginSuccessNotice = null
                            mode = "register"
                        },
                        onNavigateToForgotPassword = {
                            loginSuccessNotice = null
                            mode = "forgot"
                        },
                        onClose = onContinueAsGuest,
                        onLoginSubmit = onLogin
                    )
                }
                "register" -> {
                    RegisterView(
                        onBackToLogin = { mode = "login" },
                        onRegisterSubmit = onSignup
                    )
                }
                "forgot" -> {
                    ForgotPasswordView(
                        onBackToLogin = { mode = "login" },
                        onOpenResetWithToken = { mode = "reset" },
                        onRequestReset = onRequestPasswordReset
                    )
                }
                "reset" -> {
                    ResetPasswordView(
                        onBackToForgot = { mode = "forgot" },
                        onBackToLogin = { mode = "login" },
                        onValidateToken = onValidateResetToken,
                        onSubmitNewPassword = onSubmitPasswordReset,
                        onResetSuccess = { successMsg ->
                            loginSuccessNotice = successMsg
                            mode = "login"
                        }
                    )
                }
            }
        }
    }
}

/**
 * LoginView - Matches web Login in Auth.tsx
 */
@Composable
fun LoginView(
    successNotice: String? = null,
    onClearSuccessNotice: () -> Unit = {},
    onNavigateToRegister: () -> Unit,
    onNavigateToForgotPassword: () -> Unit,
    onClose: () -> Unit,
    onLoginSubmit: suspend (email: String, pass: String) -> Pair<Boolean, String?>
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var selectedLanguage by remember { mutableStateOf("en") }

    val coroutineScope = rememberCoroutineScope()

    Box(modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
        ) {
            val viewportHeight = maxHeight
            val bottomFooterGap = (viewportHeight * 0.08f).coerceIn(28.dp, 64.dp)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = viewportHeight),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom
                ) {
                    Spacer(modifier = Modifier.height(76.dp))

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Brand Header
                        BrandHeader(size = 44)
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Connect with friends and the world around you on Feathered.",
                            fontSize = 16.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal,
                            color = AuthTextSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.widthIn(max = 380.dp)
                        )

                        Spacer(modifier = Modifier.height(28.dp))

                // Form Container: max-w-[400px]
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 400.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (!successNotice.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF10B981).copy(alpha = if (AppColors.isLight) 0.12f else 0.22f))
                                .border(1.dp, Color(0xFF10B981).copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                .padding(12.dp)
                                .testTag("login_reset_success_banner"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = successNotice,
                                color = if (AppColors.isLight) Color(0xFF065F46) else Color(0xFFA7F3D0),
                                fontSize = 13.5.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium,
                                lineHeight = 18.sp
                            )
                        }
                    }

                    if (error.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(AppColors.dangerBg)
                                .border(1.dp, AppColors.dangerText, RoundedCornerShape(8.dp))
                                .padding(12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(text = error, color = AppColors.dangerText, fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal, textAlign = TextAlign.Center)
                        }
                    }

                    // Email Input
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it.replace(" ", "").lowercase() },
                        textStyle = LocalTextStyle.current.copy(fontFamily = InterFontFamily, fontWeight = FontWeight.Normal),
                        placeholder = { Text("Email address", color = AuthTextSecondary, fontSize = 16.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal) },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = AuthCardDark,
                            unfocusedContainerColor = AuthCardDark,
                            focusedTextColor = AuthTextPrimary,
                            unfocusedTextColor = AuthTextPrimary,
                            focusedBorderColor = AuthBluePrimary,
                            unfocusedBorderColor = AuthBorderDark
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("login_email_input")
                    )

                    // Password Input
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        textStyle = LocalTextStyle.current.copy(fontFamily = InterFontFamily, fontWeight = FontWeight.Normal),
                        placeholder = { Text("Password", color = AuthTextSecondary, fontSize = 16.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal) },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = null,
                                    tint = AuthTextSecondary
                                )
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = AuthCardDark,
                            unfocusedContainerColor = AuthCardDark,
                            focusedTextColor = AuthTextPrimary,
                            unfocusedTextColor = AuthTextPrimary,
                            focusedBorderColor = AuthBluePrimary,
                            unfocusedBorderColor = AuthBorderDark
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("login_password_input")
                    )

                    // Login Button: bg-[#1877F2] font-bold text-[18px] py-3 rounded-md
                    Button(
                        onClick = {
                            error = ""
                            onClearSuccessNotice()
                            val cleanEmail = email.trim().lowercase()
                            val cleanPassword = password.trim()
                            if (cleanEmail.isBlank() || cleanPassword.isBlank()) {
                                error = "Please enter both email and password."
                                return@Button
                            }
                            loading = true
                            coroutineScope.launch {
                                val (ok, errorMsg) = onLoginSubmit(cleanEmail, cleanPassword)
                                loading = false
                                if (!ok) {
                                    error = errorMsg ?: "Invalid email or password."
                                }
                            }
                        },
                        enabled = !loading,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AuthBluePrimary,
                            disabledContainerColor = AuthBluePrimary.copy(alpha = 0.60f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("login_submit_btn")
                    ) {
                        if (loading) {
                            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Logging in...", fontSize = 17.5.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, color = Color.White)
                        } else {
                            Text("Log In", fontSize = 17.5.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                    }

                    // Forgot Password Link
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Forgot password?",
                            fontSize = 15.sp,
                            color = AuthBluePrimary,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clickable { onNavigateToForgotPassword() }
                                .testTag("login_forgot_password_link")
                        )
                    }

                    HorizontalDivider(color = AppColors.border, thickness = 1.dp, modifier = Modifier.padding(vertical = 4.dp))

                    // Create New Account Button: bg-[#42B72A] font-bold text-[17px]
                    Button(
                        onClick = onNavigateToRegister,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AuthGreenSignup),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("login_create_account_btn")
                    ) {
                        Text("Create new account", fontSize = 16.5.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }

                    }

                    Spacer(modifier = Modifier.height(bottomFooterGap))

                    // Language Switcher matching web
                    HorizontalDivider(color = AppColors.border, thickness = 1.dp)
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        listOf("English (US)", "Kiswahili", "Français", "Español").forEachIndexed { idx, lang ->
                            Text(
                                text = lang,
                                fontSize = 12.sp,
                                fontFamily = InterFontFamily,
                                color = if (idx == 0) AuthTextPrimary else AppColors.textMuted,
                                fontWeight = if (idx == 0) FontWeight.Medium else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }

        // Cancel X button — returns guest directly to feeds
        IconButton(
            onClick = onClose,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 12.dp, end = 12.dp)
                .size(48.dp)
                .zIndex(10f)
                .testTag("auth_close_guest_btn")
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(AuthCardDark)
                    .border(1.dp, AuthBorderDark, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Close",
                    tint = AuthTextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/**
 * RegisterView - Full-flat, 4-page Facebook-style account creation flow:
 * 1. Names (First name required, Second name optional)
 * 2. Locations (Country & City/Region)
 * 3. Gender & Birth date
 * 4. Email & Password -> Sign Up
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegisterView(
    onBackToLogin: () -> Unit,
    onRegisterSubmit: suspend (
        username: String,
        email: String,
        pass: String,
        nationality: String,
        location: String,
        birthDate: String,
        gender: String
    ) -> Pair<Boolean, String?>
) {
    var currentStep by remember { mutableIntStateOf(0) } // 0..3
    val totalSteps = 4

    var firstName by remember { mutableStateOf("") }
    var secondName by remember { mutableStateOf("") }

    var selectedCountry by remember { mutableStateOf(COUNTRIES_LIST[0]) } // Tanzania
    var showCountrySheet by remember { mutableStateOf(false) }
    var countrySearch by remember { mutableStateOf("") }
    var region by remember { mutableStateOf("Dar es Salaam") }

    var day by remember { mutableIntStateOf(15) }
    var month by remember { mutableIntStateOf(6) }
    var year by remember { mutableIntStateOf(2000) }
    var showDayMenu by remember { mutableStateOf(false) }
    var showMonthMenu by remember { mutableStateOf(false) }
    var showYearMenu by remember { mutableStateOf(false) }
    var gender by remember { mutableStateOf("Female") }

    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    val flatSurface = AppColors.bgSurface
    val hairlineColor = if (AppColors.isLight) Color(0xFFCCD0D5) else Color(0xFF334155)
    val months = remember { listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec") }

    // Clamp day cleanly when month or year changes
    val maxDayInMonth = remember(month, year) {
        when (month) {
            2 -> if ((year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)) 29 else 28
            4, 6, 9, 11 -> 30
            else -> 31
        }
    }
    LaunchedEffect(maxDayInMonth) {
        if (day > maxDayInMonth) day = maxDayInMonth
    }

    val ageYears = remember(day, month, year) {
        val cal = Calendar.getInstance()
        var age = cal.get(Calendar.YEAR) - year
        val currentMonth = cal.get(Calendar.MONTH) + 1
        val currentDay = cal.get(Calendar.DAY_OF_MONTH)
        if (currentMonth < month || (currentMonth == month && currentDay < day)) {
            age--
        }
        age.coerceAtLeast(0)
    }

    val birthDate = "%04d-%02d-%02d".format(year, month, day)

    val goBack = {
        if (!loading) {
            error = ""
            if (currentStep > 0) {
                currentStep -= 1
            } else {
                onBackToLogin()
            }
        }
    }

    BackHandler(enabled = !loading) {
        goBack()
    }

    val progressTarget = ((currentStep + 1).toFloat() / totalSteps.toFloat()).coerceIn(0f, 1f)

    val flatFieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        focusedTextColor = AuthTextPrimary,
        unfocusedTextColor = AuthTextPrimary,
        focusedBorderColor = AuthBluePrimary,
        unfocusedBorderColor = hairlineColor,
        cursorColor = AuthBluePrimary
    )

    val advanceStep: () -> Unit = {
        error = ""
        when (currentStep) {
            0 -> {
                if (firstName.trim().isBlank()) {
                    error = "Please enter your first name."
                } else {
                    currentStep = 1
                }
            }
            1 -> {
                if (region.trim().isBlank()) {
                    error = "Please enter your city or region."
                } else {
                    currentStep = 2
                }
            }
            2 -> {
                if (ageYears < 13) {
                    error = "You must be at least 13 years old to sign up."
                } else {
                    currentStep = 3
                }
            }
        }
    }

    val submitSignup: () -> Unit = {
        error = ""
        val fullName = if (secondName.isNotBlank()) {
            "${firstName.trim()} ${secondName.trim()}"
        } else {
            firstName.trim()
        }
        val cleanEmail = email.trim().lowercase()
        val cleanPassword = password.trim()
        when {
            fullName.isBlank() -> {
                currentStep = 0
                error = "Please enter your first name."
            }
            cleanEmail.isBlank() || !cleanEmail.contains("@") || !cleanEmail.contains(".") -> {
                error = "Please enter a valid email address."
            }
            cleanPassword.length < 6 -> {
                error = "Password must be at least 6 characters."
            }
            else -> {
                loading = true
                coroutineScope.launch {
                    val (ok, errorMsg) = onRegisterSubmit(
                        fullName,
                        cleanEmail,
                        cleanPassword,
                        selectedCountry.name,
                        region.trim().ifBlank { "Dar es Salaam" },
                        birthDate,
                        gender
                    )
                    loading = false
                    if (!ok) {
                        error = errorMsg ?: "Signup failed. Please try again."
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(flatSurface)
            .imePadding()
            .testTag("register_flat_screen")
    ) {
        // Minimal Flat Top Header (Back arrow + subtle step indicator)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = goBack,
                enabled = !loading,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("register_back_btn")
            ) {
                Icon(
                    imageVector = FeatheredIcons.BackChevron,
                    contentDescription = "Back",
                    tint = AuthTextPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }

            Text(
                text = "Step ${currentStep + 1} of $totalSteps",
                fontSize = 13.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Medium,
                color = AuthTextSecondary,
                modifier = Modifier.padding(end = 12.dp)
            )
        }

        // Instant, Non-Delaying Full-Width Flat Progress Bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(hairlineColor.copy(alpha = 0.45f))
                .testTag("register_progress_bar")
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progressTarget)
                    .fillMaxHeight()
                    .background(AuthBluePrimary)
            )
        }

        // Flat Page Content Area (Zero Cards, Zero Outer Containers)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp)
            ) {
                AnimatedContent(
                    targetState = currentStep,
                    transitionSpec = {
                        val direction = if (targetState > initialState) 1 else -1
                        (slideInHorizontally(animationSpec = tween(160)) { width -> direction * (width / 3) } +
                            fadeIn(animationSpec = tween(140))) togetherWith
                            (slideOutHorizontally(animationSpec = tween(140)) { width -> -direction * (width / 4) } +
                                fadeOut(animationSpec = tween(110)))
                    },
                    label = "SignupStepTransition"
                ) { step ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        when (step) {
                            // PAGE 1: NAMES
                            0 -> {
                                Text(
                                    text = "What's your name?",
                                    fontSize = 24.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = AuthTextPrimary,
                                    modifier = Modifier.testTag("register_step_title")
                                )
                                Text(
                                    text = "Enter the name you use in real life.",
                                    fontSize = 14.sp,
                                    fontFamily = InterFontFamily,
                                    color = AuthTextSecondary
                                )

                                Spacer(modifier = Modifier.height(4.dp))

                                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                    val sideBySide = maxWidth >= 420.dp
                                    if (sideBySide) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            OutlinedTextField(
                                                value = firstName,
                                                onValueChange = {
                                                    firstName = it
                                                    if (error.isNotBlank()) error = ""
                                                },
                                                label = {
                                                    Text(
                                                        "First name",
                                                        fontSize = 14.sp,
                                                        fontFamily = InterFontFamily
                                                    )
                                                },
                                                textStyle = LocalTextStyle.current.copy(
                                                    fontSize = 16.sp,
                                                    fontFamily = InterFontFamily,
                                                    fontWeight = FontWeight.Normal
                                                ),
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(
                                                    capitalization = KeyboardCapitalization.Words,
                                                    imeAction = ImeAction.Next
                                                ),
                                                shape = RoundedCornerShape(12.dp),
                                                colors = flatFieldColors,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("register_first_name_input")
                                            )

                                            OutlinedTextField(
                                                value = secondName,
                                                onValueChange = { secondName = it },
                                                label = {
                                                    Text(
                                                        "Second name (optional)",
                                                        fontSize = 14.sp,
                                                        fontFamily = InterFontFamily
                                                    )
                                                },
                                                textStyle = LocalTextStyle.current.copy(
                                                    fontSize = 16.sp,
                                                    fontFamily = InterFontFamily,
                                                    fontWeight = FontWeight.Normal
                                                ),
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(
                                                    capitalization = KeyboardCapitalization.Words,
                                                    imeAction = ImeAction.Done
                                                ),
                                                keyboardActions = KeyboardActions(onDone = { advanceStep() }),
                                                shape = RoundedCornerShape(12.dp),
                                                colors = flatFieldColors,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("register_surname_input")
                                            )
                                        }
                                    } else {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            OutlinedTextField(
                                                value = firstName,
                                                onValueChange = {
                                                    firstName = it
                                                    if (error.isNotBlank()) error = ""
                                                },
                                                label = {
                                                    Text(
                                                        "First name",
                                                        fontSize = 14.sp,
                                                        fontFamily = InterFontFamily
                                                    )
                                                },
                                                textStyle = LocalTextStyle.current.copy(
                                                    fontSize = 16.sp,
                                                    fontFamily = InterFontFamily,
                                                    fontWeight = FontWeight.Normal
                                                ),
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(
                                                    capitalization = KeyboardCapitalization.Words,
                                                    imeAction = ImeAction.Next
                                                ),
                                                shape = RoundedCornerShape(12.dp),
                                                colors = flatFieldColors,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("register_first_name_input")
                                            )

                                            OutlinedTextField(
                                                value = secondName,
                                                onValueChange = { secondName = it },
                                                label = {
                                                    Text(
                                                        "Second name (optional)",
                                                        fontSize = 14.sp,
                                                        fontFamily = InterFontFamily
                                                    )
                                                },
                                                textStyle = LocalTextStyle.current.copy(
                                                    fontSize = 16.sp,
                                                    fontFamily = InterFontFamily,
                                                    fontWeight = FontWeight.Normal
                                                ),
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(
                                                    capitalization = KeyboardCapitalization.Words,
                                                    imeAction = ImeAction.Done
                                                ),
                                                keyboardActions = KeyboardActions(onDone = { advanceStep() }),
                                                shape = RoundedCornerShape(12.dp),
                                                colors = flatFieldColors,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("register_surname_input")
                                            )
                                        }
                                    }
                                }
                            }

                            // PAGE 2: LOCATIONS
                            1 -> {
                                Text(
                                    text = "Where are you located?",
                                    fontSize = 24.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = AuthTextPrimary,
                                    modifier = Modifier.testTag("register_step_title")
                                )
                                Text(
                                    text = "Select your country and enter your city or region.",
                                    fontSize = 14.sp,
                                    fontFamily = InterFontFamily,
                                    color = AuthTextSecondary
                                )

                                Spacer(modifier = Modifier.height(4.dp))

                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "Country / Nationality",
                                        fontSize = 13.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        color = AuthTextSecondary
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 54.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .border(1.dp, hairlineColor, RoundedCornerShape(12.dp))
                                            .clickable {
                                                countrySearch = ""
                                                showCountrySheet = true
                                            }
                                            .padding(horizontal = 14.dp, vertical = 12.dp)
                                            .testTag("register_country_selector"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = selectedCountry.flag,
                                                fontSize = 20.sp,
                                                fontFamily = InterFontFamily
                                            )
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Text(
                                                text = selectedCountry.name,
                                                color = AuthTextPrimary,
                                                fontSize = 16.sp,
                                                fontFamily = InterFontFamily,
                                                fontWeight = FontWeight.Normal
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Default.KeyboardArrowDown,
                                            contentDescription = "Select country",
                                            tint = AuthTextSecondary
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = region,
                                    onValueChange = {
                                        region = it
                                        if (error.isNotBlank()) error = ""
                                    },
                                    label = {
                                        Text(
                                            "City or region",
                                            fontSize = 14.sp,
                                            fontFamily = InterFontFamily
                                        )
                                    },
                                    placeholder = {
                                        Text(
                                            "e.g. Dar es Salaam",
                                            color = AuthTextSecondary,
                                            fontSize = 15.sp,
                                            fontFamily = InterFontFamily
                                        )
                                    },
                                    textStyle = LocalTextStyle.current.copy(
                                        fontSize = 16.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Normal
                                    ),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(
                                        capitalization = KeyboardCapitalization.Words,
                                        imeAction = ImeAction.Done
                                    ),
                                    keyboardActions = KeyboardActions(onDone = { advanceStep() }),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = flatFieldColors,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("register_region_input")
                                )
                            }

                            // PAGE 3: GENDER AND BIRTH
                            2 -> {
                                Text(
                                    text = "Birthday & gender",
                                    fontSize = 24.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = AuthTextPrimary,
                                    modifier = Modifier.testTag("register_step_title")
                                )
                                Text(
                                    text = "Choose your date of birth and gender. You can change who sees this on your profile later.",
                                    fontSize = 14.sp,
                                    fontFamily = InterFontFamily,
                                    color = AuthTextSecondary,
                                    lineHeight = 20.sp
                                )

                                Spacer(modifier = Modifier.height(4.dp))

                                // Date of birth section (flat outlined selectors)
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Birthday",
                                            fontSize = 13.sp,
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            color = AuthTextSecondary
                                        )
                                        Text(
                                            text = "$ageYears years old",
                                            fontSize = 13.sp,
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Medium,
                                            color = AuthBluePrimary
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        // Day Selector
                                        Box(modifier = Modifier.weight(1f)) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 50.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .border(1.dp, hairlineColor, RoundedCornerShape(12.dp))
                                                    .clickable { showDayMenu = true }
                                                    .padding(horizontal = 12.dp, vertical = 12.dp)
                                                    .testTag("register_dob_day"),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = day.toString(),
                                                    color = AuthTextPrimary,
                                                    fontFamily = InterFontFamily,
                                                    fontWeight = FontWeight.Medium,
                                                    fontSize = 15.sp
                                                )
                                                Icon(
                                                    imageVector = Icons.Default.ArrowDropDown,
                                                    contentDescription = "Select day",
                                                    tint = AuthTextSecondary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                            DropdownMenu(
                                                expanded = showDayMenu,
                                                onDismissRequest = { showDayMenu = false },
                                                modifier = Modifier
                                                    .background(flatSurface)
                                                    .heightIn(max = 260.dp)
                                            ) {
                                                (1..maxDayInMonth).forEach { d ->
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                d.toString(),
                                                                color = AuthTextPrimary,
                                                                fontFamily = InterFontFamily,
                                                                fontWeight = FontWeight.Medium
                                                            )
                                                        },
                                                        onClick = {
                                                            day = d
                                                            showDayMenu = false
                                                        }
                                                    )
                                                }
                                            }
                                        }

                                        // Month Selector
                                        Box(modifier = Modifier.weight(1f)) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 50.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .border(1.dp, hairlineColor, RoundedCornerShape(12.dp))
                                                    .clickable { showMonthMenu = true }
                                                    .padding(horizontal = 12.dp, vertical = 12.dp)
                                                    .testTag("register_dob_month"),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = months[(month - 1).coerceIn(0, 11)],
                                                    color = AuthTextPrimary,
                                                    fontFamily = InterFontFamily,
                                                    fontWeight = FontWeight.Medium,
                                                    fontSize = 15.sp
                                                )
                                                Icon(
                                                    imageVector = Icons.Default.ArrowDropDown,
                                                    contentDescription = "Select month",
                                                    tint = AuthTextSecondary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                            DropdownMenu(
                                                expanded = showMonthMenu,
                                                onDismissRequest = { showMonthMenu = false },
                                                modifier = Modifier
                                                    .background(flatSurface)
                                                    .heightIn(max = 260.dp)
                                            ) {
                                                months.forEachIndexed { idx, m ->
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                m,
                                                                color = AuthTextPrimary,
                                                                fontFamily = InterFontFamily,
                                                                fontWeight = FontWeight.Medium
                                                            )
                                                        },
                                                        onClick = {
                                                            month = idx + 1
                                                            showMonthMenu = false
                                                        }
                                                    )
                                                }
                                            }
                                        }

                                        // Year Selector
                                        Box(modifier = Modifier.weight(1.1f)) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 50.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .border(1.dp, hairlineColor, RoundedCornerShape(12.dp))
                                                    .clickable { showYearMenu = true }
                                                    .padding(horizontal = 12.dp, vertical = 12.dp)
                                                    .testTag("register_dob_year"),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = year.toString(),
                                                    color = AuthTextPrimary,
                                                    fontFamily = InterFontFamily,
                                                    fontWeight = FontWeight.Medium,
                                                    fontSize = 15.sp
                                                )
                                                Icon(
                                                    imageVector = Icons.Default.ArrowDropDown,
                                                    contentDescription = "Select year",
                                                    tint = AuthTextSecondary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                            DropdownMenu(
                                                expanded = showYearMenu,
                                                onDismissRequest = { showYearMenu = false },
                                                modifier = Modifier
                                                    .background(flatSurface)
                                                    .heightIn(max = 260.dp)
                                            ) {
                                                (2012 downTo 1920).forEach { y ->
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                y.toString(),
                                                                color = AuthTextPrimary,
                                                                fontFamily = InterFontFamily,
                                                                fontWeight = FontWeight.Medium
                                                            )
                                                        },
                                                        onClick = {
                                                            year = y
                                                            showYearMenu = false
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // Gender section (full-flat divider-separated radio rows like Facebook)
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "Gender",
                                        fontSize = 13.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        color = AuthTextSecondary
                                    )

                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .border(1.dp, hairlineColor, RoundedCornerShape(12.dp))
                                    ) {
                                        listOf("Female", "Male").forEachIndexed { idx, opt ->
                                            val isSel = gender == opt
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 54.dp)
                                                    .clickable {
                                                        gender = opt
                                                        if (error.isNotBlank()) error = ""
                                                    }
                                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                                    .testTag("register_gender_${opt.lowercase()}"),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = opt,
                                                    color = AuthTextPrimary,
                                                    fontSize = 16.sp,
                                                    fontFamily = InterFontFamily,
                                                    fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal
                                                )
                                                RadioButton(
                                                    selected = isSel,
                                                    onClick = {
                                                        gender = opt
                                                        if (error.isNotBlank()) error = ""
                                                    },
                                                    colors = RadioButtonDefaults.colors(
                                                        selectedColor = AuthBluePrimary,
                                                        unselectedColor = AuthTextSecondary
                                                    )
                                                )
                                            }
                                            if (idx == 0) {
                                                HorizontalDivider(color = hairlineColor, thickness = 1.dp)
                                            }
                                        }
                                    }
                                }
                            }

                            // PAGE 4: EMAIL AND PASSWORD + SIGN UP
                            else -> {
                                Text(
                                    text = "Create your login",
                                    fontSize = 24.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = AuthTextPrimary,
                                    modifier = Modifier.testTag("register_step_title")
                                )
                                Text(
                                    text = "Enter your email address and create a password with at least 6 characters.",
                                    fontSize = 14.sp,
                                    fontFamily = InterFontFamily,
                                    color = AuthTextSecondary,
                                    lineHeight = 20.sp
                                )

                                Spacer(modifier = Modifier.height(4.dp))

                                OutlinedTextField(
                                    value = email,
                                    onValueChange = {
                                        email = it.replace(" ", "").lowercase()
                                        if (error.isNotBlank()) error = ""
                                    },
                                    label = {
                                        Text(
                                            "Email address",
                                            fontSize = 14.sp,
                                            fontFamily = InterFontFamily
                                        )
                                    },
                                    textStyle = LocalTextStyle.current.copy(
                                        fontSize = 16.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Normal
                                    ),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Email,
                                        imeAction = ImeAction.Next
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = flatFieldColors,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("register_email_input")
                                )

                                OutlinedTextField(
                                    value = password,
                                    onValueChange = {
                                        password = it
                                        if (error.isNotBlank()) error = ""
                                    },
                                    label = {
                                        Text(
                                            "Password (min 6 characters)",
                                            fontSize = 14.sp,
                                            fontFamily = InterFontFamily
                                        )
                                    },
                                    textStyle = LocalTextStyle.current.copy(
                                        fontSize = 16.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Normal
                                    ),
                                    singleLine = true,
                                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        IconButton(onClick = { showPassword = !showPassword }) {
                                            Icon(
                                                imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                contentDescription = if (showPassword) "Hide password" else "Show password",
                                                tint = AuthTextSecondary
                                            )
                                        }
                                    },
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Password,
                                        imeAction = ImeAction.Done
                                    ),
                                    keyboardActions = KeyboardActions(onDone = { submitSignup() }),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = flatFieldColors,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("register_password_input")
                                )

                                Text(
                                    text = "By tapping Sign Up, you agree to our Terms, Privacy Policy and Cookies Policy.",
                                    fontSize = 12.sp,
                                    fontFamily = InterFontFamily,
                                    color = AuthTextSecondary,
                                    lineHeight = 17.sp
                                )
                            }
                        }
                    }
                }

                if (error.isNotBlank()) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = error,
                        color = AppColors.dangerText,
                        fontSize = 13.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Primary Full-Width Pill Action Button ("Next" for steps 1..3, "Sign Up" for step 4)
                if (currentStep < totalSteps - 1) {
                    Button(
                        onClick = advanceStep,
                        shape = RoundedCornerShape(26.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AuthBluePrimary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("register_next_btn")
                    ) {
                        Text(
                            text = "Next",
                            fontSize = 17.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                } else {
                    Button(
                        onClick = submitSignup,
                        enabled = !loading,
                        shape = RoundedCornerShape(26.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AuthBluePrimary,
                            disabledContainerColor = AuthBluePrimary.copy(alpha = 0.6f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("register_submit_btn")
                    ) {
                        if (loading) {
                            CircularProgressIndicator(
                                color = Color.White,
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Creating account...",
                                fontSize = 17.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        } else {
                            Text(
                                text = "Sign Up",
                                fontSize = 17.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }

        // Bottom Flat "Already have an account?" Anchor
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp, top = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Already have an account?",
                fontSize = 14.sp,
                color = AuthBluePrimary,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !loading) { onBackToLogin() }
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .testTag("register_already_have_account_btn")
            )
        }
    }

    // Flat Bottom Sheet Country Picker
    if (showCountrySheet) {
        ModalBottomSheet(
            onDismissRequest = { showCountrySheet = false },
            containerColor = flatSurface,
            dragHandle = { BottomSheetDefaults.DragHandle(color = hairlineColor) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 20.dp)
            ) {
                Text(
                    text = "Select Country",
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    color = AuthTextPrimary
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = countrySearch,
                    onValueChange = { countrySearch = it },
                    placeholder = {
                        Text(
                            "Search country...",
                            color = AuthTextSecondary,
                            fontSize = 14.sp,
                            fontFamily = InterFontFamily
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = AuthTextSecondary
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = flatFieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                val filteredCountries = remember(countrySearch) {
                    val q = countrySearch.trim().lowercase()
                    if (q.isBlank()) COUNTRIES_LIST
                    else COUNTRIES_LIST.filter { it.name.lowercase().contains(q) }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                ) {
                    items(filteredCountries, key = { it.code }) { c ->
                        val isSelected = c.code == selectedCountry.code
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                                .clickable {
                                    selectedCountry = c
                                    showCountrySheet = false
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(c.flag, fontSize = 20.sp, fontFamily = InterFontFamily)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = c.name,
                                    color = AuthTextPrimary,
                                    fontSize = 15.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Selected",
                                    tint = AuthBluePrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        HorizontalDivider(color = hairlineColor.copy(alpha = 0.5f), thickness = 1.dp)
                    }
                }
            }
        }
    }
}

/**
 * Extracts a raw reset token from either a pasted reset URL
 * (e.g. https://featheredsocial.site/reset-password?token=<token>) or a raw token string.
 * Never logs or persists the extracted token.
 */
private fun extractResetTokenFromInput(input: String): String {
    val trimmed = input.trim()
    if (trimmed.isBlank()) return ""
    if (trimmed.contains("token=", ignoreCase = true)) {
        val parsedFromUri = try {
            Uri.parse(trimmed).getQueryParameter("token")?.trim()
        } catch (_: Exception) {
            null
        }
        if (!parsedFromUri.isNullOrBlank()) return parsedFromUri
        val regexMatch = Regex("""(?:[?&]|^)token=([^&\s#]+)""", RegexOption.IGNORE_CASE).find(trimmed)
        if (regexMatch != null) return regexMatch.groupValues[1].trim()
    }
    return trimmed
}

/**
 * ForgotPasswordView - Matches web ForgotPassword flow using live POST /api/users/forgot-password.
 * Supports resetting via the web link sent to email OR transitioning directly to in-app token verification.
 */
@Composable
fun ForgotPasswordView(
    onBackToLogin: () -> Unit,
    onOpenResetWithToken: () -> Unit = {},
    onRequestReset: suspend (email: String) -> PasswordResetResponse = {
        UserApiService.requestPasswordReset(it)
    }
) {
    var email by remember { mutableStateOf("") }
    var isSent by remember { mutableStateOf(false) }
    var sentMessage by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    val submitRequest: () -> Unit = {
        error = ""
        val cleanEmail = email.trim().lowercase()
        when {
            cleanEmail.isBlank() -> {
                error = "Please enter your email address."
            }
            !Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches() -> {
                error = "Please enter a valid email address."
            }
            else -> {
                loading = true
                coroutineScope.launch {
                    val response = onRequestReset(cleanEmail)
                    loading = false
                    if (response.success) {
                        sentMessage = response.message
                        isSent = true
                    } else {
                        error = response.message
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .testTag("forgot_password_screen")
    ) {
        // Top Bar with Back Arrow
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBackToLogin,
                enabled = !loading,
                modifier = Modifier.testTag("forgot_back_btn")
            ) {
                Icon(
                    imageVector = FeatheredIcons.BackChevron,
                    contentDescription = "Back to Login",
                    tint = AuthTextPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "Forgot Password",
                fontSize = 18.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                color = AuthTextPrimary
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 400.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                BrandHeader(size = 40)

                if (isSent) {
                    Icon(
                        imageVector = Icons.Default.MarkEmailRead,
                        contentDescription = null,
                        tint = Color(0xFF10B981),
                        modifier = Modifier.size(56.dp)
                    )

                    Text(
                        text = "Check Your Email",
                        fontSize = 23.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = AuthTextPrimary
                    )

                    Text(
                        text = sentMessage.ifBlank {
                            "If an account with that email exists, we've sent a password reset link. Check your inbox and spam folder."
                        },
                        fontSize = 14.5.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal,
                        color = AuthTextSecondary,
                        textAlign = TextAlign.Center,
                        lineHeight = 21.sp,
                        modifier = Modifier.testTag("forgot_sent_message")
                    )

                    Text(
                        text = "Tap the link in your email to reset your password in your browser, or paste the reset link below to reset right here in the app.",
                        fontSize = 13.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal,
                        color = AppColors.textMuted,
                        textAlign = TextAlign.Center,
                        lineHeight = 19.sp
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Button(
                        onClick = onOpenResetWithToken,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AuthBluePrimary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("forgot_open_reset_token_btn")
                    ) {
                        Text(
                            text = "I Have a Reset Link / Token",
                            fontSize = 15.5.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }

                    Button(
                        onClick = onBackToLogin,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AppColors.bgChip,
                            contentColor = AuthTextPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("forgot_back_to_login_btn")
                    ) {
                        Text(
                            text = "Back to Login",
                            fontSize = 16.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = AuthTextPrimary
                        )
                    }

                    TextButton(
                        onClick = {
                            isSent = false
                            error = ""
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("forgot_try_another_email_btn")
                    ) {
                        Text(
                            text = "Didn't receive it? Try again",
                            fontSize = 14.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = AuthBluePrimary
                        )
                    }
                } else {
                    Text(
                        text = "Reset Your Password",
                        fontSize = 24.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = AuthTextPrimary
                    )

                    Text(
                        text = "Enter the email address associated with your Feathered account and we'll send you a password reset link.",
                        fontSize = 14.5.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal,
                        color = AuthTextSecondary,
                        textAlign = TextAlign.Center,
                        lineHeight = 20.sp
                    )

                    if (error.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(AppColors.dangerBg)
                                .border(1.dp, AppColors.dangerText, RoundedCornerShape(8.dp))
                                .padding(12.dp)
                                .testTag("forgot_error_banner"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = error,
                                color = AppColors.dangerText,
                                fontSize = 13.5.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                textAlign = TextAlign.Center,
                                lineHeight = 18.sp
                            )
                        }
                    }

                    OutlinedTextField(
                        value = email,
                        onValueChange = {
                            email = it.replace(" ", "").lowercase()
                            if (error.isNotBlank()) error = ""
                        },
                        textStyle = LocalTextStyle.current.copy(
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal
                        ),
                        placeholder = {
                            Text(
                                "Email address",
                                color = AuthTextSecondary,
                                fontSize = 16.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal
                            )
                        },
                        singleLine = true,
                        enabled = !loading,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { submitRequest() }),
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = AuthCardDark,
                            unfocusedContainerColor = AuthCardDark,
                            focusedTextColor = AuthTextPrimary,
                            unfocusedTextColor = AuthTextPrimary,
                            focusedBorderColor = AuthBluePrimary,
                            unfocusedBorderColor = AuthBorderDark
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("forgot_email_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onBackToLogin,
                            enabled = !loading,
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AppColors.bgChip,
                                contentColor = AuthTextPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                        ) {
                            Text(
                                "Cancel",
                                fontSize = 16.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = AuthTextPrimary
                            )
                        }

                        Button(
                            onClick = submitRequest,
                            enabled = !loading,
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AuthBluePrimary,
                                disabledContainerColor = AuthBluePrimary.copy(alpha = 0.6f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("forgot_send_link_btn")
                        ) {
                            if (loading) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    "Sending...",
                                    fontSize = 15.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            } else {
                                Text(
                                    "Send Link",
                                    fontSize = 16.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        color = AppColors.border,
                        thickness = 1.dp,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )

                    TextButton(
                        onClick = onOpenResetWithToken,
                        enabled = !loading,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("forgot_have_token_link")
                    ) {
                        Text(
                            text = "Already have a reset link or token?",
                            fontSize = 14.5.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = AuthBluePrimary
                        )
                    }
                }
            }
        }
    }
}

/**
 * ResetPasswordView - Native Step B (GET /api/users/reset-password?token=...)
 * and Step C (POST /api/users/reset-password) without requiring deep links.
 * Keeps raw tokens and passwords strictly in transient memory and clears them immediately on completion.
 */
@Composable
fun ResetPasswordView(
    onBackToForgot: () -> Unit,
    onBackToLogin: () -> Unit,
    onValidateToken: suspend (token: String) -> ResetTokenValidationResponse = {
        UserApiService.validatePasswordResetToken(it)
    },
    onSubmitNewPassword: suspend (token: String, password: String, confirmPassword: String) -> PasswordResetResponse = { token, password, confirm ->
        UserApiService.submitPasswordReset(token, password, confirm)
    },
    onResetSuccess: (String) -> Unit
) {
    var rawLinkOrToken by remember { mutableStateOf("") }
    var verifiedToken by remember { mutableStateOf<String?>(null) }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showNewPassword by remember { mutableStateOf(false) }
    var showConfirmPassword by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var verifying by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    val isBusy = verifying || submitting

    val clearSensitiveFields: () -> Unit = {
        rawLinkOrToken = ""
        verifiedToken = null
        newPassword = ""
        confirmPassword = ""
    }

    val verifyTokenStep: () -> Unit = {
        error = ""
        val extracted = extractResetTokenFromInput(rawLinkOrToken)
        if (extracted.isBlank()) {
            error = "Please paste the reset link from your email or enter your reset token."
        } else {
            verifying = true
            coroutineScope.launch {
                val res = onValidateToken(extracted)
                verifying = false
                if (res.valid) {
                    verifiedToken = extracted
                    rawLinkOrToken = ""
                } else {
                    verifiedToken = null
                    error = res.error ?: "This password reset link is invalid or has expired."
                }
            }
        }
    }

    val submitResetStep: () -> Unit = {
        error = ""
        val tokenToUse = verifiedToken.orEmpty()
        when {
            tokenToUse.isBlank() -> {
                error = "Please verify your reset link first."
            }
            newPassword.length < 8 -> {
                error = "Password must be at least 8 characters long."
            }
            newPassword != confirmPassword -> {
                error = "Passwords do not match."
            }
            else -> {
                submitting = true
                coroutineScope.launch {
                    val res = onSubmitNewPassword(tokenToUse, newPassword, confirmPassword)
                    submitting = false
                    if (res.success) {
                        clearSensitiveFields()
                        onResetSuccess(res.message)
                    } else {
                        error = res.message
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .testTag("reset_password_screen")
    ) {
        // Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    clearSensitiveFields()
                    onBackToForgot()
                },
                enabled = !isBusy,
                modifier = Modifier.testTag("reset_back_btn")
            ) {
                Icon(
                    imageVector = FeatheredIcons.BackChevron,
                    contentDescription = "Back",
                    tint = AuthTextPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "Reset Password",
                fontSize = 18.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                color = AuthTextPrimary
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 400.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                BrandHeader(size = 40)

                if (verifiedToken == null) {
                    // STEP B — Verify Reset Token before showing new-password fields
                    Text(
                        text = "Verify Reset Link",
                        fontSize = 23.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = AuthTextPrimary
                    )

                    Text(
                        text = "Paste the reset link from your email (or the reset token) to verify it before creating a new password.",
                        fontSize = 14.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal,
                        color = AuthTextSecondary,
                        textAlign = TextAlign.Center,
                        lineHeight = 20.sp
                    )

                    if (error.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(AppColors.dangerBg)
                                .border(1.dp, AppColors.dangerText, RoundedCornerShape(8.dp))
                                .padding(12.dp)
                                .testTag("reset_token_error_banner"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = error,
                                color = AppColors.dangerText,
                                fontSize = 13.5.sp,
                                fontFamily = InterFontFamily,
                                textAlign = TextAlign.Center,
                                lineHeight = 18.sp
                            )
                        }
                    }

                    OutlinedTextField(
                        value = rawLinkOrToken,
                        onValueChange = {
                            rawLinkOrToken = it
                            if (error.isNotBlank()) error = ""
                        },
                        textStyle = LocalTextStyle.current.copy(
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal
                        ),
                        placeholder = {
                            Text(
                                "Paste reset link or token",
                                color = AuthTextSecondary,
                                fontSize = 15.sp,
                                fontFamily = InterFontFamily
                            )
                        },
                        singleLine = true,
                        enabled = !verifying,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { verifyTokenStep() }),
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = AuthCardDark,
                            unfocusedContainerColor = AuthCardDark,
                            focusedTextColor = AuthTextPrimary,
                            unfocusedTextColor = AuthTextPrimary,
                            focusedBorderColor = AuthBluePrimary,
                            unfocusedBorderColor = AuthBorderDark
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reset_token_input")
                    )

                    Button(
                        onClick = verifyTokenStep,
                        enabled = !verifying,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AuthBluePrimary,
                            disabledContainerColor = AuthBluePrimary.copy(alpha = 0.6f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("reset_verify_token_btn")
                    ) {
                        if (verifying) {
                            CircularProgressIndicator(
                                color = Color.White,
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                "Verifying Link...",
                                fontSize = 15.5.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        } else {
                            Text(
                                "Verify Reset Link",
                                fontSize = 16.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }

                    TextButton(
                        onClick = {
                            clearSensitiveFields()
                            onBackToForgot()
                        },
                        enabled = !verifying,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = "Request a new reset link",
                            fontSize = 14.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = AuthBluePrimary
                        )
                    }
                } else {
                    // STEP C — Token Verified: Enter & Confirm New Password
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF10B981).copy(alpha = if (AppColors.isLight) 0.12f else 0.22f))
                            .border(1.dp, Color(0xFF10B981).copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("reset_token_verified_badge"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Verified,
                            contentDescription = null,
                            tint = Color(0xFF10B981),
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Reset link verified. Enter your new password below.",
                            color = if (AppColors.isLight) Color(0xFF065F46) else Color(0xFFA7F3D0),
                            fontSize = 13.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Text(
                        text = "Create New Password",
                        fontSize = 23.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = AuthTextPrimary
                    )

                    if (error.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(AppColors.dangerBg)
                                .border(1.dp, AppColors.dangerText, RoundedCornerShape(8.dp))
                                .padding(12.dp)
                                .testTag("reset_submit_error_banner"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = error,
                                color = AppColors.dangerText,
                                fontSize = 13.5.sp,
                                fontFamily = InterFontFamily,
                                textAlign = TextAlign.Center,
                                lineHeight = 18.sp
                            )
                        }
                    }

                    // New Password
                    Column(modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = newPassword,
                            onValueChange = {
                                newPassword = it
                                if (error.isNotBlank()) error = ""
                            },
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal
                            ),
                            placeholder = {
                                Text(
                                    "New password (min 8 characters)",
                                    color = AuthTextSecondary,
                                    fontSize = 15.sp,
                                    fontFamily = InterFontFamily
                                )
                            },
                            singleLine = true,
                            enabled = !submitting,
                            visualTransformation = if (showNewPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showNewPassword = !showNewPassword }) {
                                    Icon(
                                        imageVector = if (showNewPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = "Toggle password visibility",
                                        tint = AuthTextSecondary
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Next
                            ),
                            shape = RoundedCornerShape(8.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = AuthCardDark,
                                unfocusedContainerColor = AuthCardDark,
                                focusedTextColor = AuthTextPrimary,
                                unfocusedTextColor = AuthTextPrimary,
                                focusedBorderColor = AuthBluePrimary,
                                unfocusedBorderColor = AuthBorderDark
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reset_new_password_input")
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Must be at least 8 characters",
                            fontSize = 12.sp,
                            fontFamily = InterFontFamily,
                            color = if (newPassword.length >= 8) Color(0xFF10B981) else AuthTextSecondary
                        )
                    }

                    // Confirm New Password
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = {
                            confirmPassword = it
                            if (error.isNotBlank()) error = ""
                        },
                        textStyle = LocalTextStyle.current.copy(
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal
                        ),
                        placeholder = {
                            Text(
                                "Confirm new password",
                                color = AuthTextSecondary,
                                fontSize = 15.sp,
                                fontFamily = InterFontFamily
                            )
                        },
                        singleLine = true,
                        enabled = !submitting,
                        visualTransformation = if (showConfirmPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showConfirmPassword = !showConfirmPassword }) {
                                Icon(
                                    imageVector = if (showConfirmPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Toggle confirm password visibility",
                                    tint = AuthTextSecondary
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { submitResetStep() }),
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = AuthCardDark,
                            unfocusedContainerColor = AuthCardDark,
                            focusedTextColor = AuthTextPrimary,
                            unfocusedTextColor = AuthTextPrimary,
                            focusedBorderColor = AuthBluePrimary,
                            unfocusedBorderColor = AuthBorderDark
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reset_confirm_password_input")
                    )

                    Button(
                        onClick = submitResetStep,
                        enabled = !submitting,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AuthBluePrimary,
                            disabledContainerColor = AuthBluePrimary.copy(alpha = 0.6f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("reset_submit_password_btn")
                    ) {
                        if (submitting) {
                            CircularProgressIndicator(
                                color = Color.White,
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                "Updating Password...",
                                fontSize = 15.5.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        } else {
                            Text(
                                "Reset Password",
                                fontSize = 16.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }

                    TextButton(
                        onClick = {
                            clearSensitiveFields()
                            onBackToLogin()
                        },
                        enabled = !submitting,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = "Back to Login",
                            fontSize = 14.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = AuthTextSecondary
                        )
                    }
                }
            }
        }
    }
}
