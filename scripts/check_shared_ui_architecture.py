#!/usr/bin/env python3
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "app/src/main/java"
DRAWABLE = ROOT / "app/src/main/res/drawable"
SHADOW_ANDROIDX = MAIN / "androidx"
CALL_ACTIVITY = MAIN / "com/nova/app/CallActivity.kt"
SETTINGS_ACTIVITY = MAIN / "com/nova/app/SettingsActivity.kt"
PROFILE_SCREEN = MAIN / "com/nova/app/feature/profile/ProfileScreen.kt"
NOTIFICATIONS_SCREEN = MAIN / "com/nova/app/feature/notifications/NotificationsScreen.kt"
HOME_SCREEN = MAIN / "com/nova/app/feature/home/HomeScreen.kt"
HOME_IDENTITY_HEADER = MAIN / "com/nova/app/feature/home/HomeIdentityHeader.kt"
CREATE_HUB = MAIN / "com/nova/app/feature/create/CreateHubScreen.kt"
APP_HOST = MAIN / "com/nova/app/NovaApp.kt"
APP_DESTINATION = MAIN / "com/nova/app/navigation/AppDestination.kt"
PEOPLE_SCREEN = MAIN / "com/nova/app/feature/people/PeopleScreen.kt"
PEOPLE_ROW = MAIN / "com/nova/app/feature/people/NovaPersonRow.kt"
ICON_ALIASES = MAIN / "com/nova/app/ui/icons/NovaMaterialIconAliases.kt"
SHARED_UI = MAIN / "com/nova/app/ui"
SHARED_COMPONENTS = SHARED_UI / "components"
SHARED_ICONS = SHARED_UI / "icons"
THEME = SHARED_UI / "theme"
ICON_CATALOG = SHARED_ICONS / "NovaIcons.kt"
ICON_BUTTON = SHARED_COMPONENTS / "NovaIconButton.kt"
FEEDBACK = SHARED_COMPONENTS / "NovaFeedback.kt"
CARD = SHARED_COMPONENTS / "NovaCard.kt"
STATUS = SHARED_COMPONENTS / "NovaStatus.kt"
LEGACY_COMPONENTS = SHARED_COMPONENTS / "NovaComponents.kt"
COMMUNICATION_ICON_ALIASES = ("CallEnd", "Mic", "Videocam", "VolumeUp")
NARROW_COMPONENT_SEAMS = {
    "NovaButtons.kt": ("fun NovaPrimaryButton(", "fun NovaSecondaryButton("),
    "NovaTextField.kt": ("fun NovaTextField(",),
    "NovaHeader.kt": ("fun NovaHeader(",),
    "NovaBottomBar.kt": ("fun NovaBottomBar(", "enum class NovaTab"),
    "NovaIconButton.kt": ("fun NovaIconButton(", "fun NovaBackButton("),
    "NovaFeedback.kt": (
        "fun NovaLoadingState(",
        "fun NovaInlineLoading(",
        "fun NovaEmptyState(",
        "actionLabel: String? = null",
        "fun NovaErrorState(",
        "fun NovaInlineRetry(",
    ),
    "NovaCard.kt": ("fun NovaCard(", "MaterialTheme.shapes.large", "BorderStroke(1.dp"),
    "NovaStatus.kt": ("fun NovaUnreadDot(", ".size(8.dp)"),
    "NovaOrbitRing.kt": ("fun NovaOrbitRing(", "Canvas(", "NovaBaseLive"),
}
DESIGN_FOUNDATION_SEAMS = {
    "Color.kt": ("NovaBaseBackground", "NovaBaseAccent", "NovaBaseLive", "NovaColorOverride"),
    "Type.kt": ("object NovaType", "val Typography = Typography(", "val pageTitle", "val button"),
    "Shape.kt": ("val NovaShapes = Shapes(", "extraSmall", "extraLarge"),
    "Space.kt": ("object NovaSpacing", "val sm = 8.dp", "val xxxl = 32.dp"),
    "Elevation.kt": ("object NovaElevation", "val flat = 0.dp", "val floating = 6.dp"),
    "Motion.kt": ("object NovaMotion", "const val fast = 120", "const val emphasized = 320"),
    "Theme.kt": ("fun NovaTheme(", "typography = Typography", "shapes = NovaShapes"),
}
MIGRATED_COMPONENT_SEAMS = {
    "NovaButtons.kt": ("MaterialTheme.shapes.medium", "NovaType.button", "NovaElevation.flat"),
    "NovaTextField.kt": ("MaterialTheme.shapes.medium",),
    "NovaHeader.kt": ("NovaType.pageTitle", "NovaType.subtitle", "NovaSpacing.sm", "NovaBackButton"),
    "NovaBottomBar.kt": (
        "NovaElevation.flat",
        "HorizontalDivider(color = PlantupiaColors.border)",
        "NovaType.navigationLabel",
        "NovaType.badge",
        "NovaIconAsset.Today",
        "NovaIconAsset.Plants",
        "NovaIconAsset.AI",
        "NovaIconAsset.SignatureCreate",
        "NovaIconAsset.Search",
        'label = "Today"',
        'label = "Plants"',
        'label = "Library"',
        'label = "Health"',
    ),
    "NovaFeedback.kt": ("MaterialTheme.shapes.extraLarge", "NovaType.bodyCompact", "NovaSpacing.xxxl"),
    "NovaCard.kt": ("MaterialTheme.shapes.large", "NovaSurface", "NovaBorder"),
    "NovaStatus.kt": ("NovaAccent", "CircleShape"),
}
MATERIAL_SYMBOL_DRAWABLES = (
    "ic_nova_home.xml",
    "ic_nova_orbit.xml",
    "ic_nova_add.xml",
    "ic_nova_search.xml",
    "ic_nova_play.xml",
    "ic_nova_mail.xml",
    "ic_nova_notifications.xml",
    "ic_nova_person.xml",
    "ic_nova_settings.xml",
    "ic_nova_back.xml",
    "ic_nova_privacy.xml",
    "ic_nova_security.xml",
    "ic_nova_blocked.xml",
    "ic_nova_policy.xml",
    "ic_nova_account_deletion.xml",
    "ic_nova_logout.xml",
)
MIGRATED_ICON_CONSUMERS = (
    SHARED_COMPONENTS / "NovaBottomBar.kt",
    SHARED_COMPONENTS / "NovaHeader.kt",
    HOME_IDENTITY_HEADER,
    PROFILE_SCREEN,
    SETTINGS_ACTIVITY,
)

