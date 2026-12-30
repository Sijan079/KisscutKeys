package app.kisscut.keys.keyboard

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.FrameLayout.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.core.view.WindowCompat
import app.kisscut.keys.App
import app.kisscut.keys.MainActivity
import app.kisscut.keys.R
import app.kisscut.keys.settings.KeyboardHeight
import app.kisscut.keys.settings.KeyboardSettings
import app.kisscut.keys.settings.KeyboardSettingsStore
import app.kisscut.keys.settings.ThemeMode
import app.kisscut.keys.debug.FieldTypesLog
import app.kisscut.keys.shared.core.KeyboardTab
import app.kisscut.keys.shared.core.StickerKind
import app.kisscut.keys.shared.core.clipboard.Clip
import app.kisscut.keys.shared.core.clipboard.ClipboardHistory
import app.kisscut.keys.shared.core.clipboard.fieldIsEmpty
import app.kisscut.keys.shared.core.clipboard.fieldMayBeEmpty
import app.kisscut.keys.shared.core.words.Composer
import app.kisscut.keys.shared.core.words.Edit
import app.kisscut.keys.shared.core.words.KeyLayout
import app.kisscut.keys.shared.core.words.LearnedWordsRepository
import app.kisscut.keys.shared.core.words.Speller
import app.kisscut.keys.shared.core.words.SwipeMatcher
import app.kisscut.keys.shared.core.words.WordList
import app.kisscut.keys.shared.core.words.WordPairs
import app.kisscut.keys.shared.db.Sticker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference

/**
 * The sticker keyboard (docs/KEYBOARD.md). Reads the app's one database through [App.container]; all
 * coroutines live in a scope that is cancelled when the panel is rebuilt or the service is destroyed.
 * The word being typed comes only from its own key presses ([Composer]), and the cursor is followed from the
 * lengths of its own edits ([CursorTracker]). The only thing it ever reads is the one character before the cursor
 * when a word starts where it didn't put the cursor, to see whether that word stands on its own (a space, a new
 * line or the field start). The only typing it keeps is new words for the personal word list, on this phone, in
 * fields that allow learning ([allowsLearning]); nothing typed is sent anywhere. With Clipboard history on (off by
 * default) it also listens to the clipboard and keeps recent copied text in memory ([ClipboardHistory]), and reads at
 * most one character on each side of the cursor to know whether the field is empty ([refreshClip]); nothing is kept.
 * On Android 11+ it shows the password manager's chips ([InlinePasswordChips]) without ever seeing what they say.
 */
class StickerImeService : InputMethodService() {
    private var scope: CoroutineScope? = null
    private var model: KeyboardModel? = null
    private var panel: StickerPanelView? = null
    private var typing: TypingView? = null
    private var search: StickerSearchView? = null

    /** The letters' page when search opened, put back when it closes (search always types on the letters). */
    private var pageBeforeSearch = TypingPage.LETTERS

    /** The field search was opened in ([fieldOf]). */
    private var searchField: List<Any?>? = null
    private var inserter: StickerInserter? = null
    private var password = false

    /** Whether the views were built dark; rebuilt when the Settings theme changed since. */
    private var builtDark: Boolean? = null

    /** The settings the views were built with; rebuilt at the next field when they changed in Settings. */
    private data class Layout(
        val numberRow: Boolean,
        val height: KeyboardHeight,
        val toolbar: Boolean,
        val topRow: Boolean,
        val clipboard: Boolean,
    )

    private var builtLayout: Layout? = null

    /** The running suggestion lookup, replaced on every keystroke. */
    private var stripJob: Job? = null

    /** Letters or stickers; kept while the keyboard runs, so it reopens on the view used last. */
    private var view = KeyboardView.LETTERS

    /** Loads the word list once per keyboard start, off the main thread (about 2.5 s on a mid-range phone). */
    private var loader: CoroutineScope? = null

    /**
     * Null until the word list is loaded; typing works meanwhile, just without corrections. Includes the learned
     * words, replaced whenever they change.
     */
    @Volatile
    private var speller: Speller? = null

    /** The bundled lists alone, once loaded; [speller] adds the learned words to it. */
    @Volatile
    private var bundledSpeller: Speller? = null
    private var watchedLearned: LearnedWordsRepository? = null
    private var learnedJob: Job? = null

    /** Null until the word list is loaded; no swipes until then. */
    @Volatile
    private var swiper: SwipeMatcher? = null

    /** Other matches of the last swipe, shown in the strip until the next key. */
    private var swipeChoices: Pair<String, List<String>>? = null

    /** Bumped on every key, so a swipe result that arrives after the user typed on is dropped. */
    private var keystrokes = 0
    private val composer = Composer(
        corrector = { typed, reverted, previous -> speller?.autocorrect(typed, reverted, previous) },
        charBefore = ::charBeforeCursor,
        learner = ::learn,
    )
    private val cursor = CursorTracker()
    private val caps = CapsTracker()

    /** Bumped when the caps mode must be asked for; one question to the app at a time. */
    private var capsQuestion = 0
    private var askingCaps = false

    /** The app is being asked whether the field is empty ([refreshClip]). */
    private var clipCheck: Job? = null

