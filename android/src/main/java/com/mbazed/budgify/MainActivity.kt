package com.mbazed.budgify

import android.os.Bundle
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.catch
import java.time.*

private val appColors = darkColorScheme(
    primary = Color(0xffff5fa8),
    onPrimary = Color(0xff1e0412),
    primaryContainer = Color(0xffd81e72),
    onPrimaryContainer = Color(0xfffff5fc),
    secondary = Color(0xff52a8ff),
    onSecondary = Color(0xff041936),
    secondaryContainer = Color(0xff0e3a8c),
    onSecondaryContainer = Color(0xffeaf3ff),
    background = Color(0xff06060b),
    onBackground = Color(0xfff8f8fc),
    surface = Color(0xff10111a),
    onSurface = Color(0xfff8f8fc),
    surfaceVariant = Color(0xff1a1c28),
    onSurfaceVariant = Color(0xffa7acc2),
    outline = Color(0xff6b7088),
    outlineVariant = Color(0xff2b2e40)
)

private val urbanist = FontFamily(
    Font(R.font.urbanist_regular, FontWeight.Normal),
    Font(R.font.urbanist_medium, FontWeight.Medium),
    Font(R.font.urbanist_semibold, FontWeight.SemiBold),
    Font(R.font.urbanist_bold, FontWeight.Bold),
    Font(R.font.urbanist_extrabold, FontWeight.ExtraBold)
)

private fun TextStyle.budgifyType(weight: FontWeight = fontWeight ?: FontWeight.Normal) =
    copy(fontFamily = urbanist, fontWeight = weight)

private val appType = Typography().let {
    it.copy(
        displayLarge = it.displayLarge.budgifyType(FontWeight.ExtraBold),
        displayMedium = it.displayMedium.budgifyType(FontWeight.ExtraBold),
        displaySmall = it.displaySmall.budgifyType(FontWeight.ExtraBold),
        headlineLarge = it.headlineLarge.budgifyType(FontWeight.Bold),
        headlineMedium = it.headlineMedium.budgifyType(FontWeight.Bold),
        headlineSmall = it.headlineSmall.budgifyType(FontWeight.Bold),
        titleLarge = it.titleLarge.budgifyType(FontWeight.Bold),
        titleMedium = it.titleMedium.budgifyType(FontWeight.SemiBold),
        titleSmall = it.titleSmall.budgifyType(FontWeight.SemiBold),
        bodyLarge = it.bodyLarge.budgifyType(),
        bodyMedium = it.bodyMedium.budgifyType(),
        bodySmall = it.bodySmall.budgifyType(),
        labelLarge = it.labelLarge.budgifyType(FontWeight.Bold),
        labelMedium = it.labelMedium.budgifyType(FontWeight.SemiBold),
        labelSmall = it.labelSmall.budgifyType(FontWeight.SemiBold)
    )
}

class MainActivity : ComponentActivity() {
    private var callback by mutableStateOf<Uri?>(null)
    private var resumeTick by mutableIntStateOf(0)

