package ca.stefanm.ibus.gui.generalSettings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.configuration.ConfigurationStorage
import ca.stefanm.ibus.di.ApplicationModule
import ca.stefanm.ibus.gui.docs.SettingsScreenDocPartition
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.knobListener.KnobListenerService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.SidePanelMenu.InfoLabel
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.TextMenuItem
import ca.stefanm.ibus.lib.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Named

/**
 * Settings screen displaying disk usage for each cache bucket under
 * [ConfigurationStorage.e39CacheFolder] (`{immich, matrix, mail}`) and offering
 * confirmed one-click clearing of individual buckets or all caches (#255).
 */
@ScreenDoc(
    screenName = "CacheSettingsScreen",
    description = "Inspect and clear ephemeral app caches (Immich, Matrix & Newsreader, Mail Attachments) under e39CacheFolder",
)
@ScreenDoc.AllowsGoBack
@ScreenDoc.AllowsGoRoot
@ScreenDoc.OpensSubScreen("confirmClearCache")
@SettingsScreenDocPartition
@AutoDiscover
class CacheSettingsScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    @Named(ApplicationModule.KNOB_LISTENER_MAIN)
    private val knobListenerServiceMain: KnobListenerService,
    private val appCacheManager: AppCacheManager,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val logger: Logger,
) : NavigationNode<Nothing> {

    companion object {
        const val TAG = "CacheSettingsScreen"
    }

    override val thisClass: Class<out NavigationNode<Nothing>>
        get() = CacheSettingsScreen::class.java

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = {
        val scope = rememberCoroutineScope()
        var stats by remember { mutableStateOf<List<AppCacheManager.CacheBucketStats>>(emptyList()) }
        var refreshNonce by remember { mutableIntStateOf(0) }
        val cacheRoot = remember { ConfigurationStorage.e39CacheFolder }

        LaunchedEffect(refreshNonce) {
            stats = withContext(Dispatchers.IO) {
                appCacheManager.inspectAll(cacheRoot)
            }
        }

        val totalFiles = stats.sumOf { it.fileCount }
        val totalBytes = stats.sumOf { it.totalBytes }

        fun postClearedNotification(title: String, res: AppCacheManager.ClearResult) {
            val detail = if (res.filesDeleted == 0) {
                "Cache was already empty"
            } else {
                val noun = if (res.filesDeleted == 1) "file" else "files"
                "Removed ${res.filesDeleted} $noun (${AppCacheManager.formatBytes(res.bytesFreed)} freed)"
            }
            notificationHub.postNotificationBackground(
                Notification(Notification.NotificationImage.NONE, title, detail)
            )
        }

        @ScreenDoc.SubScreen(
            screenName = "confirmClearCache",
            paneDescription = "Confirmation side pane before deleting cached files",
        )
        fun confirmClear(
            title: String,
            description: String,
            pathLine: String,
            confirmLabel: String,
            onConfirm: () -> AppCacheManager.ClearResult,
        ) {
            modalMenuService.showSidePaneOverlay(darkenBackground = true) {
                SidePanelMenu.SidePanelMenu(
                    title = title,
                    text = {
                        InfoLabel(description, FontWeight.Bold)
                        InfoLabel(pathLine)
                    },
                    buttons = listOf(
                        TextMenuItem(
                            title = "Cancel",
                            onClicked = { modalMenuService.closeSidePaneOverlay(true) },
                        ),
                        TextMenuItem(
                            title = confirmLabel,
                            onClicked = {
                                modalMenuService.closeSidePaneOverlay(true)
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) { onConfirm() }
                                    postClearedNotification(title, res)
                                    refreshNonce += 1
                                }
                            },
                        ),
                    ),
                )
            }
        }

        val items = buildList<Pair<String, NavigationNodeTraverser.() -> Unit>> {
            add("Cache root: ${cacheRoot.absolutePath}" to {})
            add("Total cached: ${AppCacheManager.formatBytes(totalBytes)} ($totalFiles files)" to {})
            add(
                "Clear All Caches (${AppCacheManager.formatBytes(totalBytes)})" to {
                    confirmClear(
                        title = "Clear All Caches",
                        description = "Delete $totalFiles cached file(s) (${AppCacheManager.formatBytes(totalBytes)})?",
                        pathLine = cacheRoot.absolutePath,
                        confirmLabel = "Clear All",
                        onConfirm = { appCacheManager.clearAll(cacheRoot) },
                    )
                }
            )
            stats.forEach { bucketStats ->
                val sizeStr = AppCacheManager.formatBytes(bucketStats.totalBytes)
                val noun = if (bucketStats.fileCount == 1) "file" else "files"
                add(
                    "Clear ${bucketStats.bucket.label} ($sizeStr, ${bucketStats.fileCount} $noun)" to {
                        confirmClear(
                            title = "Clear ${bucketStats.bucket.label}",
                            description = "Delete ${bucketStats.fileCount} cached $noun ($sizeStr)?",
                            pathLine = bucketStats.directory.absolutePath,
                            confirmLabel = "Clear Cache",
                            onConfirm = { appCacheManager.clearBucket(bucketStats.bucket, cacheRoot) },
                        )
                    }
                )
            }
            add(
                "Refresh Sizes" to {
                    refreshNonce += 1
                }
            )
        }

        FullScreenMenu.OneColumnSmoothScreen(
            header = "Storage & Caches",
            knobListenerService = knobListenerServiceMain,
            logger = logger,
            navigationNodeTraverser = navigationNodeTraverser,
            logTag = TAG,
            prependGoBackEntry = true,
            items = items,
        )
    }
}
