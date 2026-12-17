package com.primadex.drawingandstory.auth

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.primadex.drawingandstory.BuildConfig
import com.primadex.drawingandstory.billing.BillingManager
import com.primadex.drawingandstory.telemetry.InkMotionTelemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

data class SupabaseUser(
    val id: String,
    val email: String? = null,
    val fullName: String? = null,
    val avatarUrl: String? = null,
    val phoneNumber: String? = null,
    val authProvider: String = "email",
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochSec: Long
)

data class UserWalletInfo(
    val secondsBalance: Long = 0L,
    val reservedSeconds: Long = 0L,
    val lifetimeSecondsGranted: Long = 0L,
    val planTier: String = "free",
    val subscriptionStatus: String = "inactive",
    val subscriptionExpiresAt: String? = null
)

data class BillingSyncOutcome(
    val secondsBalance: Long = 0L,
    val lifetimeSecondsGranted: Long = 0L,
    val grantedCount: Int = 0,
    val verifiedVia: String = ""
)

data class SubscriptionPlanOption(
    val id: String,
    val name: String,
    val displayDuration: String,
    val priceInr: Int,
    val seconds: Long,
    val badge: String
)

val DEFAULT_INKMOTION_PLANS = listOf(
    SubscriptionPlanOption(
        id = "inkmotion_pack_15m",
        name = "Starter 15 Min",
        displayDuration = "15 Minutes",
        priceInr = 49,
        seconds = 900L,
        badge = "STARTER"
    ),
    SubscriptionPlanOption(
        id = "inkmotion_pack_35m",
        name = "Creator 35 Min",
        displayDuration = "35 Minutes",
        priceInr = 99,
        seconds = 2100L,
        badge = "POPULAR"
    ),
    SubscriptionPlanOption(
        id = "inkmotion_pack_60m",
        name = "Pro 1 Hour",
        displayDuration = "1 Hour",
        priceInr = 149,
        seconds = 3600L,
        badge = "BEST VALUE"
    )
)

data class SupabaseAuthState(
    val isConfigured: Boolean = false,
    val isLoading: Boolean = false,
    val user: SupabaseUser? = null,
    val isAdmin: Boolean = false,
    val wallet: UserWalletInfo? = null,
    val plans: List<SubscriptionPlanOption> = DEFAULT_INKMOTION_PLANS,
    val minVideoChargeSeconds: Long = 60L,
    val error: String? = null,
    val notice: String? = null
)

/**
 * Lightweight Supabase Auth + Account/Seconds-Quota sync manager using OkHttp & PKCE OAuth.
 * - Keeps user account profiles, second wallets & plans in Supabase (PostgreSQL).
 * - Routes through `INKMOTION_API_BASE_URL` (Cloudflare Worker) when configured.
 */
object SupabaseAuthManager {

    private const val TAG = "SupabaseAuthManager"
    private const val PREFS_NAME = "inkmotion_supabase_auth"
    private const val KEY_SESSION_JSON = "session_json"
    private const val KEY_PKCE_VERIFIER = "pkce_verifier"
    const val OAUTH_REDIRECT_URI = "com.primadex.drawingandstory://auth/callback"

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val gson = Gson()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val _state = MutableStateFlow(SupabaseAuthState())
    val state: StateFlow<SupabaseAuthState> = _state.asStateFlow()

    // Serializes wallet/account sync calls so concurrent requests can never
    // overwrite a newer balance with a stale response.
    private val walletSyncMutex = Mutex()

    @Volatile
    private var appContext: Context? = null

    private fun supabaseUrl(): String = BuildConfig.SUPABASE_URL.trim().trimEnd('/')
    private fun supabaseAnonKey(): String = BuildConfig.SUPABASE_ANON_KEY.trim()
    private fun workerBaseUrl(): String = BuildConfig.INKMOTION_API_BASE_URL.trim().trimEnd('/')

    fun isConfigured(): Boolean = supabaseUrl().isNotBlank() && supabaseAnonKey().isNotBlank()

    fun currentAccessToken(): String? = _state.value.user?.accessToken

