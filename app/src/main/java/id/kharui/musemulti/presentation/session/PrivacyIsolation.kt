package id.kharui.musemulti.presentation.session

import id.kharui.musemulti.domain.model.EffectiveIsolation
import id.kharui.musemulti.domain.model.IsolationMode
import id.kharui.musemulti.domain.model.IsolationSettings
import java.util.TimeZone

/**
 * Logika murni isolasi privasi sesi WebView: sanitasi zona waktu/bahasa,
 * penentuan nilai efektif per mode, dan pembuatan script document-start.
 *
 * Prinsip:
 * - Mode AUTO tidak pernah membocorkan zona waktu/bahasa sistem: bila profil
 *   akun tidak menyediakan nilai, dipakai bawaan netral Asia/Singapore/en-SG.
 * - Script SELALU memblokir geolocation dan RTCPeerConnection (dua jalur
 *   kebocoran lokasi/IP yang paling umum), apa pun modenya.
 * - Script TIDAK men-spoof perangkat keras/layar (screen, hardwareConcurrency,
 *   deviceMemory, dsb.) — itu di luar cakupan dan mudah terdeteksi tidak
 *   konsisten.
 * - Semua string yang disisipkan ke script di-escape sebagai literal JS.
 */
object PrivacyIsolation {

    /** Bawaan netral mode AUTO bila profil tidak punya nilai. */
    const val DEFAULT_TIME_ZONE = "Asia/Singapore"
    const val DEFAULT_LANGUAGE = "en-SG"

    private val knownTimeZones: Set<String> by lazy {
        TimeZone.getAvailableIDs().toHashSet()
    }

    // Tag bahasa BCP-47 sederhana: subtag utama 2-3 huruf, diikuti subtag
    // alfanumerik 2-8 karakter yang dipisah tanda hubung.
    private val languagePattern = Regex("^[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*$")

    /**
     * Kembalikan [value] bila ia nama zona waktu yang dikenal platform
     * (mis. "Asia/Singapore", "UTC", "Etc/UTC"); selain itu [fallback]
     * (yang juga divalidasi, dan bila ikut tidak valid dipakai "UTC").
     */
    fun sanitizeTimeZone(value: String?, fallback: String = "UTC"): String {
        val candidate = value?.trim().orEmpty()
        if (candidate.isNotEmpty() && candidate in knownTimeZones) return candidate
        val safeFallback = fallback.trim()
        return if (safeFallback in knownTimeZones) safeFallback else "UTC"
    }

    /**
     * Kembalikan [value] yang dinormalisasi (bahasa huruf kecil, wilayah
     * huruf besar, aksara Titlecase, mis. "EN-sg" -> "en-SG") bila ia tag
     * BCP-47 yang masuk akal; selain itu [fallback] (divalidasi juga, dan
     * bila ikut tidak valid dipakai "en-US").
     */
    fun sanitizeLanguage(value: String?, fallback: String = "en-US"): String {
        normalizeLanguage(value)?.let { return it }
        return normalizeLanguage(fallback) ?: "en-US"
    }

    private fun normalizeLanguage(value: String?): String? {
        val candidate = value?.trim().orEmpty()
        if (candidate.length > 35 || !languagePattern.matches(candidate)) return null
        return candidate.split('-').mapIndexed { index, subtag ->
            when {
                index == 0 -> subtag.lowercase()
                subtag.length == 2 && subtag.all { it.isLetter() } -> subtag.uppercase()
                subtag.length == 4 && subtag.all { it.isLetter() } ->
                    subtag.lowercase().replaceFirstChar { it.uppercase() }
                else -> subtag.lowercase()
            }
        }.joinToString("-")
    }

    /**
     * Tentukan nilai efektif dari [settings] dan nilai profil akun.
     *
     * - AUTO: nilai profil (tersanitasi) bila ada, selain itu bawaan netral
     *   [DEFAULT_TIME_ZONE]/[DEFAULT_LANGUAGE] — bukan nilai sistem.
     * - CUSTOM: nilai kustom tersanitasi (fallback sanitasi bawaan).
     * - SYSTEM: `null` (tidak di-spoof).
     */
    fun effective(
        settings: IsolationSettings,
        profileTimeZone: String?,
        profileLanguage: String?,
    ): EffectiveIsolation {
        val timeZone = when (settings.timeZoneMode) {
            IsolationMode.AUTO ->
                if (profileTimeZone.isNullOrBlank()) DEFAULT_TIME_ZONE
                else sanitizeTimeZone(profileTimeZone, DEFAULT_TIME_ZONE)
            IsolationMode.CUSTOM -> sanitizeTimeZone(settings.customTimeZone)
            IsolationMode.SYSTEM -> null
        }
        val language = when (settings.languageMode) {
            IsolationMode.AUTO ->
                if (profileLanguage.isNullOrBlank()) DEFAULT_LANGUAGE
                else sanitizeLanguage(profileLanguage, DEFAULT_LANGUAGE)
            IsolationMode.CUSTOM -> sanitizeLanguage(settings.customLanguage)
            IsolationMode.SYSTEM -> null
        }
        return EffectiveIsolation(timeZone = timeZone, language = language)
    }

