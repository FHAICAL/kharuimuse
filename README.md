# KharuiMuse — Rebuild Kotlin + Jetpack Compose

Pengelola multi-akun Muse untuk Android: maksimal 50 akun, masing-masing
terisolasi di proses Android dan data directory WebView-nya sendiri, sehingga
cookie/sesi antar-akun tidak pernah saling tertukar.

Dokumen ini adalah laporan rebuild dari versi Java v0.2 (`~/workspace/kharuimuse/`)
menjadi proyek **Kotlin + Jetpack Compose + Material 3** dengan arsitektur
Clean Architecture + MVVM. Semua kode ditulis ulang; yang dipertahankan adalah
*logika bisnis dan perilaku* versi lama, bukan struktur filenya.

---

## 1. Analisis versi lama (Java v0.2)

| Aspek | Kondisi versi lama |
|---|---|
| Bahasa & UI | Java, seluruh UI dibangun programatik dengan `LinearLayout`/`TextView`/`Button` yang dibuat satu per satu di kode — kaku, tidak mengikuti Material Design, sulit diubah tanpa menyentuh banyak kode tampilan. |
| Struktur kode | Hampir semua logika menumpuk di 3 file besar: `MainActivity` (UI + dialog + navigasi), `AccountActivity` (sesi + unduhan + menu), `Registry` (I/O file). Tidak ada layer pemisah — UI memanggil I/O file secara langsung. |
| State handling | Tidak ada. Tidak ada state Loading/Empty/Error: registry yang rusak diam-diam diperlakukan sebagai daftar kosong, kegagalan simpan ditelan (`catch (Exception ignored)`), dan pengguna tidak pernah tahu ada yang salah. |
| Validasi input | Nyaris tidak ada: nama kosong pada rename tidak divalidasi di form, dialog bisa tertumpuk bila tombol diketuk cepat. |
| Crash re-entry | v0.1 crash karena `WebView.setDataDirectorySuffix()` dipanggil tanpa syarat di setiap `onCreate` — Android melempar `IllegalStateException` bila WebView sudah terinisialisasi di proses yang sama. Sudah diperbaiki di v0.2 (guard sekali per proses + `singleTask` + debounce klik) dan **dipertahankan** di rebuild ini. |
| Testabilitas | Sulit dites/dikembangkan: logika bisnis (pemilihan slot, aturan hapus/wipe) bercampur dengan `Activity` dan `Context` Android di mana-mana. |

## 2. Perbaikan pada rebuild

**UI/UX**
- Material Design 3 penuh: `Scaffold`, `TopAppBar`, `ExtendedFloatingActionButton` "Tambah Akun", `Card`, `AlertDialog`, `OutlinedTextField` dengan `isError` + `supportingText`, `SnackbarHost`, `DropdownMenu`.
- Tema aplikasi light-only biru profesional, abu-abu slate, dan putih/off-white selaras ikon K Route; tidak mengikuti dark mode sistem dan tidak menyediakan toggle dark.
- Kartu akun informatif: lingkaran avatar berisi inisial alias + badge nomor slot, tanggal pembuatan format Indonesia (`d MMM yyyy`, locale `id-ID`), dan chevron. Aksi Ganti Nama/Hapus bisa dijangkau dua cara: tombol overflow (⋮) atau tekan-lama pada kartu.
- State UI eksplisit untuk semua kondisi: **Loading** (indikator progres), **Empty** (ikon + penjelasan + tombol Tambah Akun), **Error** (pesan + tombol Coba Lagi), **Content** (daftar akun).
- Validasi form: rename dengan nama kosong ditolak dan errornya tampil di field itu sendiri; menambah akun ke-51 ditolak dengan snackbar "Sudah penuh: maksimal 50 akun."; alias kosong saat menambah tetap memakai nama default "Akun N" (perilaku lama).
- Umpan balik satu-kali via snackbar untuk hasil tambah/hapus akun dan kegagalan operasi.

