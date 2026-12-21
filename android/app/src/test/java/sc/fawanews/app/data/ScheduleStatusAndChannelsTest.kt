package sc.fawanews.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class ScheduleStatusAndChannelsTest {

    @Test
    fun parsesSiteTimezoneFromHomepageBanner() {
        assertEquals(
            ZoneOffset.ofHours(1),
            parseSiteZone("<button>Press to Refresh The Schedule (GMT+1)</button>"),
        )
        assertEquals(
            ZoneOffset.UTC,
            parseSiteZone("<span>Schedule (GMT)</span>"),
        )
        assertEquals(
            ZoneOffset.ofHours(-5),
            parseSiteZone("<span>Schedule (UTC-5)</span>"),
        )
        assertEquals(
            ZoneId.of("Europe/London"),
            parseSiteZone("<div>No timezone text</div>"),
        )
    }

    @Test
    fun classifiesLiveAndComingSoonWithSiteTimezoneAndMidnightRollover() {
        val html = """
            <html><body>
            <button>Press to Refresh The Schedule (GMT+1)</button>
            <div class="user-item --active">
                <a href="started.html"><div class="user-item__name">Darts PDC World Championship</div></a>
                <div class="user-item__playing">Darts 13:40</b></div>
            </div>
            <div class="user-item --active">
                <a href="upcoming.html"><div class="user-item__name">Rio Ave vs Benfica</div></a>
                <div class="user-item__playing">Portugal Primeira Liga 18:45</b></div>
            </div>
            <div class="user-item --active">
                <a href="overnight.html"><div class="user-item__name">Saints vs Falcons</div></a>
                <div class="user-item__playing">NFL American Football 01:15</b></div>
            </div>
            <div class="user-item --active">
                <a href="news.html"><div class="user-item__name">Transfer Deadline Update</div></a>
            </div>
            </body></html>
        """.trimIndent()

        // 16:40 UTC == 17:40 GMT+1 == 11:40 AM EST
        val now = Instant.parse("2026-12-21T16:40:00Z")
        val ny = ZoneId.of("America/New_York")
        val items = FawaRepository.parseSchedule(html, now = now, localZone = ny)

        val started = items.first { it.id == "started.html" }
        assertEquals(EventStatus.LIVE, started.status)
        assertEquals("7:40 AM", started.localTimeLabel)

        val upcoming = items.first { it.id == "upcoming.html" }
        assertEquals(EventStatus.COMING_SOON, upcoming.status)
        assertEquals("12:45 PM", upcoming.localTimeLabel)
        assertNotNull(upcoming.kickoffEpochMillis)

        val overnight = items.first { it.id == "overnight.html" }
        assertEquals(EventStatus.COMING_SOON, overnight.status)
        assertEquals("7:15 PM", overnight.localTimeLabel)

        val news = items.first { it.id == "news.html" }
        assertEquals(EventStatus.NEWS, news.status)
        assertFalse(news.isLive)
    }

    @Test
    fun mergesSiblingMatchupChannelsButKeepsDistinctTablesSeparate() {
        val raw = listOf(
            ScheduleItem("ch1.html", "Saints vs Falcons --- CH 1", "NFL 01:15", null, "ch1.html", true),
            ScheduleItem("ch2.html", "Saints vs Falcons --- CH 2", "NFL 01:15", null, "ch2.html", true),
            ScheduleItem("es.html", "Saints vs Falcons --- ES", "NFL 01:15", null, "es.html", true),
            ScheduleItem("t1.html", "Snooker Championship --- Table 1", "Snooker 12:00", null, "t1.html", true),
            ScheduleItem("t2.html", "Snooker Championship --- Table 2", "Snooker 12:00", null, "t2.html", true),
            ScheduleItem("hr1.html", "Horse Racing --- CH 1", "Horse Racing 12:00", null, "hr1.html", true),
            ScheduleItem("hr2.html", "Horse Racing --- CH 2", "Horse Racing 12:00", null, "hr2.html", true),
        )

        val merged = mergeMatchupChannels(raw)
        assertEquals(5, merged.size)

        val nfl = merged.first { it.id == "ch1.html" }
        assertEquals("Saints vs Falcons", nfl.displayTitle())
        assertEquals("3 CH", nfl.channelBadge)
        assertEquals(listOf("ch1.html", "ch2.html", "es.html"), nfl.allChannelPages.map { it.pagePath })
        assertEquals(listOf("CH 1", "CH 2", "ES"), nfl.allChannelPages.map { it.label })

        // Tables & Horse Racing channels stay distinct
        assertEquals(2, merged.count { it.title.startsWith("Snooker") })
        assertEquals(2, merged.count { it.title.startsWith("Horse Racing") })
    }

    @Test
    fun formatsCountdownsCleanly() {
        val now = 1_000_000L
        assertNull(formatCountdown(now - 5_000L, now))
        assertEquals("Starting soon", formatCountdown(now + 30_000L, now))
        assertEquals("In 25m", formatCountdown(now + 25 * 60_000L, now))
        assertEquals("In 1h 15m", formatCountdown(now + 75 * 60_000L, now))
        assertEquals("1h 15m 05s", formatDetailedCountdown(now + (75 * 60 + 5) * 1000L, now))
    }

    @Test
    fun extractsModernJsDomAndIframeStreams() {
        val html = """
            <html><body>
            <script>
                const a1 = "//cdn.example/hls/";
                let a2 = "match42.m3u8";
                const feeds = [a1 + a2];
                var p = new Artplayer({ url: feeds[0] });
                document.write('<video src="https://backup.example/live/alt.m3u8"></video>');
            </script>
            <video><source src="https://dom.example/stream.mpd" /></video>
            <iframe src="https://player.example/embed/game1"></iframe>
            <iframe src="https://platform.twitter.com/widgets/tweet_button.html"></iframe>
            <script src="http://www.fawanews.sc/channels/ch1.js"></script>
            <script src="http://www.fawanews.sc/assets/js/libs.min.js"></script>
            </body></html>
        """.trimIndent()

        val urls = FawaRepository.parseVideoUrls(html, "http://www.fawanews.sc/game.html")
        assertTrue(urls.contains("http://cdn.example/hls/match42.m3u8"))
        assertTrue(urls.contains("https://backup.example/live/alt.m3u8"))
        assertTrue(urls.contains("https://dom.example/stream.mpd"))

        val iframes = FawaRepository.extractPlayerIframeUrls(html, "http://www.fawanews.sc/game.html")
        assertEquals(listOf("https://player.example/embed/game1"), iframes)

        val scripts = FawaRepository.extractCandidateScriptUrls(html, "http://www.fawanews.sc/game.html")
        assertEquals(listOf("http://www.fawanews.sc/channels/ch1.js"), scripts)
    }

    @Test
    fun streamHeadersRespectRefererAndOriginToggle() {
        val withOrigin = StreamRequestHeaders.forSource("http://www.fawanews.sc/Match.html", includeOrigin = true)
        assertEquals("http://www.fawanews.sc/Match.html", withOrigin["Referer"])
        assertEquals("http://www.fawanews.sc", withOrigin["Origin"])

        val noOrigin = StreamRequestHeaders.forSource("https://embed.example/live.html", includeOrigin = false)
        assertEquals("https://embed.example/live.html", noOrigin["Referer"])
        assertNull(noOrigin["Origin"])

        val bare = StreamRequestHeaders.forSource("", includeOrigin = false)
        assertNull(bare["Referer"])
        assertNull(bare["Origin"])
    }
}
