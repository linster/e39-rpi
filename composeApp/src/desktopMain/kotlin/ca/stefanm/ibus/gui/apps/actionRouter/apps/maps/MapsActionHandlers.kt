package ca.stefanm.ibus.gui.apps.actionRouter.apps.maps

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionRecipient
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionResult
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionSubject
import ca.stefanm.ibus.gui.apps.actionRouter.actions.ActionVerb
import ca.stefanm.ibus.gui.apps.actionRouter.actions.TypedActionHandler
import ca.stefanm.ibus.gui.apps.actionRouter.actions.awaitSidePaneSelection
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

    override suspend fun handleTyped(subject: ActionSubject.LocationSubject): ActionResult {
        val location = subject.resolveLocation().getOrElse { err ->
            return ActionResult.Failed(err.message ?: "Could not resolve location", err)
        }

        val chosenPoint = awaitSidePaneSelection<GuidanceService.RoutePoint>(modalMenuService) { onSelected, onCancelled ->
            @Composable {
                SidePanelMenu.SmoothScrollSidePanelMenu(
                    title = "Navigate",
                    tag = "GuidanceNavigateActionHandler:pickPoint",
                    onGoBack = onCancelled,
                    text = @Composable {
                        InfoLabel(subject.displayName)
                        InfoLabel("%.5f, %.5f".format(location.latitude, location.longitude))
                    },
                    buttons = listOf(
                        TextMenuItem("Use as End", onClicked = { onSelected(GuidanceService.RoutePoint.END) }),
                        TextMenuItem("Use as Start", onClicked = { onSelected(GuidanceService.RoutePoint.START) }),
                    ),
                )
            }
        } ?: return ActionResult.Cancelled()

        val state = guidanceService.getInstantaneousGuidanceSessionState()
        if (state != GuidanceSession.SessionState.SETTING_UP &&
            state != GuidanceSession.SessionState.READY_TO_CALCULATE
        ) {
            val confirmed = awaitSidePaneSelection<Boolean>(modalMenuService) { onSelected, onCancelled ->
                @Composable {
                    SidePanelMenu.SidePanelMenu(
                        title = "Replace the current route?",
                        text = @Composable {
                            if (state == GuidanceSession.SessionState.IN_GUIDANCE) {
                                InfoLabel("Guidance will end.")
                            }
                            InfoLabel("${if (chosenPoint == GuidanceService.RoutePoint.START) "Start" else "End"}: ${subject.displayName}")
                        },
                        buttons = listOf(
                            TextMenuItem("Keep It", onClicked = onCancelled),
                            TextMenuItem("Replace", onClicked = { onSelected(true) }),
                        ),
                    )
                }
            } ?: false
            if (!confirmed) {
                return ActionResult.Cancelled()
            }
        }

        guidanceService.replacePoint(chosenPoint, location)
        navigationNodeTraverser.navigateToNode(GuidanceSetupScreen::class.java)
        return ActionResult.Handled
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
