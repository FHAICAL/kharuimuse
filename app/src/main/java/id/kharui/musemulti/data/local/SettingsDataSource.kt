package id.kharui.musemulti.data.local

import android.content.Context
import id.kharui.musemulti.domain.model.IsolationMode
import id.kharui.musemulti.domain.model.IsolationSettings
import id.kharui.musemulti.presentation.session.MediaKind
import id.kharui.musemulti.presentation.session.StoredMediaDecision
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class AppSettings(
    val isolation: IsolationSettings = IsolationSettings(),
    val selectedProfileId: String? = null,
    val vpnDesiredOn: Boolean = false,
    val vpnNotifications: Boolean = false,
    val updateAutoCheck: Boolean = true,
    val updateNotifications: Boolean = true,
    val skippedUpdateVersionCode: Int = 0,
    val lastKnownUpdateVersionCode: Int = 0,
    val lastKnownUpdateVersionName: String? = null,
    val lastUpdateCheckAt: Long = 0L,
    val lastUpdateStatus: String? = null,
    /** Penanda migrasi default update otomatis v2.3.2. */
    val updateDefaultsVersion: Int = 1,
    val mediaDecisions: Map<String, StoredMediaDecision> = emptyMap(),
    val emailAutofillSlots: Set<Int> = emptySet(),
    /** Sinkronisasi profil VPN dari folder Google Drive privat pengguna. */
    val driveSyncEnabled: Boolean = false,
    /** Email akun Google yang terakhir berhasil terhubung (bukan token). */
    val driveAccountEmail: String? = null,
    val driveLastSyncAt: Long = 0L,
    /** Ringkasan hasil sinkronisasi terakhir, siap tampil. */
    val driveLastSyncSummary: String? = null,
    /** Token tidak tersedia di background; pengguna perlu menghubungkan ulang. */
    val driveNeedsReconnect: Boolean = false,
    /** Folder "KharuiMuse VPN" terpilih di akun terhubung. */
    val driveFolderId: String? = null,
    /** Binding aktif "email|folderId" untuk profil hasil sinkronisasi. */
    val driveBindingId: String? = null,
)

/** Pengaturan non-rahasia dalam JSON atomik; aman dibaca proses manager dan slot. */
class SettingsDataSource(context: Context) {
    private val file = File(context.applicationContext.filesDir, "settings.json")

    @Synchronized
    fun load(): AppSettings {
        val text = AtomicFiles.readText(file) ?: return AppSettings()
        return runCatching { parse(JSONObject(text)) }.getOrDefault(AppSettings())
    }

    @Synchronized
    fun update(transform: (AppSettings) -> AppSettings): AppSettings {
        val updated = transform(load())
        AtomicFiles.writeText(file, toJson(updated).toString())
        return updated
    }

    fun mediaDecision(slot: Int, host: String, kind: MediaKind): StoredMediaDecision? =
        load().mediaDecisions[mediaKey(slot, host, kind)]

    fun setMediaDecision(slot: Int, host: String, kind: MediaKind, decision: StoredMediaDecision?) {
        update { settings ->
            val map = settings.mediaDecisions.toMutableMap()
            val key = mediaKey(slot, host, kind)
            if (decision == null) map.remove(key) else map[key] = decision
            settings.copy(mediaDecisions = map)
        }
    }

    fun clearMediaDecisions(slot: Int) {
        update { settings ->
            settings.copy(mediaDecisions = settings.mediaDecisions.filterKeys { !it.startsWith("$slot|") })
        }
    }

    private fun mediaKey(slot: Int, host: String, kind: MediaKind): String =
        "$slot|${host.lowercase()}|${kind.name}"

