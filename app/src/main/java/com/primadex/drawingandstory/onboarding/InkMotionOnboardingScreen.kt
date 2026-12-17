package com.primadex.drawingandstory.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val OnboardBgTop = Color(0xFF070B14)
private val OnboardBgBottom = Color(0xFF05070C)
private val OnboardCard = Color(0xFF121826)
private val OnboardBorder = Color(0xFF263247)
private val OnboardTextMain = Color(0xFFF8FAFC)
private val OnboardTextMuted = Color(0xFF94A3B8)
private val OnboardAccent = Color(0xFF38BDF8)
private val OnboardIndigo = Color(0xFF6366F1)
private val OnboardGreen = Color(0xFF34D399)
private val OnboardAmber = Color(0xFFFBBF24)

private data class OnboardingPoint(
    val icon: ImageVector,
    val heading: String,
    val detail: String,
    val tint: Color = OnboardAccent
)

private data class OnboardingSlide(
    val badge: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val accent: Color,
    val points: List<OnboardingPoint>
)

private val ONBOARDING_SLIDES = listOf(
    OnboardingSlide(
        badge = "WELCOME • स्वागत है",
        title = "InkMotion — Topic se Video, Seconds me!",
        subtitle = "Kisi bhi topic ya script ko whiteboard explainer video me badlo — Hindi aur English dono me.",
        icon = Icons.Rounded.AutoStories,
        accent = OnboardAccent,
        points = listOf(
            OnboardingPoint(
                icon = Icons.Rounded.AutoAwesome,
                heading = "Kya hota hai?",
                detail = "AI aapke topic ka storyboard, drawings, diagrams aur voice narration banata hai — ready-to-share MP4 video."
            ),
            OnboardingPoint(
                icon = Icons.Rounded.Psychology,
                heading = "2 AI Modes",
                detail = "Gemma 4 E2B — 100% offline aur FREE. DeepSeek Flash — cloud par powerful, Pro seconds se chalta hai.",
                tint = OnboardIndigo
            ),
            OnboardingPoint(
                icon = Icons.Rounded.VerifiedUser,
                heading = "Secure Account",
                detail = "Google Sign-In ya Email/Password se login karo. Payments Google Play se 100% secure hote hain.",
                tint = OnboardGreen
            )
        )
    ),
    OnboardingSlide(
        badge = "STEP 1 • Topic do",
        title = "Apna topic bolo ya likho",
        subtitle = "Neeche wale composer bar se video banao — Hindi ya English, jo bhi comfortable ho.",
        icon = Icons.Rounded.Mic,
        accent = OnboardAccent,
        points = listOf(
            OnboardingPoint(
                icon = Icons.Rounded.AttachFile,
                heading = "+ (Plus) button — Files",
                detail = "Script ya notes attach karo (.txt, .md, .json). File system picker se choose hoti hai — koi permission nahi chahiye."
            ),
            OnboardingPoint(
                icon = Icons.Rounded.Mic,
                heading = "Mic button — Voice Input",
                detail = "Bol kar topic bolo — app aapki awaaz ko text me convert kar leta hai."
            ),
            OnboardingPoint(
                icon = Icons.Rounded.Psychology,
                heading = "▾ Model Selector",
                detail = "DeepSeek Flash (Cloud Pro) ya Gemma 4 E2B (Free Offline) choose karo. Offline model me internet ki zarurat nahi."
            ),
            OnboardingPoint(
                icon = Icons.Rounded.ArrowUpward,
                heading = "↑ Send button",
                detail = "Tap karte hi AI video generation start ho jayega.",
                tint = OnboardGreen
            )
        )
    ),
    OnboardingSlide(
        badge = "STEP 2 • AI Video",
        title = "AI aapka whiteboard video banata hai",
        subtitle = "Storyboard, diagrams, formulas, maps aur voice-over — sab automatically.",
        icon = Icons.Rounded.Movie,
        accent = OnboardIndigo,
        points = listOf(
            OnboardingPoint(
                icon = Icons.Rounded.PlayCircleOutline,
                heading = "Ink Dash Mini-Game",
                detail = "Jab AI generate kar raha hota hai tab chhota game dikhta hai — wait karna interesting ho jata hai."
            ),
            OnboardingPoint(
                icon = Icons.Rounded.AutoAwesome,
                heading = "Auto-Generated Storyboard",
                detail = "Scenes, whiteboard drawings, equations, timeline aur maps AI khud draw karta hai."
            ),
            OnboardingPoint(
                icon = Icons.Rounded.RecordVoiceOver,
                heading = "Voice Narration",
                detail = "Video ready hote hi muted auto-play start hota hai. Voice Hindi ya English choose kar sakte ho.",
                tint = OnboardGreen
            )
        )
    ),
    OnboardingSlide(
        badge = "STEP 3 • Video Controls",
        title = "Video ko control karo",
        subtitle = "Video pe tap karke saare controls dekho — download, share aur playback.",
        icon = Icons.Rounded.PlayCircleOutline,
        accent = OnboardAccent,
        points = listOf(
            OnboardingPoint(
                icon = Icons.Rounded.PlayCircleOutline,
                heading = "Tap on Video",
                detail = "Video ke upar tap karo — Play/Pause, Seekbar, Mute/Unmute buttons dikhenge."
            ),
            OnboardingPoint(
                icon = Icons.Rounded.Download,
                heading = "Download button",
                detail = "HD MP4 video aapke phone ke Movies/InkMotion folder me save hoti hai."
            ),
            OnboardingPoint(
                icon = Icons.Rounded.Share,
                heading = "Share button",
                detail = "WhatsApp, YouTube ya kisi bhi app me video directly share karo."
            ),
            OnboardingPoint(
                icon = Icons.Rounded.Speed,
                heading = "Voice • Duration • Speed",
                detail = "Voice (Hindi/English male/female), video duration (30s–3m) aur playback speed (1x / 1.5x / 2x) change kar sakte ho.",
                tint = OnboardAmber
            )
        )
    ),
    OnboardingSlide(
        badge = "STEP 4 • Plans & Seconds",
        title = "Pro Plans kaise le aur seconds kaise lagte hain",
        subtitle = "Offline Gemma 4 E2B bilkul FREE hai. Cloud DeepSeek ke liye Pro Video Packs hain.",
        icon = Icons.Rounded.Bolt,
        accent = OnboardAmber,
        points = listOf(
            OnboardingPoint(
                icon = Icons.Rounded.Bolt,
                heading = "Top-right Quota Chip",
                detail = "Kitne seconds bache hain wahan dikhta hai. Us pe tap karo to Plans & Wallet khul jata hai.",
                tint = OnboardAmber
            ),
            OnboardingPoint(
                icon = Icons.Rounded.AutoAwesome,
                heading = "3 Pro Packs (Google Play se)",
                detail = "Starter ₹49 = 15 min • Creator ₹99 = 35 min • Pro ₹149 = 1 Hour. UPI / Card / Play Balance se secure payment.",
                tint = OnboardGreen
            ),
            OnboardingPoint(
                icon = Icons.Rounded.CheckCircle,
                heading = "Instant Seconds",
                detail = "Payment confirm hote hi seconds turant aapke wallet me add ho jaate hain. Cloud DeepSeek video par minimum 60 seconds charge hote hain.",
                tint = OnboardGreen
            ),
            OnboardingPoint(
                icon = Icons.Rounded.Movie,
                heading = "Offline = Free",
                detail = "Gemma 4 E2B se banayi gayi offline videos par koi seconds nahi lagte — unlimited free.",
                tint = OnboardGreen
            )
        )
    ),
    OnboardingSlide(
        badge = "STEP 5 • Account & Logout",
        title = "History, Account aur Logout",
        subtitle = "Sab kuch ek jagah — purani chats, wallet, legal pages aur sign out.",
        icon = Icons.Rounded.AccountCircle,
        accent = OnboardIndigo,
        points = listOf(
            OnboardingPoint(
                icon = Icons.Rounded.Menu,
                heading = "≡ Menu (Top-Left)",
                detail = "Purani chats ki history kholo, nayi chat shuru karo, ya saved creations dekho."
            ),
            OnboardingPoint(
                icon = Icons.Rounded.AccountCircle,
                heading = "Profile Avatar (Top-Right)",
                detail = "Wallet, 'Add More Pro Minutes', 'How to use InkMotion', Terms & Privacy Policy sab yahan milte hain."
            ),
            OnboardingPoint(
                icon = Icons.AutoMirrored.Rounded.Logout,
                heading = "Logout = Sign Out",
                detail = "Profile sheet me sabse neeche red 'Sign Out' button hai — usse aap logout ho jaate ho.",
                tint = OnboardAmber
            ),
            OnboardingPoint(
                icon = Icons.Rounded.DeleteForever,
                heading = "Delete Account",
                detail = "Profile sheet me 'Delete Account' se apna account aur data permanently delete kar sakte ho.",
                tint = Color(0xFFF87171)
            ),
            OnboardingPoint(
                icon = Icons.Rounded.Gavel,
                heading = "Legal Pages",
                detail = "Terms & Conditions, Privacy Policy aur Account Deletion page primadex.online/inkmotion par hamesha available hain.",
                tint = OnboardTextMuted
            )
        )
    )
)