    /**
     * Script document-start untuk [effective].
     *
     * Bila zona waktu efektif tidak null: `Intl.DateTimeFormat` tanpa opsi
     * timeZone eksplisit memakai zona itu (sehingga `resolvedOptions()`
     * melaporkannya), dan `Date.prototype.getTimezoneOffset` dihitung dari
     * zona itu. Bila bahasa efektif tidak null: `navigator.language` dan
     * `navigator.languages` melaporkan bahasa itu.
     *
     * Geolocation dan RTCPeerConnection selalu diblokir, termasuk saat kedua
     * nilai efektif null (mode SYSTEM penuh). Setiap blok dibungkus try/catch
     * agar kegagalan satu override tidak merusak halaman maupun blok lain.
     */
    fun script(effective: EffectiveIsolation): String {
        val timeZoneLiteral = effective.timeZone?.let { jsString(it) } ?: "null"
        val languageLiteral = effective.language?.let { jsString(it) } ?: "null"
        return """
            (function () {
              'use strict';
              var TZ = $timeZoneLiteral;
              var LANG = $languageLiteral;
              var root = (typeof window !== 'undefined') ? window : globalThis;
              var store = {};
              try {
                store = root.__kharuiPrivacy || (root.__kharuiPrivacy = {});
              } catch (e) { store = {}; }
              if (!store.originals) {
                store.originals = {
                  dateTimeFormat: (typeof Intl !== 'undefined') ? Intl.DateTimeFormat : null,
                  resolvedOptions: (typeof Intl !== 'undefined' && Intl.DateTimeFormat)
                    ? Intl.DateTimeFormat.prototype.resolvedOptions : null,
                  getTimezoneOffset: Date.prototype.getTimezoneOffset
                };
              }
              var OriginalDateTimeFormat = store.originals.dateTimeFormat;

              if (TZ && OriginalDateTimeFormat) {
                try {
                  var offsetFor = function (date) {
                    var parts = new OriginalDateTimeFormat('en-US', {
                      timeZone: TZ, hour12: false,
                      year: 'numeric', month: '2-digit', day: '2-digit',
                      hour: '2-digit', minute: '2-digit', second: '2-digit'
                    }).formatToParts(date);
                    var fields = {};
                    for (var i = 0; i < parts.length; i++) {
                      fields[parts[i].type] = parts[i].value;
                    }
                    var hour = parseInt(fields.hour, 10) % 24;
                    var asUtc = Date.UTC(
                      parseInt(fields.year, 10),
                      parseInt(fields.month, 10) - 1,
                      parseInt(fields.day, 10),
                      hour,
                      parseInt(fields.minute, 10),
                      parseInt(fields.second, 10)
                    );
                    var diffMinutes = Math.round(
                      (asUtc - Math.floor(date.getTime() / 1000) * 1000) / 60000
                    );
                    return -diffMinutes;
                  };
                  var originalOffset = store.originals.getTimezoneOffset;
                  Date.prototype.getTimezoneOffset = function () {
                    if (isNaN(this.getTime())) return NaN;
                    try { return offsetFor(this); }
                    catch (e) { return originalOffset.call(this); }
                  };
                } catch (e) {}

                try {
                  var KharuiDateTimeFormat = function (locales, options) {
                    var opts = {};
                    if (options) {
                      for (var key in options) { opts[key] = options[key]; }
                    }
                    if (opts.timeZone === undefined) opts.timeZone = TZ;
                    var effectiveLocales = (locales === undefined && LANG) ? LANG : locales;
                    return new OriginalDateTimeFormat(effectiveLocales, opts);
                  };
                  KharuiDateTimeFormat.prototype = OriginalDateTimeFormat.prototype;
                  if (OriginalDateTimeFormat.supportedLocalesOf) {
                    KharuiDateTimeFormat.supportedLocalesOf = function (locales, options) {
                      return OriginalDateTimeFormat.supportedLocalesOf(locales, options);
                    };
                  }
                  try {
                    Object.defineProperty(Intl, 'DateTimeFormat', {
                      value: KharuiDateTimeFormat, writable: true, configurable: true
                    });
                  } catch (e) { Intl.DateTimeFormat = KharuiDateTimeFormat; }

                  var originalResolved = store.originals.resolvedOptions;
                  if (originalResolved) {
                    OriginalDateTimeFormat.prototype.resolvedOptions = function () {
                      var resolved = originalResolved.call(this);
                      try {
                        if (!resolved.timeZone) resolved.timeZone = TZ;
                      } catch (e) {}
                      return resolved;
                    };
                  }
                } catch (e) {}
              }

              if (LANG) {
                try {
                  var languageGetter = function () { return LANG; };
                  var languagesGetter = function () { return Object.freeze([LANG]); };
                  try {
                    Object.defineProperty(root.navigator, 'language', {
                      get: languageGetter, configurable: true
                    });
                    Object.defineProperty(root.navigator, 'languages', {
                      get: languagesGetter, configurable: true
                    });
                  } catch (e) {
                    if (typeof Navigator !== 'undefined') {
                      Object.defineProperty(Navigator.prototype, 'language', {
                        get: languageGetter, configurable: true
                      });
                      Object.defineProperty(Navigator.prototype, 'languages', {
                        get: languagesGetter, configurable: true
                      });
                    }
                  }
                } catch (e) {}
              }

              try {
                var geoError = {
                  code: 1,
                  message: 'Geolocation permission denied',
                  PERMISSION_DENIED: 1,
                  POSITION_UNAVAILABLE: 2,
                  TIMEOUT: 3
                };
                var notifyDenied = function (errorCallback) {
                  if (typeof errorCallback !== 'function') return;
                  var deliver = function () {
                    try { errorCallback(geoError); } catch (e) {}
                  };
                  if (typeof queueMicrotask === 'function') queueMicrotask(deliver);
                  else setTimeout(deliver, 0);
                };
                var blockedGetCurrentPosition = function (success, error) {
                  notifyDenied(error);
                };
                var blockedWatchPosition = function (success, error) {
                  notifyDenied(error);
                  store.watchId = (store.watchId || 0) + 1;
                  return store.watchId;
                };
                if (root.navigator && root.navigator.geolocation) {
                  var geo = root.navigator.geolocation;
                  try {
                    Object.defineProperty(geo, 'getCurrentPosition', {
                      value: blockedGetCurrentPosition, writable: true, configurable: true
                    });
                    Object.defineProperty(geo, 'watchPosition', {
                      value: blockedWatchPosition, writable: true, configurable: true
                    });
                  } catch (e) {
                    geo.getCurrentPosition = blockedGetCurrentPosition;
                    geo.watchPosition = blockedWatchPosition;
                  }
                  try {
                    if (typeof Geolocation !== 'undefined') {
                      Geolocation.prototype.getCurrentPosition = blockedGetCurrentPosition;
                      Geolocation.prototype.watchPosition = blockedWatchPosition;
                    }
                  } catch (e) {}
                }
              } catch (e) {}

              try {
                var BlockedRTCPeerConnection = function () {
                  if (typeof DOMException === 'function') {
                    throw new DOMException('RTCPeerConnection is blocked', 'NotAllowedError');
                  }
                  throw new Error('RTCPeerConnection is blocked');
                };
                try {
                  Object.defineProperty(root, 'RTCPeerConnection', {
                    value: BlockedRTCPeerConnection, writable: false, configurable: false
                  });
                } catch (e) { try { root.RTCPeerConnection = BlockedRTCPeerConnection; } catch (e2) {} }
                try {
                  Object.defineProperty(root, 'webkitRTCPeerConnection', {
                    value: BlockedRTCPeerConnection, writable: false, configurable: false
                  });
                } catch (e) { try { root.webkitRTCPeerConnection = BlockedRTCPeerConnection; } catch (e2) {} }
              } catch (e) {}
            })();
        """.trimIndent()
    }

    /** Escape [value] menjadi literal string JS berpetik tunggal yang aman. */
    internal fun jsString(value: String): String {
        val builder = StringBuilder(value.length + 2)
        builder.append('\'')
        for (ch in value) {
            when (ch) {
                '\\' -> builder.append("\\\\")
                '\'' -> builder.append("\\'")
                '"' -> builder.append("\\\"")
                '\n' -> builder.append("\\n")
                '\r' -> builder.append("\\r")
                '\t' -> builder.append("\\t")
                '<' -> builder.append("\\u003c")
                '>' -> builder.append("\\u003e")
                '&' -> builder.append("\\u0026")
                '\u2028' -> builder.append("\\u2028")
                '\u2029' -> builder.append("\\u2029")
                else -> {
                    if (ch.code < 0x20) {
                        builder.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        builder.append(ch)
                    }
                }
            }
        }
        builder.append('\'')
        return builder.toString()
    }
}
