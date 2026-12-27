package com.mbazed.budgify

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.net.HttpURLConnection
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class CloudException(message: String, val statusCode: Int? = null) : IllegalStateException(message)

internal fun sessionNeedsRefresh(
    accessToken: String?,
    expiresAtEpochSeconds: Long?,
    nowEpochSeconds: Long,
    leewaySeconds: Long = 120L
): Boolean {
    if (accessToken.isNullOrBlank()) return true
    if (expiresAtEpochSeconds == null || expiresAtEpochSeconds <= 0L) return true
    return nowEpochSeconds + leewaySeconds >= expiresAtEpochSeconds
}

internal fun resolveSessionExpiry(expiresAt: Long?, expiresIn: Long?, nowEpochSeconds: Long): Long? =
    when {
        expiresAt != null && expiresAt > 0L -> expiresAt
        expiresIn != null && expiresIn > 0L -> nowEpochSeconds + expiresIn
        else -> null
    }

internal fun shouldLockLocalLedger(owner: String?, hasStoredSession: Boolean): Boolean =
    !owner.isNullOrBlank() && !hasStoredSession

internal fun buildUnlockHintsMetadata(profile: UnlockHintsProfile?): JSONObject = JSONObject()
    .put("budgify_hint_name", profile?.cardName?.trim()?.take(80).orEmpty())
    .put("budgify_hint_dob", profile?.dobDdMmYyyy?.filter(Char::isDigit)?.take(8).orEmpty())
    .put("budgify_hint_last4", profile?.cardLast4?.filter(Char::isDigit)?.takeLast(4).orEmpty())

internal fun extractUnlockHintsFromUser(user: JSONObject?): UnlockHintsProfile? {
    val data = user?.optJSONObject("user_metadata") ?: return null
    val p = UnlockHintsProfile(
        cardName = data.optString("budgify_hint_name").trim().take(80),
        dobDdMmYyyy = data.optString("budgify_hint_dob").filter(Char::isDigit).take(8),
        cardLast4 = data.optString("budgify_hint_last4").filter(Char::isDigit).takeLast(4),
    )
    return p.takeUnless { it.isEmpty }
}

internal class Cloud(context: Context) {
    companion object { private val sessionMutex = Mutex() }

    private val app = context.applicationContext
    private val prefs = context.applicationContext.getSharedPreferences("cloud", Context.MODE_PRIVATE)
    private val base = "https://${BuildConfig.PROJECT_REF}.supabase.co"
    private val redirect = "${BuildConfig.APPLICATION_ID}://auth/callback"

    val signedIn get() = prefs.contains("session")
    val ledgerLocked get() = shouldLockLocalLedger(prefs.getString("owner", null), signedIn)
    var guestChosen: Boolean
        get() = prefs.getBoolean("guestChosen", false)
        set(value) { prefs.edit().putBoolean("guestChosen", value).apply() }

    private fun requireClientKey(): String {
        val key = BuildConfig.SUPABASE_KEY
        if (key.isEmpty()) throw CloudException("This build needs a Supabase client key.")
        return key
    }