**Arsitektur & kualitas kode**
- Clean Architecture satu modul: `domain` (model, kontrak repository, use case satu-tujuan), `data` (data source JSON + implementasi repository), `presentation` (tema, manager, navigasi, sesi), `di` (container manual).
- MVVM: `ManagerViewModel` memegang satu `StateFlow<ManagerScreenState>`; Compose hanya me-render state dan mengirim event. State dialog (termasuk isi input dan error form) hidup di UI state sehingga selamat dari rotasi.
- Registry kini gagal secara eksplisit: file rusak → `RegistryLoadException` → state Error di UI (bukan lagi daftar kosong diam-diam). Penulisan tetap atomik (file `.tmp` + fsync + rename).
- Race slot ganda ditutup di dua lapis: use case meneruskan ke repository yang membaca ulang registry dari disk dan mengalokasikan slot di blok `@Synchronized` tepat sebelum menulis.
- Pelajaran crash v0.1/v0.2 dipertahankan sebagai kode, bukan sekadar catatan: pemasang suffix data directory sekali-per-proses (`WebViewDataDirectory`), slot `launchMode="singleTask"`, dan debounce klik buka-akun 1,2 detik di ViewModel.
- Tanpa Hilt dan tanpa Room — disengaja: aplikasi ini kecil, dependency sedikit, dan registry hanya menyimpan metadata; DI manual lewat `AppContainer` di `Application` membuat graf objek jelas tanpa codegen. Alasan yang sama untuk penyimpanan JSON file ketimbang database.

**Navigasi (keputusan penting)**
Layar sesi akun *tidak* menjadi destinasi NavController. Setiap sesi wajib berjalan di Activity pada proses Android-nya sendiri (`:slot1`…`:slot50`) demi isolasi data directory WebView, dan navigasi lintas-proses di Android selalu berupa peluncuran Intent Activity. Navigasi dalam-proses (v2.3.0) memakai Bottom Navigation Material 3 — Beranda, Akun, Internet, Unduhan, Pengaturan, plus subhalaman Privasi di bawah Pengaturan — yang hidup di `ManagerRoot` sebagai root coordinator: semua state/dialog/launcher bersama berada di luar NavHost agar tidak hilang saat pindah menu, dan membuka sesi tetap *effect* Intent lewat `SessionLauncher`, bukan transisi NavController.

## 3. Struktur proyek

```
kharuimuse-compose/
├── build.gradle.kts                  # plugin (apply false), versi dari catalog
├── settings.gradle.kts
├── gradle.properties
├── gradle/
│   ├── libs.versions.toml            # version catalog: AGP 8.7.3, Kotlin 2.0.21,
│   │                                 # Compose BOM 2024.12.01, Lifecycle 2.8.7,
│   │                                 # Navigation 2.8.5, Coroutines 1.9.0
│   └── wrapper/
│       └── gradle-wrapper.properties # Gradle 8.9 (jar dihasilkan Android Studio /
│                                     # perintah `gradle wrapper`)
└── app/
    ├── build.gradle.kts              # compileSdk/targetSdk 35, minSdk 26, JVM 17
    └── src/main/
        ├── AndroidManifest.xml
        ├── res/ (values/strings.xml, values/themes.xml, mipmap-*/ic_launcher.png)
        └── java/id/kharui/musemulti/
            ├── KharuiMuseApp.kt          # Application, pemilik AppContainer
            ├── MainActivity.kt           # host Compose manager (TIDAK pernah membuat WebView)
            ├── di/
            │   └── AppContainer.kt       # DI manual
            ├── domain/
            │   ├── model/Account.kt      # + SlotConstraints (slot 1..50)
            │   ├── repository/AccountRepository.kt
            │   └── usecase/              # Get/Add/Rename/DeleteAccountUseCase
            ├── data/
            │   ├── local/AccountsRegistryDataSource.kt  # JSON atomik + flag wipe
            │   └── repository/AccountRepositoryImpl.kt
            └── presentation/
                ├── theme/                # Color.kt, Theme.kt, Type.kt
                ├── manager/              # ManagerRoot (coordinator), ManagerViewModel,
                │   │                     # ManagerUiState, HomeSummary, MediaDecisions
                │   ├── screens/          # Home/Accounts/Internet/Privacy/Downloads/Settings
                │   └── components/       # AccountCard, RouteCard, PrivacyCard,
                │                         # OperationsCard, dialog-dialog, EmptyState
                ├── navigation/           # KharuiNavHost, KharuiDestination (route/tab)
                └── session/              # AccountSessionActivity, SlotActivities (50 slot),
                    │                     # WebViewDataDirectory, SessionLauncher
                    └── download/         # SessionDownloads, BlobDownloadBridge
```

