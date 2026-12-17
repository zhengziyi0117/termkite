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

interface KeyValueBacking {
    fun getString(key: String): String?
    fun putStringCommit(key: String, value: String): Boolean
    fun clearAllCommit(): Boolean
    fun hasAnyKey(keys: Collection<String>): Boolean
}

private class SharedPrefsBacking(
    private val prefs: SharedPreferences,
    private val onDeleteFile: (() -> Unit)? = null,
) : KeyValueBacking {
    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun putStringCommit(key: String, value: String): Boolean =
        prefs.edit().putString(key, value).commit()

    override fun clearAllCommit(): Boolean {
        val cleared = prefs.edit().clear().commit()
        if (cleared) {
            runCatching { onDeleteFile?.invoke() }
        }
        return cleared
    }

    override fun hasAnyKey(keys: Collection<String>): Boolean = keys.any { prefs.contains(it) }
}

/**
 * Pure, unit-testable storage coordinator enforcing zero plaintext credential fallback.
 *
 * Security invariants:
 * - Credentials (hosts passwords, inline private keys, SSH keys, passphrases, chat drafts) are ONLY
 *   persisted when [encryptedBacking] is available.
 * - If Android Keystore / EncryptedSharedPreferences is unavailable, credentials stay strictly in
 *   memory for the current process lifetime and are NEVER written to plaintext SharedPreferences.
 * - Legacy fallback data from older versions is migrated to [encryptedBacking], verified via
 *   read-back equality, and only then wiped from [legacyPlaintextBacking].
 */