errors: list[str] = []

shadow_sources = list(SHADOW_ANDROIDX.rglob("*.kt")) if SHADOW_ANDROIDX.exists() else []
for path in shadow_sources:
    errors.append(
        "application source must not shadow the androidx namespace: "
        f"{path.relative_to(ROOT)}"
    )

for source in MAIN.rglob("*.kt"):
    text = source.read_text(encoding="utf-8")
    for import_name in COMMUNICATION_ICON_ALIASES:
        forbidden = f"import androidx.compose.material.icons.filled.{import_name}"
        if forbidden in text:
            errors.append(
                "communication icon alias must be imported from app-owned ui.icons: "
                f"{source.relative_to(ROOT)} -> {forbidden}"
            )

if LEGACY_COMPONENTS.exists():
    errors.append(
        "shared UI must stay split by responsibility; legacy dumping-ground file exists: "
        f"{LEGACY_COMPONENTS.relative_to(ROOT)}"
    )

for file_name, seams in NARROW_COMPONENT_SEAMS.items():
    component_file = SHARED_COMPONENTS / file_name
    if not component_file.is_file():
        errors.append(f"missing narrow shared UI owner: {component_file.relative_to(ROOT)}")
        continue
    component_text = component_file.read_text(encoding="utf-8")
    for seam in seams:
        if seam not in component_text:
            errors.append(f"shared UI public seam moved unexpectedly: {file_name} -> {seam}")