    private fun captureCallback(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == BuildConfig.APPLICATION_ID && data.host == "auth" && data.path == "/callback") {
            callback = data
            intent.data = null
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureCallback(intent)
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initialTheme = ThemePrefs.loadThemeId(applicationContext)
        val initialMode = ThemePrefs.loadMode(applicationContext)
        val isColdStart = savedInstanceState == null
        val systemDarkInit = (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val initLight = resolveIsLight(initialTheme, initialMode, systemDarkInit)
        enableEdgeToEdge(
            statusBarStyle = if (initLight) SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
            else SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = if (initLight) SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
            else SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        captureCallback(intent)
        val cloud = Cloud(applicationContext)
        LedgerJobs.configureMail(this)
        if (cloud.ledgerLocked) LedgerJobs.cancelCloudAndImport(this)
        else if (SmsImport.allowed(this)) {
            // The scheduler may deliver the first periodic job immediately. Let cold startup settle.
            val app = applicationContext
            val store = accountScope(app)
            window.decorView.postDelayed({
                if (accountScope(app) == store && SmsImport.allowed(app)) LedgerJobs.scheduleImport(app)
            }, 15_000L)
        }
        setContent {
            var themeId by remember { mutableStateOf(initialTheme) }
            var appearanceMode by remember { mutableStateOf(initialMode) }
            var showSplash by remember { mutableStateOf(isColdStart) }
            val systemDark = isSystemInDarkTheme()
            val resolvedLight = resolveIsLight(themeId, appearanceMode, systemDark)
            LaunchedEffect(resolvedLight) {
                enableEdgeToEdge(
                    statusBarStyle = if (resolvedLight) {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (resolvedLight) {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    }
                )
            }
            var ledgerLocked by remember { mutableStateOf(cloud.ledgerLocked) }
            var current by remember { mutableStateOf(accountScope(applicationContext)) }
            val prefs = getSharedPreferences("cloud", MODE_PRIVATE)
            DisposableEffect(prefs) {
                val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                    val next = accountScope(applicationContext)
                    if (next != current || ledgerLocked != cloud.ledgerLocked) {
                        callback = null
                        LedgerJobs.cancelCloudAndImport(this@MainActivity)
                        LedgerJobs.configureMail(this@MainActivity)
                        current = next
                        ledgerLocked = cloud.ledgerLocked
                        if (!ledgerLocked) {
                            if (cloud.signedIn) LedgerJobs.scheduleSync(this@MainActivity)
                            if (SmsImport.allowed(this@MainActivity)) LedgerJobs.scheduleImport(this@MainActivity)
                        }
                    }
                }
                prefs.registerOnSharedPreferenceChangeListener(listener)
                onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
            }
            val reducedMotion = rememberSystemReducedMotion(resumeTick)
            CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
                BudgifyTheme(themeId = themeId, mode = appearanceMode, typography = appType) {
                    LiquidBackdrop(Modifier.fillMaxSize()) {
                        androidx.compose.runtime.key(current.database, ledgerLocked) {
                            if (ledgerLocked) {
                                LockedLedger(
                                    cloud = cloud,
                                    callback = callback,
                                    clearCallback = { callback = null },
                                    onUnlocked = {
                                        ledgerLocked = cloud.ledgerLocked
                                        if (!ledgerLocked) {
                                            LedgerJobs.scheduleSync(this@MainActivity)
                                            if (SmsImport.allowed(this@MainActivity)) {
                                                LedgerJobs.scheduleImport(this@MainActivity)
                                            }
                                        }
                                    }
                                )
                            } else {
                                Home(
                                    ledger = remember { database.ledger() },
                                    cloud = cloud,
                                    callback = callback,
                                    resumeTick = resumeTick,
                                    themeId = themeId,
                                    appearanceMode = appearanceMode,
                                    onSelectTheme = { next ->
                                        themeId = next
                                        ThemePrefs.saveThemeId(applicationContext, next)
                                    },
                                    onSelectMode = { next ->
                                        appearanceMode = next
                                        ThemePrefs.saveMode(applicationContext, next)
                                    },
                                    clearCallback = { callback = null },
                                    onSignedOut = {
                                        LedgerJobs.cancelCloudAndImport(this@MainActivity)
                                        ledgerLocked = cloud.ledgerLocked
                                    }
                                )
                            }
                        }
                        if (showSplash && !reducedMotion) {
                            SplashRevealOverlay(onFinished = { showSplash = false })
                        }
                    }
                }
            }
        }
    }
    private val database get() = Store.open(applicationContext)
}

@Composable
private fun LockedLedger(
    cloud: Cloud,
    callback: Uri?,
    clearCallback: () -> Unit,
    onUnlocked: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var useEmail by rememberSaveable { mutableStateOf(false) }
    var usePassword by rememberSaveable { mutableStateOf(false) }
    var createAccount by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }

