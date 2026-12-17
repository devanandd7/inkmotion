package com.primadex.drawingandstory

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.primadex.drawingandstory.auth.InkMotionAuthSheet
import com.primadex.drawingandstory.auth.InkMotionFilePermissionDialog
import com.primadex.drawingandstory.auth.InkMotionLegalPrefs
import com.primadex.drawingandstory.auth.InkMotionProfileSheet
import com.primadex.drawingandstory.auth.InkMotionSubscriptionSheet
import com.primadex.drawingandstory.auth.InkMotionTermsConsentDialog
import com.primadex.drawingandstory.auth.SupabaseAuthManager
import com.primadex.drawingandstory.onboarding.InkMotionCoachMarkOverlay
import com.primadex.drawingandstory.onboarding.tourTarget
import com.primadex.drawingandstory.export.ExportViewModel
import com.primadex.drawingandstory.export.ItemPreviewRenderer
import com.primadex.drawingandstory.export.PiperVoice
import com.primadex.drawingandstory.story.AI_MODELS
import com.primadex.drawingandstory.story.ChatEntry
import com.primadex.drawingandstory.story.ChatVideoCard
import com.primadex.drawingandstory.story.CreationRecord
import com.primadex.drawingandstory.story.DemoPreset
import com.primadex.drawingandstory.story.DurationPreset
import com.primadex.drawingandstory.story.InputMode
import com.primadex.drawingandstory.story.LocalModelState
import com.primadex.drawingandstory.story.LocalModelStatus
import com.primadex.drawingandstory.story.Story
import com.primadex.drawingandstory.story.StoryItem
import com.primadex.drawingandstory.story.StoryboardViewModel
import com.primadex.drawingandstory.story.allowedDurationsForModel
import com.primadex.drawingandstory.story.estimatedStoryDurationUs
import com.primadex.drawingandstory.story.targetSpecFor
import com.primadex.drawingandstory.telemetry.InkMotionTelemetry
import com.primadex.drawingandstory.telemetry.MonthlyTelemetryWorker
import com.primadex.drawingandstory.ui.WhiteboardMiniGame
import com.primadex.drawingandstory.ui.theme.DrawingAndStoryTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SupabaseAuthManager.handleOAuthRedirect(this, intent)
        enableEdgeToEdge()
        setContent {
            DrawingAndStoryTheme(darkTheme = true) {
                InkMotionGeminiApp()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        SupabaseAuthManager.handleOAuthRedirect(this, intent)
    }
}

private val BgBlack = Color(0xFF000000)
private val SurfacePill = Color(0xFF1E1F22)
private val SurfaceCard = Color(0xFF141518)
private val SheetBg = Color(0xFF1A1B1E)
private val BorderSubtle = Color(0xFF2B2D33)
private val TextMain = Color(0xFFF3F4F6)
private val TextMuted = Color(0xFF9CA3AF)
private val AccentSky = Color(0xFF38BDF8)

/**
 * Explicit, deterministic startup gate:
 * Terms consent -> File/media permissions -> Main app (with in-UI coach-mark tour on first run).
 * Every transition is derived from persisted prefs (no implicit/hidden state).
 */
private enum class StartupGateStage { TERMS, PERMISSIONS, READY }