    private fun parse(obj: JSONObject): AppSettings {
        val isolationObj = obj.optJSONObject("isolation") ?: JSONObject()
        val media = mutableMapOf<String, StoredMediaDecision>()
        val mediaObj = obj.optJSONObject("mediaDecisions") ?: JSONObject()
        mediaObj.keys().forEach { key ->
            runCatching { StoredMediaDecision.valueOf(mediaObj.optString(key)) }
                .getOrNull()?.let { media[key] = it }
        }
        val emailSlots = mutableSetOf<Int>()
        val emailArray = obj.optJSONArray("emailAutofillSlots") ?: JSONArray()
        for (i in 0 until emailArray.length()) emailSlots += emailArray.optInt(i)
        return AppSettings(
            isolation = IsolationSettings(
                timeZoneMode = parseMode(isolationObj.optString("timeZoneMode")),
                customTimeZone = isolationObj.optString("customTimeZone", "Asia/Singapore"),
                languageMode = parseMode(isolationObj.optString("languageMode")),
                customLanguage = isolationObj.optString("customLanguage", "en-SG"),
            ),
            selectedProfileId = obj.optString("selectedProfileId").ifBlank { null },
            vpnDesiredOn = obj.optBoolean("vpnDesiredOn", false),
            vpnNotifications = obj.optBoolean("vpnNotifications", false),
            // Migrasi satu kali: default lama mati karena kanal GitHub belum
            // aman. Mulai v2.3.2 cek+notifikasi aktif; pilihan sesudahnya
            // dihormati karena updateDefaultsVersion ikut tersimpan.
            updateAutoCheck = if (obj.optInt("updateDefaultsVersion", 0) < 1) {
                true
            } else {
                obj.optBoolean("updateAutoCheck", true)
            },
            updateNotifications = if (obj.optInt("updateDefaultsVersion", 0) < 1) {
                true
            } else {
                obj.optBoolean("updateNotifications", true)
            },
            skippedUpdateVersionCode = obj.optInt("skippedUpdateVersionCode", 0),
            lastKnownUpdateVersionCode = obj.optInt("lastKnownUpdateVersionCode", 0),
            lastKnownUpdateVersionName = obj.optString("lastKnownUpdateVersionName").ifBlank { null },
            lastUpdateCheckAt = obj.optLong("lastUpdateCheckAt", 0L),
            lastUpdateStatus = obj.optString("lastUpdateStatus").ifBlank { null },
            updateDefaultsVersion = maxOf(1, obj.optInt("updateDefaultsVersion", 0)),
            mediaDecisions = media,
            emailAutofillSlots = emailSlots,
            driveSyncEnabled = obj.optBoolean("driveSyncEnabled", false),
            driveAccountEmail = obj.optString("driveAccountEmail").ifBlank { null },
            driveLastSyncAt = obj.optLong("driveLastSyncAt", 0L),
            driveLastSyncSummary = obj.optString("driveLastSyncSummary").ifBlank { null },
            driveNeedsReconnect = obj.optBoolean("driveNeedsReconnect", false),
            driveFolderId = obj.optString("driveFolderId").ifBlank { null },
            driveBindingId = obj.optString("driveBindingId").ifBlank { null },
        )
    }

    private fun parseMode(raw: String): IsolationMode =
        runCatching { IsolationMode.valueOf(raw) }.getOrDefault(IsolationMode.AUTO)

    private fun toJson(settings: AppSettings): JSONObject = JSONObject()
        .put(
            "isolation",
            JSONObject()
                .put("timeZoneMode", settings.isolation.timeZoneMode.name)
                .put("customTimeZone", settings.isolation.customTimeZone)
                .put("languageMode", settings.isolation.languageMode.name)
                .put("customLanguage", settings.isolation.customLanguage),
        )
        .put("selectedProfileId", settings.selectedProfileId ?: "")
        .put("vpnDesiredOn", settings.vpnDesiredOn)
        .put("vpnNotifications", settings.vpnNotifications)
        .put("updateAutoCheck", settings.updateAutoCheck)
        .put("updateNotifications", settings.updateNotifications)
        .put("skippedUpdateVersionCode", settings.skippedUpdateVersionCode)
        .put("lastKnownUpdateVersionCode", settings.lastKnownUpdateVersionCode)
        .put("lastKnownUpdateVersionName", settings.lastKnownUpdateVersionName ?: "")
        .put("lastUpdateCheckAt", settings.lastUpdateCheckAt)
        .put("lastUpdateStatus", settings.lastUpdateStatus ?: "")
        .put("updateDefaultsVersion", settings.updateDefaultsVersion)
        .put(
            "mediaDecisions",
            JSONObject().apply {
                settings.mediaDecisions.forEach { (key, value) -> put(key, value.name) }
            },
        )
        .put("emailAutofillSlots", JSONArray(settings.emailAutofillSlots.sorted()))
        .put("driveSyncEnabled", settings.driveSyncEnabled)
        .put("driveAccountEmail", settings.driveAccountEmail ?: "")
        .put("driveLastSyncAt", settings.driveLastSyncAt)
        .put("driveLastSyncSummary", settings.driveLastSyncSummary ?: "")
        .put("driveNeedsReconnect", settings.driveNeedsReconnect)
        .put("driveFolderId", settings.driveFolderId ?: "")
        .put("driveBindingId", settings.driveBindingId ?: "")
}
