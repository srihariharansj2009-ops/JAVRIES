package com.example

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.appcheck.configureAppCheck
import com.example.data.cloud.JavriesCloudRepository
import com.example.reminder.ReminderScheduler
import com.example.ui.JavriesScreen
import com.example.ui.JavriesViewModel
import com.example.ui.auth.signOutJavries
import com.example.ui.theme.JavriesTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
    private var incomingBriefingTrigger by mutableStateOf<Pair<Long, String>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Initialize Firebase App Check with launch intent BEFORE Compose UI or ViewModels
        configureAppCheck(this, intent)

        handleBriefingIntent(intent)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()

        setContent {
            JavriesTheme {
                AppContent(
                    incomingBriefing = incomingBriefingTrigger,
                    onConsumeBriefing = { incomingBriefingTrigger = null },
                    onSetBrightness = { pct ->
                        val lp = window.attributes
                        lp.screenBrightness = (pct / 100f).coerceIn(0.05f, 1.0f)
                        window.attributes = lp
                    },
                    decodeScaledBitmap = ::decodeScaledBitmap,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleBriefingIntent(intent)
    }

    private fun handleBriefingIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(ReminderScheduler.EXTRA_INCOMING_BRIEFING, false) == true) {
            val label = intent.getStringExtra(ReminderScheduler.EXTRA_BRIEFING_LABEL)
                ?: "Daily Task Briefing"
            incomingBriefingTrigger = System.currentTimeMillis() to label
        }
    }

    private fun decodeScaledBitmap(uri: Uri): Bitmap? {
        return try {
            val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                    decoder.isMutableRequired = true
                }
            } else {
                contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }
            bitmap?.let { src ->
                val maxSide = 1280
                if (src.width <= maxSide && src.height <= maxSide) src
                else {
                    val ratio = minOf(maxSide.toFloat() / src.width, maxSide.toFloat() / src.height)
                    Bitmap.createScaledBitmap(
                        src,
                        (src.width * ratio).toInt().coerceAtLeast(1),
                        (src.height * ratio).toInt().coerceAtLeast(1),
                        true,
                    )
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}

@Composable
private fun AppContent(
    incomingBriefing: Pair<Long, String>?,
    onConsumeBriefing: () -> Unit,
    onSetBrightness: (Int) -> Unit,
    decodeScaledBitmap: (Uri) -> Bitmap?,
) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val uid = currentUser?.uid.orEmpty()
    val hostKey = uid.ifBlank { "local_guest" }
    key(hostKey) {
        AuthenticatedJavriesHost(
            currentUserId = uid,
            userEmail = currentUser?.email.orEmpty(),
            incomingBriefing = incomingBriefing,
            onConsumeBriefing = onConsumeBriefing,
            onSetBrightness = onSetBrightness,
            decodeScaledBitmap = decodeScaledBitmap,
        )
    }
}

@Composable
private fun AuthenticatedJavriesHost(
    currentUserId: String,
    userEmail: String,
    incomingBriefing: Pair<Long, String>?,
    onConsumeBriefing: () -> Unit,
    onSetBrightness: (Int) -> Unit,
    decodeScaledBitmap: (Uri) -> Bitmap?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: JavriesViewModel = viewModel(
        key = currentUserId.ifBlank { "local_guest" },
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                JavriesViewModel(
                    appContext = app,
                    cloudRepository = JavriesCloudRepository(db),
                    currentUserId = currentUserId,
                    userEmail = userEmail,
                )
            }
        },
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> viewModel.onAppBackground()
                Lifecycle.Event.ON_RESUME -> viewModel.onAppForeground()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.onMicPermissionResult(granted)
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ -> }

    val deviceCredentialLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.onDeviceCredentialUnlocked()
        }
    }

    val visionPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) {
            val bitmap = decodeScaledBitmap(uri)
            if (bitmap != null) {
                viewModel.analyzeSelectedImage(bitmap)
            }
        }
    }

    LaunchedEffect(currentUserId) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            viewModel.onMicPermissionResult(true)
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val notifGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!notifGranted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(incomingBriefing) {
        incomingBriefing?.let { (_, label) ->
            viewModel.triggerIncomingBriefing(label)
            onConsumeBriefing()
        }
    }

    LaunchedEffect(uiState.requestDeviceUnlockTick) {
        if (uiState.requestDeviceUnlockTick > 0) {
            val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            @Suppress("DEPRECATION")
            val confirmIntent = keyguard.createConfirmDeviceCredentialIntent(
                "Unlock JAVRIES Vault",
                "Verify your fingerprint, face, or PIN to access personal memories, tasks, and smart home controls.",
            )
            if (confirmIntent != null) {
                deviceCredentialLauncher.launch(confirmIntent)
            } else {
                // Device has no OS screen lock configured; unlock gracefully.
                viewModel.onDeviceCredentialUnlocked()
            }
        }
    }

    LaunchedEffect(uiState.openVisionPickerTick) {
        if (uiState.openVisionPickerTick > 0) {
            visionPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
    }

    LaunchedEffect(uiState.requestedBrightnessPercent) {
        uiState.requestedBrightnessPercent?.let(onSetBrightness)
    }

    LaunchedEffect(uiState.signOutTick) {
        if (uiState.signOutTick > 0) {
            signOutJavries(credentialManager = credentialManager, scope = scope)
        }
    }

    JavriesScreen(
        state = uiState,
        onOrbTap = {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            } else {
                viewModel.onOrbTapped()
            }
        },
        onOpenLens = viewModel::openLens,
        onDismissLens = viewModel::dismissLens,
        onToggleTask = viewModel::toggleTaskById,
        onDeleteMemory = viewModel::deleteMemoryById,
        onToggleIot = viewModel::toggleIotNode,
        onToggleAllRelays = viewModel::toggleAllRelays,
        onSaveHubUrl = viewModel::setHubBaseUrl,
        onProbeHubNow = viewModel::probeHubNow,
        onAddSchedule = viewModel::scheduleDailyBriefing,
        onToggleSchedule = viewModel::toggleSchedule,
        onDeleteSchedule = viewModel::deleteSchedule,
        onCallMeNow = { viewModel.triggerIncomingBriefing("JAVRIES Live Briefing") },
        onAnswerBriefing = viewModel::answerIncomingBriefing,
        onDeclineBriefing = viewModel::dismissIncomingBriefing,
        onLockVault = viewModel::lockVault,
        onUnlockVault = viewModel::requestDeviceCredentialUnlock,
        onOpenSecuritySettings = viewModel::openSecuritySettings,
        onChatInputChanged = viewModel::onChatInputChanged,
        onSendChat = viewModel::submitChatMessage,
        onSetChatMode = viewModel::setChatMode,
        onToggleLanguage = viewModel::toggleLanguage,
        onStopSpeaking = viewModel::stopSpeaking,
        onNewChat = viewModel::clearChat,
        onRegenerate = viewModel::regenerateLastResponse,
        onToggleVoiceReplies = viewModel::toggleVoiceReplies,
        onSpeakMessage = viewModel::speakMessage,
        onOpenVisionPicker = viewModel::triggerVisionPicker,
    )
}