private fun resolveStartupStage(context: Context): StartupGateStage = when {
    !InkMotionLegalPrefs.isTermsAccepted(context) -> StartupGateStage.TERMS
    !InkMotionLegalPrefs.hasShownFilePermissionPrompt(context) && !InkMotionLegalPrefs.hasMediaAccess(context) ->
        StartupGateStage.PERMISSIONS
    else -> StartupGateStage.READY
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InkMotionGeminiApp() {
    val storyboardVm: StoryboardViewModel = viewModel()
    val exportVm: ExportViewModel = viewModel()
    val storyState by storyboardVm.state.collectAsState()
    val localModelState by storyboardVm.localModelState.collectAsState()
    val exportState by exportVm.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // ---- Startup gate: Terms -> Permissions -> Main app ----
    var startupStage by remember { mutableStateOf(resolveStartupStage(context)) }
    // In-UI coach-mark tour state + real UI element bounds registry
    val tourTargets = remember { mutableStateMapOf<String, Rect>() }
    var showCoachTour by rememberSaveable {
        mutableStateOf(!InkMotionLegalPrefs.isOnboardingSeen(context))
    }
    val startupPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        startupStage = resolveStartupStage(context)
    }

    if (startupStage != StartupGateStage.READY) {
        when (startupStage) {
            StartupGateStage.TERMS -> InkMotionTermsConsentDialog(
                onAccepted = { startupStage = resolveStartupStage(context) }
            )
            StartupGateStage.PERMISSIONS -> InkMotionFilePermissionDialog(
                onAllowClick = {
                    InkMotionLegalPrefs.markFilePermissionPromptShown(context)
                    runCatching {
                        startupPermissionLauncher.launch(InkMotionLegalPrefs.mediaPermissionsToRequest())
                    }.onFailure {
                        startupStage = resolveStartupStage(context)
                    }
                },
                onSkipClick = {
                    InkMotionLegalPrefs.markFilePermissionPromptShown(context)
                    startupStage = resolveStartupStage(context)
                }
            )
            StartupGateStage.READY -> Unit
        }
        return
    }

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    var drawerTab by rememberSaveable { mutableStateOf(0) }
    var showPlusSheet by rememberSaveable { mutableStateOf(false) }
    var showAuthSheet by rememberSaveable { mutableStateOf(false) }
    var showProfileSheet by rememberSaveable { mutableStateOf(false) }
    var showSubscriptionSheet by rememberSaveable { mutableStateOf(false) }
    var manualPaywallMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var inspectStory by remember { mutableStateOf<Story?>(null) }
    var editingEntry by remember { mutableStateOf<ChatEntry?>(null) }
    var editingDraft by remember { mutableStateOf("") }
    var showDemoMenu by remember { mutableStateOf(false) }
    var showPillModelMenu by remember { mutableStateOf(false) }
    var inputText by rememberSaveable { mutableStateOf("") }
    var exportingCardId by remember { mutableStateOf<Long?>(null) }

    val authState by SupabaseAuthManager.state.collectAsStateWithLifecycle()
    val signedInUser = authState.user
    val supabaseConfigured = authState.isConfigured
    val hasDeepSeekAccess = authState.isAdmin ||
        (authState.wallet?.secondsBalance ?: 0L) >= authState.minVideoChargeSeconds

    LaunchedEffect(storyState.paywallReason) {
        if (storyState.paywallReason != null) {
            showSubscriptionSheet = true
        }
    }

    var lastSyncedSupabaseUid by remember { mutableStateOf<String?>(null) }
    // Sync wallet only when the signed-in user actually changes.
    // (Earlier this keyed on isLoading/pendingQueue too, which could race with
    //  local balance updates after generation and overwrite them with stale data.)
    LaunchedEffect(signedInUser?.id) {
        val u = signedInUser
        if (u != null) {
            lastSyncedSupabaseUid = u.id
            if (showAuthSheet) showAuthSheet = false
            SupabaseAuthManager.syncAccountAndWallet(context)
        } else {
            lastSyncedSupabaseUid = null
        }
    }
    LaunchedEffect(signedInUser?.id, storyState.pendingQueue.size, storyState.isLoading) {
        if (signedInUser != null && storyState.pendingQueue.isNotEmpty() && !storyState.isLoading) {
            storyboardVm.flushPendingQueue()
        }
    }

    fun submitWithAuthGate(
        prompt: String,
        editUserEntryId: Long? = null,
        retryEntry: ChatEntry? = null,
        convertEntry: ChatEntry? = null
    ) {
        if (supabaseConfigured && signedInUser == null) {
            storyboardVm.queuePendingQuery(
                topicOrScript = prompt,
                editUserEntryId = editUserEntryId,
                retryEntryId = retryEntry?.id,
                convertEntryId = convertEntry?.id
            )
            showAuthSheet = true
            Toast.makeText(context, "Sign in / Sign up to run your query automatically", Toast.LENGTH_SHORT).show()
            return
        }
        if (storyState.selectedModel != "gemma4-e2b-local" && !hasDeepSeekAccess) {
            manualPaywallMessage = "DeepSeek Flash is locked. Buy a Pro Video Pack (₹49 / 15m, ₹99 / 35m, ₹149 / 1hr) or switch to free offline Gemma 4 E2B."
            showSubscriptionSheet = true
            return
        }
        when {
            retryEntry != null -> storyboardVm.retryEntry(retryEntry)
            convertEntry != null -> storyboardVm.convertTextToVideo(convertEntry)
            editUserEntryId != null -> storyboardVm.editAndRegenerate(editUserEntryId, prompt)
            else -> storyboardVm.sendMessage(prompt)
        }
    }

    fun copyToClipboard(text: String) {
        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cb?.setPrimaryClip(ClipData.newPlainText("InkMotion", text))
        InkMotionTelemetry.trackActivity("query_copied", "len=${text.length}")
        Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(Unit) {
        exportVm.initTts(context)
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            storyboardVm.attachFile(uri)
        }
    }

    val modelFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            storyboardVm.importLocalModel(uri)
        }
    }

    val voiceRecognizer = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (spoken.isNotBlank()) {
                inputText = if (inputText.isBlank()) spoken else "$inputText $spoken"
            }
        }
    }

    fun launchSpeechInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (storyState.selectedVoice.language.code == "hi") "hi-IN" else "en-US")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak topic or script...")
        }
        runCatching { voiceRecognizer.launch(intent) }.onFailure {
            Toast.makeText(context, "Voice input unavailable on this device", Toast.LENGTH_SHORT).show()
        }
    }

    fun triggerExport(story: Story, entryId: Long, voice: PiperVoice, openShareAfter: Boolean) {
        storyboardVm.unloadLocalModel()
        exportingCardId = entryId
        exportVm.exportStory(context, story, voice, 1.0f) { ok ->
            exportingCardId = null
            if (ok) {
                val uri = exportVm.state.value.videoUri
                if (openShareAfter && uri != null) {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "video/mp4"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { context.startActivity(Intent.createChooser(shareIntent, "Share Whiteboard Video")) }
                } else {
                    val label = exportVm.state.value.savedGalleryLabel ?: "Movies/InkMotion"
                    Toast.makeText(context, "Saved to $label", Toast.LENGTH_LONG).show()
                }
            } else {
                Toast.makeText(context, exportVm.state.value.error ?: "Export failed", Toast.LENGTH_LONG).show()
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = SheetBg,
                drawerContentColor = TextMain,
                modifier = Modifier.width(300.dp)
            ) {
                Column(modifier = Modifier.fillMaxHeight().padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("InkMotion History", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextMain)
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = SurfacePill,
                            modifier = Modifier.clickable {
                                storyboardVm.startNewChat()
                                scope.launch { drawerState.close() }
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.EditNote, contentDescription = null, tint = AccentSky, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("New", fontSize = 12.sp, color = TextMain, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    // 2-tab switcher: Chats | Creations
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(SurfaceCard)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(
                            0 to "Chats (${storyState.sessions.size})",
                            1 to "Creations (${storyState.creations.size})"
                        ).forEach { (idx, label) ->
                            val active = drawerTab == idx
                            Surface(
                                shape = RoundedCornerShape(9.dp),
                                color = if (active) Color(0xFF2563EB) else Color.Transparent,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { drawerTab = idx }
                            ) {
                                Text(
                                    text = label,
                                    color = if (active) Color.White else TextMuted,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 7.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = BorderSubtle, modifier = Modifier.padding(vertical = 8.dp))

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        if (drawerTab == 0) {
                        if (storyState.sessions.isEmpty()) {
                            Text(
                                "Your chats and whiteboard video threads will be saved locally here.",
                                color = TextMuted,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(12.dp)
                            )
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(storyState.sessions, key = { it.id }) { session ->
                                    val selected = session.id == storyState.sessionId
                                    NavigationDrawerItem(
                                        label = {
                                            Text(
                                                text = session.title,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                fontSize = 13.sp
                                            )
                                        },
                                        selected = selected,
                                        onClick = {
                                            storyboardVm.loadSession(session)
                                            scope.launch { drawerState.close() }
                                        },
                                        badge = {
                                            IconButton(
                                                onClick = { storyboardVm.deleteSession(session.id) },
                                                modifier = Modifier.size(24.dp)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Delete",
                                                    tint = TextMuted,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        },
                                        colors = NavigationDrawerItemDefaults.colors(
                                            selectedContainerColor = SurfacePill,
                                            unselectedContainerColor = Color.Transparent,
                                            selectedTextColor = TextMain,
                                            unselectedTextColor = TextMuted
                                        )
                                    )
                                }
                            }
                        }
                    } else {
                        if (storyState.creations.isEmpty()) {
                            Text(
                                "Generated whiteboard videos will appear here in your Creations gallery.",
                                color = TextMuted,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(12.dp)
                            )
                        } else {
                            val dateFmt = remember { SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()) }
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(storyState.creations, key = { it.id }) { creation ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = SurfaceCard,
                                        border = BorderStroke(1.dp, BorderSubtle),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                storyboardVm.openCreation(creation)
                                                scope.launch { drawerState.close() }
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = Color(0xFF1D4ED8).copy(alpha = 0.2f),
                                                modifier = Modifier.size(36.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        Icons.Rounded.VideoLibrary,
                                                        contentDescription = null,
                                                        tint = AccentSky,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = creation.title,
                                                    color = TextMain,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${creation.story.scenes.size} scenes • ${creation.modelLabel} • ${dateFmt.format(Date(creation.createdAtMs))}",
                                                    color = TextMuted,
                                                    fontSize = 10.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            IconButton(
                                                onClick = { storyboardVm.deleteCreation(creation.id) },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Delete Creation",
                                                    tint = TextMuted,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    }

                    // Bottom-pinned User Profile (Supabase Auth)
                    HorizontalDivider(color = BorderSubtle, modifier = Modifier.padding(vertical = 8.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = SurfaceCard,
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                scope.launch { drawerState.close() }
                                if (signedInUser != null) showProfileSheet = true else showAuthSheet = true
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (signedInUser != null) {
                                val initials = (signedInUser.fullName ?: signedInUser.email ?: "IM")
                                    .trim()
                                    .split(" ")
                                    .filter { it.isNotBlank() }
                                    .take(2)
                                    .joinToString("") { it.first().uppercaseChar().toString() }
                                    .ifBlank { "IM" }
                                Surface(
                                    shape = CircleShape,
                                    color = AccentSky.copy(alpha = 0.2f),
                                    border = BorderStroke(1.dp, AccentSky.copy(alpha = 0.5f)),
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(initials, color = AccentSky, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    val fullName = signedInUser.fullName?.ifBlank { null } ?: "InkMotion Creator"
                                    val creditsLabel = when {
                                        authState.isAdmin -> "Admin Unlimited ∞"
                                        authState.wallet != null -> "${SupabaseAuthManager.formatDurationDisplay(authState.wallet!!.secondsBalance)} left"
                                        else -> signedInUser.email ?: signedInUser.id
                                    }
                                    Text(
                                        text = fullName,
                                        color = TextMain,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = creditsLabel,
                                        color = TextMuted,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            SupabaseAuthManager.signOut()
                                        }
                                    },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.Logout,
                                        contentDescription = "Sign out",
                                        tint = TextMuted,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            } else {
                                Surface(
                                    shape = CircleShape,
                                    color = SurfacePill,
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.Rounded.AccountCircle,
                                            contentDescription = "User Profile",
                                            tint = AccentSky,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Sign in / Sign up",
                                        color = TextMain,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = if (supabaseConfigured) "Sync Pro minutes & DeepSeek" else "Guest mode • Setup Supabase",
                                        color = TextMuted,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(BgBlack)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 1. TOP BAR (Clean App Name only on left, no AI model label next to InkMotion)
            val currentModel = AI_MODELS.firstOrNull { it.id == storyState.selectedModel } ?: AI_MODELS.first()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 820.dp)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { scope.launch { drawerState.open() } },
                    modifier = Modifier.tourTarget("menu", tourTargets)
                ) {
                    Icon(Icons.Rounded.Menu, contentDescription = "History", tint = TextMain)
                }

                Text(
                    text = "InkMotion",
                    color = TextMain,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
                )

                Spacer(Modifier.weight(1f))

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = SurfacePill,
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier
                        .tourTarget("wallet", tourTargets)
                        .padding(end = 6.dp)
                        .clickable {
                            when {
                                signedInUser == null -> showAuthSheet = true
                                authState.isAdmin || (authState.wallet?.secondsBalance ?: 0L) > 0L -> showProfileSheet = true
                                else -> showSubscriptionSheet = true
                            }
                        }
                ) {
                    Text(
                        text = when {
                            signedInUser == null -> "Sign In"
                            authState.isAdmin -> "ADMIN ∞"
                            (authState.wallet?.secondsBalance ?: 0L) > 0L ->
                                SupabaseAuthManager.formatDurationDisplay(authState.wallet!!.secondsBalance)
                            else -> "Pro Plans"
                        },
                        color = when {
                            signedInUser == null -> AccentSky
                            authState.isAdmin || (authState.wallet?.secondsBalance ?: 0L) > 0L -> Color(0xFFFBBF24)
                            else -> AccentSky
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }

                Box {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = SurfacePill,
                        modifier = Modifier.clickable { showDemoMenu = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Demos",
                                color = TextMain,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = TextMuted, modifier = Modifier.size(16.dp))
                        }
                    }

                    DropdownMenu(
                        expanded = showDemoMenu,
                        onDismissRequest = { showDemoMenu = false },
                        containerColor = SheetBg
                    ) {
                        DemoPreset.entries.forEach { preset ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(preset.title, color = TextMain, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                        Text(preset.subtitle, color = TextMuted, fontSize = 11.sp)
                                    }
                                },
                                onClick = {
                                    showDemoMenu = false
                                    storyboardVm.loadDemoStory(preset)
                                }
                            )
                        }
                    }
                }

                IconButton(onClick = { storyboardVm.startNewChat() }) {
                    Icon(Icons.Rounded.EditNote, contentDescription = "New Chat", tint = TextMain)
                }
            }

            // 2. MAIN BODY: Welcome Screen (Screenshot 2) OR Chat Stream with Video Cards (Screenshot 4 & 5)
            val listState = rememberLazyListState()
            LaunchedEffect(storyState.chatFeed.size, storyState.isLoading) {
                if (storyState.chatFeed.isNotEmpty()) {
                    listState.animateScrollToItem(storyState.chatFeed.lastIndex)
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 780.dp)
            ) {
                if (storyState.chatFeed.isEmpty() && !storyState.isLoading) {
                    GeminiWelcomeScreen(
                        onPickTopic = { topic -> submitWithAuthGate(topic) },
                        onPickDemo = { preset -> storyboardVm.loadDemoStory(preset) }
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        items(storyState.chatFeed, key = { it.id }) { entry ->
                            if (entry.isUser) {
                                UserPromptItem(
                                    entry = entry,
                                    onCopy = { copyToClipboard(entry.text) },
                                    onEdit = {
                                        editingEntry = entry
                                        editingDraft = entry.text
                                    }
                                )
                            } else {
                                AssistantVideoResponseItem(
                                    entry = entry,
                                    defaultVoice = storyState.selectedVoice,
                                    speedMultiplier = storyState.speedMultiplier,
                                    initialMuted = storyState.autoPlayMuted,
                                    isLatestStory = entry.story != null && entry.story == storyState.currentStory,
                                    isExportingThis = exportState.isExporting && exportingCardId == entry.id,
                                    exportMessage = exportState.progressMessage,
                                    onInspectScenes = { st -> inspectStory = st },
                                    onDownload = { st, v -> triggerExport(st, entry.id, v, openShareAfter = false) },
                                    onShare = { st, v -> triggerExport(st, entry.id, v, openShareAfter = true) },
                                    onCopy = { copyToClipboard(entry.text) },
                                    onRetry = {
                                        submitWithAuthGate(
                                            prompt = entry.sourcePrompt ?: entry.text,
                                            retryEntry = entry
                                        )
                                    },
                                    onCreateVideo = {
                                        submitWithAuthGate(
                                            prompt = entry.sourcePrompt ?: entry.text,
                                            convertEntry = entry
                                        )
                                    }
                                )
                            }
                        }

                        // Generating state: Whiteboard Mini-Game for video OR sleek thinking row for chat!
                        if (storyState.isLoading) {
                            item(key = "generating_minigame") {
                                if (storyState.isGeneratingVideo) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = "Creating your whiteboard video...",
                                            color = TextMain,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(16f / 9f)
                                                .clip(RoundedCornerShape(18.dp))
                                        ) {
                                            WhiteboardMiniGame(statusText = storyState.loadingStatus)
                                        }
                                    }
                                } else {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = SurfaceCard,
                                        border = BorderStroke(1.dp, BorderSubtle)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                color = AccentSky,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = storyState.loadingStatus.ifBlank { "Thinking..." },
                                                color = TextMain,
                                                fontSize = 13.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. BOTTOM PILL INPUT BAR (matches Screenshot 1, 2, 4, 5)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 780.dp)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (storyState.pendingQueue.isNotEmpty() && supabaseConfigured && signedInUser == null) {
                    val queued = storyState.pendingQueue.first()
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFF172554).copy(alpha = 0.72f),
                        border = BorderStroke(1.dp, AccentSky.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .clickable { showAuthSheet = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Schedule, contentDescription = null, tint = AccentSky, modifier = Modifier.size(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Queued (${storyState.pendingQueue.size}) • Waiting for Sign-In",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = queued.text.ifBlank { queued.attachedFileName ?: "Task" },
                                    color = Color(0xFFBAE6FD),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "Sign In",
                                color = AccentSky,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Cancel queued task",
                                tint = TextMuted,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { storyboardVm.clearPendingQueue() }
                            )
                        }
                    }
                }

                if (storyState.selectedModel == "gemma4-e2b-local" && localModelState.status != LocalModelStatus.READY) {
                    LocalModelSetupCard(
                        modelState = localModelState,
                        onDownload = { url -> storyboardVm.startLocalModelDownload(url) },
                        onPause = { storyboardVm.pauseLocalModelDownload() },
                        onImportFile = { modelFilePicker.launch(arrayOf("*/*")) },
                        onDelete = { storyboardVm.deleteLocalModel() },
                        onSwitchCloud = { storyboardVm.selectModel("deepseek-flash") },
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }

                // Mode Selector Row: Auto | Video | Chat (like Chat / Task in Screenshot 2)
                Row(
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(SurfaceCard)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    InputMode.entries.forEach { mode ->
                        val selected = storyState.inputMode == mode
                        val modeIcon = when (mode) {
                            InputMode.AUTO -> Icons.Rounded.AutoAwesome
                            InputMode.VIDEO -> Icons.Rounded.Movie
                            InputMode.CHAT -> Icons.Rounded.ChatBubbleOutline
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (selected) SurfacePill else Color.Transparent,
                            border = if (selected) BorderStroke(1.dp, BorderSubtle) else null,
                            modifier = Modifier.clickable { storyboardVm.setInputMode(mode) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    modeIcon,
                                    contentDescription = mode.label,
                                    tint = if (selected) AccentSky else TextMuted,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = mode.label,
                                    color = if (selected) TextMain else TextMuted,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }

                storyState.attachedFileName?.let { fileName ->
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = SurfacePill,
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier
                            .align(Alignment.Start)
                            .padding(bottom = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Description, contentDescription = null, tint = AccentSky, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(fileName, color = TextMain, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Remove file",
                                tint = TextMuted,
                                modifier = Modifier
                                    .size(15.dp)
                                    .clickable { storyboardVm.clearAttachment() }
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = SurfacePill,
                    modifier = Modifier
                        .fillMaxWidth()
                        .tourTarget("composer", tourTargets)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { showPlusSheet = true },
                            modifier = Modifier
                                .size(38.dp)
                                .tourTarget("plus", tourTargets)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Options & Files", tint = TextMain)
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (inputText.isEmpty()) {
                                val hint = when (storyState.inputMode) {
                                    InputMode.CHAT -> "Chat with InkMotion AI..."
                                    InputMode.VIDEO -> "Describe whiteboard video or paste script..."
                                    InputMode.AUTO -> "Chat or enter a video topic..."
                                }
                                Text(
                                    text = hint,
                                    color = TextMuted,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = inputText,
                                onValueChange = { inputText = it },
                                textStyle = TextStyle(color = TextMain, fontSize = 14.sp),
                                cursorBrush = SolidColor(AccentSky),
                                maxLines = 4,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        // Model Pill inside Input Bar
                        Box {
                            val isCurrentLocked = currentModel.id != "gemma4-e2b-local" && !hasDeepSeekAccess
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .tourTarget("model", tourTargets)
                                    .clickable(enabled = !storyState.isLoading) { showPillModelMenu = true }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isCurrentLocked) {
                                    Icon(
                                        Icons.Rounded.Lock,
                                        contentDescription = "Subscription required",
                                        tint = Color(0xFFFBBF24),
                                        modifier = Modifier
                                            .size(13.dp)
                                            .padding(end = 3.dp)
                                    )
                                }
                                Text(
                                    text = currentModel.name,
                                    color = if (isCurrentLocked) Color(0xFFFBBF24) else TextMain,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = TextMuted, modifier = Modifier.size(16.dp))
                            }

                            DropdownMenu(
                                expanded = showPillModelMenu,
                                onDismissRequest = { showPillModelMenu = false },
                                containerColor = SheetBg
                            ) {
                                AI_MODELS.forEach { m ->
                                    val locked = m.id != "gemma4-e2b-local" && !hasDeepSeekAccess
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    if (locked) {
                                                        Icon(
                                                            Icons.Rounded.Lock,
                                                            contentDescription = "Locked",
                                                            tint = Color(0xFFFBBF24),
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                    }
                                                    Text(
                                                        text = "${m.name} (${if (locked) "PRO • LOCKED" else m.badge})",
                                                        color = if (locked) Color(0xFFFDE68A) else TextMain,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                                Text(
                                                    text = if (locked) {
                                                        "Requires Pro Video Pack (₹49+) • Free for Admin"
                                                    } else {
                                                        m.description
                                                    },
                                                    color = TextMuted,
                                                    fontSize = 11.sp
                                                )
                                            }
                                        },
                                        onClick = {
                                            showPillModelMenu = false
                                            if (locked) {
                                                manualPaywallMessage = "DeepSeek Flash requires a Pro Video Pack (₹49 / 15m, ₹99 / 35m, ₹149 / 1hr). Admin (primadex.online@gmail.com) gets unlimited access."
                                                showSubscriptionSheet = true
                                            } else {
                                                storyboardVm.selectModel(m.id)
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        val canSend = inputText.isNotBlank() || storyState.attachedFileContent != null
                        if (canSend) {
                            Surface(
                                shape = CircleShape,
                                color = if (storyState.isLoading) BorderSubtle else Color(0xFF2563EB),
                                modifier = Modifier
                                    .size(36.dp)
                                    .tourTarget("send", tourTargets)
                                    .clickable(enabled = !storyState.isLoading) {
                                        val prompt = inputText.trim()
                                        inputText = ""
                                        submitWithAuthGate(prompt)
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (storyState.isLoading) {
                                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                    } else {
                                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Generate", tint = Color.White, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        } else {
                            IconButton(
                                onClick = { launchSpeechInput() },
                                modifier = Modifier
                                    .size(36.dp)
                                    .tourTarget("send", tourTargets)
                            ) {
                                Icon(Icons.Rounded.Mic, contentDescription = "Voice input", tint = TextMain, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }

                val isLocalSelected = storyState.selectedModel == "gemma4-e2b-local"
                val activeDurLabel = targetSpecFor(
                    storyState.selectedModel,
                    storyState.selectedDuration,
                    storyState.customDurationMinutes
                ).label
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${storyState.selectedVoice.shortLabel} • $activeDurLabel${if (isLocalSelected) " (Local lock)" else ""} • Saved locally",
                    color = TextMuted.copy(alpha = 0.7f),
                    fontSize = 11.sp
                )
            }
        }

        // 4. "+" BOTTOM SHEET (matches Screenshot 3 — File Upload + Stateful Voice/Duration/Model/Speed)
        if (showPlusSheet) {
            ModalBottomSheet(
                onDismissRequest = { showPlusSheet = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = SheetBg,
                contentColor = TextMain
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Top action tiles (Files, Voice Input, Demo)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SheetActionTile(
                            icon = Icons.Rounded.AttachFile,
                            label = "Files",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                showPlusSheet = false
                                filePicker.launch(arrayOf("text/*", "application/json"))
                            }
                        )
                        SheetActionTile(
                            icon = Icons.Rounded.Mic,
                            label = "Speak",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                showPlusSheet = false
                                launchSpeechInput()
                            }
                        )
                        SheetActionTile(
                            icon = Icons.Rounded.PlayCircleOutline,
                            label = "History 3m",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                showPlusSheet = false
                                storyboardVm.loadDemoStory(DemoPreset.HISTORICAL_3M)
                            }
                        )
                        SheetActionTile(
                            icon = Icons.Rounded.AutoStories,
                            label = "Bio + Chem",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                showPlusSheet = false
                                storyboardVm.loadDemoStory(DemoPreset.PHOTOSYNTHESIS)
                            }
                        )
                    }

                    // Piper Voice Selection (saved locally)
                    SheetSection(
                        icon = Icons.Rounded.RecordVoiceOver,
                        title = "Piper Voice (English & Hindi)",
                        subtitle = "Offline male & female voices saved locally"
                    ) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PiperVoice.entries.forEach { v ->
                                SelectableChip(
                                    label = v.shortLabel,
                                    selected = v == storyState.selectedVoice,
                                    onClick = { storyboardVm.selectVoice(v) }
                                )
                            }
                        }
                    }

                    // Duration Selection (DeepSeek: 3m-30m + Custom, Local Gemma 4 E2B: locked to 1m)
                    val isLocalSelected = storyState.selectedModel == "gemma4-e2b-local"
                    val allowedDurations = allowedDurationsForModel(storyState.selectedModel)
                    val activeSpec = targetSpecFor(
                        storyState.selectedModel,
                        storyState.selectedDuration,
                        storyState.customDurationMinutes
                    )
                    SheetSection(
                        icon = Icons.Rounded.Schedule,
                        title = "Video Duration",
                        subtitle = if (isLocalSelected) {
                            "Locked to 1 min for offline Local Gemma 4 E2B"
                        } else {
                            "DeepSeek Cloud length: ${activeSpec.label} (~${activeSpec.chaptersCount} chapters, ~${activeSpec.targetWords} words)"
                        }
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                allowedDurations.forEach { d ->
                                    val chipLabel = when {
                                        isLocalSelected -> "${d.label} (Locked)"
                                        d == DurationPreset.CUSTOM && storyState.selectedDuration == DurationPreset.CUSTOM ->
                                            "Custom (${storyState.customDurationMinutes}m)"
                                        else -> d.label
                                    }
                                    SelectableChip(
                                        label = chipLabel,
                                        selected = d == storyState.selectedDuration,
                                        onClick = { storyboardVm.selectDuration(d) }
                                    )
                                }
                            }
                            if (!isLocalSelected && storyState.selectedDuration == DurationPreset.CUSTOM) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = SurfaceCard,
                                    border = BorderStroke(1.dp, BorderSubtle),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = "Custom: ${storyState.customDurationMinutes} min",
                                                color = TextMain,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                IconButton(
                                                    onClick = { storyboardVm.setCustomDurationMinutes(storyState.customDurationMinutes - 1) },
                                                    modifier = Modifier.size(30.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Remove, contentDescription = "Decrease minutes", tint = TextMain, modifier = Modifier.size(18.dp))
                                                }
                                                IconButton(
                                                    onClick = { storyboardVm.setCustomDurationMinutes(storyState.customDurationMinutes + 1) },
                                                    modifier = Modifier.size(30.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Add, contentDescription = "Increase minutes", tint = TextMain, modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        }
                                        Slider(
                                            value = storyState.customDurationMinutes.toFloat(),
                                            onValueChange = { storyboardVm.setCustomDurationMinutes(it.toInt()) },
                                            valueRange = 3f..30f,
                                            steps = 26,
                                            colors = SliderDefaults.colors(
                                                thumbColor = AccentSky,
                                                activeTrackColor = AccentSky,
                                                inactiveTrackColor = BorderSubtle
                                            )
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text("3m min", color = TextMuted, fontSize = 11.sp)
                                            Text("~${activeSpec.targetWords} words • ${activeSpec.chaptersCount} ch", color = AccentSky, fontSize = 11.sp)
                                            Text("30m max", color = TextMuted, fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // AI Model Selection (saved locally)
                    SheetSection(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "AI Director Model",
                        subtitle = "Choose DeepSeek Cloud or Offline Gemma 4 E2B"
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AI_MODELS.forEach { m ->
                                    val locked = m.id != "gemma4-e2b-local" && !hasDeepSeekAccess
                                    SelectableChip(
                                        label = if (locked) "🔒 ${m.name} · PRO" else "${m.name} · ${m.badge}",
                                        selected = m.id == storyState.selectedModel,
                                        onClick = {
                                            if (locked) {
                                                showPlusSheet = false
                                                manualPaywallMessage = "DeepSeek Flash requires a Pro Video Pack (₹49 / 15m, ₹99 / 35m, ₹149 / 1hr). Admin (primadex.online@gmail.com) gets unlimited access."
                                                showSubscriptionSheet = true
                                            } else {
                                                storyboardVm.selectModel(m.id)
                                            }
                                        }
                                    )
                                }
                            }
                            LocalModelSetupCard(
                                modelState = localModelState,
                                onDownload = { url -> storyboardVm.startLocalModelDownload(url) },
                                onPause = { storyboardVm.pauseLocalModelDownload() },
                                onImportFile = { modelFilePicker.launch(arrayOf("*/*")) },
                                onDelete = { storyboardVm.deleteLocalModel() },
                                onSwitchCloud = null
                            )
                        }
                    }

                    // Playback Speed + Auto-Play Muted Switch (saved locally)
                    SheetSection(
                        icon = Icons.Rounded.Speed,
                        title = "Playback Speed",
                        subtitle = "Default video playback rate"
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1f, 1.5f, 2f).forEach { sp ->
                                val lbl = if (sp % 1f == 0f) "${sp.toInt()}x" else "${sp}x"
                                SelectableChip(
                                    label = lbl,
                                    selected = storyState.speedMultiplier == sp,
                                    onClick = { storyboardVm.setSpeedMultiplier(sp) }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Mute audio on auto-play", color = TextMain, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("Tap speaker icon anytime to unmute Piper voice", color = TextMuted, fontSize = 12.sp)
                        }
                        Switch(
                            checked = storyState.autoPlayMuted,
                            onCheckedChange = { storyboardVm.setAutoPlayMuted(it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Color(0xFF2563EB))
                        )
                    }

                    HorizontalDivider(color = BorderSubtle)

                    val (evCount, errCount) = remember(showPlusSheet) { InkMotionTelemetry.getCurrentMonthSummary(context) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Monthly Auto Logs", color = TextMain, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(
                                "Auto-uploads at month end • $evCount events, $errCount errors buffered",
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = SurfacePill,
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.clickable {
                                MonthlyTelemetryWorker.syncNow(context, forceCurrentMonth = true)
                                Toast.makeText(context, "Syncing telemetry to MongoDB...", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Sync, contentDescription = null, tint = AccentSky, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Sync", color = TextMain, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }

        // 4.2 SUPABASE AUTH (SIGN IN / SIGN UP) SHEET
        if (showAuthSheet) {
            ModalBottomSheet(
                onDismissRequest = { showAuthSheet = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = SheetBg,
                contentColor = TextMain
            ) {
                val queuedPreview = storyState.pendingQueue.firstOrNull()?.let {
                    it.text.ifBlank { it.attachedFileName ?: "Queued Task" }
                }
                InkMotionAuthSheet(
                    authState = authState,
                    queuedPromptPreview = queuedPreview,
                    onDismiss = { showAuthSheet = false },
                    onAuthenticated = { showAuthSheet = false }
                )
            }
        }

        // 4.3 USER PROFILE & WALLET SHEET
        if (showProfileSheet && signedInUser != null) {
            ModalBottomSheet(
                onDismissRequest = { showProfileSheet = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = SheetBg,
                contentColor = TextMain
            ) {
                InkMotionProfileSheet(
                    user = signedInUser,
                    isAdmin = authState.isAdmin,
                    wallet = authState.wallet,
                    onDismiss = { showProfileSheet = false },
                    onOpenPlans = { showSubscriptionSheet = true },
                    onOpenHowToUse = { showCoachTour = true },
                    onAccountDeleted = { showProfileSheet = false },
                    onSignOut = {
                        showProfileSheet = false
                        scope.launch {
                            SupabaseAuthManager.signOut()
                        }
                    }
                )
            }
        }

        // 4.4 SUBSCRIPTION PLANS & PAYWALL SHEET
        if (showSubscriptionSheet) {
            ModalBottomSheet(
                onDismissRequest = {
                    showSubscriptionSheet = false
                    manualPaywallMessage = null
                    storyboardVm.clearPaywallReason()
                },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = SheetBg,
                contentColor = TextMain
            ) {
                InkMotionSubscriptionSheet(
                    authState = authState,
                    paywallReason = storyState.paywallReason ?: manualPaywallMessage,
                    onDismiss = {
                        showSubscriptionSheet = false
                        manualPaywallMessage = null
                        storyboardVm.clearPaywallReason()
                    },
                    onSwitchToFreeLocal = {
                        storyboardVm.selectModel("gemma4-e2b-local")
                        Toast.makeText(context, "Switched to Free Offline Gemma 4 E2B", Toast.LENGTH_SHORT).show()
                    },
                    onRequireSignIn = { showAuthSheet = true }
                )
            }
        }

        // 4.5 EDIT QUERY DIALOG
        editingEntry?.let { target ->
            AlertDialog(
                onDismissRequest = { editingEntry = null },
                containerColor = SheetBg,
                titleContentColor = TextMain,
                textContentColor = TextMain,
                title = { Text("Edit Query", fontSize = 17.sp, fontWeight = FontWeight.Bold) },
                text = {
                    OutlinedTextField(
                        value = editingDraft,
                        onValueChange = { editingDraft = it },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 6,
                        placeholder = { Text("Update your prompt...", color = TextMuted) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextMain,
                            unfocusedTextColor = TextMain,
                            focusedBorderColor = AccentSky,
                            unfocusedBorderColor = BorderSubtle,
                            cursorColor = AccentSky
                        )
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val updated = editingDraft.trim()
                            editingEntry = null
                            if (updated.isNotEmpty()) {
                                submitWithAuthGate(prompt = updated, editUserEntryId = target.id)
                            }
                        }
                    ) {
                        Text("Regenerate", color = AccentSky, fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { editingEntry = null }) {
                        Text("Cancel", color = TextMuted)
                    }
                }
            )
        }

        // 5. SCENES & SVGs INSPECTOR BOTTOM SHEET
        inspectStory?.let { story ->
            ModalBottomSheet(
                onDismissRequest = { inspectStory = null },
                containerColor = SheetBg,
                contentColor = TextMain
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 24.dp)
                ) {
                    val totalSec = (estimatedStoryDurationUs(story) / 1_000_000.0)
                    Text(story.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextMain)
                    Text(
                        "${story.scenes.size} scenes • approx ${String.format(Locale.US, "%.0fs", totalSec)}",
                        fontSize = 12.sp,
                        color = AccentSky
                    )
                    Spacer(Modifier.height(12.dp))
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().height(360.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        itemsIndexed(story.scenes) { idx, sc ->
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = SurfacePill),
                                border = BorderStroke(1.dp, BorderSubtle)
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("${idx + 1}. ${sc.name}", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                        Text(sc.layout, color = AccentSky, fontSize = 10.sp)
                                    }
                                    if (sc.narration.isNotBlank()) {
                                        Text(sc.narration, color = TextMuted, fontSize = 12.sp, lineHeight = 16.sp)
                                    }
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        sc.items.filter { it.type in setOf("icon", "portrait", "map", "bioicon", "molecule", "formula", "timeline") }.forEach { item ->
                                            ItemThumbnailChip(item)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

        // 6. IN-UI COACH-MARK TOUR (spotlights real UI elements on first launch / replay)
        if (showCoachTour) {
            InkMotionCoachMarkOverlay(
                targets = tourTargets,
                onFinish = {
                    InkMotionLegalPrefs.markOnboardingSeen(context)
                    showCoachTour = false
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GeminiWelcomeScreen(
    onPickTopic: (String) -> Unit,
    onPickDemo: (DemoPreset) -> Unit
) {
    val suggestions = listOf(
        Icons.Rounded.AutoStories to "Narendra Modi vs Rahul Gandhi in Indian Politics",
        Icons.Rounded.Psychology to "Photosynthesis & Cellular Chemistry",
        Icons.Rounded.AutoAwesome to "Lalu Yadav & Arvind Kejriwal Political Journey"
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color.White,
            shadowElevation = 4.dp,
            modifier = Modifier.size(58.dp)
        ) {
            Image(
                painter = painterResource(R.drawable.inkmotion_logo),
                contentDescription = "InkMotion Logo",
                modifier = Modifier.fillMaxSize().padding(4.dp)
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = "What would you like to animate?",
            color = TextMain,
            fontSize = 23.sp,
            fontWeight = FontWeight.Normal,
            textAlign = TextAlign.Center,
            lineHeight = 30.sp
        )
        Spacer(Modifier.height(18.dp))

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = 2
        ) {
            DemoPreset.entries.forEach { preset ->
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = SurfacePill,
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .clickable { onPickDemo(preset) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.PlayCircleOutline, contentDescription = null, tint = AccentSky, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(preset.title, color = TextMain, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }

        Spacer(Modifier.height(22.dp))

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            suggestions.forEach { (icon, title) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onPickTopic(title) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(icon, contentDescription = null, tint = TextMuted, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(title, color = TextMain.copy(alpha = 0.9f), fontSize = 15.sp)
                }
            }
        }
    }
}

@Composable
private fun UserPromptItem(
    entry: ChatEntry,
    onCopy: () -> Unit,
    onEdit: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.End
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp),
            color = SurfacePill,
            modifier = Modifier.widthIn(max = 310.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                entry.attachedFileName?.let { fn ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) {
                        Icon(Icons.Rounded.Description, contentDescription = null, tint = AccentSky, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(fn, color = AccentSky, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Text(entry.text, color = TextMain, fontSize = 14.sp, lineHeight = 19.sp)
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(end = 4.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onEdit)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Edit, contentDescription = "Edit query", tint = TextMuted, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(4.dp))
                Text("Edit", color = TextMuted, fontSize = 11.sp)
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onCopy)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy query", tint = TextMuted, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(4.dp))
                Text("Copy", color = TextMuted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun AssistantVideoResponseItem(
    entry: ChatEntry,
    defaultVoice: PiperVoice,
    speedMultiplier: Float,
    initialMuted: Boolean,
    isLatestStory: Boolean,
    isExportingThis: Boolean,
    exportMessage: String,
    onInspectScenes: (Story) -> Unit,
    onDownload: (Story, PiperVoice) -> Unit,
    onShare: (Story, PiperVoice) -> Unit,
    onCopy: () -> Unit,
    onRetry: () -> Unit,
    onCreateVideo: () -> Unit
) {
    val story = entry.story
    val cardVoice = remember(entry.voiceId, defaultVoice) {
        PiperVoice.entries.firstOrNull { it.id == entry.voiceId } ?: defaultVoice
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (entry.isError) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF281517),
                border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = entry.text,
                        color = Color(0xFFFCA5A5),
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0xFFEF4444).copy(alpha = 0.2f),
                        border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.55f)),
                        modifier = Modifier.clickable(onClick = onRetry)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.Refresh,
                                contentDescription = "Retry",
                                tint = Color(0xFFFEE2E2),
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "Retry",
                                color = Color(0xFFFEE2E2),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        } else if (story != null) {
            Text(
                text = entry.text,
                color = TextMain,
                fontSize = 14.sp,
                fontWeight = FontWeight.Normal
            )

            ChatVideoCard(
                story = story,
                voice = cardVoice,
                speedMultiplier = speedMultiplier,
                autoPlayOnAppear = isLatestStory,
                initialMuted = initialMuted,
                isExporting = isExportingThis,
                exportMessage = exportMessage,
                onDownloadClick = { onDownload(story, cardVoice) },
                onShareClick = { onShare(story, cardVoice) }
            )

            // Clean bottom action bar (matches Screenshot 4 & 5 action row)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onInspectScenes(story) }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Layers, contentDescription = "Scenes", tint = TextMuted, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("${story.scenes.size} scenes", color = TextMuted, fontSize = 12.sp)
                }

                Icon(
                    Icons.Rounded.Download,
                    contentDescription = "Download MP4",
                    tint = TextMuted,
                    modifier = Modifier
                        .size(20.dp)
                        .clickable { onDownload(story, cardVoice) }
                )

                Icon(
                    Icons.Rounded.Share,
                    contentDescription = "Share MP4",
                    tint = TextMuted,
                    modifier = Modifier
                        .size(19.dp)
                        .clickable { onShare(story, cardVoice) }
                )

                Icon(
                    Icons.Rounded.Refresh,
                    contentDescription = "Regenerate video",
                    tint = TextMuted,
                    modifier = Modifier
                        .size(19.dp)
                        .clickable(onClick = onRetry)
                )

                Spacer(Modifier.weight(1f))

                Text(
                    text = "${entry.modelLabel ?: "AI"} • ${cardVoice.shortLabel}",
                    color = TextMuted.copy(alpha = 0.75f),
                    fontSize = 11.sp
                )
            }
        } else {
            // Conversational Chat Reply card with 1-tap Create Video & Copy
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = SurfaceCard,
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = entry.text,
                    color = TextMain,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(14.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xFF1D4ED8).copy(alpha = 0.2f),
                    border = BorderStroke(1.dp, AccentSky.copy(alpha = 0.45f)),
                    modifier = Modifier.clickable(onClick = onCreateVideo)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Movie, contentDescription = null, tint = AccentSky, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Create Video", color = AccentSky, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                Icon(
                    Icons.Rounded.ContentCopy,
                    contentDescription = "Copy reply",
                    tint = TextMuted,
                    modifier = Modifier
                        .size(17.dp)
                        .clickable(onClick = onCopy)
                )

                Icon(
                    Icons.Rounded.Refresh,
                    contentDescription = "Regenerate reply",
                    tint = TextMuted,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable(onClick = onRetry)
                )

                Spacer(Modifier.weight(1f))

                entry.modelLabel?.let { ml ->
                    Text(ml, color = TextMuted.copy(alpha = 0.7f), fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun SheetActionTile(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF26272B),
        modifier = modifier
            .height(78.dp)
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, contentDescription = label, tint = TextMain, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(6.dp))
            Text(label, color = TextMain, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun SheetSection(
    icon: ImageVector,
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = TextMuted, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Column {
                Text(title, color = TextMain, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(subtitle, color = TextMuted, fontSize = 12.sp)
            }
        }
        content()
    }
}

@Composable
private fun SelectableChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) Color(0xFF1D4ED8) else Color(0xFF26272B),
        border = BorderStroke(1.dp, if (selected) AccentSky else BorderSubtle),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else TextMain,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun ItemThumbnailChip(item: StoryItem) {
    val context = LocalContext.current
    val bmp = remember(item) { ItemPreviewRenderer.render(context, item, 180, 140) }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(68.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = Color(0xFFFCFCF9),
            modifier = Modifier.size(width = 64.dp, height = 50.dp)
        ) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = item.displayLabel(),
                modifier = Modifier.fillMaxSize().padding(3.dp)
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = item.label ?: item.icon.orEmpty(),
            color = TextMuted,
            fontSize = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun LocalModelSetupCard(
    modelState: LocalModelState,
    onDownload: (String?) -> Unit,
    onPause: () -> Unit,
    onImportFile: () -> Unit,
    onDelete: () -> Unit,
    onSwitchCloud: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    var showCustomUrl by rememberSaveable { mutableStateOf(false) }
    var customUrlDraft by rememberSaveable(modelState.customUrl) { mutableStateOf(modelState.customUrl) }

    val downloadedMb = modelState.downloadedBytes / (1024.0 * 1024.0)
    val totalMb = modelState.totalBytes.coerceAtLeast(1L) / (1024.0 * 1024.0)
    val pct = (modelState.progressFraction * 100f).toInt().coerceIn(0, 100)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SurfaceCard,
        border = BorderStroke(
            1.dp,
            if (modelState.status == LocalModelStatus.READY) Color(0xFF22C55E).copy(alpha = 0.45f)
            else BorderSubtle
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Memory,
                    contentDescription = null,
                    tint = if (modelState.status == LocalModelStatus.READY) Color(0xFF4ADE80) else AccentSky,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Gemma 4 E2B (Offline LiteRT-LM)",
                        color = TextMain,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    val subtitle = when (modelState.status) {
                        LocalModelStatus.NOT_DOWNLOADED -> "Free offline model (~2.31 GiB) • Download or import .litertlm"
                        LocalModelStatus.DOWNLOADING -> String.format(
                            Locale.US,
                            "Downloading %.0f / %.0f MB (%d%%) • %.1f MB/s",
                            downloadedMb,
                            totalMb,
                            pct,
                            modelState.speedMbps
                        )
                        LocalModelStatus.PAUSED -> String.format(
                            Locale.US,
                            "Paused at %.0f / %.0f MB (%d%%)",
                            downloadedMb,
                            totalMb,
                            pct
                        )
                        LocalModelStatus.IMPORTING -> String.format(Locale.US, "Importing local file (%.0f MB)...", downloadedMb)
                        LocalModelStatus.READY -> String.format(
                            Locale.US,
                            "Ready offline (%.2f GiB) • %s",
                            modelState.totalBytes / (1024.0 * 1024.0 * 1024.0),
                            modelState.backendLabel
                        )
                        LocalModelStatus.ERROR -> modelState.error ?: "Download error"
                    }
                    Text(
                        text = subtitle,
                        color = if (modelState.status == LocalModelStatus.ERROR) Color(0xFFFCA5A5) else TextMuted,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = if (showCustomUrl) "Hide URL" else "URL",
                    color = AccentSky,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { showCustomUrl = !showCustomUrl }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }

            if (modelState.status == LocalModelStatus.DOWNLOADING ||
                modelState.status == LocalModelStatus.PAUSED ||
                modelState.status == LocalModelStatus.IMPORTING
            ) {
                LinearProgressIndicator(
                    progress = { modelState.progressFraction },
                    color = AccentSky,
                    trackColor = BorderSubtle,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp))
                )
            }

            if (showCustomUrl) {
                OutlinedTextField(
                    value = customUrlDraft,
                    onValueChange = { customUrlDraft = it },
                    singleLine = true,
                    label = { Text("Direct .litertlm Download URL", fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextMain,
                        unfocusedTextColor = TextMain,
                        focusedBorderColor = AccentSky,
                        unfocusedBorderColor = BorderSubtle,
                        cursorColor = AccentSky
                    )
                )
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (modelState.status) {
                    LocalModelStatus.NOT_DOWNLOADED, LocalModelStatus.PAUSED, LocalModelStatus.ERROR -> {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0xFF2563EB),
                            modifier = Modifier.clickable { onDownload(customUrlDraft) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (modelState.status == LocalModelStatus.PAUSED) Icons.Rounded.PlayArrow else Icons.Rounded.Download,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (modelState.status == LocalModelStatus.PAUSED) "Resume" else "Download",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    LocalModelStatus.DOWNLOADING -> {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = SurfacePill,
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.clickable(onClick = onPause)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Pause, contentDescription = null, tint = AccentSky, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Pause", color = TextMain, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    LocalModelStatus.IMPORTING -> Unit

                    LocalModelStatus.READY -> {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0xFF7F1D1D).copy(alpha = 0.35f),
                            border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.45f)),
                            modifier = Modifier.clickable(onClick = onDelete)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = Color(0xFFFCA5A5), modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Delete Local", color = Color(0xFFFCA5A5), fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }

                if (modelState.status != LocalModelStatus.DOWNLOADING && modelState.status != LocalModelStatus.IMPORTING) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = SurfacePill,
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.clickable(onClick = onImportFile)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = AccentSky, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Import .litertlm", color = TextMain, fontSize = 11.sp)
                        }
                    }
                }

                if (onSwitchCloud != null) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = SurfacePill,
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.clickable(onClick = onSwitchCloud)
                    ) {
                        Text(
                            text = "Use DeepSeek",
                            color = TextMuted,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}