## 4. Cara build

Persyaratan: JDK 17, Android SDK 35.

**Android Studio (disarankan)** — buka folder proyek ini di Android Studio
Ladybug atau lebih baru, tunggu Gradle Sync, lalu **Run ▶** ke perangkat/emulator.
Android Studio akan menghasilkan `gradle-wrapper.jar` yang belum ada di paket ini.

**Command line**:

```bash
gradle wrapper --gradle-version 8.9   # sekali saja, menghasilkan gradlew + wrapper jar
./gradlew assembleDebug               # APK debug di app/build/outputs/apk/debug/
```

> Catatan lingkungan: proyek ini **tidak bisa di-build di VM Muse** — jaringan
> proses Java di VM tersebut diblokir sehingga Gradle tidak dapat mengunduh AGP
> maupun dependency. Jalur build lokal yang tersedia adalah Android Studio di
> laptop pengguna, atau CI seperti GitHub Actions. Kode di paket ini belum
> pernah dikompilasi; ia ditulis dan di-review manual mengikuti API versi yang
> dikunci di version catalog.

## 5. Fitur inti yang dipertahankan dari versi lama

- Maksimal **50 akun** (slot 1..50); slot yang dialokasikan selalu slot kosong terendah; alias kosong saat menambah akun menjadi nama default "Akun N".
- Registry menyimpan **metadata saja** (slot, alias, createdAt) — password dan cookie tidak pernah ditulis ke registry; cookie hidup di data directory WebView tiap slot.
- Isolasi per slot: 10 activity sesi, masing-masing `android:process=":slotN"` + `launchMode="singleTask"`; `WebView.setDataDirectorySuffix("slotN")` diterapkan **tepat sekali per proses** dengan guard + try/catch (perbaikan crash v0.1).
- Hapus akun → flag wipe untuk slot; saat sesi slot itu dimulai dengan flag wipe: cookie dibersihkan (`CookieManager.removeAllCookies` + flush), `WebStorage.deleteAllData`, cache/history/form data dibersihkan, flag dihapus (wipe hanya sekali).
- Sesi WebView memuat `https://muse.ai` dengan JavaScript, DOM storage, dan database aktif; zoom mati; navigasi http/https tetap di dalam WebView; skema `intent://` diteruskan ke Intent eksternal; tombol Back = WebView `goBack` dulu; bar atas berisi alias + tombol Ganti Akun (keluar sesi) + Reload + menu (Beranda, Hapus Data Sesi).
- Unduhan lama: http/https lewat downloader sistem ke folder Downloads dengan header Cookie sesi + User-Agent dan nama file dari `URLUtil.guessFileName`; `blob:`/`data:` lewat JavaScript (fetch → FileReader base64) ke jembatan `KharuiDL`, disimpan via MediaStore Downloads (API 29+) atau folder Downloads publik lama (API 26–28, izin `WRITE_EXTERNAL_STORAGE` maxSdk 28); nama file disanitasi dengan nama cadangan bertimestamp + ekstensi dari MIME bila nama asli kosong.
- Layar manager (proses default) tidak pernah membuat WebView — invarian yang menjaga skema isolasi.

## 6. Sengaja BELUM termasuk (sama seperti Fase 1 versi lama)

- Protocol transport (penukaran cookie → token gateway Muse)
- Auto-approve persetujuan alat
- Sinkronisasi antar-perangkat
- Import cookie
- Group chat multi-akun
- Proxy per akun
- Scraping/pemantauan kuota

