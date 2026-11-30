package com.nova.app.feature.plants

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/** View-only filters over authorized active plants; a missing portrait is not a health signal. */
internal fun plantupiaCollectionIncludes(filter: String, nextFollowUpOn: String, coverPhoto: String, today: LocalDate): Boolean =
    when (filter) {
        "due" -> runCatching { !LocalDate.parse(nextFollowUpOn).isAfter(today) }.getOrDefault(false)
        "no_photo" -> coverPhoto.isBlank()
        else -> true
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlantupiaCollectionNavigation(selected: String, onSelect: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Plants", "Spaces", "Photos", "Care").forEach { label ->
            val description = if (label == "Care") Modifier.semantics { contentDescription = "Open care schedule" }
                else Modifier
            FilterChip(
                selected = selected == label,
                onClick = { onSelect(label) },
                label = { Text(label) },
                modifier = description,
            )
        }
    }
}
