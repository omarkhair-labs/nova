package com.nova.app.feature.plants

import com.nova.app.feature.plants.data.PlantupiaBotanicalPhoto

private const val ucIpm = "https://ipm.ucanr.edu/home-and-landscape/houseplant-problems/"
private const val marylandExtension = "https://extension.umd.edu/resource/diagnose-indoor-plant-problems/"

internal data class PlantHealthReference(
    val name: String,
    val parts: Set<String>,
    val sign: String,
    val lookFor: String,
    val sourceName: String = "University of California IPM",
    val source: String = ucIpm,
    val photo: PlantupiaBotanicalPhoto? = null,
)

internal val plantHealthReferences = listOf(
    PlantHealthReference("Spider mites", setOf("Leaves"), "Pale speckles or fine webbing",
        "Inspect the undersides of leaves with a magnifier. Fine webbing and tiny moving mites can accompany pale stippling."),
    PlantHealthReference("Mealybugs", setOf("Leaves", "Stems", "Flowers", "Roots"), "White, cottony clusters",
        "Look where a leaf joins a stem, inside leaf folds and around flowers. Some mealybugs occur around roots, too."),
    PlantHealthReference("Scale insects", setOf("Leaves", "Stems"), "Small, fixed bumps or sticky residue",
        "Check stems, leaf undersides and tight crevices. Soft scales can produce sticky honeydew."),
    PlantHealthReference("Aphids", setOf("Leaves", "Stems", "Flowers"), "Clusters on new growth or flower buds",
        "Look closely at tender stems, new leaves and buds for groups of small, soft-bodied insects."),
    PlantHealthReference("Fungus gnats", setOf("Soil"), "Small flies near damp potting mix",
        "Watch near the potting surface as you move or water the plant. Adult fungus gnats are small flies often seen around moist growing media."),
    PlantHealthReference("Possible root rot", setOf("Roots", "Soil"), "Wilting with dark, soft roots",
        "Wilting has several possible causes. If it is appropriate to inspect the root ball, check whether roots are dark and soft and whether the pot drains.",
        "University of Maryland Extension", marylandExtension),
    PlantHealthReference("Powdery mildew", setOf("Leaves", "Stems", "Flowers"), "Pale, powdery patches",
        "Look for a powder-like growth on affected tissue. Compare the pattern with the source examples before deciding what caused the change.",
        "University of Maryland Extension", marylandExtension),
)
