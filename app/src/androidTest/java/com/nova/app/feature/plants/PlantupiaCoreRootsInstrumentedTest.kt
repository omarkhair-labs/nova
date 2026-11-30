package com.nova.app.feature.plants

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.util.Log
import android.os.SystemClock
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.espresso.Espresso.pressBack
import androidx.test.platform.app.InstrumentationRegistry
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.memory.MemoryCache
import com.nova.app.MainActivity
import com.nova.app.core.auth.NovaSessionStore
import com.nova.app.core.messaging.NovaMessagingRepository
import com.nova.app.core.network.ApiResult
import com.nova.app.core.network.NovaApiClient
import com.nova.app.feature.auth.data.remote.AuthRemoteDataSource
import com.nova.app.feature.plants.data.PlantupiaRepository
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Navigation through the real app against the guarded disposable seed.
 * Consumer writes and photographs live only in this disposable backend.
 */
class PlantupiaCoreRootsInstrumentedTest {
    // A real network response must not resume Compose on its dispatcher and
    // create an Android window away from the UI thread during instrumentation.
    @get:Rule val compose = createEmptyComposeRule(effectContext = StandardTestDispatcher())
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private lateinit var fixture: JSONObject
    private var scenario: ActivityScenario<MainActivity>? = null
    private var activeJourneyVideo: String? = null

    @Before fun requireDisposableLocalFixture() {
        val origin = URI(NovaMessagingRepository.PRODUCTION_API_URL)
        require(context.packageName == "com.omarkhair70.nova.qa") {
            "Core-root proof requires the isolated QA application."
        }
        require(origin.scheme == "http" && origin.host in setOf("127.0.0.1", "localhost", "10.0.2.2") &&
            origin.path == "/api/v1/" && origin.userInfo == null && origin.query == null && origin.fragment == null) {
            "Core-root proof requires an explicit loopback QA API."
        }
        val file = File(context.filesDir, "core-roots-local-qa.json")
        require(file.isFile) { "The private disposable seed fixture is required." }
        fixture = runCatching {
            JSONObject(file.readText()).also { parsed ->
                require(parsed.optBoolean("synthetic"))
                for (role in listOf("customer", "staff")) {
                    val account = parsed.getJSONObject("accounts").getJSONObject(role)
                    require(account.getString("email").endsWith("@plantupia.example.test") &&
                        account.getString("password").isNotBlank())
                }
                val ids = parsed.getJSONArray("plant_ids")
                require(ids.length() == 7)
                for (index in 0 until ids.length()) UUID.fromString(ids.getString(index))
                UUID.fromString(parsed.getString("space_id"))
            }
        }.getOrElse {
            // JSON parser exceptions may include the input, which contains secrets.
            throw AssertionError("The private fixture must match the guarded synthetic seven-plant seed.")
        }
        NovaSessionStore(context).logout()
    }

    @After fun closeOwnedSession() {
        stopJourneyVideo()
        scenario?.close()
        scenario = null
        if (::fixture.isInitialized) NovaSessionStore(context).logout()
    }

