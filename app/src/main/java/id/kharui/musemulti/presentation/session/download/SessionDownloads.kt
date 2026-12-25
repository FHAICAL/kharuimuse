package id.kharui.musemulti.presentation.session.download


/**
 * Pembantu unduhan blob:/data:. Unduhan http/https ditangani InAppDownloader
 * agar tetap berada di dalam rute VPN aplikasi.
 */
object SessionDownloads {

    /**
     * Membangun JavaScript untuk mengambil blob:/data: URL dari halaman.
     *
     * Downloader HTTP tidak bisa mengambil skema blob:/data:, jadi byte-nya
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
            "if(window.__khSaveBlob){window.__khSaveBlob(b,hint||'unduhan');return;}" +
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
