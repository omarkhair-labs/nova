package com.nova.app.feature.plants

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import com.nova.app.feature.plants.data.PlantupiaBotanicalPhoto

/** Display the credited copy shipped with the app when available. */
@Composable
internal fun PlantupiaBotanicalImage(
    photo: PlantupiaBotanicalPhoto,
    contentDescription: String?,
    modifier: Modifier,
    thumbnail: Boolean = false,
    onLoad: (Boolean) -> Unit = {},
) {
    val bundled = photo.identifier.takeIf { it.matches(Regex("[0-9]{1,18}")) }
        ?.let { "file:///android_asset/plantupia_botanical/$it.webp" }
    var useBundle by remember(photo) { mutableStateOf(bundled != null) }
    AsyncImage(
        model = if (useBundle) bundled else if (thumbnail) photo.thumbnail else photo.url,
        contentDescription = contentDescription,
        contentScale = if (thumbnail) ContentScale.Crop else ContentScale.Fit,
        modifier = modifier,
        onSuccess = { onLoad(true) },
        onError = {
            if (useBundle) useBundle = false else onLoad(false)
        },
    )
}