for file_name, seams in DESIGN_FOUNDATION_SEAMS.items():
    foundation_file = THEME / file_name
    if not foundation_file.is_file():
        errors.append(f"missing Nova design-system foundation: {foundation_file.relative_to(ROOT)}")
        continue
    foundation_text = foundation_file.read_text(encoding="utf-8")
    for seam in seams:
        if seam not in foundation_text:
            errors.append(f"Nova design-system foundation seam changed: {file_name} -> {seam}")

for file_name, seams in MIGRATED_COMPONENT_SEAMS.items():
    component_file = SHARED_COMPONENTS / file_name
    if not component_file.is_file():
        continue
    component_text = component_file.read_text(encoding="utf-8")
    for seam in seams:
        if seam not in component_text:
            errors.append(f"shared component bypassed Nova design-system foundation: {file_name} -> {seam}")

# The consumer roots prioritize the collection, botanical library and plant health.
bottom_bar = (SHARED_COMPONENTS / "NovaBottomBar.kt").read_text(encoding="utf-8")
for secondary in ("Circle", "Shop", "Ask"):
    if f'label = "{secondary}"' in bottom_bar:
        errors.append(f"{secondary} has its own contextual entry outside primary consumer navigation")
for route in ("Library", "Health"):
    if f"NovaRootNavigationSignal.request(NovaRootTab.{route})" not in bottom_bar:
        errors.append(f"Plantupia bottom bar must navigate to {route}")

if not ICON_CATALOG.is_file():
    errors.append("missing app-owned Nova icon catalog")
else:
    icon_catalog_text = ICON_CATALOG.read_text(encoding="utf-8")
    for seam in (
        "enum class NovaIconAsset",
        "fun NovaIcon(",
        "Home(R.drawable.ic_nova_home)",
        "Orbit(R.drawable.ic_nova_orbit)",
        "Today(R.drawable.plantupia_signature_nav_today)",
        "Plants(R.drawable.plantupia_signature_nav_plants)",
        "Shop(R.drawable.plantupia_signature_nav_shop)",
        "AI(R.drawable.plantupia_signature_nav_ai)",
        "Create(R.drawable.ic_nova_add)",
        "SignatureCreate(R.drawable.plantupia_signature_nav_create)",
        "Search(R.drawable.ic_nova_search)",
        "Notifications(R.drawable.ic_nova_notifications)",
        "Back(R.drawable.ic_nova_back)",
        "Settings(R.drawable.ic_nova_settings)",
    ):
        if seam not in icon_catalog_text:
            errors.append(f"Nova icon catalog seam changed: {seam}")

icon_button_text = ICON_BUTTON.read_text(encoding="utf-8")
if "size: Dp = 48.dp" not in icon_button_text:
    errors.append("shared Nova icon button must preserve a 48dp accessible touch target")

for drawable_name in MATERIAL_SYMBOL_DRAWABLES:
    drawable = DRAWABLE / drawable_name
    if not drawable.is_file():
        errors.append(f"missing Nova Material Symbol drawable: {drawable.relative_to(ROOT)}")

for consumer in MIGRATED_ICON_CONSUMERS:
    if not consumer.is_file():
        errors.append(f"missing migrated icon consumer: {consumer.relative_to(ROOT)}")
        continue
    text = consumer.read_text(encoding="utf-8")
    if "import androidx.compose.material.icons." in text:
        errors.append(
            "migrated Nova chrome must use app-owned icon catalog, not legacy Compose icons: "
            f"{consumer.relative_to(ROOT)}"
        )

for forbidden_glyph in ('text = "‹"', 'icon = "◉"', 'icon = "⌁"', 'icon = "⊘"', 'icon = "×"', 'text = "↪"'):
    if forbidden_glyph in SETTINGS_ACTIVITY.read_text(encoding="utf-8") or forbidden_glyph in (SHARED_COMPONENTS / "NovaHeader.kt").read_text(encoding="utf-8"):
        errors.append(f"action glyph survived DS-2 migration: {forbidden_glyph}")

if not FEEDBACK.is_file():
    errors.append("missing shared Nova feedback component owner")
