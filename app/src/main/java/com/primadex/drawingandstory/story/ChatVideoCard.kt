package com.primadex.drawingandstory.story

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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

/**
 * Gemini-style interactive Video Card inside the chat stream:
 * - Auto-plays immediately upon generation with audio MUTED by default
 * - Shows subtle bottom-right mute toggle when overlay is hidden
 * - Tapping the video body reveals Download, Share, center Play/Pause, timestamp (mm:ss / mm:ss),
 *   Mute/Unmute toggle, and seekbar scrubber
 * - Uses exact Piper TTS PCM durations + Audio-Completion Gate when unmuted
 */
@Composable
fun ChatVideoCard(
    story: Story,
    voice: PiperVoice,
    speedMultiplier: Float,
    autoPlayOnAppear: Boolean,
    initialMuted: Boolean,
    isExporting: Boolean,
    exportMessage: String,
    onDownloadClick: () -> Unit,
    onShareClick: () -> Unit,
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
    val sceneDurationsUs = remember(story, voice) { mutableStateMapOf<Int, Long>() }

    val bitmap = remember { Bitmap.createBitmap(VIDEO_CARD_W, VIDEO_CARD_H, Bitmap.Config.ARGB_8888) }
    var frameTick by remember(story) { mutableIntStateOf(0) }

    var isPlaying by remember(story) { mutableStateOf(false) }
    var isMuted by remember(story) { mutableStateOf(initialMuted) }
    var showControls by remember(story) { mutableStateOf(false) }
    var playbackFinished by remember(story) { mutableStateOf(false) }
    var isFinalTouchPreparing by remember(story, voice) { mutableStateOf(true) }
    var syncProgressLabel by remember(story, voice) { mutableStateOf("Preparing studio audio...") }

    var activeSceneIdx by remember(story) { mutableIntStateOf(0) }
    var sceneLocalUs by remember(story) { mutableLongStateOf(0L) }
    var currentPosMs by remember(story) { mutableLongStateOf(0L) }
    var totalDurationMs by remember(story) { mutableLongStateOf((estimatedStoryDurationUs(story) / 1000L).coerceAtLeast(1000L)) }
    var audioStartRevision by remember(story) { mutableIntStateOf(0) }

    fun computeTotalDurationUs(): Long {
        var sum = 0L
        for (i in story.scenes.indices) {
            val drawUs = sceneDurationsUs[i] ?: estimatedSceneDurationUs(story.scenes[i])
            sum += drawUs + 650_000L
        }
        return sum.coerceAtLeast(1_000_000L)
    }

    fun computeCurrentGlobalUs(idx: Int, localUs: Long): Long {
        var sum = 0L
        for (i in 0 until idx.coerceIn(0, story.scenes.size)) {
            val drawUs = sceneDurationsUs[i] ?: estimatedSceneDurationUs(story.scenes[i])
            sum += drawUs + 650_000L
        }
        return sum + localUs
    }

    // Build strokes & pre-synthesize initial Piper TTS audio during "Final Touch" overlay
    // so video drawing & narration begin at the exact same millisecond.
    LaunchedEffect(story, voice) {
        tts.stop()
        isPlaying = false
        isFinalTouchPreparing = true
        syncProgressLabel = "Preparing studio canvas..."
        scenePcms.clear()
        synthesizedIndices.clear()
        sceneDurationsUs.clear()
        activeSceneIdx = 0
        sceneLocalUs = 0L
        currentPosMs = 0L
        playbackFinished = false

        val built = withContext(Dispatchers.Default) {
            val drawDurations = story.scenes.map { estimatedSceneDurationUs(it) }
            val totalDurations = drawDurations.map { it + 650_000L }
            StoryAnimation(context.applicationContext, story, VIDEO_CARD_W, VIDEO_CARD_H, totalDurations, drawDurations)
        }
        animation = built
        // Show crisp preview frame behind the Final Touch magic overlay
        built.renderScene(0, 0.22f, bitmap)
        frameTick++

        if (story.scenes.isEmpty()) {
            isFinalTouchPreparing = false
            return@LaunchedEffect
        }

        val initialSyncCount = story.scenes.size.coerceAtMost(2)
        for (i in 0 until initialSyncCount) {
            if (!isActive) return@LaunchedEffect
            syncProgressLabel = "Syncing voice ${i + 1}/$initialSyncCount..."
            val txt = story.scenes[i].narration.trim()
            val pcm = if (txt.isEmpty()) null
            else tts.synthesizeToPcm(txt, voice, 1.0f, context.cacheDir)
            val durUs = pcm?.durationUs?.coerceAtLeast(900_000L) ?: estimatedSceneDurationUs(story.scenes[i])
            scenePcms[i] = pcm
            sceneDurationsUs[i] = durUs
            built.updateSceneSegmentTimings(i, pcm?.segmentTimings ?: emptyList(), durUs)
            synthesizedIndices[i] = true
            totalDurationMs = (computeTotalDurationUs() / 1000L).coerceAtLeast(1000L)
        }

        // Reset cleanly to frame 0 so video and audio launch in lockstep
        activeSceneIdx = 0
        sceneLocalUs = 0L
        currentPosMs = 0L
        built.renderScene(0, 0f, bitmap)
        frameTick++
        isFinalTouchPreparing = false

        if (autoPlayOnAppear) {
            isPlaying = true
        }

        // Sliding-window pre-synthesis keeps memory low even for 30-min (60+ scene) videos
        if (initialSyncCount < story.scenes.size) {
            launch(Dispatchers.Default) {
                while (isActive) {
                    val cur = activeSceneIdx.coerceIn(0, story.scenes.lastIndex)
                    val winEnd = (cur + 5).coerceAtMost(story.scenes.lastIndex)

                    // Evict old raw PCM buffers if cache grows large (lengths remain in sceneDurationsUs)
                    if (scenePcms.size > 14) {
                        val staleKeys = scenePcms.keys.filter { it < cur - 2 || it > cur + 8 }
                        for (k in staleKeys) {
                            scenePcms.remove(k)
                            synthesizedIndices.remove(k)
                        }
                    }

                    var synthesizedOne = false
                    for (i in cur..winEnd) {
                        if (!isActive) break
                        if (synthesizedIndices[i] != true) {
                            val txt = story.scenes[i].narration.trim()
                            val pcm = if (txt.isEmpty()) null
                            else tts.synthesizeToPcm(txt, voice, 1.0f, context.cacheDir)
                            val durUs = pcm?.durationUs?.coerceAtLeast(900_000L) ?: estimatedSceneDurationUs(story.scenes[i])
                            scenePcms[i] = pcm
                            sceneDurationsUs[i] = durUs
                            built.updateSceneSegmentTimings(i, pcm?.segmentTimings ?: emptyList(), durUs)
                            synthesizedIndices[i] = true
                            totalDurationMs = (computeTotalDurationUs() / 1000L).coerceAtLeast(1000L)
                            synthesizedOne = true
                            break
                        }
                    }
                    if (!synthesizedOne) {
                        delay(120L)
                    }
                }
            }
        }
    }

    // Auto-hide controls overlay after 3.5s while playing
    LaunchedEffect(showControls, isPlaying) {
        if (showControls && isPlaying) {
            delay(3500L)
            showControls = false
        }
    }

    // Handle mute/unmute transitions immediately during playback
    LaunchedEffect(isMuted) {
        if (isMuted) {
            tts.stop()
        } else if (isPlaying && animation != null && story.scenes.isNotEmpty()) {
            val idx = activeSceneIdx.coerceIn(0, story.scenes.lastIndex)
            val pcm = scenePcms[idx]
            if (pcm != null && sceneLocalUs < pcm.durationUs) {
                tts.playPcm(pcm, speedMultiplier, startOffsetUs = sceneLocalUs)
            }
        }
    }

    // Main playback loop with Audio-Completion Gate when unmuted
    LaunchedEffect(isPlaying, animation, speedMultiplier, audioStartRevision) {
        val anim = animation
        if (!isPlaying || anim == null || story.scenes.isEmpty()) {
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
        var effectiveSpeed = speedMultiplier.coerceIn(0.75f, 2.0f)
        var lastNanos = withFrameNanos { it }

        while (isActive) {
            val idx = activeSceneIdx.coerceIn(0, story.scenes.lastIndex)

            if (!isMuted && synthesizedIndices[idx] != true) {
                while (isActive && !isMuted && synthesizedIndices[idx] != true) {
                    delay(35L)
                }
                lastNanos = withFrameNanos { it }
            }

            if (startedSceneIdx != idx) {
                startedSceneIdx = idx
                val sc = story.scenes[idx]
                val pcm = scenePcms[idx]
                currentDrawUs = sceneDurationsUs[idx] ?: pcm?.durationUs?.coerceAtLeast(900_000L) ?: estimatedSceneDurationUs(sc)
                currentTotalUs = currentDrawUs + 650_000L

                if (!isMuted && pcm != null && sceneLocalUs < pcm.durationUs) {
                    effectiveSpeed = tts.playPcm(pcm, speedMultiplier, startOffsetUs = sceneLocalUs)
                } else {
                    tts.stop()
                    effectiveSpeed = speedMultiplier.coerceIn(0.75f, 2.0f)
                }
                lastNanos = withFrameNanos { it }
            }

            val advance = withFrameNanos { now ->
                val rawDeltaUs = ((now - lastNanos) / 1000L).coerceIn(0L, 100_000L)
                lastNanos = now

                val deltaUs = (rawDeltaUs * effectiveSpeed).toLong()
                sceneLocalUs = (sceneLocalUs + deltaUs).coerceAtMost(currentTotalUs)

                val visualDrawUs = kotlin.math.min(
                    currentDrawUs,
                    kotlin.math.max(2_200_000L, (currentDrawUs * 0.90f).toLong())
                )
                val drawProgress = (sceneLocalUs.toFloat() / visualDrawUs.toFloat()).coerceIn(0f, 1f)
                anim.renderScene(idx, drawProgress, bitmap)
                currentPosMs = (computeCurrentGlobalUs(idx, sceneLocalUs) / 1000L).coerceIn(0L, totalDurationMs)
                frameTick++

                val timelineDone = sceneLocalUs >= currentTotalUs
                val audioDone = isMuted || !tts.isSpeaking
                timelineDone && audioDone
            }

            if (advance) {
                if (idx >= story.scenes.lastIndex) {
                    playbackFinished = true
                    isPlaying = false
                    showControls = true
                    break
                } else {
                    activeSceneIdx = idx + 1
                    sceneLocalUs = 0L
                }
            }
        }
    }

    fun seekToFraction(fraction: Float) {
        val anim = animation ?: return
        val totalUs = computeTotalDurationUs()
        val targetUs = (fraction.coerceIn(0f, 1f) * totalUs).toLong()
        var acc = 0L
        var targetIdx = story.scenes.lastIndex.coerceAtLeast(0)
        var targetLocal = 0L
        for (i in story.scenes.indices) {
            val d = (sceneDurationsUs[i] ?: estimatedSceneDurationUs(story.scenes[i])) + 650_000L
            if (targetUs < acc + d || i == story.scenes.lastIndex) {
                targetIdx = i
                targetLocal = (targetUs - acc).coerceIn(0L, d)
                break
            }
            acc += d
        }
        tts.stop()
        activeSceneIdx = targetIdx
        sceneLocalUs = targetLocal
        playbackFinished = false
        val drawUs = sceneDurationsUs[targetIdx] ?: estimatedSceneDurationUs(story.scenes[targetIdx])
        anim.renderScene(targetIdx, (targetLocal.toFloat() / drawUs.toFloat()).coerceIn(0f, 1f), bitmap)
        currentPosMs = (targetUs / 1000L).coerceIn(0L, totalDurationMs)
        frameTick++
        if (isPlaying) audioStartRevision++
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFFFCFCF9))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = !isFinalTouchPreparing
            ) {
                showControls = !showControls
            }
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = story.title,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )
        Box(modifier = Modifier.size(if (frameTick >= 0) 0.dp else 0.dp))

        // Export progress badge if downloading/sharing MP4
        if (isExporting) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0xD90F172A),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(color = Color(0xFF38BDF8), strokeWidth = 2.dp, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(exportMessage.ifBlank { "Preparing MP4..." }, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        // Final Touch magic shimmer overlay while audio syncs so audio + video begin together
        AnimatedVisibility(
            visible = isFinalTouchPreparing,
            enter = fadeIn(),
            exit = fadeOut(animationSpec = tween(380)),
            modifier = Modifier.fillMaxSize()
        ) {
            FinalTouchMagicOverlay(subtitle = syncProgressLabel)
        }

        // Minimal bottom-right mute button when overlay is hidden (matches Screenshot 4!)
        AnimatedVisibility(
            visible = !showControls && !isFinalTouchPreparing,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = Color(0xDCE2E8F0),
                shadowElevation = 3.dp,
                modifier = Modifier
                    .size(34.dp)
                    .clickable { isMuted = !isMuted }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = if (isMuted) "Unmute" else "Mute",
                        tint = Color(0xFF0F172A),
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }

        // Full Video Controls Overlay when body tapped (matches Screenshot 5!)
        AnimatedVisibility(
            visible = showControls && !isFinalTouchPreparing,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0x66000000),
                                Color(0x22000000),
                                Color(0x88000000)
                            )
                        )
                    )
            ) {
                // Top-Right: Download + Share buttons
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xEBFFFFFF),
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .size(38.dp)
                            .clickable(enabled = !isExporting, onClick = onDownloadClick)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.Download,
                                contentDescription = "Download MP4",
                                tint = Color(0xFF0F172A),
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = Color(0xEBFFFFFF),
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .size(38.dp)
                            .clickable(enabled = !isExporting, onClick = onShareClick)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.Share,
                                contentDescription = "Share MP4",
                                tint = Color(0xFF0F172A),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Center: Large Play / Pause / Replay circle
                Surface(
                    shape = CircleShape,
                    color = Color(0xEBFFFFFF),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(54.dp)
                        .clickable {
                            if (isPlaying) {
                                isPlaying = false
                            } else {
                                if (playbackFinished) {
                                    activeSceneIdx = 0
                                    sceneLocalUs = 0L
                                    playbackFinished = false
                                }
                                isPlaying = true
                            }
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = when {
                                isPlaying -> Icons.Rounded.Pause
                                playbackFinished -> Icons.Rounded.Replay
                                else -> Icons.Rounded.PlayArrow
                            },
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color(0xFF0F172A),
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }

                // Bottom: Timestamp pill + Mute pill + Seekbar
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0xE6FFFFFF)
                        ) {
                            Text(
                                text = "${formatMmSs(currentPosMs)} / ${formatMmSs(totalDurationMs)}",
                                color = Color(0xFF0F172A),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }

                        Surface(
                            shape = CircleShape,
                            color = Color(0xE6FFFFFF),
                            modifier = Modifier
                                .size(34.dp)
                                .clickable { isMuted = !isMuted }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = if (isMuted) "Unmute" else "Mute",
                                    tint = Color(0xFF0F172A),
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(2.dp))

                    val sliderFrac = if (totalDurationMs > 0) (currentPosMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f) else 0f
                    Slider(
                        value = sliderFrac,
                        onValueChange = { seekToFraction(it) },
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color(0x66FFFFFF)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(24.dp)
                    )
                }
            }
        }
    }
}