    /** The underlined word and autocorrect run in this field (plain text, and the Settings allow it). */
    private var aids = false

    /** New words typed in this field may be learned ([allowsLearning]). */
    private var learning = false

    /** Recent copies, in memory only (docs/KEYBOARD.md, Clipboard history); empty while the setting is off. */
    private val clipboard = ClipboardHistory { System.currentTimeMillis() }

    /** Listening to the clipboard: only while Clipboard history is on. */
    private var clipListener: ClipboardManager.OnPrimaryClipChangedListener? = null

    /** The settings whose privacy switches [switchesJob] follows (keyboard tests swap the container). */
    private var watchedSettings: KeyboardSettingsStore? = null
    private var switchesJob: Job? = null

    /** The cursor as the field last reported it (positions only), to check whether the field is empty. */
    private var selStart = -1
    private var selEnd = -1

    /** Between `onStartInputView` and `onFinishInputView`: the field is read only while the keyboard shows. */
    private var inputViewShown = false

    /** The password manager's chips for the open field (Android 11+; null before, where nothing is asked). */
    private val passwordChips: InlinePasswordChips? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) InlinePasswordChips(this, ::showPasswordChips) else null

    /** The chips drawn for the open field, handed to the letters again when they are rebuilt. */
    private var shownPasswordChips: PasswordChipViews? = null

    /** Last result of a sticker tap (tests read it). */
    @VisibleForTesting
    internal var lastOutcome: InsertOutcome? = null

    override fun onCreate() {
        super.onCreate()
        active = WeakReference(this)
        loader = MainScope().also { scope ->
            // Read the saved theme and settings now, so they are in memory when the keyboard is first built.
            scope.launch(Dispatchers.IO) {
                val container = (application as App).container
                container.themeStore.theme.first()
                container.keyboardSettingsStore.settings.first()
            }
            scope.launch {
                val bundled = withContext(Dispatchers.Default) {
                    val lists = listOf(loadWords())
                    swiper = SwipeMatcher(lists)
                    Speller(lists, loadPairs())
                }
                bundledSpeller = bundled
                speller = bundled
                watchLearnedWords()
            }
        }
        watchSwitches()
    }

    /**
     * Follows the Clipboard history and Password suggestions switches of the current container's settings, so they
     * apply without waiting for a field. Clipboard history off forgets every copy at once and on listens from the next
     * copy; while the keyboard shows, the views are rebuilt too, so the Clipboard button (and the top row, when
     * nothing else needs it) comes and goes at once; hidden, the next field start rebuilds them. Password suggestions
     * off clears the chips at once; on, they come with the next field (Android asks only when a field starts). A change
     * of either switch re-applies both; the saved settings flow, not the in-memory copy, so a default never
     * flips one on start. Main thread.
     */
    private fun watchSwitches() {
        val store = (application as App).container.keyboardSettingsStore
        if (store === watchedSettings) return
        watchedSettings = store
        switchesJob?.cancel()
        switchesJob = loader?.launch {
            store.settings.distinctUntilChangedBy { it.clipboardHistory to it.passwordSuggestions }
                .collect { settings ->
                    listenToClipboard(settings.clipboardHistory)
                    if (!settings.passwordSuggestions && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        passwordChips?.fieldEnded()
                    }
                    if (inputViewShown && builtLayout != null && layoutOf(settings) != builtLayout) rebuildInField()
                }
        }
    }

    /** Rebuilds the views for changed settings while a field is open, the word being typed kept as it stands. */
    private fun rebuildInField() {
        finishWord()
        setInputView(onCreateInputView())
        dressViews(currentInputEditorInfo)
        refreshStrip()
        refreshClip()
    }

    /**
     * Keeps [speller] in step with the learned words of the current container (keyboard tests swap it), so a word
     * learned or cleared in Settings applies at once. Main thread.
     */
    private fun watchLearnedWords() {
        val base = bundledSpeller ?: return
        val learned = (application as App).container.learnedWords
        if (learned === watchedLearned) return
        watchedLearned = learned
        learnedJob?.cancel()
        learnedJob = loader?.launch {
            learned.words.collect { words ->
                speller = withContext(Dispatchers.Default) { base.withLearned(words.known) }
            }
        }
    }

    /** [allowsLearning] said yes for this field: count [word], or learn it at once if the user [meant] it. */
    private fun learn(word: String, meant: Boolean) {
        if (!learning) return
        val learned = (application as App).container.learnedWords
        when {
            meant -> learned.undidAutocorrect(word)
            speller?.isKnown(word) == false -> learned.typed(word)
        }
    }

    private fun readWords(name: String) = assets.open("words/$name").bufferedReader().use { it.readText() }

    private fun loadWords(): WordList = WordList.parse(readWords("en_US.txt"), readWords("en_US_fixes.txt"))

    /** The English word-pair table (docs/KEYBOARD.md, Word pairs), so the word before can rank suggestions. */
    private fun loadPairs(): WordPairs = WordPairs.parse(readWords("en_US_pairs.txt"))

    override fun onCreateInputView(): View {
        // Called again after a configuration change (rotation, dark mode): start fresh. A search does not carry
        // over; go back to the stickers, so the next keys are not typed into the app by surprise.
        if (searching) show(KeyboardView.STICKERS)
        scope?.cancel()
        val scope = MainScope().also { this.scope = it }
        val container = (application as App).container
        val model = KeyboardModel(container.libraryBackend, scope).also { this.model = it }
        inserter = StickerInserter(this, container::originalOf, container.stickers::markUsed)
        // The saved theme and settings, not the in-memory copies: those may still hold the defaults on a fresh
        // start, which built the keyboard twice (about 0.4 s more on the first open).
        val palette = KeyboardPalette.of(this, savedTheme())
        builtDark = palette.dark
        val settings = savedSettings()
        builtLayout = layoutOf(settings)
        // Sound and vibration are read on every tap, so they apply at once.
        val feedback = KeyFeedback(this) { container.keyboardSettings.value }
        val panel = StickerPanelView(
            this,
            palette,
            container::thumbnailOf,
            Actions(model),
            feedback,
            heightScale = settings.height.scale,
            numberRow = settings.numberRow,
            topRow = layoutOf(settings).topRow,
        )
        val typing = TypingView(
            this,
            palette,
            Keys(),
            feedback,
            numberRow = settings.numberRow,
            toolbar = settings.toolbar,
            topRow = layoutOf(settings).topRow,
            clipboardButton = settings.clipboardHistory,
        )
        // With no top row on the letters, the search line goes in the results row instead.
        val search = StickerSearchView(
            this,
            palette,
            container::thumbnailOf,
            onSticker = ::send,
            onClose = { show(KeyboardView.STICKERS) },
            lineInside = !layoutOf(settings).topRow,
        ).apply { visibility = View.GONE }
        this.panel = panel
        this.typing = typing
        this.search = search
        typing.showPasswordChips(shownPasswordChips)
        // The sticker panel sets the height; the letters fill the same space on top of it. While searching, the
        // results row shows above them and the keyboard grows by its height.
        val frame = PanelFrame(this).apply {
            addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(typing, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        val root = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            addView(search, android.widget.LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(frame, android.widget.LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        // Dark system buttons under a light panel, light ones under a dark panel.
        window?.window?.let {
            WindowCompat.getInsetsController(it, root).isAppearanceLightNavigationBars = !palette.dark
        }
        scope.launch {
            model.state.collect {
                panel.render(it, password)
                search.collectionNames = it.collectionNames
            }
        }
        scope.launch { model.search.collect(search::render) }
        show(view)
        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        inputViewShown = true
        val container = (application as App).container
        val dark = KeyboardPalette.of(this, savedTheme()).dark
        val settings = savedSettings()
        val layout = layoutOf(settings)
        // Some apps restart input on the same field after taking a sticker: search stays open through that.
        // A restart can also mean another field (web pages, Compose), so the field has to look the same too.
        if (!restarting || info == null || isPasswordField(info.inputType) || fieldOf(info) != searchField) endSearch()
        if (builtDark != null && (dark != builtDark || layout != builtLayout)) setInputView(onCreateInputView())
        typing?.closeClipboard()
        watchSwitches()
        listenToClipboard(settings.clipboardHistory)
        info?.let(FieldTypesLog::log)
        password = info != null && isPasswordField(info.inputType)
        if (restarting) composer.reset() else composer.newField(atStart = info?.initialSelStart == 0)
        refreshStrip()
        cursor.forget(info?.initialSelStart ?: -1, info?.initialSelEnd ?: -1)
        aids = info != null && allowsTypingAids(info.inputType) && container.keyboardSettings.value.showsSuggestions
        learning = aids && info != null && allowsLearning(info.inputType, info.imeOptions) &&
            container.keyboardSettings.value.learnWords
        watchLearnedWords()
        caps.forget()
        if (info != null && info.initialSelStart == 0 && info.initialSelEnd == 0) {
            caps.atStart() // certain, also when the app has just emptied the field (Send)
        } else if (!restarting && info != null) {
            // The app's word for it when the field opened, until it answers again.
            typing?.shift?.autoCap(info.initialCapsMode != 0 && !password)
            typing?.refreshShift()
        }
        dressViews(info)
        selStart = info?.initialSelStart ?: -1
        selEnd = info?.initialSelEnd ?: -1
        // The keyboard may start after a copy it never heard: read the clipboard once per field.
        if (clipListener != null) readClip()
        clipboard.fieldEmpty(false) // that was the field before
        refreshClip()
        val model = model ?: return
        panel?.render(model.state.value, password)
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        val ours = cursor.onUpdate(newSelStart, newSelEnd, candidatesStart)
        if (!ours) caps.forget()
        if (aids) {
            val word = composer.current
            if (!ours) {
                // The user (or the app) moved the cursor: keep the word as it stands and forget the undo.
                if (word.isNotEmpty()) currentInputConnection?.finishComposingText()
                composer.reset()
                refreshStrip()
            } else if (word.isNotEmpty() && cursor.caughtUp && candidatesEnd - candidatesStart != word.length) {
                // The app ended or dropped the underlined word itself (some do on Send): let go of it too, or the
                // next letter would write the word again.
                composer.reset()
                cursor.forget(newSelStart, newSelEnd)
                caps.endWord()
                refreshStrip()
            }
        }
        selStart = newSelStart
        selEnd = newSelEnd
        refreshClip()
        // Our own typing already set Shift (and the user may have tapped it since).
        if (!caps.known) {
            if (newSelStart == 0 && newSelEnd == 0) caps.atStart()
            updateAutoCaps()
        }
    }

    /** Puts the views in the state [info]'s field opens with: page, Enter action, stickers allowed, auto-caps. */
    private fun dressViews(info: EditorInfo?) {
        val start = fieldStart(info?.inputType ?: 0, view)
        typing?.apply {
            // A search that outlived a restart keeps its page and its Done key.
            if (!searching) {
                showPage(start.page)
                setEnter(enterAction(info?.imeOptions ?: 0))
            }
            setStickersAllowed(start.stickersAllowed)
        }
        show(start.view)
        updateAutoCaps()
    }

    /**
     * Shows letters or stickers. The hidden one stays laid out (INVISIBLE) so the height never jumps (only search
     * grows the keyboard, by its results row). The sticker panel ends a search.
     */
    private fun show(target: KeyboardView) {
        if (target == KeyboardView.STICKERS) {
            endSearch()
            finishWord()
            typing?.closeClipboard()
        }
        view = target
        typing?.visibility = if (target == KeyboardView.LETTERS) View.VISIBLE else View.INVISIBLE
        panel?.visibility = if (target == KeyboardView.STICKERS) View.VISIBLE else View.INVISIBLE
        if (target == KeyboardView.LETTERS) panel?.clearHint()
    }

    private val searching: Boolean get() = typing?.searching == true

    /**
     * Opens sticker search (docs/KEYBOARD.md, Sticker search): the letters come back with the search line in their
     * top row (or in the results row when there is none) and the results row above; the keys type into the search,
     * never into the field. Enter is Done, which goes back to the sticker panel.
     */
    private fun startSearch() {
        val model = model ?: return
        val typing = typing ?: return
        val search = search ?: return
        if (password) return
        show(KeyboardView.LETTERS)
        finishWord()
        pageBeforeSearch = typing.page
        searchField = fieldOf(currentInputEditorInfo)
        model.openSearch()
        typing.showPage(TypingPage.LETTERS)
        typing.showSearch(true, if (builtLayout?.topRow == true) search.line else null)
        typing.setEnter(EnterAction.Action(EditorInfo.IME_ACTION_DONE))
        typing.shift.autoCap(false)
        typing.refreshShift()
        search.visibility = View.VISIBLE
    }

    /** Closes sticker search, if open: the results row goes, and the letters type into the field again. */
    private fun endSearch() {
        if (!searching) return
        model?.closeSearch()
        search?.apply {
            clearHint()
            visibility = View.GONE
        }
        typing?.apply {
            showSearch(false, null)
            showPage(pageBeforeSearch)
            setEnter(enterAction(currentInputEditorInfo?.imeOptions ?: 0))
        }
        updateAutoCaps()
        // However it ends, the keyboard goes back to the stickers it was opened from, so the next keys are not
        // typed into the app by surprise.
        view = KeyboardView.STICKERS
    }

    /** What tells one field from another; never its text. */
    private fun fieldOf(info: EditorInfo?) = info?.run {
        listOf(packageName, fieldId, inputType, imeOptions, hintText?.toString())
    }

    /**
     * Capital at the start of a sentence when the field asks for it. Known from our own edits while typing
     * ([caps]); otherwise the app is asked, without waiting ([askCaps]).
     */
    private fun updateAutoCaps() {
        val typing = typing ?: return
        if (typing.page != TypingPage.LETTERS || typing.searching) return
        val info = currentInputEditorInfo
        val wanted = if (info == null || info.inputType == 0 || password) false else caps.wanted(info.inputType)
        if (wanted == null) {
            askCaps()
        } else {
            typing.shift.autoCap(wanted)
            typing.refreshShift()
        }
    }

    /**
     * Asks the app for the cursor's caps mode, never the text. The call can block for up to 2 seconds while the app is
     * busy, so it runs off the main thread, one at a time; an answer is dropped once our own typing has settled it,
     * the user has changed Shift, or something newer was asked.
     */
    private fun askCaps() {
        capsQuestion++
        if (askingCaps) return
        val scope = loader ?: return
        askingCaps = true
        scope.launch {
            try {
                do {
                    val question = capsQuestion
                    val inputType = currentInputEditorInfo?.inputType ?: break
                    val connection = currentInputConnection ?: break
                    val shiftBefore = typing?.shift?.state
                    val mode = withContext(Dispatchers.IO) { connection.getCursorCapsMode(inputType) }
                    val typing = typing ?: break
                    if (question == capsQuestion && !caps.known && !password && !typing.searching &&
                        typing.page == TypingPage.LETTERS && typing.shift.state == shiftBefore
                    ) {
                        typing.shift.autoCap(mode != 0)
                        typing.refreshShift()
                    }
                } while (question != capsQuestion)
            } finally {
                askingCaps = false
            }
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        inputViewShown = false
        endSearch()
        finishWord()
        super.onFinishInputView(finishingInput)
        panel?.clearHint()
        typing?.dismissPopups()
        // Here so chips never show hidden (onFinishInput covers a field that ends while hidden).
        // A field that ends (Android runs this before the
        // next field starts, and asks again) drops them for good; hiding in the same field only takes the views down
        // and keeps the ticket, so an answer Android sends again when the keyboard comes back is still taken.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (finishingInput) passwordChips?.fieldEnded() else passwordChips?.hidden()
        }
    }

    /** A field ended while the keyboard was hidden: its chips (kept by [onFinishInputView]) are dropped for good. */
    override fun onFinishInput() {
        super.onFinishInput()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) passwordChips?.fieldEnded()
    }

    /**
     * Android 11+ asks how the password manager's chips should look for this field (docs/KEYBOARD.md, Password
     * suggestions). Asked in every field, the sticker panel open or not (the chips show when the letters do). No
     * request (null) when Password suggestions is off, the keyboard has no top row (Toolbar, Suggestions and
     * Clipboard history all off) or the manager can't take the style: Android then shows the manager's own popup.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? {
        val settings = savedSettings()
        if (!settings.passwordSuggestions || !layoutOf(settings).topRow) return null
        return passwordChips?.request(uiExtras, KeyboardPalette.of(this, savedTheme()))
    }

    /** The manager's chips for the field (an empty answer clears them); Android draws them, never the keyboard. */
    @RequiresApi(Build.VERSION_CODES.R)
    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        passwordChips?.answered(response)
        return true
    }

    private fun showPasswordChips(chips: PasswordChipViews?) {
        shownPasswordChips = chips
        typing?.showPasswordChips(chips)
    }

    /** Never take over the screen in landscape: the chat must stay visible. */
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onDestroy() {
        // Chips still being drawn must not reach torn-down views.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) passwordChips?.fieldEnded()
        listenToClipboard(false)
        scope?.cancel()
        scope = null
        loader?.cancel()
        loader = null
        if (active?.get() === this) active = null
        super.onDestroy()
    }

    /**
     * Sends [edits] to the field as one batch. The cursor tracker hears about them first: the field's selection
     * update can arrive before this returns (always when the field is in this app's own process).
     */
    private fun apply(edits: List<Edit>) {
        if (edits.isEmpty()) return
        val ic = currentInputConnection ?: return
        val region = cursor.composingRegion
        cursor.applied(edits)
        caps.applied(edits)
        ic.beginBatchEdit()
        // Re-mark our word first: some apps drop the underline without telling the keyboard, and replacing a word
        // that isn't marked any more would type it twice ("heyheya"). Positions come from our own edits, not reads.
        if (region != null && edits.first().let { it is Edit.Compose || it is Edit.Commit }) {
            ic.setComposingRegion(region.first, region.second)
        }
        for (edit in edits) {
            when (edit) {
                is Edit.Compose -> ic.setComposingText(edit.text, 1)
                is Edit.Commit -> ic.commitText(edit.text, 1)
                is Edit.DeleteBefore -> ic.deleteSurroundingText(edit.count, 0)
                Edit.FinishComposing -> ic.finishComposingText()
                Edit.DeleteKey -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            }
        }
        ic.endBatchEdit()
        refreshStrip()
    }

    /**
     * The one character before the cursor, or null at the start of the field: whether a new word stands on its own,
     * and whether a swiped word needs a space first. Read only when a word starts where this keyboard didn't put
     * the cursor itself; nothing is kept. When the field can't say, a letter is assumed (no correction, a space).
     * The read can block for seconds while the app is busy, so not at the start of the field, as after Send.
     */
    private fun charBeforeCursor(): Char? {
        if (cursor.atStart) return null
        val before = currentInputConnection?.getTextBeforeCursor(1, 0) ?: return 'x'
        return before.firstOrNull()
    }

    /** Keeps the word being typed as it is (before Enter, stickers, emoji, a cursor slide or leaving the field). */
    private fun finishWord() {
        if (!aids) return
        apply(composer.finish())
        refreshStrip() // between words nothing is applied, but the word before is gone: no guesses left showing
    }

    /** Text this keyboard put in by other means (Enter, an emoji, a sticker): follow the next selection update. */
    private fun cursorMovedElsewhere() {
        cursor.forget()
        caps.forget()
    }

    /** Our own edit where no word is being tracked ([aids] is off): the trackers hear about it before the field. */
    private fun follow(edit: Edit) {
        cursor.applied(listOf(edit))
        caps.applied(listOf(edit))
    }

    private fun send(sticker: Sticker) {
        val scope = scope ?: return
        val inserter = inserter ?: return
        cursorMovedElsewhere()
        scope.launch {
            val outcome = inserter.insert(currentInputConnection, currentInputEditorInfo, sticker)
            lastOutcome = outcome
            val hint = when (outcome) {
                InsertOutcome.SENT -> null
                InsertOutcome.COPIED -> R.string.kb_hint_copied
                InsertOutcome.COPIED_TYPE_REJECTED -> R.string.kb_hint_type_rejected
                InsertOutcome.BLOCKED -> R.string.kb_password
                InsertOutcome.FAILED -> R.string.kb_hint_failed
            }
            // While searching, the hint shows over the results row (the panel is hidden).
            val search = search?.takeIf { searching }
            when {
                hint == null -> {
                    panel?.clearHint()
                    search?.clearHint()
                }
                search != null -> search.showHint(getString(hint))
                else -> panel?.showHint(getString(hint))
            }
        }
    }

    private fun showPicker() = openPicker()

    /**
     * Starts or stops listening to the clipboard as Clipboard history says, at each field start and as soon as the
     * switch changes ([watchSwitches]). Off: no listener, no reads, every copy held is forgotten, the chip
     * goes and the clipboard panel closes.
     */
    private fun listenToClipboard(on: Boolean) {
        val manager = getSystemService(ClipboardManager::class.java) ?: return
        if (on == (clipListener != null)) return
        if (on) {
            val listener = ClipboardManager.OnPrimaryClipChangedListener(::onClipChanged)
            clipListener = listener
            manager.addPrimaryClipChangedListener(listener)
        } else {
            clipListener?.let(manager::removePrimaryClipChangedListener)
            clipListener = null
            clipboard.clear()
            typing?.showClip(null)
            typing?.closeClipboard()
        }
    }

    /** The clipboard changed (the phone fires this two or three times per copy, also while the keyboard is hidden). */
    private fun onClipChanged() {
        if (clipListener == null) return // turned off since this event was queued
        readClip()
        refreshClip()
        val typing = typing ?: return
        if (typing.clipboardOpen) typing.openClipboard(clipboard.recent(), System.currentTimeMillis())
    }

    /**
     * Hands the current clip to [clipboard]: text only from text clips (any `text/` type; the item's text, so a clip
     * that is only a link to a text file is not opened), its timestamp, whether the system marked it sensitive
     * (Android 13+), and whether it is this keyboard's own sticker copy (a URI from this app's file provider, which
     * only the sticker fallback puts on the clipboard). No clip yet counts as text with none, so it changes nothing.
     */
    private fun readClip() {
        val manager = getSystemService(ClipboardManager::class.java) ?: return
        val clip = runCatching { manager.primaryClip }.getOrNull()
        val description = clip?.description
        if (clip == null || description == null || clip.itemCount == 0) {
            clipboard.copied(null, 0, isText = true, isSensitive = false, isOwnWrite = false)
            return
        }
        val item = clip.getItemAt(0)
        val isText = description.hasMimeType("text/*")
        val sensitive = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true
        clipboard.copied(
            text = if (isText) item.text?.toString() else null,
            copiedAt = description.timestamp,
            isText = isText,
            isSensitive = sensitive,
            isOwnWrite = item.uri?.authority == fileProviderAuthority(this),
        )
    }

    /**
     * Shows the newest copy as a chip while the field is empty. Empty is told from the cursor when it can be, else
     * by reading at most one character before and one after it; only while the keyboard shows and there is a copy to
     * offer, and in any field with an input type (password fields too: the dots chip pastes a copied password).
     * Nothing read is kept. Hidden, nothing is read and no chip is offered; the next field start checks again.
     * The reads can block for seconds while the app is busy, so they run off the main thread; until the answer the
     * chip stays as it was, and an answer about a field or cursor that has changed since is dropped.
     */
    private fun refreshClip() {
        clipCheck?.cancel()
        val info = currentInputEditorInfo
        val ic = currentInputConnection
        val scope = loader
        val ask = inputViewShown && clipListener != null && info != null &&
            info.inputType != InputType.TYPE_NULL && clipboard.hasCopies() && fieldMayBeEmpty(selStart, selEnd)
        if (!ask || ic == null || scope == null) {
            offerClip(empty = false)
            return
        }
        typing?.showClip(clipboard.offers().firstOrNull())
        val (start, end) = selStart to selEnd
        clipCheck = scope.launch {
            val empty = withContext(Dispatchers.IO) {
                fieldIsEmpty(start, end, { ic.getTextBeforeCursor(1, 0) }, { ic.getTextAfterCursor(1, 0) })
            }
            offerClip(empty && inputViewShown)
        }
    }

    private fun offerClip(empty: Boolean) {
        clipboard.fieldEmpty(empty)
        typing?.showClip(clipboard.offers().firstOrNull())
    }

    /**
     * Pastes [clip] as text (a sensitive one is then gone). Returns false when it has gone since (expired, replaced,
     * or the clock changed): the chip and the panel are refreshed and nothing is pasted.
     */
    private fun paste(clip: Clip): Boolean {
        val text = clipboard.use(clip)
        if (text == null) {
            refreshClip()
            typing?.takeIf { it.clipboardOpen }?.openClipboard(clipboard.recent(), System.currentTimeMillis())
            return false
        }
        finishWord()
        cursorMovedElsewhere()
        currentInputConnection?.commitText(text, 1)
        clipCheck?.cancel()
        offerClip(empty = false) // it holds the copy now
        return true
    }

    /** Opens the system keyboard list; tests swap it so no system dialog covers the test screen. */
    @VisibleForTesting
    internal var openPicker: () -> Unit = { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }

    /**
     * Key presses from the letters. In plain text fields the word being typed is held by [composer] (only that word,
     * only until it ends); elsewhere text goes straight to the field. Nothing is kept.
     */
    private inner class Keys : TypingView.Actions {
        override fun onText(text: String) {
            keystrokes++
            swipeChoices = null
            if (searching) {
                model?.typeInSearch(text)
                typing?.shift?.typed()
                typing?.refreshShift()
                return
            }
            if (aids) {
                val autocorrect = (application as App).container.keyboardSettings.value.autocorrect
                apply(composer.type(text, autocorrect))
            } else {
                follow(Edit.Commit(text))
                currentInputConnection?.commitText(text, 1)
            }
            typing?.shift?.typed()
            updateAutoCaps()
        }

        override fun onBackspace() {
            keystrokes++
            swipeChoices = null
            if (searching) {
                model?.backspaceInSearch()
                return
            }
            if (aids) {
                apply(composer.backspace())
                // Deleting the whole word goes back to where it began, maybe the start of a sentence.
                if (composer.current.isEmpty() && caps.known) updateAutoCaps()
            } else {
                follow(Edit.DeleteKey)
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            }
        }

        override fun trailWidthDp(): Float = (application as App).container.keyboardSettings.value.trail.dp

        override fun canSwipe(): Boolean =
            !searching && aids && swiper != null && (application as App).container.keyboardSettings.value.swipe

        /**
         * Matches the swipe off the main thread; the best word goes in underlined (a space first where needed) and
         * the other matches wait in the strip. Shift applies as for typing: one capital, or all caps when locked.
         */
        override fun onSwipe(path: FloatArray, layout: KeyLayout) {
            val swiper = swiper ?: return
            val scope = scope ?: return
            val stamp = ++keystrokes
            scope.launch {
                val words = withContext(Dispatchers.Default) { swiper.match(path, layout) }
                if (words.isEmpty() || stamp != keystrokes) return@launch
                val typing = typing ?: return@launch
                val cased = words.map {
                    when (typing.shift.state) {
                        ShiftState.OFF -> it
                        ShiftState.ONCE -> it.replaceFirstChar { c -> c.uppercaseChar() }
                        ShiftState.LOCKED -> it.uppercase()
                    }
                }
                swipeChoices = cased.first() to cased.drop(1)
                apply(composer.swipe(cased.first()))
                typing.shift.typed()
                updateAutoCaps()
            }
        }

        /** Arrow key events, like a hardware keyboard: the field moves its own cursor; nothing is read. */
        override fun onMoveCursor(chars: Int) {
            if (searching) return
            finishWord()
            cursorMovedElsewhere()
            val key = if (chars < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
            repeat(kotlin.math.abs(chars)) { sendDownUpKeyEvents(key) }
        }

        override fun onEnter() {
            if (searching) {
                show(KeyboardView.STICKERS)
                return
            }
            finishWord()
            cursorMovedElsewhere()
            val info = currentInputEditorInfo
            when (val action = enterAction(info?.imeOptions ?: 0)) {
                is EnterAction.Action -> currentInputConnection?.performEditorAction(action.id)
                EnterAction.NewLine -> {
                    caps.applied(listOf(Edit.Commit("\n")))
                    composer.newLine()
                    currentInputConnection?.commitText("\n", 1)
                }
            }
            updateAutoCaps()
        }

        override fun onStickers() {
            if (!password) show(KeyboardView.STICKERS)
        }

        override fun onSwitchKeyboard() {
            finishWord()
            showPicker()
        }

        override fun onSuggestion(word: String, keep: Boolean) {
            keystrokes++
            swipeChoices = null
            // Between words a slot is a next-word guess; while typing it replaces the word.
            apply(if (composer.current.isEmpty()) composer.next(word) else composer.pick(word, keep))
            typing?.shift?.typed()
            updateAutoCaps()
        }

        override fun onClipboard() {
            finishWord()
            typing?.openClipboard(clipboard.recent(), System.currentTimeMillis())
        }

        override fun onPasteClip(clip: Clip): Boolean = paste(clip)

        override fun onSettings() {
            finishWord()
            startActivity(
                Intent(this@StickerImeService, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP,
                    ),
            )
        }
    }

    /** The saved keyboard settings (DataStore keeps them in memory after the first read, so this is quick). */
    private fun savedSettings(): KeyboardSettings =
        runBlocking { (application as App).container.keyboardSettingsStore.settings.first() }

    private fun savedTheme(): ThemeMode = runBlocking { (application as App).container.themeStore.theme.first() }

    /** The top row also holds the clipboard chip: Clipboard history keeps it with Toolbar and Suggestions off. */
    private fun layoutOf(s: KeyboardSettings) = Layout(
        s.numberRow,
        s.height,
        s.toolbar,
        topRow = s.toolbar || s.showsSuggestions || s.clipboardHistory,
        clipboard = s.clipboardHistory,
    )

    /**
     * Updates the suggestion strip for the word being typed. The lookup (several ms on a mid-range phone) runs off
     * the main thread, so typing never waits; a result for a word that has changed since is dropped.
     */
    private fun refreshStrip() {
        stripJob?.cancel()
        val typing = typing ?: return
        val speller = speller
        val word = composer.current
        if (!aids || speller == null) {
            typing.showSuggestions(emptyList())
            return
        }
        if (word.isEmpty()) {
            // Between words: guesses for the next word, or the toolbar (or a blank row) when there are none.
            val previous = composer.previous ?: return typing.showSuggestions(emptyList())
            stripJob = scope?.launch {
                val slots = withContext(Dispatchers.Default) { nextWordSlots(speller.predict(previous)) }
                if (composer.current.isEmpty() && composer.previous == previous) typing.showSuggestions(slots)
            }
            return
        }
        swipeChoices?.let { (swiped, choices) ->
            if (swiped == word) {
                typing.showSuggestions(stripSlots(word, choices, fix = null))
                return
            }
        }
        val autocorrect = (application as App).container.keyboardSettings.value.autocorrect && composer.mayCorrect
        val reverted = composer.revertedWords
        val previous = composer.previous
        stripJob = scope?.launch {
            val slots = withContext(Dispatchers.Default) {
                val fix = if (autocorrect) {
                    speller.autocorrect(word, reverted, previous)?.takeIf { it != word }
                } else {
                    null
                }
                stripSlots(word, speller.suggest(word, previous), fix)
            }
            if (composer.current == word) typing.showSuggestions(slots)
        }
    }

    private inner class Actions(private val model: KeyboardModel) : StickerPanelView.Actions {
        override fun onTab(tab: KeyboardTab) = model.selectTab(tab)
        override fun onChip(id: Long?) = model.selectChip(id)
        override fun onChipBack() = model.leaveLevel()
        override fun onKind(kind: StickerKind) = model.selectKind(kind)
        override fun onSticker(sticker: Sticker) = send(sticker)
        override fun onEmojiCategory(category: EmojiCategory) = model.selectEmojiCategory(category)

        /** Emoji go to the field as text, like a key; nothing is kept. */
        override fun onEmoji(emoji: String) {
            cursorMovedElsewhere()
            currentInputConnection?.commitText(emoji, 1)
        }
        override fun onLetters() = show(KeyboardView.LETTERS)
        override fun onSearch() = startSearch()
        override fun onSwitchKeyboard() = showPicker()
        override fun onBackspace() {
            cursorMovedElsewhere()
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }

        override fun onOpenApp() {
            startActivity(
                Intent(this@StickerImeService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    internal companion object {
        /** The running keyboard, for instrumented tests. */
        @VisibleForTesting
        @Volatile
        var active: WeakReference<StickerImeService>? = null

        @VisibleForTesting
        internal val StickerImeService.panelForTest: StickerPanelView? get() = panel

        @VisibleForTesting
        internal val StickerImeService.typingForTest: TypingView? get() = typing

        @VisibleForTesting
        internal val StickerImeService.searchForTest: StickerSearchView? get() = search

        @VisibleForTesting
        internal val StickerImeService.spellerLoadedForTest: Boolean get() = speller != null && swiper != null

        /** Whether the keyboard's current speller knows [word] (learned words included). */
        @VisibleForTesting
        internal fun StickerImeService.spellerKnowsForTest(word: String): Boolean = speller?.isKnown(word) == true

        @VisibleForTesting
        internal val StickerImeService.viewForTest: KeyboardView get() = view

        @VisibleForTesting
        internal val StickerImeService.loadedForTest: Boolean get() = model?.state?.value?.loaded == true

        @VisibleForTesting
        internal val StickerImeService.inserterForTest: StickerInserter? get() = inserter

        /** Whether the keyboard listens to the clipboard now (Clipboard history on). */
        @VisibleForTesting
        internal val StickerImeService.listensToClipboardForTest: Boolean get() = clipListener != null

        /** How many password chips are drawn for the field (counts only, never what they say). Main thread. */
        @VisibleForTesting
        internal val StickerImeService.passwordChipCountForTest: Int get() = shownPasswordChips?.count ?: 0

        /** Whether the keyboard holds no copy at all (sensitive or not). Main thread. */
        @VisibleForTesting
        internal val StickerImeService.clipboardHistoryEmptyForTest: Boolean get() = !clipboard.hasCopies()

        /** Forgets every copy the keyboard holds, so a test leaves nothing behind. Main thread. */
        @VisibleForTesting
        internal fun StickerImeService.clearClipboardHistoryForTest() {
            clipboard.clear()
            typing?.showClip(null)
            typing?.closeClipboard()
        }

        /** Rebuilds the panel, so it reads a library the test just swapped in. Main thread. */
        @VisibleForTesting
        internal fun StickerImeService.rebuildForTest() {
            lastOutcome = null
            setInputView(onCreateInputView())
            onStartInputView(currentInputEditorInfo, false)
        }
    }
}

/** Holds both views at the sticker panel's height, so the letters never grow past it. */
private class PanelFrame(context: android.content.Context) : FrameLayout(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val panel = getChildAt(0)
        measureChild(panel, widthMeasureSpec, heightMeasureSpec)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(panel.measuredHeight, MeasureSpec.EXACTLY))
    }
}
