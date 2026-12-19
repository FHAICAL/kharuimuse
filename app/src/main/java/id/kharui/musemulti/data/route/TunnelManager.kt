package id.kharui.musemulti.data.route

import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import java.io.BufferedReader
import java.io.StringReader

/** Pembungkus library tunnel resmi WireGuard. Hanya hidup di proses manager. */
class TunnelManager(context: Context) {
    private val appContext = context.applicationContext
    private val backend = GoBackend(appContext)
    var onTunnelStateChanged: ((Tunnel.State) -> Unit)? = null

    private val tunnel = object : Tunnel {
        override fun getName(): String = "kharuimuse"
        override fun onStateChange(newState: Tunnel.State) {
            onTunnelStateChanged?.invoke(newState)
        }
    }

    fun prepareIntent(): Intent? = VpnService.prepare(appContext)

    fun start(runtimeConf: String) {
        val config = try {
            Config.parse(BufferedReader(StringReader(runtimeConf)))
        } catch (e: Exception) {
            throw WgConfException("Config ditolak mesin WireGuard. Impor ulang file .conf dari provider.")
        }
        try {
            backend.setState(tunnel, Tunnel.State.UP, config)
        } catch (e: Exception) {
            throw WgConfException(
                "Tunnel gagal dinyalakan. Periksa apakah VPN aplikasi lain sedang aktif, lalu coba lagi.",
            )
        }
    }

    fun stop() {
        runCatching { backend.setState(tunnel, Tunnel.State.DOWN, null) }
    }

    fun isUp(): Boolean = runCatching { backend.getState(tunnel) == Tunnel.State.UP }
        .getOrDefault(false)
}
