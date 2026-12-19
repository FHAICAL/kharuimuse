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
    val updateAutoCheck: Boolean = false,
    val updateNotifications: Boolean = false,
    val skippedUpdateDigest: String? = null,
    val lastKnownUpdateDigest: String? = null,
    val lastUpdateCheckAt: Long = 0L,
    val mediaDecisions: Map<String, StoredMediaDecision> = emptyMap(),
    val emailAutofillSlots: Set<Int> = emptySet(),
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
            updateAutoCheck = obj.optBoolean("updateAutoCheck", false),
            updateNotifications = obj.optBoolean("updateNotifications", false),
            skippedUpdateDigest = obj.optString("skippedUpdateDigest").ifBlank { null },
            lastKnownUpdateDigest = obj.optString("lastKnownUpdateDigest").ifBlank { null },
            lastUpdateCheckAt = obj.optLong("lastUpdateCheckAt", 0L),
            mediaDecisions = media,
            emailAutofillSlots = emailSlots,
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
        .put("skippedUpdateDigest", settings.skippedUpdateDigest ?: "")
        .put("lastKnownUpdateDigest", settings.lastKnownUpdateDigest ?: "")
        .put("lastUpdateCheckAt", settings.lastUpdateCheckAt)
        .put(
            "mediaDecisions",
            JSONObject().apply {
                settings.mediaDecisions.forEach { (key, value) -> put(key, value.name) }
            },
        )
        .put("emailAutofillSlots", JSONArray(settings.emailAutofillSlots.sorted()))
}
