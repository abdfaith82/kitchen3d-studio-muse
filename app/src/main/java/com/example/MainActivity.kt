package com.example

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Architecture
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.core.ai.configureAppCheck
import com.example.core.i18n.AppLocaleSwitcher
import com.example.core.auth.GuestAuthPolicy
import com.example.core.auth.GuestSession
import com.example.di.AppContainer
import com.example.core.interaction.BackPressAction
import com.example.core.interaction.BackPressPolicy
import com.example.presentation.ui.KitchenStudioScreen
import com.example.presentation.viewmodel.KitchenEditorViewModel
import com.example.ui.theme.MyApplicationTheme
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

fun Context.findActivity(): Activity {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    throw IllegalStateException("Credentials must be requested from an Activity context.")
}

fun observeAuthState(auth: FirebaseAuth): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        trySend(firebaseAuth.currentUser)
    }
    auth.addAuthStateListener(listener)
    awaitClose { auth.removeAuthStateListener(listener) }
}

/** True when a real Google OAuth web client ID is configured. */
private fun isWebClientIdConfigured(id: String): Boolean =
    id.isNotBlank() && id != "not-configured"

suspend fun attemptAutoSignIn(activityContext: Context, auth: FirebaseAuth): Result<FirebaseUser?> {
    if (auth.currentUser != null) return Result.success(auth.currentUser)
    // No google-services.json in the repo: the web client ID comes from
    // BuildConfig (DEFAULT_WEB_CLIENT_ID in .env). Not configured = skip silently.
    val webClientId = BuildConfig.DEFAULT_WEB_CLIENT_ID
    if (!isWebClientIdConfigured(webClientId)) return Result.success(null)
    val credentialManager = CredentialManager.create(activityContext)

    val googleIdOption = GetGoogleIdOption.Builder()
        .setServerClientId(webClientId)
        .setFilterByAuthorizedAccounts(true)
        .setAutoSelectEnabled(true)
        .build()

    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()

    return try {
        val result = credentialManager.getCredential(activityContext, request)
        val credential = result.credential
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
            val firebaseCredential = GoogleAuthProvider.getCredential(googleIdTokenCredential.idToken, null)
            val authResult = auth.signInWithCredential(firebaseCredential).await()
            Result.success(authResult.user)
        } else {
            Result.success(null)
        }
    } catch (_: NoCredentialException) {
        Result.success(null)
    } catch (_: GetCredentialCancellationException) {
        Result.success(null)
    } catch (e: GetCredentialException) {
        Log.w("Auth", "Auto sign-in skipped: ${e.message}")
        Result.success(null)
    } catch (e: Exception) {
        Result.failure(e)
    }
}

suspend fun signInWithGoogleButton(activityContext: Context, auth: FirebaseAuth): Result<FirebaseUser> {
    // No google-services.json in the repo: the web client ID comes from
    // BuildConfig (DEFAULT_WEB_CLIENT_ID in .env). Not configured = clear error.
    val webClientId = BuildConfig.DEFAULT_WEB_CLIENT_ID
    if (!isWebClientIdConfigured(webClientId)) {
        return Result.failure(
            IllegalStateException("Google sign-in is not configured: add DEFAULT_WEB_CLIENT_ID to .env")
        )
    }
    val credentialManager = CredentialManager.create(activityContext)

    val signInWithGoogleOption = GetSignInWithGoogleOption.Builder(webClientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInWithGoogleOption)
        .build()

    return try {
        val result = credentialManager.getCredential(activityContext, request)
        val credential = result.credential
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
            val firebaseCredential = GoogleAuthProvider.getCredential(googleIdTokenCredential.idToken, null)
            val authResult = auth.signInWithCredential(firebaseCredential).await()
            Result.success(authResult.user!!)
        } else {
            Result.failure(IllegalStateException("نوع بيانات اعتماد غير مدعوم"))
        }
    } catch (e: GetCredentialCancellationException) {
        Result.failure(e)
    } catch (e: Exception) {
        Result.failure(e)
    }
}

suspend fun signOutUser(context: Context, auth: FirebaseAuth) {
    auth.signOut()
    try {
        CredentialManager.create(context.applicationContext)
            .clearCredentialState(ClearCredentialStateRequest())
    } catch (e: Exception) {
        Log.w("Auth", "Failed to clear credential state", e)
    }
}

class MainActivity : ComponentActivity() {

    // Slice 9 (v2.0 Phase A) — manual DI: one container owns the Room
    // database, repository and settings singletons; the ViewModel is built
    // from them via its factory instead of its default constructor params.
    private val appContainer: AppContainer by lazy { AppContainer(application) }
    private val editorViewModel: KitchenEditorViewModel by viewModels {
        appContainer.editorViewModelFactory()
    }