    @Test fun customerCanReachAllCurrentRootsAndReturnWithoutCreatingRecords() {
        val repository = openSeedAccount("customer")
        val initialPlants = runBlocking { repository.plants() }
        assertTrue("The unclaimed seed customer must have an empty inventory.",
            initialPlants is ApiResult.Success && initialPlants.value.isEmpty())

        awaitText("Your first plant")
        capture("01-customer-today")
        tab("Plants")
        awaitText("My plants")
        awaitText("Your first plant")
        capture("02-customer-plants")

        clickText("Create")
        awaitText("Create care task")
        capture("03-create")
        clickText("Share with the Circle")
        scrollToText("Explore the Circle")
        capture("04-create-public")
        clickText("Explore the Circle")
        awaitText("Circle")
        scrollToText("No questions yet")
        capture("05-circle")

        clickText("Shared moments")
        awaitText("Back to Circle")
        scrollToText("Your circle is quiet")
        capture("06-circle-moments")
        clickText("Back to Circle")
        // The restored lazy list may be below its title at 2x text. Prove the
        // Circle title is reachable and displayed, without requiring a reset
        // of the user’s previously selected scroll position.
        scrollToText("Circle").assertIsDisplayed()
        openProfile()
        awaitText("Your private places")
        compose.onNodeWithContentDescription("Settings").assertIsDisplayed()
        compose.onNodeWithContentDescription("Messages").assertIsDisplayed()
        capture("07-profile")
        clickText("Circle profile")
        compose.onNodeWithText("Your private places").assertDoesNotExist()
        scrollToText("Edit public profile")
        capture("08-profile-public")
        clickText("Private world")
        awaitText("Your private places")
        compose.onNodeWithText("Edit public profile").assertDoesNotExist()

        clickDescription("Settings")
        awaitText("Settings")
        capture("09-settings")
        clickText("About Plantupia")
        awaitText("NATURE & ARCHITECTURE")
        capture("10-settings-about")
        clickText("Done")
        pressBack()
        awaitText("My Plantupia")

        clickText("Shop")
        awaitText("Search products")
        scrollToText("No products are currently published for this account.").assertIsDisplayed()
        capture("11-shop-empty")
        clickText("Cart", substring = true)
        awaitText("Your cart")
        scrollToText("Nothing saved yet")
        capture("12-shop-cart")

        tab("Health")
        awaitText("Plant health")
        clickText("Open Plantupia assistant")
        awaitText("Ask Plantupia")
        // This seed has no paid/preview entitlement or configured AI provider.
        // Capture its real unavailable/access surface, without sending a question.
        awaitNoProgress()
        revealGeneralContext()
        capture("13-ask")
        awaitNode(hasText("General care") and hasClickAction()).assertIsDisplayed().performClick()
        awaitText("Choose a plant").assertIsDisplayed()
        capture("13a-ask-picker")
        awaitNode(hasText("Done") and hasClickAction()).assertIsDisplayed().performClick()
        awaitText("Ask Plantupia")
        tab("Today")
        awaitText("Your first plant")
        capture("14-today-return")

        val finalPlants = runBlocking { repository.plants() }
        assertTrue("Navigation must not create or claim a plant.",
            finalPlants is ApiResult.Success && finalPlants.value.isEmpty())
        val cart = runBlocking { repository.demoGet("commerce/cart/") }
        assertTrue("The real customer cart must remain empty.",
            cart is ApiResult.Success && cart.value.optJSONArray("results")?.length() == 0)
    }

