package ca.stefanm.ibus.gui.generalSettings

import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.configuration.CarPlatformConfiguration.MachineType
import ca.stefanm.ibus.di.AutoDiscoveredNodesRegistry
import ca.stefanm.ibus.gui.apps.fileManager.impl.FileManagerSettingsScreen
import ca.stefanm.ibus.gui.apps.gallery.AutoSlideshowSettingsScreen
import ca.stefanm.ibus.gui.apps.immich.ImmichSettingsScreen
import ca.stefanm.ibus.gui.apps.music.views.MusicSettingsScreen
import ca.stefanm.ibus.gui.apps.newsreader.NewsreaderSettingsScreen
import ca.stefanm.ibus.gui.apps.weather.impl.views.WeatherAppSettingsScreen
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.map.settings.MapSettingsMainScreen
import ca.stefanm.ibus.gui.pim.email.views.settings.MailSettingsScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsRootAndAppSettingsTest {

    @Test
    fun `AboutScreen is deduplicated and reachable only through HelpScreen`() {
        val rootDoc = SettingsRootMenu::class.java.getAnnotation(ScreenDoc::class.java)
        val helpDoc = HelpScreen::class.java.getAnnotation(ScreenDoc::class.java)
        assertNotNull(rootDoc)
        assertNotNull(helpDoc)

        val rootTargets = rootDoc!!.navigatesTo.map { it.targetClass.java }.toSet()
        val helpTargets = helpDoc!!.navigatesTo.map { it.targetClass.java }.toSet()

        assertFalse("SettingsRootMenu must not duplicate AboutScreen", AboutScreen::class.java in rootTargets)
        assertTrue("SettingsRootMenu must link to HelpScreen", HelpScreen::class.java in rootTargets)
        assertTrue("HelpScreen must remain the canonical link to AboutScreen", AboutScreen::class.java in helpTargets)

        for (machineType in MachineType.entries) {
            val labels = buildSettingsRootMenuItems(machineType).map { it.first }
            assertFalse("Standalone 'About' must not appear on SettingsRootMenu for $machineType", "About" in labels)
            assertTrue("'Help & About' must appear on SettingsRootMenu for $machineType", "Help & About" in labels)
        }
    }

    @Test
    fun `SettingsRootMenu moves app settings into AppSettingsScreen and keeps clean grouping`() {
        val movedLabels = setOf(
            "Music Settings",
            "Map Settings",
            "File Manager Settings",
            "Weather App Settings",
            "Immich Settings",
        )
        val movedTargets = setOf(
            MusicSettingsScreen::class.java,
            MapSettingsMainScreen::class.java,
            FileManagerSettingsScreen::class.java,
            WeatherAppSettingsScreen::class.java,
            ImmichSettingsScreen::class.java,
        )

        val rootDoc = SettingsRootMenu::class.java.getAnnotation(ScreenDoc::class.java)!!
        val rootTargets = rootDoc.navigatesTo.map { it.targetClass.java }.toSet()
        assertTrue(AppSettingsScreen::class.java in rootTargets)
        for (moved in movedTargets) {
            assertFalse("${moved.simpleName} should live under AppSettingsScreen, not SettingsRootMenu", moved in rootTargets)
        }

        for (machineType in MachineType.entries) {
            val labels = buildSettingsRootMenuItems(machineType).map { it.first }
            assertTrue("App Settings missing for $machineType", "App Settings" in labels)
            for (moved in movedLabels) {
                assertFalse("'$moved' should not appear directly on SettingsRootMenu for $machineType", moved in labels)
            }
            // No duplicate menu titles
            assertEquals("Duplicate labels on SettingsRootMenu for $machineType", labels.size, labels.toSet().size)
        }

        // Verify hardware-gated items on E39 vs CARDPUTER_ZERO
        val e39Labels = buildSettingsRootMenuItems(MachineType.E39).map { it.first }
        assertTrue("Brightness" in e39Labels)
        assertFalse("Backlight & Timeout" in e39Labels)
        assertFalse("Power" in e39Labels)
        assertFalse("Cardputer Keyboard" in e39Labels)

        val cardputerLabels = buildSettingsRootMenuItems(MachineType.CARDPUTER_ZERO).map { it.first }
        assertTrue("Backlight & Timeout" in cardputerLabels)
        assertFalse("Brightness" in cardputerLabels)
        assertTrue("HDMI / Display Output" in cardputerLabels)
        assertTrue("Cardputer Keyboard" in cardputerLabels)
        assertTrue("Battery" in cardputerLabels)
        assertTrue("USB Mode" in cardputerLabels)
        assertTrue("Expansion Ports" in cardputerLabels)
        assertTrue("Power" in cardputerLabels)
        assertTrue("PIM & Maps Backends" in cardputerLabels)
    }

    @Test
    fun `AppSettingsScreen is AutoDiscovered with ScreenDoc annotations and lists all app settings`() {
        val clazz = AppSettingsScreen::class.java
        val doc = clazz.getAnnotation(ScreenDoc::class.java)
        assertNotNull("Missing @ScreenDoc on AppSettingsScreen", doc)
        assertNotNull("Missing @AllowsGoBack on AppSettingsScreen", clazz.getAnnotation(ScreenDoc.AllowsGoBack::class.java))
        assertNotNull("Missing @AllowsGoRoot on AppSettingsScreen", clazz.getAnnotation(ScreenDoc.AllowsGoRoot::class.java))
        assertNotNull("Missing @SettingsScreenDocPartition on AppSettingsScreen", clazz.getAnnotation(SettingsScreenDocPartition::class.java))

        val discovered = AutoDiscoveredNodesRegistry().getAllDiscoveredNodeClasses()
        assertTrue("AppSettingsScreen missing from AutoDiscoveredNodesRegistry", clazz in discovered)

        val expectedTargets = setOf(
            FileManagerSettingsScreen::class.java,
            ImmichSettingsScreen::class.java,
            MailSettingsScreen::class.java,
            MapSettingsMainScreen::class.java,
            MusicSettingsScreen::class.java,
            NewsreaderSettingsScreen::class.java,
            AutoSlideshowSettingsScreen::class.java,
            WeatherAppSettingsScreen::class.java,
        )
        assertEquals(expectedTargets, doc!!.navigatesTo.map { it.targetClass.java }.toSet())

        val e39AppLabels = buildAppSettingsItems(MachineType.E39).map { it.first }
        assertEquals(
            listOf(
                "File Manager Settings",
                "Immich Settings",
                "Mail Settings",
                "Map Settings",
                "Music Settings",
                "Newsreader Settings",
                "Slideshow Settings",
                "Weather App Settings",
            ),
            e39AppLabels,
        )
    }
}
