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
        // Urutan sumber byte: (1) Blob yang disimpan hook sejak
        // createObjectURL (kebal pencabutan URL oleh halaman), (2) fetch
        // URL-nya sebagai cadangan. Nama berkas diambil dari catatan klik
        // hook (atribut download tautan), bukan lagi selalu "unduhan".
        return "(function(){" +
            "var url='" + safeUrl + "';" +
            "var hint='';" +
            "try{var l=window.__khLastDownload;" +
            "if(l&&(Date.now()-l.ts)<30000&&(!l.url||l.url===url)){hint=l.name||'';}}catch(e){}" +
            "function done(b){" +
            "var reader=new FileReader();" +
            "reader.onload=function(){" +
            "var dataUrl=reader.result;" +
            "var b64=dataUrl.substring(dataUrl.indexOf(',')+1);" +
            "KharuiDL.save(hint||'unduhan',(b.type||'" + safeMime + "'),b64);" +
            "};" +
            "reader.onerror=function(){KharuiDL.fail('Gagal membaca blob');};" +
            "reader.readAsDataURL(b);" +
            "}" +
            "var reg=(window.__khBlobs&&window.__khBlobs[url])||null;" +
            "if(reg){done(reg);}" +
            "else{fetch(url).then(function(r){return r.blob();}).then(done)" +
            ".catch(function(e){KharuiDL.fail(''+e);});}" +
            "})();"
    }
}
