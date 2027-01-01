package net.ts.taild80ca0.atlas.twa.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ts.taild80ca0.atlas.twa.data.list.AddOutcome
import net.ts.taild80ca0.atlas.twa.data.list.Category
import net.ts.taild80ca0.atlas.twa.data.list.ListItem
import net.ts.taild80ca0.atlas.twa.data.matching.DuplicateHint
import net.ts.taild80ca0.atlas.twa.data.matching.ItemNameSplitter
import net.ts.taild80ca0.atlas.twa.data.matching.NameSuggestions
import net.ts.taild80ca0.atlas.twa.online.ActionResult
import net.ts.taild80ca0.atlas.twa.online.AddItems
import net.ts.taild80ca0.atlas.twa.online.AddedItem
import net.ts.taild80ca0.atlas.twa.online.CorrectItem
import net.ts.taild80ca0.atlas.twa.online.OnlineMessages
import net.ts.taild80ca0.atlas.twa.online.OnlineRepository
import net.ts.taild80ca0.atlas.twa.online.OnlineAction
import net.ts.taild80ca0.atlas.twa.online.OnlineState
import net.ts.taild80ca0.atlas.twa.online.RemoveItem
import net.ts.taild80ca0.atlas.twa.online.UndoRemove
import net.ts.taild80ca0.atlas.twa.online.addedItems
import net.ts.taild80ca0.atlas.twa.online.categoryLabel
import net.ts.taild80ca0.atlas.twa.online.isInFallbackCategory
import net.ts.taild80ca0.atlas.twa.online.liveItems
import net.ts.taild80ca0.atlas.twa.online.suggestionNames
import net.ts.taild80ca0.atlas.twa.sync.ServerSnapshot
import net.ts.taild80ca0.atlas.twa.ui.theme.AlvaShapes
import net.ts.taild80ca0.atlas.twa.ui.theme.AlvaTheme
import net.ts.taild80ca0.atlas.twa.ui.theme.CategoryIcon
import net.ts.taild80ca0.atlas.twa.ui.theme.rowDivider
import net.ts.taild80ca0.atlas.twa.ui.theme.AlvaIconSize
import net.ts.taild80ca0.atlas.twa.ui.theme.AlvaRadius
import net.ts.taild80ca0.atlas.twa.ui.theme.AlvaSize
import net.ts.taild80ca0.atlas.twa.ui.theme.AlvaSpacing

/** What the line under the add field says, and in which tone: `text-accent-strong`, `text-warn` or `text-danger`. */
data class AddFeedback(val text: String, val tone: Tone, val id: Long) {
    enum class Tone {
        /** Something went on the list. */
        Added,

        /** Nothing new: the names were already there. */
        Already,

        /** The add did not happen. The text is still in the field. */
        Problem,
    }
}

/** One row of "Acabou de adicionar": the item and whether this add created it. */
data class RecentAdd(val itemPublicId: String, val name: String, val undoable: Boolean)

/**
 * Everything the Adicionar screen remembers: the draft, what the last add said, what this device just added and
 * the actions in flight. It lives above the screen (see [rememberAddScreenState]) so that switching to the list
 * and back keeps the draft, like the PWA's two panels that stay on the page, and so that a request already sent
 * is not cancelled by leaving the screen. Drafts, the habitual panel and its selection survive a recreation.
 * Feedback is device-local and, like the PWA, does not survive a reload.
 */
