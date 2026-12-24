package id.kharui.musemulti.data.ops

import id.kharui.musemulti.data.local.AccountsRegistryDataSource
import id.kharui.musemulti.data.local.EmailStore
import id.kharui.musemulti.data.local.SettingsDataSource
import id.kharui.musemulti.data.local.VpnProfileStore
import id.kharui.musemulti.domain.model.Account
import id.kharui.musemulti.domain.model.IsolationMode
import id.kharui.musemulti.domain.model.IsolationSettings
import id.kharui.musemulti.domain.model.SlotConstraints
import id.kharui.musemulti.domain.model.VpnProfileMeta
import id.kharui.musemulti.domain.model.VpnProfileSource
import id.kharui.musemulti.presentation.session.AccountEmail
import id.kharui.musemulti.presentation.session.AccountSessionStatus
import org.json.JSONArray
import org.json.JSONObject

/**
 * Backup metadata terenkripsi passphrase. Tidak berisi cookie sesi dan tidak
 * berisi isi .conf/private key. Email hanya ada di dalam payload terenkripsi.
 */
class BackupManager(
    private val registry: AccountsRegistryDataSource,
    private val settings: SettingsDataSource,
    private val profiles: VpnProfileStore,
    private val emails: EmailStore,
) {
    fun exportEncrypted(passphrase: CharArray): String {
        val accounts = registry.load()
        val currentSettings = settings.load()
        val plain = JSONObject()
            .put("format", "kharuimuse-metadata-v1")
            .put("exportedAt", System.currentTimeMillis())
            .put("accounts", JSONArray(AccountsRegistryDataSource.registryToJson(accounts)))
            .put(
                "settings",
                JSONObject()
                    .put("timeZoneMode", currentSettings.isolation.timeZoneMode.name)
                    .put("customTimeZone", currentSettings.isolation.customTimeZone)
                    .put("languageMode", currentSettings.isolation.languageMode.name)
                    .put("customLanguage", currentSettings.isolation.customLanguage)
                    .put("vpnNotifications", currentSettings.vpnNotifications)
                    .put("updateAutoCheck", currentSettings.updateAutoCheck)
                    .put("updateNotifications", currentSettings.updateNotifications)
                    .put("emailAutofillSlots", JSONArray(currentSettings.emailAutofillSlots.sorted())),
            )
            .put(
                "profiles",
                JSONArray().apply {
                    profiles.list().forEach { profile ->
                        put(
                            JSONObject()
                                .put("id", profile.id)
                                .put("name", profile.name)
                                .put("country", profile.country)
                                .put("timeZone", profile.timeZone)
                                .put("language", profile.language)
                                .put("endpoint", profile.endpoint)
                                .put("createdAt", profile.createdAt)
                                .put("lastUsedAt", profile.lastUsedAt)
                                // Metadata sumber Drive saja; isi .conf tetap
                                // tidak pernah ikut backup.
                                .put("source", profile.source.name)
                                .put("driveFileId", profile.driveFileId ?: "")
                                .put("driveModifiedTime", profile.driveModifiedTime ?: "")
                                .put("driveMd5Checksum", profile.driveMd5Checksum ?: "")
                                .put("driveBindingId", profile.driveBindingId ?: ""),
                        )
                    }
                },
            )
            .put(
                "emails",
                JSONObject().apply {
                    accounts.forEach { account ->
                        emails.get(account.slot)?.let { put(account.slot.toString(), it) }
                    }
                },
            )
        return BackupCrypto.encrypt(plain.toString(), passphrase)
    }

    /** Restore mengganti metadata akun/pengaturan/email; sesi WebView tidak disentuh. */
    fun restoreEncrypted(payload: String, passphrase: CharArray): String {
        val plain = JSONObject(BackupCrypto.decrypt(payload, passphrase))
        require(plain.optString("format") == "kharuimuse-metadata-v1") {
            "Format backup tidak dikenal"
        }
        val accountArray = plain.optJSONArray("accounts") ?: JSONArray()
        val accounts = AccountsRegistryDataSource.parseRegistryJson(accountArray.toString())
        require(accounts.size <= SlotConstraints.MAX_ACCOUNTS) { "Backup berisi terlalu banyak akun" }
        registry.save(accounts)

        val settingsObj = plain.optJSONObject("settings") ?: JSONObject()
        val emailSlots = mutableSetOf<Int>()
        val emailSlotArray = settingsObj.optJSONArray("emailAutofillSlots") ?: JSONArray()
        for (i in 0 until emailSlotArray.length()) {
            val slot = emailSlotArray.optInt(i)
            if (SlotConstraints.isValid(slot)) emailSlots += slot
        }
        settings.update { current ->
            current.copy(
                isolation = IsolationSettings(
                    timeZoneMode = parseMode(settingsObj.optString("timeZoneMode")),
                    customTimeZone = settingsObj.optString("customTimeZone", "Asia/Singapore"),
                    languageMode = parseMode(settingsObj.optString("languageMode")),
                    customLanguage = settingsObj.optString("customLanguage", "en-SG"),
                ),
                vpnNotifications = settingsObj.optBoolean("vpnNotifications", false),
                updateAutoCheck = settingsObj.optBoolean("updateAutoCheck", false),
                updateNotifications = settingsObj.optBoolean("updateNotifications", false),
                emailAutofillSlots = emailSlots,
            )
        }

        val emailObj = plain.optJSONObject("emails") ?: JSONObject()
        accounts.forEach { account ->
            val email = AccountEmail.normalize(emailObj.optString(account.slot.toString()))
            if (email == null) emails.delete(account.slot) else emails.set(account.slot, email)
        }

        var restoredProfiles = 0
        var skippedProfiles = 0
        val profileArray = plain.optJSONArray("profiles") ?: JSONArray()
        for (i in 0 until profileArray.length()) {
            val obj = profileArray.getJSONObject(i)
            val parsed = VpnProfileMeta(
                id = obj.optString("id"),
                name = obj.optString("name", "Profil VPN"),
                country = obj.optString("country"),
                timeZone = obj.optString("timeZone", "Asia/Singapore"),
                language = obj.optString("language", "en-SG"),
                endpoint = obj.optString("endpoint"),
                createdAt = obj.optLong("createdAt", 0L),
                lastUsedAt = obj.optLong("lastUsedAt", 0L),
                source = runCatching {
                    VpnProfileSource.valueOf(obj.optString("source"))
                }.getOrDefault(VpnProfileSource.MANUAL),
                driveFileId = obj.optString("driveFileId").ifBlank { null },
                driveModifiedTime = obj.optString("driveModifiedTime").ifBlank { null },
                driveMd5Checksum = obj.optString("driveMd5Checksum").ifBlank { null },
                driveBindingId = obj.optString("driveBindingId").ifBlank { null },
            )
            // Backup lama tidak mengenal field Drive: jangan hapus penanda
            // Drive profil lokal yang sudah ada saat restore.
            val existing = profiles.list().firstOrNull { it.id == parsed.id }
            val meta = if (existing != null && parsed.driveFileId == null &&
                existing.source == VpnProfileSource.DRIVE
            ) {
                parsed.copy(
                    source = existing.source,
                    driveFileId = existing.driveFileId,
                    driveModifiedTime = existing.driveModifiedTime,
                    driveMd5Checksum = existing.driveMd5Checksum,
                    driveBindingId = existing.driveBindingId,
                )
            } else {
                parsed
            }
            if (meta.id.isNotBlank() && profiles.hasConf(meta.id)) {
                profiles.updateMeta(meta)
                restoredProfiles++
            } else {
                skippedProfiles++
            }
        }
        return "Backup dipulihkan: ${accounts.size} akun, $restoredProfiles metadata profil. " +
            "$skippedProfiles profil dilewati karena isi .conf memang tidak ikut backup; impor ulang bila perlu."
    }

    private fun parseMode(raw: String): IsolationMode =
        runCatching { IsolationMode.valueOf(raw) }.getOrDefault(IsolationMode.AUTO)
}
