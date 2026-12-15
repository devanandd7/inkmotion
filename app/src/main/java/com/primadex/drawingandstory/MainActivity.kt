package com.primadex.drawingandstory

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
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
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.lifecycle.viewmodel.compose.viewModel
import com.primadex.drawingandstory.export.ExportViewModel
import com.primadex.drawingandstory.export.ItemPreviewRenderer
import com.primadex.drawingandstory.export.PiperVoice
import com.primadex.drawingandstory.story.AI_MODELS
import com.primadex.drawingandstory.story.ChatEntry
import com.primadex.drawingandstory.story.ChatVideoCard
import com.primadex.drawingandstory.story.DemoPreset
import com.primadex.drawingandstory.story.DurationPreset
import com.primadex.drawingandstory.story.Story
import com.primadex.drawingandstory.story.StoryItem
import com.primadex.drawingandstory.story.StoryboardViewModel
import com.primadex.drawingandstory.story.estimatedStoryDurationUs
import com.primadex.drawingandstory.ui.WhiteboardMiniGame
import com.primadex.drawingandstory.ui.theme.DrawingAndStoryTheme
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DrawingAndStoryTheme(darkTheme = true) {
                InkMotionGeminiApp()
            }
        }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InkMotionGeminiApp() {
    val storyboardVm: StoryboardViewModel = viewModel()
    val exportVm: ExportViewModel = viewModel()
    val storyState by storyboardVm.state.collectAsState()
    val exportState by exportVm.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    var showPlusSheet by rememberSaveable { mutableStateOf(false) }
    var inspectStory by remember { mutableStateOf<Story?>(null) }
    var showTopModelMenu by remember { mutableStateOf(false) }
    var showDemoMenu by remember { mutableStateOf(false) }
    var showPillModelMenu by remember { mutableStateOf(false) }
    var inputText by rememberSaveable { mutableStateOf("") }
    var exportingCardId by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(Unit) {
        exportVm.initTts(context)
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            storyboardVm.attachFile(uri)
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
                        Text("Recent Videos", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextMain)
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
                    HorizontalDivider(color = BorderSubtle, modifier = Modifier.padding(vertical = 8.dp))

                    if (storyState.sessions.isEmpty()) {
                        Text(
                            "Your generated whiteboard videos and scripts will be saved locally here.",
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
            // 1. TOP BAR (matches Screenshot 2 & 4)
            val currentModel = AI_MODELS.firstOrNull { it.id == storyState.selectedModel } ?: AI_MODELS.first()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 820.dp)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                    Icon(Icons.Rounded.Menu, contentDescription = "History", tint = TextMain)
                }

                Box {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showTopModelMenu = true }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "InkMotion",
                            color = TextMain,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = currentModel.name,
                            color = TextMuted,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp))
                    }

                    DropdownMenu(
                        expanded = showTopModelMenu,
                        onDismissRequest = { showTopModelMenu = false },
                        containerColor = SheetBg
                    ) {
                        AI_MODELS.forEach { m ->
                            DropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(m.name, color = TextMain, fontWeight = FontWeight.SemiBold)
                                        Spacer(Modifier.width(8.dp))
                                        Text(m.badge, color = AccentSky, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                },
                                onClick = {
                                    storyboardVm.selectModel(m.id)
                                    showTopModelMenu = false
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.weight(1f))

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
                        onPickTopic = { topic -> storyboardVm.generateStory(topic) },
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
                                UserPromptItem(entry)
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
                                    onShare = { st, v -> triggerExport(st, entry.id, v, openShareAfter = true) }
                                )
                            }
                        }

                        // Generating state: Whiteboard Mini-Game right inside the chat stream!
                        if (storyState.isLoading) {
                            item(key = "generating_minigame") {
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
                                            .aspectRatio(16f / 9.5f)
                                            .clip(RoundedCornerShape(20.dp))
                                    ) {
                                        WhiteboardMiniGame(statusText = storyState.loadingStatus)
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
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { showPlusSheet = true },
                            modifier = Modifier.size(38.dp)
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
                                Text(
                                    text = "Ask a topic or paste script...",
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

                        // Model Pill inside Input Bar (just like "Neon v" in Screenshot 1!)
                        Box {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(enabled = !storyState.isLoading) { showPillModelMenu = true }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = currentModel.name,
                                    color = TextMain,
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
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text("${m.name} (${m.badge})", color = TextMain, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                                Text(m.description, color = TextMuted, fontSize = 11.sp)
                                            }
                                        },
                                        onClick = {
                                            storyboardVm.selectModel(m.id)
                                            showPillModelMenu = false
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
                                    .clickable(enabled = !storyState.isLoading) {
                                        val prompt = inputText.trim()
                                        inputText = ""
                                        storyboardVm.generateStory(prompt)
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
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Rounded.Mic, contentDescription = "Voice input", tint = TextMain, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${storyState.selectedVoice.shortLabel} • ${storyState.selectedDuration.label} • Saved locally",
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

                    // Duration Selection (30s to 3m, saved locally)
                    SheetSection(
                        icon = Icons.Rounded.Schedule,
                        title = "Video Duration",
                        subtitle = "Structured script length (30 sec – 3 min)"
                    ) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DurationPreset.entries.forEach { d ->
                                SelectableChip(
                                    label = d.label,
                                    selected = d == storyState.selectedDuration,
                                    onClick = { storyboardVm.selectDuration(d) }
                                )
                            }
                        }
                    }

                    // AI Model Selection (saved locally)
                    SheetSection(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "AI Director Model",
                        subtitle = "Choose speed vs creative reasoning"
                    ) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AI_MODELS.forEach { m ->
                                SelectableChip(
                                    label = "${m.name} · ${m.badge}",
                                    selected = m.id == storyState.selectedModel,
                                    onClick = { storyboardVm.selectModel(m.id) }
                                )
                            }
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
                }
            }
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
}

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

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DemoPreset.entries.forEach { preset ->
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = SurfacePill,
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.clickable { onPickDemo(preset) }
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
private fun UserPromptItem(entry: ChatEntry) {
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
    onShare: (Story, PiperVoice) -> Unit
) {
    val story = entry.story
    val cardVoice = remember(entry.voiceId, defaultVoice) {
        PiperVoice.entries.firstOrNull { it.id == entry.voiceId } ?: defaultVoice
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = entry.text,
            color = if (entry.isError) Color(0xFFFCA5A5) else TextMain,
            fontSize = 14.sp,
            fontWeight = FontWeight.Normal
        )

        if (story != null) {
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

                Spacer(Modifier.weight(1f))

                Text(
                    text = "${entry.modelLabel ?: "AI"} • ${cardVoice.shortLabel}",
                    color = TextMuted.copy(alpha = 0.75f),
                    fontSize = 11.sp
                )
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
