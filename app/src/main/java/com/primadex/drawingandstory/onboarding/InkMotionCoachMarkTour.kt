package com.primadex.drawingandstory.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

private val TourAccent = Color(0xFF38BDF8)
private val TourIndigo = Color(0xFF6366F1)
private val TourCard = Color(0xFF111827)
private val TourBorder = Color(0xFF334155)
private val TourTextMain = Color(0xFFF8FAFC)
private val TourTextMuted = Color(0xFFB6C2D4)
private val TourGreen = Color(0xFF34D399)

/**
 * Registers this composable's bounds in root/window coordinates so the coach-mark
 * overlay can point at (highlight) the real UI element.
 */
fun Modifier.tourTarget(id: String, targets: MutableMap<String, Rect>): Modifier =
    this.onGloballyPositioned { coords: LayoutCoordinates ->
        if (coords.isAttached) {
            val pos = coords.positionInRoot()
            targets[id] = Rect(
                left = pos.x,
                top = pos.y,
                right = pos.x + coords.size.width,
                bottom = pos.y + coords.size.height
            )
        }
    }

private data class CoachMarkStep(
    val targetId: String?,
    val badge: String,
    val title: String,
    val body: String,
    val tips: List<String> = emptyList()
)

private val COACH_STEPS = listOf(
    CoachMarkStep(
        targetId = "menu",
        badge = "1 • HISTORY & NEW CHAT",
        title = "≡ Menu — History aur New Chat",
        body = "Top-left menu se aapki purani chats aur saved creations khulti hain. Nayi video ke liye yahin se New Chat start karo.",
        tips = listOf(
            "Purani video wapas dekhne ke liye History use karo.",
            "Har chat save rehti hai — baad me bhi khol sakte ho."
        )
    ),
    CoachMarkStep(
        targetId = "wallet",
        badge = "2 • WALLET & PROFILE",
        title = "Wallet / Profile chip (Top-Right)",
        body = "Yahan dikhta hai: 'Sign In', aapke bache hue Pro seconds (jaise 15m), ya 'Pro Plans'. Tap karne par sign-in / wallet / profile sheet khulti hai.",
        tips = listOf(
            "Pro Plans (₹49 / ₹99 / ₹149) khareedne ke liye yahin tap karo.",
            "Profile sheet me 'How to use', Terms, Privacy aur 'Sign Out (Logout)' milta hai."
        )
    ),
    CoachMarkStep(
        targetId = "plus",
        badge = "3 • + BUTTON (FILES & SETTINGS)",
        title = "+ button — Files, Voice, Duration & Speed",
        body = "Script ya notes attach karne ke liye + tap karo (.txt, .md, .json). Voice (Hindi/English), video duration aur speed bhi yahin se set hote hain.",
        tips = listOf(
            "Files system document picker se choose hoti hain.",
            "Voice & duration badalne ke liye + sheet kholo."
        )
    ),
    CoachMarkStep(
        targetId = "composer",
        badge = "4 • TOPIC / SCRIPT INPUT",
        title = "Yahan apna topic ya script likho",
        body = "Text box me topic ya poora script likho. Yahan likha content hi aapke whiteboard video ka base banta hai.",
        tips = listOf(
            "Chhota topic ya 10,000+ characters ka script paste kar sakte ho."
        )
    ),
    CoachMarkStep(
        targetId = "model",
        badge = "5 • AI MODEL SELECTOR",
        title = "Model choose karo — Free ya Pro",
        body = "▾ tap karke AI model badlo: Gemma 4 E2B (Offline, 100% FREE) ya DeepSeek Flash (Cloud Pro, seconds use karta hai).",
        tips = listOf(
            "Offline Gemma 4 E2B ke liye internet ya seconds ki zaroorat nahi.",
            "DeepSeek Flash ke liye Pro seconds chahiye — minimum 60s per video."
        )
    ),
    CoachMarkStep(
        targetId = "send",
        badge = "6 • VOICE / SEND",
        title = "Mic se bolo ya ↑ se Generate karo",
        body = "Input khali ho to mic button aapki awaaz sun leta hai. Text likhte hi ye ↑ Send button ban jata hai — tap karte hi AI video banana shuru.",
        tips = listOf(
            "Generate karte time 'Ink Dash' mini-game dikhta hai.",
            "Video pe tap karke Download / Share / Play/Pause / Mute karo."
        )
    ),
    CoachMarkStep(
        targetId = null,
        badge = "7 • PLANS, LOGOUT & MORE",
        title = "Sab set hai! Ek nazar aur",
        body = "InkMotion use karna ab aasan hai — ye aakhri zaroori baatein yaad rakho.",
        tips = listOf(
            "Pro Plans: ₹49 = 15 min (900s) • ₹99 = 35 min (2100s) • ₹149 = 1 Hour (3600s). Google Play se pay karte hi seconds turant wallet me add ho jaate hain.",
            "Offline Gemma 4 E2B videos bilkul FREE hain — koi seconds nahi lagte.",
            "Logout: Wallet/Profile chip tap karo → Profile sheet me sabse neeche red 'Sign Out' button.",
            "Delete Account: Profile sheet ke 'Delete Account' se account & data permanently delete hota hai.",
            "Ye guide dobara dekhne ke liye: Profile sheet → 'How to use InkMotion'."
        )
    )
)

/**
 * In-UI coach-mark overlay: dims the screen, cuts a spotlight hole around the real
 * UI element and shows a pointing info card next to it.
 *
 * Purely explicit step index (0..last) — no hidden state.
 */
