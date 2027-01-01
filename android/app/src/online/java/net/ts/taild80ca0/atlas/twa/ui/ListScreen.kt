package net.ts.taild80ca0.atlas.twa.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ts.taild80ca0.atlas.twa.data.list.ItemStatus
import net.ts.taild80ca0.atlas.twa.data.list.ListItem
import net.ts.taild80ca0.atlas.twa.online.ActionResult
import net.ts.taild80ca0.atlas.twa.online.OnlineMessages
import net.ts.taild80ca0.atlas.twa.online.OnlineRepository
import net.ts.taild80ca0.atlas.twa.online.RemoveItem
import net.ts.taild80ca0.atlas.twa.online.UndoRemove
import net.ts.taild80ca0.atlas.twa.online.SetItemState
import net.ts.taild80ca0.atlas.twa.online.CorrectItem
import net.ts.taild80ca0.atlas.twa.online.UndoItemState
import net.ts.taild80ca0.atlas.twa.online.liveItems
import net.ts.taild80ca0.atlas.twa.online.markedItem
import net.ts.taild80ca0.atlas.twa.online.FinishShopping
import net.ts.taild80ca0.atlas.twa.online.UndoShopping
import net.ts.taild80ca0.atlas.twa.online.shoppingTripPublicId
import net.ts.taild80ca0.atlas.twa.sync.ReceiptStatus
import net.ts.taild80ca0.atlas.twa.sync.ServerSnapshot
import net.ts.taild80ca0.atlas.twa.ui.theme.*

/**
 * The Lista screen (`#list_screen`): brand row, title with its actions, summary, then the categories.
 * Everything it shows is the server's list; marking sends the desired state and waits for the answer.
 *
 * The pieces later issues extend are separate on purpose: [headerActions] (search #101, the ⋯ menu #109),
 * [afterSummary] ("Iniciar compras" #102, the search panel), and [ListRow]'s `trailing` (edit pencil #100,
 * swipe to remove #99).
 */
