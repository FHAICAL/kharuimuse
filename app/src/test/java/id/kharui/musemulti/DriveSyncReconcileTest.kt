package id.kharui.musemulti

import id.kharui.musemulti.data.drive.DriveFolderMeta
import id.kharui.musemulti.data.drive.DriveFolderSelection
import id.kharui.musemulti.data.drive.DriveRemoteFile
import id.kharui.musemulti.data.drive.DriveSidecar
import id.kharui.musemulti.data.drive.DriveSyncAction
import id.kharui.musemulti.data.drive.driveBindingId
import id.kharui.musemulti.data.drive.parseDriveFileList
import id.kharui.musemulti.data.drive.parseDriveSidecar
import id.kharui.musemulti.data.drive.reconcileDriveProfiles
import id.kharui.musemulti.data.drive.selectDriveFolder
import id.kharui.musemulti.data.drive.validateDriveFolder
import id.kharui.musemulti.domain.model.VpnProfileMeta
import id.kharui.musemulti.domain.model.VpnProfileSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveSyncReconcileTest {

    // Key contoh berbentuk sah (base64 kanonis 32 byte), bukan key sungguhan.
    private val privateKey = "AQIDBAUGBwgJCgsMDQ4PEBESExQVFhcYGRobHB0eHyA="
    private val publicKey = "//////////////////////////////////////////8="

    private fun conf(endpoint: String = "sg.example.com:51820", allowedIps: String = "0.0.0.0/0, ::/0") =
        """
        [Interface]
        PrivateKey = $privateKey
        Address = 10.8.0.2/32
        DNS = 1.1.1.1

        [Peer]
        PublicKey = $publicKey
        Endpoint = $endpoint
        AllowedIPs = $allowedIps
        PersistentKeepalive = 25
        """.trimIndent()

    private val binding = driveBindingId("user@example.com", "folder-1")

    private fun remoteConf(
        id: String = "file-1",
        name: String = "Singapura.conf",
        md5: String? = "md5-1",
        modified: String? = "2026-12-24T00:00:00.000Z",
        trashed: Boolean = false,
        size: Long? = 500L,
    ) = DriveRemoteFile(id, name, "application/octet-stream", modified, md5, size, trashed)

    private fun localDrive(
        id: String = "local-1",
        fileId: String = "file-1",
        md5: String? = "md5-1",
        modified: String? = "2026-12-24T00:00:00.000Z",
        bindingId: String? = binding,
        name: String = "Singapura",
    ) = VpnProfileMeta(
        id = id,
        name = name,
        country = "Singapura",
        timeZone = "Asia/Singapore",
        language = "en-SG",
        endpoint = "sg.example.com:51820",
        createdAt = 1_000L,
        source = VpnProfileSource.DRIVE,
        driveFileId = fileId,
        driveModifiedTime = modified,
        driveMd5Checksum = md5,
        driveBindingId = bindingId,
    )

    private fun manual(id: String = "manual-1") = VpnProfileMeta(
        id = id,
        name = "Manual",
        country = "",
        timeZone = "Asia/Singapore",
        language = "en-SG",
        endpoint = "manual.example.com:51820",
        createdAt = 1_000L,
    )

    private fun reconcile(
        local: List<VpnProfileMeta>,
        remote: List<DriveRemoteFile>,
        downloaded: Map<String, String> = emptyMap(),
        sidecars: Map<String, DriveSidecar> = emptyMap(),
        selectedProfileId: String? = null,
        vpnDesiredOn: Boolean = false,
    ) = reconcileDriveProfiles(
        local = local,
        remote = remote,
        downloadedConfs = downloaded,
        sidecars = sidecars,
        selectedProfileId = selectedProfileId,
        vpnDesiredOn = vpnDesiredOn,
        bindingId = binding,
        now = 2_000L,
        newId = { "new-id" },
    )

    @Test
    fun `conf baru valid ditambah dengan sidecar dan binding`() {
        val outcome = reconcile(
            local = emptyList(),
            remote = listOf(
                remoteConf(),
                DriveRemoteFile("readme", "README.txt", "text/plain", null, null, 10L, false),
            ),
            downloaded = mapOf("file-1" to conf()),
            sidecars = mapOf(
                "singapura" to DriveSidecar(
                    name = "SG Utama",
                    country = "Singapura",
                    timeZone = "Asia/Singapore",
                    language = "en-SG",
                ),
            ),
        )
        assertEquals(1, outcome.added)
        assertEquals(0, outcome.deleted)
        val add = outcome.actions.single() as DriveSyncAction.Add
        assertEquals("SG Utama", add.meta.name)
        assertEquals(VpnProfileSource.DRIVE, add.meta.source)
        assertEquals("file-1", add.meta.driveFileId)
        assertEquals(binding, add.meta.driveBindingId)
        assertEquals("sg.example.com:51820", add.meta.endpoint)
    }

    @Test
    fun `conf berubah diperbarui dan aktif ditandai reconnect`() {
        val outcome = reconcile(
            local = listOf(localDrive()),
            remote = listOf(remoteConf(md5 = "md5-2")),
            downloaded = mapOf("file-1" to conf(endpoint = "sg2.example.com:51820")),
            selectedProfileId = "local-1",
            vpnDesiredOn = true,
        )
        assertEquals(1, outcome.updated)
        val update = outcome.actions.single() as DriveSyncAction.Update
        assertNotNull(update.confText)
        assertEquals("sg2.example.com:51820", update.meta.endpoint)
        assertEquals("local-1", outcome.activeConfUpdated?.id)
        assertFalse(outcome.activeDeleted)
    }

    @Test
    fun `sidecar berubah tanpa conf berubah hanya update metadata`() {
        val outcome = reconcile(
            local = listOf(localDrive()),
            remote = listOf(remoteConf()),
            sidecars = mapOf("singapura" to DriveSidecar(name = "SG Baru")),
        )
        assertEquals(1, outcome.updated)
        val update = outcome.actions.single() as DriveSyncAction.Update
        assertNull(update.confText)
        assertEquals("SG Baru", update.meta.name)
        assertNull(outcome.activeConfUpdated)
    }

    @Test
    fun `tidak berubah tidak menghasilkan aksi`() {
        val outcome = reconcile(
            local = listOf(localDrive()),
            remote = listOf(remoteConf()),
        )
        assertEquals(1, outcome.unchanged)
        assertTrue(outcome.actions.isEmpty())
    }

    @Test
    fun `conf hilang atau trashed menghapus profil drive dan menandai aktif`() {
        val missing = reconcile(
            local = listOf(localDrive()),
            remote = emptyList(),
            selectedProfileId = "local-1",
            vpnDesiredOn = true,
        )
        assertEquals(1, missing.deleted)
        assertTrue(missing.activeDeleted)

        val trashed = reconcile(
            local = listOf(localDrive()),
            remote = listOf(remoteConf(trashed = true)),
        )
        assertEquals(1, trashed.deleted)
    }

    @Test
    fun `profil manual dan binding lain tidak disentuh`() {
        val otherBinding = localDrive(
            id = "other-1",
            fileId = "file-lain",
            bindingId = driveBindingId("lain@example.com", "folder-2"),
        )
        val outcome = reconcile(
            local = listOf(manual(), otherBinding),
            remote = emptyList(),
        )
        assertEquals(0, outcome.deleted)
        assertTrue(outcome.actions.isEmpty())
    }

    @Test
    fun `conf invalid ditolak tanpa menghapus profil lama valid`() {
        val outcome = reconcile(
            local = listOf(localDrive()),
            remote = listOf(remoteConf(md5 = "md5-rusak")),
            downloaded = mapOf("file-1" to "bukan config wireguard"),
            selectedProfileId = "local-1",
            vpnDesiredOn = true,
        )
        assertEquals(listOf("Singapura.conf"), outcome.invalidNames)
        assertEquals(0, outcome.updated)
        assertEquals(0, outcome.deleted)
        assertTrue(outcome.actions.isEmpty())
        assertNull(outcome.activeConfUpdated)
    }

    @Test
    fun `conf bukan full tunnel dan gagal unduh ditolak`() {
        val notFullTunnel = reconcile(
            local = emptyList(),
            remote = listOf(remoteConf()),
            downloaded = mapOf("file-1" to conf(allowedIps = "10.0.0.0/8")),
        )
        assertEquals(1, notFullTunnel.invalidNames.size)
        assertEquals(0, notFullTunnel.added)

        val downloadFailed = reconcile(
            local = emptyList(),
            remote = listOf(remoteConf()),
            downloaded = emptyMap(),
        )
        assertEquals(1, downloadFailed.invalidNames.size)
        assertEquals(0, downloadFailed.added)
    }

    @Test
    fun `pemilihan folder none one multiple dan tersimpan menang`() {
        fun folder(id: String, name: String = "KharuiMuse VPN") =
            DriveFolderMeta(id, name, trashed = false, shared = false, ownerEmails = emptyList())

        assertTrue(selectDriveFolder(emptyList(), null) is DriveFolderSelection.None)
        assertTrue(
            selectDriveFolder(listOf(folder("a", "Folder Lain")), null)
                is DriveFolderSelection.None,
        )
        val one = selectDriveFolder(listOf(folder("a")), null)
        assertEquals("a", (one as DriveFolderSelection.One).folder.id)
        val multiple = selectDriveFolder(listOf(folder("a"), folder("b")), null)
        assertEquals(2, (multiple as DriveFolderSelection.Multiple).folders.size)
        val saved = selectDriveFolder(listOf(folder("a"), folder("b")), savedFolderId = "b")
        assertEquals("b", (saved as DriveFolderSelection.One).folder.id)
    }

    @Test
    fun `validasi folder trashed dan nama berubah`() {
        val ok = DriveFolderMeta("x", "KharuiMuse VPN", false, shared = true, ownerEmails = listOf("a@b.c"))
        assertNull(validateDriveFolder(ok)) // shared = peringatan, bukan error
        assertNotNull(
            validateDriveFolder(ok.copy(trashed = true)),
        )
        assertNotNull(
            validateDriveFolder(ok.copy(name = "Nama Lain")),
        )
    }

    @Test
    fun `parse sidecar dan daftar file drive`() {
        val sidecar = parseDriveSidecar(
            """{"name":"SG","country":"Singapura","timeZone":"Asia/Singapore","language":"en-SG"}""",
        )
        assertEquals("SG", sidecar?.name)
        assertEquals("en-SG", sidecar?.language)
        assertNull(parseDriveSidecar("bukan json"))

        val (files, next) = parseDriveFileList(
            """
            {"nextPageToken":"tok","files":[
              {"id":"f1","name":"SG.conf","mimeType":"application/octet-stream",
               "modifiedTime":"2026-12-24T00:00:00.000Z","md5Checksum":"abc",
               "size":"512","trashed":false},
              {"id":"f2","name":"README.txt","trashed":false}
            ]}
            """.trimIndent(),
        )
        assertEquals("tok", next)
        assertEquals(2, files.size)
        assertTrue(files[0].isConf)
        assertEquals(512L, files[0].sizeBytes)
        assertEquals("abc", files[0].md5Checksum)
        assertFalse(files[1].isConf)
    }
}
