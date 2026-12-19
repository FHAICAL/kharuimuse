package id.kharui.musemulti.presentation.session

/** Jenis media yang bisa diminta halaman lewat WebView. */
enum class MediaKind {
    MICROPHONE,
    CAMERA,
}

/** Keputusan media yang tersimpan untuk satu akun/host. */
enum class StoredMediaDecision {
    ALWAYS,
    BLOCKED,
}

/** Tindakan yang diambil terhadap permintaan media halaman. */
enum class MediaAction {
    /** Izinkan karena keputusan tersimpan adalah [StoredMediaDecision.ALWAYS]. */
    ALLOW_STORED,

    /** Tolak karena keputusan tersimpan adalah [StoredMediaDecision.BLOCKED]. */
    DENY_STORED,

    /** Belum ada keputusan tersimpan; tanya pengguna. */
    PROMPT,

    /** Tolak karena host bukan host Muse. */
    DENY_HOST,
}

/**
 * Kebijakan izin media murni.
 *
 * Hanya host Muse yang boleh memicu prompt atau memakai keputusan tersimpan;
 * host lain selalu ditolak tanpa prompt, apa pun keputusan tersimpannya.
 */
object MediaPermissionPolicy {

    // Nilai konstanta PermissionRequest.RESOURCE_AUDIO_CAPTURE /
    // RESOURCE_VIDEO_CAPTURE dari android.webkit, ditulis sebagai literal
    // agar logika ini tetap murni dan bisa diuji di JVM biasa.
    const val RESOURCE_AUDIO_CAPTURE = "android.webkit.resource.AUDIO_CAPTURE"
    const val RESOURCE_VIDEO_CAPTURE = "android.webkit.resource.VIDEO_CAPTURE"

    /**
     * Putuskan permintaan [kind] dari [host] berdasarkan keputusan
     * tersimpan [stored] (`null` bila belum pernah diputuskan).
     */
    fun decide(host: String?, kind: MediaKind, stored: StoredMediaDecision?): MediaAction {
        if (!AccountEmail.isMuseHost(host)) return MediaAction.DENY_HOST
        return when (stored) {
            StoredMediaDecision.ALWAYS -> MediaAction.ALLOW_STORED
            StoredMediaDecision.BLOCKED -> MediaAction.DENY_STORED
            null -> MediaAction.PROMPT
        }
    }

    /**
     * Petakan daftar resource WebView (`PermissionRequest.resources`) ke
     * jenis media yang dikenal; resource lain (MIDI, protected media, dsb.)
     * diabaikan.
     */
    fun kindsForResources(resources: Array<String>): Set<MediaKind> {
        val kinds = mutableSetOf<MediaKind>()
        for (resource in resources) {
            when (resource.trim()) {
                RESOURCE_AUDIO_CAPTURE -> kinds.add(MediaKind.MICROPHONE)
                RESOURCE_VIDEO_CAPTURE -> kinds.add(MediaKind.CAMERA)
            }
        }
        return kinds
    }
}