    // Phase D Slice 3 — apply the persisted language BEFORE any UI is
    // shown, so a restart keeps the chosen language (not the device
    // locale). The DataStore read is a single tiny local file read; any
    // failure falls back to Arabic inside AppLocaleSwitcher.
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(
            AppLocaleSwitcher.wrap(newBase, AppLocaleSwitcher.readPersistedLanguage(newBase))
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before any UI or Firebase operations
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    KitchenAppRoot(viewModel = editorViewModel)
                }
            }
        }
    }
}

@Composable
fun KitchenAppRoot(viewModel: KitchenEditorViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth = remember {
        try {
            FirebaseAuth.getInstance()
        } catch (_: Exception) {
            null
        }
    }

    val currentUser by remember(auth) {
        auth?.let { observeAuthState(it) } ?: kotlinx.coroutines.flow.flowOf(null)
    }.collectAsState(initial = auth?.currentUser)

    var isCheckingSilentAuth by remember { mutableStateOf(auth?.currentUser == null) }
    var authErrorMessage by remember { mutableStateOf<String?>(null) }
    var isSigningIn by remember { mutableStateOf(false) }
    var showExitConfirm by remember { mutableStateOf(false) }
    val studioState by viewModel.uiState.collectAsState()

    // Phase D Slice 3 — runtime locale switch: the ViewModel raises the
    // one-shot request only after the new language is persisted. Clear it
    // FIRST, then recreate: the Activity-scoped ViewModel (and its
    // Room-backed project) survives the recreation, and attachBaseContext
    // re-applies the persisted language so resources re-resolve. The
    // Global Studio dialog reopens afterwards (activeDialog lives in the
    // ViewModel) in the new language.
    val localeRecreateRequest = studioState.localeRecreateRequest
    LaunchedEffect(localeRecreateRequest) {
        if (localeRecreateRequest != null) {
            viewModel.consumeLocaleRecreateRequest()
            context.findActivity().recreate()
        }
    }

    // v1.4 — the system back button never exits the app silently (the #1
    // complaint from the videos: one accidental back press lost the session).
    // Priority: close an open dialog → clear the selection → exit clean
    // canvas → only then ask "هل تريد الخروج؟" with an explicit choice.
    BackHandler {
        when (
            BackPressPolicy.nextAction(
                hasOpenDialog = studioState.activeDialog != null,
                hasSelection = studioState.selectedElementIds.isNotEmpty(),
                isCleanCanvasMode = studioState.isCleanCanvasMode
            )
        ) {
            BackPressAction.CLOSE_DIALOG -> viewModel.openDialog(null)
            BackPressAction.CLEAR_SELECTION -> viewModel.clearSelection()
            BackPressAction.EXIT_CLEAN_CANVAS -> viewModel.toggleCleanCanvasMode()
            BackPressAction.ASK_EXIT -> showExitConfirm = true
        }
    }

    // Guest Mode v1.3 — remembered from SharedPreferences: a returning
    // guest goes straight into the studio, no gate, no account.
    val initialGuest = remember { GuestSession.load(context) }
    var isGuest by remember { mutableStateOf(initialGuest.isGuest) }
    var guestId by remember { mutableStateOf(initialGuest.guestId) }

    LaunchedEffect(auth) {
        // A guest never needs silent Google sign-in: skip it entirely.
        if (isGuest) {
            isCheckingSilentAuth = false
        } else if (auth != null && auth.currentUser == null) {
            try {
                attemptAutoSignIn(context.findActivity(), auth)
            } catch (_: Exception) {
            } finally {
                isCheckingSilentAuth = false
            }
        } else {
            isCheckingSilentAuth = false
        }
    }

    LaunchedEffect(currentUser?.uid) {
        viewModel.bindAuthenticatedUser(
            uid = currentUser?.uid,
            displayName = currentUser?.displayName,
            email = currentUser?.email
        )
    }

    // Keep the ViewModel's guest flag in sync (drives the guest chip in the studio).
    LaunchedEffect(isGuest, guestId) {
        if (isGuest) viewModel.enterGuestMode(guestId)
    }

    /** Leaving the studio back to the gate — from guest mode or a Google account. */
    fun leaveStudio() {
        if (isGuest) {
            GuestSession.exitGuest(context)
            viewModel.exitGuestMode()
            isGuest = false
        }
        scope.launch {
            auth?.let { signOutUser(context, it) }
        }
    }

    val user = currentUser
    if (user != null || isGuest) {
        key(user?.uid ?: "guest_${guestId ?: "local"}") {
            KitchenStudioScreen(
                viewModel = viewModel,
                onSignOut = { leaveStudio() },
                onUpgradeToAccount = { leaveStudio() }
            )
        }
    } else {
        GoogleAuthGateScreen(
            isLoading = isCheckingSilentAuth || isSigningIn,
            errorMessage = authErrorMessage,
            onSignInClick = {
                if (auth == null) return@GoogleAuthGateScreen
                scope.launch {
                    isSigningIn = true
                    authErrorMessage = null
                    val res = signInWithGoogleButton(context.findActivity(), auth)
                    isSigningIn = false
                    res.onFailure { err ->
                        if (err !is GetCredentialCancellationException) {
                            authErrorMessage = err.localizedMessage ?: "تعذر تسجيل الدخول عبر Google، يرجى المحاولة مرة أخرى."
                        }
                    }
                }
            },
            onGuestClick = {
                val session = GuestSession.enterGuest(context)
                guestId = session.guestId
                isGuest = true
            }
        )
    }

    // Exit warning dialog (v1.4): the back button never exits silently.
    if (showExitConfirm) {
        AlertDialog(
            onDismissRequest = { showExitConfirm = false },
            title = { Text("هل تريد الخروج من التطبيق؟", fontWeight = FontWeight.Bold) },
            text = { Text("سيتم حفظ مشروعك تلقائياً قبل الخروج، ويمكنك العودة إليه لاحقاً.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showExitConfirm = false
                        viewModel.triggerLifecycleAutoSave()
                        (context as? Activity)?.finish()
                    }
                ) { Text("خروج", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showExitConfirm = false }) { Text("إلغاء") }
            },
            modifier = Modifier.testTag("exit_confirm_dialog")
        )
    }
}

