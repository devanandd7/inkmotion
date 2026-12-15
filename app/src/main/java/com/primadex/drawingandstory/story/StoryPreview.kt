package com.primadex.drawingandstory.story

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.primadex.drawingandstory.export.PcmData
import com.primadex.drawingandstory.export.PiperVoice
import com.primadex.drawingandstory.export.StoryAnimation
import com.primadex.drawingandstory.export.TtsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

fun estimatedSceneDurationUs(scene: Scene): Long {
    val words = scene.narration.trim().split(Regex("\\s+")).count { it.isNotBlank() }
    val seconds = if (words == 0) {
        scene.holdSec.toDouble().coerceIn(2.0, 7.0)
    } else {
        max(scene.holdSec.toDouble(), words * 0.44 + 1.4).coerceIn(3.0, 18.0)
    }
    return (seconds * 1_000_000).toLong()
}

fun estimatedStoryDurationUs(story: Story): Long =
    story.scenes.sumOf { estimatedSceneDurationUs(it) + 650_000L }

/**
 * Audio-Driven Whiteboard Stage Player:
 * - Synthesizes Piper TTS PCM per scene (Scene 0 first, remaining scenes pipelined in background)
 * - Locks each scene's draw duration to its exact synthesized audio duration (`pcm.durationUs`)
 * - Enforces an Audio-Completion Gate so the next scene NEVER cuts off unfinished audio
 */
