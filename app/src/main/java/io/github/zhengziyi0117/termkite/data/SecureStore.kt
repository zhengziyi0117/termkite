package io.github.zhengziyi0117.termkite.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.provider.OpenableColumns
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class SecureStore(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val prefs: SharedPreferences by lazy {
        runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "termkite_secure_store",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }.getOrElse {
            context.getSharedPreferences("termkite_fallback_store", Context.MODE_PRIVATE)
        }
    }

    fun loadHosts(): List<HostProfile> {
        val raw = prefs.getString(KEY_HOSTS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<HostProfile>>(raw) }.getOrDefault(emptyList())
    }

    fun saveHosts(hosts: List<HostProfile>) {
        prefs.edit().putString(KEY_HOSTS, json.encodeToString(hosts)).apply()
    }

    fun loadKeys(): List<SshKeyEntry> {
        val raw = prefs.getString(KEY_SSH_KEYS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<SshKeyEntry>>(raw) }.getOrDefault(emptyList())
    }

    fun saveKeys(keys: List<SshKeyEntry>) {
        prefs.edit().putString(KEY_SSH_KEYS, json.encodeToString(keys)).apply()
    }

    fun loadPreferences(): AppPreferences {
        val raw = prefs.getString(KEY_PREFS, null) ?: return AppPreferences()
        return runCatching { json.decodeFromString<AppPreferences>(raw) }.getOrDefault(AppPreferences())
    }

    fun savePreferences(preferences: AppPreferences) {
        prefs.edit().putString(KEY_PREFS, json.encodeToString(preferences)).apply()
    }

    fun loadChatDrafts(): Map<String, String> {
        val raw = prefs.getString(KEY_CHAT_DRAFTS, null) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, String>>(raw) }.getOrDefault(emptyMap())
    }

    fun saveChatDrafts(drafts: Map<String, String>) {
        // Keep at most 40 recent non-blank drafts so storage stays lean.
        val trimmed = drafts.filterValues { it.isNotBlank() }.entries.toList().takeLast(40).associate { it.toPair() }
        prefs.edit().putString(KEY_CHAT_DRAFTS, json.encodeToString(trimmed)).apply()
    }

    fun importCustomFont(uri: Uri): Result<Pair<String, String>> = runCatching {
        val displayName = resolveFileName(uri) ?: "custom-terminal-font.ttf"
        val dir = File(context.filesDir, "fonts").apply { mkdirs() }
        val ext = displayName.substringAfterLast('.', "ttf").lowercase()
            .takeIf { it == "ttf" || it == "otf" } ?: "ttf"
        val dest = File(dir, "user_terminal.$ext")
        context.contentResolver.openInputStream(uri)?.use { input ->
            dest.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Cannot read selected font file")
        val loaded = runCatching { android.graphics.Typeface.createFromFile(dest) }.getOrNull()
        if (loaded == null || dest.length() < 1024L) {
            dest.delete()
            error("所选文件不是有效的 .ttf / .otf 字体")
        }
        dest.absolutePath to displayName
    }

    private fun resolveFileName(uri: Uri): String? {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }

    companion object {
        private const val KEY_HOSTS = "hosts_v3"
        private const val KEY_SSH_KEYS = "ssh_keys_v3"
        private const val KEY_PREFS = "prefs_v3"
        private const val KEY_CHAT_DRAFTS = "chat_drafts_v1"
    }
}
