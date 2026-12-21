package sc.fawanews.app.data

import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val timeSuffix = Regex("""\s+\d{1,2}:\d{2}$""")
private val clockPattern = Regex("""(\d{1,2}):(\d{2})""")
private val channelTagRegex = Regex(
    """\s*(?:[-–—]{2,}\s*|[-–—]+\s+)(.+?)\s*$""",
    RegexOption.IGNORE_CASE,
)
private val mergeableChannelRegex = Regex(
    """^(?:ch\s*\d+|channel\s*\d+|hd\s*\d*|eng(?:lish)?|es|esp(?:anol|añol)?|fr|de|it|pt|ar|nl|tr|link\s*\d+|stream\s*\d+|feed\s*\d+|backup\s*\d*)$""",
    RegexOption.IGNORE_CASE,
)
private val siteTimezoneRegex = Regex("""\b(?:GMT|UTC)\s*([+-]\s*\d{1,2})?\b""", RegexOption.IGNORE_CASE)

/** Streams often start 5–10 minutes before kickoff, so treat <= 5m before kickoff as live-ready. */
const val COMING_SOON_LEAD_MINUTES = 5L

fun ScheduleItem.leagueLabel(): String {
    val sub = subtitle ?: return "Other"
    return timeSuffix.replace(sub, "").trim().ifBlank { "Other" }
}

/** Extracts a clean display title without trailing `--- CH 1` or `--- ENG` noise. */
fun ScheduleItem.displayTitle(): String {
    val cleaned = channelTagRegex.replace(title, "").trim()
    return cleaned.ifBlank { title.trim() }
}

/** Extracts the trailing tag like `CH 1`, `ENG`, `Table 1`, or null if none. */
fun extractChannelTag(title: String): String? {
    val match = channelTagRegex.find(title) ?: return null
    return match.groupValues[1].trim().takeIf { it.isNotBlank() }
}

/** True when the tag is a duplicate broadcast feed (CH 1 / CH 2 / ENG / ES), not a distinct table/court. */
fun isMergeableChannelTag(tag: String?): Boolean {
    if (tag.isNullOrBlank()) return false
    return mergeableChannelRegex.matches(tag.trim())
}

/**
 * Parses a site schedule timezone note such as `(GMT+1)` or `(UTC-5)` from the homepage HTML.
 * Falls back to `Europe/London` when no explicit offset is declared.
 */
fun parseSiteZone(html: String): ZoneId {
    val match = siteTimezoneRegex.find(html) ?: return ZoneId.of("Europe/London")
    val rawOffset = match.groupValues[1].replace(" ", "")
    if (rawOffset.isEmpty()) return ZoneOffset.UTC
    val hours = rawOffset.toIntOrNull() ?: return ZoneId.of("Europe/London")
    return runCatching { ZoneOffset.ofHours(hours.coerceIn(-12, 14)) }
        .getOrElse { ZoneId.of("Europe/London") }
}

/**
 * Resolves a site kickoff clock (`18:45`) in [siteZone] to the nearest [Instant] around [now].
 * Looks across yesterday, today, and tomorrow to handle midnight rollovers cleanly.
 */
fun parseKickoffInstant(
    subtitle: String?,
    now: Instant = Instant.now(),
    siteZone: ZoneId = ZoneId.of("Europe/London"),
): Instant? {
    if (subtitle.isNullOrBlank()) return null
    val match = clockPattern.find(subtitle) ?: return null
    val hour = match.groupValues[1].toIntOrNull() ?: return null
    val minute = match.groupValues[2].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    val today = now.atZone(siteZone).toLocalDate()
    val candidates = (-1L..1L).map { offset ->
        today.plusDays(offset).atTime(LocalTime.of(hour, minute)).atZone(siteZone).toInstant()
    }
    // Prefer candidates within [-6h, +18h] of now so a game 10 hours away isn't pulled to 14 hours ago.
    val inScheduleWindow = candidates.filter { candidate ->
        val deltaMinutes = Duration.between(now, candidate).toMinutes()
        deltaMinutes in -360L..1080L
    }
    val pool = inScheduleWindow.ifEmpty { candidates }
    return pool.minBy { Duration.between(now, it).abs() }
}

