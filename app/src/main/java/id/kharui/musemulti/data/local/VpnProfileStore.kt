package id.kharui.musemulti.data.local

import android.content.Context
import id.kharui.musemulti.domain.model.VpnProfileMeta
import id.kharui.musemulti.domain.model.VpnProfileSource
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Metadata profil VPN terpisah dari isi .conf yang terenkripsi di vault. */
class VpnProfileStore(context: Context) {
    private val filesDir = context.applicationContext.filesDir
    private val metaFile = File(filesDir, "vpn_profiles.json")
    private val profileDir = File(filesDir, "vpn_profiles").apply { mkdirs() }

    @Synchronized
    fun list(): List<VpnProfileMeta> {
        val text = AtomicFiles.readText(metaFile) ?: return emptyList()
        return runCatching {
            val array = JSONArray(text)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        VpnProfileMeta(
                            id = obj.getString("id"),
                            name = obj.optString("name", "Profil VPN"),
                            country = obj.optString("country", ""),
                            timeZone = obj.optString("timeZone", "Asia/Singapore"),
                            language = obj.optString("language", "en-SG"),
                            endpoint = obj.optString("endpoint", ""),
                            createdAt = obj.optLong("createdAt", 0L),
                            lastUsedAt = obj.optLong("lastUsedAt", 0L),
                            // Metadata lama (sebelum sinkronisasi Drive) tidak
                            // punya field ini: perlakukan sebagai profil manual.
                            source = runCatching {
                                VpnProfileSource.valueOf(obj.optString("source"))
                            }.getOrDefault(VpnProfileSource.MANUAL),
                            driveFileId = obj.optString("driveFileId").ifBlank { null },
                            driveModifiedTime = obj.optString("driveModifiedTime")
                                .ifBlank { null },
                            driveMd5Checksum = obj.optString("driveMd5Checksum")
                                .ifBlank { null },
                            driveBindingId = obj.optString("driveBindingId")
                                .ifBlank { null },
                        ),
                    )
                }
            }.sortedByDescending { it.lastUsedAt }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun add(meta: VpnProfileMeta, confText: String) {
        AtomicFiles.writeText(confFile(meta.id), SecretVault.encrypt(confText))
        save(list().filterNot { it.id == meta.id } + meta)
    }

    @Synchronized
    fun updateMeta(meta: VpnProfileMeta) {
        save(list().map { if (it.id == meta.id) meta else it })
    }

    @Synchronized
    fun delete(id: String) {
        confFile(id).delete()
        save(list().filterNot { it.id == id })
    }

    fun hasConf(id: String): Boolean = confFile(id).exists()

    fun readConf(id: String): String {
        val payload = AtomicFiles.readText(confFile(id))
            ?: throw IllegalStateException("Profil VPN tidak ditemukan. Impor ulang file .conf.")
        return SecretVault.decrypt(payload)
    }

    private fun confFile(id: String): File {
        val safe = id.replace(Regex("[^A-Za-z0-9-]"), "")
        require(safe.isNotEmpty()) { "ID profil tidak valid" }
        return File(profileDir, "$safe.enc")
    }

    private fun save(profiles: List<VpnProfileMeta>) {
        val array = JSONArray()
        profiles.forEach { profile ->
            array.put(
                JSONObject()
                    .put("id", profile.id)
                    .put("name", profile.name)
                    .put("country", profile.country)
                    .put("timeZone", profile.timeZone)
                    .put("language", profile.language)
                    .put("endpoint", profile.endpoint)
                    .put("createdAt", profile.createdAt)
                    .put("lastUsedAt", profile.lastUsedAt),
            )
        }
        AtomicFiles.writeText(metaFile, array.toString())
    }
}
