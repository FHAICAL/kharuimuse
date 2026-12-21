package id.kharui.musemulti

import id.kharui.musemulti.data.route.IpRiskCache
import id.kharui.musemulti.data.route.IpRiskParser
import id.kharui.musemulti.data.route.IpRiskReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IpRiskParserTest {

    @Test
    fun `parse skor tinggi dan field snapshot`() {
        val report = IpRiskParser.parse(
            html = """
                <html><head><title>203.0.113.8 IP Reputation Check: 92/100 · Residential | IPRisk</title></head>
                <body>
                  <h2>Executive finding</h2><h3>Clean reputation</h3>
                  <p>Checked 2026-12-21 01:00:00 Score scale 0-100 Data coverage 16 data sources</p>
                  <h3>Needs attention 0</h3>
                  <h3>Key passed checks 9</h3>
                  <table>
                    <tr><td>IP Address</td><td><strong>203.0.113.8</strong></td></tr>
                    <tr><td>Reputation Score</td><td><strong>92/100</strong></td></tr>
                    <tr><td>Cleanliness Level</td><td>Clean</td></tr>
                    <tr><td>IP Type</td><td>Residential</td></tr>
                    <tr><td>Country</td><td>Singapore</td></tr>
                    <tr><td>City estimate</td><td>Singapore</td></tr>
                    <tr><td>ISP</td><td>Example ISP</td></tr>
                    <tr><td>ASN</td><td>AS64500</td></tr>
                    <tr><td>Proxy/VPN</td><td>No</td></tr>
                    <tr><td>Proxy Type</td><td>None</td></tr>
                    <tr><td>Datacenter IP</td><td>No</td></tr>
                    <tr><td>Last Checked</td><td>2026-12-21 01:00:00</td></tr>
                  </table>
                </body></html>
            """.trimIndent(),
            requestedIp = "203.0.113.8",
            reportUrl = "https://iprisk.top/ip/203.0.113.8?lang=en",
            fetchedAtEpochMs = 1_000L,
        )!!

        assertEquals(92, report.score)
        assertEquals("Reputasi tinggi", report.healthLabel)
        assertEquals("Clean", report.verdict)
        assertEquals(16, report.coverageSources)
        assertEquals("Residential", report.ipType)
        assertEquals("Singapore", report.country)
        assertEquals("AS64500", report.asn)
        assertEquals("No", report.proxyVpn)
        assertEquals("No", report.datacenter)
        assertEquals(0, report.needsAttentionCount)
        assertTrue(report.attentionSignals.isEmpty())
        assertEquals(9, report.passedChecksCount)
        assertFalse(report.isStale(report.checkedAtEpochMs!! + 60_000L))
    }

    @Test
    fun `parse skor datacenter rendah dan sinyal perhatian`() {
        val report = IpRiskParser.parse(
            html = """
                <html><head><title>198.51.100.7 IP Reputation Check: 45/100 · Datacenter / Hosting | IPRisk</title></head>
                <body>
                  <p>01 · Executive finding</p><h2>Multiple risk signals</h2>
                  <p>Checked2026-12-18 08:24:21 Score scale0–100 Data coverage16 data sources</p>
                  <h3>Needs attention3</h3>
                  <div><strong>IP Type</strong>Cloud/VPS Datacenter (EXAMPLE) <strong>15 / 40</strong></div>
                  <div><strong>proxycheck Risk</strong>Review(Risk=33) <strong>3 / 5</strong></div>
                  <div><strong>Port Exposure</strong>Indexed; no high-risk exposure observed <strong>1 / 2</strong></div>
                  <h3>Key passed checks6</h3>
                  <table>
                    <tr><td>IP Address</td><td>198.51.100.7</td></tr>
                    <tr><td>Reputation Score</td><td>45/100</td></tr>
                    <tr><td>Cleanliness Level</td><td>Multiple signals</td></tr>
                    <tr><td>IP Type</td><td>Datacenter / Hosting</td></tr>
                    <tr><td>Country</td><td>Singapore</td></tr>
                    <tr><td>City estimate</td><td>Singapore · Low confidence</td></tr>
                    <tr><td>ISP</td><td>Example Cloud</td></tr>
                    <tr><td>ASN</td><td>AS64501</td></tr>
                    <tr><td>Proxy/VPN</td><td>Yes</td></tr>
                    <tr><td>Datacenter IP</td><td>Yes</td></tr>
                    <tr><td>Last Checked</td><td>2026-12-18 08:24:21</td></tr>
                  </table>
                </body></html>
            """.trimIndent(),
            requestedIp = "198.51.100.7",
            reportUrl = "https://iprisk.top/ip/198.51.100.7?lang=en",
            fetchedAtEpochMs = 2_000L,
        )!!

        assertEquals(45, report.score)
        assertEquals("Beberapa sinyal risiko", report.healthLabel)
        assertEquals(3, report.needsAttentionCount)
        assertEquals(3, report.attentionSignals.size)
        assertTrue(report.attentionSignals[0].startsWith("IP Type:"))
        assertTrue(report.attentionSignals[1].startsWith("proxycheck Risk:"))
        assertEquals("Yes", report.datacenter)
        assertTrue(report.isStale(report.checkedAtEpochMs!! + 25L * 60L * 60L * 1_000L))
    }

    @Test
    fun `field hilang tidak dikarang dan skor dari title tetap terbaca`() {
        val report = IpRiskParser.parse(
            html = """
                <html><head><title>2001:db8::1 IP Reputation Check: 71/100 · Business | IPRisk</title></head>
                <body><p>Checked 2026-12-21 00:00:00</p></body></html>
            """.trimIndent(),
            requestedIp = "2001:db8::1",
            reportUrl = "https://iprisk.top/ip/2001:db8::1?lang=en",
            fetchedAtEpochMs = 3_000L,
        )!!

        assertEquals(71, report.score)
        assertEquals("Business", report.ipType)
        assertNull(report.country)
        assertNull(report.isp)
        assertNull(report.proxyVpn)
        assertNull(report.needsAttentionCount)
    }

    @Test
    fun `snapshot ip berbeda atau tanpa skor ditolak`() {
        assertNull(
            IpRiskParser.parse(
                html = "<table><tr><td>IP Address</td><td>203.0.113.9</td></tr>" +
                    "<tr><td>Reputation Score</td><td>90/100</td></tr></table>",
                requestedIp = "203.0.113.8",
                reportUrl = "https://iprisk.top/ip/203.0.113.8?lang=en",
                fetchedAtEpochMs = 4_000L,
            ),
        )
        assertNull(
            IpRiskParser.parse(
                html = "<html><body>Score unavailable</body></html>",
                requestedIp = "203.0.113.8",
                reportUrl = "https://iprisk.top/ip/203.0.113.8?lang=en",
                fetchedAtEpochMs = 4_000L,
            ),
        )
    }

    @Test
    fun `cache menghormati ttl dan jeda refresh`() {
        val cache = IpRiskCache(ttlMs = 30_000L, minRefreshMs = 60_000L)
        val report = IpRiskReport(
            ip = "203.0.113.8",
            score = 90,
            verdict = "Clean",
            checkedAtText = null,
            checkedAtEpochMs = null,
            coverageSources = 16,
            ipType = null,
            country = null,
            city = null,
            isp = null,
            asn = null,
            proxyVpn = null,
            proxyType = null,
            datacenter = null,
            needsAttentionCount = 0,
            attentionSignals = emptyList(),
            passedChecksCount = null,
            reportUrl = "https://iprisk.top/ip/203.0.113.8?lang=en",
            fetchedAtEpochMs = 100_000L,
        )
        cache.put(report)

        assertEquals(report, cache.get(report.ip, forceRefresh = false, nowEpochMs = 120_000L)?.report)
        assertTrue(cache.get(report.ip, forceRefresh = true, nowEpochMs = 120_000L)!!.refreshTooSoon)
        assertNull(cache.get(report.ip, forceRefresh = false, nowEpochMs = 131_000L))
        assertNull(cache.get(report.ip, forceRefresh = true, nowEpochMs = 161_000L))
    }
}
