package id.kharui.musemulti.presentation.session.download

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil

/**
 * Unduhan file http/https dari dalam sesi WebView, memakai DownloadManager
 * sistem ke folder Downloads publik — perilaku yang sama dengan versi lama,
 * termasuk meneruskan cookie sesi + user agent agar unduhan terautentikasi
 * (file dari chat Muse) tetap bisa diunduh.
 */
object SessionDownloads {

    /** @return nama file yang diunduh, atau null bila gagal memulai. */
    fun enqueue(
        context: Context,
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
    ): String? {
        return try {
            val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val request = DownloadManager.Request(Uri.parse(url))
            CookieManager.getInstance().getCookie(url)?.let {
                request.addRequestHeader("Cookie", it)
            }
            userAgent?.let { request.addRequestHeader("User-Agent", it) }
            request.setMimeType(mimeType)
            request.setTitle(name)
            request.setNotificationVisibility(
                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
            )
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
                ?: return null
            dm.enqueue(request)
            name
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Membangun JavaScript untuk mengambil blob:/data: URL dari halaman.
     *
     * DownloadManager tidak bisa mengambil skema blob:/data:, jadi byte-nya
     * ditarik lewat halaman itu sendiri: fetch → Blob → FileReader base64 →
     * jembatan JavascriptInterface "KharuiDL" (lihat [BlobDownloadBridge]).
     */
    fun buildBlobFetchJs(url: String, mimeType: String?): String {
        val safeUrl = url.replace("\\", "\\\\").replace("'", "\\'")
        val safeMime = (mimeType ?: "").replace("'", "\\'")
        return "(function(){" +
            "fetch('" + safeUrl + "').then(function(r){return r.blob();}).then(function(b){" +
            "var name='unduhan';" +
            "var reader=new FileReader();" +
            "reader.onload=function(){" +
            "var dataUrl=reader.result;" +
            "var b64=dataUrl.substring(dataUrl.indexOf(',')+1);" +
            "KharuiDL.save(name,(b.type||'" + safeMime + "'),b64);" +
            "};" +
            "reader.onerror=function(){KharuiDL.fail('Gagal membaca blob');};" +
            "reader.readAsDataURL(b);" +
            "}).catch(function(e){KharuiDL.fail(''+e);});" +
            "})();"
    }
}
