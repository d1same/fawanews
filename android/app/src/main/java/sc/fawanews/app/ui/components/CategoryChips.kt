package sc.fawanews.app.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import sc.fawanews.app.ui.ScheduleStatusFilter
import sc.fawanews.app.ui.theme.PlexColors

@Composable
fun CategoryChips(
    categories: List<String>,
    selected: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (categories.isEmpty()) return
    Row(
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ClutchFilterChip(
            label = "All sports",
            selected = selected == null,
            onClick = { onSelect(null) },
        )
        categories.forEach { category ->
            ClutchFilterChip(
                label = category,
                selected = selected == category,
                onClick = { onSelect(category) },
            )
        }
    }
}

@Composable
fun StatusFilterChips(
    selected: ScheduleStatusFilter,
    liveNowCount: Int,
    comingSoonCount: Int,
    onSelect: (ScheduleStatusFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ClutchFilterChip(
            label = "All",
            selected = selected == ScheduleStatusFilter.ALL,
            onClick = { onSelect(ScheduleStatusFilter.ALL) },
        )
        ClutchFilterChip(
            label = if (liveNowCount > 0) "Live Now ($liveNowCount)" else "Live Now",
            selected = selected == ScheduleStatusFilter.LIVE_NOW,
            accentColor = PlexColors.liveRed,
            onClick = { onSelect(ScheduleStatusFilter.LIVE_NOW) },
        )
        ClutchFilterChip(
            label = if (comingSoonCount > 0) "Coming Soon ($comingSoonCount)" else "Coming Soon",
            selected = selected == ScheduleStatusFilter.COMING_SOON,
            accentColor = PlexColors.comingSoonAmber,
            onClick = { onSelect(ScheduleStatusFilter.COMING_SOON) },
        )
    }
}

@Composable
private fun ClutchFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    accentColor: androidx.compose.ui.graphics.Color = PlexColors.accent,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                label,
                maxLines = 1,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
        },
        shape = RoundedCornerShape(10.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = PlexColors.card,
            labelColor = PlexColors.textSecondary,
            selectedContainerColor = accentColor,
            selectedLabelColor = PlexColors.canvas,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = PlexColors.divider,
            selectedBorderColor = accentColor,
        ),
    )
}