    @Test fun existingOwnerCanReadPopulatedSpacesAndPrivateProfileWithoutChangingInventory() {
        val repository = openSeedAccount("staff")
        val plantResponse = runBlocking { repository.plants() }
        assertTrue("Seed owner inventory must load from the local API.", plantResponse is ApiResult.Success)
        val plants = (plantResponse as ApiResult.Success).value
        val expectedIds = fixture.getJSONArray("plant_ids").let { ids ->
            (0 until ids.length()).map { ids.getString(it) }.toSet()
        }
        assertTrue("The original seven plant identities must remain intact.",
            plants.map { it.id }.toSet() == expectedIds)
        val spaceResponse = runBlocking { repository.spaces() }
        assertTrue("Seed owner space must load from the local API.", spaceResponse is ApiResult.Success)
        val spaces = (spaceResponse as ApiResult.Success).value
        val ownSpace = spaces.singleOrNull { it.id == fixture.getString("space_id") }
        assertTrue("The original synthetic space must be accessible to its owner.", ownSpace != null)

        awaitText("No check-ins due")
        startJourneyVideo("03-collection-space-care")
        capture("15-owner-today")
        compose.onNodeWithText("Enter this place").assertDoesNotExist()
        compose.onNodeWithText("Living Atlas", substring = true).assertDoesNotExist()
        val todayFocus = requireNotNull(todayCollectionFocus(plants))
        scrollToText("From your collection")
        capture("15a-owner-today-collection")
        clickText("Open plant →")
        awaitText(todayFocus.name)
        awaitNode(hasText("Overview") and SemanticsMatcher.expectValue(SemanticsProperties.Role,Role.Tab)).assertIsSelected()
        clickText("← Back to space")
        tab("Plants")
        awaitText("My plants")
        clickText("Spaces")
        scrollToText(requireNotNull(ownSpace).name).assertIsDisplayed()
        capture("16-owner-plants")
        clickText("See plants in this space")
        openProfile()
        awaitText("My Plantupia")
        compose.onNodeWithContentDescription("Settings").assertIsDisplayed()
        compose.onNodeWithContentDescription("Messages").assertIsDisplayed()
        scrollToText("${spaces.size} ${if (spaces.size == 1) "space" else "spaces"} · ${plants.count { it.active }} plants")
        capture("17-owner-profile")

        // The existing seed attaches its first sample guide to this exact UUID.
        // Read the real specimen and source note; never fabricate a guide topic.
        val specimen = plants.single { it.id == fixture.getJSONArray("plant_ids").getString(0) }
        val guideResponse = runBlocking { repository.careGuide(specimen.id) }
        assertTrue("The disposable sample guide must load from the local API.",
            guideResponse is ApiResult.Success)
        val guide = (guideResponse as ApiResult.Success).value
        assertTrue("The sample source note must remain explicitly synthetic and unapproved.",
            guide.version != null && guide.instructions.startsWith("SYNTHETIC QA DEMO — NOT APPROVED BY PLANTUPIA.") &&
                guide.sourceReference.contains("SYNTHETIC QA"))
        val initialHistory = runBlocking { repository.historyPage(specimen.id) }
        assertTrue("The original sample plant has no saved care events.",
            initialHistory is ApiResult.Success && initialHistory.value.events.isEmpty())

        tab("Plants")
        clickDescription("Open plant: ${specimen.name}")
        val chapterRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        awaitNode(hasText("Overview") and chapterRole).assertIsSelected()
        // Keep the actual tab row in the frame: large-text clipping must be
        // reviewed in the original image, not hidden by a lower-body capture.
        scrollToText("Overview", clickable = true).assertIsSelected()
        compose.onNode(hasText("Care") and chapterRole).assertIsDisplayed()
        compose.onNode(hasText("History") and chapterRole).assertIsDisplayed()
        awaitText(specimen.name)
        capture("18-owner-plant-detail")

        clickText("Care")
        compose.onNode(hasText("Care") and chapterRole).assertIsSelected()
        scrollToText("CARE & OBSERVATIONS")
        capture("19-owner-plant-care")

        clickText("Overview")
        // The overview's record entry must reach the same empty private history.
        clickText("History →")
        compose.onNode(hasText("History") and chapterRole).assertIsSelected()
        scrollToText("No field notes yet")
        capture("20-owner-plant-history")

        // The empty field book leads to the existing editor without saving a record.
        clickText("Record care")
        compose.onNode(hasText("Care") and chapterRole).assertIsSelected()
        scrollToText("What would you like to record?")
        clickText("Close care actions ↑")
        clickText("Care guide")
        awaitText("Reviewed care")
        clickText("Read complete care notes")
        awaitText("Show less")
        scrollToText("SYNTHETIC QA DEMO — NOT APPROVED BY PLANTUPIA.", substring = true)
        capture("21-owner-plant-guide")
        pressBack()
        clickText("Overview")
        clickText("← Back to space")
        awaitNode(hasContentDescription("Open plant: ${specimen.name}"))

        val finalHistory = runBlocking { repository.historyPage(specimen.id) }
        assertTrue("Reading care chapters and the guide must not record care.",
            finalHistory is ApiResult.Success && finalHistory.value.events.isEmpty())
        val after = runBlocking { repository.plants() }
        assertTrue("Read-only navigation must retain the original inventory.",
            after is ApiResult.Success && after.value.map { it.id }.toSet() == expectedIds &&
                after.value.associate { it.id to it.active } == plants.associate { it.id to it.active })
    }