@Stable
class AddScreenState internal constructor(
    initialDraft: String,
    private val repository: OnlineRepository,
    private val scope: CoroutineScope,
    private val showToast: (ToastMessage) -> Unit = {},
    /** Told when an add, a shortcut or a picker starts, so the host can drop a failure of the action before it. */
    private val onActionStart: () -> Unit = {},
) {
    var draft by mutableStateOf(initialDraft)

    /**
     * The field's own limit: each name is cut at [ItemNameSplitter.MAX_NAME_LENGTH]
     * as it is typed, like the PWA's `name_limit_controller.js`, so a pasted
     * paragraph never goes to the queue as a name the server would refuse.
     */
    fun editDraft(value: String) {
        draft = ItemNameSplitter.limitDraft(value)
    }

    var feedback by mutableStateOf<AddFeedback?>(null)
        private set

    var saving by mutableStateOf(false)
        private set

    /** The items this device just added or revived, newest first, at most [RECENT_LIMIT] (`recent_adds_controller.js`). */
    var recent by mutableStateOf<List<RecentAdd>>(emptyList())
        private set

    private val correcting = mutableStateListOf<String>()
    private val removing = mutableStateListOf<String>()
    val habituals = HabitualPanelState(repository, scope)
    private var feedbackCount = 0L

    fun isCorrecting(itemPublicId: String) = itemPublicId in correcting

    fun isRemoving(itemPublicId: String) = itemPublicId in removing

    /** Sends what is in the field. The text leaves the field only when the server took it. */
    fun submit() = send(AddItems.fromText(draft), draft)

    /** A shortcut uses the same online command and feedback, while leaving the field's draft intact. */
    fun addSuggestion(name: String) = send(AddItems(listOf(name)), null)

    /**
     * Tapping a name suggestion: completes the name being typed (the last comma/semicolon/line segment of the
     * draft) with [name], keeping the names already typed before it. The field keeps the focus, so the person can
     * either send it or go on typing.
     */
    fun completeDraft(name: String) {
        draft = ItemNameSplitter.limitDraft(NameSuggestions.complete(draft, name))
    }

    /**
     * The field once [submitted] was taken: the names that did not fit in one add stay, and so does anything typed
     * while the request was in flight (after them, unless that text still has them).
     */
    private fun draftAfter(submitted: String, rest: String): String = when {
        draft == submitted -> rest
        rest.isEmpty() || draft.startsWith(submitted) -> draft
        draft.isBlank() -> rest
        else -> "$rest, $draft"
    }

    private fun send(action: OnlineAction, submitted: String?) {
        if (saving) return
        onActionStart()
        saving = true
        scope.launch {
            try {
                when (val result = repository.execute(action)) {
                    is ActionResult.Success -> {
                        val rest = ItemNameSplitter.rest(submitted)
                        if (submitted != null) draft = draftAfter(submitted, rest)
                        val added = result.receipt.addedItems()
                        // The receipt has no category; the list was already read again before execute() returned.
                        val state = repository.state.value
                        val snapshot = (state as? OnlineState.Ready)?.snapshot
                        val fresh = added.filter { it.outcome != AddOutcome.DUPLICATE }.distinctBy { it.itemPublicId }
                        val unknown = fresh.filter { state.isInFallbackCategory(it.itemPublicId) }
                        say(
                            OnlineMessages.withRest(
                                OnlineMessages.addFeedback(added, unknown.map { it.name }) { snapshot?.categoryLabel(it.itemPublicId) ?: NO_CATEGORY }, rest),
                            if (fresh.isNotEmpty()) AddFeedback.Tone.Added else AddFeedback.Tone.Already,
                        )
                        remember(fresh, unknown)
                    }
                    else -> say(OnlineMessages.failure(result, keepsText = true), AddFeedback.Tone.Problem)
                }
            } finally {
                saving = false
            }
        }
    }

    /** The picker under "Acabou de adicionar": the category chosen by hand, which also teaches the dictionary. */
    fun correct(itemPublicId: String, category: Category) {
        if (itemPublicId in correcting) return
        onActionStart()
        correcting += itemPublicId
        scope.launch {
            try {
                val result = repository.execute(CorrectItem(itemPublicId, categoryPublicId = category.publicId))
                if (result !is ActionResult.Success) say(OnlineMessages.failure(result), AddFeedback.Tone.Problem)
            } finally {
                correcting -= itemPublicId
            }
        }
    }

    /**
     * Takes back what this device's add put on the list (`remove_item`, the Lista's own command) and offers the
     * toast's "Desfazer" (`undo_remove`), which restores the item from the server's removal record. Only a row
     * this add created has the button: a revived item is a bought one that came back, so removing it would delete
     * history instead of the add.
     */
    fun remove(itemPublicId: String) {
        if (itemPublicId in removing) return
        val row = recent.firstOrNull { it.itemPublicId == itemPublicId }
        val name = row?.name ?: nameOf(itemPublicId)
        removing += itemPublicId
        scope.launch {
            try {
                when (val result = repository.execute(RemoveItem(itemPublicId))) {
                    is ActionResult.Success -> {
                        forget(itemPublicId)
                        showToast(ToastMessage("${name ?: "Item"} removido", "Desfazer") {
                            when (val undone = repository.execute(UndoRemove(result.receipt.commandId))) {
                                // The row comes back first; the reload inside the undo already has the item.
                                is ActionResult.Success -> if (row != null && recent.none { it.itemPublicId == itemPublicId }) {
                                    recent = listOf(row) + recent
                                }
                                else -> say(OnlineMessages.failure(undone), AddFeedback.Tone.Problem)
                            }
                        })
                    }
                    else -> say(OnlineMessages.failure(result), AddFeedback.Tone.Problem)
                }
            } finally {
                removing -= itemPublicId
            }
        }
    }

    private fun nameOf(itemPublicId: String) =
        (repository.state.value as? OnlineState.Ready)?.snapshot?.listItems?.firstOrNull { it.publicId == itemPublicId }?.name

    private fun forget(itemPublicId: String) {
        recent = recent.filterNot { it.itemPublicId == itemPublicId }
    }

    /** The PWA's toast removes the message after a few seconds; a problem stays until the next add. */
    internal fun dismiss(feedback: AddFeedback) {
        if (this.feedback?.id == feedback.id) this.feedback = null
    }

    /**
     * A message about an add made somewhere else (the history's "Adicionar tudo de novo"), in the same
     * line the field's own feedback uses: the person finds it on Adicionar when they come back.
     */
    fun notice(text: String, failed: Boolean = false) {
        say(text, when {
            failed -> AddFeedback.Tone.Problem
            text.startsWith("Nada adicionado") -> AddFeedback.Tone.Already
            else -> AddFeedback.Tone.Added
        })
    }

    private fun say(text: String, tone: AddFeedback.Tone) {
        feedback = AddFeedback(text, tone, ++feedbackCount)
    }

    /**
     * `turbo_stream.prepend`: the last name typed goes first; only the newest three stay. The ones in "Outros"
     * ([unknown]) go before the others of the same add, so the limit does not hide the rows that need a category.
     */
    private fun remember(fresh: List<AddedItem>, unknown: List<AddedItem>) {
        if (fresh.isEmpty()) return
        val rows = fresh.reversed().sortedByDescending { it in unknown }.map { RecentAdd(it.itemPublicId, name = it.name, undoable = it.outcome == AddOutcome.CREATED) }
        recent = (rows.take(RECENT_LIMIT) + recent.filterNot { row -> fresh.any { it.itemPublicId == row.itemPublicId } })
            .take(RECENT_LIMIT)
    }

    companion object {
        const val RECENT_LIMIT = 3
        const val NO_CATEGORY = "Sem categoria"
        const val FEEDBACK_MILLIS = 6_000L
    }
}