fun formatLocalKickoff(instant: Instant, localZone: ZoneId = ZoneId.systemDefault()): String =
    DateTimeFormatter.ofPattern("h:mm a", Locale.US).withZone(localZone).format(instant)

fun classifyEventStatus(
    isEvent: Boolean,
    kickoff: Instant?,
    now: Instant = Instant.now(),
): EventStatus {
    if (!isEvent) return EventStatus.NEWS
    if (kickoff == null) return EventStatus.LIVE
    val minutesUntilStart = Duration.between(now, kickoff).toMinutes()
    return if (minutesUntilStart > COMING_SOON_LEAD_MINUTES) {
        EventStatus.COMING_SOON
    } else {
        EventStatus.LIVE
    }
}

/** Formats a compact human countdown such as `In 24m`, `In 1h 15m`, or `Starting soon`. */
fun formatCountdown(kickoffEpochMillis: Long?, nowMillis: Long = System.currentTimeMillis()): String? {
    if (kickoffEpochMillis == null) return null
    val remainingSec = (kickoffEpochMillis - nowMillis) / 1000L
    if (remainingSec <= 0L) return null
    val totalMinutes = (remainingSec + 59L) / 60L
    return when {
        totalMinutes <= 1L -> "Starting soon"
        totalMinutes < 60L -> "In ${totalMinutes}m"
        else -> {
            val hours = totalMinutes / 60L
            val mins = totalMinutes % 60L
            if (mins == 0L) "In ${hours}h" else "In ${hours}h ${mins}m"
        }
    }
}

/** Formats a ticking HH:MM:SS or MM:SS countdown for the Coming Soon waiting screen. */
fun formatDetailedCountdown(kickoffEpochMillis: Long?, nowMillis: Long = System.currentTimeMillis()): String? {
    if (kickoffEpochMillis == null) return null
    val remainingSec = (kickoffEpochMillis - nowMillis) / 1000L
    if (remainingSec <= 0L) return null
    val hours = remainingSec / 3600L
    val minutes = (remainingSec % 3600L) / 60L
    val seconds = remainingSec % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%dh %02dm %02ds", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%dm %02ds", minutes, seconds)
    }
}

/**
 * Merges duplicate channel cards for the exact same `Team A vs Team B` matchup (e.g., `--- CH 1`,
 * `--- CH 2`, `--- ENG`, `--- ES`) into a single card whose [ScheduleItem.channelPages] holds all
 * sibling feeds so the player can switch or fail over between them automatically.
 *
 * Distinct sub-events such as `Snooker --- Table 1` / `Table 2` or non-matchup feeds like
 * `Horse Racing --- CH 1` / `CH 2` stay separate.
 */
fun mergeMatchupChannels(items: List<ScheduleItem>): List<ScheduleItem> {
    val result = mutableListOf<ScheduleItem>()
    val byMatchupKey = linkedMapOf<String, Int>()
    for (item in items) {
        if (!item.isLive) {
            result += item
            continue
        }
        val tag = extractChannelTag(item.title)
        val isMatchup = parseMatchupSides(item.title) != null
        val canMerge = isMatchup && (tag == null || isMergeableChannelTag(tag))
        if (!canMerge) {
            result += item.copy(
                channelBadge = tag,
                channelPages = listOf(ChannelPage(label = tag ?: "Source 1", pagePath = item.pagePath)),
            )
            continue
        }
        val key = "${item.leagueLabel().lowercase()}|${item.matchupTitle().lowercase()}"
        val existingIdx = byMatchupKey[key]
        val channelLabel = tag ?: "Main"
        if (existingIdx == null) {
            byMatchupKey[key] = result.size
            result += item.copy(
                channelBadge = tag,
                channelPages = listOf(ChannelPage(label = channelLabel, pagePath = item.pagePath)),
            )
        } else {
            val existing = result[existingIdx]
            if (existing.channelPages.none { it.pagePath == item.pagePath }) {
                val updatedPages = existing.channelPages + ChannelPage(label = channelLabel, pagePath = item.pagePath)
                result[existingIdx] = existing.copy(
                    channelBadge = "${updatedPages.size} CH",
                    channelPages = updatedPages,
                )
            }
        }
    }
    return result
}
