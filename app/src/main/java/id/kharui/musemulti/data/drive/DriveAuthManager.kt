package id.kharui.musemulti.data.drive

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope

/**
 * Otorisasi Google Drive lewat Google Identity AuthorizationClient.
 *
 * Scope hanya `drive.readonly` (restricted scope: pemakaian pribadi/test
 * user sampai OAuth diverifikasi Google). Password Google tidak pernah
 * diminta/disimpan aplikasi; pengguna memilih akun dan menyetujui di UI
 * Google. Access token hanya hidup di memori proses ini dan diminta ulang
 * (reauthorize) saat kedaluwarsa.
 *
 * Bila OAuth Android client (package + SHA-1 sertifikat) atau Drive API di
 * Google Cloud belum dibuat, authorize gagal dan pesan error menjelaskan
 * setup yang kurang, bukan gagal diam-diam.
 */
class DriveAuthManager(context: Context) {
    private val client = Identity.getAuthorizationClient(context.applicationContext)

    @Volatile
    private var accessToken: String? = null

    fun cachedToken(): String? = accessToken

    fun clearToken() {
        accessToken = null
    }

    /**
     * Minta access token. Bila persetujuan pengguna dibutuhkan, [onResolution]
     * dipanggil dengan PendingIntent yang harus diluncurkan UI lewat
     * ActivityResult (StartIntentSenderForResult); pemanggil background
     * TIDAK boleh meluncurkannya dan harus menandai perlu hubungkan ulang.
     */
    fun authorize(
        onToken: (String) -> Unit,
        onResolution: (PendingIntent) -> Unit,
        onError: (String) -> Unit,
    ) {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(DriveSyncConfig.SCOPE)))
            .build()
        val task = try {
            client.authorize(request)
        } catch (e: Exception) {
            onError(authErrorMessage(e))
            return
        }
        task
            .addOnSuccessListener { result ->
                val token = result.accessToken
                when {
                    result.hasResolution() -> {
                        val pending = result.pendingIntent
                        if (pending != null) {
                            onResolution(pending)
                        } else {
                            onError("Google meminta persetujuan tetapi tidak memberi layar izin. Coba lagi.")
                        }
                    }
                    token != null -> {
                        accessToken = token
                        onToken(token)
                    }
                    else -> onError(
                        "Google tidak memberikan access token Drive. " +
                            "Pastikan izin drive.readonly disetujui untuk akun yang dipilih.",
                    )
                }
            }
            .addOnFailureListener { error -> onError(authErrorMessage(error)) }
    }

    /**
     * Baca hasil layar persetujuan Google. Mengembalikan access token, atau
     * melempar [DriveSyncException] dengan pesan siap tampil.
     */
    fun handleResolutionResult(data: Intent?): String {
        val result = try {
            client.getAuthorizationResultFromIntent(data)
        } catch (e: ApiException) {
            throw DriveSyncException(DriveErrorKind.PERMISSION, authErrorMessage(e))
        }
        val token = result.accessToken
            ?: throw DriveSyncException(
                DriveErrorKind.PERMISSION,
                "Persetujuan Google selesai tanpa access token Drive. " +
                    "Pastikan izin drive.readonly disetujui.",
            )
        accessToken = token
        return token
    }

    private fun authErrorMessage(error: Exception): String {
        val api = error as? ApiException
        return when (api?.statusCode) {
            // DEVELOPER_ERROR: OAuth Android client belum cocok.
            10 -> "OAuth Google belum cocok untuk aplikasi ini (DEVELOPER_ERROR). " +
                "Periksa di Google Cloud: Drive API aktif, consent screen External/Testing " +
                "dengan test user ${DriveSyncConfig.OWNER_EMAIL}, scope drive.readonly, dan " +
                "Android OAuth client untuk package id.kharui.musemulti dengan SHA-1 " +
                "sertifikat yang dipakai menandatangani APK ini."
            7 -> "Tidak ada koneksi jaringan untuk otorisasi Google. Periksa koneksi lalu coba lagi."
            16 -> "Otorisasi Google dibatalkan."
            else -> "Otorisasi Google gagal" +
                (api?.let { " (kode ${it.statusCode})" } ?: "") +
                ". Pastikan izin drive.readonly disetujui untuk akun yang dipilih."
        }
    }
}
