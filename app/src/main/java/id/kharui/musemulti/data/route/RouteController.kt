package id.kharui.musemulti.data.route

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.wireguard.android.backend.Tunnel
import id.kharui.musemulti.data.local.EventLogStore
import id.kharui.musemulti.data.local.RouteStateStore
import id.kharui.musemulti.data.local.SettingsDataSource
import id.kharui.musemulti.data.local.VpnProfileStore
import id.kharui.musemulti.data.ops.AppNotifications
import id.kharui.musemulti.domain.model.RouteEvent
import id.kharui.musemulti.domain.model.RouteState
import id.kharui.musemulti.domain.model.RouteStateMachine
import id.kharui.musemulti.domain.model.RouteStatus
import id.kharui.musemulti.domain.model.VpnProfileMeta
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors

/**
 * Pemilik rute global di proses manager. State ditulis ke RouteStateStore dan
 * disiarkan ke proses slot. Status CONNECTED hanya setelah IP terbukti berubah.
 */
class RouteController(
    context: Context,
    private val settings: SettingsDataSource,
    private val profiles: VpnProfileStore,
    private val stateStore: RouteStateStore,
    private val events: EventLogStore,
) {
    private val appContext = context.applicationContext
    private val tunnel = TunnelManager(appContext)
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(stateStore.load())
    val state: StateFlow<RouteState> = _state.asStateFlow()

    @Volatile private var intentionalStop = false
    @Volatile private var pendingProfile: VpnProfileMeta? = null

    /**
     * Rollback config aktif yang sedang dicoba (mis. profil Drive berubah):
     * config sebelumnya disimpan di memori saja agar bisa dipulihkan dan
     * disambungkan ulang bila config baru gagal terbukti mengubah IP.
     */
    private data class RollbackState(
        val previousMeta: VpnProfileMeta,
        val previousConf: String,
        val onResult: (Boolean) -> Unit,
        /** True saat percobaan ini sendiri adalah reconnect config lama. */
        val isRollbackAttempt: Boolean = false,
    )

    @Volatile private var pendingRollback: RollbackState? = null
    @Volatile private var monitorGeneration: Long = -1L
    @Volatile private var lastDirectIp: String? = null
    private val ipRiskCache = IpRiskCache()

    init {
        tunnel.onTunnelStateChanged = { tunnelState ->
            if (tunnelState == Tunnel.State.DOWN && !intentionalStop &&
                (_state.value.status == RouteStatus.CONNECTED ||
                    _state.value.status == RouteStatus.CONNECTING)
            ) {
                handler.post {
                    fail("Tunnel VPN putus. Trafik diblokir supaya IP asli tidak bocor. Coba lagi atau matikan VPN.")
                }
            }
        }
    }

    fun initialize() {
        val currentSettings = settings.load()
        val selected = profiles.list().firstOrNull { it.id == currentSettings.selectedProfileId }
        if (currentSettings.vpnDesiredOn && selected != null) {
            // Blokir sejak awal; consent/connect dilanjutkan UI manager.
            dispatch(RouteEvent.ConnectStart(selected.id, selected.name, lastDirectIp))
            pendingProfile = selected
        } else if (currentSettings.vpnDesiredOn && selected == null) {
            dispatch(
                RouteEvent.ConnectStart(null, null, null),
            )
            fail("Profil VPN terpilih tidak ditemukan. Trafik diblokir. Pilih profil atau matikan VPN.")
        } else {
            val loaded = stateStore.load()
            _state.value = if (loaded.desiredOn) {
                RouteState(updatedAt = System.currentTimeMillis())
            } else loaded
            stateStore.save(_state.value)
            refreshDirectIp()
        }
    }

    /** @return intent consent yang harus diluncurkan UI, atau null bila connect langsung jalan. */
    fun beginConnect(profile: VpnProfileMeta): Intent? {
        settings.update { it.copy(selectedProfileId = profile.id, vpnDesiredOn = true) }
        pendingProfile = profile
        dispatch(RouteEvent.ConnectStart(profile.id, profile.name, lastDirectIp))
        events.append("vpn_connect_start")
        val consent = tunnel.prepareIntent()
        if (consent != null) return consent
        connect(profile)
        return null
    }

    /** Lanjutkan connect tertunda setelah restart, termasuk meminta consent bila perlu. */
    fun resumePending(): Intent? {
        val profile = pendingProfile ?: return null
        if (_state.value.status != RouteStatus.CONNECTING) return null
        val consent = tunnel.prepareIntent()
        if (consent != null) return consent
        connect(profile)
        return null
    }

    fun onConsentResult(granted: Boolean) {
        val profile = pendingProfile
        if (_state.value.status == RouteStatus.DIRECT && !settings.load().vpnDesiredOn) {
            // Pengguna sudah mematikan VPN saat consent tertunda: jangan
            // hidupkan lagi fail-closed; cukup pulihkan config lama bila ada.
            pendingRollback?.let { rollback ->
                pendingRollback = null
                runCatching { profiles.add(rollback.previousMeta, rollback.previousConf) }
                rollback.onResult(false)
            }
            return
        }
        if (!granted || profile == null) {
            pendingRollback?.let { rollback ->
                pendingRollback = null
                runCatching { profiles.add(rollback.previousMeta, rollback.previousConf) }
                rollback.onResult(false)
            }
            fail("Izin VPN ditolak. Trafik tetap diblokir. Coba lagi atau matikan VPN.")
            return
        }
        connect(profile)
    }

    /**
     * Terapkan config baru untuk profil aktif (sudah ditulis ke store oleh
     * pemanggil) lalu sambungkan ulang dan buktikan IP berubah. Bila config
     * baru gagal, [previousConf]/[previousMeta] dipulihkan ke store dan
     * disambungkan ulang; trafik tetap fail-closed selama proses ini.
     * [onResult] true hanya bila config BARU terbukti terhubung.
     *
     * @return intent consent VPN yang harus diluncurkan UI, atau null.
     */
    fun applyUpdatedActiveProfile(
        profile: VpnProfileMeta,
        previousConf: String,
        previousMeta: VpnProfileMeta,
        onResult: (Boolean) -> Unit,
    ): Intent? {
        settings.update { it.copy(selectedProfileId = profile.id, vpnDesiredOn = true) }
        pendingProfile = profile
        pendingRollback = RollbackState(previousMeta, previousConf, onResult)
        dispatch(RouteEvent.ConnectStart(profile.id, profile.name, lastDirectIp))
        events.append("vpn_connect_start")
        val consent = tunnel.prepareIntent()
        if (consent != null) return consent
        connect(profile)
        return null
    }

    fun retry(): Intent? {
        val selectedId = settings.load().selectedProfileId
        val profile = profiles.list().firstOrNull { it.id == selectedId }
            ?: profiles.list().firstOrNull()
            ?: run {
                fail("Belum ada profil VPN. Impor file .conf atau matikan VPN.")
                return null
            }
        return beginConnect(profile)
    }

    fun disconnect() {
        settings.update { it.copy(vpnDesiredOn = false) }
        pendingProfile = null
        pendingRollback?.let { rollback ->
            pendingRollback = null
            runCatching { profiles.add(rollback.previousMeta, rollback.previousConf) }
            rollback.onResult(false)
        }
        monitorGeneration = -1L
        val generation = _state.value.generation + 1
        dispatch(RouteEvent.GoDirect(lastDirectIp))
        events.append("vpn_direct")
        executor.execute {
            intentionalStop = true
            tunnel.stop()
            intentionalStop = false
            val ip = IpProbe.fetchPublicIp()
            if (ip != null) lastDirectIp = ip
            handler.post {
                if (RouteStateMachine.isCurrent(_state.value, generation)) {
                    dispatch(RouteEvent.IpRefresh(ip))
                }
            }
        }
    }

    fun onProfileDeleted(profileId: String) {
        val currentSettings = settings.load()
        val wasSelected = currentSettings.selectedProfileId == profileId
        val wasActive = _state.value.profileId == profileId || pendingProfile?.id == profileId
        if (!wasSelected && !wasActive) return
        if (wasSelected) {
            settings.update { it.copy(selectedProfileId = null) }
        }
        if (currentSettings.vpnDesiredOn || _state.value.desiredOn) {
            // Profil aktif dihapus manual/Drive: hentikan tunnel dan tetap
            // fail-closed. Jangan diam-diam beralih ke IP langsung.
            pendingProfile = null
            pendingRollback = null
            monitorGeneration = -1L
            dispatch(RouteEvent.ConnectStart(null, null, lastDirectIp))
            executor.execute {
                intentionalStop = true
                tunnel.stop()
                intentionalStop = false
            }
            fail("Profil VPN aktif dihapus. Trafik diblokir. Pilih profil lain atau matikan VPN.")
        }
    }

    fun leakTest(callback: (String) -> Unit) {
        executor.execute {
            val ip = IpProbe.fetchPublicIp()
            val state = _state.value
            val verdict = when {
                state.status == RouteStatus.CONNECTED && ip != null &&
                    state.ipBefore != null && ip == state.ipBefore ->
                    "Peringatan: IP sama dengan IP asli padahal VPN terhubung."
                state.status == RouteStatus.CONNECTED && ip != null ->
                    "IP keluar melalui VPN dan berbeda dari IP asli."
                state.blocked -> "Trafik akun diblokir (fail-closed) sampai VPN terbukti terhubung."
                else -> "VPN mati: website melihat IP asli HP."
            }
            val text = buildString {
                appendLine("Status: ${statusLabel(state.status)}")
                appendLine("Profil: ${state.profileName ?: "-"}")
                appendLine("IP asli tercatat: ${state.ipBefore ?: lastDirectIp ?: "tidak terdeteksi"}")
                appendLine("IP publik terlihat: ${ip ?: "tidak terdeteksi"}")
                appendLine("Geolocation: diblokir")
                appendLine("WebRTC: diblokir")
                append(verdict)
            }
            handler.post { callback(text) }
        }
    }

    /**
     * Tes IP Risk untuk IP publik yang benar-benar dipakai aplikasi saat ini.
     *
     * Saat VPN diinginkan tetapi belum terbukti terhubung, fungsi ini tidak
     * melakukan request apa pun. Ini menjaga fail-closed dan mencegah skor IP
     * langsung ditampilkan seolah-olah skor IP VPN.
     */
    fun ipRiskTest(
        forceRefresh: Boolean = false,
        callback: (IpRiskTestResult) -> Unit,
    ) {
        executor.execute {
            val startState = _state.value
            if (startState.blocked) {
                handler.post {
                    callback(
                        IpRiskTestResult.Failure(
                            "Tes IP Risk ditahan: VPN diinginkan tetapi belum terbukti terhubung " +
                                "(fail-closed). Hubungkan VPN dulu atau matikan VPN untuk menguji IP langsung.",
                        ),
                    )
                }
                return@execute
            }

            val routeLabel = if (startState.status == RouteStatus.CONNECTED) {
                "IP VPN"
            } else {
                "IP langsung (VPN mati)"
            }
            val ip = IpProbe.fetchPublicIp()
            if (ip == null) {
                handler.post {
                    callback(
                        IpRiskTestResult.Failure(
                            "IP publik saat ini tidak terdeteksi, jadi Tes IP Risk belum dijalankan.",
                        ),
                    )
                }
                return@execute
            }

            val afterProbeState = _state.value
            if (afterProbeState.blocked ||
                afterProbeState.status != startState.status ||
                !RouteStateMachine.isCurrent(afterProbeState, startState.generation)
            ) {
                handler.post {
                    callback(
                        IpRiskTestResult.Failure(
                            "Rute berubah selama IP diperiksa. Ulangi Tes IP Risk agar hasilnya tidak menyesatkan.",
                        ),
                    )
                }
                return@execute
            }
            if (startState.status == RouteStatus.CONNECTED &&
                startState.ipBefore != null && ip == startState.ipBefore
            ) {
                handler.post {
                    callback(
                        IpRiskTestResult.Failure(
                            "Peringatan kebocoran: IP terlihat sama dengan IP asli padahal VPN terhubung. " +
                                "Tes IP Risk dihentikan; periksa tunnel sebelum memakai akun.",
                        ),
                    )
                }
                return@execute
            }

            val cached = ipRiskCache.get(
                ip = ip,
                forceRefresh = forceRefresh,
                nowEpochMs = System.currentTimeMillis(),
            )
            if (cached != null) {
                handler.post {
                    callback(
                        IpRiskTestResult.Success(
                            report = cached.report,
                            routeLabel = routeLabel,
                            fromCache = true,
                            refreshTooSoon = cached.refreshTooSoon,
                        ),
                    )
                }
                return@execute
            }

            val fetched = IpRiskClient.fetch(ip)
            val endState = _state.value
            if (endState.blocked ||
                endState.status != startState.status ||
                !RouteStateMachine.isCurrent(endState, startState.generation)
            ) {
                handler.post {
                    callback(
                        IpRiskTestResult.Failure(
                            "Rute berubah selama Tes IP Risk berjalan. Hasil dibuang; ulangi tes pada rute yang stabil.",
                            IpRiskClient.reportUrl(ip),
                        ),
                    )
                }
                return@execute
            }

            val result = when (fetched) {
                is IpRiskTestResult.Success -> {
                    ipRiskCache.put(fetched.report)
                    fetched.copy(routeLabel = routeLabel, fromCache = false)
                }
                is IpRiskTestResult.Failure -> fetched
            }
            handler.post { callback(result) }
        }
    }

    fun refreshDirectIp() {
        if (_state.value.status != RouteStatus.DIRECT) return
        executor.execute {
            val ip = IpProbe.fetchPublicIp()
            if (ip != null) lastDirectIp = ip
            handler.post {
                if (_state.value.status == RouteStatus.DIRECT) dispatch(RouteEvent.IpRefresh(ip))
            }
        }
    }

    private fun connect(profile: VpnProfileMeta) {
        val generation = _state.value.generation
        // Rollback hanya untuk percobaan config baru profil yang sama.
        val rollback = pendingRollback?.takeIf { it.previousMeta.id == profile.id }
        if (rollback != null) pendingRollback = null
        val settled = java.util.concurrent.atomic.AtomicBoolean(false)

        fun abandonRollback() {
            // Generasi berubah (pengguna mematikan/mengganti rute di tengah
            // percobaan): config baru belum terbukti, pulihkan config lama
            // di store agar percobaan berikutnya memakai yang sudah terbukti.
            if (rollback != null && settled.compareAndSet(false, true)) {
                runCatching { profiles.add(rollback.previousMeta, rollback.previousConf) }
                rollback.onResult(false)
            }
        }

        fun failWithRollback(message: String) {
            if (rollback == null || rollback.isRollbackAttempt ||
                !settled.compareAndSet(false, true)
            ) {
                // Rollback sendiri gagal: config lama sudah dipulihkan di
                // store, state tetap fail-closed, jangan coba berputar.
                if (rollback != null && settled.compareAndSet(false, true)) {
                    rollback.onResult(false)
                    fail(
                        "$message Config sebelumnya sudah dipulihkan di penyimpanan; " +
                            "coba lagi atau matikan VPN.",
                    )
                } else {
                    fail(message)
                }
                return
            }
            // Config baru gagal terbukti: pulihkan config sebelumnya dan
            // sambungkan ulang. State tetap CONNECTING (fail-closed) selama
            // rollback berjalan; hasil akhir dilaporkan lewat onResult.
            runCatching { profiles.add(rollback.previousMeta, rollback.previousConf) }
            events.append("vpn_rollback")
            pendingProfile = rollback.previousMeta
            pendingRollback = RollbackState(
                previousMeta = rollback.previousMeta,
                previousConf = rollback.previousConf,
                onResult = { rollback.onResult(false) },
                isRollbackAttempt = true,
            )
            dispatch(
                RouteEvent.ConnectStart(
                    rollback.previousMeta.id,
                    rollback.previousMeta.name,
                    lastDirectIp,
                ),
            )
            connect(rollback.previousMeta)
        }

        executor.execute {
            try {
                if (!tunnel.isUp()) {
                    repeat(3) {
                        if (lastDirectIp == null) lastDirectIp = IpProbe.fetchPublicIp(timeoutMs = 5_000)
                    }
                }
                if (!RouteStateMachine.isCurrent(_state.value, generation)) {
                    abandonRollback()
                    return@execute
                }
                val baseline = lastDirectIp
                    ?: throw WgConfException(
                        "IP asli belum terdeteksi, jadi perubahan IP tidak bisa dibuktikan. Trafik tetap diblokir.",
                    )
                val parsed = WgConfParser.parse(profiles.readConf(profile.id))
                if (!parsed.fullTunnel) {
                    throw WgConfException(
                        "Profil bukan full-tunnel (AllowedIPs harus memuat 0.0.0.0/0 atau ::/0). Trafik tetap diblokir.",
                    )
                }
                val runtimeConf = WgConfParser.buildRuntimeConf(parsed, appContext.packageName)
                intentionalStop = true
                tunnel.stop()
                intentionalStop = false
                if (!RouteStateMachine.isCurrent(_state.value, generation)) {
                    abandonRollback()
                    return@execute
                }
                tunnel.start(runtimeConf)

                val deadline = System.currentTimeMillis() + CONNECT_TIMEOUT_MS
                var verifiedIp: String? = null
                var lastSeenIp: String? = null
                while (System.currentTimeMillis() < deadline) {
                    if (!RouteStateMachine.isCurrent(_state.value, generation)) {
                        abandonRollback()
                        return@execute
                    }
                    val ip = IpProbe.fetchPublicIp(timeoutMs = 5_000)
                    if (ip != null) {
                        lastSeenIp = ip
                        if (ip != baseline) {
                            verifiedIp = ip
                            break
                        }
                    }
                    Thread.sleep(1_200L)
                }
                handler.post {
                    if (!RouteStateMachine.isCurrent(_state.value, generation)) {
                        abandonRollback()
                        return@post
                    }
                    if (verifiedIp != null) {
                        profiles.updateMeta(profile.copy(lastUsedAt = System.currentTimeMillis()))
                        dispatch(RouteEvent.ConnectOk(verifiedIp))
                        events.append("vpn_connected")
                        if (settings.load().vpnNotifications) {
                            AppNotifications.notifyVpn(
                                appContext,
                                "VPN terhubung",
                                "Semua akun memakai jalur VPN terpilih.",
                            )
                        }
                        startMonitor(generation)
                        if (rollback != null && settled.compareAndSet(false, true)) {
                            rollback.onResult(true)
                        }
                    } else {
                        val message = if (lastSeenIp == baseline) {
                            "IP tidak berubah setelah tunnel naik. Trafik tetap diblokir. Periksa profil .conf."
                        } else {
                            "Tunnel naik tetapi IP publik tidak terverifikasi. Jaringan mungkin memblokir UDP. Trafik tetap diblokir."
                        }
                        failWithRollback(message)
                    }
                }
            } catch (e: Exception) {
                handler.post {
                    if (RouteStateMachine.isCurrent(_state.value, generation)) {
                        failWithRollback(
                            e.message ?: "VPN gagal menyambung. Trafik tetap diblokir.",
                        )
                    } else {
                        abandonRollback()
                    }
                }
            }
        }
    }

    private fun startMonitor(generation: Long) {
        monitorGeneration = generation
        handler.postDelayed(object : Runnable {
            override fun run() {
                if (monitorGeneration != generation ||
                    _state.value.status != RouteStatus.CONNECTED ||
                    !RouteStateMachine.isCurrent(_state.value, generation)
                ) return
                executor.execute {
                    val up = tunnel.isUp()
                    val ip = if (up) IpProbe.fetchPublicIp(timeoutMs = 5_000) else null
                    handler.post {
                        if (monitorGeneration != generation ||
                            _state.value.status != RouteStatus.CONNECTED
                        ) return@post
                        when {
                            !up -> fail("Tunnel VPN putus. Trafik diblokir supaya IP asli tidak bocor.")
                            ip != null && _state.value.ipBefore != null && ip == _state.value.ipBefore ->
                                fail("IP kembali ke IP asli padahal VPN seharusnya menyala. Trafik diblokir.")
                            else -> {
                                // Heartbeat agar state CONNECTED tidak dianggap basi.
                                dispatch(RouteEvent.IpRefresh(ip))
                            }
                        }
                    }
                }
                handler.postDelayed(this, MONITOR_INTERVAL_MS)
            }
        }, MONITOR_INTERVAL_MS)
    }

    private fun fail(message: String) {
        monitorGeneration = -1L
        dispatch(RouteEvent.ConnectFail(message))
        events.append("vpn_failed")
        if (settings.load().vpnNotifications) {
            AppNotifications.notifyVpn(appContext, "VPN terputus", "Trafik akun diblokir (fail-closed).")
        }
    }

    private fun dispatch(event: RouteEvent) {
        val updated = RouteStateMachine.transition(_state.value, event)
        _state.value = updated
        stateStore.save(updated)
    }

    private fun statusLabel(status: RouteStatus): String = when (status) {
        RouteStatus.DIRECT -> "Langsung (IP asli)"
        RouteStatus.CONNECTING -> "Menyambung — diblokir"
        RouteStatus.CONNECTED -> "Terhubung via VPN"
        RouteStatus.FAILED -> "Gagal — diblokir"
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 25_000L
        private const val MONITOR_INTERVAL_MS = 45_000L
    }
}
