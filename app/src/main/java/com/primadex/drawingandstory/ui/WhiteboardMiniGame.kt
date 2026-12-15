package com.primadex.drawingandstory.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private enum class DropKind { INK_BLUE, INK_GOLD, ERASER }

private data class FallingToken(
    val id: Long,
    var xFrac: Float,
    var yFrac: Float,
    val speed: Float,
    val kind: DropKind
)

/**
 * Interactive Whiteboard Mini-Game ("Ink Dash") shown directly on the whiteboard canvas
 * while AI generates the storyboard or renders video; auto-closes once generation finishes.
 */
@Composable
fun WhiteboardMiniGame(
    statusText: String,
    modifier: Modifier = Modifier
) {
    var paddleX by remember { mutableFloatStateOf(0.5f) }
    var score by remember { mutableIntStateOf(0) }
    var bestScore by remember { mutableIntStateOf(0) }
    var combo by remember { mutableIntStateOf(0) }
    var gameOver by remember { mutableStateOf(false) }
    var canvasWidthPx by remember { mutableFloatStateOf(800f) }
    var frameCounter by remember { mutableIntStateOf(0) }

    val tokens = remember { mutableStateListOf<FallingToken>() }

    fun resetGame() {
        tokens.clear()
        score = 0
        combo = 0
        gameOver = false
        paddleX = 0.5f
    }

    LaunchedEffect(gameOver) {
        if (gameOver) return@LaunchedEffect
        var lastNanos = withFrameNanos { it }
        var spawnAccum = 0f
        var idCounter = 1L

        while (true) {
            withFrameNanos { now ->
                val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = now
                spawnAccum += dt

                val spawnEvery = (0.58f - (score / 600f).coerceAtMost(0.28f))
                if (spawnAccum >= spawnEvery) {
                    spawnAccum = 0f
                    val r = Random.nextFloat()
                    val kind = when {
                        r < 0.24f -> DropKind.ERASER
                        r < 0.42f -> DropKind.INK_GOLD
                        else -> DropKind.INK_BLUE
                    }
                    tokens.add(
                        FallingToken(
                            id = idCounter++,
                            xFrac = Random.nextFloat() * 0.86f + 0.07f,
                            yFrac = -0.05f,
                            speed = 0.34f + Random.nextFloat() * 0.22f + (score / 900f).coerceAtMost(0.25f),
                            kind = kind
                        )
                    )
                }

                val paddleHalfW = 0.105f
                val catchTop = 0.81f
                val catchBottom = 0.90f

                val iter = tokens.listIterator()
                while (iter.hasNext()) {
                    val t = iter.next()
                    t.yFrac += t.speed * dt
                    val hitY = t.yFrac in catchTop..catchBottom
                    val hitX = abs(t.xFrac - paddleX) <= paddleHalfW
                    if (hitY && hitX) {
                        when (t.kind) {
                            DropKind.INK_BLUE -> {
                                combo++
                                score += 10 + (combo.coerceAtMost(5) * 2)
                                if (score > bestScore) bestScore = score
                            }
                            DropKind.INK_GOLD -> {
                                combo += 2
                                score += 25 + (combo.coerceAtMost(5) * 3)
                                if (score > bestScore) bestScore = score
                            }
                            DropKind.ERASER -> {
                                combo = 0
                                score = (score - 15).coerceAtLeast(0)
                                if (score == 0 && tokens.size > 4) gameOver = true
                            }
                        }
                        iter.remove()
                    } else if (t.yFrac > 1.08f) {
                        if (t.kind != DropKind.ERASER) combo = 0
                        iter.remove()
                    }
                }
                frameCounter++
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFFFCFCF9))
            .onSizeChanged { canvasWidthPx = it.width.toFloat().coerceAtLeast(100f) }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    if (gameOver) resetGame()
                    else paddleX = (offset.x / canvasWidthPx).coerceIn(0.11f, 0.89f)
                }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    change.consume()
                    paddleX = (change.position.x / canvasWidthPx).coerceIn(0.11f, 0.89f)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            frameCounter // trigger redraw every frame
            val w = size.width
            val h = size.height

            // Whiteboard dot grid
            val step = (w / 24f).coerceAtLeast(24f)
            var gx = step
            while (gx < w) {
                var gy = step
                while (gy < h) {
                    drawCircle(Color(0x4594A3B8), radius = 1.6f, center = Offset(gx, gy))
                    gy += step
                }
                gx += step
            }

            // Falling ink drops & red erasers
            for (t in tokens) {
                val cx = t.xFrac * w
                val cy = t.yFrac * h
                when (t.kind) {
                    DropKind.INK_BLUE -> {
                        val r = w * 0.022f
                        drawCircle(Color(0xFF0EA5E9), radius = r, center = Offset(cx, cy))
                        drawCircle(Color(0xFF1E293B), radius = r, center = Offset(cx, cy), style = Stroke(width = 2.5f))
                    }
                    DropKind.INK_GOLD -> {
                        val r = w * 0.026f
                        val star = Path().apply {
                            for (i in 0 until 10) {
                                val rad = if (i % 2 == 0) r else r * 0.48f
                                val ang = (i * 36.0 - 90.0) * Math.PI / 180.0
                                val px = cx + (cos(ang) * rad).toFloat()
                                val py = cy + (sin(ang) * rad).toFloat()
                                if (i == 0) moveTo(px, py) else lineTo(px, py)
                            }
                            close()
                        }
                        drawPath(star, Color(0xFFFACC15))
                        drawPath(star, Color(0xFFB45309), style = Stroke(width = 2.5f))
                    }
                    DropKind.ERASER -> {
                        val ew = w * 0.048f
                        val eh = w * 0.030f
                        drawRoundRect(
                            color = Color(0xFFF43F5E),
                            topLeft = Offset(cx - ew / 2f, cy - eh / 2f),
                            size = Size(ew, eh),
                            cornerRadius = CornerRadius(8f, 8f)
                        )
                        drawRoundRect(
                            color = Color(0xFF881337),
                            topLeft = Offset(cx - ew / 2f, cy - eh / 2f),
                            size = Size(ew, eh),
                            cornerRadius = CornerRadius(8f, 8f),
                            style = Stroke(width = 2.5f)
                        )
                    }
                }
            }

            // Whiteboard marker paddle
            val pw = w * 0.21f
            val ph = (h * 0.048f).coerceIn(18f, 28f)
            val px = paddleX * w - pw / 2f
            val py = h * 0.84f
            drawRoundRect(
                color = Color(0xFF1E293B),
                topLeft = Offset(px, py),
                size = Size(pw, ph),
                cornerRadius = CornerRadius(ph / 2f, ph / 2f)
            )
            drawRoundRect(
                color = Color(0xFF38BDF8),
                topLeft = Offset(px + pw * 0.18f, py + ph * 0.28f),
                size = Size(pw * 0.64f, ph * 0.44f),
                cornerRadius = CornerRadius(ph / 4f, ph / 4f)
            )
        }

        // Top HUD: AI Generating Status + Score
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0xEB0F172A),
                shadowElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        color = Color(0xFF38BDF8),
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = statusText.ifBlank { "Generating animation..." },
                        color = Color(0xFFF8FAFC),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0xEBFFFFFF),
                shadowElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.SportsEsports,
                        contentDescription = null,
                        tint = Color(0xFF0284C7),
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "Score: $score  Best: $bestScore",
                        color = Color(0xFF0F172A),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(
                        onClick = { resetGame() },
                        modifier = Modifier.size(22.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "Restart game",
                            tint = Color(0xFF475569),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }

        // Subtle helper hint at bottom
        if (score == 0 && !gameOver) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xE6FFFFFF),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Mini-Game: Ink Dash",
                        color = Color(0xFF0F172A),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Text(
                        text = "Slide to catch blue ink & gold stars, dodge red erasers!\nAuto-closes as soon as your animation is ready.",
                        color = Color(0xFF475569),
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                }
            }
        } else if (gameOver) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xF20F172A),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Oops! Hit an eraser", color = Color(0xFFFCA5A5), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("Tap anywhere to play again", color = Color(0xFFE2E8F0), fontSize = 11.sp)
                }
            }
        }
    }
}
