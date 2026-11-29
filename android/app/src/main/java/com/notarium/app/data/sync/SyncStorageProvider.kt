package com.notarium.app.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.notarium.app.data.json.NotariumJsonCodec
import com.notarium.app.data.model.NotariumData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.time.Instant
import java.util.Base64

object VaultConfig {
    const val API_BASE = "https://api.github.com"
    const val DEFAULT_REPO = "hoxmarch/vault-notarium"
    const val VAULT_FILE_PATH = "notarium-vault.enc.json"

    fun normalizeRepo(raw: String): String = raw
        .trim()
        .replace(Regex("^https?://github\\.com/", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\.git$", RegexOption.IGNORE_CASE), "")
        .trim('/')

    fun isValidRepo(repo: String): Boolean =
        Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$").matches(repo)
}

data class VaultCredentials(
    val repo: String = VaultConfig.DEFAULT_REPO,
    val token: String = "",
    val passphrase: String = ""
) {
    val isReady: Boolean
        get() = VaultConfig.isValidRepo(repo) && token.isNotBlank() && passphrase.isNotBlank()
}

class SyncConflictException(message: String = "SYNC_CONFLICT") : IllegalStateException(message)

interface SyncStorageProvider {
    val providerName: String
    fun isOnline(): Boolean
    fun isAuthenticated(): Boolean
    suspend fun readRemoteData(): NotariumData?
    suspend fun writeRemoteData(data: NotariumData)
}

/**
 * Produkční implementace SyncStorageProvider pro privátní GitHub repozitář (Contents API)
 * s klientským End-to-End šifrováním AES-256-GCM + PBKDF2-SHA256.
 */
class GitHubVaultStorageProvider(
    private val context: Context,
    private val credentialsProvider: () -> VaultCredentials
) : SyncStorageProvider {

    override val providerName: String
        get() = "GitHub Vault (${credentialsProvider().repo})"

    private val client = OkHttpClient()
    @Volatile private var cachedFileSha: String? = null

    override fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun isAuthenticated(): Boolean = credentialsProvider().isReady

    fun clearCachedSha() {
        cachedFileSha = null
    }

    override suspend fun readRemoteData(): NotariumData? = withContext(Dispatchers.IO) {
        val creds = credentialsProvider()
        if (!creds.isReady) throw IllegalStateException("UNAUTHENTICATED")
        if (!isOnline()) throw IllegalStateException("OFFLINE")

        val url = "${VaultConfig.API_BASE}/repos/${creds.repo}/contents/${VaultConfig.VAULT_FILE_PATH}"
        val req = baseRequestBuilder(url, creds.token).get().build()

        client.newCall(req).execute().use { resp ->
            val bodyStr = resp.body?.string()
            if (resp.code == 404) {
                verifyRepoAccessible(creds)
                cachedFileSha = null
                return@withContext null
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException(formatGitHubError("GitHub Vault čtení", resp.code, bodyStr, creds.repo))
            }
            if (bodyStr.isNullOrBlank()) return@withContext null

            val fileMeta = JSONObject(bodyStr)
            val sha = fileMeta.optString("sha").takeIf { it.isNotBlank() }
            cachedFileSha = sha

            var contentB64 = fileMeta.optString("content", "")
            if (contentB64.isBlank() && sha != null) {
                // Fallback pro soubory > 1 MB (Git Blobs API)
                val blobUrl = "${VaultConfig.API_BASE}/repos/${creds.repo}/git/blobs/$sha"
                val blobReq = baseRequestBuilder(blobUrl, creds.token).get().build()
                client.newCall(blobReq).execute().use { blobResp ->
                    val blobBody = blobResp.body?.string()
                    if (!blobResp.isSuccessful) {
                        throw IllegalStateException(formatGitHubError("GitHub Vault blob čtení", blobResp.code, blobBody, creds.repo))
                    }
                    contentB64 = JSONObject(blobBody ?: "{}").optString("content", "")
                }
            }

            val cleanB64 = contentB64.replace(Regex("\\s+"), "")
            if (cleanB64.isBlank()) return@withContext null

            val envelopeText = String(Base64.getDecoder().decode(cleanB64), Charsets.UTF_8).trim()
            if (envelopeText.isBlank()) return@withContext null

            val decryptedJson = NotariumCrypto.decryptJson(envelopeText, creds.passphrase)
            NotariumJsonCodec.decode(decryptedJson)
        }
    }

    override suspend fun writeRemoteData(data: NotariumData) = withContext(Dispatchers.IO) {
        val creds = credentialsProvider()
        if (!creds.isReady) throw IllegalStateException("UNAUTHENTICATED")
        if (!isOnline()) throw IllegalStateException("OFFLINE")

        val plainJson = NotariumJsonCodec.encode(data)
        val encryptedEnvelopeJson = NotariumCrypto.encryptJson(plainJson, creds.passphrase)
        val b64Content = Base64.getEncoder().encodeToString(encryptedEnvelopeJson.toByteArray(Charsets.UTF_8))

        val payload = JSONObject().apply {
            put("message", "Notarium E2EE sync (${Instant.now()})")
            put("content", b64Content)
            cachedFileSha?.let { put("sha", it) }
        }

        val url = "${VaultConfig.API_BASE}/repos/${creds.repo}/contents/${VaultConfig.VAULT_FILE_PATH}"
        val req = baseRequestBuilder(url, creds.token)
            .put(payload.toString().toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .build()

        client.newCall(req).execute().use { resp ->
            val bodyStr = resp.body?.string()
            if (resp.code == 409 || resp.code == 422) {
                throw SyncConflictException()
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException(formatGitHubError("GitHub Vault zápis", resp.code, bodyStr, creds.repo))
            }
            if (!bodyStr.isNullOrBlank()) {
                val newSha = runCatching {
                    JSONObject(bodyStr).optJSONObject("content")?.optString("sha")
                }.getOrNull()?.takeIf { it.isNotBlank() }
                if (newSha != null) cachedFileSha = newSha
            }
        }
    }

    private fun verifyRepoAccessible(creds: VaultCredentials) {
        val repoUrl = "${VaultConfig.API_BASE}/repos/${creds.repo}"
        val req = baseRequestBuilder(repoUrl, creds.token).get().build()
        client.newCall(req).execute().use { resp ->
            val bodyStr = resp.body?.string()
            if (!resp.isSuccessful) {
                throw IllegalStateException(formatGitHubError("Repozitář ${creds.repo} není dostupný", resp.code, bodyStr, creds.repo))
            }
        }
    }

    private fun baseRequestBuilder(url: String, token: String): Request.Builder =
        Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("Cache-Control", "no-cache")

    private fun formatGitHubError(op: String, code: Int, body: String?, repo: String): String {
        if (code == 401) return "$op (401): Neplatný nebo expirovaný GitHub token."
        if (code == 403) return "$op (403): Token nemá oprávnění Contents (Read and write) pro $repo."
        val detail = runCatching {
            body?.let { JSONObject(it).optString("message") }
        }.getOrNull()?.takeIf { it.isNotBlank() }
        return if (detail != null) "$op ($code): $detail" else "$op ($code)"
    }
}