    @Test fun retiredVisualToolsStayAbsentAndOrdinaryCaptureStillWorks() {
        val repository = openSeedAccount("staff")
        val id = fixture.getString("space_id")
        val specimenId = fixture.getJSONArray("plant_ids").getString(0)
        val payload = JSONObject("""
            {"base_revision":0,"width_m":4,"length_m":3,
             "plants":[{"plant_id":"$specimenId","x_m":3.7,"y_m":1.5}],
             "windows":[{"id":"East window","x_m":4,"y_m":1.5}]}
        """.trimIndent())
        val original = runBlocking { repository.room(id) }
        assertTrue("The disposable room must be available.", original is ApiResult.Success)
        val initialRevision = (original as ApiResult.Success).value.revision
        if (initialRevision == 0) {
            val first = JSONObject(payload.toString()).put("length_m", 2.8)
            val saved = runBlocking { repository.saveRoom(id, first) }
            assertTrue("The first layout must be acknowledged.", saved is ApiResult.Success && saved.value == 1)
            val revised = runBlocking { repository.saveRoom(id, payload.put("base_revision", 1)) }
            assertTrue("The updated layout must be acknowledged.", revised is ApiResult.Success && revised.value == 2)
        } else {
            assertTrue("Only both expected layouts may exist on this repeat pass.", initialRevision == 2)
        }
        // An existing reported layout is retained on the server, but cannot be
        // opened from the customer app even with the older QA capability flags.
        tab("Plants")
        awaitText("My plants")
        compose.onNodeWithText("Explore this place").assertDoesNotExist()
        compose.onNodeWithText("Map of your place").assertDoesNotExist()
        capture("22-place-without-survey")
        clickDescription("Open plant: Synthetic plant 01")
        awaitText("Synthetic plant 01")
        compose.onNodeWithText("More visual tools").assertDoesNotExist()
        compose.onNodeWithText("Observe this plant").assertDoesNotExist()
        compose.onNodeWithText("Living Lens", substring = true).assertDoesNotExist()
        clickText("History")
        scrollToText("No field notes yet")
        compose.onNodeWithText("Choose two recorded photos").assertDoesNotExist()
        capture("23-plain-private-history")
        val unchanged = runBlocking { repository.room(id) }
        assertTrue("Retirement must not delete prior layout records.",
            unchanged is ApiResult.Success && unchanged.value.revision == 2 &&
                unchanged.value.plants.single().id == specimenId && unchanged.value.plants.single().x == 3.7)
        clickText("Care")
        clickText("Record care")
        clickText("Add a note, photo or optional next check", substring = true)
        clickText("Add a photo of your observation")
        scrollToText("Allow camera", clickable = true)
        compose.onNodeWithText("Match earlier view", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Live outline", substring = true).assertDoesNotExist()
        capture("24-capture-permission")
        pressBack()
        assertTrue("Entering and leaving capture creates no private record.",
            (runBlocking { repository.historyPage(specimenId) } as? ApiResult.Success)?.value?.events?.isEmpty() == true)
    }

    @Test fun recordedCalendarDayReturnsFromAskToTheSameVisit() {
        val repository = openSeedAccount("staff")
        val plantId = fixture.getJSONArray("plant_ids").getString(6)
        val today = java.time.LocalDate.now()
        val day = today.withDayOfMonth(1)
        val marker = "Synthetic calendar navigation visit"
        val existing = runBlocking { repository.historyPage(plantId, observedOn = day) }
        assertTrue(existing is ApiResult.Success)
        if ((existing as ApiResult.Success).value.events.none { it.note == marker }) {
            val record = JSONObject().put("kind", "observation").put("note", marker)
                .put("observed_at", day.toString() + "T10:00:00Z")
            assertTrue(runBlocking { repository.demoPost("plants/$plantId/events/", record) } is ApiResult.Success)
        }
        tab("Plants")
        clickDescription("Open care schedule")
        clickText("Month")
        val locale = InstrumentationRegistry.getInstrumentation().targetContext.resources.configuration.locales[0]
        val dayLabel = day.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", locale))
        val chooseDate = hasText("Choose date ·", substring = true) and hasClickAction()
        val compact = compose.onAllNodes(chooseDate).fetchSemanticsNodes().isNotEmpty()
        val shortDay = day.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM yyyy", locale))
        if (compact) {
            awaitNode(chooseDate).performScrollTo().performClick()
            clickText(shortDay)
        } else {
            awaitNode(hasContentDescription("$dayLabel,", substring = true)).performScrollTo().performClick()
        }
        clickText("Observation recorded")
        awaitText("Records from $day")
        scrollToText(marker)
        clickText("Ask about this history")
        awaitText("Here for Synthetic plant 07")
        pressBack()
        scrollToText(marker)
        clickText("← Back to calendar")
        awaitText("My care schedule")
        if (compact) awaitText("Choose date · $shortDay")
        else awaitNode(hasContentDescription("$dayLabel,", substring = true)).assertIsSelected()
        scrollToText("Observation recorded")
        capture("25-calendar-visit-return")
    }

    @Test fun consumerLibrarySpaceAndCareTaskUseRealRecords() {
        val suffix = UUID.randomUUID().toString().take(8)
        val result = runBlocking {
            AuthRemoteDataSource(NovaApiClient(NovaMessagingRepository.PRODUCTION_API_URL)).register(
                "consumer-$suffix@plantupia.example.test", "Local-fixture-$suffix!", "qa_consumer_$suffix", "Consumer QA",
            )
        }
        assertTrue("A disposable user must register on loopback.", result is ApiResult.Success)
        val session = (result as ApiResult.Success).value
        val store = NovaSessionStore(context)
        assertTrue(store.save(store.beginLogin(), session))
        PlantupiaOnboardingStore(context, session.user.id).step = 0
        val repository = PlantupiaRepository(context)
        scenario = ActivityScenario.launch(MainActivity::class.java)

        awaitText("A place for what grows")
        startJourneyVideo("01-onboarding-library-and-add-plant")
        capture("26-consumer-onboarding")
        clickText("Continue")
        scenario!!.recreate()
        awaitText("Where do you grow?")
        clickText("Indoors")
        capture("26a-consumer-preferences")
        clickText("Use approximate location")
        dismissLocationPermission()
        awaitText("Enter a city or area below, or continue without a location.")
        fillScenario("City or area (optional)", "Beni Suef")
        clickText("Continue")
        clickText("Explore the botanical library")
        awaitText("Botanical library")
        scrollToText("Indoor plants").assertIsDisplayed()
        capture("27-consumer-library")
        val botanicalSearch = awaitNode(hasTestTag("botanical-search") and hasSetTextAction())
        val arguments = InstrumentationRegistry.getArguments()
        val liveSpecies = arguments.getString("botanicalLiveScientificName")?.replace('_', ' ')
        if (!liveSpecies.isNullOrBlank()) {
            val search = arguments.getString("botanicalLiveSearch")?.replace('_', ' ') ?: liveSpecies
            clickText("All taxonomy")
            botanicalSearch.performScrollTo().performTextReplacement(search)
            closeSoftKeyboard()
            val page = runBlocking { repository.speciesPage(search, "", global = true) } as ApiResult.Success
            val match = page.value.species.first { it.scientificName == liveSpecies }
            assertTrue("The imported species must have an attributed published photograph.", match.photo != null)
            val importedRow = awaitNode(hasTestTag("botanical-species-${match.key}") and hasClickAction())
            capture("27a-global-taxonomy")
            importedRow.performClick()
            awaitText("Add to my plants")
            awaitNode(hasContentDescription(liveSpecies)).performScrollTo().assertIsDisplayed()
            capture("27b-imported-species")
            scrollToText("Checklist and attribution")
            if (search == "Philodendron pertusum") scrollToText("GBIF")
            capture("27c-reference-attribution")
            pressBack()
            clickText("Illustrated library")
        }
        botanicalSearch.performScrollTo().performTextReplacement("Monstera deliciosa")
        closeSoftKeyboard()
        val libraryMatch = runBlocking { repository.speciesPage("Monstera deliciosa", "", 0) } as? ApiResult.Success
        assertTrue("The authenticated backend must find the starter Monstera profile.",
            libraryMatch?.value?.species?.any { it.key == "monstera-deliciosa" } == true)
        val speciesRow = hasTestTag("botanical-species-monstera-deliciosa") and hasClickAction()
        compose.waitUntil(30_000) {
            compose.onAllNodes(speciesRow).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty() ||
                runCatching { compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToNode(speciesRow) }.isSuccess
        }
        awaitNode(speciesRow).assertIsDisplayed().performClick()
        awaitText("Add to my plants")
        awaitNode(hasContentDescription("Monstera deliciosa")).performScrollTo().assertIsDisplayed()
        capture("28-consumer-species")
        clickText("Add to my plants")
        awaitText("Add space")
        clickText("Indoor")
        clickText("Custom")
        fillScenario("Space name *", "QA Reading room")
        capture("29-consumer-space")
        clickText("Continue")
        awaitText("Beni Suef")
        clickText("Create space & continue")
        awaitText("A name and a place")
        fillScenario("Plant name *", "QA Monstera")
        clickText("Continue")
        capture("30-consumer-plant")
        clickText("Add plant")
        awaitText("Overview")
        awaitText("QA Monstera")
        startJourneyVideo("02-private-photos-care-and-health")

        val created = (runBlocking { repository.plants() } as ApiResult.Success).value.single()
        val image = File.createTempFile("qa-private-event-", ".jpg", context.cacheDir)
        try {
            val bitmap = Bitmap.createBitmap(540, 540, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.rgb(226, 234, 218))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(33, 75, 55); textSize = 34f }
            canvas.drawOval(92f, 95f, 445f, 350f, paint)
            canvas.drawText("QA PHOTO FIXTURE", 105f, 428f, paint)
            image.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            bitmap.recycle()
            val result = runBlocking {
                repository.recordWithPhoto(created.id, "observation", "QA private photo", Uri.fromFile(image))
            }
            assertTrue("The disposable backend must save the private photograph.", result is ApiResult.Success)
            runBlocking { repository.confirmSubmission(created.id, "event", (result as ApiResult.Success).value) }
        } finally {
            image.delete()
        }
        val history = runBlocking { repository.historyPage(created.id) } as ApiResult.Success
        val photo = history.value.events.single { it.note == "QA private photo" }
        loadLoopbackPhoto(photo.photoUrl)
        clickText("← Back to space")
        clickDescription("Open plant: QA Monstera")
        clickText("History →")
        clickText("Photos")
        scrollToText("Private photo history")
        val portrait = awaitNode(hasTestTag("plantupia-history-photo-${photo.id}") and hasClickAction())
        portrait.performScrollTo().assertIsDisplayed()
        capture("35-private-photo-history")
        portrait.performClick()
        pressBack()

        clickText("Create")
        clickText("Create care task")
        clickText("Clean leaves")
        capture("31-consumer-task")
        clickText("Schedule task")
        compose.waitUntil(30_000) {
            val list = runBlocking { repository.plants() } as? ApiResult.Success
            list?.value?.singleOrNull()?.nextFollowUpOn?.isNotBlank() == true
        }
        clickText("Complete task")
        clickText("Save completed task")
        compose.waitUntil(30_000) {
            val result = runBlocking { repository.historyPage(created.id) } as? ApiResult.Success
            result?.value?.events?.any { it.kind == "outcome" && it.note.startsWith("Completed:") } == true
        }
        scrollToText("Find a saved note or date")
        scrollToText("Completed: Clean leaves", substring = true)
        compose.waitForIdle()
        scrollToText("Completed: Clean leaves", substring = true).assertIsDisplayed()
        capture("36-completed-care-task")
        tab("Health")
        clickText("Roots")
        clickText("Possible root rot")
        scrollToText("University of Maryland Extension")
        clickText("Leaves")
        clickText("Spider mites")
        awaitNode(hasContentDescription("Tetranychus urticae")).performScrollTo().assertIsDisplayed()
        capture("32-consumer-health")
        val plants = runBlocking { repository.plants() } as ApiResult.Success
        assertTrue(plants.value.single().name == "QA Monstera")

        clickText("Create")
        clickText("Add plant")
        awaitText("Identify from a photo")
        clickText("Add without a species")
        fillScenario("Plant name *", "QA retained draft")
        clickText("Create a new space")
        clickText("Outdoor")
        clickText("Balcony")
        capture("33-consumer-inline-new-space")
        clickText("Continue")
        clickText("Create space & continue")
        awaitText("A name and a place")
        awaitText("QA retained draft")
        scrollToText("Balcony").assertIsDisplayed()
        capture("34-consumer-draft-restored")
        clickText("Cancel")
        stopJourneyVideo()
    }

