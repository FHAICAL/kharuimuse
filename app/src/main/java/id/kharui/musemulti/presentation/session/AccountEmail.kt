package id.kharui.musemulti.presentation.session

/**
 * Logika murni email akun: normalisasi, pengenalan host Muse, keputusan
 * autofill, dan script pengisian field login.
 *
 * Autofill HANYA mengisi field identifier (email/username/tel) yang masih
 * kosong di host Muse, dan tidak pernah menyentuh field kata sandi.
 */
object AccountEmail {

    private val localPartPattern = Regex("^[a-z0-9.!#\$%&'*+/=?^_`{|}~-]+$")
    private val domainLabelPattern = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?$")

    /**
     * Normalisasi alamat email: trim + huruf kecil. Mengembalikan `null`
     * bila bentuknya tidak masuk akal sebagai alamat email (tanpa tepat satu
     * '@', bagian lokal/domain kosong, domain tanpa titik, spasi, titik
     * berurutan, dsb.).
     */
    fun normalize(raw: String?): String? {
        val candidate = raw?.trim()?.lowercase().orEmpty()
        if (candidate.isEmpty() || candidate.length > 254) return null
        if (candidate.any { it.isWhitespace() }) return null
        val parts = candidate.split('@')
        if (parts.size != 2) return null
        val (local, domain) = parts
        if (local.isEmpty() || local.length > 64) return null
        if (local.startsWith('.') || local.endsWith('.') || ".." in local) return null
        if (!localPartPattern.matches(local)) return null
        if (domain.isEmpty() || domain.length > 253) return null
        if (domain.startsWith('.') || domain.endsWith('.') || ".." in domain) return null
        val labels = domain.split('.')
        if (labels.size < 2) return null
        if (labels.any { it.isEmpty() || it.length > 63 || !domainLabelPattern.matches(it) }) {
            return null
        }
        val topLevel = labels.last()
        if (topLevel.length < 2 || !topLevel.all { it.isLetter() }) return null
        return candidate
    }

    /**
     * True hanya untuk `muse.ai` dan subdomain-nya (mis. `www.muse.ai`).
     * Host peniru seperti `evilmuse.ai` atau `muse.ai.evil.example` ditolak.
     * Skema, port, path, dan titik di akhir host ditoleransi bila ikut terbawa.
     */
    fun isMuseHost(host: String?): Boolean {
        val normalized = normalizeHost(host) ?: return false
        return normalized == "muse.ai" || normalized.endsWith(".muse.ai")
    }

    /** Normalisasi host mentah (boleh berupa URL) menjadi hostname huruf kecil. */
    internal fun normalizeHost(host: String?): String? {
        var candidate = host?.trim()?.lowercase().orEmpty()
        if (candidate.isEmpty()) return null
        val schemeIndex = candidate.indexOf("://")
        if (schemeIndex >= 0) candidate = candidate.substring(schemeIndex + 3)
        candidate = candidate.substringBefore('/').substringBefore('?').substringBefore('#')
        if ('@' in candidate) candidate = candidate.substringAfterLast('@')
        candidate = candidate.substringBefore(':').trimEnd('.')
        if (candidate.isEmpty() || candidate.any { it.isWhitespace() }) return null
        return candidate
    }

    /**
     * Keputusan autofill: hanya bila fitur diaktifkan, akun/host tidak
     * diblokir, host adalah host Muse, dan [email] valid setelah normalisasi.
     */
    fun shouldAutofill(host: String?, email: String?, enabled: Boolean, blocked: Boolean): Boolean {
        if (!enabled || blocked) return false
        if (!isMuseHost(host)) return false
        return normalize(email) != null
    }

    /**
     * Varian [shouldAutofill] dengan daftar blokir: [blockedHosts] berisi
     * hostname (atau email) yang tidak boleh di-autofill.
     */
    fun shouldAutofill(
        host: String?,
        email: String?,
        enabled: Boolean,
        blockedHosts: Set<String>,
    ): Boolean {
        val normalizedHost = normalizeHost(host)
        val normalizedEmail = normalize(email)
        val blocked = blockedHosts.any { entry ->
            val normalizedEntry = entry.trim().lowercase()
            normalizedEntry == normalizedHost || normalizedEntry == normalizedEmail
        }
        return shouldAutofill(host, email, enabled, blocked)
    }

    /**
     * Script pengisian email ke field login yang masih kosong.
     *
     * Hanya field identifier yang dipertimbangkan: type email/tel/text,
     * autocomplete email/username/tel, atau name/id/placeholder yang memuat
     * email/username/tel. Field yang sudah berisi, nonaktif, read-only, atau
     * tersembunyi dilewati; hanya field pertama yang cocok yang diisi.
     * Nilai dipasang lewat setter native lalu event `input` dan `change`
     * (bubbling) di-dispatch agar framework halaman menyadarinya.
     *
     * Mengembalikan jumlah field yang diisi (0 atau 1) sebagai nilai script.
     * Email tidak valid menghasilkan script no-op yang mengembalikan 0.
     */
    fun autofillScript(email: String?): String {
        val normalized = normalize(email) ?: return "(function () { return 0; })();"
        val emailLiteral = PrivacyIsolation.jsString(normalized)
        return """
            (function () {
              'use strict';
              var EMAIL = $emailLiteral;
              var selector = [
                'input[type="email"]',
                'input[type="tel"]',
                'input[autocomplete="email"]',
                'input[autocomplete="username"]',
                'input[autocomplete="tel"]',
                'input[name*="email" i]',
                'input[id*="email" i]',
                'input[placeholder*="email" i]',
                'input[name*="username" i]',
                'input[id*="username" i]',
                'input[placeholder*="username" i]',
                'input[name*="tel" i]',
                'input[id*="tel" i]',
                'input[placeholder*="tel" i]'
              ].join(',');
              var allowedTypes = { '': true, 'text': true, 'email': true, 'tel': true };
              var fields;
              try { fields = document.querySelectorAll(selector); }
              catch (e) { return 0; }
              for (var i = 0; i < fields.length; i++) {
                var field = fields[i];
                var type = (field.getAttribute('type') || '').toLowerCase();
                if (!allowedTypes[type]) continue;
                if (field.disabled || field.readOnly) continue;
                if (field.value && field.value.trim() !== '') continue;
                try {
                  var style = window.getComputedStyle(field);
                  if (style.display === 'none' || style.visibility === 'hidden') continue;
                } catch (e) {}
                try {
                  var descriptor = Object.getOwnPropertyDescriptor(
                    window.HTMLInputElement.prototype, 'value'
                  );
                  if (descriptor && descriptor.set) descriptor.set.call(field, EMAIL);
                  else field.value = EMAIL;
                } catch (e) {
                  try { field.value = EMAIL; } catch (e2) { continue; }
                }
                try {
                  field.dispatchEvent(new Event('input', { bubbles: true }));
                } catch (e) {}
                try {
                  field.dispatchEvent(new Event('change', { bubbles: true }));
                } catch (e) {}
                return 1;
              }
              return 0;
            })();
        """.trimIndent()
    }
}
