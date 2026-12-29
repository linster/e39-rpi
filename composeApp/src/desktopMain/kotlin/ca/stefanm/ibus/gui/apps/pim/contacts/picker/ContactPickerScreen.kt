package ca.stefanm.ibus.gui.pim.contacts.picker

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import ca.stefanm.ibus.annotations.screenflow.ScreenDoc
import ca.stefanm.ibus.gui.docs.ContactsScreenDocPartition
import ca.stefanm.ibus.autoDiscover.AutoDiscover
import ca.stefanm.ibus.gui.menu.Notification
import ca.stefanm.ibus.gui.menu.navigator.NavigationNode
import ca.stefanm.ibus.gui.menu.navigator.NavigationNodeTraverser
import ca.stefanm.ibus.gui.menu.navigator.Navigator
import ca.stefanm.ibus.gui.menu.notifications.NotificationHub
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.ModalMenuService
import ca.stefanm.ibus.gui.menu.widgets.modalMenu.keyboard.Keyboard
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.FullScreenMenu.OneColumnSmoothScreenCustomViews
import ca.stefanm.ibus.gui.menu.widgets.screenMenu.SmoothScroll
import ca.stefanm.ibus.gui.pim.email.repo.MailAddress
import ca.stefanm.ibus.gui.pim.email.repo.api.MailAddresses
import ca.stefanm.ibus.gui.pim.email.repo.api.Recipient
import ca.stefanm.ibus.gui.pim.email.repo.api.RecipientSuggestions
import ca.stefanm.ibus.gui.pim.email.repo.api.Suggestions
import ca.stefanm.ibus.gui.pim.email.views.parts.ComposeFieldRow
import ca.stefanm.ibus.gui.pim.email.views.parts.MailListItem
import ca.stefanm.ibus.gui.pim.email.views.parts.PersonRow
import ca.stefanm.ibus.gui.pim.email.views.parts.SidePaneItem
import ca.stefanm.ibus.gui.pim.email.views.parts.showMailSidePane
import ca.stefanm.ibus.lib.logging.Logger
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject

/**
 * Picks someone to send mail to: [RecipientSuggestions] (people from recent
 * mail first, then the address book's contacts with an e-mail address), a
 * search by keyboard (names and addresses; every address of the contacts
 * found), and typing an address. Long lists are paged [PAGE_SIZE] at a time
 * with "Show previous" / "Show more" rows and an A–Z jump pane. Returns
 * [Result.Picked] with setResultAndGoBack; going back picks no one.
 */
