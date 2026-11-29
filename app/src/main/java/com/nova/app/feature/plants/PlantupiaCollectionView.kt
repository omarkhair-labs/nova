package com.nova.app.feature.plants

import java.time.LocalDate

/** View-only filters over authorized active plants; a missing portrait is not a health signal. */
internal fun plantupiaCollectionIncludes(filter: String, nextFollowUpOn: String, coverPhoto: String, today: LocalDate): Boolean =
    when (filter) {
        "due" -> runCatching { !LocalDate.parse(nextFollowUpOn).isAfter(today) }.getOrDefault(false)
        "no_photo" -> coverPhoto.isBlank()
        else -> true
    }

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@androidx.compose.runtime.Composable
internal fun PlantupiaCollectionNavigation(selected: String, onSelect: (String) -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
    ) {
        listOf("Plants", "Spaces", "Photos", "Care").forEach { label ->
            androidx.compose.material3.FilterChip(
                selected = selected == label,
                onClick = { onSelect(label) },
                label = { androidx.compose.material3.Text(label) },
            )
        }
    }
}