    private fun normalizeExpiry(session: JSONObject, nowEpochSeconds: Long = Instant.now().epochSecond) {
        val expiresAt = if (session.has("expires_at") && !session.isNull("expires_at")) session.optLong("expires_at") else null
        val expiresIn = if (session.has("expires_in") && !session.isNull("expires_in")) session.optLong("expires_in") else null
        resolveSessionExpiry(expiresAt, expiresIn, nowEpochSeconds)?.let { session.put("expires_at", it) }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("budgify-cloud", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder("budgify-cloud",
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    private fun storeSecret(name: String, value: String, edit: android.content.SharedPreferences.Editor = prefs.edit()) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val ciphertext = cipher.doFinal(value.toByteArray())
        check(edit.putString(name, Base64.encodeToString(cipher.iv + ciphertext, Base64.NO_WRAP)).commit())
    }

    private fun secret(name: String): String? {
        val stored = prefs.getString(name, null) ?: return null
        val bytes = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        }
        return cipher.doFinal(bytes, 12, bytes.size - 12).toString(Charsets.UTF_8)
    }

    private fun request(path: String, body: JSONObject? = null, bearer: String? = null,
                        preference: String? = null, method: String = "POST"): String {
        val clientKey = requireClientKey()
        val connection = URL(base + path).openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("apikey", clientKey)
            bearer?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            preference?.let { connection.setRequestProperty("Prefer", it) }
            if (body != null) {
                connection.requestMethod = method
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val status = connection.responseCode
            if (status !in 200..299) {
                throw CloudException("Supabase returned HTTP $status. Try again or sign in again.", status)
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun newChallenge(): String {
        val flags = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
        val verifier = Base64.encodeToString(ByteArray(32).also(SecureRandom()::nextBytes), flags)
        storeSecret("verifier", verifier)
        return Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()), flags
        )
    }

    suspend fun googleSignInUrl(): Uri = withContext(Dispatchers.IO) {
        requireClientKey()
        Uri.parse("$base/auth/v1/authorize").buildUpon()
            .appendQueryParameter("provider", "google")
            .appendQueryParameter("redirect_to", redirect)
            .appendQueryParameter("code_challenge", newChallenge())
            .appendQueryParameter("code_challenge_method", "s256")
            .build()
    }

    suspend fun sendLink(email: String) = withContext(Dispatchers.IO) {
        val challenge = newChallenge()
        request("/auth/v1/otp?redirect_to=" + Uri.encode(redirect), JSONObject()
            .put("email", email).put("create_user", false)
            .put("code_challenge", challenge).put("code_challenge_method", "s256"))
        Unit
    }

    suspend fun signInWithPassword(email: String, password: String) = sessionMutex.withLock {
        withContext(Dispatchers.IO) {
            val cleanEmail = email.trim()
            if (!cleanEmail.contains('@') || password.isEmpty()) {
                throw CloudException("Enter a valid email and password.")
            }
            val session = try {
                JSONObject(
                    request(
                        "/auth/v1/token?grant_type=password",
                        JSONObject().put("email", cleanEmail).put("password", password)
                    )
                )
            } catch (e: CloudException) {
                if (e.statusCode == 400 || e.statusCode == 401) {
                    throw CloudException("Invalid email or password.", e.statusCode)
                }
                throw e
            }
            bind(session)
        }
    }

    suspend fun signUpWithPassword(email: String, password: String): Boolean = sessionMutex.withLock {
        withContext(Dispatchers.IO) {
            val cleanEmail = email.trim()
            if (!cleanEmail.contains('@') || password.length < 6) {
                throw CloudException("Use a valid email and a password of at least 6 characters.")
            }
            val resp = try {
                JSONObject(
                    request(
                        "/auth/v1/signup",
                        JSONObject().put("email", cleanEmail).put("password", password)
                    )
                )
            } catch (e: CloudException) {
                if (e.statusCode == 400 || e.statusCode == 422) {
                    throw CloudException("Could not create account. Check your email or try signing in.", e.statusCode)
                }
                throw e
            }
            if (resp.optString("access_token").isNotBlank() && resp.optJSONObject("user") != null) {
                bind(resp)
                true
            } else {
                false
            }
        }
    }

    suspend fun accept(uri: Uri) = sessionMutex.withLock { withContext(Dispatchers.IO) {
        if (uri.scheme != BuildConfig.APPLICATION_ID || uri.host != "auth" || uri.path != "/callback") {
            throw CloudException("Unrecognized sign-in callback.")
        }
        val oauthError = uri.getQueryParameter("error")
        if (!oauthError.isNullOrBlank()) {
            throw CloudException(
                if (oauthError == "access_denied") "Sign-in was canceled. Try again."
                else "Sign-in could not be completed. Try again."
            )
        }
        val code = uri.getQueryParameter("code")?.takeIf { it.isNotBlank() }
            ?: throw CloudException("No sign-in code. Start sign-in again.")
        val verifier = secret("verifier")?.takeIf { it.isNotBlank() }
            ?: throw CloudException("Sign-in session expired on this device. Start sign-in again.")
        val session = JSONObject(request("/auth/v1/token?grant_type=pkce", JSONObject()
            .put("auth_code", code).put("code_verifier", verifier)))
        bind(session)
    } }

    suspend fun nativeSignIn(context: Context) {
        val nonce = java.util.UUID.randomUUID().toString()
        val hash = MessageDigest.getInstance("SHA-256").digest(nonce.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val option = com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
            .Builder(BuildConfig.GOOGLE_CLIENT).setNonce(hash).build()
        val result = androidx.credentials.CredentialManager.create(context).getCredential(context,
            androidx.credentials.GetCredentialRequest.Builder().addCredentialOption(option).build())
        val credential = result.credential as? androidx.credentials.CustomCredential
            ?: throw CloudException("No Google credential was returned.")
        val token = com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
            .createFrom(credential.data).idToken
        sessionMutex.withLock {
            withContext(Dispatchers.IO) {
                bind(JSONObject(request("/auth/v1/token?grant_type=id_token", JSONObject()
                    .put("provider", "google").put("id_token", token).put("nonce", nonce))))
            }
        }
    }

    private suspend fun bind(session: JSONObject) {
        normalizeExpiry(session)
        val owner = session.getJSONObject("user").getString("id")
        check(owner.isNotBlank())
        if (signedIn) throw CloudException("Sign out before switching accounts.")
        SmsImport.scanMutex.withLock {
            val legacy = accountScope(app).legacy
            AccountScope(owner, legacy) // Validate before binding the existing files.
            val edit = prefs.edit().putString("legacyOwner", legacy.orEmpty())
                .putString("owner", owner).remove("verifier")
            storeSecret("session", session.toString(), edit)
        }
        extractUnlockHintsFromUser(session.optJSONObject("user"))?.let { hints ->
            val vault = StatementUnlockProfile(app)
            if (runCatching { vault.readProfile() }.getOrNull() == null) {
                runCatching { vault.saveProfile(hints) }
            }
        }
    }

    val guestAvailable get() = accountScope(app).legacy == null

    suspend fun signOut(guest: Boolean = false) = sessionMutex.withLock {
        SmsImport.scanMutex.withLock {
            val edit = prefs.edit().remove("session").remove("verifier")
            if (guest) {
                check(!signedIn && guestAvailable)
                edit.remove("owner")
            }
            check(edit.commit())
        }
    }

    suspend fun requestDeletion(expected: AccountScope) = sessionMutex.withLock {
        withContext(Dispatchers.IO) {
            check(BuildConfig.APPLICATION_ID.endsWith(".staging"))
            val session = JSONObject(secret("session") ?: throw CloudException("Sign in first."))
            check(expected == accountScope(app) && expected.owner == session.getJSONObject("user").getString("id"))
            try {
                request("/rest/v1/budgify_deletion_requests", JSONObject().put("confirmed", true),
                    session.getString("access_token"), "return=minimal")
            } catch (error: CloudException) {
                if (error.statusCode != 409) throw error
            }
            Unit
        }
    }

    suspend fun providerLabel(): String = sessionMutex.withLock {
        withContext(Dispatchers.IO) {
            val user = JSONObject(secret("session") ?: return@withContext "Account").getJSONObject("user")
            when (user.optJSONObject("app_metadata")?.optString("provider")) {
                "google" -> "Google"
                "email" -> "Email"
                else -> "Account"
            }
        }
    }

    suspend fun profile(name: String? = null): Pair<String, String> = sessionMutex.withLock {
        withContext(Dispatchers.IO) {
            var session = JSONObject(secret("session") ?: throw CloudException("Sign in first."))
            if (sessionNeedsRefresh(session.optString("access_token"), session.optLong("expires_at"), Instant.now().epochSecond))
                session = refreshSession(session)
            val user = if (name == null) session.getJSONObject("user") else {
                require(name.trim().length in 1..80)
                val updated = JSONObject(request("/auth/v1/user",
                    JSONObject().put("data", JSONObject().put("budgify_name", name.trim())),
                    session.getString("access_token"), method = "PUT"))
                check(updated.getString("id") == accountScope(app).owner)
                storeSecret("session", session.put("user", updated).toString())
                updated
            }
            val data = user.optJSONObject("user_metadata")
            user.optString("email") to (data?.optString("budgify_name")?.ifBlank { data.optString("full_name") }.orEmpty())
        }
    }

    internal suspend fun syncUnlockHints(profile: UnlockHintsProfile? = null, clear: Boolean = false): UnlockHintsProfile? = sessionMutex.withLock {
        withContext(Dispatchers.IO) {
            var session = JSONObject(secret("session") ?: throw CloudException("Sign in first."))
            val expiresAt = if (session.has("expires_at") && !session.isNull("expires_at")) session.optLong("expires_at") else null
            if (sessionNeedsRefresh(session.optString("access_token"), expiresAt, Instant.now().epochSecond))
                session = refreshSession(session)
            val user = when {
                clear -> JSONObject(request("/auth/v1/user",
                    JSONObject().put("data", buildUnlockHintsMetadata(null)),
                    session.getString("access_token"), method = "PUT"))
                profile != null -> JSONObject(request("/auth/v1/user",
                    JSONObject().put("data", buildUnlockHintsMetadata(profile)),
                    session.getString("access_token"), method = "PUT"))
                else -> JSONObject(request("/auth/v1/user", bearer = session.getString("access_token")))
            }
            check(user.getString("id") == accountScope(app).owner)
            storeSecret("session", session.put("user", user).toString())
            if (clear) null else extractUnlockHintsFromUser(user)
        }
    }

    private fun refreshSession(current: JSONObject): JSONObject {
        val refreshToken = current.optString("refresh_token").takeIf { it.isNotBlank() }
            ?: throw CloudException("Sign-in expired. Sign in again.")
        val fresh = JSONObject(request("/auth/v1/token?grant_type=refresh_token",
            JSONObject().put("refresh_token", refreshToken)))
        normalizeExpiry(fresh)
        storeSecret("session", fresh.toString())
        return fresh
    }

    private suspend fun syncWithSession(ledger: Ledger, session: JSONObject) {
        val token = session.optString("access_token").takeIf { it.isNotBlank() }
            ?: throw CloudException("Sign-in expired. Sign in again.")
        val owner = session.getJSONObject("user").getString("id")
        check(owner.isNotBlank())
        if (owner != prefs.getString("owner", null)) {
            throw CloudException("Sign in with the account already linked to this ledger.")
        }
        check(Store.open(app).ledger() === ledger)
        var conflict = false
        for (change in ledger.pending()) {
            val entry = ledger.find(change.entryId)
            val row = JSONObject().put("id", change.entryId).put("owner_id", owner)
            if (change.deleted) {
                // Use a tombstone even when the original upload never completed.
                row.put("name", "Deleted").put("paise", 1).put("kind", "Expense")
                    .put("category", "Other").put("day", "1970-01-01")
                    .put("deleted_at", Instant.now().toString())
            } else {
                if (entry == null) continue
                row.put("name", entry.name).put("paise", entry.paise).put("kind", entry.kind)
                    .put("category", entry.category).put("day", entry.day)
                    .put("created_at", Instant.ofEpochMilli(entry.created).toString())
                    .put("deleted_at", JSONObject.NULL)
            }
            val expected = ledger.version(change.entryId)
            val path = "/rest/v1/budgify_entries?owner_id=eq.$owner&id=eq.${java.util.UUID.fromString(change.entryId)}"
            val changed = if (expected == null) JSONArray() else JSONArray(request(
                "$path&revision=eq.$expected&deleted_at=is.null",
                row.put("revision", expected + 1), token, "return=representation", "PATCH"))
            val result = if (changed.length() > 0) changed else JSONArray(request(
                "/rest/v1/budgify_entries?on_conflict=owner_id,id", row.put("revision", 1), token,
                "resolution=ignore-duplicates,return=representation"))
            val remote = if (result.length() > 0) result.getJSONObject(0)
                else JSONArray(request(path, bearer = token)).getJSONObject(0)
            // A dropped response can leave an already applied change in the queue.
            val equivalent = if (change.deleted) !remote.isNull("deleted_at")
                else remote.isNull("deleted_at") && listOf("name", "paise", "kind", "category", "day")
                    .all { remote.getString(it) == row.getString(it) }
            if (equivalent) ledger.uploaded(change, remote.getLong("revision"))
            else conflict = true
        }
        val versions = mutableListOf<CloudVersion>()
        var offset = 0
        val entries = mutableListOf<Entry>()
        val deleted = mutableListOf<String>()
        do {
            val page = JSONArray(request("/rest/v1/budgify_entries?owner_id=eq.$owner&select=revision,id,name,paise,kind,category,day,created_at,deleted_at&order=id&limit=250&offset=$offset",
                bearer = token))
            for (i in 0 until page.length()) {
                val row = page.getJSONObject(i)
                val id = row.getString("id")
                versions += CloudVersion(id, row.getLong("revision"))
                if (row.isNull("deleted_at")) {
                    entries += Entry(id, row.getString("name"), row.getLong("paise"), row.getString("kind"),
                        row.getString("category"), row.getString("day"), Instant.parse(row.getString("created_at")).toEpochMilli())
                } else deleted += id
            }
            offset += page.length()
        } while (page.length() == 250)
        ledger.merge(entries, deleted, versions)
        val vault = StatementUnlockProfile(app)
        val localHints = runCatching { vault.readProfile() }.getOrNull()
        val remoteHints = extractUnlockHintsFromUser(session.optJSONObject("user"))
        val decision = decideStatementMetadataSync(vault.pendingSync, localHints, remoteHints)
        when {
            decision.pushClear -> runCatching {
                val updatedUser = JSONObject(request("/auth/v1/user",
                    JSONObject().put("data", buildUnlockHintsMetadata(null)),
                    token, method = "PUT"))
                if (updatedUser.optString("id") == owner) {
                    storeSecret("session", session.put("user", updatedUser).toString())
                    vault.clearPendingSync()
                }
            }
            decision.pushProfile != null -> runCatching {
                val updatedUser = JSONObject(request("/auth/v1/user",
                    JSONObject().put("data", buildUnlockHintsMetadata(decision.pushProfile)),
                    token, method = "PUT"))
                if (updatedUser.optString("id") == owner) {
                    storeSecret("session", session.put("user", updatedUser).toString())
                    vault.clearPendingSync()
                }
            }
            decision.applyRemote != null -> runCatching {
                vault.saveProfile(decision.applyRemote, markPending = false)
            }
        }
        if (conflict) throw CloudException("Some entries changed on another device. Local changes are still queued.")
    }

    suspend fun sync(ledger: Ledger) = sessionMutex.withLock {
        withContext(Dispatchers.IO) {
            val stored = secret("session") ?: throw CloudException("Sign in first.")
            val session = JSONObject(stored)
            val expiresAt = if (session.has("expires_at") && !session.isNull("expires_at")) session.optLong("expires_at") else null
            val needsRefresh = sessionNeedsRefresh(
                session.optString("access_token"),
                expiresAt,
                Instant.now().epochSecond
            )
            var active = if (needsRefresh) refreshSession(session) else session
            try {
                syncWithSession(ledger, active)
            } catch (error: CloudException) {
                if (error.statusCode == 401 && !needsRefresh) {
                    active = refreshSession(active)
                    syncWithSession(ledger, active)
                } else {
                    throw error
                }
            }
        }
    }
}