@Composable
fun ListScreen(
    repository: OnlineRepository,
    snapshot: ServerSnapshot,
    onAddItems: () -> Unit,
    onFailure: (String) -> Unit,
    showToast: (ToastMessage) -> Unit,
    modifier: Modifier = Modifier,
    notice: @Composable () -> Unit = {},
    headerActions: @Composable RowScope.() -> Unit = {},
    afterSummary: @Composable ColumnScope.() -> Unit = {},
    editState: EditItemState = rememberEditItemState(),
    filterState: ListFilterState = rememberListFilterState(),
    shoppingMode: Boolean = false,
    /** Leaving the checklist, offered beside its title: the mode is a device preference, so the host owns it. */
    onExitShopping: (() -> Unit)? = null,
    rowActions: @Composable RowScope.(ListItem, () -> Unit) -> Unit = { _, _ -> },
    onMarked: () -> Unit = {},
    onShoppingFooterHeightChanged: (Int) -> Unit = {},
    /**
     * The list's scroll place. The host owns it so switching to Adicionar (or the history) and back, which takes
     * this screen out of the composition, returns to the row that was being read instead of the top.
     */
    listState: LazyListState = rememberLazyListState(),
    /** What the host's undo toast covers at the bottom while it shows: the last rows stay scrollable above it. */
    toastReserve: Dp = 0.dp,
    /** The operations and their in-flight state. The host passes its own so they outlive this tab being composed. */
    actions: ListActions = rememberListActions(repository, editState, showToast, { message, _ -> onFailure(message) }, onMarked = onMarked) { shoppingMode },
) {
    val items = remember(snapshot) { snapshot.liveItems() }
    val filters = filterState.value
    val searchFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // The shopping checklist keeps the search field closed until the magnifier asks for it, so the rows get the room.
    var searchOpen by rememberSaveable(shoppingMode) { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    // The field only exists while open, so the focus request waits for it to be attached.
    LaunchedEffect(searchOpen, shoppingMode) {
        if (!shoppingMode) return@LaunchedEffect
        if (searchOpen) searchFocus.requestFocus() else { focusManager.clearFocus(); keyboard?.hide() }
    }
    val visibleItems = remember(items, filters) { filters.apply(items) }
    val visibleIds = remember(visibleItems) { visibleItems.map { it.publicId }.toSet() }
    val groups = remember(snapshot.categories, items, visibleIds, filters.query, shoppingMode) {
        val all = ListGroups.of(snapshot.categories, items)
        // A search only keeps the sections it matched. While shopping, hiding the bought rows still leaves every
        // section heading on screen with its "restantes"/"tudo pego", so nothing vanishes without a word.
        if (shoppingMode && filters.query.isEmpty()) all
        else all.filter { group -> group.items.any { it.publicId in visibleIds } }
    }
    val pending = items.count { it.status == ItemStatus.PENDING }
    val purchased = items.size - pending
    // One read of the device's animation scale for the whole screen; every spec below snaps when it is off.
    val animations = alvaAnimationsEnabled()

    // [pinned]: the checklist's header above the list, which has the screen's margins of its own; inside the list the
    // list's padding is the margin.
    val header: @Composable (Boolean) -> Unit = { pinned ->
        Column(Modifier.fillMaxWidth()
            .padding(start = if (pinned) AlvaSpacing.xl else 0.dp, end = if (pinned) AlvaSpacing.xl else 0.dp,
                top = if (shoppingMode) AlvaSpacing.md else AlvaSpacing.xxl,
                bottom = if (shoppingMode) AlvaSpacing.md else AlvaSpacing.lg)) {
            if (!shoppingMode) {
                BrandHeader(Modifier.padding(bottom = AlvaSpacing.xs))
                Spacer(Modifier.height(AlvaSpacing.xl))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AlvaSpacing.sm)) {
                Text(if (shoppingMode) "Em compras" else "Lista de compras", style = AlvaTheme.type.pageTitle, color = AlvaTheme.colors.ink,
                    modifier = Modifier.weight(1f).semantics { heading() }.testTag("list-title"))
                // Two 48dp targets side by side: their circles are drawn smaller, so the gap between them is already there.
                if (!shoppingMode) Row(verticalAlignment = Alignment.CenterVertically) {
                    SearchButton(searchFocus)
                    headerActions()
                } else onExitShopping?.let { exit ->
                    // Beside the title, not in a row of its own: the same 48dp touch target as the PWA's text link.
                    Text("Sair das compras", style = AlvaTheme.type.button, color = AlvaTheme.colors.inkSoft,
                        modifier = Modifier.heightIn(min = AlvaSize.TouchMin)
                            .clickable(role = Role.Button, onClick = exit)
                            .padding(horizontal = AlvaSpacing.sm, vertical = AlvaSpacing.md).testTag("exit-shopping"))
                }
            }
            Text(
                ListGroups.summary(pending, items.size - pending), style = AlvaTheme.type.summary,
                color = AlvaTheme.colors.inkSoft, modifier = Modifier.padding(top = AlvaSpacing.sm).testTag("list-summary"),
            )
            if (shoppingMode && items.isNotEmpty()) {
                val bought = items.size - pending
                // The share grows in `slow`, the measured move of the scale (the PWA's 300ms width transition).
                val share by animateFloatAsState(bought.toFloat() / items.size,
                    animationSpec = AlvaMotion.spec(animations, AlvaMotion.Slow), label = "shopping-progress")
                Box(Modifier.fillMaxWidth().padding(top = AlvaSpacing.sm).height(AlvaSpacing.xs).background(AlvaTheme.colors.surface2, AlvaShapes.Full)
                    .testTag("shopping-progress").semantics {
                        contentDescription = "Itens comprados"
                        progressBarRangeInfo = ProgressBarRangeInfo(bought.toFloat(), 0f..items.size.toFloat())
                    }) {
                    Box(Modifier.fillMaxWidth(share).fillMaxHeight().background(AlvaTheme.colors.accent, AlvaShapes.Full))
                }
            }
            afterSummary()
            if (!shoppingMode) ListSearchFilters(filterState, searchFocus)
        }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        // The checklist pins its header above the list and its actions below it. With the keyboard open, or the phone on
        // its side, or a large font, that leaves the rows no room at all (the PWA has the same rule, `max-height: 37.5em`):
        // there the header scrolls with the rows and only the footer stays. It follows the height the screen really has,
        // not the orientation, and the rest of the composition stays where it is, so the search field keeps its focus.
        val compact = shoppingMode && maxHeight < CompactShoppingHeight * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val footerMaxHeight = maxHeight / 2
        val footerScroll = rememberScrollState()
        Column(Modifier.fillMaxSize().testTag("list-screen")) {
            if (shoppingMode && !compact) header(true)
            notice()
            // Above the list and not in it: a row inserted before the first visible one would stay scrolled out of view.
            if (shoppingMode && filters.query.isEmpty() && filters.pendingOnly && pending == 0 && purchased > 0) AllTaken()
            // What the list starts with: the header when it scrolls with the rows, otherwise the first section. Not when the
            // keyboard has just made the checklist compact: there the rows keep the little room, with the header above them.
            KeepTopWhenFirstItemChanges(listState, enabled = !compact, firstKey = when {
                !shoppingMode || compact -> "header"
                groups.isEmpty() -> "empty"
                else -> "category-${groups.first().category?.publicId ?: "none"}"
            })
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState,
                contentPadding = PaddingValues(start = AlvaSpacing.xl, end = AlvaSpacing.xl, top = AlvaSpacing.sm,
                    bottom = maxOf(AlvaSpacing.xxl, toastReserve))) {
                if (!shoppingMode || compact) item(key = "header") { header(false) }
                if (groups.isEmpty()) item(key = "empty") {
                    // The mode only starts with something on the list, so an empty one means the shopping is over. "Só
                    // pendentes" is always on there: only a typed search can be what found nothing.
                    if (shoppingMode && filters.query.isEmpty()) ShoppingDone(onExitShopping)
                    else if (filters.active) Text("Nenhum item encontrado.", style = AlvaTheme.type.body, color = AlvaTheme.colors.inkSoft,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = AlvaSpacing.huge).testTag("filter-empty")
                            .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite })
                    else EmptyList(onAddItems)
                }
                groups.forEach { group ->
                    val key = group.category?.publicId ?: "none"
                    item(key = "category-$key") { CategoryHeading(group, shoppingMode) }
                    itemsIndexed(group.items.filter { it.publicId in visibleIds }, key = { _, item -> item.publicId }) { index, item ->
                        if (!shoppingMode && editState.itemId == item.publicId) {
                            EditItemForm(editState, snapshot.categories, onCancel = { editState.close() }, onSave = { actions.saveEdit(item.publicId) }, remove = {
                                RemoveItemButton(enabled = !editState.saving && !actions.isBusy(item.publicId), name = item.name) { actions.remove(item, editState.version) }
                            }, modifier = animatedItem(animations))
                        } else ListRow(item, first = index == 0, enabled = !actions.isBusy(item.publicId) && !actions.finishing, onToggle = { actions.mark(item) }, shoppingMode = shoppingMode,
                            pendingStatus = actions.pendingStatus(item.publicId),
                            modifier = Modifier.swipeToRemove(!shoppingMode && !actions.isBusy(item.publicId)) { actions.remove(item) }
                                .then(animatedItem(animations)), trailing = {
                            if (!shoppingMode) rowActions(item) { actions.remove(item) }
                            if (!shoppingMode) EditItemButton(item.name, Modifier.testTag("edit-${item.publicId}")) {
                                editState.open(item, snapshot.listItems.first { it.publicId == item.publicId }.lockVersion, snapshot.dictionaryRevision)
                            }
                        })
                    }
                    item(key = "gap-$key") { Spacer(Modifier.height(AlvaSpacing.xxl)) }
                }
                if (!shoppingMode && purchased > 0) item(key = "finish-shopping") {
                    FinishShoppingButton(purchased, enabled = !actions.finishing && !actions.anyBusy) { actions.finishShopping(snapshot) }
                }
            }
            if (shoppingMode) Column(Modifier.fillMaxWidth().testTag("shopping-footer")
                .onSizeChanged { onShoppingFooterHeightChanged(it.height) }
                // With little height the footer takes at most half of it and scrolls inside, so the rows keep the rest.
                .then(if (compact) Modifier.heightIn(max = footerMaxHeight).verticalScroll(footerScroll) else Modifier)
                .padding(start = AlvaSpacing.md, end = AlvaSpacing.md, top = AlvaSpacing.xs, bottom = AlvaSpacing.sm)) {
                if (searchOpen) ListSearchField(filterState, searchFocus, Modifier.padding(bottom = AlvaSpacing.sm))
                // Fits one line on a 360dp phone; with a larger font "Compra feita" takes a line of its own.
                FlowRow(Modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AlvaSpacing.sm), verticalArrangement = Arrangement.spacedBy(AlvaSpacing.sm)) {
                    ShoppingSearchToggle(filtering = filters.query.isNotEmpty()) {
                        searchOpen = !searchOpen
                    }
                    ShoppingBoughtChip(purchased, filters.pendingOnly) {
                        filterState.value = filters.copy(pendingOnly = !filters.pendingOnly)
                    }
                    if (purchased > 0) FinishShoppingAction(enabled = !actions.finishing && !actions.anyBusy,
                        onClick = { actions.finishShopping(snapshot) },
                        // 8 is the nearest step below the 10dp this used to hold, so the row keeps the height it had. The
                        // minimum keeps the button itself a 48dp target, since 8dp of padding alone leaves it at 40dp.
                        modifier = Modifier.weight(1f).heightIn(min = AlvaSize.TouchMin),
                        contentPadding = PaddingValues(horizontal = AlvaSpacing.xs, vertical = AlvaSpacing.sm))
                }
            }
        }
    }
}