/**
 * First-launch / replayable onboarding guide for InkMotion.
 * Uses a simple explicit step index (0..last) — no hidden state.
 */
@Composable
fun InkMotionOnboardingScreen(
    isReplay: Boolean = false,
    onFinish: () -> Unit
) {
    var step by rememberSaveable { mutableStateOf(0) }
    val slide = ONBOARDING_SLIDES[step.coerceIn(0, ONBOARDING_SLIDES.lastIndex)]
    val isLast = step >= ONBOARDING_SLIDES.lastIndex

    fun goNext() {
        if (isLast) onFinish() else step += 1
    }

    fun goBack() {
        if (step > 0) step -= 1 else onFinish()
    }

    BackHandler { goBack() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(OnboardBgTop, Color(0xFF0B1220), OnboardBgBottom)))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Brush.linearGradient(listOf(OnboardAccent, OnboardIndigo))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.AutoStories, contentDescription = null, tint = Color.White, modifier = Modifier.size(17.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "InkMotion Guide",
                        color = OnboardTextMain,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                TextButton(onClick = onFinish) {
                    Text(
                        text = if (isReplay) "Close" else "Skip",
                        color = OnboardTextMuted,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Step counter
            Text(
                text = "Step ${step + 1} of ${ONBOARDING_SLIDES.size}",
                color = slide.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )

            // Scrollable slide content
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(top = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(slide.accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = slide.icon,
                        contentDescription = null,
                        tint = slide.accent,
                        modifier = Modifier.size(32.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = slide.accent.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, slide.accent.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = slide.badge,
                        color = slide.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }

                Text(
                    text = slide.title,
                    color = OnboardTextMain,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 30.sp
                )

                Text(
                    text = slide.subtitle,
                    color = OnboardTextMuted,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )

                Spacer(Modifier.height(2.dp))

                slide.points.forEach { point ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = OnboardCard,
                        border = BorderStroke(1.dp, OnboardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(point.tint.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = point.icon,
                                    contentDescription = null,
                                    tint = point.tint,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = point.heading,
                                    color = OnboardTextMain,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = point.detail,
                                    color = OnboardTextMuted,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                    }
                }
            }

            // Dots indicator
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ONBOARDING_SLIDES.indices.forEach { index ->
                    val selected = index == step
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .size(width = if (selected) 22.dp else 7.dp, height = 7.dp)
                            .clip(CircleShape)
                            .background(if (selected) slide.accent else OnboardBorder)
                            .clickable { step = index }
                    )
                }
            }

            // Bottom actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (step > 0) {
                    OutlinedButton(
                        onClick = { goBack() },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, OnboardBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = OnboardTextMain),
                        modifier = Modifier.height(50.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Back", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Button(
                    onClick = { goNext() },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isLast) OnboardGreen else slide.accent,
                        contentColor = Color(0xFF04101C)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Text(
                        text = if (isLast) "Get Started — Start Creating" else "Next",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}