if not CARD.is_file():
    errors.append("missing shared Nova card owner")
if not STATUS.is_file():
    errors.append("missing shared Nova status owner")

if not NOTIFICATIONS_SCREEN.is_file():
    errors.append("missing Notifications screen")
else:
    notifications_text = NOTIFICATIONS_SCREEN.read_text(encoding="utf-8")
    for seam in (
        "NovaBackButton(onClick = onBack)",
        "NovaLoadingState(",
        "NovaEmptyState(",
        "NovaErrorState(",
        "NovaInlineLoading(",
        "NovaInlineRetry(",
        "NovaUnreadDot()",
        'Text("Activity", style = PlantupiaText.pageHeading)',
        'title = "Care schedule"',
        "PlantupiaActionRow(",
    ):
        if seam not in notifications_text:
            errors.append(f"Notifications bypassed migrated Nova feedback/chrome/status seam: {seam}")
    if 'text = "Back"' in notifications_text:
        errors.append("Notifications restored a local text Back control after design-system migration")

settings_text = SETTINGS_ACTIVITY.read_text(encoding="utf-8")
for seam in ("Surface(", "PlantupiaText.pageHeading", "PlantupiaColors.paper", "SettingsSectionLabel"):
    if seam not in settings_text:
        errors.append(f"Settings bypassed Nova container/type/spacing seam: {seam}")

profile_text = PROFILE_SCREEN.read_text(encoding="utf-8")
# Contextual Inbox moved into the shared authenticated header on all five roots.
circle_text = (MAIN / "com/nova/app/feature/orbit/OrbitScreen.kt").read_text(encoding="utf-8")
shared_header_path = MAIN / "com/nova/app/feature/plants/PlantupiaAccountHeader.kt"
shared_header = shared_header_path.read_text(encoding="utf-8") if shared_header_path.exists() else ""
for seam in ("NovaMessagingNavigator.openInbox", "NovaIconAsset.Inbox", "NovaIconAsset.Notifications", "NovaAvatar(", "NovaUnreadDot(", "PlantupiaBrandGlyph(", 'contentDescription = "Open your profile"', "size = 48.dp", "LocalPlantupiaNoticeCount.current"):
    if seam not in shared_header:
        errors.append(f"Shared authenticated header lost a real navigation/identity/accessibility seam: {seam}")
for path in (MAIN / "com/nova/app/feature/home/HomeIdentityHeader.kt", MAIN / "com/nova/app/feature/plants/PlantupiaPrimaryRoutes.kt", MAIN / "com/nova/app/feature/create/CreateHubScreen.kt", MAIN / "com/nova/app/feature/orbit/OrbitScreen.kt"):
    if "PlantupiaAccountHeader(" not in path.read_text(encoding="utf-8"):
        errors.append(f"Primary customer surface bypassed its authenticated header: {path.name}")
if "NovaMessagingNavigator.openInbox" not in profile_text or "NovaIconAsset.Inbox" not in profile_text:
    errors.append("Contextual Profile Inbox entry must remain functional")
# Plantupia Me intentionally replaces the legacy violet Nova identity slab while
# keeping the real authenticated avatar, profile content, follow graph and UI tokens.
# Protect the NEW owning component and native composition, not an obsolete look.
for seam in (
    "PlantupiaMeIdentity(",
    "PlantupiaProfileSpaces(",
    "PlantupiaProfileSectionHeading(",
    "PlantupiaProfileSocialStats(",
    "plantupiaMomentsOnly = true",
    "NovaPagedProfilePostsGrid(",
    "NovaSpacing.lg",
):
    if seam not in profile_text:
        errors.append(f"Profile bypassed Plantupia Me/privacy/community composition: {seam}")
new_identity = MAIN / "com/nova/app/feature/profile/PlantupiaMeIdentity.kt"
if not new_identity.is_file():
    errors.append("missing Plantupia Me identity owner")