/**
 * A list that is at its very top stays there when the item it starts with changes. The LazyColumn keeps the row that was
 * first anchored, so a section another phone just put above it (the new first category of a pinned checklist) would
 * sit out of sight above the fold. Whoever was halfway down keeps the place they were reading, as before.
 *
 * Whether the list was at its top is read while the new list composes, before it is measured: after the measure the
 * anchored row has already moved to index 1 and the answer is lost.
 */
@Composable
internal fun KeepTopWhenFirstItemChanges(state: LazyListState, enabled: Boolean, firstKey: Any) {
    val wasAtTop = remember(firstKey) {
        Snapshot.withoutReadObservation { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0 }
    }
    LaunchedEffect(firstKey) { if (enabled && wasAtTop) state.requestScrollToItem(0) }
}

/** Below this height (times the font scale, since the header and footer grow with it) the checklist scrolls its header. */
private val CompactShoppingHeight = 360.dp

/**
 * `Modifier.animateItem()` of the LazyColumn: inserting, removing, reordering or archiving a row ("Compra feita")
 * slides the list into its new place instead of jumping, and the row itself fades in and out. With the device's
 * animations off there is no placement or fade spec at all, so the row simply appears where the list put it and a
 * Compose test never waits for an animation.
 */
private fun LazyItemScope.animatedItem(enabled: Boolean): Modifier =
    Modifier.animateItem(placementSpec = AlvaMotion.placement(enabled), fadeInSpec = AlvaMotion.fadeIn(enabled), fadeOutSpec = AlvaMotion.fadeOut(enabled))

