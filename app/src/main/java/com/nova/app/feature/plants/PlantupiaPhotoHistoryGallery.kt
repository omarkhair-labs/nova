package com.nova.app.feature.plants

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nova.app.feature.plants.data.PlantupiaCareEvent

/** Only photographs in the authenticated and already loaded event page appear here. */
@Composable
internal fun PlantupiaPhotoHistoryGallery(
    events: List<PlantupiaCareEvent>,
    plantName: String,
    onPhoto: (String) -> Unit,
) {
    Text("Private photo history", style = PlantupiaText.editorialHeading,
        modifier = Modifier.semantics { heading() })
    for (pair in recordedPlantPhotos(events).chunked(2)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pair.forEach { event ->
                val observedOn = event.observedAt.take(10)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    PlantupiaEvidencePhoto(
                        photoUrl = event.photoUrl,
                        photoDescription = "$plantName · $observedOn",
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f).testTag("plantupia-history-photo-${event.id}"),
                        compact = true,
                        onOpenPhoto = { onPhoto(event.photoUrl) },
                    )
                    Text(observedOn, style = PlantupiaText.supporting)
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}
