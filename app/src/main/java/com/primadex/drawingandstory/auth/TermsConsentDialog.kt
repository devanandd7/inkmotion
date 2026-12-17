package com.primadex.drawingandstory.auth

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat

object InkMotionLegalPrefs {
    private const val PREFS_NAME = "inkmotion_legal_prefs"
    private const val KEY_CONSENT_VERSION = "terms_consent_version"
    private const val KEY_CONSENT_AT_MS = "terms_consent_at_ms"
    private const val KEY_FILE_PROMPT_SHOWN = "file_permission_prompt_shown"
    private const val KEY_ONBOARDING_SEEN = "onboarding_seen_v1"

    const val CURRENT_CONSENT_VERSION = "1.0"
    const val PRIVACY_POLICY_URL = "https://www.primadex.online/inkmotion/privacy-policy"
    const val TERMS_URL = "https://www.primadex.online/inkmotion/terms"
    const val ACCOUNT_DELETION_URL = "https://www.primadex.online/inkmotion/account-deletion"

    fun isTermsAccepted(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_CONSENT_VERSION, null) == CURRENT_CONSENT_VERSION
    }

    fun acceptTerms(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CONSENT_VERSION, CURRENT_CONSENT_VERSION)
            .putLong(KEY_CONSENT_AT_MS, System.currentTimeMillis())
            .apply()
    }

    fun hasShownFilePermissionPrompt(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_FILE_PROMPT_SHOWN, false)
    }

    fun markFilePermissionPromptShown(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_FILE_PROMPT_SHOWN, true)
            .apply()
    }

    fun isOnboardingSeen(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ONBOARDING_SEEN, false)
    }

    fun markOnboardingSeen(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ONBOARDING_SEEN, true)
            .apply()
    }

    fun mediaPermissionsToRequest(): Array<String> {
        val perms = mutableListOf(
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_IMAGES
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            perms.add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        }
        return perms.toTypedArray()
    }

    fun hasMediaAccess(context: Context): Boolean {
        val videoGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_VIDEO
        ) == PackageManager.PERMISSION_GRANTED
        val imagesGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_IMAGES
        ) == PackageManager.PERMISSION_GRANTED
        val partialSelected = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            false
        }
        return videoGranted || imagesGranted || partialSelected
    }
}

private val LegalCardBg = Color(0xFF131720)
private val LegalSurface = Color(0xFF0B0E14)
private val LegalBorder = Color(0xFF273043)
private val LegalAccent = Color(0xFF38BDF8)
private val LegalIndigo = Color(0xFF6366F1)
private val LegalTextMain = Color(0xFFF8FAFC)
private val LegalTextMuted = Color(0xFF94A3B8)

@Composable
fun InkMotionTermsConsentDialog(
    onAccepted: () -> Unit
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var agreed by rememberSaveable { mutableStateOf(false) }
    var showFullOfflineSummary by rememberSaveable { mutableStateOf(false) }

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = LegalCardBg,
            border = BorderStroke(1.dp, LegalBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Brush.linearGradient(listOf(LegalAccent, LegalIndigo))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Gavel,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Welcome to InkMotion",
                            color = LegalTextMain,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Review Terms & Privacy Policy before continuing",
                            color = LegalTextMuted,
                            fontSize = 12.sp
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = LegalSurface,
                    border = BorderStroke(1.dp, LegalBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Key Highlights",
                            color = LegalAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        LegalBullet("Accounts & Sync: Google Sign-In / Email auth stores your profile and Pro video quota securely on Supabase.")
                        LegalBullet("AI Modes: Offline Gemma 4 E2B runs locally on your phone (Free). Cloud DeepSeek routes prompts securely when you use paid Pro Video Packs.")
                        LegalBullet("Billing Rules: Pro Packs (15m / 35m / 1hr) are billed via Google Play. Cloud DeepSeek charges a minimum of 60s per video generation.")
                        LegalBullet("Files & Diagnostics: Exported MP4 videos save locally to Movies/InkMotion. Crash & reliability diagnostics help keep InkMotion stable.")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { runCatching { uriHandler.openUri(InkMotionLegalPrefs.TERMS_URL) } },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, LegalBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = LegalAccent),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Terms & Conditions", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(13.dp))
                    }
                    OutlinedButton(
                        onClick = { runCatching { uriHandler.openUri(InkMotionLegalPrefs.PRIVACY_POLICY_URL) } },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, LegalBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = LegalAccent),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Privacy Policy", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(13.dp))
                    }
                }

                Text(
                    text = if (showFullOfflineSummary) "Hide offline legal summary ▲" else "Read full offline summary ▼",
                    color = LegalTextMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.clickable { showFullOfflineSummary = !showFullOfflineSummary }
                )

                if (showFullOfflineSummary) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = LegalSurface,
                        border = BorderStroke(1.dp, LegalBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Operator: Primadex (primadex.online@gmail.com). By agreeing, you confirm you are at least 13 years old, " +
                                "will not generate unlawful or abusive content, and understand AI-generated diagrams/narration should be reviewed before distribution. " +
                                "We never sell personal data. Account & data deletion is available anytime at primadex.online/inkmotion/account-deletion.",
                            color = LegalTextMuted,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { agreed = !agreed }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = agreed,
                        onCheckedChange = { agreed = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = LegalAccent,
                            uncheckedColor = LegalTextMuted,
                            checkmarkColor = Color(0xFF04101C)
                        )
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "I am 13+ years old and agree to InkMotion's Terms & Conditions and Privacy Policy.",
                        color = LegalTextMain,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }

                Button(
                    onClick = {
                        InkMotionLegalPrefs.acceptTerms(context)
                        onAccepted()
                    },
                    enabled = agreed,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LegalAccent,
                        contentColor = Color(0xFF04101C),
                        disabledContainerColor = Color(0xFF1E293B),
                        disabledContentColor = LegalTextMuted
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Agree & Continue", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun InkMotionFilePermissionDialog(
    onAllowClick: () -> Unit,
    onSkipClick: () -> Unit
) {
    Dialog(
        onDismissRequest = onSkipClick,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = LegalCardBg,
            border = BorderStroke(1.dp, LegalBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0F2942)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = LegalAccent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "File & Video Storage Access",
                            color = LegalTextMain,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Save & manage exported whiteboard videos",
                            color = LegalTextMuted,
                            fontSize = 12.sp
                        )
                    }
                }

                Text(
                    text = "InkMotion exports HD whiteboard MP4 videos to Movies/InkMotion on your phone and lets you import offline AI models or reference scripts. Allow media access so exports and gallery previews work smoothly.",
                    color = LegalTextMuted,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )

                Button(
                    onClick = onAllowClick,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LegalAccent,
                        contentColor = Color(0xFF04101C)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    Text("Allow File & Media Access", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = onSkipClick,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, LegalBorder),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = LegalTextMuted),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Text("Not Now (Use Document Picker Only)", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun LegalBullet(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("•", color = LegalAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Text(text, color = LegalTextMuted, fontSize = 12.sp, lineHeight = 17.sp)
    }
}