else:
    identity_text = new_identity.read_text(encoding="utf-8")
    for seam in ("NovaAvatar(", "normalizedProfileExternalUrl(", "NovaIconAsset.Verified", "PlantupiaText.pageHeading", "PlantupiaEditionArt(\"identity\""):
        if seam not in identity_text:
            errors.append(f"Plantupia Me lost real identity or safe profile metadata: {seam}")

home_text = HOME_SCREEN.read_text(encoding="utf-8")
for seam in (
    "HomeIdentityHeader(",
    "PlantupiaColors.cream",
    "PlantupiaShapes.inset",
    "communityOnly",
    "NovaLoadingState(",
    "NovaErrorState(",
    "NovaEmptyState(",
    "NovaInlineLoading(",
    "NovaInlineRetry(",
    "NovaSpacing.lg",
):
    if seam not in home_text:
        errors.append(f"Home bypassed Nova DS-3/identity seam: {seam}")

if not HOME_IDENTITY_HEADER.is_file():
    errors.append("missing Home identity header owner")
else:
    home_identity_text = HOME_IDENTITY_HEADER.read_text(encoding="utf-8")
    # Visual ownership moved to the shared account header; preserve the actual
    # identity and callback forwarding instead of freezing obsolete pixel sizes.
    for seam in ("PlantupiaAccountHeader(", "displayName", "username", "avatarUrl", "userId", "avatarVariant", "onProfileClick", "onActivityClick", "currentGreeting()"):
        if seam not in home_identity_text:
            errors.append(f"Home header lost a real account/callback seam: {seam}")

if not CREATE_HUB.is_file():
    errors.append("missing truthful central Create destination")
else:
    create_text = CREATE_HUB.read_text(encoding="utf-8")
    for seam in (
        "fun CreateHubScreen(",
        "Share with the Circle",
        "onCreateClick = onCreateClick",
        "StoriesRail(",
        "PulseRail(",
        "RoomsRail(",
        "MemoriesRail(",
        "onCreatePost",
    ):
        if seam not in create_text:
            errors.append(f"Create destination lost truthful existing-flow seam: {seam}")
    # The Plantupia product decision removed the generic endless Reels feed
    # from Create; real posted videos and 24h Stories still keep their engines.
    if "onOpenReels" in create_text:
        errors.append("Plantupia Create must not restore generic Reels navigation")

app_host_text = APP_HOST.read_text(encoding="utf-8")
for seam in (
    "NovaRoute.Orbit ->",
    "NovaRoute.Create ->",
    "NovaRoute.Library ->",
    "NovaRoute.Health ->",
    "PlantupiaCreationSheet(",
    "NovaRoute.Pulse ->",
    "NovaRoute.Tonight ->",
):
    if seam not in app_host_text:
        errors.append(f"application host is missing approved visual destination: {seam}")

app_destination_text = APP_DESTINATION.read_text(encoding="utf-8")
for seam in (
    "data object Home",
    "data object Orbit",
    "data object Create",
    "data object Inbox",
    "data object Profile",
):
    if seam not in app_destination_text:
        errors.append(f"typed navigation contract is missing primary destination: {seam}")
for stale_destination in ("data object People", "data object Messages"):
    if stale_destination in app_destination_text:
        errors.append(f"typed navigation contract restored stale primary destination: {stale_destination}")

people_text = PEOPLE_SCREEN.read_text(encoding="utf-8")
# People retains shared row/feedback/navigation foundations, but the visible
# header now uses Plantupia's authored editorial type, not Nova's title style.
for seam in (
    "NovaPersonRow(",
    "NovaLoadingState(",
    "NovaEmptyState(",
    "PlantupiaText.pageHeading",
    "PlantupiaEmptyPeopleArt(",
    "plantupiaStyle = true",
    "NovaSpacing.xl",
):
    if seam not in people_text:
        errors.append(f"People bypassed Nova row/feedback/type/spacing seam: {seam}")
if "EmptyPeopleCard(" in people_text:
    errors.append("People restored its feature-local empty card after DS-3 migration")

if not PEOPLE_ROW.is_file():
    errors.append("missing mature People row owner")