    LaunchedEffect(callback) {
        val uri = callback ?: return@LaunchedEffect
        busy = true
        error = false
        message = ""
        progress = "Finishing sign-in…"
        try {
            cloud.accept(uri)
            if (cloud.ledgerLocked) {
                error = true
                message = "Please sign in with the same account linked to this ledger."
            } else {
                onUnlocked()
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (err: Exception) {
            error = true
            message = (err as? CloudException)?.message
                ?: "Could not finish sign-in. Check your connection and try again."
        } finally {
            busy = false
            clearCallback()
        }
    }

    ProfileScreen(
        signedIn = false, busy = busy, useEmail = useEmail, email = email,
        message = message, error = error, progress = progress,
        close = {}, onEmail = { email = it }, signOut = {}, locked = true, account = cloud,
        usePassword = usePassword, password = password, createAccount = createAccount,
        onPassword = { password = it },
        onTogglePasswordMode = {
            usePassword = !usePassword
            if (usePassword) useEmail = false
            createAccount = false
            password = ""
            message = ""
            error = false
        },
        onToggleCreateAccount = {
            createAccount = !createAccount
            message = ""
            error = false
        },
        changeMethod = {
            useEmail = !useEmail
            if (useEmail) usePassword = false
            password = ""
            message = ""
            error = false
        },
        primaryAction = {
            busy = true
            message = ""
            error = false
            progress = when {
                usePassword && createAccount -> "Creating account…"
                usePassword -> "Signing in…"
                useEmail -> "Sending sign-in link…"
                else -> "Opening Google sign-in…"
            }
            scope.launch {
                try {
                    when {
                        usePassword && createAccount -> {
                            val signed = cloud.signUpWithPassword(email, password)
                            password = ""
                            if (signed && !cloud.ledgerLocked) onUnlocked()
                            else message = "Check your email to confirm your account, then sign in."
                        }
                        usePassword -> {
                            cloud.signInWithPassword(email, password)
                            password = ""
                            if (cloud.ledgerLocked) {
                                error = true
                                message = "Please sign in with the same account linked to this ledger."
                            } else onUnlocked()
                        }
                        useEmail -> {
                            cloud.sendLink(email.trim())
                            message = "Open the sign-in link on this phone."
                        }
                        else -> {
                            var fallbackToBrowser = BuildConfig.GOOGLE_CLIENT.isEmpty()
                            if (!fallbackToBrowser) {
                                try {
                                    cloud.nativeSignIn(context)
                                    if (cloud.ledgerLocked) {
                                        error = true
                                        message = "Please sign in with the same account linked to this ledger."
                                    } else onUnlocked()
                                } catch (cancellation: CancellationException) {
                                    throw cancellation
                                } catch (_: androidx.credentials.exceptions.GetCredentialCancellationException) {
                                    // User dismissed picker; stay on screen without opening browser.
                                } catch (_: Exception) {
                                    fallbackToBrowser = true
                                }
                            }
                            if (fallbackToBrowser) {
                                val url = cloud.googleSignInUrl()
                                context.startActivity(Intent(Intent.ACTION_VIEW, url))
                                message = "Finish signing in in your browser."
                            }
                        }
                    }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (err: Exception) {
                    error = true
                    message = (err as? CloudException)?.message
                        ?: "Could not connect. Check your connection and try again."
                } finally {
                    busy = false
                }
            }
        }
    )
}

@Composable
private fun SplashRevealOverlay(onFinished: () -> Unit) {
    val palette = LocalBudgifyPalette.current
    val logoScale = remember { Animatable(0.84f) }
    val logoAlpha = remember { Animatable(0f) }
    val sheen = remember { Animatable(-0.5f) }
    val overlayAlpha = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        launch { logoScale.animateTo(1f, tween(280, easing = FastOutSlowInEasing)) }
        launch { logoAlpha.animateTo(1f, tween(220, easing = FastOutSlowInEasing)) }
        sheen.animateTo(1.5f, tween(340, easing = FastOutSlowInEasing))
        overlayAlpha.animateTo(0f, tween(220, easing = FastOutSlowInEasing))
        onFinished()
    }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlayAlpha.value }
            .background(palette.backdropBase),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.graphicsLayer {
                scaleX = logoScale.value
                scaleY = logoScale.value
                alpha = logoAlpha.value
            }
        ) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(22.dp))
                    .drawWithContent {
                        drawContent()
                        val sx = size.width * sheen.value
                        drawRect(
                            Brush.linearGradient(
                                listOf(Color.Transparent, Color.White.copy(alpha = 0.34f), Color.Transparent),
                                start = Offset(sx - size.width * 0.35f, 0f),
                                end = Offset(sx + size.width * 0.35f, size.height)
                            )
                        )
                    }
            ) {
                BudgifyLogoMark(size = 76.dp)
            }
            Text(
                "Budgify",
                color = palette.textPrimary,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.6).sp
                )
            )
        }
    }
}