/** What an aisle still needs while shopping, in the PWA's words. */
internal fun remaining(count: Int) = when (count) {
    0 -> "tudo pego"
    1 -> "1 restante"
    else -> "$count restantes"
}

/** `.shopping-category > h2`: category chip, name, and "x/y" once something in it is bought. */
@Composable
private fun CategoryHeading(group: ListGroup, shoppingMode: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(start = AlvaSpacing.xs, end = AlvaSpacing.xs, bottom = AlvaSpacing.md)
        .testTag("category-${group.label}"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AlvaSpacing.sm)) {
        CategoryIcon(group.label)
        Text(group.label, style = AlvaTheme.type.sectionLabel, color = AlvaTheme.colors.inkSoft,
            modifier = Modifier.weight(1f).semantics { heading() })
        if (shoppingMode || group.purchased > 0) Text(
            if (shoppingMode) remaining(group.items.size - group.purchased) else "${group.purchased}/${group.items.size}",
            // `h2 > span:last-child` is the (hidden) shopping span, so the count keeps text-xs; it inherits the 0.04em tracking.
            style = AlvaTheme.type.caption.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.04.em, fontFeatureSettings = "tnum"),
            color = AlvaTheme.colors.inkFaint,
            modifier = Modifier.testTag("category-count-${group.label}")
                .semantics { contentDescription = "${group.purchased} de ${group.items.size} comprados" },
        )
    }
}

