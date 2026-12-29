package ca.stefanm.ibus.gui.bluetoothPairing.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.docs.BluetoothScreenDocPartition
import ca.stefanm.ibus.gui.bluetoothPairing.stateMachine.PairingManager
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.widgets.BmwSingleLineHeader
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.MenuItem
import javax.inject.Inject

@ScreenDoc(
    screenName = "BtEmptyMenu",
    description = "Bluetooth state machine anchor screen; initializes PairingManager and cleans backstack descendants",
    navigatesTo = [
        ScreenDoc.NavigateTo(MainBtMenu::class, linkDescription = "PairingManager init")
    ]
)
@ScreenDoc.OptionalParameters(
    parameterType = BtEmptyMenu.EmptyMenuParameters::class,
    reason = "Indicates whether this is the initial Bluetooth pairing flow load; defaults to false",
)
@BluetoothScreenDocPartition
@AutoDiscover
class BtEmptyMenu @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val pairingManager: PairingManager
) : NavigationNode<Nothing> {

    data class EmptyMenuParameters(
        //If true, we're loading this menu from the Main Menu.
        //if false, we're loading
        val isInitialLoad : Boolean = true
    )

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = BtEmptyMenu::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { incomingResult ->

        val isInitialLoad =
            (incomingResult?.requestParameters as? EmptyMenuParameters)?.isInitialLoad ?: false

        if (!isInitialLoad) {
            navigationNodeTraverser.cleanupBackStackDescendentsOf(BtEmptyMenu::class.java)
        }

        LaunchedEffect(incomingResult) {
            val result = incomingResult?.result as? UiResult ?: return@LaunchedEffect
            navigationNodeTraverser.consumeIncomingResult()
            pairingManager.onUiResult(result)
        }

        Column {
            BmwSingleLineHeader("Bluetooth")
            FullScreenMenu.TwoColumnFillFromTop(
                leftItems = listOf(MenuItem.SPACER, MenuItem.SPACER),
                rightItems = listOf(MenuItem.SPACER, MenuItem.SPACER)
            )
            LaunchedEffect(true) {
                if (isInitialLoad) {
                    pairingManager.onLoadEmptyBtMenu()
                }
            }
        }
    }
}