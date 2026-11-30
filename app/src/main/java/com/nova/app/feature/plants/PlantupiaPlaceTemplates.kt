package com.nova.app.feature.plants

import androidx.annotation.DrawableRes
import com.nova.app.R

internal data class PlantupiaPlaceTemplate(val label: String, @DrawableRes val icon: Int)

internal enum class PlantupiaEnvironment(
    val key: String,
    val label: String,
    @DrawableRes val artwork: Int,
    val templates: List<PlantupiaPlaceTemplate>,
) {
    Indoor("indoor", "Indoor", R.drawable.plantupia_place_inside, listOf(
        PlantupiaPlaceTemplate("Living room", R.drawable.plantupia_place_living),
        PlantupiaPlaceTemplate("Bedroom", R.drawable.plantupia_place_bedroom),
        PlantupiaPlaceTemplate("Kitchen", R.drawable.plantupia_place_kitchen),
        PlantupiaPlaceTemplate("Bathroom", R.drawable.plantupia_place_bathroom),
        PlantupiaPlaceTemplate("Office", R.drawable.plantupia_place_office),
        PlantupiaPlaceTemplate("Hallway", R.drawable.plantupia_place_hallway),
    )),
    Outdoor("outdoor", "Outdoor", R.drawable.plantupia_place_outside, listOf(
        PlantupiaPlaceTemplate("Balcony", R.drawable.plantupia_place_balcony),
        PlantupiaPlaceTemplate("Terrace", R.drawable.plantupia_place_terrace),
        PlantupiaPlaceTemplate("Garden", R.drawable.plantupia_place_garden),
        PlantupiaPlaceTemplate("Rooftop", R.drawable.plantupia_place_rooftop),
        PlantupiaPlaceTemplate("Backyard", R.drawable.plantupia_place_backyard),
        PlantupiaPlaceTemplate("Vegetable bed", R.drawable.plantupia_place_vegetable),
        PlantupiaPlaceTemplate("Flower bed", R.drawable.plantupia_place_flowers),
    ));
}

internal val customPlaceTemplate = PlantupiaPlaceTemplate("Custom", R.drawable.plantupia_place_custom)
