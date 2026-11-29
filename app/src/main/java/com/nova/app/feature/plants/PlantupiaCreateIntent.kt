package com.nova.app.feature.plants

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nova.app.feature.plants.data.PlantupiaPlant
import com.nova.app.feature.plants.data.PlantupiaLibrarySpecies

/**
 * UI-only navigation intent between Nova Create and the real authenticated
 * Plantupia living home. This never creates or publishes a record by itself.
 */
enum class PlantupiaCreateMode { OBSERVATION, QUESTION, ADD_PLANT, ADD_SPACE, CARE_TASK }

internal enum class PlantupiaCreationForm { NONE, SPACE, PLANT, ACCESS }

/**
 * A first-time owner cannot create a plant without an owned space.
 * Keep this deterministic so the first-plant onboarding can be unit tested.
 */
internal fun PlantupiaCreateMode?.creationForm(
    hasSpaces: Boolean,
    hasVisibleSpaces: Boolean = hasSpaces,
): PlantupiaCreationForm = when (this) {
    PlantupiaCreateMode.ADD_SPACE -> PlantupiaCreationForm.SPACE
    PlantupiaCreateMode.ADD_PLANT -> when {
        hasSpaces -> PlantupiaCreationForm.PLANT
        hasVisibleSpaces -> PlantupiaCreationForm.ACCESS
        else -> PlantupiaCreationForm.SPACE
    }
    else -> PlantupiaCreationForm.NONE
}

internal fun PlantupiaCreateMode?.needsPlantSelection(): Boolean =
    this in setOf(PlantupiaCreateMode.OBSERVATION, PlantupiaCreateMode.QUESTION, PlantupiaCreateMode.CARE_TASK)

/** Only plants with actual write access can fulfill a care or public-question intent. */
internal fun actionablePlantChoices(plants: List<PlantupiaPlant>): List<PlantupiaPlant> =
    plants.filter { it.active && it.canRecord }

object PlantupiaCreateIntent {
    var pending by mutableStateOf<PlantupiaCreateMode?>(null)
        private set

    var species by mutableStateOf<PlantupiaLibrarySpecies?>(null)
        private set

    fun request(mode: PlantupiaCreateMode, reference: PlantupiaLibrarySpecies? = null) {
        species = reference
        pending = mode
    }

    fun clear() {
        pending = null
        species = null
    }
}