@Composable
fun InkMotionCoachMarkOverlay(
    targets: Map<String, Rect>,
    onFinish: () -> Unit
) {
    var stepIndex by rememberSaveable { mutableIntStateOf(0) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var cardSize by remember { mutableStateOf(IntSize.Zero) }

    val safeIndex = stepIndex.coerceIn(0, COACH_STEPS.lastIndex)
    val step = COACH_STEPS[safeIndex]
    val isLast = safeIndex == COACH_STEPS.lastIndex
    val density = LocalDensity.current

    fun finishTour() = onFinish()
    fun goNext() {
        if (isLast) finishTour() else stepIndex = safeIndex + 1
    }
    fun goBack() {
        if (safeIndex > 0) stepIndex = safeIndex - 1 else finishTour()
    }

    BackHandler { goBack() }

    val screenPadPx = with(density) { 14.dp.toPx() }
    val gapPx = with(density) { 14.dp.toPx() }
    val holePadPx = with(density) { 7.dp.toPx() }
    val maxCardWidthPx = with(density) { 350.dp.toPx() }
    val cardWidthPx = if (rootSize.width > 0) {
        minOf(maxCardWidthPx, (rootSize.width - screenPadPx * 2).coerceAtLeast(200f))
    } else maxCardWidthPx

    val rawTarget = step.targetId?.let { targets[it] }
    val targetRect = rawTarget?.let { clampRect(it, rootSize, holePadPx) }

    var cardXPx = ((rootSize.width - cardWidthPx) / 2f)
    var cardYPx = ((rootSize.height - cardSize.height) / 2f)
    if (targetRect != null && cardSize.height > 0 && rootSize.width > 0) {
        cardXPx = (targetRect.center.x - cardWidthPx / 2f)
            .coerceIn(screenPadPx, (rootSize.width - cardWidthPx - screenPadPx).coerceAtLeast(screenPadPx))
        val belowY = targetRect.bottom + gapPx
        val aboveY = targetRect.top - gapPx - cardSize.height
        cardYPx = when {
            belowY + cardSize.height <= rootSize.height - screenPadPx -> belowY
            aboveY >= screenPadPx -> aboveY
            else -> ((rootSize.height - cardSize.height) / 2f).coerceAtLeast(screenPadPx)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(60f)
            .onSizeChanged { rootSize = it }
    ) {
        // Scrim + spotlight hole (also absorbs all touches so underlying UI can't be clicked)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { /* absorb clicks */ }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val hole = targetRect?.let {
                    clampRect(it, IntSize(size.width.roundToInt(), size.height.roundToInt()), 0f)
                }
                val corner = CornerRadius(18.dp.toPx(), 18.dp.toPx())
                val scrimPath = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(Rect(0f, 0f, size.width, size.height))
                    if (hole != null) {
                        addRoundRect(RoundRect(rect = hole, cornerRadius = corner))
                    }
                }
                drawPath(scrimPath, Color.Black.copy(alpha = 0.80f))
                if (hole != null) {
                    drawRoundRect(
                        color = TourAccent.copy(alpha = 0.28f),
                        topLeft = hole.topLeft,
                        size = hole.size,
                        cornerRadius = corner,
                        style = Stroke(width = 7.dp.toPx())
                    )
                    drawRoundRect(
                        color = TourAccent,
                        topLeft = hole.topLeft,
                        size = hole.size,
                        cornerRadius = corner,
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                }
            }
        }

        // Tooltip / pointing info card
        Surface(
            modifier = Modifier
                .offset { IntOffset(cardXPx.roundToInt(), cardYPx.roundToInt()) }
                .width(with(density) { cardWidthPx.toDp() })
                .onSizeChanged { cardSize = it },
            shape = RoundedCornerShape(20.dp),
            color = TourCard,
            border = BorderStroke(1.dp, TourBorder),
            shadowElevation = 12.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = TourAccent.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, TourAccent.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = step.badge,
                            color = TourAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Text(
                        text = "${safeIndex + 1} / ${COACH_STEPS.size}",
                        color = TourTextMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Text(
                    text = step.title,
                    color = TourTextMain,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 22.sp
                )

                Text(
                    text = step.body,
                    color = TourTextMuted,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )

                step.tips.forEach { tip ->
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("•", color = TourAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = tip,
                            color = TourTextMuted,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                }

                Spacer(Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { finishTour() }) {
                        Text(
                            text = "Skip",
                            color = TourTextMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (safeIndex > 0) {
                        OutlinedButton(
                            onClick = { goBack() },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, TourBorder),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TourTextMain),
                            modifier = Modifier.height(40.dp)
                        ) {
                            Text("Back", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    Button(
                        onClick = { goNext() },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isLast) TourGreen else TourAccent,
                            contentColor = Color(0xFF04101C)
                        ),
                        modifier = Modifier.height(40.dp)
                    ) {
                        Text(
                            text = if (isLast) "Done — Start Creating" else "Next →",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

private fun clampRect(r: Rect, size: IntSize, pad: Float): Rect {
    if (size.width <= 0 || size.height <= 0) {
        return Rect(
            left = r.left - pad,
            top = r.top - pad,
            right = r.right + pad,
            bottom = r.bottom + pad
        )
    }
    val w = size.width.toFloat()
    val h = size.height.toFloat()
    val l = (r.left - pad).coerceIn(0f, w)
    val t = (r.top - pad).coerceIn(0f, h)
    val rr = (r.right + pad).coerceIn(0f, w)
    val b = (r.bottom + pad).coerceIn(0f, h)
    return Rect(l, t, maxOf(l, rr), maxOf(t, b))
}
