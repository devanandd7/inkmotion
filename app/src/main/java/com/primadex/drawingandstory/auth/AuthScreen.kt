package com.primadex.drawingandstory.auth

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val AuthBgCard = Color(0xFF141821)
private val AuthSurfaceInput = Color(0xFF0C0F16)
private val AuthBorder = Color(0xFF262C3A)
private val AuthAccent = Color(0xFF38BDF8)
private val AuthIndigo = Color(0xFF6366F1)
private val AuthTextMain = Color(0xFFF8FAFC)
private val AuthTextMuted = Color(0xFF94A3B8)

@Composable
fun InkMotionAuthSheet(
    authState: SupabaseAuthState,
    queuedPromptPreview: String?,
    onDismiss: () -> Unit,
    onAuthenticated: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isSignUp by rememberSaveable { mutableStateOf(false) }
    var fullName by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Brush.linearGradient(listOf(AuthAccent, AuthIndigo))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column {
                    Text(
                        text = if (isSignUp) "Create Account" else "Welcome Back",
                        color = AuthTextMain,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isSignUp) {
                            "Free offline Gemma 4 E2B • Subscribe for Cloud DeepSeek"
                        } else {
                            "Sign in to sync your InkMotion studio"
                        },
                        color = AuthTextMuted,
                        fontSize = 12.sp
                    )
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = "Close", tint = AuthTextMuted)
            }
        }

        if (!queuedPromptPreview.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFF172554).copy(alpha = 0.55f),
                border = BorderStroke(1.dp, AuthAccent.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Sign in to automatically generate: \"${queuedPromptPreview.take(64)}\"",
                    color = Color(0xFFE0F2FE),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                )
            }
        }

        // Mode Toggle Pill (Sign In / Sign Up)
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = AuthSurfaceInput,
            border = BorderStroke(1.dp, AuthBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(false to "Sign In", true to "Sign Up").forEach { (tabSignUp, label) ->
                    val selected = isSignUp == tabSignUp
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) AuthAccent.copy(alpha = 0.2f) else Color.Transparent,
                        border = if (selected) BorderStroke(1.dp, AuthAccent.copy(alpha = 0.5f)) else null,
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                isSignUp = tabSignUp
                                SupabaseAuthManager.clearMessages()
                            }
                    ) {
                        Text(
                            text = label,
                            color = if (selected) AuthTextMain else AuthTextMuted,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(vertical = 10.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }
        }

        // Google OAuth Button
        OutlinedButton(
            onClick = {
                scope.launch {
                    val intent = SupabaseAuthManager.launchGoogleOAuthIfEnabled(context)
                    if (intent != null) {
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(intent) }.onFailure { err ->
                            Toast.makeText(
                                context,
                                err.message ?: "Unable to open browser for Google Sign-In",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            },
            enabled = !authState.isLoading,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, AuthBorder),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = AuthBgCard,
                contentColor = AuthTextMain
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            GoogleGIcon(modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Continue with Google",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        // Divider
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            HorizontalDivider(color = AuthBorder, modifier = Modifier.weight(1f))
            Text(
                text = "OR EMAIL",
                color = AuthTextMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp
            )
            HorizontalDivider(color = AuthBorder, modifier = Modifier.weight(1f))
        }

        // Full Name (Sign Up only)
        AnimatedVisibility(visible = isSignUp) {
            OutlinedTextField(
                value = fullName,
                onValueChange = { fullName = it },
                label = { Text("Full Name") },
                placeholder = { Text("e.g. Devanand Utkarsh") },
                leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null, tint = AuthTextMuted) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                shape = RoundedCornerShape(14.dp),
                colors = authTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Email Field
        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("Email Address") },
            placeholder = { Text("you@example.com") },
            leadingIcon = { Icon(Icons.Rounded.Email, contentDescription = null, tint = AuthTextMuted) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Next
            ),
            shape = RoundedCornerShape(14.dp),
            colors = authTextFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )

        // Password Field
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Password") },
            placeholder = { Text("Minimum 6 characters") },
            leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null, tint = AuthTextMuted) },
            trailingIcon = {
                IconButton(onClick = { showPassword = !showPassword }) {
                    Icon(
                        imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (showPassword) "Hide password" else "Show password",
                        tint = AuthTextMuted
                    )
                }
            },
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done
            ),
            shape = RoundedCornerShape(14.dp),
            colors = authTextFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )

        if (!authState.isConfigured) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFF451A03).copy(alpha = 0.55f),
                border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Supabase Auth is not configured in .env yet. Add SUPABASE_URL and SUPABASE_ANON_KEY and rebuild to activate live login.",
                    color = Color(0xFFFDE68A),
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        authState.error?.let { err ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFF450A0A).copy(alpha = 0.65f),
                border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = err,
                        color = Color(0xFFFCA5A5),
                        fontSize = 12.sp
                    )
                    if (err.contains("not confirmed", ignoreCase = true) && email.isNotBlank()) {
                        Text(
                            text = "Resend verification email →",
                            color = AuthAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable {
                                scope.launch { SupabaseAuthManager.resendSignupVerification(email) }
                            }
                        )
                    }
                }
            }
        }

        authState.notice?.let { msg ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFF064E3B).copy(alpha = 0.55f),
                border = BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = msg,
                    color = Color(0xFFA7F3D0),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        // Submit Button
        Button(
            onClick = {
                scope.launch {
                    val ok = if (isSignUp) {
                        SupabaseAuthManager.signUpWithEmail(fullName, email, password)
                    } else {
                        SupabaseAuthManager.signInWithEmail(email, password)
                    }
                    if (ok) {
                        Toast.makeText(
                            context,
                            if (isSignUp) "Welcome to InkMotion!" else "Signed in",
                            Toast.LENGTH_SHORT
                        ).show()
                        onAuthenticated()
                    }
                }
            },
            enabled = !authState.isLoading,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = AuthAccent,
                contentColor = Color(0xFF04101C)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            if (authState.isLoading) {
                CircularProgressIndicator(
                    color = Color(0xFF04101C),
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp)
                )
            } else {
                Text(
                    text = if (isSignUp) "Create InkMotion Account" else "Sign In",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
fun InkMotionProfileSheet(
    user: SupabaseUser,
    isAdmin: Boolean,
    wallet: UserWalletInfo?,
    onDismiss: () -> Unit,
    onOpenPlans: () -> Unit,
    onSignOut: () -> Unit,
    onOpenHowToUse: () -> Unit = {},
    onAccountDeleted: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    var refreshing by rememberSaveable { mutableStateOf(false) }
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
    var deletingAccount by rememberSaveable { mutableStateOf(false) }
    var deleteError by rememberSaveable { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val initials = (user.fullName ?: user.email ?: "IM")
                .trim()
                .split(" ")
                .filter { it.isNotBlank() }
                .take(2)
                .joinToString("") { it.first().uppercaseChar().toString() }
                .ifBlank { "IM" }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(AuthAccent, AuthIndigo))),
                contentAlignment = Alignment.Center
            ) {
                Text(initials, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = user.fullName ?: "InkMotion Creator",
                    color = AuthTextMain,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = user.email ?: user.id,
                    color = AuthTextMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = AuthBgCard,
                border = BorderStroke(1.dp, AuthBorder)
            ) {
                Text(
                    text = if (isAdmin) "ADMIN" else user.authProvider.uppercase(),
                    color = if (isAdmin) Color(0xFFFBBF24) else AuthAccent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        // Video Quota & Plan Card
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = AuthBgCard,
            border = BorderStroke(1.dp, AuthBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Bolt, contentDescription = null, tint = Color(0xFFFBBF24), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("DeepSeek Pro Video Quota", color = AuthTextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isAdmin || (wallet?.secondsBalance ?: 0L) > 0L) Color(0xFF064E3B) else Color(0xFF1E293B)
                    ) {
                        Text(
                            text = if (isAdmin) "ADMIN FULL ACCESS" else (wallet?.planTier ?: "free").replace("inkmotion_pack_", "").uppercase(),
                            color = if (isAdmin || (wallet?.secondsBalance ?: 0L) > 0L) Color(0xFF6EE7B7) else AuthAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column {
                        Text(
                            text = if (isAdmin) "Unlimited ∞" else SupabaseAuthManager.formatDurationDisplay(wallet?.secondsBalance ?: 0L),
                            color = AuthTextMain,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        if (!isAdmin) {
                            Text(
                                text = "${wallet?.secondsBalance ?: 0L}s remaining (min 60s / video)",
                                color = AuthTextMuted,
                                fontSize = 11.sp
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            if (!refreshing) {
                                refreshing = true
                                scope.launch {
                                    SupabaseAuthManager.refreshWallet(context)
                                    refreshing = false
                                }
                            }
                        }
                    ) {
                        if (refreshing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = AuthAccent)
                        } else {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh quota", tint = AuthAccent)
                        }
                    }
                }

                Text(
                    text = "Offline Gemma 4 E2B is always free & unlimited. Cloud DeepSeek requires a Pro Video Pack (min 60s charged per generation).",
                    color = AuthTextMuted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )

                if (!isAdmin) {
                    Button(
                        onClick = {
                            onDismiss()
                            onOpenPlans()
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AuthAccent,
                            contentColor = Color(0xFF04101C)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if ((wallet?.secondsBalance ?: 0L) > 0L) "Add More Pro Minutes" else "Unlock DeepSeek Pro Plans",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Help, Legal & Account controls
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = AuthBgCard,
            border = BorderStroke(1.dp, AuthBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(6.dp)) {
                ProfileActionRow(
                    icon = Icons.Rounded.HelpOutline,
                    title = "How to use InkMotion",
                    subtitle = "Step-by-step guide (English + Hindi)",
                    onClick = {
                        onDismiss()
                        onOpenHowToUse()
                    }
                )
                ProfileActionRow(
                    icon = Icons.Rounded.Gavel,
                    title = "Terms & Conditions",
                    subtitle = "primadex.online/inkmotion/terms",
                    onClick = {
                        runCatching { uriHandler.openUri(InkMotionLegalPrefs.TERMS_URL) }
                    }
                )
                ProfileActionRow(
                    icon = Icons.Rounded.PrivacyTip,
                    title = "Privacy Policy",
                    subtitle = "primadex.online/inkmotion/privacy-policy",
                    onClick = {
                        runCatching { uriHandler.openUri(InkMotionLegalPrefs.PRIVACY_POLICY_URL) }
                    }
                )
                ProfileActionRow(
                    icon = Icons.Rounded.DeleteForever,
                    title = "Delete Account",
                    subtitle = "Permanently delete account & data",
                    tint = Color(0xFFF87171),
                    onClick = {
                        deleteError = null
                        showDeleteDialog = true
                    }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, AuthBorder),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = AuthTextMain),
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
            ) {
                Text("Close", fontWeight = FontWeight.SemiBold)
            }
            Button(
                onClick = onSignOut,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF7F1D1D),
                    contentColor = Color(0xFFFECACA)
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Sign Out", fontWeight = FontWeight.SemiBold)
            }
        }
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { if (!deletingAccount) showDeleteDialog = false },
            containerColor = AuthBgCard,
            titleContentColor = AuthTextMain,
            textContentColor = AuthTextMain,
            title = { Text("Delete InkMotion Account?", fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Yeh action permanent hai. Aapka InkMotion account, profile, bache hue Pro seconds, usage history aur subscription records server se delete ho jayenge. Exported videos aapke phone me rahenge.",
                        color = AuthTextMuted,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                    if (!deleteError.isNullOrBlank()) {
                        Text(
                            text = deleteError ?: "",
                            color = Color(0xFFFCA5A5),
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !deletingAccount,
                    onClick = {
                        if (deletingAccount) return@TextButton
                        deletingAccount = true
                        deleteError = null
                        scope.launch {
                            val (ok, msg) = SupabaseAuthManager.deleteAccount(context)
                            deletingAccount = false
                            if (ok) {
                                showDeleteDialog = false
                                onAccountDeleted()
                            } else {
                                deleteError = msg
                            }
                        }
                    }
                ) {
                    Text(
                        text = if (deletingAccount) "Deleting..." else "Delete Permanently",
                        color = Color(0xFFF87171),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !deletingAccount,
                    onClick = {
                        if (!deletingAccount) {
                            showDeleteDialog = false
                            deleteError = null
                        }
                    }
                ) {
                    Text("Cancel", color = AuthTextMuted)
                }
            }
        )
    }
}

@Composable
private fun ProfileActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    tint: Color = AuthAccent,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(17.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = AuthTextMain, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(text = subtitle, color = AuthTextMuted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun authTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = AuthTextMain,
    unfocusedTextColor = AuthTextMain,
    focusedContainerColor = AuthSurfaceInput,
    unfocusedContainerColor = AuthSurfaceInput,
    focusedBorderColor = AuthAccent,
    unfocusedBorderColor = AuthBorder,
    focusedLabelColor = AuthAccent,
    unfocusedLabelColor = AuthTextMuted,
    cursorColor = AuthAccent
)

@Composable
private fun GoogleGIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = size.minDimension * 0.22f, cap = StrokeCap.Butt)
        val inset = stroke.width / 2f
        val arcSize = Size(size.width - stroke.width, size.height - stroke.width)
        val topLeft = Offset(inset, inset)

        drawArc(Color(0xFFEA4335), startAngle = -155f, sweepAngle = 110f, useCenter = false, topLeft = topLeft, size = arcSize, style = stroke)
        drawArc(Color(0xFFFBBC05), startAngle = 145f, sweepAngle = 60f, useCenter = false, topLeft = topLeft, size = arcSize, style = stroke)
        drawArc(Color(0xFF34A853), startAngle = 45f, sweepAngle = 100f, useCenter = false, topLeft = topLeft, size = arcSize, style = stroke)
        drawArc(Color(0xFF4285F4), startAngle = -15f, sweepAngle = 60f, useCenter = false, topLeft = topLeft, size = arcSize, style = stroke)
        drawLine(
            color = Color(0xFF4285F4),
            start = Offset(size.width * 0.52f, size.height * 0.5f),
            end = Offset(size.width * 0.92f, size.height * 0.5f),
            strokeWidth = stroke.width
        )
    }
}
