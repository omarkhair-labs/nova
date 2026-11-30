package com.nova.app.feature.plants

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nova.app.core.network.ApiResult
import com.nova.app.feature.plants.data.PlantupiaLibrarySpecies
import com.nova.app.feature.plants.data.PlantupiaRepository
import com.nova.app.ui.icons.NovaIcon
import com.nova.app.ui.icons.NovaIconAsset
import kotlinx.coroutines.delay

private val forest = Color(0xFF123B2E)
private val quiet = Color(0xFF4A5A50)
private val sage = Color(0xFFEAF0E8)

/**
 * Curated identity lookup. A selection is user-reported and never grants staff verification.
 * The unknown route remains available when the library is empty or offline.
 */
@Composable
internal fun PlantupiaSpeciesPicker(
    repository: PlantupiaRepository,
    selectedKey: String?,
    selectedName: String,
    unknownMode: Boolean,
    enabled: Boolean,
    onSelected: (key: String, scientificName: String) -> Unit,
    onUnknown: () -> Unit,
    onBrowse: () -> Unit,
) {
    val focus = LocalFocusManager.current
    var query by remember(repository) { mutableStateOf("") }
    var species by remember(repository) { mutableStateOf<List<PlantupiaLibrarySpecies>>(emptyList()) }
    var busy by remember(repository) { mutableStateOf(false) }
    var unavailable by remember(repository) { mutableStateOf<String?>(null) }
    var retry by remember(repository) { mutableStateOf(0) }

    LaunchedEffect(repository, selectedKey, unknownMode, query, retry) {
        if (selectedKey != null || unknownMode) return@LaunchedEffect
        busy = true
        unavailable = null
        if (query.isNotBlank()) delay(300)
        val catalog = repository.speciesPage(query, "")
        val result = if (query.trim().length >= 3 && catalog is ApiResult.Success &&
            catalog.value.globalTaxonomyAvailable && catalog.value.species.isEmpty()
        ) repository.speciesPage(query, "", global = true) else catalog
        when (result) {
            is ApiResult.Success -> if (repository.isCurrentSession()) species = result.value.species
            is ApiResult.Failure -> if (repository.isCurrentSession()) {
                species = emptyList()
                unavailable = result.message
            }
        }
        if (repository.isCurrentSession()) busy = false
    }
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text("Plant type", style = PlantupiaText.itemTitle)
        if (selectedKey != null) {
            Surface(
                color = sage, shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(selectedName, color = forest, fontWeight = FontWeight.SemiBold)
                    Text("Self-identified · not verified", style = PlantupiaText.supporting)
                    TextButton(enabled = enabled, onClick = onBrowse) {
                        Text("Change plant type", color = forest)
                    }
                }
            }
        } else if (unknownMode) {
            Surface(color = sage, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Type not confirmed", color = forest, fontWeight = FontWeight.SemiBold)
                    Text("No species-specific guide assumed.", style = PlantupiaText.supporting)
                    TextButton(enabled = enabled, onClick = onBrowse) {
                        Text("Browse plant library instead", color = forest)
                    }
                }
            }
        } else {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it.take(80) },
                label = { Text("Search plant names") },
                singleLine = true,
                shape = PlantupiaShapes.inset,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                leadingIcon = { NovaIcon(NovaIconAsset.Search, null, Modifier.size(20.dp), tint = forest) },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
            )
            if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            if (unavailable != null) {
                Text("Plant library isn't available right now. You can still add your plant.",
                    color = quiet, fontSize = 12.sp)
                TextButton(enabled = enabled && !busy, onClick = { retry++ }) {
                    Text("Retry library search", color = forest)
                }
            } else if (!busy && species.isEmpty()) {
                Text(
                    if (query.isBlank()) "No plant types are available yet."
                    else "No plants match this name.",
                    color = quiet, fontSize = 12.sp,
                )
            }
            if (!busy && unavailable == null) {
                species.take(10).forEach { item ->
                    Column {
                        HorizontalDivider(color = PlantupiaColors.border)
                        Surface(
                            onClick = { focus.clearFocus(); onSelected(item.key, item.scientificName) },
                            enabled = enabled,
                            color = Color.Transparent,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(Modifier.size(52.dp).clip(PlantupiaShapes.inset), contentAlignment = Alignment.Center) {
                                    val photo = item.photo
                                    if (photo != null) PlantupiaBotanicalImage(photo, null, Modifier.matchParentSize(), thumbnail = true)
                                    else NovaIcon(NovaIconAsset.Plants, null, Modifier.size(22.dp), tint = forest)
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    val name = item.commonName.ifBlank { item.aliases.firstOrNull().orEmpty() }
                                    Text(name.ifBlank { item.scientificName }, style = PlantupiaText.itemTitle)
                                    if (name.isNotBlank() && name != item.scientificName) {
                                        Text(item.scientificName, style = PlantupiaText.supporting)
                                    }
                                    if (item.reviewedGuideAvailable) Text("Reviewed general guide",
                                        style = PlantupiaText.supporting)
                                }
                                Text("→", color = forest)
                            }
                        }
                    }
                }
                if (species.size > 10) Text("More results available — narrow your search.",
                    color = quiet, fontSize = 12.sp)
            }
            TextButton(enabled = enabled, onClick = { focus.clearFocus(); onUnknown() }) {
                Text("Add without a species", color = forest)
            }
        }
    }
}
