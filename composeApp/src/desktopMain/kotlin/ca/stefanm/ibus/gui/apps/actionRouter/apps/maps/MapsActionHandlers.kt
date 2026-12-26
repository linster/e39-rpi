package ca.stefanm.ibus.gui.apps.actionRouter.apps.maps

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.actions.TypedActionHandler
import ca.stefanm.ibus.gui.map.guidance.GuidanceService
import ca.stefanm.ibus.gui.map.guidance.GuidanceSession
import ca.stefanm.ibus.gui.map.guidance.setupScreens.GuidanceSetupScreen
import ca.stefanm.ibus.gui.map.mapScreen.MapScreen
import ca.stefanm.ibus.gui.map.mapScreen.MapScreenParameters
import ca.stefanm.ibus.gui.map.places.FoundMapPoi
import ca.stefanm.ibus.gui.map.places.MapPoi
import ca.stefanm.ibus.gui.map.poi.PoiRepository
import ca.stefanm.ibus.gui.map.widget.MapScale
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import com.javadocmd.simplelatlng.LatLng
import javax.inject.Inject

/** Shows any [ActionSubject.LocationSubject] on [MapScreen] via 1-entry `PoiBrowser`. */
class MapViewActionHandler @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
) : TypedActionHandler<ActionSubject.LocationSubject>(ActionSubject.LocationSubject::class.java) {

    override val id: String = "maps.view"
    override val verb: ActionVerb = ActionVerb.VIEW
    override val recipient: ActionRecipient = ActionRecipient.MAP
    override val priority: Int = 100

    override fun canHandleTyped(subject: ActionSubject.LocationSubject): Boolean = true

    override fun labelTyped(subject: ActionSubject.LocationSubject): String = "Show on Map"

    override suspend fun handleTyped(subject: ActionSubject.LocationSubject): ActionResult =
        subject.resolveLocation().fold(
            onSuccess = { center ->
                val label = subject.displayName
                val details = buildMap {
                    subject.subtitle?.trim()?.takeIf { it.isNotEmpty() }?.let { put("subtitle", it) }
                    subject.address?.trim()?.takeIf {
                        it.isNotEmpty() && !it.equals(label.trim(), ignoreCase = true)
                    }?.let { put("address", it) }
                    put("coordinates", "%.5f, %.5f".format(center.latitude, center.longitude))
                }
                val found = FoundMapPoi(
                    poi = MapPoi(
                        id = 1L,
                        name = label,
                        location = center,
                        category = null,
                        details = details,
                    ),
                    distanceMeters = 0.0,
                )
                navigationNodeTraverser.navigateToNodeWithParameters(
                    MapScreen::class.java,
                    MapScreenParameters.PoiBrowser(
                        center = center,
                        pois = listOf(found),
                        poiMode = MapScreenParameters.MapScreenOpenMode.PoiBrowser.PoiMode.BrowseOfferNavigation,
                        preSelected = found,
                        initialScale = MapScale.METERS_400,
                    ),
                )
                ActionResult.Handled
            },
            onFailure = { err ->
                ActionResult.Failed(err.message ?: "Could not resolve location", err)
            },
        )
}

/**
 * Prompts whether to set a [ActionSubject.LocationSubject] as Guidance Start or End
 * (confirming before replacing an active route or running guidance).
 */