## Build dan update via GitHub Actions

Workflow `.github/workflows/build.yml` adalah kanal update resmi. Setiap push
ke `main` wajib memiliki secrets signing stabil
`KHARUIMUSE_KEYSTORE_B64`, `KHARUIMUSE_KEYSTORE_PASSWORD`,
`KHARUIMUSE_KEY_ALIAS`, dan `KHARUIMUSE_KEY_PASSWORD`; tanpa salah satunya
workflow gagal sebelum publish. Workflow menjalankan unit test, membangun
`assembleRelease`, memverifikasi fingerprint signer stabil, membuat
`update.json`, lalu menerbitkan `KharuiMuse.apk` + `update.json` ke Release
`build-terbaru`. APK debug tidak diterbitkan sebagai kanal update.

Aplikasi membaca `update.json` dari Release tersebut, membandingkan
`versionCode`, mengunduh APK setelah pengguna menyetujui, lalu memverifikasi
ukuran, SHA-256, package, versi, dan signer sebelum membuka installer
Android. Android tetap meminta konfirmasi pemasangan dan izin memasang
aplikasi dari KharuiMuse.

---

## v2.2 — Upgrade berdasarkan pola Muse Deck

Versi 2.2 (`versionCode 15`) mempertahankan fondasi KharuiMuse: 50 slot,
proses `:slotN`, data directory WebView terpisah, dan layar sesi native View.
Upgrade dari v1.8 memakai registry yang sama dengan field baru opsional,
sehingga daftar akun dan sesi WebView tidak dimigrasi ke profil baru.

Fitur yang ditambahkan:

- **Privasi halaman**: timezone/bahasa Auto/Custom/System, geolocation dan
  WebRTC diblokir, izin mikrofon/kamera per akun/host.
- **Status akun**: sudah/belum login dan terakhir aktif, tanpa membaca isi
  chat dan tanpa angka kuota karangan.
- **WireGuard global**: impor `.conf` full-tunnel dengan parser ketat, config
  terenkripsi Android KeyStore, satu IP keluar untuk semua akun, bukti IP
  berubah, monitor tunnel, leak test, dan fail-closed antar-proses.
- **Unduhan dalam aplikasi**: HTTP tidak lagi memakai DownloadManager sistem,
  sehingga unduhan tetap berada di rute aplikasi; tekan-lama media, riwayat
  unduhan, nama file asli, dan folder Pictures/Movies/Downloads/KharuiMuse.
- **Kenyamanan akun**: email autofill terenkripsi tanpa password, urutan akun,
  dan tidur/bangun akun tanpa menghapus sesi.
- **Operasional**: diagnostik teredaksi, cek update manual/opt-in, notifikasi
  event VPN opt-in, kunci PIN/biometrik, dan backup metadata terenkripsi
  passphrase tanpa cookie sesi atau isi `.conf`.

Yang sengaja tidak ada: group chat, broadcast, auto-approve, scraping kuota,
impor cookie, routing per akun, dan VLESS/SSH.

Catatan verifikasi: build dan unit test source disiapkan untuk GitHub Actions.
VPN nyata, consent Android, login, dan isolasi dua akun tetap harus diuji di
perangkat dengan file `.conf` pengguna.

## v2.3.0 — Refactor UI/navigasi (versionCode 18)

Refactor tampilan saja; seluruh fitur dan logika v2.2.2 dipertahankan
(50 akun, sesi native per slot, VPN WireGuard global fail-closed, privasi
halaman, unduhan, kunci aplikasi, backup, pembaruan, notifikasi VPN):

- **Bottom Navigation Material 3**: Beranda, Akun, Internet, Unduhan,
  Pengaturan; Privasi menjadi subhalaman Pengaturan dengan tombol back
  (tab Pengaturan tetap terpilih). TopAppBar konsisten per menu dan FAB
  "Tambah Akun" hanya tampil di menu Akun.