@Composable
fun rememberAddScreenState(repository: OnlineRepository, showToast: (ToastMessage) -> Unit = {},
    onActionStart: () -> Unit = {}): AddScreenState {
    val scope = rememberCoroutineScope()
    val latestToast by rememberUpdatedState(showToast)
    val latestStart by rememberUpdatedState(onActionStart)
    return rememberSaveable(
        repository,
        saver = listSaver<AddScreenState, String>(
            save = { listOf(it.draft, it.habituals.draft, it.habituals.expanded.toString()) + it.habituals.selected },
            restore = { saved -> AddScreenState(saved[0], repository, scope, { latestToast(it) }) { latestStart() }.also {
                it.habituals.draft = saved[1]
                it.habituals.expanded = saved[2].toBoolean()
                it.habituals.selected.addAll(saved.drop(3))
            } },
        ),
    ) { AddScreenState("", repository, scope, { latestToast(it) }) { latestStart() } }
}

/**
 * The Adicionar screen of the PWA (`#add_screen`, below its header): what was just added, the question, the
 * field with its duplicate hint, and the line that says what the last add did, all anchored at the bottom, next
 * to the thumb and the keyboard. The field takes focus when the screen opens.
 *
 * [buyAgain] and [habituals] are the places of "Comprar de novo" and "Habituais" (#107, #105): empty until
 * those land, where the PWA puts them (between the title and the field, and under the feedback line).
 * A due "Comprar de novo" suggestion is labelled with its cadence and can be hidden on this device for a few
 * days by "Agora não" (#163), through [buyAgainDismissed] and [onDismissBuyAgain].
 */
