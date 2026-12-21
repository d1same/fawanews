package sc.fawanews.app.data

enum class EventStatus {
    LIVE,
    COMING_SOON,
    FINAL,
    NEWS,
}

data class ChannelPage(
    val label: String,
    val pagePath: String,
)

data class StreamSource(
    val url: String,
    val label: String,
    val referer: String? = null,
    val includeOrigin: Boolean = true,
)

data class ScheduleItem(
    val id: String,
    val title: String,
    val subtitle: String?,
    val imageUrl: String?,
    val pagePath: String,
    val isLive: Boolean,
    val status: EventStatus = if (isLive) EventStatus.LIVE else EventStatus.NEWS,
    val kickoffEpochMillis: Long? = null,
    val localTimeLabel: String? = null,
    val channelBadge: String? = null,
    val channelPages: List<ChannelPage> = emptyList(),
    val liveScoreSummary: String? = null,
    val scoreStatusDetail: String? = null,
) {
    /** All page paths associated with this card (primary first, followed by sibling channels). */
    val allChannelPages: List<ChannelPage>
        get() = channelPages.ifEmpty {
            listOf(ChannelPage(label = channelBadge ?: "Source 1", pagePath = pagePath))
        }
}

data class StreamDetails(
    val title: String,
    val streamUrls: List<String>,
    val pageUrl: String,
    val sources: List<StreamSource> = streamUrls.mapIndexed { index, url ->
        StreamSource(url = url, label = "Source ${index + 1}", referer = pageUrl)
    },
)