    fun formatDurationDisplay(totalSeconds: Long): String {
        val s = totalSeconds.coerceAtLeast(0L)
        if (s == 0L) return "0m"
        val h = s / 3600L
        val m = (s % 3600L) / 60L
        val rem = s % 60L
        return when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            m > 0 && rem > 0 -> "${m}m ${rem}s"
            m > 0 -> "${m}m"
            else -> "${rem}s"
        }
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        val configured = isConfigured()
        if (!configured) {
            _state.update { it.copy(isConfigured = false, user = null, wallet = null, isAdmin = false) }
            return
        }

        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SESSION_JSON, null)
        val restored = raw?.let { runCatching { gson.fromJson(it, SupabaseUser::class.java) }.getOrNull() }

        _state.update {
            it.copy(
                isConfigured = true,
                user = restored,
                isAdmin = restored?.email?.equals("primadex.online@gmail.com", ignoreCase = true) == true
            )
        }
        if (restored != null) {
            pushTelemetryIdentity(restored)
            BillingManager.onUserSignedIn(restored.id)
            scope.launch {
                val valid = ensureFreshSession()
                if (valid != null) {
                    syncAccountAndWallet(context.applicationContext)
                }
            }
        }
    }

    fun clearMessages() {
        _state.update { it.copy(error = null, notice = null) }
    }

    fun updateSecondsLocally(newBalance: Long) {
        _state.update { st ->
            val currentWallet = st.wallet ?: UserWalletInfo()
            st.copy(wallet = currentWallet.copy(secondsBalance = newBalance.coerceAtLeast(0L)))
        }
    }

    suspend fun signInWithEmail(email: String, password: String): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured()) {
            _state.update {
                it.copy(error = "Add SUPABASE_URL and SUPABASE_ANON_KEY to .env and rebuild.")
            }
            return@withContext false
        }
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank() || password.length < 6) {
            _state.update { it.copy(error = "Enter a valid email and password (min 6 characters).") }
            return@withContext false
        }

        _state.update { it.copy(isLoading = true, error = null, notice = null) }
        return@withContext try {
            val payload = JsonObject().apply {
                addProperty("email", cleanEmail)
                addProperty("password", password)
            }
            val req = Request.Builder()
                .url("${supabaseUrl()}/auth/v1/token?grant_type=password")
                .addHeader("apikey", supabaseAnonKey())
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()

            http.newCall(req).execute().use { resp ->
                val body = resp.body.string()
                if (!resp.isSuccessful) {
                    val msg = extractErrorMessage(body) ?: "Sign in failed (HTTP ${resp.code})"
                    _state.update { it.copy(isLoading = false, error = msg) }
                    return@withContext false
                }
                val parsed = parseSessionResponse(body, defaultProvider = "email")
                if (parsed == null) {
                    _state.update { it.copy(isLoading = false, error = "Invalid Supabase session response") }
                    return@withContext false
                }
                persistUser(parsed)
                InkMotionTelemetry.trackActivity("supabase_signin_success", "provider=email")
                appContext?.let { syncAccountAndWallet(it) }
                _state.update { it.copy(isLoading = false, error = null) }
                true
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Email sign-in error", t)
            _state.update { it.copy(isLoading = false, error = t.message ?: "Network error") }
            false
        }
    }

    suspend fun signUpWithEmail(fullName: String, email: String, password: String): Boolean =
        withContext(Dispatchers.IO) {
            if (!isConfigured()) {
                _state.update {
                    it.copy(error = "Add SUPABASE_URL and SUPABASE_ANON_KEY to .env and rebuild.")
                }
                return@withContext false
            }
            val cleanName = fullName.trim()
            val cleanEmail = email.trim()
            if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
                _state.update { it.copy(error = "Please enter a valid email address.") }
                return@withContext false
            }
            if (password.length < 6) {
                _state.update { it.copy(error = "Password must be at least 6 characters.") }
                return@withContext false
            }

            _state.update { it.copy(isLoading = true, error = null, notice = null) }
            return@withContext try {
                val payload = JsonObject().apply {
                    addProperty("email", cleanEmail)
                    addProperty("password", password)
                    if (cleanName.isNotBlank()) {
                        add("data", JsonObject().apply { addProperty("full_name", cleanName) })
                    }
                }
                val req = Request.Builder()
                    .url("${supabaseUrl()}/auth/v1/signup")
                    .addHeader("apikey", supabaseAnonKey())
                    .addHeader("Content-Type", "application/json")
                    .post(payload.toString().toRequestBody(jsonMedia))
                    .build()

                http.newCall(req).execute().use { resp ->
                    val body = resp.body.string()
                    if (!resp.isSuccessful) {
                        val msg = extractErrorMessage(body) ?: "Sign up failed (HTTP ${resp.code})"
                        _state.update { it.copy(isLoading = false, error = msg) }
                        return@withContext false
                    }

                    val parsed = parseSessionResponse(body, defaultProvider = "email")
                    if (parsed != null) {
                        persistUser(parsed)
                        InkMotionTelemetry.trackActivity("supabase_signup_success", "provider=email")
                        appContext?.let { syncAccountAndWallet(it) }
                        _state.update { it.copy(isLoading = false, error = null) }
                        true
                    } else {
                        _state.update {
                            it.copy(
                                isLoading = false,
                                error = null,
                                notice = "Account created! Check $cleanEmail to verify your email, then Sign In."
                            )
                        }
                        false
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Email sign-up error", t)
                _state.update { it.copy(isLoading = false, error = t.message ?: "Network error") }
                false
            }
        }

    suspend fun launchGoogleOAuthIfEnabled(context: Context): Intent? = withContext(Dispatchers.IO) {
        if (!isConfigured()) {
            _state.update {
                it.copy(error = "Add SUPABASE_URL and SUPABASE_ANON_KEY to .env and rebuild.")
            }
            return@withContext null
        }

        _state.update { it.copy(isLoading = true, error = null, notice = null) }
        val googleEnabled = runCatching {
            val req = Request.Builder()
                .url("${supabaseUrl()}/auth/v1/settings")
                .addHeader("apikey", supabaseAnonKey())
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching true
                val body = resp.body.string()
                val root = JsonParser.parseString(body).asJsonObject
                root.getAsJsonObject("external")?.get("google")?.asBoolean ?: false
            }
        }.getOrDefault(false)

        if (!googleEnabled) {
            _state.update {
                it.copy(
                    isLoading = false,
                    error = "Google Sign-In is disabled in Supabase (Project elnuqpygkubwwztvbcaq → Authentication → Providers → Google). Turn it ON there, or use Email Sign-Up / Sign-In below."
                )
            }
            return@withContext null
        }

        _state.update { it.copy(isLoading = false) }
        buildGoogleOAuthIntent(context)
    }

    suspend fun resendSignupVerification(email: String): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext false
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank()) {
            _state.update { it.copy(error = "Enter your email address first.") }
            return@withContext false
        }
        _state.update { it.copy(isLoading = true, error = null, notice = null) }
        return@withContext try {
            val payload = JsonObject().apply {
                addProperty("type", "signup")
                addProperty("email", cleanEmail)
            }
            val req = Request.Builder()
                .url("${supabaseUrl()}/auth/v1/resend")
                .addHeader("apikey", supabaseAnonKey())
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body.string()
                if (!resp.isSuccessful) {
                    val msg = extractErrorMessage(body) ?: "Resend failed (HTTP ${resp.code})"
                    _state.update { it.copy(isLoading = false, error = msg) }
                    return@withContext false
                }
                _state.update {
                    it.copy(
                        isLoading = false,
                        notice = "Verification email sent to $cleanEmail. Open the link in your inbox, then Sign In."
                    )
                }
                true
            }
        } catch (t: Throwable) {
            _state.update { it.copy(isLoading = false, error = t.message ?: "Network error") }
            false
        }
    }

    fun buildGoogleOAuthIntent(context: Context): Intent? {
        if (!isConfigured()) {
            _state.update {
                it.copy(error = "Add SUPABASE_URL and SUPABASE_ANON_KEY to .env and rebuild.")
            }
            return null
        }
        val verifier = generatePkceVerifier()
        val challenge = sha256Base64Url(verifier)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PKCE_VERIFIER, verifier)
            .apply()

        val uri = Uri.parse("${supabaseUrl()}/auth/v1/authorize").buildUpon()
            .appendQueryParameter("provider", "google")
            .appendQueryParameter("redirect_to", OAUTH_REDIRECT_URI)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "s256")
            .build()

        _state.update { it.copy(error = null, notice = null) }
        return Intent(Intent.ACTION_VIEW, uri)
    }

    fun handleOAuthRedirect(context: Context, intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "com.primadex.drawingandstory" || data.host != "auth") return

        val errDesc = data.getQueryParameter("error_description") ?: data.getQueryParameter("error")
        if (!errDesc.isNullOrBlank()) {
            _state.update { it.copy(isLoading = false, error = errDesc) }
            return
        }

        val code = data.getQueryParameter("code")
        if (!code.isNullOrBlank()) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val verifier = prefs.getString(KEY_PKCE_VERIFIER, null).orEmpty()
            if (verifier.isBlank()) {
                _state.update { it.copy(error = "OAuth verifier missing. Please try Google Sign-In again.") }
                return
            }
            scope.launch {
                exchangePkceCode(context.applicationContext, code, verifier)
            }
            return
        }

        val fragment = data.fragment.orEmpty()
        if (fragment.contains("access_token=")) {
            val params = Uri.parse("https://dummy.local/?$fragment")
            val access = params.getQueryParameter("access_token").orEmpty()
            val refresh = params.getQueryParameter("refresh_token").orEmpty()
            val expiresIn = params.getQueryParameter("expires_in")?.toLongOrNull() ?: 3600L
            if (access.isNotBlank()) {
                scope.launch {
                    fetchUserAndSaveSession(context.applicationContext, access, refresh, expiresIn)
                }
            }
        }
    }

    private suspend fun exchangePkceCode(context: Context, code: String, verifier: String) {
        _state.update { it.copy(isLoading = true, error = null, notice = null) }
        try {
            val payload = JsonObject().apply {
                addProperty("auth_code", code)
                addProperty("code_verifier", verifier)
            }
            val req = Request.Builder()
                .url("${supabaseUrl()}/auth/v1/token?grant_type=pkce")
                .addHeader("apikey", supabaseAnonKey())
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()

            http.newCall(req).execute().use { resp ->
                val body = resp.body.string()
                if (!resp.isSuccessful) {
                    val msg = extractErrorMessage(body) ?: "Google Sign-In failed (HTTP ${resp.code})"
                    _state.update { it.copy(isLoading = false, error = msg) }
                    return
                }
                val parsed = parseSessionResponse(body, defaultProvider = "google")
                if (parsed == null) {
                    _state.update { it.copy(isLoading = false, error = "Invalid OAuth session payload") }
                    return
                }
                persistUser(parsed)
                InkMotionTelemetry.trackActivity("supabase_oauth_success", "provider=google")
                syncAccountAndWallet(context)
                _state.update { it.copy(isLoading = false, error = null) }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "PKCE exchange failed", t)
            _state.update { it.copy(isLoading = false, error = t.message ?: "Google Sign-In failed") }
        }
    }

    private suspend fun fetchUserAndSaveSession(
        context: Context,
        accessToken: String,
        refreshToken: String,
        expiresInSec: Long
    ) {
        _state.update { it.copy(isLoading = true, error = null) }
        try {
            val req = Request.Builder()
                .url("${supabaseUrl()}/auth/v1/user")
                .addHeader("apikey", supabaseAnonKey())
                .addHeader("Authorization", "Bearer $accessToken")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body.string()
                if (!resp.isSuccessful) {
                    _state.update { it.copy(isLoading = false, error = "Failed fetching Google user") }
                    return
                }
                val uObj = JsonParser.parseString(body).asJsonObject
                val user = parseUserObject(
                    uObj = uObj,
                    accessToken = accessToken,
                    refreshToken = refreshToken,
                    expiresAtEpochSec = (System.currentTimeMillis() / 1000L) + expiresInSec,
                    defaultProvider = "google"
                )
                if (user != null) {
                    persistUser(user)
                    InkMotionTelemetry.trackActivity("supabase_oauth_success", "provider=google")
                    syncAccountAndWallet(context)
                }
                _state.update { it.copy(isLoading = false) }
            }
        } catch (t: Throwable) {
            _state.update { it.copy(isLoading = false, error = t.message ?: "OAuth error") }
        }
    }

    suspend fun ensureFreshSession(): SupabaseUser? = withContext(Dispatchers.IO) {
        val current = _state.value.user ?: return@withContext null
        val nowSec = System.currentTimeMillis() / 1000L
        if (current.expiresAtEpochSec - nowSec > 90L) {
            return@withContext current
        }
        if (current.refreshToken.isBlank()) return@withContext current

        return@withContext try {
            val payload = JsonObject().apply {
                addProperty("refresh_token", current.refreshToken)
            }
            val req = Request.Builder()
                .url("${supabaseUrl()}/auth/v1/token?grant_type=refresh_token")
                .addHeader("apikey", supabaseAnonKey())
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()

            http.newCall(req).execute().use { resp ->
                val body = resp.body.string()
                if (!resp.isSuccessful) {
                    if (resp.code == 400 || resp.code == 401) {
                        clearLocalSession()
                        return@withContext null
                    }
                    return@withContext current
                }
                val refreshed = parseSessionResponse(body, current.authProvider)
                if (refreshed != null) {
                    persistUser(refreshed)
                    refreshed
                } else current
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Token refresh skipped due to error: ${t.message}")
            current
        }
    }

    suspend fun syncAccountAndWallet(context: Context) = withContext(Dispatchers.IO) {
        walletSyncMutex.withLock {
            syncAccountAndWalletLocked(context)
        }
    }

    private suspend fun syncAccountAndWalletLocked(context: Context) {
        val user = ensureFreshSession() ?: return
        val installId = InkMotionTelemetry.getInstallId(context)
        val deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}"
        val androidVer = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

        val wUrl = workerBaseUrl()
        if (wUrl.isNotBlank()) {
            val ok = runCatching {
                val payload = JsonObject().apply {
                    addProperty("full_name", user.fullName)
                    addProperty("avatar_url", user.avatarUrl)
                    addProperty("phone_number", user.phoneNumber)
                    addProperty("auth_provider", user.authProvider)
                    addProperty("install_id", installId)
                    addProperty("device_model", deviceModel)
                    addProperty("android_version", androidVer)
                    addProperty("app_version_name", BuildConfig.VERSION_NAME)
                }
                val req = Request.Builder()
                    .url("$wUrl/v1/user/sync")
                    .addHeader("Authorization", "Bearer ${user.accessToken}")
                    .addHeader("Content-Type", "application/json")
                    .post(payload.toString().toRequestBody(jsonMedia))
                    .build()

                http.newCall(req).execute().use { resp ->
                    val body = resp.body.string()
                    if (resp.isSuccessful) {
                        val root = JsonParser.parseString(body).asJsonObject
                        val walletObj = root.get("wallet")?.takeIf { it.isJsonObject }?.asJsonObject
                        val userObj = root.get("user")?.takeIf { it.isJsonObject }?.asJsonObject
                        val pricingObj = root.get("pricing")?.takeIf { it.isJsonObject }?.asJsonObject
                        val isAdmin = userObj?.get("is_admin")?.takeIf { !it.isJsonNull }?.asBoolean
                            ?: (user.email?.equals("primadex.online@gmail.com", ignoreCase = true) == true)
                        val plans = parsePlans(pricingObj) ?: _state.value.plans
                        val minSec = pricingObj?.get("min_video_charge_seconds")?.takeIf { !it.isJsonNull }?.asLong ?: 60L

                        if (_state.value.user?.id == user.id) {
                            _state.update {
                                it.copy(
                                    isAdmin = isAdmin,
                                    wallet = walletObj?.let { w -> parseWalletObject(w) } ?: it.wallet,
                                    plans = plans,
                                    minVideoChargeSeconds = minSec
                                )
                            }
                        }
                        true
                    } else false
                }
            }.getOrDefault(false)
            if (ok) return
        }

        // Direct Supabase PostgREST fallback (protected by RLS with user's JWT)
        if (!isConfigured()) return
        runCatching {
            val profilePayload = JsonObject().apply {
                addProperty("id", user.id)
                addProperty("email", user.email)
                addProperty("full_name", user.fullName)
                addProperty("avatar_url", user.avatarUrl)
                addProperty("phone_number", user.phoneNumber)
                addProperty("auth_provider", user.authProvider)
                addProperty("install_id", installId)
                addProperty("device_model", deviceModel)
                addProperty("android_version", androidVer)
                addProperty("app_version_name", BuildConfig.VERSION_NAME)
                addProperty("platform", "android")
            }
            val upsertReq = Request.Builder()
                .url("${supabaseUrl()}/rest/v1/user_profiles?on_conflict=id")
                .addHeader("apikey", supabaseAnonKey())
                .addHeader("Authorization", "Bearer ${user.accessToken}")
                .addHeader("Prefer", "resolution=merge-duplicates")
                .addHeader("Content-Type", "application/json")
                .post(profilePayload.toString().toRequestBody(jsonMedia))
                .build()
            http.newCall(upsertReq).execute().close()

            val walletReq = Request.Builder()
                .url("${supabaseUrl()}/rest/v1/user_wallets?user_id=eq.${user.id}&select=*")
                .addHeader("apikey", supabaseAnonKey())
                .addHeader("Authorization", "Bearer ${user.accessToken}")
                .get()
                .build()
            http.newCall(walletReq).execute().use { resp ->
                val body = resp.body.string()
                if (resp.isSuccessful) {
                    val arr = JsonParser.parseString(body).takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()
                    val first = arr.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                    if (first != null && _state.value.user?.id == user.id) {
                        _state.update { it.copy(wallet = parseWalletObject(first)) }
                    }
                }
            }
        }.onFailure { err ->
            Log.w(TAG, "Direct Supabase profile/wallet sync warning: ${err.message}")
        }
    }

    suspend fun refreshWallet(context: Context) {
        syncAccountAndWallet(context)
    }

    /**
     * Triggers server-side billing verification (`/v1/billing/sync`) right after a Play purchase
     * or restore, then refreshes local wallet state.
     * Serialized through [walletSyncMutex] so parallel syncs can never conflict.
     */
    suspend fun syncBillingAndRefreshWallet(context: Context): BillingSyncOutcome? =
        withContext(Dispatchers.IO) {
            walletSyncMutex.withLock {
                val user = ensureFreshSession() ?: return@withLock null
                val wUrl = workerBaseUrl()
                if (wUrl.isNotBlank()) {
                    val outcome = runCatching {
                        val req = Request.Builder()
                            .url("$wUrl/v1/billing/sync")
                            .addHeader("Authorization", "Bearer ${user.accessToken}")
                            .addHeader("Content-Type", "application/json")
                            .post("{}".toRequestBody(jsonMedia))
                            .build()
                        http.newCall(req).execute().use { resp ->
                            val body = resp.body.string()
                            if (resp.isSuccessful) {
                                val root = JsonParser.parseString(body).asJsonObject
                                val walletObj = root.get("wallet")?.takeIf { it.isJsonObject }?.asJsonObject
                                val grantedCount = root.get("granted_count")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                                val verifiedVia = root.get("verified_via")?.takeIf { !it.isJsonNull }?.asString ?: ""
                                val parsed = walletObj?.let { parseWalletObject(it) }
                                if (parsed != null && _state.value.user?.id == user.id) {
                                    _state.update { it.copy(wallet = parsed) }
                                }
                                if (parsed != null) {
                                    BillingSyncOutcome(
                                        secondsBalance = parsed.secondsBalance,
                                        lifetimeSecondsGranted = parsed.lifetimeSecondsGranted,
                                        grantedCount = grantedCount,
                                        verifiedVia = verifiedVia
                                    )
                                } else null
                            } else null
                        }
                    }.getOrNull()
                    if (outcome != null) return@withLock outcome
                }
                syncAccountAndWalletLocked(context)
                _state.value.wallet?.let {
                    BillingSyncOutcome(
                        secondsBalance = it.secondsBalance,
                        lifetimeSecondsGranted = it.lifetimeSecondsGranted,
                        grantedCount = 0,
                        verifiedVia = "wallet_refresh"
                    )
                }
            }
        }

    /**
     * Permanently deletes the signed-in user's InkMotion account on the server
     * (profile, wallet, ledger, usage logs, subscriptions + Supabase auth user) via the worker.
     * On success clears the local session.
     */
    suspend fun deleteAccount(context: Context): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val user = ensureFreshSession()
            ?: return@withContext false to "Session expired. Please sign in again and retry."
        val wUrl = workerBaseUrl()
        if (wUrl.isBlank()) {
            return@withContext false to "Server is not configured. Please use the website deletion form."
        }
        try {
            val req = Request.Builder()
                .url("$wUrl/v1/account/delete")
                .addHeader("Authorization", "Bearer ${user.accessToken}")
                .addHeader("Content-Type", "application/json")
                .post("{}".toRequestBody(jsonMedia))
                .build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body.string()
                if (resp.isSuccessful) {
                    clearLocalSession()
                    InkMotionTelemetry.trackActivity("account_deleted", "self_service")
                    true to "Account deleted permanently."
                } else {
                    val msg = extractErrorMessage(body) ?: "Delete failed (HTTP ${resp.code})"
                    false to msg
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Account deletion error", t)
            false to (t.message ?: "Network error")
        }
    }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        val token = _state.value.user?.accessToken
        if (!token.isNullOrBlank() && isConfigured()) {
            runCatching {
                val req = Request.Builder()
                    .url("${supabaseUrl()}/auth/v1/logout")
                    .addHeader("apikey", supabaseAnonKey())
                    .addHeader("Authorization", "Bearer $token")
                    .post("{}".toRequestBody(jsonMedia))
                    .build()
                http.newCall(req).execute().close()
            }
        }
        clearLocalSession()
        InkMotionTelemetry.trackActivity("supabase_signout", "")
    }

    private fun clearLocalSession() {
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()
            ?.remove(KEY_SESSION_JSON)
            ?.apply()
        InkMotionTelemetry.updateSignedInUser(null, null)
        BillingManager.onUserSignedOut()
        _state.update { it.copy(user = null, wallet = null, isAdmin = false, error = null, notice = null) }
    }

    private fun persistUser(user: SupabaseUser) {
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()
            ?.putString(KEY_SESSION_JSON, gson.toJson(user))
            ?.apply()
        pushTelemetryIdentity(user)
        BillingManager.onUserSignedIn(user.id)
        _state.update {
            it.copy(
                user = user,
                isAdmin = user.email?.equals("primadex.online@gmail.com", ignoreCase = true) == true
            )
        }
    }

    private fun pushTelemetryIdentity(user: SupabaseUser) {
        InkMotionTelemetry.updateSignedInUser(
            userId = user.id,
            email = user.email,
            phoneNumber = user.phoneNumber,
            fullName = user.fullName,
            username = null,
            imageUrl = user.avatarUrl,
            authMethod = "supabase_${user.authProvider}"
        )
    }

    private fun parseSessionResponse(body: String, defaultProvider: String): SupabaseUser? {
        val obj = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull() ?: return null
        val access = obj.get("access_token")?.takeIf { !it.isJsonNull }?.asString ?: return null
        val refresh = obj.get("refresh_token")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
        val expiresAt = obj.get("expires_at")?.takeIf { !it.isJsonNull }?.asLong
            ?: ((System.currentTimeMillis() / 1000L) + (obj.get("expires_in")?.asLong ?: 3600L))
        val uObj = obj.getAsJsonObject("user") ?: return null
        return parseUserObject(uObj, access, refresh, expiresAt, defaultProvider)
    }

    private fun parseUserObject(
        uObj: JsonObject,
        accessToken: String,
        refreshToken: String,
        expiresAtEpochSec: Long,
        defaultProvider: String
    ): SupabaseUser? {
        val id = uObj.get("id")?.takeIf { !it.isJsonNull }?.asString ?: return null
        val email = uObj.get("email")?.takeIf { !it.isJsonNull }?.asString
        val phone = uObj.get("phone")?.takeIf { !it.isJsonNull }?.asString
        val meta = uObj.getAsJsonObject("user_metadata")
        val appMeta = uObj.getAsJsonObject("app_metadata")
        val fullName = meta?.get("full_name")?.takeIf { !it.isJsonNull }?.asString
            ?: meta?.get("name")?.takeIf { !it.isJsonNull }?.asString
        val avatar = meta?.get("avatar_url")?.takeIf { !it.isJsonNull }?.asString
            ?: meta?.get("picture")?.takeIf { !it.isJsonNull }?.asString
        val provider = appMeta?.get("provider")?.takeIf { !it.isJsonNull }?.asString ?: defaultProvider
        return SupabaseUser(
            id = id,
            email = email,
            fullName = fullName,
            avatarUrl = avatar,
            phoneNumber = phone,
            authProvider = provider,
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresAtEpochSec = expiresAtEpochSec
        )
    }

    private fun parseWalletObject(obj: JsonObject): UserWalletInfo {
        val secondsBal = obj.get("seconds_balance")?.takeIf { !it.isJsonNull }?.asLong
            ?: obj.get("credits_balance")?.takeIf { !it.isJsonNull }?.asLong
            ?: 0L
        val reservedSec = obj.get("reserved_seconds")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
        val lifetimeGranted = obj.get("lifetime_seconds_granted")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
        return UserWalletInfo(
            secondsBalance = secondsBal,
            reservedSeconds = reservedSec,
            lifetimeSecondsGranted = lifetimeGranted,
            planTier = obj.get("plan_tier")?.takeIf { !it.isJsonNull }?.asString ?: "free",
            subscriptionStatus = obj.get("subscription_status")?.takeIf { !it.isJsonNull }?.asString ?: "inactive",
            subscriptionExpiresAt = obj.get("subscription_expires_at")?.takeIf { !it.isJsonNull }?.asString
        )
    }

    private fun parsePlans(pricingObj: JsonObject?): List<SubscriptionPlanOption>? {
        val arr = pricingObj?.get("plans")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        val list = arr.mapNotNull { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val id = o.get("id")?.takeIf { !it.isJsonNull }?.asString ?: return@mapNotNull null
            SubscriptionPlanOption(
                id = id,
                name = o.get("name")?.takeIf { !it.isJsonNull }?.asString ?: id,
                displayDuration = o.get("display_duration")?.takeIf { !it.isJsonNull }?.asString ?: "",
                priceInr = o.get("price_inr")?.takeIf { !it.isJsonNull }?.asInt ?: 49,
                seconds = o.get("seconds")?.takeIf { !it.isJsonNull }?.asLong ?: 900L,
                badge = o.get("badge")?.takeIf { !it.isJsonNull }?.asString ?: ""
            )
        }
        return list.ifEmpty { null }
    }

    private fun extractErrorMessage(body: String): String? {
        Log.w(TAG, "Supabase auth error body: $body")
        val obj = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull() ?: return null
        val code = obj.get("error_code")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
        val rawMsg = obj.get("error_description")?.takeIf { !it.isJsonNull }?.asString
            ?: obj.get("msg")?.takeIf { !it.isJsonNull }?.asString
            ?: obj.get("message")?.takeIf { !it.isJsonNull }?.asString
            ?: obj.get("error")?.takeIf { !it.isJsonNull }?.asString
        return when (code) {
            "email_not_confirmed" -> "Email not confirmed yet. Check your inbox (or tap Resend Verification), or turn off 'Confirm email' in Supabase Auth settings."
            "invalid_credentials" -> "Invalid email or password. If you haven't created an account yet, switch to Sign Up."
            "user_already_exists" -> "This email is already registered. Switch to Sign In."
            "over_email_send_rate_limit" -> "Too many emails sent. Wait a minute or turn off 'Confirm email' in Supabase Auth → Providers → Email."
            else -> rawMsg
        }
    }

    private fun generatePkceVerifier(): String {
        val bytes = ByteArray(48)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun sha256Base64Url(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }
}