@Composable
fun WhiteboardStage(
    story: Story?,
    voice: PiperVoice,
    speedMultiplier: Float,
    isPlaying: Boolean,
    onPlayingChange: (Boolean) -> Unit,
    onSceneChanged: (Int, Int, String) -> Unit,
    onTryDemo: () -> Unit,
    onFocusPrompt: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val tts = remember { TtsManager(context) }

    DisposableEffect(Unit) {
        onDispose { tts.shutdown() }
    }

    var animation by remember(story) { mutableStateOf<StoryAnimation?>(null) }
    val scenePcms = remember(story, voice) { mutableStateMapOf<Int, PcmData?>() }
    val synthesizedIndices = remember(story, voice) { mutableStateMapOf<Int, Boolean>() }

    val bitmap = remember { Bitmap.createBitmap(STAGE_WIDTH, STAGE_HEIGHT, Bitmap.Config.ARGB_8888) }
    var frameTick by remember(story) { mutableIntStateOf(0) }

    var activeSceneIdx by remember(story) { mutableIntStateOf(0) }
    var sceneLocalUs by remember(story) { mutableLongStateOf(0L) }
    var playbackFinished by remember(story) { mutableStateOf(false) }
    var preparingSceneLabel by remember(story, voice) { mutableStateOf<String?>(null) }
    var progressFrac by remember(story) { mutableFloatStateOf(0f) }

    // 1) Build whiteboard vector strokes & start pipelined Piper TTS synthesis
    LaunchedEffect(story, voice) {
        tts.stop()
        scenePcms.clear()
        synthesizedIndices.clear()
        activeSceneIdx = 0
        sceneLocalUs = 0L
        playbackFinished = false
        progressFrac = 0f

        if (story == null || story.scenes.isEmpty()) {
            animation = null
            preparingSceneLabel = null
            onSceneChanged(-1, 0, "Ready")
            return@LaunchedEffect
        }

        preparingSceneLabel = "Preparing whiteboard & ${voice.shortLabel} voice..."
        val built = withContext(Dispatchers.Default) {
            val drawDurations = story.scenes.map { estimatedSceneDurationUs(it) }
            val totalDurations = drawDurations.map { it + 650_000L }
            StoryAnimation(context.applicationContext, story, STAGE_WIDTH, STAGE_HEIGHT, totalDurations, drawDurations)
        }
        animation = built
        built.renderScene(0, 0f, bitmap)
        frameTick++

        // Synthesize Scene 0 first so playback begins immediately with exact audio duration
        val firstNarration = story.scenes[0].narration.trim()
        val firstPcm = if (firstNarration.isEmpty()) null
        else tts.synthesizeToPcm(firstNarration, voice, 1.0f, context.cacheDir)
        scenePcms[0] = firstPcm
        synthesizedIndices[0] = true
        preparingSceneLabel = null

        onPlayingChange(true)

        // Pipeline remaining scenes in background while Scene 0 plays
        launch(Dispatchers.Default) {
            for (i in 1 until story.scenes.size) {
                if (!isActive) break
                val txt = story.scenes[i].narration.trim()
                val pcm = if (txt.isEmpty()) null
                else tts.synthesizeToPcm(txt, voice, 1.0f, context.cacheDir)
                scenePcms[i] = pcm
                synthesizedIndices[i] = true
            }
        }
    }

    // 2) Audio-Synced Frame Loop with Audio-Completion Gate
    LaunchedEffect(isPlaying, animation, voice, speedMultiplier) {
        val anim = animation
        if (!isPlaying || anim == null || story == null || story.scenes.isEmpty()) {
            tts.stop()
            return@LaunchedEffect
        }

        if (playbackFinished) {
            activeSceneIdx = 0
            sceneLocalUs = 0L
            playbackFinished = false
        }

        var startedSceneIdx = -1
        var currentDrawUs = 3_000_000L
        var currentTotalUs = 3_650_000L
        var effectiveAudioSpeed = speedMultiplier.coerceIn(0.75f, 2.0f)
        var lastNanos = withFrameNanos { it }

        while (isActive) {
            val idx = activeSceneIdx.coerceIn(0, story.scenes.lastIndex)

            // Wait cleanly if background synthesis hasn't finished for this scene yet
            if (synthesizedIndices[idx] != true) {
                preparingSceneLabel = "Preparing voice for scene ${idx + 1}/${story.scenes.size}..."
                while (isActive && synthesizedIndices[idx] != true) {
                    delay(40L)
                }
                preparingSceneLabel = null
                lastNanos = withFrameNanos { it }
            }

            // Start scene audio once per scene entry
            if (startedSceneIdx != idx) {
                startedSceneIdx = idx
                val sc = story.scenes[idx]
                val pcm = scenePcms[idx]
                currentDrawUs = pcm?.durationUs?.coerceAtLeast(900_000L) ?: estimatedSceneDurationUs(sc)
                currentTotalUs = currentDrawUs + 650_000L

                onSceneChanged(idx, story.scenes.size, sc.name)
                if (pcm != null) {
                    effectiveAudioSpeed = tts.playPcm(pcm, speedMultiplier)
                } else {
                    tts.stop()
                    effectiveAudioSpeed = speedMultiplier.coerceIn(0.75f, 2.0f)
                }
                lastNanos = withFrameNanos { it }
            }

            val advanceResult = withFrameNanos { now ->
                val rawDeltaUs = ((now - lastNanos) / 1000L).coerceIn(0L, 100_000L)
                lastNanos = now

                val deltaUs = (rawDeltaUs * effectiveAudioSpeed).toLong()
                sceneLocalUs = (sceneLocalUs + deltaUs).coerceAtMost(currentTotalUs)

                val drawProgress = (sceneLocalUs.toFloat() / currentDrawUs.toFloat()).coerceIn(0f, 1f)
                anim.renderScene(idx, drawProgress, bitmap)

                val sceneCount = story.scenes.size.coerceAtLeast(1)
                val sceneFrac = (sceneLocalUs.toFloat() / currentTotalUs.toFloat()).coerceIn(0f, 1f)
                progressFrac = ((idx + sceneFrac) / sceneCount).coerceIn(0f, 1f)
                frameTick++

                // AUDIO-COMPLETION GATE: Never switch scenes while TTS is still speaking!
                val timelineDone = sceneLocalUs >= currentTotalUs
                val audioDone = !tts.isSpeaking
                timelineDone && audioDone
            }

            if (advanceResult) {
                if (idx >= story.scenes.lastIndex) {
                    playbackFinished = true
                    progressFrac = 1f
                    onPlayingChange(false)
                    break
                } else {
                    activeSceneIdx = idx + 1
                    sceneLocalUs = 0L
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFFFCFCF9))
    ) {
        if (story == null || animation == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xF5FFFFFF),
                    shadowElevation = 2.dp
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "INKMOTION AI WHITEBOARD",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            color = Color(0xFF0284C7)
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Enter a topic or paste a script below",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF0F172A),
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "8,100+ multicolor Iconify SVGs drawn stroke-by-stroke with offline English & Hindi Piper TTS.",
                            fontSize = 12.sp,
                            color = Color(0xFF475569),
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onTryDemo,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0F172A)),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Try Demo", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                onClick = onFocusPrompt,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Write Topic", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF0284C7))
                            }
                        }
                    }
                }
            }
        } else {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = story.title,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 4.dp)
            )
            Box(modifier = Modifier.size(if (frameTick >= 0) 0.dp else 0.dp))

            preparingSceneLabel?.let { label ->
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xDC0F172A),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = Color(0xFF38BDF8),
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0xDC0F172A),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            if (isPlaying) {
                                onPlayingChange(false)
                            } else {
                                if (playbackFinished) {
                                    activeSceneIdx = 0
                                    sceneLocalUs = 0L
                                    playbackFinished = false
                                }
                                onPlayingChange(true)
                            }
                        },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            imageVector = when {
                                isPlaying -> Icons.Rounded.Pause
                                playbackFinished -> Icons.Rounded.Replay
                                else -> Icons.Rounded.PlayArrow
                            },
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (!isPlaying && playbackFinished) {
                        Text(
                            text = "Replay",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                    }
                }
            }

            LinearProgressIndicator(
                progress = { progressFrac },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(4.dp),
                color = Color(0xFF0EA5E9),
                trackColor = Color(0x3394A3B8)
            )
        }
    }
}

private const val STAGE_WIDTH = 1024
private const val STAGE_HEIGHT = 576