- **Beranda**: status VPN/profil/negara, IP publik yang sudah diketahui
  (tanpa request baru), ringkasan akun + terakhir aktif, shortcut Akun/
  Internet/Tes kebocoran/Tes IP Risk, dan peringatan fail-closed/direct.
- **State tidak hilang saat pindah menu**: root coordinator memegang
  state/dialog/launcher di luar NavHost; pola saveState/restoreState
  memulihkan scroll dan draft privasi tiap menu.
- **Izin mikrofon/kamera per akun** kini bisa dilihat, dibalik
  (izinkan/blokir), dan dicabut dari menu akun, tanpa mengubah kebijakan
  host yang sudah ada.
- **Unduhan** menampilkan slot, waktu, lokasi, dan ukuran (bila provider
  URI menyediakannya), dengan konfirmasi sebelum membersihkan riwayat.

- **Sinkronisasi Google Drive**: profil VPN disinkronkan dari folder bernama
  persis "KharuiMuse VPN" di Drive akun Google masing-masing pengguna
  (tanpa akun/folder bawaan). Satu file `.conf` per server, sidecar JSON
  opsional dengan basename sama (`name`/`country`/`timeZone`/`language`),
  file lain diabaikan. Otorisasi memakai Google Identity
  AuthorizationClient dengan scope `drive.readonly`; password Google tidak
  pernah diminta aplikasi dan access token hanya hidup di memori. Bila
  folder belum ada aplikasi menampilkan panduan membuatnya; bila lebih dari
  satu folder bernama sama pengguna memilih. Profil hasil sinkronisasi
  terikat binding akun+folder: mengganti akun/folder tidak mencampur atau
  menghapus profil manual maupun profil Drive binding lain. Config aktif
  yang berubah disambungkan ulang dengan bukti IP berubah dan rollback ke
  config sebelumnya bila gagal; profil aktif yang dihapus menghentikan
  tunnel tetap fail-closed. Sinkron otomatis saat aplikasi/menu Internet
  dibuka dan berkala 6 jam (WorkManager) bila toggle aktif; background
  tidak pernah memunculkan prompt consent.

  Batas distribusi OAuth: `drive.readonly` adalah restricted scope.
  Pemakaian pribadi/test user dapat berjalan selama aplikasi masih mode
  Testing di Google Cloud; distribusi publik luas memerlukan verifikasi
  OAuth Google (termasuk penilaian keamanan). Alternatif publik tanpa
  verifikasi restricted scope adalah Google Picker + `drive.file`, tetapi
  otomatisasinya lebih terbatas (pengguna memilih file/folder lewat
  Picker dan akses hanya ke file yang dipilih/dibuat aplikasi).


## v2.3.1 — Light theme saja (versionCode 19)

Seluruh UI manager Compose, layar kunci, chrome sesi native, dialog/menu
native, splash/window, serta status/navigation bar memakai palet terang
biru `#1D55B8`, slate `#465A78`, dan putih/off-white. Aplikasi tidak lagi
menyediakan skema gelap atau mengikuti dark mode sistem. Konten website
Muse di WebView tidak dipaksa berubah. Package, label, ikon, dan signer
standar tetap sama agar APK dapat dipasang menimpa v2.3.0/v2.2.2.


## v2.3.2 — Update otomatis GitHub (versionCode 20)

- Cek update otomatis berkala dan saat aplikasi dibuka (throttle 6 jam),
  dengan toggle cek/notifikasi di Pengaturan; default aktif.
- Dialog update menampilkan versi, ukuran, catatan rilis, tombol
  **Unduh & pasang**, **Lewati versi ini**, dan **Nanti**.
- Unduhan HTTPS dari GitHub dengan progress dan pembatalan; file sementara
  privat diverifikasi ukuran, SHA-256, package, versionCode, dan signer
  yang sama persis dengan aplikasi terpasang sebelum installer dibuka.
- Kanal Release `build-terbaru` berisi APK release stable-signed dan
  `update.json`; workflow fail-closed bila secrets signing belum terpasang.
