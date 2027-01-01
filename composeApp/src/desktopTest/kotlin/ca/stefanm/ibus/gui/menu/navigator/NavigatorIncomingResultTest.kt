package ca.stefanm.ibus.gui.menu.navigator

import androidx.compose.runtime.Composable
import ca.stefanm.ibus.lib.logging.SilentLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

internal class NavigatorIncomingResultTest {

    private class RootNode : NavigationNode<Nothing> {
        override val thisClass: Class<out NavigationNode<Nothing>> = RootNode::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    private class ParentNode : NavigationNode<Nothing> {
        override val thisClass: Class<out NavigationNode<Nothing>> = ParentNode::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    private class FirstChildNode : NavigationNode<String> {
        override val thisClass: Class<out NavigationNode<String>> = FirstChildNode::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    private class SecondChildNode : NavigationNode<Nothing> {
        override val thisClass: Class<out NavigationNode<Nothing>> = SecondChildNode::class.java
        override fun provideMainContent(): @Composable (Navigator.IncomingResult?) -> Unit = {}
    }

    @Test
    fun consumeIncomingResultPreventsReplayAfterNavigatingToAnotherChildAndBack() {
        val root = RootNode()
        val parent = ParentNode()
        val firstChild = FirstChildNode()
        val secondChild = SecondChildNode()
        val navigator = Navigator(root, SilentLogger)

        navigator.navigateToNode(parent)
        navigator.navigateToNode(firstChild)
        navigator.setResultForNodeAndGoBack(firstChild, "pair-jbl")

        assertEquals(parent, navigator.mainContentScreen.value.node)
        assertEquals("pair-jbl", navigator.mainContentScreen.value.incomingResult?.result)
        assertEquals(FirstChildNode::class.java, navigator.mainContentScreen.value.incomingResult?.resultFrom)

        navigator.consumeIncomingResult()
        assertNull(navigator.mainContentScreen.value.incomingResult)

        // Simulate entering CurrentDeviceChooser -> goBack() to MainBtMenu.
        navigator.navigateToNodeWithParameters(secondChild, "devices")
        navigator.goBack()

        assertEquals(parent, navigator.mainContentScreen.value.node)
        assertNull(navigator.mainContentScreen.value.incomingResult)
    }

    @Test
    fun consumeIncomingResultPreservesRequestParameters() {
        val root = RootNode()
        val parent = ParentNode()
        val firstChild = FirstChildNode()
        val navigator = Navigator(root, SilentLogger)

        navigator.navigateToNodeWithParameters(parent, "parent-params")
        val record = navigator.mainContentScreen.value
        record.incomingResult = Navigator.IncomingResult(
            requestParameters = "parent-params",
            resultFrom = firstChild.thisClass,
            result = "child-result",
        )

        navigator.consumeIncomingResult()

        val after = navigator.mainContentScreen.value.incomingResult
        assertEquals("parent-params", after?.requestParameters)
        assertNull(after?.resultFrom)
        assertNull(after?.result)
    }

    @Test
    fun setResultForNodeAndGoBackPreservesParentRequestParameters() {
        val root = RootNode()
        val parent = ParentNode()
        val child = FirstChildNode()
        val navigator = Navigator(root, SilentLogger)

        navigator.navigateToNodeWithParameters(parent, "album-params")
        navigator.navigateToNode(child)
        navigator.setResultForNodeAndGoBack(child, "video-closed")

        val restored = navigator.mainContentScreen.value
        assertEquals(parent, restored.node)
        assertEquals("album-params", restored.incomingResult?.requestParameters)
        assertEquals(child.thisClass, restored.incomingResult?.resultFrom)
        assertEquals("video-closed", restored.incomingResult?.result)
    }
}