private fun formatMmSs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
}

@Composable
private fun FinalTouchMagicOverlay(subtitle: String) {
    val transition = rememberInfiniteTransition(label = "final_touch_magic")
    val shimmerSweep by transition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1550, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_sweep"
    )
    val orbitAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbit"
    )
    val pulseScale by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xA6070B14)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Sweeping diagonal magic shimmer band
            val bandWidth = size.width * 0.42f
            val x = shimmerSweep * size.width
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color(0x3338BDF8),
                        Color(0x44A855F7),
                        Color.Transparent
                    ),
                    start = Offset(x - bandWidth, 0f),
                    end = Offset(x + bandWidth, size.height)
                )
            )

            // Orbiting sparkling magic dust particles around center
            val cx = size.width * 0.5f
            val cy = size.height * 0.46f
            val palette = listOf(Color(0xFF38BDF8), Color(0xFFA855F7), Color(0xFFFDE047), Color(0xFF34D399))
            for (i in 0 until 8) {
                val theta = orbitAngle + (i * (Math.PI * 2.0 / 8.0))
                val rx = 74f + (i % 3) * 18f
                val ry = 42f + (i % 2) * 14f
                val px = cx + (kotlin.math.cos(theta) * rx).toFloat()
                val py = cy + (kotlin.math.sin(theta) * ry).toFloat()
                val radius = 3.2f + (i % 3) * 1.4f
                drawCircle(
                    color = palette[i % palette.size].copy(alpha = 0.85f),
                    radius = radius,
                    center = Offset(px, py)
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color(0xDC0F172A),
            border = BorderStroke(1.dp, Color(0x6638BDF8))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color(0x3338BDF8),
                    modifier = Modifier
                        .size(34.dp)
                        .graphicsLayer {
                            scaleX = pulseScale
                            scaleY = pulseScale
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "Final touch",
                            tint = Color(0xFF7DD3FC),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Column {
                    Text(
                        text = "Final touch",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = subtitle,
                        color = Color(0xFFCBD5E1),
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

private const val VIDEO_CARD_W = 1024
private const val VIDEO_CARD_H = 576