@Composable
fun AddScreen(
    state: AddScreenState,
    snapshot: ServerSnapshot,
    modifier: Modifier = Modifier,
    buyAgain: (@Composable () -> Unit)? = null,
    habituals: (@Composable () -> Unit)? = null,
    buyAgainDismissed: Map<String, Long> = emptyMap(),
    onDismissBuyAgain: (String) -> Unit = {},
) {
    val items = remember(snapshot) { snapshot.liveItems() }
    val known = remember(snapshot) { snapshot.suggestionNames() }
    val suggestions = remember(state.draft, known) { NameSuggestions.forDraft(state.draft, known) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = AlvaTheme.colors
    val type = AlvaTheme.type
    val recommendations: (@Composable () -> Unit)? = buyAgain ?: if (snapshot.buyAgain.isEmpty()) null else {
        {
            BuyAgainShortcuts(snapshot.buyAgain, enabled = !state.saving, onAdd = state::addSuggestion,
                dismissed = buyAgainDismissed, onDismiss = onDismissBuyAgain)
        }
    }

    val feedbackMillis = rememberRecommendedTimeout(AddScreenState.FEEDBACK_MILLIS)
    state.feedback?.let { current ->
        LaunchedEffect(current.id, feedbackMillis) {
            if (current.tone != AddFeedback.Tone.Problem) {
                delay(feedbackMillis)
                state.dismiss(current)
            }
        }
    }

    // Anchored at the bottom: when the content is taller than the space left by the keyboard it scrolls from the
    // bottom, so the field and its button stay in view and what was added scrolls away above them.
    Column(modifier.verticalScroll(rememberScrollState(), reverseScrolling = true), verticalArrangement = Arrangement.Bottom) {
        Column(Modifier.fillMaxWidth().padding(top = AlvaSpacing.xxl, bottom = AlvaSpacing.xl)) {
            val rows = remember(state.recent, items) { state.recent.mapNotNull { row -> items.firstOrNull { it.publicId == row.itemPublicId } } }
            val undoable = remember(state.recent) { state.recent.filter { it.undoable }.map { it.itemPublicId }.toSet() }
            if (rows.isNotEmpty()) {
                RecentAdds(state, rows, undoable, snapshot.categories)
                Spacer(Modifier.height(AlvaSpacing.xxl))
            }
            Text("O que está faltando em casa?", style = type.pageTitle, color = colors.ink,
                modifier = Modifier.semantics { heading() })
            Text("Lembrou, adicionou.", style = type.bodySmall, color = colors.inkSoft, modifier = Modifier.padding(top = 2.dp))

            Spacer(Modifier.height(AlvaSpacing.lg))
            if (recommendations != null) {
                recommendations()
                Spacer(Modifier.height(AlvaSpacing.md))
            }
            AddField(state, focus)

            val duplicates = DuplicateHint.alreadyPending(state.draft, items)
            if (duplicates.isNotEmpty()) {
                Text(OnlineMessages.alreadyOnList(duplicates), style = type.caption.copy(fontWeight = FontWeight.Medium), color = colors.warn,
                    modifier = Modifier.padding(top = AlvaSpacing.sm, start = AlvaSpacing.xs, end = AlvaSpacing.xs).testTag("duplicate-hint"))
            }
            if (suggestions.isNotEmpty()) {
                SuggestionRows(suggestions, onPick = {
                    state.completeDraft(it)
                    // Stay in the field: the completion is a step of typing, not the add itself.
                    focus.requestFocus()
                })
            }
            Text("Separe por vírgula para adicionar vários.", style = type.caption, color = colors.inkFaint,
                modifier = Modifier.padding(top = AlvaSpacing.sm, start = AlvaSpacing.xs, end = AlvaSpacing.xs))
            val feedback = state.feedback
            Text(
                feedback?.text.orEmpty(),
                style = type.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = when (feedback?.tone) {
                    AddFeedback.Tone.Added -> colors.accentStrong
                    AddFeedback.Tone.Already -> colors.warn
                    AddFeedback.Tone.Problem -> colors.danger
                    null -> colors.ink
                },
                modifier = Modifier.padding(top = AlvaSpacing.xs, start = AlvaSpacing.xs, end = AlvaSpacing.xs)
                    .fillMaxWidth().heightIn(min = AlvaSpacing.xl)
                    .testTag("feedback").semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (habituals != null) {
                Box(Modifier.padding(top = AlvaSpacing.sm)) { habituals() }
            } else {
                HabitualPanel(state.habituals, snapshot.habitualItems)
            }
        }
    }

    // The screen is composed with the field's node attached by now: ask for focus from here, not from the field.
    LaunchedEffect(Unit) {
        focus.requestFocus()
        keyboard?.show()
    }
}

/** `#list_item_form`: `rounded-2xl border-line bg-surface`, accent border and a 4px `accent-soft` ring on focus. */
@Composable
private fun AddField(state: AddScreenState, focus: FocusRequester) {
    val colors = AlvaTheme.colors
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth()
            .drawBehind {
                if (focused) {
                    val ring = AlvaSpacing.xs.toPx()
                    drawRoundRect(colors.accentSoft, Offset(-ring, -ring), Size(size.width + 2 * ring, size.height + 2 * ring),
                        CornerRadius(AlvaRadius.card.toPx() + ring))
                }
            }
            .background(colors.surface, AlvaShapes.Card)
            .border(1.dp, if (focused) colors.accent else colors.fieldLine, AlvaShapes.Card)
            .padding(start = AlvaSpacing.lg, top = AlvaSpacing.sm, end = AlvaSpacing.sm, bottom = AlvaSpacing.sm),
        horizontalArrangement = Arrangement.spacedBy(AlvaSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = state.draft,
            onValueChange = { state.editDraft(it) },
            modifier = Modifier.weight(1f).focusRequester(focus).onFocusChanged { focused = it.isFocused }
                .semantics {
                    contentDescription = "Item"
                    // A refused add is reported by the field, not only in red under it (the PWA's `role="alert"`).
                    state.feedback?.takeIf { it.tone == AddFeedback.Tone.Problem }?.let { error(it.text) }
                }.testTag("add-input"),
            textStyle = AlvaTheme.type.input.copy(color = colors.ink),
            cursorBrush = SolidColor(colors.accent),
            // Names may also come on separate lines (pasted); the field grows up to four, then scrolls.
            maxLines = 4,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { state.submit() }),
            decorationBox = { field ->
                Box(Modifier.padding(vertical = AlvaSpacing.sm), contentAlignment = Alignment.CenterStart) {
                    if (state.draft.isEmpty()) Text("Ex.: leite, pão, café", style = AlvaTheme.type.input, color = colors.inkFaint, maxLines = 1)
                    field()
                }
            },
        )
        Box(
            Modifier.size(AlvaSize.TouchMin).clip(AlvaShapes.Control).background(colors.accent)
                .alpha(if (state.saving) 0.8f else 1f)
                .clickable(role = Role.Button, onClickLabel = "Adicionar item") { state.submit() }
                .semantics { contentDescription = "Adicionar item"; if (state.saving) disabled() }.testTag("save-add"),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(AlvaIconSize.Action)) {
                val unit = size.width / 20f
                val stroke = 2.5f * unit
                drawLine(colors.accentInk, Offset(10 * unit, 4 * unit), Offset(10 * unit, 16 * unit), stroke, StrokeCap.Round)
                drawLine(colors.accentInk, Offset(4 * unit, 10 * unit), Offset(16 * unit, 10 * unit), stroke, StrokeCap.Round)
            }
        }
    }
}