class SecureStorageCoordinator(
    private val encryptedBacking: KeyValueBacking?,
    private val nonSensitiveBacking: KeyValueBacking?,
    private val legacyPlaintextBacking: KeyValueBacking? = null,
    private val encryptionInitFailureReason: String? = null,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val isEncryptionAvailable: Boolean = encryptedBacking != null

    val encryptionWarning: String? = if (!isEncryptionAvailable) {
        buildString {
            append("设备加密存储（Android Keystore）暂不可用，主机密码、私钥与草稿仅在本次运行有效，绝不以明文落盘。")
            if (!encryptionInitFailureReason.isNullOrBlank()) {
                append("（$encryptionInitFailureReason）")
            }
        }
    } else {
        null
    }

    private var ephemeralHosts: List<HostProfile> = emptyList()
    private var ephemeralKeys: List<SshKeyEntry> = emptyList()
    private var ephemeralDrafts: Map<String, String> = emptyMap()
    private var ephemeralPrefs: AppPreferences = AppPreferences()
    private var ephemeralTrustedHostKeys: Map<String, TrustedHostKey> = emptyMap()

    init {
        migrateLegacyPlaintextIfPossible()
    }

    private fun migrateLegacyPlaintextIfPossible() {
        val encrypted = encryptedBacking ?: return
        val legacy = legacyPlaintextBacking ?: return
        val allKeys = listOf(KEY_HOSTS, KEY_SSH_KEYS, KEY_PREFS, KEY_CHAT_DRAFTS)
        if (!legacy.hasAnyKey(allKeys)) return

        var allVerified = true
        for (key in allKeys) {
            val legacyVal = legacy.getString(key) ?: continue
            val existingEncrypted = encrypted.getString(key)
            if (existingEncrypted == null) {
                val wrote = runCatching { encrypted.putStringCommit(key, legacyVal) }.getOrDefault(false)
                val readBack = runCatching { encrypted.getString(key) }.getOrNull()
                if (!wrote || readBack != legacyVal) {
                    allVerified = false
                    break
                }
            } else {
                // Verify encrypted store already holds readable data before removing legacy copy.
                val readBack = runCatching { encrypted.getString(key) }.getOrNull()
                if (readBack == null) {
                    allVerified = false
                    break
                }
            }
        }
        if (allVerified) {
            runCatching { legacy.clearAllCommit() }
        }
    }

    fun loadHosts(): List<HostProfile> {
        val backing = encryptedBacking ?: return ephemeralHosts
        val raw = runCatching { backing.getString(KEY_HOSTS) }.getOrNull() ?: return emptyList()
        return runCatching { json.decodeFromString<List<HostProfile>>(raw) }.getOrDefault(emptyList())
    }

    fun saveHosts(hosts: List<HostProfile>): Boolean {
        val backing = encryptedBacking
        if (backing == null) {
            ephemeralHosts = hosts
            return false
        }
        return runCatching { backing.putStringCommit(KEY_HOSTS, json.encodeToString(hosts)) }.getOrDefault(false)
    }

    fun loadKeys(): List<SshKeyEntry> {
        val backing = encryptedBacking ?: return ephemeralKeys
        val raw = runCatching { backing.getString(KEY_SSH_KEYS) }.getOrNull() ?: return emptyList()
        return runCatching { json.decodeFromString<List<SshKeyEntry>>(raw) }.getOrDefault(emptyList())
    }

    fun saveKeys(keys: List<SshKeyEntry>): Boolean {
        val backing = encryptedBacking
        if (backing == null) {
            ephemeralKeys = keys
            return false
        }
        return runCatching { backing.putStringCommit(KEY_SSH_KEYS, json.encodeToString(keys)) }.getOrDefault(false)
    }

    fun loadPreferences(): AppPreferences {
        val raw = runCatching {
            encryptedBacking?.getString(KEY_PREFS) ?: nonSensitiveBacking?.getString(KEY_PREFS)
        }.getOrNull() ?: return ephemeralPrefs
        return runCatching { json.decodeFromString<AppPreferences>(raw) }.getOrDefault(AppPreferences())
    }

    fun savePreferences(preferences: AppPreferences): Boolean {
        ephemeralPrefs = preferences
        val encoded = json.encodeToString(preferences)
        val target = encryptedBacking ?: nonSensitiveBacking ?: return false
        return runCatching { target.putStringCommit(KEY_PREFS, encoded) }.getOrDefault(false)
    }

    fun loadChatDrafts(): Map<String, String> {
        val backing = encryptedBacking ?: return ephemeralDrafts
        val raw = runCatching { backing.getString(KEY_CHAT_DRAFTS) }.getOrNull() ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, String>>(raw) }.getOrDefault(emptyMap())
    }

    fun saveChatDrafts(drafts: Map<String, String>): Boolean {
        val trimmed = drafts.filterValues { it.isNotBlank() }.entries.toList().takeLast(40).associate { it.toPair() }
        val backing = encryptedBacking
        if (backing == null) {
            ephemeralDrafts = trimmed
            return false
        }
        return runCatching {
            backing.putStringCommit(KEY_CHAT_DRAFTS, json.encodeToString(trimmed))
        }.getOrDefault(false)
    }

    fun loadTrustedHostKeys(): Map<String, TrustedHostKey> {
        val raw = runCatching {
            encryptedBacking?.getString(KEY_TRUSTED_HOSTS) ?: nonSensitiveBacking?.getString(KEY_TRUSTED_HOSTS)
        }.getOrNull() ?: return ephemeralTrustedHostKeys
        return runCatching { json.decodeFromString<Map<String, TrustedHostKey>>(raw) }
            .getOrDefault(emptyMap())
    }

    fun saveTrustedHostKeys(keys: Map<String, TrustedHostKey>) {
        ephemeralTrustedHostKeys = keys
        val encoded = json.encodeToString(keys)
        val target = encryptedBacking ?: nonSensitiveBacking ?: return
        runCatching { target.putStringCommit(KEY_TRUSTED_HOSTS, encoded) }
    }

    companion object {
        internal const val KEY_HOSTS = "hosts_v3"
        internal const val KEY_SSH_KEYS = "ssh_keys_v3"
        internal const val KEY_PREFS = "prefs_v3"
        internal const val KEY_CHAT_DRAFTS = "chat_drafts_v1"
        internal const val KEY_TRUSTED_HOSTS = "trusted_host_keys_v1"
    }
}

