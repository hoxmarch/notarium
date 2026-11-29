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
import java.net.URLEncoder

/**
 * Konfigurace pro produkční Google Drive API v3 (scope: drive.file).
 * Pro ostré nasazení vložte svůj Google OAuth 2.0 Web/Android CLIENT_ID (viz README.md).
 */
object DriveConfig {
    const val CLIENT_ID = "819941673712-n085h05cmkk3fupkdq3anf6diitpt5d3.apps.googleusercontent.com"
    const val PROJECT_ID = "notarium-516119"
    const val SCOPE_DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"
    const val FOLDER_NAME = "Notarium"
    const val DATA_FILE_NAME = "notarium-data.json"

    fun isConfigured(): Boolean = !CLIENT_ID.startsWith("YOUR_GOOGLE_OAUTH")
}

interface SyncStorageProvider {
    val providerName: String
    fun isOnline(): Boolean
    fun isAuthenticated(): Boolean
    suspend fun readRemoteData(): NotariumData?
    suspend fun writeRemoteData(data: NotariumData)
}

/**
 * Produkční implementace SyncStorageProvider pro Google Drive API v3 (složka Notarium / notarium-data.json).
 */
class GoogleDriveStorageProvider(
    private val context: Context,
    private val accessTokenProvider: () -> String?
) : SyncStorageProvider {

    override val providerName: String = "GoogleDriveStorageProvider"

    private val client = OkHttpClient()
    @Volatile private var cachedFolderId: String? = null
    @Volatile private var cachedFileId: String? = null

    override fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun isAuthenticated(): Boolean = !accessTokenProvider().isNullOrBlank()

    override suspend fun readRemoteData(): NotariumData? = withContext(Dispatchers.IO) {
        val token = accessTokenProvider() ?: throw IllegalStateException("UNAUTHENTICATED")
        if (!isOnline()) throw IllegalStateException("OFFLINE")

        val folderId = ensureFolder(token)
        val fileId = findDataFile(token, folderId) ?: return@withContext null

        val req = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files/$fileId?alt=media")
            .header("Authorization", "Bearer $token")
            .get()
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException(formatDriveError("Drive read", resp.code, resp.body?.string()))
            }
            val body = resp.body?.string() ?: return@withContext null
            if (body.isBlank()) return@withContext null
            NotariumJsonCodec.decode(body)
        }
    }

    override suspend fun writeRemoteData(data: NotariumData) = withContext(Dispatchers.IO) {
        val token = accessTokenProvider() ?: throw IllegalStateException("UNAUTHENTICATED")
        if (!isOnline()) throw IllegalStateException("OFFLINE")

        val folderId = ensureFolder(token)
        val fileId = findDataFile(token, folderId)
        val jsonPayload = NotariumJsonCodec.encode(data)

        if (fileId != null) {
            val mediaBody = jsonPayload.toRequestBody("application/json; charset=UTF-8".toMediaType())
            val req = Request.Builder()
                .url("https://www.googleapis.com/upload/drive/v3/files/$fileId?uploadType=media&fields=id,modifiedTime")
                .header("Authorization", "Bearer $token")
                .patch(mediaBody)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException(formatDriveError("Drive update", resp.code, resp.body?.string()))
                }
            }
            return@withContext
        }

        val boundary = "notariumAndroidBoundary314159"
        val metadata = JSONObject().apply {
            put("name", DriveConfig.DATA_FILE_NAME)
            put("mimeType", "application/json")
            put("parents", org.json.JSONArray().put(folderId))
        }

        val multipartBody = buildString {
            append("\r\n--").append(boundary).append("\r\n")
            append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
            append(metadata.toString())
            append("\r\n--").append(boundary).append("\r\n")
            append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
            append(jsonPayload)
            append("\r\n--").append(boundary).append("--")
        }.toRequestBody("multipart/related; boundary=$boundary".toMediaType())

        val req = Request.Builder()
            .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,name")
            .header("Authorization", "Bearer $token")
            .post(multipartBody)
            .build()

        client.newCall(req).execute().use { resp ->
            val bodyStr = resp.body?.string()
            if (!resp.isSuccessful) {
                throw IllegalStateException(formatDriveError("Drive upload", resp.code, bodyStr))
            }
            if (cachedFileId == null && !bodyStr.isNullOrBlank()) {
                cachedFileId = JSONObject(bodyStr).optString("id").takeIf { it.isNotBlank() }
            }
        }
    }

    fun clearCachedIds() {
        cachedFolderId = null
        cachedFileId = null
    }

    private fun formatDriveError(op: String, code: Int, body: String?): String {
        val detail = runCatching {
            body?.let { JSONObject(it).optJSONObject("error")?.optString("message") }
        }.getOrNull()?.takeIf { it.isNotBlank() }
        return if (detail != null) "$op ($code): $detail" else "$op ($code)"
    }

    private fun ensureFolder(token: String): String {
        cachedFolderId?.let { return it }
        val query = URLEncoder.encode(
            "name='${DriveConfig.FOLDER_NAME}' and mimeType='application/vnd.google-apps.folder' and trashed=false",
            "UTF-8"
        )
        val listReq = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?q=$query&fields=files(id,name)&spaces=drive")
            .header("Authorization", "Bearer $token")
            .get()
            .build()

        client.newCall(listReq).execute().use { resp ->
            val body = resp.body?.string()
            if (!resp.isSuccessful) throw IllegalStateException(formatDriveError("Drive folder lookup", resp.code, body))
            val files = JSONObject(body ?: "{}").optJSONArray("files")
            if (files != null && files.length() > 0) {
                val id = files.getJSONObject(0).getString("id")
                cachedFolderId = id
                return id
            }
        }

        val createMeta = JSONObject()
            .put("name", DriveConfig.FOLDER_NAME)
            .put("mimeType", "application/vnd.google-apps.folder")
            .toString()
            .toRequestBody("application/json; charset=UTF-8".toMediaType())

        val createReq = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?fields=id,name")
            .header("Authorization", "Bearer $token")
            .post(createMeta)
            .build()

        client.newCall(createReq).execute().use { resp ->
            val body = resp.body?.string()
            if (!resp.isSuccessful) throw IllegalStateException(formatDriveError("Drive folder create", resp.code, body))
            val id = JSONObject(body ?: "{}").getString("id")
            cachedFolderId = id
            return id
        }
    }

    private fun findDataFile(token: String, folderId: String): String? {
        cachedFileId?.let { return it }
        val query = URLEncoder.encode(
            "name='${DriveConfig.DATA_FILE_NAME}' and '$folderId' in parents and trashed=false",
            "UTF-8"
        )
        val req = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?q=$query&fields=files(id,name)&spaces=drive")
            .header("Authorization", "Bearer $token")
            .get()
            .build()

        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string()
            if (!resp.isSuccessful) throw IllegalStateException(formatDriveError("Drive file lookup", resp.code, body))
            val files = JSONObject(body ?: "{}").optJSONArray("files")
            if (files != null && files.length() > 0) {
                val id = files.getJSONObject(0).getString("id")
                cachedFileId = id
                return id
            }
        }
        return null
    }
}
