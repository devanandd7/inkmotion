package com.primadex.drawingandstory.auth

import android.widget.Toast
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.primadex.drawingandstory.billing.BillingManager
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val SubBgCard = Color(0xFF141821)
private val SubBorder = Color(0xFF262C3A)
private val SubAccent = Color(0xFF38BDF8)
private val SubIndigo = Color(0xFF6366F1)
private val SubTextMain = Color(0xFFF8FAFC)
private val SubTextMuted = Color(0xFF94A3B8)

@Composable
fun InkMotionSubscriptionSheet(
    authState: SupabaseAuthState,
    paywallReason: String?,
    onDismiss: () -> Unit,
    onSwitchToFreeLocal: () -> Unit,
    onRequireSignIn: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refreshing by rememberSaveable { mutableStateOf(false) }
    val billingState by BillingManager.state.collectAsState()

    LaunchedEffect(billingState.sdkConfigured) {
        if (billingState.sdkConfigured && billingState.livePrices.isEmpty()) {
            BillingManager.refreshCatalog()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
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
                        .background(Brush.linearGradient(listOf(SubAccent, SubIndigo))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Column {
                    Text("InkMotion Pro Packs", color = SubTextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("Cloud DeepSeek V4.1 • Up to 30m videos", color = SubTextMuted, fontSize = 12.sp)
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = "Close", tint = SubTextMuted)
            }
        }

        if (!paywallReason.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFF451A03).copy(alpha = 0.65f),
                border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = paywallReason,
                    color = Color(0xFFFDE68A),
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // Free Tier Banner (Gemma 4 E2B)
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF064E3B).copy(alpha = 0.35f),
            border = BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, tint = Color(0xFF34D399), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text("Offline Gemma 4 E2B is FREE", color = Color(0xFFA7F3D0), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("Unlimited 1m local whiteboard videos", color = SubTextMuted, fontSize = 11.sp)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF10B981),
                    modifier = Modifier.clickable {
                        onSwitchToFreeLocal()
                        onDismiss()
                    }
                ) {
                    Text(
                        text = "Use Free",
                        color = Color(0xFF022C22),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Plans List (Minutes / Hours display)
        authState.plans.forEach { plan ->
            val highlight = plan.badge.equals("BEST VALUE", ignoreCase = true)
            val isPurchasingThis = billingState.purchasingPlanId == plan.id
            val displayPrice = billingState.livePrices[plan.id] ?: "₹${plan.priceInr}"
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (highlight) Color(0xFF111C2D) else SubBgCard,
                border = BorderStroke(if (highlight) 1.5.dp else 1.dp, if (highlight) SubAccent else SubBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = billingState.purchasingPlanId == null && !billingState.restoring) {
                        if (authState.user == null) {
                            onDismiss()
                            onRequireSignIn()
                        } else {
                            BillingManager.purchasePlan(
                                context = context,
                                planId = plan.id,
                                displayDuration = plan.displayDuration,
                                fallbackPriceInr = plan.priceInr
                            )
                        }
                    }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "${plan.displayDuration} Pro Video",
                                color = SubTextMain,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            if (plan.badge.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (highlight) SubAccent.copy(alpha = 0.2f) else Color(0xFF1E293B)
                                ) {
                                    Text(
                                        text = plan.badge,
                                        color = if (highlight) SubAccent else SubTextMuted,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "${plan.name} • Cloud DeepSeek + HD Export",
                            color = SubTextMuted,
                            fontSize = 11.sp
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (highlight) SubAccent else Color(0xFF1E293B)
                    ) {
                        if (isPurchasingThis) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                                    .size(16.dp),
                                strokeWidth = 2.dp,
                                color = if (highlight) Color(0xFF04101C) else SubAccent
                            )
                        } else {
                            Text(
                                text = displayPrice,
                                color = if (highlight) Color(0xFF04101C) else SubTextMain,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }

        val billingMsg = billingState.statusMessage
        if (!billingMsg.isNullOrBlank()) {
            val isErr = billingState.isError
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isErr) Color(0xFF2B1218) else Color(0xFF0F1D2E),
                border = BorderStroke(1.dp, if (isErr) Color(0xFFEF4444).copy(alpha = 0.45f) else SubAccent.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = billingMsg,
                    color = if (isErr) Color(0xFFFCA5A5) else Color(0xFFBAE6FD),
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }
        }

        // Minimum 60s rule transparency
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SubAccent, modifier = Modifier.size(14.dp))
            Text(
                text = "Min ${authState.minVideoChargeSeconds}s charged per Cloud DeepSeek generation (including regenerations).",
                color = SubTextMuted,
                fontSize = 11.sp
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (authState.user != null) {
                OutlinedButton(
                    onClick = {
                        if (!refreshing) {
                            refreshing = true
                            scope.launch {
                                SupabaseAuthManager.syncBillingAndRefreshWallet(context)
                                if (billingState.sdkConfigured) {
                                    BillingManager.refreshCatalog()
                                }
                                refreshing = false
                                Toast.makeText(context, "Quota refreshed", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SubBorder),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SubTextMain),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                ) {
                    if (refreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = SubAccent)
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Refresh", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                OutlinedButton(
                    onClick = {
                        if (!billingState.restoring && billingState.purchasingPlanId == null) {
                            BillingManager.restorePurchases(context)
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SubBorder),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SubTextMain),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                ) {
                    if (billingState.restoring) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = SubAccent)
                    } else {
                        Text("Restore", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B), contentColor = SubTextMain),
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
            ) {
                Text("Close", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
