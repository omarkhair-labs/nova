package com.nova.app.ui.components

import androidx.compose.material3.HorizontalDivider
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import com.nova.app.feature.plants.PlantupiaColors
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import com.nova.app.navigation.NovaRootNavigationSignal
import com.nova.app.navigation.NovaRootTab
import com.nova.app.ui.icons.NovaIcon
import com.nova.app.ui.icons.NovaIconAsset
import com.nova.app.ui.theme.NovaAccent
import com.nova.app.ui.theme.NovaElevation
import com.nova.app.ui.theme.NovaMuted
import com.nova.app.ui.theme.NovaSpacing
import com.nova.app.ui.theme.NovaSurface
import com.nova.app.ui.theme.NovaType


/** Plantupia primary navigation: Today / Plants / Create / Library / Health.
 * Me remains available through the top-right avatar on primary routes.
 * Create opens the app-wide action sheet.
 */
@Composable
fun NovaBottomBar(
    selected: NovaTab?,
    onHomeClick: () -> Unit,
    onOrbitClick: () -> Unit,
    onCreateClick: () -> Unit,
    onProfileClick: () -> Unit,
    onInboxClick: (() -> Unit)? = null,
    messagesUnreadCount: Int? = null,
    containerColor: Color = PlantupiaColors.paper,
    inactiveContentColor: Color = PlantupiaColors.secondaryText,
) {
    Surface(
        color = containerColor,
        shadowElevation = NovaElevation.flat,
        tonalElevation = NovaElevation.flat,
    ) {
        Column {
        HorizontalDivider(color = PlantupiaColors.border)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = NovaSpacing.xs, vertical = NovaSpacing.xs),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NovaTabItem(
                modifier = Modifier.weight(1f),
                label = "Today",
                icon = NovaIconAsset.Today,
                selected = selected == NovaTab.Home,
                inactiveContentColor = inactiveContentColor,
                onClick = onHomeClick,
            )
            NovaTabItem(
                modifier = Modifier.weight(1f),
                label = "Plants",
                icon = NovaIconAsset.Plants,
                selected = selected == NovaTab.Plants,
                inactiveContentColor = inactiveContentColor,
                onClick = { NovaRootNavigationSignal.request(NovaRootTab.Plants) },
            )
            NovaCreateTabItem(
                modifier = Modifier.weight(1f),
                selected = selected == NovaTab.Create,
                onClick = onCreateClick,
            )
            NovaTabItem(
                modifier = Modifier.weight(1f),
                label = "Library",
                icon = NovaIconAsset.Search,
                selected = selected == NovaTab.Library,
                inactiveContentColor = inactiveContentColor,
                onClick = { NovaRootNavigationSignal.request(NovaRootTab.Library) },
            )
            NovaTabItem(
                modifier = Modifier.weight(1f),
                label = "Health",
                displayLabel = "Health",
                icon = NovaIconAsset.AI,
                selected = selected == NovaTab.Health,
                inactiveContentColor = inactiveContentColor,
                onClick = { NovaRootNavigationSignal.request(NovaRootTab.Health) },
            )
        }
        }
    }
}


@Composable
private fun NovaCreateTabItem(
    modifier: Modifier = Modifier,
    selected: Boolean,
    onClick: () -> Unit,
) {
    NovaTabItem(modifier = modifier, label = "Create", icon = NovaIconAsset.SignatureCreate,
        selected = selected, onClick = onClick)
}

@Composable
private fun NovaTabItem(
    modifier: Modifier = Modifier,
    label: String,
    displayLabel: String = label,
    icon: NovaIconAsset,
    selected: Boolean,
    onClick: () -> Unit,
    badgeCount: Int = 0,
    inactiveContentColor: Color = NovaMuted,
) {
    val contentColor by animateColorAsState(
        targetValue = if (selected) PlantupiaColors.forest else inactiveContentColor,
        label = "nova-tab-content",
    )

    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp).semantics { this.selected = selected; role = Role.Tab },
        color = Color.Transparent,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Surface(
                    color = if (selected) PlantupiaColors.softSage else Color.Transparent,
                    shape = CircleShape,
                ) {
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        // The visible label already names this merged tab for accessibility.
                        NovaIcon(asset = icon, contentDescription = null,
                            tint = contentColor, modifier = Modifier.size(21.dp))
                    }
                }
                if (badgeCount > 0) {
                    Surface(shape = CircleShape, color = NovaAccent) {
                        Text(
                            text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                            modifier = Modifier.padding(horizontal = NovaSpacing.xs, vertical = 1.dp),
                            color = Color.White,
                            style = NovaType.badge,
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(NovaSpacing.xxs))
            Text(
                text = displayLabel,
                color = contentColor,
                style = if (selected) NovaType.navigationLabelSelected else NovaType.navigationLabel,
                textAlign = TextAlign.Center,
            )
        }
    }
}


enum class NovaTab {
    Home,
    Plants,
    Shop,
    Orbit,
    AI,
    Library,
    Health,
    Create,
    Inbox,
    Profile,
}