class GuidanceNavigateActionHandler @Inject constructor(
    private val guidanceService: GuidanceService,
    private val modalMenuService: ModalMenuService,
    private val navigationNodeTraverser: NavigationNodeTraverser,
) : TypedActionHandler<ActionSubject.LocationSubject>(ActionSubject.LocationSubject::class.java) {

    override val id: String = "maps.navigate"
    override val verb: ActionVerb = ActionVerb.NAVIGATE
    override val recipient: ActionRecipient = ActionRecipient.GUIDANCE
    override val priority: Int = 90

    override fun canHandleTyped(subject: ActionSubject.LocationSubject): Boolean = true

    override fun labelTyped(subject: ActionSubject.LocationSubject): String = "Navigate Here..."

    override suspend fun handleTyped(subject: ActionSubject.LocationSubject): ActionResult =
        subject.resolveLocation().fold(
            onSuccess = { location ->
                showStartOrEndPrompt(subject.displayName, location)
                ActionResult.Handled
            },
            onFailure = { err ->
                ActionResult.Failed(err.message ?: "Could not resolve location", err)
            },
        )

    private fun showStartOrEndPrompt(label: String, location: LatLng) {
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SmoothScrollSidePanelMenu(
                title = "Navigate",
                tag = "GuidanceNavigateActionHandler:pickPoint",
                onGoBack = { modalMenuService.closeSidePaneOverlay(true) },
                text = @Composable {
                    InfoLabel(label)
                    InfoLabel("%.5f, %.5f".format(location.latitude, location.longitude))
                },
                buttons = listOf(
                    TextMenuItem("Use as End", onClicked = {
                        applyOrConfirm(GuidanceService.RoutePoint.END, label, location)
                    }),
                    TextMenuItem("Use as Start", onClicked = {
                        applyOrConfirm(GuidanceService.RoutePoint.START, label, location)
                    }),
                ),
            )
        }
    }

    private fun applyOrConfirm(which: GuidanceService.RoutePoint, label: String, location: LatLng) {
        val state = guidanceService.getInstantaneousGuidanceSessionState()
        if (state == GuidanceSession.SessionState.SETTING_UP ||
            state == GuidanceSession.SessionState.READY_TO_CALCULATE
        ) {
            applyPoint(which, location)
            return
        }
        modalMenuService.showSidePaneOverlay(darkenBackground = true) {
            SidePanelMenu.SidePanelMenu(
                title = "Replace the current route?",
                text = @Composable {
                    if (state == GuidanceSession.SessionState.IN_GUIDANCE) {
                        InfoLabel("Guidance will end.")
                    }
                    InfoLabel("${if (which == GuidanceService.RoutePoint.START) "Start" else "End"}: $label")
                },
                buttons = listOf(
                    TextMenuItem("Keep It", onClicked = { modalMenuService.closeSidePaneOverlay(true) }),
                    TextMenuItem("Replace", onClicked = { applyPoint(which, location) }),
                ),
            )
        }
    }

    private fun applyPoint(which: GuidanceService.RoutePoint, location: LatLng) {
        modalMenuService.closeSidePaneOverlay(true)
        guidanceService.replacePoint(which, location)
        navigationNodeTraverser.navigateToNode(GuidanceSetupScreen::class.java)
    }
}

/** Saves any [ActionSubject.LocationSubject] into the user's POI address book. */
class PoiSaveActionHandler @Inject constructor(
    private val poiRepository: PoiRepository,
) : TypedActionHandler<ActionSubject.LocationSubject>(ActionSubject.LocationSubject::class.java) {

    override val id: String = "maps.savePoi"
    override val verb: ActionVerb = ActionVerb.SAVE
    override val recipient: ActionRecipient = ActionRecipient.POI_ADDRESS_BOOK
    override val priority: Int = 80

    override fun canHandleTyped(subject: ActionSubject.LocationSubject): Boolean = true

    override fun labelTyped(subject: ActionSubject.LocationSubject): String = "Save as POI"

    override suspend fun handleTyped(subject: ActionSubject.LocationSubject): ActionResult =
        subject.resolveLocation().fold(
            onSuccess = { location ->
                poiRepository.savePoiWithNotification(
                    PoiRepository.Poi(
                        name = subject.displayName,
                        location = location,
                        icon = PoiRepository.Poi.PoiIcon.ColoredCircle(Color.Magenta),
                        isVisible = true,
                    )
                )
                ActionResult.Handled
            },
            onFailure = { err ->
                ActionResult.Failed(err.message ?: "Could not resolve location", err)
            },
        )
}