    private fun loadLoopbackPhoto(photoUrl: String) {
        val imageUri = URI(photoUrl)
        val apiUri = URI(NovaMessagingRepository.PRODUCTION_API_URL)
        require(imageUri.scheme == apiUri.scheme && imageUri.authority == apiUri.authority &&
            imageUri.userInfo == null && imageUri.path.startsWith("/media/")) {
            "The disposable QA photograph must come from its own loopback backend."
        }

        val connection = imageUri.toURL().openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 5000
        connection.readTimeout = 5000
        val photograph = try {
            check(connection.responseCode == 200 && connection.contentType.startsWith("image/"))
            checkNotNull(connection.inputStream.use(BitmapFactory::decodeStream))
        } finally {
            connection.disconnect()
        }
        // The runner has no active default network. Coil may otherwise try only its
        // cache; seed that cache with the actual image retrieved from the local app.
        val cache = checkNotNull(SingletonImageLoader.get(context).memoryCache)
        cache[MemoryCache.Key(photoUrl)] = MemoryCache.Value(photograph.asImage())
    }

    private fun startJourneyVideo(name: String) {
        if (InstrumentationRegistry.getArguments().getString("plantupiaRecord") != "true") return
        stopJourneyVideo()
        Log.i("PlantupiaJourney", "begin $name")
        activeJourneyVideo = name
    }