/** `_row` without the edit pencil: round check and name, struck through when bought, divided from the row above. */
@Composable
internal fun ListRow(
    item: ListItem,
    first: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {},
    shoppingMode: Boolean = false,
    /** The state just asked for and not yet confirmed by the server: shown at once, dimmed, as "sending". */
    pendingStatus: ItemStatus? = null,
) {
    val bought = (pendingStatus ?: item.status) == ItemStatus.PURCHASED
    val source = remember { MutableInteractionSource() }
    val animations = alvaAnimationsEnabled()
    // The bought row crosses from `ink` to `ink-faint` in the same 120ms as the check, instead of flipping: the
    // strike and the dimming read as one answer. With animations off it flips at once.
    val nameColor by animateColorAsState(
        if (bought) AlvaTheme.colors.inkFaint else AlvaTheme.colors.ink,
        animationSpec = AlvaMotion.spec(animations, AlvaMotion.Fast), label = "row-strike",
    )
    // `data-mutation-in-flight` of the PWA: 60% while the mark is on its way, fading in and out in 120ms.
    val rowAlpha by animateFloatAsState(if (pendingStatus == null) 1f else 0.6f,
        animationSpec = AlvaMotion.spec(animations, AlvaMotion.Fast), label = "row-sending")
    // `divide-y`: a 1dp line on top of every row but the first, which takes room of its own.
    Row(
        modifier.fillMaxWidth()
            .then(if (first) Modifier else Modifier.rowDivider(AlvaTheme.colors.line).padding(top = 1.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            // 48dp to touch even where the padding and the 22.8dp line leave 46.8 (the pencil beside it is 48 anyway).
            Modifier.weight(1f).heightIn(min = AlvaSize.TouchMin).testTag("item-${item.publicId}")
                .alpha(rowAlpha)
                .then(if (pendingStatus == null) Modifier else Modifier.semantics {
                    // Replaces the checkbox's own "marcado/desmarcado" for TalkBack, so it must still say which one.
                    stateDescription = if (bought) "Marcado, enviando" else "Desmarcado, enviando"
                })
                .pressedSurface(source, AlvaTheme.colors.surface2)
                .toggleable(value = bought, enabled = enabled, role = Role.Checkbox, interactionSource = source, indication = null,
                    onValueChange = { onToggle() })
                .padding(start = AlvaSpacing.xs, top = if (shoppingMode) AlvaSpacing.lg else AlvaSpacing.md,
                    bottom = if (shoppingMode) AlvaSpacing.lg else AlvaSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AlvaSpacing.md),
        ) {
            AlvaCheck(checked = bought, modifier = if (shoppingMode) Modifier.size(AlvaSize.CheckShopping) else Modifier)
            // `--text-row` keeps the 1.5 line height of `text-base`, so the row is 22.8dp tall, not 24.
            Text(
                item.name, style = AlvaTheme.type.row,
                color = nameColor,
                textDecoration = if (bought) TextDecoration.LineThrough else null,
                modifier = Modifier.weight(1f),
            )
        }
        trailing()
    }
}

/** Everything is bought but not archived yet, and the checklist hides it: says what is left to do. */
@Composable
private fun AllTaken() {
    Text("Tudo pego. Toque em Compra feita para fechar.", style = AlvaTheme.type.body, color = AlvaTheme.colors.inkSoft,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = AlvaSpacing.xl, vertical = AlvaSpacing.md).testTag("shopping-all-taken")
            .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite })
}

/** The checklist with nothing left on the list. The mode stays on until the person leaves it here or in the header. */
@Composable
private fun ShoppingDone(onExit: (() -> Unit)?) {
    Column(Modifier.fillMaxWidth().padding(vertical = AlvaSpacing.huge).testTag("shopping-done"),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Tudo comprado. A lista está limpa.", style = AlvaTheme.type.body, color = AlvaTheme.colors.inkSoft,
            textAlign = TextAlign.Center, modifier = Modifier.testTag("shopping-done-message")
                .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite })
        if (onExit != null) Button(onExit, shape = AlvaShapes.Control,
            colors = ButtonDefaults.buttonColors(containerColor = AlvaTheme.colors.accentSoft, contentColor = AlvaTheme.colors.accentStrong),
            modifier = Modifier.padding(top = AlvaSpacing.lg).heightIn(min = AlvaSize.TouchMin).testTag("shopping-done-exit")) {
            Text("Sair das compras", style = AlvaTheme.type.button)
        }
    }
}

/** `list-empty`: shown when nothing is on the live list. */
@Composable
private fun EmptyList(onAddItems: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = AlvaSpacing.huge).testTag("list-empty"),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text("🛒", fontSize = 36.sp, lineHeight = 40.sp)
        Text("Nada na lista por enquanto.", style = AlvaTheme.type.body, color = AlvaTheme.colors.inkSoft,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = AlvaSpacing.md))
        Text(
            "Adicionar itens",
            style = AlvaTheme.type.button.copy(textDecoration = TextDecoration.Underline), color = AlvaTheme.colors.accentStrong,
            modifier = Modifier.padding(top = AlvaSpacing.md).heightIn(min = AlvaSize.TouchMin).clickable(role = Role.Button, onClick = onAddItems)
                .wrapContentHeight(Alignment.CenterVertically).testTag("empty-add"),
        )
    }
}
