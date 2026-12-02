package id.kharui.musemulti

import android.app.Application
import id.kharui.musemulti.di.AppContainer

/**
 * Application class: pemilik tunggal [AppContainer] (DI manual).
 *
 * Berjalan di SETIAP proses aplikasi (manager + :slot1..:slot10) — karena itu
 * onCreate di sini harus ringan dan TIDAK boleh membuat WebView atau menyentuh
 * data directory WebView; penentuan suffix data directory adalah tanggung
 * jawab activity sesi, sekali per proses.
 */
class KharuiMuseApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