/**
 * The `datalist` of the PWA, as rows under the field: the names that complete what is being typed, each one a full
 * 48dp touch target. Tapping completes the draft (it does not add), leaving the person in the field to send it or to
 * keep typing; the names already typed before the last separator stay as they were.
 */
@Composable
private fun SuggestionRows(names: List<String>, onPick: (String) -> Unit) {
    val colors = AlvaTheme.colors
    Column(Modifier.padding(top = AlvaSpacing.sm).testTag("add-suggestions")) {
        names.forEach { name ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = AlvaSize.TouchMin).clip(AlvaShapes.Control)
                    .clickable(role = Role.Button, onClickLabel = "Completar com $name") { onPick(name) }
                    .testTag("add-suggestion-$name")
                    .padding(horizontal = AlvaSpacing.xs),
                horizontalArrangement = Arrangement.spacedBy(AlvaSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The `+` of the PWA's shortcuts, so a suggestion reads as something to take, not a list row.
                Text("+", style = AlvaTheme.type.caption, color = colors.accent)
                Text(name, style = AlvaTheme.type.bodySmall, color = colors.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** `#recent_adds`: what this device just added, each with the category it landed in and a picker to fix it. */
@Composable
private fun RecentAdds(state: AddScreenState, rows: List<ListItem>, undoable: Set<String>, categories: List<Category>) {
    val colors = AlvaTheme.colors
    Column(Modifier.testTag("recent-adds")) {
        Text("Acabou de adicionar", style = AlvaTheme.type.caption.copy(fontWeight = FontWeight.Medium), color = colors.inkFaint,
            modifier = Modifier.semantics { heading() })
        Column(Modifier.padding(top = AlvaSpacing.sm).heightIn(max = AlvaSize.RecentAdds)
            .verticalScroll(rememberScrollState())) {
            rows.forEachIndexed { index, item ->
                val category = categories.firstOrNull { it.publicId == item.categoryPublicId }
                Row(
                    Modifier.fillMaxWidth().then(if (index == 0) Modifier else Modifier.rowDivider(colors.line).padding(top = 1.dp))
                        .padding(vertical = AlvaSpacing.sm)
                        .testTag("recent-${item.publicId}"),
                    horizontalArrangement = Arrangement.spacedBy(AlvaSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CategoryIcon(category?.name)
                    Text(item.name, style = AlvaTheme.type.bodySmall, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f))
                    CategoryPicker(item, category, categories, enabled = !state.isCorrecting(item.publicId)) { state.correct(item.publicId, it) }
                    // Only a name this add created: a revived one is a bought item that came back.
                    if (item.publicId in undoable) {
                        RecentRemoveButton(item, enabled = !state.isRemoving(item.publicId)) { state.remove(item.publicId) }
                    }
                    Check(colors.accent)
                }
            }
        }
    }
}

/** The `×` at the end of a row of "Acabou de adicionar": takes back what this add created, with the toast's undo. */
@Composable
private fun RecentRemoveButton(item: ListItem, enabled: Boolean, onRemove: () -> Unit) {
    val colors = AlvaTheme.colors
    Box(
        Modifier.size(AlvaSize.TouchMin).clip(AlvaShapes.Chip)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = "Remover ${item.name}", onClick = onRemove)
            .semantics { contentDescription = "Remover ${item.name}"; if (!enabled) disabled() }
            .testTag("recent-remove-${item.publicId}"),
        contentAlignment = Alignment.Center,
    ) {
        Text("×", style = AlvaTheme.type.bodySmall.copy(fontWeight = FontWeight.Medium), color = colors.inkFaint)
    }
}

/**
 * The `<select class="recent-category">`: text-xs, as wide as its longest option up to `min(9rem, 32vw)`, a
 * transparent border (`border-warn` and `text-warn` when the dictionary did not know the name) and a chevron.
 * An item without any category starts on "Sem categoria".
 */
@Composable
private fun CategoryPicker(item: ListItem, current: Category?, categories: List<Category>, enabled: Boolean, onPick: (Category) -> Unit) {
    val colors = AlvaTheme.colors
    val style = AlvaTheme.type.caption
    var open by remember { mutableStateOf(false) }
    val unknown = current == null || current.name == "Outros"
    val label = current?.name ?: AddScreenState.NO_CATEGORY
    val widest = remember(categories, label) { (categories.map { it.name } + label).maxBy { it.length } }
    val maxWidth = minOf((LocalConfiguration.current.screenWidthDp * 0.32f).dp, AlvaSize.RecentCategory)
    val tone = if (unknown) colors.warn else colors.inkSoft
    Box {
        Box(
            Modifier.widthIn(max = maxWidth).heightIn(min = AlvaSize.TouchMin)
                .border(1.dp, if (unknown) colors.warn else Color.Transparent, AlvaShapes.Chip)
                .clickable(enabled = enabled, role = Role.DropdownList) { open = true }
                .semantics { contentDescription = "Categoria de ${item.name}: $label" }
                .testTag("recent-category-${item.publicId}"),
            contentAlignment = Alignment.CenterStart,
        ) {
            // The 1dp of the border is part of the box in CSS (`border` + `min-h-11`, text-xs): 48dp of hit area
            // with the label centered, like the `py-1.5` it replaces.
            Box(Modifier.padding(start = AlvaSpacing.xs, end = AlvaSpacing.xxl)) {
                Text(widest, style = style, color = Color.Transparent, maxLines = 1, modifier = Modifier.clearAndSetSemantics { })
                Text(label, style = style, color = tone, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.matchParentSize().clearAndSetSemantics { })
            }
            Chevron(if (unknown) colors.warn else colors.inkFaint, Modifier.align(Alignment.CenterEnd).padding(end = AlvaSpacing.xs))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            categories.forEach { category ->
                DropdownMenuItem(
                    text = { Text(category.name, style = AlvaTheme.type.bodySmall, color = colors.ink) },
                    onClick = {
                        open = false
                        if (category.publicId != current?.publicId) onPick(category)
                    },
                    modifier = Modifier.testTag("category-option-${category.name}"),
                )
            }
        }
    }
}

/** `m4 6 4 4 4-4` of a 16×16 box, the check stroke, at [AlvaIconSize.Inline]. */
@Composable
private fun Chevron(color: Color, modifier: Modifier = Modifier) {
    val path = remember { PathParser().parsePathString("M4 6l4 4 4-4").toPath() }
    Canvas(modifier.size(AlvaIconSize.Inline)) {
        val scale = size.width / 16f
        withTransform({ scale(scale, scale, pivot = Offset.Zero) }) {
            drawPath(path, color, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/**
 * The `✓` after a row of "Acabou de adicionar" (`text-xs text-accent`): a thin tick at 12dp, the size of
 * the `text-xs` line it follows. It is smaller than [AlvaIconSize.Inline] on purpose, so it is its own
 * value rather than a rounded icon size.
 */
@Composable
private fun Check(color: Color) {
    Canvas(Modifier.size(12.dp).clearAndSetSemantics { }) {
        val unit = size.width / 12f
        val tick = androidx.compose.ui.graphics.Path().apply {
            moveTo(1.5f * unit, 6.5f * unit); lineTo(4.5f * unit, 9.5f * unit); lineTo(10.5f * unit, 2.5f * unit)
        }
        drawPath(tick, color, style = Stroke(1.3f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
