package id.kharui.musemulti.data.local

import android.content.Context
import android.content.Intent
import id.kharui.musemulti.BuildConfig
import id.kharui.musemulti.domain.model.RouteState
import id.kharui.musemulti.domain.model.RouteStatus
import org.json.JSONObject
import java.io.File

/** State rute dibagikan manager -> proses slot lewat file atomik + broadcast package. */
class RouteStateStore(context: Context) {
    private val appContext = context.applicationContext
    private val file = File(appContext.filesDir, "route_state.json")

    fun load(): RouteState {
        val text = AtomicFiles.readText(file) ?: return RouteState()
        return runCatching {
            val obj = JSONObject(text)
            RouteState(
                status = runCatching { RouteStatus.valueOf(obj.optString("status")) }
                    .getOrDefault(RouteStatus.DIRECT),
                profileId = obj.optString("profileId").ifBlank { null },
                profileName = obj.optString("profileName").ifBlank { null },
                ipBefore = obj.optString("ipBefore").ifBlank { null },
                ipNow = obj.optString("ipNow").ifBlank { null },
                message = obj.optString("message", "VPN mati — memakai IP asli."),
                generation = obj.optLong("generation", 0L),
                desiredOn = obj.optBoolean("desiredOn", false),
                updatedAt = obj.optLong("updatedAt", 0L),
            )
        }.getOrElse {
            RouteState(
                status = RouteStatus.FAILED,
                desiredOn = true,
                message = "State VPN tidak terbaca. Trafik diblokir demi keamanan.",
                updatedAt = System.currentTimeMillis(),
            )
        }
    }

    fun save(state: RouteState, broadcast: Boolean = true) {
        val obj = JSONObject()
            .put("status", state.status.name)
            .put("profileId", state.profileId ?: "")
            .put("profileName", state.profileName ?: "")
            .put("ipBefore", state.ipBefore ?: "")
            .put("ipNow", state.ipNow ?: "")
            .put("message", state.message)
            .put("generation", state.generation)
            .put("desiredOn", state.desiredOn)
            .put("updatedAt", state.updatedAt)
        AtomicFiles.writeText(file, obj.toString())
        if (broadcast) {
            appContext.sendBroadcast(
                Intent(ACTION_ROUTE_CHANGED).setPackage(appContext.packageName),
            )
        }
    }

    /** CONNECTED yang basi dianggap belum terbukti bila manager/monitor mati. */
    fun effectiveForSession(now: Long = System.currentTimeMillis()): RouteState {
        val state = load()
        if (state.desiredOn && state.status == RouteStatus.CONNECTED &&
            now - state.updatedAt > STALE_CONNECTED_MS
        ) {
            return state.copy(
                status = RouteStatus.FAILED,
                ipNow = null,
                message = "Status VPN sudah basi dan belum terbukti lagi. Trafik diblokir.",
            )
        }
        return state
    }

    companion object {
        val ACTION_ROUTE_CHANGED: String
            get() = BuildConfig.APPLICATION_ID + ".ROUTE_CHANGED"
        private const val STALE_CONNECTED_MS = 150_000L
    }
}