@ScreenDoc(
    screenName = "ContactPickerScreen",
    description = "Choose a recipient: recent mail and the address book",
    navigatesTo = []
)
@ScreenDoc.OptionalParameters(
    parameterType = ContactPickerScreen.Request::class,
    reason = "Customizes the picker header title; defaults to Choose Recipient",
)
@ScreenDoc.AllowsGoBack
@ContactsScreenDocPartition
@AutoDiscover
class ContactPickerScreen @Inject constructor(
    private val navigationNodeTraverser: NavigationNodeTraverser,
    private val modalMenuService: ModalMenuService,
    private val notificationHub: NotificationHub,
    private val suggestions: RecipientSuggestions,
    private val logger: Logger,
) : NavigationNode<ContactPickerScreen.Result> {
    override val thisClass: Class<out NavigationNode<Result>> = this::class.java

    /** A letter in the picker's A–Z jump pane: [count] contacts, the first at [offset] in the full list. */
    data class PickerInitial(val letter: Char, val count: Int, val offset: Int)

    /** One page of the picker: [recipients] starting at [offset] out of [total]. */
    data class PickerPage(
        val recipients: List<Recipient>,
        val offset: Int,
        val total: Int,
        val remaining: Int,
        val pageSize: Int,
        val recentCount: Int,
        val initials: List<PickerInitial>,
    ) {
        val hasPrevious: Boolean get() = offset > 0
        val hasMore: Boolean get() = remaining > 0
        val isPaged: Boolean get() = hasPrevious || hasMore
        val previousOffset: Int get() = (offset - pageSize).coerceAtLeast(0)
        val nextOffset: Int get() = offset + recipients.size
        /** "1–50 of 258", or empty when the whole list fits on one page. */
        val rangeLabel: String get() =
            if (!isPaged || recipients.isEmpty()) "" else "${offset + 1}–${offset + recipients.size} of $total"
    }

    companion object {
        const val TAG = "ContactPickerScreen"
        const val PAGE_SIZE = 50
        private val tokens = AtomicLong(System.nanoTime())

        fun open(navigationNodeTraverser: NavigationNodeTraverser, title: String = "Choose Recipient") {
            navigationNodeTraverser.navigateToNodeWithParameters(ContactPickerScreen::class.java, Request(title))
        }

        internal fun pageOf(all: List<Recipient>, requestedOffset: Int, pageSize: Int = PAGE_SIZE): PickerPage {
            val total = all.size
            val offset = when {
                total == 0 -> 0
                requestedOffset < 0 -> 0
                requestedOffset >= total -> ((total - 1) / pageSize) * pageSize
                else -> requestedOffset
            }
            val slice = all.drop(offset).take(pageSize)
            val remaining = (total - offset - slice.size).coerceAtLeast(0)
            val recentCount = all.count { it.recent }
            val initials = all.withIndex()
                .filter { !it.value.recent && it.value.initial != null }
                .groupBy { it.value.initial!!.uppercaseChar() }
                .map { (letter, items) -> PickerInitial(letter, items.size, items.first().index) }
                .sortedBy { it.offset }
            return PickerPage(slice, offset, total, remaining, pageSize, recentCount, initials)
        }
    }

    data class Request(val title: String)

    sealed interface Result {
        /** [token] is unique per pick: the caller's back stack entry keeps the result, so apply it once. */
        data class Picked(val token: Long, val address: MailAddress) : Result
    }

    override fun provideMainContent(): @Composable (incomingResult: Navigator.IncomingResult?) -> Unit = { incoming ->
        val title = (incoming?.requestParameters as? Request)?.title ?: "Choose Recipient"
        val query = remember { mutableStateOf("") }
        val offset = remember { mutableStateOf(0) }
        val found = remember { mutableStateOf<Suggestions?>(null) }
        LaunchedEffect(query.value) {
            found.value = null
            found.value = try {
                suggestions.suggest(query.value, limit = Int.MAX_VALUE)
            } catch (e: Exception) {
                logger.w(TAG, "Suggestions: ${e.message}")
                Suggestions(emptyList())
            }
        }

        val page = found.value?.let { pageOf(it.recipients, offset.value, PAGE_SIZE) }
        val items: List<MailListItem> = buildList {
            add(row("Cancel", "") { navigationNodeTraverser.goBack() })
            add(row("Search", query.value.ifBlank { "Type a name or address..." }) {
                modalMenuService.showKeyboard(Keyboard.KeyboardType.FULL, query.value) { typed ->
                    val next = typed.trim()
                    if (next != query.value) {
                        query.value = next
                        offset.value = 0
                    }
                }
            })
            add(row("Type an Address", "e.g. anna@example.com") {
                modalMenuService.showKeyboard(Keyboard.KeyboardType.FULL, query.value.takeIf { '@' in it } ?: "") { typed ->
                    val address = MailAddresses.parse(typed)
                    if (address == null) {
                        notificationHub.postNotificationBackground(
                            Notification(Notification.NotificationImage.ALERT_TRIANGLE, "Not an e-mail address", typed)
                        )
                    } else {
                        pick(address)
                    }
                }
            })
            when {
                page == null -> add(row("Looking...", "") {})
                page.recipients.isEmpty() -> add(row(if (query.value.isBlank()) "No one with an e-mail address" else "No one matches", "") {})
                else -> {
                    if (page.isPaged && page.initials.isNotEmpty()) {
                        add(row("Jump to A–Z...", "") {
                            showLetters(page) { target -> offset.value = target }
                        })
                    }
                    if (page.hasPrevious) {
                        add(row("Show previous", "") { offset.value = page.previousOffset })
                    }
                    page.recipients.forEach { recipient ->
                        val address = recipient.address
                        add { allocatedIndex, currentIndex ->
                            PersonRow(
                                name = address.name.ifBlank { address.email },
                                detail = listOfNotNull(address.email.takeIf { address.name.isNotBlank() }, recipient.detail.takeIf { it.isNotBlank() })
                                    .joinToString(" · "),
                                isSelected = allocatedIndex == currentIndex,
                                onClicked = CallWhen(currentIndexIs = allocatedIndex) { pick(address) },
                            )
                        }
                    }
                    if (page.hasMore) {
                        add(row("Show more (${page.remaining} left)", "") { offset.value = page.nextOffset })
                    }
                }
            }
        }

        val header = listOfNotNull(
            title,
            query.value.takeIf { it.isNotBlank() }?.let { "\"$it\"" },
            page?.rangeLabel?.takeIf { it.isNotEmpty() },
        ).joinToString(" · ")

        // SmoothScroll allocates knob positions once per row: rebuild it when
        // the query, page or row count changes so the knob returns to the top.
        key(query.value, page?.offset, items.size) {
            SmoothScroll.MenuWindowSmoothScrollContext(TAG).OneColumnSmoothScreenCustomViews(
                header = header,
                prependGoBackEntry = false,
                items = items,
            )
        }
    }

    private fun showLetters(page: PickerPage, onJump: (Int) -> Unit) {
        val entries = buildList {
            if (page.recentCount > 0) {
                add(SidePaneItem("Recent · ${page.recentCount}") { onJump(0) })
            }
            page.initials.forEach { initial ->
                add(SidePaneItem("${initial.letter} · ${initial.count}") { onJump(initial.offset) })
            }
        }
        modalMenuService.showMailSidePane(logger, "$TAG letters", "Jump To", items = entries)
    }

    private fun pick(address: MailAddress) {
        navigationNodeTraverser.setResultAndGoBack(this, Result.Picked(tokens.incrementAndGet(), address) as Result)
    }

    private fun row(label: String, value: String, onClicked: () -> Unit): MailListItem = { allocatedIndex, currentIndex ->
        ComposeFieldRow(
            label = label,
            value = value,
            isSelected = allocatedIndex == currentIndex,
            onClicked = CallWhen(currentIndexIs = allocatedIndex) { onClicked() },
        )
    }
}