@Composable
fun GoogleAuthGateScreen(
    isLoading: Boolean,
    errorMessage: String?,
    onSignInClick: () -> Unit,
    onGuestClick: () -> Unit = {}
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF020617),
                        Color(0xFF0F172A),
                        Color(0xFF1E293B)
                    )
                )
            )
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A).copy(alpha = 0.95f)),
            border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .testTag("google_auth_gate_card")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF0284C7).copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Architecture,
                        contentDescription = null,
                        tint = Color(0xFF38BDF8),
                        modifier = Modifier.size(40.dp)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "مصمم المطابخ الاحترافي 3D & CAD",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 21.sp,
                    color = Color.White,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "سجّل الدخول بحساب Google لحفظ تصاميم المطابخ ومكوناتها سحابياً في Firestore، واسترجاعها وتعديلها مع حساب التكلفة التلقائي والرسوم البيانية.",
                    fontSize = 13.sp,
                    color = Color(0xFF94A3B8),
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(20.dp))

                // Feature highlights
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF1E293B), RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AuthFeatureRow(
                        icon = Icons.Default.CloudDone,
                        tint = Color(0xFF38BDF8),
                        text = "حفظ واسترجاع تصاميم المطابخ ومكوناتها عبر حساب Google في Firestore"
                    )
                    AuthFeatureRow(
                        icon = Icons.Default.PieChart,
                        tint = Color(0xFF10B981),
                        text = "حساب التكلفة الإجمالية تلقائياً ورسوم بيانية لتوزيع المواد والعمالة والإكسسوارات"
                    )
                    AuthFeatureRow(
                        icon = Icons.Default.ViewInAr,
                        tint = Color(0xFFF59E0B),
                        text = "سحب وإفلات على شبكة 2D ومعاينة 3D واقعية مع تنبيهات التصادم باللون الأحمر"
                    )
                }

                if (errorMessage != null) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF7F1D1D).copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, Color(0xFFEF4444)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorMessage,
                            color = Color(0xFFFCA5A5),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))

                Button(
                    onClick = onSignInClick,
                    enabled = !isLoading,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("google_sign_in_button")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "جاري التحقق من حساب Google...",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = Color.White
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "تسجيل الدخول باستخدام حساب Google",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = Color.White
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "أو",
                    color = Color(0xFF94A3B8),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(12.dp))

                // Guest Mode v1.3 — enter with no account. Local only:
                // no cloud sync, no restore from another device.
                OutlinedButton(
                    onClick = onGuestClick,
                    enabled = !isLoading,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF34D399)),
                    border = BorderStroke(1.dp, Color(0xFF10B981)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("guest_sign_in_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Person,
                        contentDescription = null,
                        tint = Color(0xFF34D399),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "الدخول كضيف — بدون حساب",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = Color(0xFF34D399)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = GuestAuthPolicy.guestLimitsAr(),
                    fontSize = 12.sp,
                    color = Color(0xFF94A3B8),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun AuthFeatureRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    text: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Text(text = text, color = Color(0xFFE2E8F0), fontSize = 12.sp)
    }
}