else:
    people_row_text = PEOPLE_ROW.read_text(encoding="utf-8")
    for seam in (
        "fun NovaPersonRow(",
        "NovaAvatar(",
        "NovaIconAsset.Verified",
        "NovaIconAsset.Lock",
        "HorizontalDivider(",
        "NovaSpacing.",
    ):
        if seam not in people_row_text:
            errors.append(f"People row bypassed Nova identity/status/spacing seam: {seam}")

if not ICON_ALIASES.is_file():
    errors.append("missing app-owned communication icon aliases")
else:
    aliases = ICON_ALIASES.read_text(encoding="utf-8")
    if "package com.nova.app.ui.icons" not in aliases:
        errors.append("communication icon aliases must stay in the app-owned ui.icons namespace")
    for seam in (
        "val Icons.Filled.CallEnd: ImageVector",
        "val Icons.Filled.Mic: ImageVector",
        "val Icons.Filled.Videocam: ImageVector",
        "val Icons.Filled.VolumeUp: ImageVector",
        "NovaCommunicationIcons.CallEnd",
        "NovaCommunicationIcons.Mic",
        "NovaCommunicationIcons.Video",
        "NovaCommunicationIcons.VolumeUp",
    ):
        if seam not in aliases:
            errors.append(f"app-owned communication icon alias seam changed: {seam}")

activity = CALL_ACTIVITY.read_text(encoding="utf-8")
for seam in (
    "import com.nova.app.ui.icons.NovaIcon",
    "import com.nova.app.ui.icons.NovaIconAsset",
    "NovaIconAsset.CallEnd",
    "NovaIconAsset.CallAudio",
    "NovaIconAsset.CallVideo",
    "NovaIconAsset.Microphone",
    "NovaIconAsset.VolumeOn",
    "NovaIconAsset.Refresh",
):
    if seam not in activity:
        errors.append(f"CallActivity bypassed Nova communication icon catalog: {seam}")

for legacy_usage in (
    "Icons.Filled.CallEnd",
    "Icons.Filled.Mic",
    "Icons.Filled.Videocam",
    "Icons.Filled.VolumeUp",
):
    if legacy_usage in activity:
        errors.append(f"CallActivity restored legacy communication icon usage: {legacy_usage}")

# Plantupia's public-facing profile contract is one intentionally shared
# moments section. The Nova Reels/Reposts implementation may remain for data
# compatibility, but must not be surfaced by Me or visited Person routes.
PERSON_SCREEN = MAIN / "com/nova/app/feature/people/PersonScreen.kt"
visitor_profile_text = PERSON_SCREEN.read_text(encoding="utf-8")
for seam in (
    "PlantupiaProfileSectionHeading(",
    "PlantupiaProfileSocialStats(",
    "plantupiaMomentsOnly = true",
    "privacyResolved && privacyState.canViewContent",
):
    if seam not in visitor_profile_text:
        errors.append(f"Visitor profile lost Plantupia shared experience or privacy gate: {seam}")
CONTENT_TABS = MAIN / "com/nova/app/ui/components/NovaProfileContentTabs.kt"
PAGED_GRID = MAIN / "com/nova/app/ui/components/NovaPagedProfilePostsGrid.kt"
for profile_path in (PROFILE_SCREEN, PERSON_SCREEN):
    source = profile_path.read_text(encoding="utf-8")
    if "plantupiaMomentsOnly = true" not in source:
        errors.append(f"{profile_path.name} restored Nova's Reels/Posts/Reposts profile tabs")
tabs_source = CONTENT_TABS.read_text(encoding="utf-8")
if "if (plantupiaMomentsOnly)" not in tabs_source or "ProfilePosts(" not in tabs_source:
    errors.append("Plantupia single-moments display path is missing")
if PAGED_GRID.read_text(encoding="utf-8").count("plantupiaMomentsOnly = plantupiaMomentsOnly") != 2:
    errors.append("Both owner and visitor paging wrappers must forward Plantupia moments mode")

if errors:
    print("Shared UI architecture check failed:")
    for error in errors:
        print(f"- {error}")
    sys.exit(1)

print("Shared UI architecture check passed.")
