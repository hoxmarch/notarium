package com.notarium.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.notarium.app.data.model.NotariumThemeMode
import com.notarium.app.data.sync.VaultConfig
import com.notarium.app.data.sync.VaultCredentials
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.notariumDataStore: DataStore<Preferences> by preferencesDataStore(name = "notarium_prefs")

data class AppPreferences(
    val theme: NotariumThemeMode = NotariumThemeMode.DEFAULT,
    val uiScale: Float = 1.0f,
    val vaultRepo: String = VaultConfig.DEFAULT_REPO,
    val vaultToken: String = "",
    val vaultPassphrase: String = "",
    val lastSyncAt: String? = null,
    val initialized: Boolean = false,
    val cloudInitialized: Boolean = false
) {
    val vaultCredentials: VaultCredentials
        get() = VaultCredentials(repo = vaultRepo, token = vaultToken, passphrase = vaultPassphrase)
}

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME = stringPreferencesKey("theme")
        val UI_SCALE = floatPreferencesKey("ui_scale")
        val VAULT_REPO = stringPreferencesKey("vault_repo")
        val VAULT_TOKEN = stringPreferencesKey("vault_token")
        val VAULT_PASSPHRASE = stringPreferencesKey("vault_passphrase")
        val LAST_SYNC_AT = stringPreferencesKey("last_sync_at")
        val INITIALIZED = booleanPreferencesKey("initialized")
        val CLOUD_INITIALIZED = booleanPreferencesKey("cloud_initialized")
    }

    val preferencesFlow: Flow<AppPreferences> = context.notariumDataStore.data.map { prefs ->
        AppPreferences(
            theme = NotariumThemeMode.fromWire(prefs[Keys.THEME]),
            uiScale = (prefs[Keys.UI_SCALE] ?: 1.0f).coerceIn(0.85f, 1.40f),
            vaultRepo = prefs[Keys.VAULT_REPO]?.takeIf { it.isNotBlank() } ?: VaultConfig.DEFAULT_REPO,
            vaultToken = prefs[Keys.VAULT_TOKEN] ?: "",
            vaultPassphrase = prefs[Keys.VAULT_PASSPHRASE] ?: "",
            lastSyncAt = prefs[Keys.LAST_SYNC_AT],
            initialized = prefs[Keys.INITIALIZED] ?: false,
            cloudInitialized = prefs[Keys.CLOUD_INITIALIZED] ?: false
        )
    }

    suspend fun current(): AppPreferences = preferencesFlow.first()

    suspend fun setTheme(theme: NotariumThemeMode) {
        context.notariumDataStore.edit { it[Keys.THEME] = theme.wireValue }
    }

    suspend fun setUiScale(scale: Float) {
        context.notariumDataStore.edit { it[Keys.UI_SCALE] = scale.coerceIn(0.85f, 1.40f) }
    }

    suspend fun setVaultCredentials(creds: VaultCredentials) {
        context.notariumDataStore.edit {
            it[Keys.VAULT_REPO] = creds.repo.ifBlank { VaultConfig.DEFAULT_REPO }
            if (creds.token.isBlank()) it.remove(Keys.VAULT_TOKEN) else it[Keys.VAULT_TOKEN] = creds.token
            if (creds.passphrase.isBlank()) it.remove(Keys.VAULT_PASSPHRASE) else it[Keys.VAULT_PASSPHRASE] = creds.passphrase
        }
    }

    suspend fun clearVaultCredentials() {
        context.notariumDataStore.edit {
            it.remove(Keys.VAULT_TOKEN)
            it.remove(Keys.VAULT_PASSPHRASE)
        }
    }

    suspend fun setLastSyncAt(iso: String) {
        context.notariumDataStore.edit { it[Keys.LAST_SYNC_AT] = iso }
    }

    suspend fun markInitialized() {
        context.notariumDataStore.edit { it[Keys.INITIALIZED] = true }
    }

    suspend fun markCloudInitialized() {
        context.notariumDataStore.edit { it[Keys.CLOUD_INITIALIZED] = true }
    }
}
