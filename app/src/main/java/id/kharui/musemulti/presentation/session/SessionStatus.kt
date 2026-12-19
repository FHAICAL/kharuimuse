package id.kharui.musemulti.presentation.session

/** Status sesi akun sebagaimana terdeteksi dari URL/sinyal halaman. */
enum class AccountSessionStatus {
    UNKNOWN,
    SIGNED_IN,
    SIGNED_OUT,
}

/**
 * Deteksi status sesi tanpa membaca isi halaman.
 *
 * [probeScript] hanya memeriksa keberadaan elemen lewat selector boolean —
 * ia tidak membaca teks, nilai field, atau konten apa pun — dan
 * mengembalikan string "email,password,signin,composer" berisi 0/1.
 * Hasil probe diurai pemanggil lalu diteruskan ke [fromSignals].
 */
object SessionStatusDetector {

    private val signedOutSegments = setOf(
        "login", "signin", "sign-in", "signup", "sign-up",
        "auth", "oauth", "register",
    )

    /**
     * Status dari URL halaman saat ini.
     *
     * Host non-Muse, URL kosong/rusak, dan root muse.ai (yang bisa berarti
     * apa saja sebelum redirect selesai) menghasilkan
     * [AccountSessionStatus.UNKNOWN]. Path autentikasi menghasilkan
     * [AccountSessionStatus.SIGNED_OUT]; path aplikasi lain di host Muse
     * menghasilkan [AccountSessionStatus.SIGNED_IN].
     */
    fun fromUrl(url: String?): AccountSessionStatus {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return AccountSessionStatus.UNKNOWN

        val withoutScheme = raw.substringAfter("://", raw)
        val host = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        if (!AccountEmail.isMuseHost(host)) return AccountSessionStatus.UNKNOWN

        val pathAndFragment = withoutScheme.substringAfter('/', "")
        val path = pathAndFragment.substringBefore('?').substringBefore('#')
        val fragment = pathAndFragment.substringAfter('#', "")
        val segments = (path.split('/') + fragment.split('/'))
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }

        if (segments.isEmpty()) return AccountSessionStatus.UNKNOWN
        if (segments.any { it in signedOutSegments }) return AccountSessionStatus.SIGNED_OUT
        return AccountSessionStatus.SIGNED_IN
    }

    /**
     * Status dari sinyal keberadaan elemen di halaman.
     *
     * Composer adalah sinyal terkuat bahwa pengguna sudah masuk. Kombinasi
     * field email/kata sandi dengan aksi masuk (atau keduanya sekaligus)
     * berarti halaman login. Sinyal tunggal yang ambigu (hanya field email
     * atau hanya field kata sandi, yang juga muncul di halaman pengaturan)
     * menghasilkan [AccountSessionStatus.UNKNOWN].
     */
    fun fromSignals(
        hasEmailInput: Boolean,
        hasPasswordInput: Boolean,
        hasSignInAction: Boolean,
        hasComposer: Boolean,
    ): AccountSessionStatus {
        if (hasComposer) return AccountSessionStatus.SIGNED_IN
        if (hasEmailInput && hasPasswordInput) return AccountSessionStatus.SIGNED_OUT
        if (hasPasswordInput && hasSignInAction) return AccountSessionStatus.SIGNED_OUT
        if (hasEmailInput && hasSignInAction) return AccountSessionStatus.SIGNED_OUT
        if (hasSignInAction) return AccountSessionStatus.SIGNED_OUT
        return AccountSessionStatus.UNKNOWN
    }

    /**
     * Script probe boolean. Mengembalikan string
     * "email,password,signin,composer" dengan tiap posisi 0 atau 1,
     * mis. "1,1,1,0" untuk halaman login dan "0,0,0,1" untuk halaman chat.
     * Hanya keberadaan elemen yang terlihat yang diperiksa.
     */
    fun probeScript(): String = """
        (function () {
          'use strict';
          var visible = function (el) {
            try {
              var style = window.getComputedStyle(el);
              if (style.display === 'none' || style.visibility === 'hidden') return false;
              return el.getClientRects().length > 0;
            } catch (e) { return false; }
          };
          var anyVisible = function (selector) {
            try {
              var nodes = document.querySelectorAll(selector);
              for (var i = 0; i < nodes.length; i++) {
                if (visible(nodes[i])) return 1;
              }
            } catch (e) {}
            return 0;
          };
          var email = anyVisible([
            'input[type="email"]',
            'input[autocomplete="email"]',
            'input[autocomplete="username"]',
            'input[name*="email" i]',
            'input[id*="email" i]',
            'input[placeholder*="email" i]'
          ].join(','));
          var password = anyVisible([
            'input[type="password"]',
            'input[autocomplete="current-password"]',
            'input[autocomplete="new-password"]'
          ].join(','));
          var signin = anyVisible([
            'a[href*="/login" i]',
            'a[href*="/signin" i]',
            'a[href*="/sign-in" i]',
            'form[action*="login" i]',
            '[aria-label*="sign in" i]',
            '[aria-label*="log in" i]',
            '[data-testid*="sign-in" i]',
            '[data-testid*="login" i]'
          ].join(','));
          var composer = anyVisible([
            'textarea:not([readonly])',
            '[contenteditable="true"]',
            '[data-testid*="composer" i]',
            '[aria-label*="message" i]'
          ].join(','));
          return [email, password, signin, composer].join(',');
        })();
    """.trimIndent()
}