class SecureStore(private val context: Context) {
    private val coordinator: SecureStorageCoordinator by lazy {
        var initError: String? = null
        val encrypted: KeyValueBacking? = runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            val encPrefs = EncryptedSharedPreferences.create(
                context,
                ENCRYPTED_PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
            SharedPrefsBacking(encPrefs)
        }.onFailure { err ->
            initError = err.javaClass.simpleName
        }.getOrNull()

        val nonSensitive: KeyValueBacking = SharedPrefsBacking(
            context.getSharedPreferences(NON_SENSITIVE_PREFS_NAME, Context.MODE_PRIVATE),
        )

        val legacyFileExists = File(context.applicationInfo.dataDir, "shared_prefs/$LEGACY_FALLBACK_PREFS_NAME.xml").exists()
        val legacy: KeyValueBacking? = if (legacyFileExists) {
            SharedPrefsBacking(
                context.getSharedPreferences(LEGACY_FALLBACK_PREFS_NAME, Context.MODE_PRIVATE),
                onDeleteFile = { context.deleteSharedPreferences(LEGACY_FALLBACK_PREFS_NAME) },
            )
        } else {
            null
        }

        SecureStorageCoordinator(
            encryptedBacking = encrypted,
            nonSensitiveBacking = nonSensitive,
            legacyPlaintextBacking = legacy,
            encryptionInitFailureReason = initError,
        )
    }

    val isEncryptionAvailable: Boolean
        get() = coordinator.isEncryptionAvailable

    val encryptionWarning: String?
        get() = coordinator.encryptionWarning

    fun loadHosts(): List<HostProfile> = coordinator.loadHosts()

    fun saveHosts(hosts: List<HostProfile>): Boolean = coordinator.saveHosts(hosts)

    fun loadKeys(): List<SshKeyEntry> = coordinator.loadKeys()

    fun saveKeys(keys: List<SshKeyEntry>): Boolean = coordinator.saveKeys(keys)

    fun loadPreferences(): AppPreferences = coordinator.loadPreferences()

    fun savePreferences(preferences: AppPreferences) = coordinator.savePreferences(preferences)

    fun loadChatDrafts(): Map<String, String> = coordinator.loadChatDrafts()

    fun saveChatDrafts(drafts: Map<String, String>): Boolean = coordinator.saveChatDrafts(drafts)

    fun loadTrustedHostKeys(): Map<String, TrustedHostKey> = coordinator.loadTrustedHostKeys()

    fun saveTrustedHostKeys(keys: Map<String, TrustedHostKey>) = coordinator.saveTrustedHostKeys(keys)

    private val fontDirectory get() = File(context.filesDir, "fonts")

    fun importCustomFont(uri: Uri): Result<Pair<String, String>> = runCatching {
        val name = runCatching { resolveFileName(uri) }.getOrNull()
        val file = context.contentResolver.openInputStream(uri)?.use { input ->
            TerminalFontFiles.install(fontDirectory, input) { staged ->
                // Builder has no fallback, unlike createFromFile, which may return DEFAULT.
                runCatching { android.graphics.Typeface.Builder(staged).build() != null }.getOrDefault(false)
            }
        } ?: throw java.io.IOException("Font stream unavailable")
        val fallback = "custom-font.${file.extension}"
        file.absolutePath to TerminalFontFiles.displayName(name, fallback)
    }

    fun pruneOldFontFiles(previousPath: String?, currentPath: String) {
        TerminalFontFiles.prune(fontDirectory, setOf(previousPath, currentPath, loadPreferences().customFontPath))
    }

    private fun resolveFileName(uri: Uri): String? {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }

    companion object {
        private const val ENCRYPTED_PREFS_NAME = "termkite_secure_store"
        private const val NON_SENSITIVE_PREFS_NAME = "termkite_ui_prefs"
        private const val LEGACY_FALLBACK_PREFS_NAME = "termkite_fallback_store"
    }
}