@Composable
private fun Home(
    ledger: Ledger,
    cloud: Cloud,
    callback: Uri?,
    resumeTick: Int,
    themeId: BudgifyThemeId,
    appearanceMode: AppearanceMode,
    onSelectTheme: (BudgifyThemeId) -> Unit,
    onSelectMode: (AppearanceMode) -> Unit,
    clearCallback: () -> Unit,
    onSignedOut: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var ledgerFailed by remember { mutableStateOf(false) }
    var ledgerAttempt by remember { mutableIntStateOf(0) }
    val all by remember(ledger, ledgerAttempt) {
        ledger.observe().catch { ledgerFailed = true }
    }.collectAsState(initial = null)
    val notice = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var smsScreen by rememberSaveable { mutableStateOf(false) }
    var budgetsScreen by rememberSaveable { mutableStateOf(false) }
    var budgetPlan by remember(ledger) { mutableStateOf(BudgetMemory.load(context)) }
    var smsEnabled by remember { mutableStateOf(SmsImport.allowed(context)) }
    var reviewExamples by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var reviewingDetail by remember { mutableStateOf<ReviewDetail?>(null) }
    var pendingReviewSourceId by remember { mutableStateOf<String?>(null) }
    var clearingGroup by remember { mutableStateOf<Pair<String, List<String>>?>(null) }
    var smsMessage by remember { mutableStateOf("") }
    var reviewFailed by remember { mutableStateOf(false) }
    var reviewAttempt by remember { mutableIntStateOf(0) }
    val smsReviews by remember(ledger, reviewAttempt) {
        ledger.smsReviews().catch { reviewFailed = true }
    }.collectAsState(initial = null)
    var smsError by remember { mutableStateOf(false) }
    var examplesBusy by remember { mutableStateOf(false) }
    val importPrefs = remember(context) { context.getSharedPreferences(accountScope(context).imports, android.content.Context.MODE_PRIVATE) }
    var smsDismissed by remember(importPrefs) { mutableStateOf(importPrefs.getBoolean("sms_dismissed", false)) }
    fun dismissSmsOffer(dismissed: Boolean = true) {
        smsDismissed = dismissed
        importPrefs.edit().putBoolean("sms_dismissed", dismissed).apply()
    }
    var everEnabled by remember { mutableStateOf(SmsImport.everEnabled(context)) }
    DisposableEffect(importPrefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                SmsImport.PREF_EVER_ENABLED -> everEnabled = SmsImport.everEnabled(context)
                SmsImport.PREF_ENABLED -> smsEnabled = SmsImport.allowed(context)
            }
        }
        importPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { importPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val smsPermissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val read = grants[android.Manifest.permission.READ_SMS] == true
        SmsImport.setEnabled(context, read)
        dismissSmsOffer(!read)
        smsEnabled = SmsImport.allowed(context)
        everEnabled = SmsImport.everEnabled(context)
        smsError = !read
        smsMessage = when {
            !read -> "SMS access was not granted. Check Budgify’s permissions in Android Settings."
            grants[android.Manifest.permission.RECEIVE_SMS] != true ->
                "Inbox import is scheduled. Android did not grant live SMS alerts, so Budgify will scan periodically."
            else -> "Inbox import scheduled."
        }
    }
    fun hasSmsPermission(): Boolean = context.checkSelfPermission(android.Manifest.permission.READ_SMS) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED
    var gmailScreen by rememberSaveable { mutableStateOf(false) }
    var appearanceScreen by rememberSaveable { mutableStateOf(false) }
    var settingsScreen by rememberSaveable { mutableStateOf(false) }
    var offerSms by rememberSaveable { mutableStateOf(false) }
    fun changeSms(enabled: Boolean) {
        offerSms = false
        smsError = false
        if (enabled && !hasSmsPermission()) {
            smsPermissions.launch(arrayOf(android.Manifest.permission.READ_SMS, android.Manifest.permission.RECEIVE_SMS))
        } else {
            SmsImport.setEnabled(context, enabled)
            if (enabled) dismissSmsOffer(false)
            smsEnabled = SmsImport.allowed(context)
            everEnabled = SmsImport.everEnabled(context)
            smsMessage = if (enabled) "Inbox scan scheduled." else "SMS import paused."
        }
    }
    val smsRevoked = !smsEnabled && importPrefs.getBoolean(SmsImport.PREF_ENABLED, false)
    var cloudScreen by rememberSaveable { mutableStateOf(false) }
    var signedIn by remember { mutableStateOf(cloud.signedIn) }
    var busy by remember { mutableStateOf(false) }
    var cloudMessage by remember { mutableStateOf("") }
    var cloudError by remember { mutableStateOf(false) }
    var cloudProgress by remember { mutableStateOf("") }
    var useEmail by rememberSaveable { mutableStateOf(false) }
    var usePassword by rememberSaveable { mutableStateOf(false) }
    var createAccount by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var guestDismissed by remember { mutableStateOf(cloud.guestChosen) }
    LaunchedEffect(callback) {
        val uri = callback ?: return@LaunchedEffect
        cloudScreen = true
        busy = true
        cloudError = false
        cloudMessage = ""
        cloudProgress = "Finishing sign-in…"
        try {
            cloud.accept(uri)
            // The account listener replaces this guest composition before any upload.
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            cloudError = true
            cloudMessage = (error as? CloudException)?.message ?: "Sign-in failed. Please try again."
        } finally {
            busy = false
            clearCallback()
        }
    }
    LaunchedEffect(ledger) {
        try {
            val remembered = CategoryMemory.snapshot(context)
            val categorized = ledger.autoCategorizeOtherExpenses(remembered)
            val reconciled = ledger.reconcileTransfersAndDuplicates(remembered)
            if (categorized + reconciled > 0) {
                LedgerJobs.scheduleSync(context)
                if (signedIn) cloud.sync(ledger)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            LedgerJobs.scheduleSync(context)
        }
    }
    LaunchedEffect(resumeTick, signedIn) {
        if (resumeTick == 0) return@LaunchedEffect
        smsEnabled = SmsImport.allowed(context)
        everEnabled = SmsImport.everEnabled(context)
        if (!signedIn || callback != null || busy) return@LaunchedEffect
        try {
            cloud.sync(ledger)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            LedgerJobs.scheduleSync(context)
        }
    }
    var monthKey by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    val month = YearMonth.parse(monthKey)
    val dashboardList = rememberLazyListState()
    val reviewList = rememberLazyListState()
    val rows = remember(all, monthKey) { all.orEmpty().filter { it.day.startsWith(monthKey) } }
    var editor by remember { mutableStateOf<Entry?>(null) }
    var deleting by remember { mutableStateOf<Entry?>(null) }
    var editingBusy by remember { mutableStateOf(false) }
    var editingError by remember { mutableStateOf("") }

    val reducedMotion = rememberSystemReducedMotion(resumeTick)
    val activeRoute = when {
        editor != null -> "editor"
        cloudScreen -> "cloud"
        smsScreen -> "sms"
        gmailScreen && signedIn -> "gmail"
        budgetsScreen -> "budgets"
        appearanceScreen -> "appearance"
        settingsScreen -> "settings"
        !signedIn && !guestDismissed && all == null && !ledgerFailed && callback == null -> "opening"
        !signedIn && !guestDismissed && all?.isEmpty() == true && callback == null -> "welcome"
        else -> "dashboard"
    }
    CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
    AnimatedContent(
        targetState = activeRoute,
        transitionSpec = {
            if (reducedMotion) {
                EnterTransition.None togetherWith ExitTransition.None
            } else if (targetState == "dashboard") {
                (fadeIn(tween(220)) + scaleIn(tween(240), initialScale = 0.97f)) togetherWith
                    (slideOutHorizontally(tween(200)) { it / 6 } + fadeOut(tween(150)))
            } else {
                (slideInHorizontally(tween(240)) { it / 6 } + fadeIn(tween(200))) togetherWith
                    fadeOut(tween(160))
            }
        },
        label = "ScreenRoute"
    ) { route ->
    when (route) {
        "opening" -> Box(Modifier.fillMaxSize())
        "editor" -> {
            val original = editor ?: return@AnimatedContent
            val reviewSourceId = pendingReviewSourceId
            key(original.id) {
                Editor(original, editingBusy, editingError, close = {
                    editor = null
                    pendingReviewSourceId = null
                },
                    delete = { deleting = original }, save = { entry, rememberRule, applyToMatching ->
                        editingBusy = true
                        editingError = ""
                        scope.launch {
                            try {
                                if (reviewSourceId != null) ledger.approveSmsReview(reviewSourceId, entry)
                                else ledger.save(entry)
                                if (rememberRule && entry.kind == "Expense") {
                                    val savedRule = CategoryMemory.remember(context, entry.name, entry.category)
                                    if (applyToMatching && savedRule != null) {
                                        ledger.recategorizeByMerchantKey(savedRule.key, entry.category, excludeId = entry.id)
                                    }
                                }
                                LedgerJobs.scheduleSync(context)
                                if (signedIn) scope.launch {
                                    try {
                                        cloud.sync(ledger)
                                    } catch (cancellation: CancellationException) {
                                        throw cancellation
                                    } catch (_: Exception) {
                                        LedgerJobs.scheduleSync(context)
                                    }
                                }
                                val savedMonth = entry.day.take(7)
                                if (monthKey != savedMonth) dashboardList.requestScrollToItem(0)
                                monthKey = savedMonth
                                editor = null
                                pendingReviewSourceId = null
                            } catch (cancellation: CancellationException) {
                                throw cancellation
                            } catch (_: Exception) {
                                editingError = "Could not save the transaction. Try again."
                            } finally {
                                editingBusy = false
                            }
                        }
                    }, isNew = reviewSourceId != null || original.paise == 0L, allEntries = all.orEmpty())
            }
        }
        "cloud", "welcome" -> ProfileScreen(
            account = cloud, signedIn = signedIn, busy = busy, useEmail = useEmail, email = email,
            message = cloudMessage, error = cloudError, progress = cloudProgress,
            close = { cloudScreen = false }, onEmail = { email = it },
            locked = false,
            welcome = route == "welcome",
            usePassword = usePassword,
            password = password,
            createAccount = createAccount,
            onPassword = { password = it },
            onTogglePasswordMode = {
                usePassword = !usePassword
                if (usePassword) useEmail = false
                createAccount = false
                password = ""
                cloudMessage = ""
                cloudError = false
            },
            onToggleCreateAccount = {
                createAccount = !createAccount
                cloudMessage = ""
                cloudError = false
            },
            onContinueGuest = {
                cloud.guestChosen = true
                guestDismissed = true
            },
            changeMethod = {
                useEmail = !useEmail
                if (useEmail) usePassword = false
                password = ""
                cloudMessage = ""
                cloudError = false
            },
            signOut = {
                busy = true
                cloudProgress = "Signing out…"
                cloudMessage = ""
                scope.launch {
                    try {
                        cloud.signOut()
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Exception) {
                        cloudError = true
                        cloudMessage = "Could not sign out. Try again."
                    } finally {
                        signedIn = cloud.signedIn
                        if (cloud.ledgerLocked) onSignedOut()
                        busy = false
                    }
                }
            },
            primaryAction = {
                busy = true
                cloudMessage = ""
                cloudError = false
                cloudProgress = when {
                    signedIn -> "Syncing ledger…"
                    usePassword && createAccount -> "Creating account…"
                    usePassword -> "Signing in…"
                    useEmail -> "Sending sign-in link…"
                    else -> "Opening Google sign-in…"
                }
                scope.launch {
                    try {
                        when {
                            signedIn -> {
                                cloud.sync(ledger)
                                cloudMessage = "Ledger synced."
                            }
                            usePassword && createAccount -> {
                                val signed = cloud.signUpWithPassword(email, password)
                                password = ""
                                if (signed) {
                                    signedIn = cloud.signedIn
                                    cloudScreen = false
                                    LedgerJobs.scheduleSync(context)
                                } else {
                                    cloudMessage = "Check your email to confirm your account, then sign in."
                                }
                            }
                            usePassword -> {
                                cloud.signInWithPassword(email, password)
                                password = ""
                                signedIn = cloud.signedIn
                                cloudScreen = false
                                LedgerJobs.scheduleSync(context)
                            }
                            useEmail -> {
                                cloud.sendLink(email.trim())
                                cloudMessage = "Open the sign-in link on this phone."
                            }
                            else -> {
                                var fallbackToBrowser = BuildConfig.GOOGLE_CLIENT.isEmpty()
                                if (!fallbackToBrowser) {
                                    try {
                                        cloud.nativeSignIn(context)
                                        signedIn = cloud.signedIn
                                        cloudScreen = false
                                        LedgerJobs.scheduleSync(context)
                                    } catch (cancellation: CancellationException) {
                                        throw cancellation
                                    } catch (_: androidx.credentials.exceptions.GetCredentialCancellationException) {
                                        // User dismissed picker; stay on screen without opening browser.
                                    } catch (_: Exception) {
                                        fallbackToBrowser = true
                                    }
                                }
                                if (fallbackToBrowser) {
                                    val url = cloud.googleSignInUrl()
                                    context.startActivity(Intent(Intent.ACTION_VIEW, url))
                                    cloudMessage = "Finish signing in in your browser."
                                }
                            }
                        }
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (error: Exception) {
                        cloudError = true
                        cloudMessage = (error as? CloudException)?.message
                            ?: "Could not connect. Check your connection and try again."
                    } finally {
                        busy = false
                    }
                }
            }
        )
        "sms" -> SmsScreen(
            enabled = smsEnabled, reviews = smsReviews, reviewFailed = reviewFailed, listState = reviewList,
            examplesBusy = examplesBusy, message = smsMessage, error = smsError,
            close = {
                smsScreen = false
                reviewExamples = null
                reviewingDetail = null
                clearingGroup = null
            },
            retryLoad = {
                reviewFailed = false
                reviewAttempt++
            },
            scan = {
                if (smsEnabled) {
                    LedgerJobs.scheduleImport(context)
                    smsError = false
                    smsMessage = "Inbox scan scheduled."
                } else {
                    offerSms = true
                }
            },
            pause = { changeSms(false) },
            retry = {
                LedgerJobs.scheduleReviewRetry(context)
                smsError = false
                smsMessage = "Review retry scheduled."
            },
            examples = {
                examplesBusy = true
                scope.launch {
                    try {
                        val examples = SmsImport.reviewExamples(context, smsReviews.orEmpty())
                        if (smsScreen) reviewExamples = examples
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Exception) {
                        notice.showSnackbar("Could not load SMS examples. Try again.")
                    } finally {
                        examplesBusy = false
                    }
                }
            },
            inspect = { review ->
                scope.launch {
                    try {
                        val detail = SmsImport.loadReviewDetail(context, review)
                        if (smsScreen) reviewingDetail = detail
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Exception) {
                        notice.showSnackbar("Could not load the SMS message. Try again.")
                    }
                }
            },
            dismiss = { sourceId ->
                scope.launch {
                    try {
                        ledger.dismissSmsReview(sourceId)
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Exception) {
                        notice.showSnackbar("Could not dismiss the alert. Try again.")
                    }
                }
            },
            dismissGroup = { reason, sourceIds ->
                clearingGroup = reason to sourceIds
            },
            notice = notice
        )
        "gmail" -> GmailScreen(cloud) { gmailScreen = false }
        "budgets" -> BudgetsAndTrendsScreen(
            month = month,
            allEntries = all.orEmpty(),
            plan = budgetPlan,
            onPlanChanged = { budgetPlan = it },
            close = { budgetsScreen = false }
        )
        "appearance" -> AppearanceScreen(
            selectedTheme = themeId,
            selectedMode = appearanceMode,
            onSelectTheme = onSelectTheme,
            onSelectMode = onSelectMode,
            close = { appearanceScreen = false }
        )
        "settings" -> SettingsScreen(
            cloud = cloud, ledger = ledger, openGmail = { gmailScreen = true },
            smsEnabled = smsEnabled, signedIn = signedIn, reviewCount = smsReviews?.size ?: 0,
            close = { settingsScreen = false }, changeSms = { if (it) offerSms = true else changeSms(false) },
            openReview = { smsScreen = true }, openCloud = { cloudScreen = true },
            smsMessage = smsMessage, smsError = smsError,
            openAppearance = { appearanceScreen = true },
            appearanceSummary = "${themeId.displayName} · ${appearanceMode.label}",
            openBudgets = { budgetsScreen = true },
            budgetSummary = when {
                budgetPlan.overallPaise > 0L && budgetPlan.categoryPaise.isNotEmpty() ->
                    "${money(budgetPlan.overallPaise)}/mo · ${budgetPlan.categoryPaise.size} categories"
                budgetPlan.overallPaise > 0L -> "${money(budgetPlan.overallPaise)} monthly limit"
                budgetPlan.categoryPaise.isNotEmpty() ->
                    if (budgetPlan.categoryPaise.size == 1) "1 category limit"
                    else "${budgetPlan.categoryPaise.size} category limits"
                else -> "Set monthly and category limits"
            }
        )
        else -> Dashboard(
            month, rows, all == null, ledgerFailed, dashboardList,
            showSmsBanner = !smsEnabled && !smsDismissed && (!everEnabled || smsRevoked),
            smsRevoked = smsRevoked,
            onSmsLater = { dismissSmsOffer() },
            onSmsAction = { offerSms = true },
            changeMonth = { monthKey = it.toString() },
            openSettings = { settingsScreen = true },
            retryLoad = {
                ledgerFailed = false
                ledgerAttempt++
            },
            add = {
                editingError = ""
                pendingReviewSourceId = null
                editor = Entry(name = "", paise = 0, kind = "Expense", category = "Food",
                    day = minOf(LocalDate.now(), month.atEndOfMonth()).toString())
            },
            edit = {
                editingError = ""
                pendingReviewSourceId = null
                editor = it
            },
            allEntries = all.orEmpty(),
            budgetPlan = budgetPlan,
            openBudgets = { budgetsScreen = true }
        )
    }
    }
    }

    fun declineSms() {
        offerSms = false
        dismissSmsOffer()
    }
    if (offerSms && !cloudScreen) LiquidGlassDialog(
        onDismissRequest = ::declineSms,
        title = "Automatically track payments?",
        icon = { FeatureBadge("sms", MaterialTheme.colorScheme.primary) },
        content = {
            Text(
                "Budgify can scan the last 90 days of SMS alerts and watch for new payments. " +
                    "SMS text stays on this phone. Extracted transactions sync to the signed-in account. Pause anytime in Settings.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        actions = {
            TextButton(
                onClick = ::declineSms,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Not now") }
            LiquidActionPill(onClick = { changeSms(true) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Allow SMS access")
            }
        }
    )

    reviewingDetail?.let { detail ->
        LiquidGlassDialog(
            onDismissRequest = { reviewingDetail = null },
            title = detail.review.sender,
            icon = { FeatureBadge("sms", MaterialTheme.colorScheme.primary) },
            content = {
                Text(
                    detail.review.reason ?: "Held for manual review",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = LocalBudgifyPalette.current.glassSubtleFill,
                    border = androidx.compose.foundation.BorderStroke(0.9.dp, LocalBudgifyPalette.current.divider)
                ) {
                    Text(
                        detail.body ?: "Original SMS is no longer available on this phone.",
                        Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (detail.draft.paise > 0) {
                    Text(
                        "Suggested: ${detail.draft.kind} · ${money(detail.draft.paise)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            actions = {
                TextButton(onClick = { reviewingDetail = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Close")
                }
                TextButton(
                    onClick = {
                        val sourceId = detail.review.sourceId
                        reviewingDetail = null
                        scope.launch {
                            try {
                                ledger.dismissSmsReview(sourceId)
                            } catch (cancellation: CancellationException) {
                                throw cancellation
                            } catch (_: Exception) {
                                notice.showSnackbar("Could not dismiss the alert. Try again.")
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Dismiss") }
                LiquidActionPill(
                    onClick = {
                        reviewingDetail = null
                        editingError = ""
                        pendingReviewSourceId = detail.review.sourceId
                        editor = detail.draft
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Add to ledger") }
            }
        )
    }

    clearingGroup?.let { (reason, sourceIds) ->
        LiquidGlassDialog(
            onDismissRequest = { clearingGroup = null },
            title = "Clear ${sourceIds.size} alerts?",
            icon = { FeatureBadge("delete", MaterialTheme.colorScheme.error) },
            content = {
                Text(
                    "All ${sourceIds.size} alerts held for “$reason” will be dismissed without adding transactions.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            actions = {
                TextButton(onClick = { clearingGroup = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Cancel")
                }
                TextButton(
                    onClick = {
                        clearingGroup = null
                        scope.launch {
                            try {
                                ledger.dismissSmsReviews(sourceIds)
                            } catch (cancellation: CancellationException) {
                                throw cancellation
                            } catch (_: Exception) {
                                notice.showSnackbar("Could not clear alerts. Try again.")
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Clear all", color = MaterialTheme.colorScheme.error) }
            }
        )
    }

    reviewExamples?.let { examples ->
        LiquidGlassDialog(
            onDismissRequest = { reviewExamples = null },
            title = "SMS format examples",
            icon = { FeatureBadge("sms", MaterialTheme.colorScheme.primary) },
            content = {
                LazyColumn(Modifier.heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (examples.isEmpty()) item { Text("No examples are available.") }
                    items(examples) { (reason, message) ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(reason, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            },
            actions = {
                TextButton({ reviewExamples = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Close") }
            }
        )
    }
    deleting?.let { entry ->
        LiquidGlassDialog(
            onDismissRequest = { if (!editingBusy) deleting = null },
            title = "Delete transaction?",
            icon = { FeatureBadge("delete", MaterialTheme.colorScheme.error) },
            content = {
                Text(
                    "“${entry.name}” will be removed from the ledger.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            actions = {
                TextButton({ deleting = null }, enabled = !editingBusy, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Cancel")
                }
                TextButton(
                    enabled = !editingBusy,
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = {
                        editingBusy = true
                        scope.launch {
                            try {
                                ledger.remove(entry)
                                LedgerJobs.scheduleSync(context)
                                if (signedIn) scope.launch {
                                    try {
                                        cloud.sync(ledger)
                                    } catch (cancellation: CancellationException) {
                                        throw cancellation
                                    } catch (_: Exception) {
                                        LedgerJobs.scheduleSync(context)
                                    }
                                }
                                editor = null
                            } catch (cancellation: CancellationException) {
                                throw cancellation
                            } catch (_: Exception) {
                                editingError = "Could not delete the transaction. Try again."
                            } finally {
                                deleting = null
                                editingBusy = false
                            }
                        }
                    }
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            }
        )
    }
}
