package id.kharui.musemulti

import id.kharui.musemulti.presentation.session.download.DownloadNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadNamesTest {

    // ------------------------------------------------------------------
    // Content-Disposition
    // ------------------------------------------------------------------

    @Test
    fun `filename star RFC5987 didecode UTF-8 dan menang atas filename biasa`() {
        val cd = "attachment; filename=\"fallback.pdf\"; " +
            "filename*=UTF-8''laporan%20akhir%20%C3%A9.pdf"
        assertEquals(
            "laporan akhir é.pdf",
            DownloadNames.fileName("https://contoh.id/unduh", cd, "application/pdf"),
        )
    }

    @Test
    fun `filename terkuotasi dengan titik koma dan escape`() {
        val cd = "attachment; filename=\"laporan; final.pdf\""
        assertEquals(
            "laporan; final.pdf",
            DownloadNames.fileName(null, cd, null),
        )
    }

    @Test
    fun `filename tanpa kuotasi dan percent encoded`() {
        val cd = "attachment; filename=foto%20liburan.png"
        assertEquals(
            "foto liburan.png",
            DownloadNames.fileName(null, cd, "image/png"),
        )
    }

    @Test
    fun `content disposition path traversal dibuang`() {
        val cd = "attachment; filename=\"../../etc/passwd.txt\""
        assertEquals("passwd.txt", DownloadNames.fileName(null, cd, null))
    }

    @Test
    fun `content disposition backslash path dibuang`() {
        val cd = "attachment; filename=\"C:\\\\Users\\\\andi\\\\dokumen.docx\""
        assertEquals("dokumen.docx", DownloadNames.fileName(null, cd, null))
    }

    // ------------------------------------------------------------------
    // URL
    // ------------------------------------------------------------------

    @Test
    fun `nama dari segmen URL query dan fragment dibuang`() {
        assertEquals(
            "video.mp4",
            DownloadNames.fileName(
                "https://cdn.contoh.id/media/video.mp4?token=rahasia#t=10",
                null,
                "video/mp4",
            ),
        )
    }

    @Test
    fun `segmen URL percent decoded plus tetap plus`() {
        assertEquals(
            "foto liburan+baru.jpg",
            DownloadNames.fileName(
                "https://contoh.id/foto%20liburan+baru.jpg",
                null,
                "image/jpeg",
            ),
        )
    }

    @Test
    fun `percent tidak valid dibiarkan apa adanya`() {
        assertEquals(
            "diskon 100%.png",
            DownloadNames.fileName("https://contoh.id/diskon%20100%.png", null, null),
        )
    }

    @Test
    fun `URL tanpa segmen nama memakai fallback plus ekstensi MIME`() {
        assertEquals(
            "kharuimuse-download.png",
            DownloadNames.fileName("https://contoh.id/?id=123", null, "image/png"),
        )
    }

    // ------------------------------------------------------------------
    // Fallback & ekstensi MIME
    // ------------------------------------------------------------------

    @Test
    fun `semua null memakai fallback default`() {
        assertEquals(
            "kharuimuse-download",
            DownloadNames.fileName(null, null, null),
        )
    }

    @Test
    fun `fallback kustom dengan ekstensi MIME`() {
        assertEquals(
            "unduhan-slot1.pdf",
            DownloadNames.fileName(null, null, "application/pdf", fallbackBase = "unduhan-slot1"),
        )
    }

    @Test
    fun `nama tanpa ekstensi ditambah ekstensi MIME`() {
        assertEquals(
            "laporan.pdf",
            DownloadNames.fileName("https://contoh.id/laporan", null, "application/pdf"),
        )
    }

    @Test
    fun `ekstensi bin diganti ekstensi MIME yang dikenal`() {
        assertEquals(
            "gambar.png",
            DownloadNames.fileName("https://contoh.id/gambar.bin", null, "image/png"),
        )
    }

    @Test
    fun `ekstensi bin dipertahankan bila MIME tidak dikenal`() {
        assertEquals(
            "data.bin",
            DownloadNames.fileName(
                "https://contoh.id/data.bin",
                null,
                "application/octet-stream",
            ),
        )
    }

    @Test
    fun `ekstensi asli dipertahankan walau beda dari MIME`() {
        assertEquals(
            "arsip.tar.gz",
            DownloadNames.fileName("https://contoh.id/arsip.tar.gz", null, "application/zip"),
        )
        assertEquals(
            "foto.jpeg",
            DownloadNames.fileName("https://contoh.id/foto.jpeg", null, "image/png"),
        )
    }

    @Test
    fun `nama hanya ekstensi memakai fallback`() {
        assertEquals(
            "kharuimuse-download.png",
            DownloadNames.fileName(null, "attachment; filename=\".png\"", "image/png"),
        )
    }

    @Test
    fun `titik di akhir nama dibuang lalu ekstensi MIME ditambah`() {
        assertEquals(
            "laporan.pdf",
            DownloadNames.fileName("https://contoh.id/laporan.", null, "application/pdf"),
        )
    }

    // ------------------------------------------------------------------
    // sanitize
    // ------------------------------------------------------------------

    @Test
    fun `sanitize membuang path karakter ilegal dan kontrol`() {
        assertEquals(
            "a_b_c_d_e_f_g_hi.txt",
            DownloadNames.sanitize("../a<b>c:d\"e|f?g*h\u0001i.txt"),
        )
    }

    @Test
    fun `sanitize nama kosong dan hanya titik menjadi kosong`() {
        assertEquals("", DownloadNames.sanitize(null))
        assertEquals("", DownloadNames.sanitize(""))
        assertEquals("", DownloadNames.sanitize("..."))
        assertEquals("", DownloadNames.sanitize("   "))
    }

    @Test
    fun `sanitize merapikan spasi dan titik pinggir`() {
        assertEquals(
            "laporan akhir.pdf",
            DownloadNames.sanitize("  .laporan   akhir.pdf.  "),
        )
    }

    @Test
    fun `sanitize mempertahankan unicode`() {
        assertEquals("日本語 ファイル.pdf", DownloadNames.sanitize("日本語 ファイル.pdf"))
    }

    @Test
    fun `nama sangat panjang dipotong ekstensi dipertahankan`() {
        val longName = "a".repeat(300) + ".pdf"
        val result = DownloadNames.sanitize(longName)
        assertTrue(result.length <= 200)
        assertTrue(result.endsWith(".pdf"))
    }

    // ------------------------------------------------------------------
    // extensionForMime
    // ------------------------------------------------------------------

    @Test
    fun `extensionForMime tipe umum`() {
        assertEquals("png", DownloadNames.extensionForMime("image/png"))
        assertEquals("jpg", DownloadNames.extensionForMime("image/jpeg"))
        assertEquals("svg", DownloadNames.extensionForMime("image/svg+xml"))
        assertEquals("mp4", DownloadNames.extensionForMime("video/mp4"))
        assertEquals("mkv", DownloadNames.extensionForMime("video/x-matroska"))
        assertEquals("mp3", DownloadNames.extensionForMime("audio/mpeg"))
        assertEquals("m4a", DownloadNames.extensionForMime("audio/mp4"))
        assertEquals("pdf", DownloadNames.extensionForMime("application/pdf"))
        assertEquals("docx", DownloadNames.extensionForMime(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        ))
        assertEquals("apk", DownloadNames.extensionForMime(
            "application/vnd.android.package-archive"
        ))
    }

    @Test
    fun `extensionForMime mengabaikan parameter dan huruf besar`() {
        assertEquals("txt", DownloadNames.extensionForMime("Text/Plain; charset=UTF-8"))
        assertEquals("html", DownloadNames.extensionForMime(" text/html ; charset=utf-8"))
    }

    @Test
    fun `extensionForMime generik dan tidak dikenal null`() {
        assertNull(DownloadNames.extensionForMime(null))
        assertNull(DownloadNames.extensionForMime(""))
        assertNull(DownloadNames.extensionForMime("application/octet-stream"))
        assertNull(DownloadNames.extensionForMime("*/*"))
        assertNull(DownloadNames.extensionForMime("bukan-mime"))
        assertNull(DownloadNames.extensionForMime("application/vnd.contoh.aneh"))
    }

    @Test
    fun `extensionForMime cadangan subtipe gambar video sederhana`() {
        assertEquals("jxl", DownloadNames.extensionForMime("image/jxl"))
        assertEquals("flv", DownloadNames.extensionForMime("video/x-flv"))
    }

    // ------------------------------------------------------------------
    // uniqueName
    // ------------------------------------------------------------------

    @Test
    fun `uniqueName tanpa bentrok mengembalikan nama asli`() {
        assertEquals(
            "laporan.pdf",
            DownloadNames.uniqueName("laporan.pdf") { false },
        )
    }

    @Test
    fun `uniqueName menambah nomor sebelum ekstensi`() {
        val existing = setOf("laporan.pdf", "laporan (1).pdf", "laporan (2).pdf")
        assertEquals(
            "laporan (3).pdf",
            DownloadNames.uniqueName("laporan.pdf") { it in existing },
        )
    }

    @Test
    fun `uniqueName tanpa ekstensi`() {
        val existing = setOf("README", "README (1)")
        assertEquals(
            "README (2)",
            DownloadNames.uniqueName("README") { it in existing },
        )
    }

    @Test
    fun `uniqueName ekstensi ganda hanya ekstensi terakhir yang dipisah`() {
        val existing = setOf("arsip.tar.gz")
        assertEquals(
            "arsip.tar (1).gz",
            DownloadNames.uniqueName("arsip.tar.gz") { it in existing },
        )
    }

    @Test
    fun `subfolderFor mengelompokkan berdasarkan MIME dan ekstensi`() {
        assertEquals("Gambar", DownloadNames.subfolderFor("foto.bin", "image/png"))
        assertEquals("Video", DownloadNames.subfolderFor("klip.mp4", "application/octet-stream"))
        assertEquals("Audio", DownloadNames.subfolderFor("lagu", "audio/mpeg"))
        assertEquals("Dokumen", DownloadNames.subfolderFor("laporan.pdf", null))
        assertEquals("Lainnya", DownloadNames.subfolderFor("arsip.zip", "application/zip"))
    }
}
