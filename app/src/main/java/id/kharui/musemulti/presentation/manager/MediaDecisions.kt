package id.kharui.musemulti.presentation.manager

import id.kharui.musemulti.presentation.session.MediaKind
import id.kharui.musemulti.presentation.session.StoredMediaDecision

/**
 * Satu keputusan izin mikrofon/kamera yang tersimpan untuk sebuah akun.
 * Kunci penyimpanannya berbentuk `slot|host|KIND` (lihat SettingsDataSource);
 * file ini hanya mem-parsingnya untuk ditampilkan/dikelola di UI dan tidak
 * mengubah kebijakan izin apa pun.
 */
data class MediaDecisionEntry(
    val slot: Int,
    val host: String,
    val kind: MediaKind,
    val decision: StoredMediaDecision,
)

/** Semua keputusan tersimpan milik [slot], terurut host lalu jenis media. */
fun mediaDecisionsForSlot(
    decisions: Map<String, StoredMediaDecision>,
    slot: Int,
): List<MediaDecisionEntry> = decisions.entries
    .mapNotNull { (key, decision) ->
        val parts = key.split("|")
        if (parts.size != 3) return@mapNotNull null
        val entrySlot = parts[0].toIntOrNull() ?: return@mapNotNull null
        if (entrySlot != slot) return@mapNotNull null
        val host = parts[1].trim()
        if (host.isEmpty()) return@mapNotNull null
        val kind = runCatching { MediaKind.valueOf(parts[2]) }.getOrNull()
            ?: return@mapNotNull null
        MediaDecisionEntry(slot = entrySlot, host = host, kind = kind, decision = decision)
    }
    .sortedWith(compareBy({ it.host }, { it.kind.name }))