    private fun stopJourneyVideo() {
        activeJourneyVideo?.let { Log.i("PlantupiaJourney", "end $it") }
        activeJourneyVideo = null
    }

    private fun dismissLocationPermission() {
        fun findDeny(node: android.view.accessibility.AccessibilityNodeInfo?): android.view.accessibility.AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.viewIdResourceName?.endsWith(":id/permission_deny_button") == true) return node
            for (index in 0 until node.childCount) findDeny(node.getChild(index))?.let { return it }
            return null
        }
        compose.waitUntil(15_000) {
            val deny = findDeny(instrumentation.uiAutomation.rootInActiveWindow)
            deny?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) == true ||
                compose.onAllNodes(hasText("Enter a city or area below, or continue without a location."))
                    .fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
    }

    private fun fillScenario(label: String, value: String) {
        val field = scrollToText(label)
        field.performTextReplacement(value)
        closeSoftKeyboard()
    }

    private fun openSeedAccount(role: String): PlantupiaRepository {
        val account = fixture.getJSONObject("accounts").getJSONObject(role)
        val response = runCatching {
            runBlocking {
                AuthRemoteDataSource(NovaApiClient(NovaMessagingRepository.PRODUCTION_API_URL))
                    .login(account.getString("email"), account.getString("password"))
            }
        }.getOrElse { throw AssertionError("Local seed authentication did not complete.") }
        // Never stringify auth results or fixture contents into public CI output.
        assertTrue("The existing disposable seed account must authenticate.", response is ApiResult.Success)
        val session = (response as ApiResult.Success).value
        assertTrue("Only the synthetic seed identity may be used.", session.user.username.startsWith("qa_"))
        val store = NovaSessionStore(context)
        assertTrue("The local session must belong to this login.", store.save(store.beginLogin(), session))
        val repository = PlantupiaRepository(context)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        tab("Today")
        return repository
    }

    private fun awaitText(text: String): SemanticsNodeInteraction = awaitNode(hasText(text))

    private fun awaitNode(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        // An Activity transition can briefly have no Compose root. Keep polling
        // within this deadline; actual missing content still fails the proof.
        compose.waitUntil(30_000) {
            compose.onAllNodes(matcher).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
        return compose.onAllNodes(matcher).onFirst()
    }

    private fun tab(label: String) {
        val matcher = hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        awaitNode(matcher).assertIsDisplayed().performClick()
        compose.onAllNodes(matcher).onFirst().assertIsSelected()
    }

    private fun scrollToText(text: String, substring: Boolean = false, clickable: Boolean = false): SemanticsNodeInteraction {
        val matcher = hasText(text, substring = substring).let { if (clickable) it and hasClickAction() else it }
        val deadline = SystemClock.elapsedRealtime() + 30_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()) {
                val node = compose.onAllNodes(matcher).onFirst()
                if (runCatching { node.assertIsDisplayed() }.isSuccess) return node
                return node.performScrollTo().assertIsDisplayed()
            }
            // Lazy roots do not compose off-screen rows until they are requested.
            // Eager vertical forms already expose their children above.
            val lists = compose.onAllNodes(hasScrollToIndexAction())
            if (lists.fetchSemanticsNodes().isNotEmpty()) {
                runCatching { lists.onFirst().performScrollToNode(matcher) }
            }
            SystemClock.sleep(150)
        }
        throw AssertionError("Expected native content was not reachable: $text")
    }

    private fun clickText(text: String, substring: Boolean = false) {
        scrollToText(text, substring, clickable = true).performClick()
    }

    private fun clickDescription(description: String) {
        awaitNode(hasContentDescription(description)).performScrollTo().assertIsDisplayed().performClick()
    }

    private fun openProfile() {
        clickDescription("Open your profile")
        awaitText("My Plantupia")
    }

    private fun awaitNoProgress() {
        val progress = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
        compose.waitUntil(30_000) { compose.onAllNodes(progress).fetchSemanticsNodes().isEmpty() }
    }

    private fun revealGeneralContext() {
        val label = hasText("General care")
        val scroller = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and
            hasAnyDescendant(label)
        repeat(4) {
            if (runCatching { compose.onNode(label).assertIsDisplayed() }.isSuccess) return
            compose.onNode(scroller).performTouchInput { swipeUp() }
        }
        compose.onNode(label).assertIsDisplayed()
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        // Semantics can settle before the native window/navigation frame does.
        SystemClock.sleep(350)
        val config = context.resources.configuration
        val directory = File(context.filesDir, "craft-evidence").apply { mkdirs() }
        val screenshot = requireNotNull(instrumentation.uiAutomation.takeScreenshot()) {
            "The actual emulator frame must be capturable."
        }
        File(directory, "$name-${config.screenWidthDp}dp-font${config.fontScale}.png").outputStream().use {
            assertTrue("The native screenshot must be written completely.",
                screenshot.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
