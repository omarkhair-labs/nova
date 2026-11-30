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
    val photoCaption: String = "",
)

internal val plantHealthReferences = listOf(
    PlantHealthReference("Spider mites", setOf("Leaves"), "Pale speckles or fine webbing",
        "Inspect the undersides of leaves with a magnifier. Fine webbing and tiny moving mites can accompany pale stippling.",
        photo = PlantupiaBotanicalPhoto(
            "https://inaturalist-open-data.s3.amazonaws.com/photos/766461466/large.jpg",
            "https://inaturalist-open-data.s3.amazonaws.com/photos/766461466/medium.jpg",
            "(c) Jeff Clark, some rights reserved (CC BY)",
            "https://creativecommons.org/licenses/by/4.0/",
            "https://www.inaturalist.org/observations/416201982",
            identifier = "766461466",
        ),
        photoCaption = "Tetranychus urticae"
    ),
    PlantHealthReference("Mealybugs", setOf("Leaves", "Stems", "Flowers", "Roots"), "White, cottony clusters",
        "Look where a leaf joins a stem, inside leaf folds and around flowers. Some mealybugs occur around roots, too.",
        photo = PlantupiaBotanicalPhoto(
            "https://inaturalist-open-data.s3.amazonaws.com/photos/753911816/large.jpg",
            "https://inaturalist-open-data.s3.amazonaws.com/photos/753911816/medium.jpg",
            "(c) Melissa Meadows, some rights reserved (CC BY)",
            "https://creativecommons.org/licenses/by/4.0/",
            "https://www.inaturalist.org/observations/409973431",
            identifier = "753911816",
        ),
        photoCaption = "Planococcus citri"
    ),
    PlantHealthReference("Scale insects", setOf("Leaves", "Stems"), "Small, fixed bumps or sticky residue",
        "Check stems, leaf undersides and tight crevices. Soft scales can produce sticky honeydew.",
        photo = PlantupiaBotanicalPhoto(
            "https://inaturalist-open-data.s3.amazonaws.com/photos/767238377/large.jpg",
            "https://inaturalist-open-data.s3.amazonaws.com/photos/767238377/medium.jpg",
            "(c) Mark Richman, some rights reserved (CC BY)",
            "https://creativecommons.org/licenses/by/4.0/",
            "https://www.inaturalist.org/observations/416588930",
            identifier = "767238377",
        ),
        photoCaption = "Coccus hesperidum"
    ),
    PlantHealthReference("Aphids", setOf("Leaves", "Stems", "Flowers"), "Clusters on new growth or flower buds",
        "Look closely at tender stems, new leaves and buds for groups of small, soft-bodied insects.",
        photo = PlantupiaBotanicalPhoto(
            "https://inaturalist-open-data.s3.amazonaws.com/photos/756304359/large.jpg",
            "https://inaturalist-open-data.s3.amazonaws.com/photos/756304359/medium.jpg",
            "(c) RAP, some rights reserved (CC BY)",
            "https://creativecommons.org/licenses/by/4.0/",
            "https://www.inaturalist.org/observations/411147058",
            identifier = "756304359",
        ),
        photoCaption = "Aphis gossypii"
    ),
    PlantHealthReference("Fungus gnats", setOf("Soil"), "Small flies near damp potting mix",
        "Watch near the potting surface as you move or water the plant. Adult fungus gnats are small flies often seen around moist growing media.",
        photo = PlantupiaBotanicalPhoto(
            "https://inaturalist-open-data.s3.amazonaws.com/photos/616323973/large.jpg",
            "https://inaturalist-open-data.s3.amazonaws.com/photos/616323973/medium.jpg",
            "(c) Igor Balashov, some rights reserved (CC BY)",
            "https://creativecommons.org/licenses/by/4.0/",
            "https://www.inaturalist.org/observations/338861920",
            identifier = "616323973",
        ),
        photoCaption = "Bradysia impatiens"
    ),
    PlantHealthReference("Possible root rot", setOf("Roots", "Soil"), "Wilting with dark, soft roots",
        "Wilting has several possible causes. If it is appropriate to inspect the root ball, check whether roots are dark and soft and whether the pot drains.",
        "University of Maryland Extension", marylandExtension),
    PlantHealthReference("Powdery mildew", setOf("Leaves", "Stems", "Flowers"), "Pale, powdery patches",
        "Look for a powder-like growth on affected tissue. Compare the pattern with the source examples before deciding what caused the change.",
        "University of Maryland Extension", marylandExtension,
        photo = PlantupiaBotanicalPhoto(
            "https://inaturalist-open-data.s3.amazonaws.com/photos/753807078/large.jpg",
            "https://inaturalist-open-data.s3.amazonaws.com/photos/753807078/medium.jpg",
            "no rights reserved",
            "https://creativecommons.org/publicdomain/zero/1.0/",
            "https://www.inaturalist.org/observations/409921206",
            identifier = "753807078",
        ),
        photoCaption = "Podosphaera xanthii"
    ),
)
