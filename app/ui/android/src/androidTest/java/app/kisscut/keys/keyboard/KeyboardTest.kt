package app.kisscut.keys.keyboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.Build
import android.os.PersistableBundle
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.recyclerview.widget.RecyclerView
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.kisscut.keys.App
import app.kisscut.keys.AppContainer
import app.kisscut.keys.R
import app.kisscut.keys.debug.ImeTestActivity
import app.kisscut.keys.debug.SeedData
import app.kisscut.keys.settings.KeyboardHeight
import app.kisscut.keys.settings.KeyboardSettings
import app.kisscut.keys.settings.KeyboardSettingsStore
import app.kisscut.keys.keyboard.StickerImeService.Companion.clearClipboardHistoryForTest
import app.kisscut.keys.keyboard.StickerImeService.Companion.clipboardHistoryEmptyForTest
import app.kisscut.keys.keyboard.StickerImeService.Companion.inserterForTest
import app.kisscut.keys.keyboard.StickerImeService.Companion.listensToClipboardForTest
import app.kisscut.keys.keyboard.StickerImeService.Companion.loadedForTest
import app.kisscut.keys.keyboard.StickerImeService.Companion.panelForTest
import app.kisscut.keys.keyboard.StickerImeService.Companion.spellerKnowsForTest
import app.kisscut.keys.keyboard.StickerImeService.Companion.typingForTest
import app.kisscut.keys.keyboard.StickerImeService.Companion.viewForTest
import app.kisscut.keys.keyboard.StickerImeService.Companion.rebuildForTest
import app.kisscut.keys.keyboard.StickerImeService.Companion.searchForTest
import app.kisscut.keys.keyboard.StickerImeService.Companion.spellerLoadedForTest
import app.kisscut.keys.shared.core.ByteSource
import app.kisscut.keys.shared.core.ImportResult
import app.kisscut.keys.shared.db.Sticker
import app.kisscut.keys.shared.db.StickerDatabase
import app.kisscut.keys.shared.db.buildStickerDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The real keyboard against [ImeTestActivity] (docs/TESTING.md, Keyboard). The IME is enabled and selected
 * with the `ime` shell command and reads an isolated library (in-memory database, `files/ime-test/`),
 * so the emulator's real library is never touched.
 */
@RunWith(AndroidJUnit4::class)
class KeyboardTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as App
    private lateinit var realContainer: AppContainer
    private lateinit var db: StickerDatabase
    private lateinit var dir: File
    private lateinit var container: AppContainer
    private lateinit var scenario: ActivityScenario<ImeTestActivity>
    private val keyboardSettings = MemoryKeyboardSettings()

    /** This test put clips on the phone's clipboard: [tearDown] clears it and the keyboard's history. */
    private var wroteClipboard = false

    private lateinit var reactions: Sticker
    private lateinit var cat: Sticker
    private lateinit var webp: Sticker
    private lateinit var gif: Sticker
    private var reactionsId = 0L
    private var catsId = 0L
    private var workId = 0L

    @Before
    fun setUp() = runBlocking {
        realContainer = app.container
        db = Room.inMemoryDatabaseBuilder(app, StickerDatabase::class.java).buildStickerDatabase()
        dir = File(app.filesDir, "ime-test").apply { deleteRecursively(); mkdirs() }
        container = AppContainer(app, db, dir, keyboardSettings, learnedWordsDir = File(dir, "no_backup"))
        app.container = container

        reactionsId = container.collections.create("Reactions", null).id
        catsId = container.collections.create("Cats", reactionsId).id
        workId = container.collections.create("Work", null).id
        reactions = add(SeedData.face(1, size = 96), reactionsId)
        cat = add(SeedData.face(2, size = 96), catsId)
        webp = add(SeedData.face(3, size = 96, webp = true), workId)
        gif = add(SeedData.blinkGif(0xFF9B8CFF.toInt(), size = 48), workId)

        ImeTestActivity.received.clear()
        scenario = ActivityScenario.launch(ImeTestActivity::class.java)
    }

    @After
    fun tearDown() {
        if (wroteClipboard) clearClipboard()
        scenario.close()
        app.container = realContainer
        db.close()
        dir.deleteRecursively()
    }

    @Test
    fun tappedStickerIsCommittedAndCountsAsUsed() = runBlocking {
        focusStickers { it.anyImage }
        tapSticker(reactions)

        val got = waitFor { ImeTestActivity.received.firstOrNull() }
        assertEquals(ImeTestActivity.FIELD_ANY, got.field)
        // Stored as PNG or lossless WebP, whichever was smaller; the field takes any image, so it goes as stored.
        assertEquals(reactions.mimeType, got.mimeType)
        assertEquals(reactions.mimeType, got.resolvedType)
        waitFor { service().lastOutcome?.takeIf { it == InsertOutcome.SENT } }

        val used = waitFor { runBlocking { container.stickers.observeRecents().first() }.firstOrNull() }
        assertEquals(reactions.id, used.id)
        assertEquals(1, used.useCount)
    }

    @Test
    fun searchTypesIntoTheSearchFindsByTagAndSends() = runBlocking {
        container.tags.addUserTag(reactions.id, "happy")
        focusStickers { it.anyImage }
        val panelHeight = onMain { panel().height }
        click(KeyboardTags.SEARCH)
        val search = waitFor { onMain { service().searchForTest?.takeIf { it.isShown } } }
        // The letters are back, and the keyboard grew by the results row.
        assertEquals(KeyboardView.LETTERS, onMain { service().viewForTest })
        assertTrue(onMain { service().typingForTest!!.height + search.height } > panelHeight)

        type(listOf("h", "a", "p").map(::keyTag))
        waitFor { onMain { searchIds().takeIf { it == listOf(reactions.id) } } }
        assertEquals("", scenarioText { it.anyImage }, "search letters must not reach the field")

        // An app restarting input on the same field (some do after taking a sticker) keeps the search.
        scenario.onActivity { it.getSystemService(InputMethodManager::class.java).restartInput(it.anyImage) }
        instrumentation.waitForIdleSync()
        Thread.sleep(500)
        assertTrue(onMain { search.isShown })
        assertEquals(listOf(reactions.id), onMain { searchIds() })

        // A collection name matches too, and Backspace edits the search.
        type(List(3) { KeyboardTags.KEY_BACKSPACE } + listOf("w", "o", "r").map(::keyTag))
        waitFor { onMain { searchIds().takeIf { it.toSet() == setOf(webp.id, gif.id) } } }

        type(listOf(keyTag("x")))
        waitFor { onMain { search.findViewWithTag<View>(KeyboardTags.SEARCH_EMPTY)?.takeIf { it.isShown } } }

        type(List(4) { KeyboardTags.KEY_BACKSPACE } + keyTag("h"))
        waitFor { onMain { searchIds().takeIf { it == listOf(reactions.id) } } }
        onMain { search.findViewWithTag<View>(KeyboardTags.sticker(reactions.id)).performClick() }
        val got = waitFor { ImeTestActivity.received.firstOrNull() }
        assertEquals(ImeTestActivity.FIELD_ANY, got.field)
        assertTrue(onMain { search.isShown }, "search stays open after sending")

        // Back closes search: the sticker panel returns and the keyboard shrinks again.
        onMain { search.line.findViewWithTag<View>(KeyboardTags.SEARCH_CLOSE).performClick() }
        waitFor { onMain { panel().takeIf { it.isShown && !search.isShown } } }
        assertEquals(KeyboardView.STICKERS, onMain { service().viewForTest })
        assertEquals("", scenarioText { it.anyImage })
    }

    @Test
    fun searchShowsTheCopyHintOverItsResultsWithNoTopRow() {
        keyboardSettings.settings.value = KeyboardSettings(suggestions = false)
        waitFor { container.keyboardSettings.value.takeIf { !it.suggestions } }
        focusStickers { it.plain }
        click(KeyboardTags.SEARCH)
        val search = waitFor { onMain { service().searchForTest?.takeIf { it.isShown } } }
        // No top row on the letters: the search line sits in the results view.
        assertTrue(onMain { search.line.parent === search && search.line.isShown })

        type("work".map { keyTag(it.toString()) })
        waitFor { onMain { searchIds().takeIf { it.toSet() == setOf(webp.id, gif.id) } } }
        onMain { search.findViewWithTag<View>(KeyboardTags.sticker(webp.id)).performClick() }
        waitFor { service().lastOutcome?.takeIf { it == InsertOutcome.COPIED } }
        assertEquals(app.getString(R.string.kb_hint_copied), onMain { search.hintText?.toString() })
    }

    @Test
    fun closingSearchPutsBackThePageTheLettersWereOn() {
        focus { it.anyImage }
        fun padding() = onMain {
            service().typingForTest!!.run { listOf(paddingLeft, paddingTop, paddingRight, paddingBottom) }
        }
        val before = padding()
        type(listOf(KeyboardTags.page(TypingPage.SYMBOLS.name), KeyboardTags.STICKERS))
        click(KeyboardTags.SEARCH)
        val search = waitFor { onMain { service().searchForTest?.takeIf { it.isShown } } }
        assertEquals(TypingPage.LETTERS, onMain { service().typingForTest!!.page })

        onMain { search.line.findViewWithTag<View>(KeyboardTags.SEARCH_CLOSE).performClick() }
        click(KeyboardTags.LETTERS)
        assertEquals(TypingPage.SYMBOLS, onMain { service().typingForTest!!.page })
        assertEquals(before, padding())
    }

    @Test
    fun webpGoesAsPngWhereOnlyPngIsAccepted() {
        focusStickers { it.pngOnly }
        tab(KeyboardTags.collection(workId))
        tapSticker(webp)

        val got = waitFor { ImeTestActivity.received.firstOrNull() }
        assertEquals(ImeTestActivity.FIELD_PNG, got.field)
        assertEquals("image/png", got.mimeType)
        assertTrue(got.uri.toString().endsWith(".png"), got.uri.toString())
        // The stored file is untouched.
        assertTrue(container.originalOf(webp)!!.name.endsWith(".webp"))
    }

    @Test
    fun animatedStickerRejectedByFieldIsCopiedWithHint() {
        focusStickers { it.pngOnly }
        tab(KeyboardTags.collection(workId))
        tapSticker(gif)

        waitFor { service().lastOutcome?.takeIf { it == InsertOutcome.COPIED_TYPE_REJECTED } }
        assertEquals(app.getString(R.string.kb_hint_type_rejected), onMain { panel().hintText?.toString() })
        assertTrue(ImeTestActivity.received.isEmpty())
    }

    @Test
    fun fieldWithoutImagesGetsClipboardAndHint() {
        focusStickers { it.plain }
        tab(KeyboardTags.collection(reactionsId))
        tapSticker(reactions)

        waitFor { service().lastOutcome?.takeIf { it == InsertOutcome.COPIED } }
        assertEquals(app.getString(R.string.kb_hint_copied), onMain { panel().hintText?.toString() })
        // What went on the clipboard. Reading the clipboard back is not possible here: the emulator returns a
        // redacted text clip to the test.
        val clip = onMain { service().inserterForTest?.lastCopied } ?: fail("nothing copied")
        assertTrue(clip.description.hasMimeType("image/png"))
        assertTrue(clip.getItemAt(0).uri.toString().endsWith(".png"))
        assertEquals(app.packageName + ".fileprovider", clip.getItemAt(0).uri.authority)
        // Copying is not sending: no use recorded.
        assertNull(runBlocking { container.stickers.observeRecents().first() }.firstOrNull())
    }

    @Test
    fun webpOnTheClipboardIsAPngCopyThatOutlivesTheNextSend() {
        focusStickers { it.plain }
        tab(KeyboardTags.collection(workId))
        tapSticker(webp)

        waitFor { service().lastOutcome?.takeIf { it == InsertOutcome.COPIED } }
        val clip = onMain { service().inserterForTest?.lastCopied } ?: fail("nothing copied")
        assertTrue(clip.description.hasMimeType("image/png"), "pasting WebP fails in some apps")
        val copy = File(File(app.cacheDir, "send"), clip.getItemAt(0).uri.lastPathSegment!!)
        assertTrue(copy.isFile, copy.path)

        // A later send clears its own copies, but not the file the clipboard points to.
        focusStickers { it.pngOnly }
        tab(KeyboardTags.collection(workId))
        tapSticker(webp)
        waitFor { ImeTestActivity.received.firstOrNull() }
        assertTrue(copy.isFile, "clipboard copy still there")
        assertTrue(container.originalOf(webp)!!.name.endsWith(".webp"), "stored file untouched")
    }

    @Test
    fun passwordFieldOpensLettersWithStickersOff() {
        focus { it.password }
        assertEquals(KeyboardView.LETTERS, onMain { service().viewForTest })
        val stickerKey = onMain { service().typingForTest!!.findViewWithTag<View>(KeyboardTags.STICKERS) }
        assertTrue(!onMain { stickerKey.isEnabled })
        onMain { stickerKey.performClick() }
        assertEquals(KeyboardView.LETTERS, onMain { service().viewForTest })
        type(listOf("p", "w").map(::keyTag))
        waitFor { scenarioText { it.password }.takeIf { t -> t == "pw" } }
    }

    @Test
    fun autocorrectFixesOnSpaceAndBackspaceUndoesIt() {
        keyboardSettings.settings.value = KeyboardSettings(autocorrect = true)
        waitFor { container.keyboardSettings.value.takeIf { it.autocorrect } }
        focus { it.plain }
        waitFor { onMain { service().spellerLoadedForTest }.takeIf { it } }
        type(listOf("t", "e", "h", KeyboardTags.SPACE).map(::keyTag))
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "the " } }
        click(KeyboardTags.KEY_BACKSPACE, inTyping = true)
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "teh " } }
        // Undone once, never corrected again in this field.
        type(listOf("t", "e", "h", KeyboardTags.SPACE).map(::keyTag))
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "teh teh " } }
        // A known word is left alone, and Backspace then deletes normally.
        type(listOf("f", "o", "r", "m", KeyboardTags.SPACE).map(::keyTag))
        click(KeyboardTags.KEY_BACKSPACE, inTyping = true)
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "teh teh form" } }
    }

    @Test
    fun autocorrectIsOffByDefaultAndNeverInPasswords() {
        focus { it.plain }
        waitFor { onMain { service().spellerLoadedForTest }.takeIf { it } }
        type(listOf("t", "e", "h", KeyboardTags.SPACE).map(::keyTag))
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "teh " } }

        keyboardSettings.settings.value = KeyboardSettings(autocorrect = true)
        waitFor { container.keyboardSettings.value.takeIf { it.autocorrect } }
        focus { it.password }
        type(listOf("t", "e", "h", KeyboardTags.SPACE).map(::keyTag))
        waitFor { scenarioText { it.password }.takeIf { t -> t == "teh " } }
    }

    @Test
    fun anUndoneCorrectionIsLearnedAndNotCorrectedInTheNextField() {
        keyboardSettings.settings.value = KeyboardSettings(autocorrect = true)
        waitFor { container.keyboardSettings.value.takeIf { it.autocorrect } }
        focus { it.plain }
        waitFor { onMain { service().spellerLoadedForTest }.takeIf { it } }
        type(listOf("t", "e", "h", KeyboardTags.SPACE).map(::keyTag))
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "the " } }
        click(KeyboardTags.KEY_BACKSPACE, inTyping = true)
        waitFor { container.learnedWords.words.value.takeIf { it.isLearned("teh") } }
        // A new field forgets this field's undo; only learning keeps "teh" now.
        focus { it.send }
        type(listOf("t", "e", "h", KeyboardTags.SPACE).map(::keyTag))
        waitFor { scenarioText { it.send }.takeIf { t -> t == "teh " } }
        assertTrue(File(dir, "no_backup/learned_words.txt").readText().contains("teh\t"), "saved to the file")

        // Clear learned words (Settings) applies to the running keyboard at once, in the same field.
        container.learnedWords.clear()
        waitFor { container.learnedWords.words.value.takeIf { it.entries.isEmpty() } }
        waitFor { onMain { service().spellerKnowsForTest("teh") }.takeIf { !it } }
        type(listOf("t", "e", "h", KeyboardTags.SPACE).map(::keyTag))
        waitFor { scenarioText { it.send }.takeIf { t -> t == "teh the " } }
        assertFalse(File(dir, "no_backup/learned_words.txt").exists(), "the file is gone")
    }

    @Test
    fun wordsTypedTwiceAreLearnedButNeverInIncognitoOrPasswordFieldsOrWithLearningOff() {
        keyboardSettings.settings.value = KeyboardSettings(learnWords = false)
        waitFor { container.keyboardSettings.value.takeIf { !it.learnWords } }
        focus { it.plain }
        waitFor { onMain { service().spellerLoadedForTest }.takeIf { it } }
        type("blorf blorf ".map { keyTag(if (it == ' ') KeyboardTags.SPACE else it.toString()) })
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "blorf blorf " } }
        keyboardSettings.settings.value = KeyboardSettings()
        waitFor { container.keyboardSettings.value.takeIf { it.learnWords } }
        focus { it.incognito }
        type("vrolp vrolp ".map { keyTag(if (it == ' ') KeyboardTags.SPACE else it.toString()) })
        waitFor { scenarioText { it.incognito }.takeIf { t -> t == "vrolp vrolp " } }
        focus { it.password }
        type("zinth zinth ".map { keyTag(if (it == ' ') KeyboardTags.SPACE else it.toString()) })
        waitFor { scenarioText { it.password }.takeIf { t -> t == "zinth zinth " } }
        focus { it.plain }
        type("kwamp kwamp ".map { keyTag(if (it == ' ') KeyboardTags.SPACE else it.toString()) })
        // Changes apply in order, so once "kwamp" is in, the earlier fields' words would be too.
        val words = waitFor { container.learnedWords.words.value.takeIf { it.isLearned("kwamp") } }
        assertEquals(listOf("kwamp"), words.entries.map { it.text })
    }

    @Test
    fun undoNeverDeletesWhereTheUserMovedTheCursor() {
        keyboardSettings.settings.value = KeyboardSettings(autocorrect = true)
        waitFor { container.keyboardSettings.value.takeIf { it.autocorrect } }
        focus { it.plain }
        waitFor { onMain { service().spellerLoadedForTest }.takeIf { it } }
        type(listOf("o", "k", KeyboardTags.SPACE, "t", "e", "h", KeyboardTags.SPACE).map(::keyTag))
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "ok the " } }
        // The user taps right after "ok" (the app moves the cursor), then presses Backspace.
        scenario.onActivity { it.plain.setSelection(2) }
        Thread.sleep(500)
        click(KeyboardTags.KEY_BACKSPACE, inTyping = true)
        // A normal Backspace at the new spot, not an undo of "the".
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "o the " } }
    }

    @Test
    fun aFieldWithTextInItChecksTheCharacterBeforeANewWord() {
        keyboardSettings.settings.value = KeyboardSettings(autocorrect = true)
        waitFor { container.keyboardSettings.value.takeIf { it.autocorrect } }
        // A draft already in the box, like Discord keeps: the word after its space is corrected.
        scenario.onActivity {
            it.plain.setText("hello ")
            it.plain.setSelection(6)
        }
        focus { it.plain }
        waitFor { onMain { service().spellerLoadedForTest }.takeIf { it } }
        type(listOf("w", "l", "r", "l", "d", KeyboardTags.SPACE).map(::keyTag))
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "hello world " } }
        // Glued to text that was already there: left alone.
        scenario.onActivity {
            it.plain.setText("john@")
            it.plain.setSelection(5)
        }
        Thread.sleep(500)
        type(listOf("g", "m", "i", "a", "l", KeyboardTags.SPACE).map(::keyTag))
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "john@gmial " } }
    }

    @Test
    fun theStripSuggestsWhileTypingAndATapPutsTheWordIn() {
        focus { it.plain }
        waitFor { onMain { service().spellerLoadedForTest }.takeIf { it } }
        type(listOf("t", "o", "m", "o").map(::keyTag))
        // The best word sits in the middle slot.
        waitFor { onMain { slotText(1) }.takeIf { it == "tomorrow" } }
        click(KeyboardTags.suggestion(1), inTyping = true)
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "tomorrow " } }
    }

    @Test
    fun betweenWordsTheStripGuessesTheNextWordUntilEnter() {
        focus { it.plain }
        waitFor { onMain { service().spellerLoadedForTest }.takeIf { it } }
        type(listOf("t", "h", "a", "n", "k", KeyboardTags.SPACE).map(::keyTag))
        // The likeliest next word sits in the middle slot; a tap puts it in with a space.
        waitFor { onMain { slotText(1) }.takeIf { it == "you" } }
        click(KeyboardTags.suggestion(1), inTyping = true)
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "thank you " } }
        // Enter drops the word before: no guesses, the strip is gone and the row itself stays.
        click(KeyboardTags.ENTER, inTyping = true)
        waitFor {
            val strip = onMain { service().typingForTest?.findViewWithTag<View>(KeyboardTags.STRIP) }
            onMain { strip?.isShown == false }.takeIf { it }
        }
    }

    @Test
    fun withAutocorrectTheStripOffersTheFixAndTheTypedWordToKeep() {
        keyboardSettings.settings.value = KeyboardSettings(autocorrect = true)
        waitFor { container.keyboardSettings.value.takeIf { it.autocorrect } }
        focus { it.plain }
        waitFor { onMain { service().spellerLoadedForTest }.takeIf { it } }
        type(listOf("t", "e", "h").map(::keyTag))
        waitFor { onMain { slotText(1) }.takeIf { it == "the" } }
        assertEquals("“teh”", onMain { slotText(0) })
        // Keep what was typed: it goes in as is and is not corrected again in this field.
        click(KeyboardTags.suggestion(0), inTyping = true)
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "teh " } }
        type(listOf("t", "e", "h", KeyboardTags.SPACE).map(::keyTag))
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "teh teh " } }
    }

    @Test
    fun swipingTypesWordsWithASpaceBetween() {
        focus { it.plain }
        waitFor { onMain { service().spellerLoadedForTest }.takeIf { it } }
        swipe("hello")
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "hello" } }
        swipe("world")
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "hello world" } }
        // Backspace takes the swiped word back whole.
        click(KeyboardTags.KEY_BACKSPACE, inTyping = true)
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "hello " } }
    }

    @Test
    fun aTapThatDriftsALittleIsStillATap() {
        focus { it.plain }
        waitFor { onMain { service().spellerLoadedForTest }.takeIf { it } }
        val (x, y, w) = keyCentre('q')
        val down = android.os.SystemClock.uptimeMillis()
        dispatch(down, android.view.MotionEvent.ACTION_DOWN, x, y)
        dispatch(down, android.view.MotionEvent.ACTION_MOVE, x + w * 0.3f, y)
        dispatch(down, android.view.MotionEvent.ACTION_UP, x + w * 0.3f, y)
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "q" } }
    }

    @Test
    fun noSwipeInPasswordsOrWhenSwitchedOff() {
        focus { it.password }
        swipe("hello")
        Thread.sleep(800)
        assertTrue(scenarioText { it.password }.length <= 1, scenarioText { it.password })

        keyboardSettings.settings.value = KeyboardSettings(swipe = false)
        waitFor { container.keyboardSettings.value.takeIf { !it.swipe } }
        focus { it.plain }
        waitFor { onMain { service().spellerLoadedForTest }.takeIf { it } }
        swipe("hello")
        Thread.sleep(800)
        assertTrue(scenarioText { it.plain }.length <= 1, scenarioText { it.plain })
    }

    @Test
    fun anAppEndingTheWordNeverGetsItTypedTwice() {
        focus { it.plain }
        type(listOf("h", "e", "y").map(::keyTag))
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "hey" } }
        // Some apps end the underlined word themselves (on Send, in search boxes) without moving the cursor.
        scenario.onActivity { android.view.inputmethod.BaseInputConnection.removeComposingSpans(it.plain.text) }
        Thread.sleep(500)
        type(listOf("a").map(::keyTag))
        Thread.sleep(500)
        assertEquals("heya", scenarioText { it.plain })
    }

    @Test
    fun typesTextWithShiftSpaceAndBackspace() {
        focus { it.plain }
        type(listOf(KeyboardTags.SHIFT, "h", "i", KeyboardTags.SPACE, "t", "h", "e", "r", "e", "x").map(::keyTag))
        click(KeyboardTags.KEY_BACKSPACE, inTyping = true)
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "Hi there" } }
    }

    @Test
    fun capitalsFollowTheTypingWithoutAskingTheApp() {
        for (suggestions in listOf(true, false)) {
            keyboardSettings.settings.value = KeyboardSettings(suggestions = suggestions)
            waitFor { container.keyboardSettings.value.takeIf { it.suggestions == suggestions } }
            scenario.onActivity { it.sentences.setText("") }
            focus { it.sentences }
            waitFor { shiftState().takeIf { it == ShiftState.ONCE } }
            Thread.sleep(500) // the questions of the field start are answered
            val asked = capsQuestions()
            type("hi. yo you? ok".map { if (it == ' ') KeyboardTags.SPACE else it.toString() }.flatMap {
                if (it == "?") listOf(KeyboardTags.page("SYMBOLS"), it, KeyboardTags.page("LETTERS")) else listOf(it)
            }.map(::keyTag))
            waitFor { scenarioText { it.sentences }.takeIf { t -> t == "Hi. Yo you? Ok" } }
            Thread.sleep(300)
            assertEquals(asked, capsQuestions(), "typing must not wait for the app (suggestions $suggestions)")

            // Deleting back to the sentence start wants the capital again.
            type(List(2) { KeyboardTags.KEY_BACKSPACE })
            waitFor { shiftState().takeIf { it == ShiftState.ONCE } }
            // A tap elsewhere does ask: inside a word there is no capital.
            scenario.onActivity { it.sentences.setSelection(5) }
            waitFor { shiftState().takeIf { it == ShiftState.OFF } }
            scenario.onActivity { it.sentences.setSelection(4) }
            waitFor { shiftState().takeIf { it == ShiftState.ONCE } }
            // An app that empties the field (Send) starts over.
            scenario.onActivity { it.sentences.setSelection(5) }
            waitFor { shiftState().takeIf { it == ShiftState.OFF } }
            scenario.onActivity { it.sentences.setText("") }
            waitFor { shiftState().takeIf { it == ShiftState.ONCE } }
        }
    }

    @Test
    fun theFirstLetterAfterTheAppEmptiesTheFieldDoesNotWaitForIt() {
        withClipboardHistory(toolbar = true)
        focus { it.sentences }
        if (onMain { service().viewForTest } == KeyboardView.STICKERS) click(KeyboardTags.LETTERS)
        copyText("abc")
        val label = app.getString(R.string.kb_clip_paste, "abc")
        waitFor { chipWith(label) }
        for (round in 1..2) {
            type(listOf("h", "i").map(::keyTag))
            waitFor { scenarioText { it.sentences }.takeIf { t -> t == "Hi" } }
            val asked = capsQuestions()
            scenario.onActivity { it.sentences.setText("") } // what a chat app does on Send
            waitFor { shiftState().takeIf { it == ShiftState.ONCE } }
            assertEquals(asked, capsQuestions(), "a capital at once, not when a busy app gets to answer")
            waitFor { chipWith(label) } // the clipboard check still runs, without holding up typing
            // Opening the stickers and coming back changes nothing in the field: still no wait.
            click(KeyboardTags.TOOLBAR_STICKERS, inTyping = true)
            click(KeyboardTags.LETTERS)
        }
        type(listOf("y", "o").map(::keyTag))
        waitFor { scenarioText { it.sentences }.takeIf { t -> t == "Yo" } }
        assertEquals(0, waitingReads())
        // Where the keyboard didn't put the cursor, inside text, the one character before is still checked.
        scenario.onActivity { it.sentences.setSelection(1) }
        waitFor { shiftState().takeIf { it == ShiftState.OFF } }
        type(listOf(keyTag("a")))
        waitFor { scenarioText { it.sentences }.takeIf { t -> t == "Yao" } }
        assertEquals(1, waitingReads())
    }

    @Test
    fun overlappingFingersTypeInTheOrderTheyLand() {
        focus { it.plain }
        if (onMain { service().viewForTest } == KeyboardView.STICKERS) click(KeyboardTags.LETTERS)
        // The second finger lifts first, then the first one: "t" landed first.
        overlap("t", "h", firstLiftsFirst = false)
        overlap("e", KeyboardTags.SPACE, firstLiftsFirst = false)
        overlap("o", "k", firstLiftsFirst = true)
        // Space first, a letter over it; and two fingers on one key type it twice.
        overlap(KeyboardTags.SPACE, "a", firstLiftsFirst = false)
        overlap("l", "l", firstLiftsFirst = false)
        overlap("s", "s", firstLiftsFirst = true)
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "the ok allss" } }
        Thread.sleep(700) // no long press or space hold left behind
        assertEquals("the ok allss", scenarioText { it.plain })
        assertFalse(onMain { service().typingForTest!!.findViewWithTag<View>(KeyboardTags.key("s")).isPressed })
    }

    @Test
    fun holdingALetterAndSlidingTypesAnAccent() {
        focus { it.plain }
        if (onMain { service().viewForTest } == KeyboardView.STICKERS) click(KeyboardTags.LETTERS)
        val key = waitFor { onMain { service().typingForTest?.findViewWithTag<View>(KeyboardTags.key("e")) } }
        val down = android.os.SystemClock.uptimeMillis()
        fun touch(action: Int, x: Float) = touch(key, down, action, x)
        touch(android.view.MotionEvent.ACTION_DOWN, key.width / 2f)
        Thread.sleep(700)
        // The first choice sits above the finger: one key width to the right is the second, "è".
        touch(android.view.MotionEvent.ACTION_MOVE, key.width * 1.5f)
        touch(android.view.MotionEvent.ACTION_UP, key.width * 1.5f)
        waitFor { scenarioText { it.plain }.takeIf { t -> t.isNotEmpty() } }
        assertTrue(scenarioText { it.plain } in setOf("è", "È"), scenarioText { it.plain })
    }

    @Test
    fun slidingOnSpaceMovesTheCursorWithoutTypingASpace() {
        focus { it.plain }
        type(listOf("a", "b", "c").map(::keyTag))
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "abc" } }
        val space = waitFor { onMain { service().typingForTest?.findViewWithTag<View>(KeyboardTags.SPACE) } }
        val slop = android.view.ViewConfiguration.get(app).scaledTouchSlop
        val step = app.resources.displayMetrics.density * 12
        val start = onMain { space.width / 2f }
        val down = android.os.SystemClock.uptimeMillis()
        fun touch(action: Int, x: Float) = touch(space, down, action, x)
        touch(android.view.MotionEvent.ACTION_DOWN, start)
        // Past the slop, then two and a half steps left: the cursor moves two characters.
        touch(android.view.MotionEvent.ACTION_MOVE, start - slop - step * 2.5f)
        touch(android.view.MotionEvent.ACTION_UP, start - slop - step * 2.5f)
        type(listOf("x").map(::keyTag))
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "axbc" } }
    }

    @Test
    fun holdingSpaceOpensTheKeyboardListAndTypesNothing() {
        focus { it.plain }
        if (onMain { service().viewForTest } == KeyboardView.STICKERS) click(KeyboardTags.LETTERS)
        var opened = 0
        onMain { service().openPicker = { opened++ } }
        val space = waitFor { onMain { service().typingForTest?.findViewWithTag<View>(KeyboardTags.SPACE) } }
        val x = onMain { space.width / 2f }
        val down = android.os.SystemClock.uptimeMillis()
        touch(space, down, android.view.MotionEvent.ACTION_DOWN, x)
        waitFor { onMain { opened.takeIf { it == 1 } } }
        touch(space, down, android.view.MotionEvent.ACTION_UP, x)
        type(listOf("a").map(::keyTag))
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "a" } }
        assertEquals(1, opened)
    }

    @Test
    fun numberRowAndHeightRebuildTheKeyboard() {
        focus { it.plain }
        if (onMain { service().viewForTest } == KeyboardView.STICKERS) click(KeyboardTags.LETTERS)
        val before = onMain { service().typingForTest!!.height }
        assertNull(onMain { service().typingForTest?.findViewWithTag<View>(KeyboardTags.key("1")) })

        keyboardSettings.settings.value = KeyboardSettings(numberRow = true, height = KeyboardHeight.LARGE)
        waitFor { container.keyboardSettings.value.takeIf { it.numberRow } }
        onMain { service().rebuildForTest() }
        // Letters open with digits on top, and the keyboard is taller.
        click(KeyboardTags.key("1"), inTyping = true)
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "1" } }
        val after = waitFor { onMain { service().typingForTest!!.height.takeIf { h -> h > before } } }
        assertTrue(after > before)
    }

    @Test
    fun toolbarOpensStickersAndEmojiAndKeepsKeySize() {
        focus { it.plain }
        if (onMain { service().viewForTest } == KeyboardView.STICKERS) click(KeyboardTags.LETTERS)
        fun keyHeight() = onMain { service().typingForTest?.findViewWithTag<View>(KeyboardTags.key("q"))?.height }

        // A new keyboard lays out once before the nav bar inset arrives: wait until the size holds still.
        fun settledKeyHeight(): Int {
            var last = -1
            repeat(20) {
                Thread.sleep(300)
                val now = keyHeight() ?: 0
                if (now > 0 && now == last) return now
                last = now
            }
            fail("key height never settled (last $last)")
        }
        val keyBefore = settledKeyHeight()
        assertNull(onMain { service().typingForTest?.findViewWithTag<View>(KeyboardTags.TOOLBAR) })

        keyboardSettings.settings.value = KeyboardSettings(toolbar = true)
        waitFor { container.keyboardSettings.value.takeIf { it.toolbar } }
        onMain { service().rebuildForTest() }
        val toolbar = waitFor {
            onMain { service().typingForTest?.findViewWithTag<android.view.ViewGroup>(KeyboardTags.TOOLBAR) }
        }
        // No Switch keyboard button any more (M7.4): hold Space does that.
        val switchLabel = app.getString(R.string.kb_switch_keyboard)
        val labels = onMain { (0 until toolbar.childCount).map { toolbar.getChildAt(it).contentDescription } }
        assertFalse(switchLabel in labels, labels.toString())
        // The sticker key moved up to the toolbar, and the letters kept their height.
        assertNull(onMain { service().typingForTest?.findViewWithTag<View>(KeyboardTags.STICKERS) })
        val keyAfter = settledKeyHeight()
        assertTrue(kotlin.math.abs(keyAfter - keyBefore) <= 2, "$keyBefore -> $keyAfter")

        // The keyboard list is still one action away on the space bar.
        var opened = 0
        onMain { service().openPicker = { opened++ } }
        val space = waitFor { onMain { service().typingForTest?.findViewWithTag<View>(KeyboardTags.SPACE) } }
        onMain {
            val info = android.view.accessibility.AccessibilityNodeInfo.obtain()
            space.onInitializeAccessibilityNodeInfo(info)
            space.performAccessibilityAction(info.actionList.first { it.label == switchLabel }.id, null)
        }
        waitFor { onMain { opened.takeIf { it == 1 } } }

        // One button for stickers and emoji: it opens the panel on the tab used last.
        click(KeyboardTags.TOOLBAR_STICKERS, inTyping = true)
        waitFor { onMain { service().viewForTest.takeIf { it == KeyboardView.STICKERS } } }
        click(KeyboardTags.EMOJI)
        click(KeyboardTags.LETTERS)
        click(KeyboardTags.TOOLBAR_STICKERS, inTyping = true)
        val grid = waitFor { onMain { service().panelForTest?.findViewWithTag<View>(KeyboardTags.GRID_EMOJI) } }
        waitFor { onMain { grid.isShown.takeIf { it } } }
    }

    @Test
    fun aCopyShowsAsAChipInAnEmptyFieldAndPastesOnTap() {
        withClipboardHistory()
        focus { it.plain }
        if (onMain { service().viewForTest } == KeyboardView.STICKERS) click(KeyboardTags.LETTERS)
        copyText("hello there")
        val chip = waitFor { chipWith(app.getString(R.string.kb_clip_paste, "hello there")) }
        onMain { chip.performClick() }
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "hello there" } }
        // The field has text now: no chip.
        waitFor { onMain { shownChip() == null }.takeIf { it } }
    }

    @Test
    fun theChipGoesWhileTypingAndComesBackAfterDeletingEverything() {
        withClipboardHistory()
        focus { it.plain }
        if (onMain { service().viewForTest } == KeyboardView.STICKERS) click(KeyboardTags.LETTERS)
        copyText("abc")
        val label = app.getString(R.string.kb_clip_paste, "abc")
        waitFor { chipWith(label) }
        type(listOf("h", "i").map(::keyTag))
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "hi" } }
        waitFor { onMain { shownChip() == null }.takeIf { it } }
        click(KeyboardTags.KEY_BACKSPACE, inTyping = true)
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "h" } }
        assertNull(onMain { shownChip() }, "a draft gets no chip")
        click(KeyboardTags.KEY_BACKSPACE, inTyping = true)
        waitFor { scenarioText { it.plain }.takeIf { t -> t.isEmpty() } }
        waitFor { chipWith(label) }
    }

    @Test
    fun aSensitiveCopyShowsDotsAndIsGoneAfterOnePaste() {
        assumeTrue("EXTRA_IS_SENSITIVE is Android 13+", Build.VERSION.SDK_INT >= 33)
        withClipboardHistory()
        focus { it.plain }
        if (onMain { service().viewForTest } == KeyboardView.STICKERS) click(KeyboardTags.LETTERS)
        copyText("hunter2", sensitive = true)
        val chip = waitFor { chipWith(app.getString(R.string.kb_clip_paste_sensitive)) }
        assertTrue(onMain { containsText(chip, "\u2022".repeat(8)) }, "shown as dots")
        assertFalse(onMain { containsText(chip, "hunter2") })
        onMain { chip.performClick() }
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "hunter2" } }
        // Emptied again, the password is not offered: it was used up and never entered the history. Older copies
        // (earlier tests, the phone's own clipboard) may show instead.
        scenario.onActivity { it.plain.setText("") }
        Thread.sleep(1_000)
        val after = onMain { shownChip() }
        if (after != null) {
            assertFalse(onMain { after.contentDescription == app.getString(R.string.kb_clip_paste_sensitive) })
            assertFalse(onMain { containsText(after, "\u2022".repeat(8)) })
        }
    }

    @Test
    fun thePanelListsCopiesPastesTheTappedOneAndShowsPasted() {
        withClipboardHistory(toolbar = true)
        focus { it.plain }
        if (onMain { service().viewForTest } == KeyboardView.STICKERS) click(KeyboardTags.LETTERS)
        copyText("first copy")
        waitFor { chipWith(app.getString(R.string.kb_clip_paste, "first copy")) }
        copyText("second copy")
        waitFor { chipWith(app.getString(R.string.kb_clip_paste, "second copy")) }

        click(KeyboardTags.TOOLBAR_CLIPBOARD, inTyping = true)
        val newest = waitFor { onMain { shownInTyping(KeyboardTags.clipRow(0)) } }
        val older = waitFor { onMain { shownInTyping(KeyboardTags.clipRow(1)) } }
        assertEquals(app.getString(R.string.kb_clip_paste, "second copy"), onMain { newest.contentDescription })
        assertEquals(app.getString(R.string.kb_clip_paste, "first copy"), onMain { older.contentDescription })
        assertNull(onMain { shownInTyping(KeyboardTags.key("q")) }, "the panel takes the letters' place")

        onMain { older.performClick() }
        waitFor { scenarioText { it.plain }.takeIf { t -> t == "first copy" } }
        val pasted = app.getString(R.string.kb_clip_pasted)
        assertTrue(onMain { containsShownText(older, pasted) })
        waitFor(timeoutMs = 5_000) { onMain { containsShownText(older, pasted) }.takeIf { !it } }

        click(KeyboardTags.CLIP_LETTERS, inTyping = true)
        waitFor { onMain { shownInTyping(KeyboardTags.key("q")) } }
    }

    @Test
    fun theKeyboardsOwnStickerCopyNeverShowsOrEndsTheHeldPassword() {
        // Only a sensitive copy shows whether the sticker copy counted as someone else's copy: a newer non-text
        // copy would end it, the keyboard's own write must not.
        assumeTrue("EXTRA_IS_SENSITIVE is Android 13+", Build.VERSION.SDK_INT >= 33)
        withClipboardHistory()
        focus { it.plain }
        if (onMain { service().viewForTest } == KeyboardView.STICKERS) click(KeyboardTags.LETTERS)
        copyText("hunter2", sensitive = true)
        val sensitive = app.getString(R.string.kb_clip_paste_sensitive)
        waitFor { chipWith(sensitive) }

        click(KeyboardTags.STICKERS, inTyping = true)
        tab(KeyboardTags.collection(reactionsId))
        tapSticker(reactions)
        waitFor { service().lastOutcome?.takeIf { it == InsertOutcome.COPIED } }
        click(KeyboardTags.LETTERS)
        Thread.sleep(1_000)
        assertTrue(chipWith(sensitive) != null, "the sticker copy is the keyboard's own write")
    }

    @Test
    fun turningClipboardHistoryOffWhileTheKeyboardIsUpForgetsEverythingAtOnce() {
        withClipboardHistory(toolbar = true)
        focus { it.plain }
        if (onMain { service().viewForTest } == KeyboardView.STICKERS) click(KeyboardTags.LETTERS)
        copyText("forget me")
        waitFor { chipWith(app.getString(R.string.kb_clip_paste, "forget me")) }
        click(KeyboardTags.TOOLBAR_CLIPBOARD, inTyping = true)
        waitFor { onMain { shownInTyping(KeyboardTags.clipRow(0)) } }

        // Off in Settings while the same field stays open: no new field, no new copy.
        keyboardSettings.settings.value = KeyboardSettings(toolbar = true)
        waitFor { onMain { (!service().listensToClipboardForTest).takeIf { it } } }
        assertTrue(onMain { service().clipboardHistoryEmptyForTest }, "every copy forgotten")
        waitFor { onMain { shownInTyping(KeyboardTags.key("q")) } }
        assertNull(onMain { shownChip() })
        assertNull(onMain { shownInTyping(KeyboardTags.clipRow(0)) }, "the panel closed")
        waitFor { onMain { (shownInTyping(KeyboardTags.TOOLBAR_CLIPBOARD) == null).takeIf { it } } }

        // On again: nothing old comes back, and the next copy shows.
        keyboardSettings.settings.value = KeyboardSettings(toolbar = true, clipboardHistory = true)
        waitFor { onMain { service().listensToClipboardForTest.takeIf { it } } }
        waitFor { onMain { shownInTyping(KeyboardTags.TOOLBAR_CLIPBOARD) } }
        assertNull(onMain { shownChip() })
        copyText("a new copy")
        waitFor { chipWith(app.getString(R.string.kb_clip_paste, "a new copy")) }
    }

    @Test
    fun withClipboardHistoryOffNothingShowsAndNothingListens() {
        keyboardSettings.settings.value = KeyboardSettings(toolbar = true)
        waitFor { container.keyboardSettings.value.takeIf { it.toolbar } }
        focus { it.plain }
        if (onMain { service().viewForTest } == KeyboardView.STICKERS) click(KeyboardTags.LETTERS)
        copyText("not for the keyboard")
        Thread.sleep(1_000)
        assertFalse(onMain { service().listensToClipboardForTest })
        assertNull(onMain { shownChip() })
        assertNull(onMain { service().typingForTest?.findViewWithTag<View>(KeyboardTags.TOOLBAR_CLIPBOARD) })
    }

    @Test
    fun accentsAreActionsForTalkBack() {
        focus { it.plain }
        if (onMain { service().viewForTest } == KeyboardView.STICKERS) click(KeyboardTags.LETTERS)
        val key = waitFor { onMain { service().typingForTest?.findViewWithTag<View>(KeyboardTags.key("n")) } }
        val label = app.getString(R.string.kb_type_alternate, "ñ")
        onMain {
            val info = android.view.accessibility.AccessibilityNodeInfo.obtain()
            key.onInitializeAccessibilityNodeInfo(info)
            val action = info.actionList.first { it.label == label }
            key.performAccessibilityAction(action.id, null)
        }
        waitFor { scenarioText { it.plain }.takeIf { t -> t.equals("ñ", ignoreCase = true) } }
    }

    @Test
    fun enterRunsTheFieldsSendAction() {
        focus { it.send }
        type(listOf("o", "k").map(::keyTag))
        click(KeyboardTags.ENTER, inTyping = true)
        var actions = emptyList<Int>()
        waitFor { scenario.onActivity { actions = it.actions.toList() }; actions.takeIf { a -> a.isNotEmpty() } }
        assertEquals(listOf(android.view.inputmethod.EditorInfo.IME_ACTION_SEND), actions)
        assertEquals("ok", scenarioText { it.send })
    }

    @Test
    fun stickerKeyAndAbcSwapViewsAndTypingContinues() {
        focus { it.anyImage }
        if (onMain { service().viewForTest } == KeyboardView.STICKERS) click(KeyboardTags.LETTERS)
        type(listOf("a").map(::keyTag))
        click(KeyboardTags.STICKERS, inTyping = true)
        assertEquals(KeyboardView.STICKERS, onMain { service().viewForTest })
        tapSticker(reactions)
        waitFor { ImeTestActivity.received.firstOrNull() }
        click(KeyboardTags.LETTERS)
        assertEquals(KeyboardView.LETTERS, onMain { service().viewForTest })
        type(listOf("b").map(::keyTag))
        waitFor { scenarioText { it.anyImage }.takeIf { t -> t == "ab" } }
    }

    @Test
    fun emojiTabTypesEmojiByCategory() {
        focusStickers { it.plain }
        tab(KeyboardTags.EMOJI)
        click(KeyboardTags.emojiCategory(EmojiCategory.FOOD.name))
        val first = onMain { EmojiAdapter.shown(EmojiCategory.FOOD).first() }
        click(KeyboardTags.emoji(first))
        waitFor { scenarioText { it.plain }.takeIf { t -> t == first } }
        // The sticker type switch means nothing here, so it is hidden.
        assertEquals(
            View.INVISIBLE,
            onMain { (panel().findViewWithTag<View>(KeyboardTags.kind("ALL")).parent as View).visibility },
        )
    }

    @Test
    fun switchingTabsAndChipsShowsTheRightStickers() {
        focusStickers { it.anyImage }
        tab(KeyboardTags.collection(reactionsId))
        waitFor { gridIds().takeIf { it == setOf(reactions.id, cat.id) } }

        click(KeyboardTags.chip(catsId))
        waitFor { gridIds().takeIf { it == setOf(cat.id) } }

        tab(KeyboardTags.collection(workId))
        waitFor { gridIds().takeIf { it == setOf(webp.id, gif.id) } }

        click(KeyboardTags.kind("ANIMATED"))
        waitFor { gridIds().takeIf { it == setOf(gif.id) } }
    }

    @Test
    fun aFolderInsideASubfolderIsReachedThroughItsChip() = runBlocking {
        val kittensId = container.collections.create("Kittens", catsId).id
        val kitten = add(SeedData.face(4, size = 96), kittensId)
        focusStickers { it.anyImage }
        tab(KeyboardTags.collection(reactionsId))
        waitFor { gridIds().takeIf { it == setOf(reactions.id, cat.id, kitten.id) } }

        click(KeyboardTags.chip(catsId))
        waitFor { onMain { panel().findViewWithTag<View>(KeyboardTags.CHIP_BACK) } }
        click(KeyboardTags.chip(kittensId))
        waitFor { gridIds().takeIf { it == setOf(kitten.id) } }

        click(KeyboardTags.CHIP_BACK)
        waitFor { gridIds().takeIf { it == setOf(cat.id, kitten.id) } }
        assertNull(onMain { panel().findViewWithTag<View>(KeyboardTags.CHIP_BACK) })
    }

    // ---------------------------------------------------------------------------------------------

    private suspend fun add(bytes: ByteArray, collectionId: Long): Sticker =
        (container.importer.import(ByteSource { bytes }, collectionId) as ImportResult.Added).sticker

    private fun shell(cmd: String) = Companion.shell(cmd)

    /** Focuses a field, shows the keyboard and points it at the test library. */
    private fun focus(attempt: Int = 1, field: (ImeTestActivity) -> EditText) {
        // showSoftInput is ignored until the window has focus, so keep asking until the panel shows.
        // If another keyboard opened instead, select ours again and restart the field.
        var tries = 0
        waitFor(timeoutMs = 20_000) {
            if (++tries % 10 == 0) shell("ime set $IME_ID")
            scenario.onActivity { activity ->
                val view = field(activity)
                if (activity.hasWindowFocus()) {
                    if (tries % 10 == 0) view.clearFocus()
                    view.requestFocus()
                    activity.getSystemService(InputMethodManager::class.java).showSoftInput(view, 0)
                }
            }
            Thread.sleep(200)
            onMain { StickerImeService.active?.get()?.panelForTest?.takeIf { (it.parent as View).isShown } }
        }
        onMain { service().rebuildForTest() }
        val ready = runCatching {
            waitFor(timeoutMs = 5_000) {
                onMain { panel().takeIf { it.isLaidOut && service().loadedForTest && (it.parent as View).isShown } }
            }
        }
        // The keyboard can hide again while the field settles; show it once more.
        if (ready.isFailure) {
            check(attempt < 3) { "keyboard did not settle" }
            focus(attempt + 1, field)
        }
    }

    /** Opens the field with the sticker panel showing (the keyboard may open on letters). */
    private fun focusStickers(field: (ImeTestActivity) -> EditText) {
        focus(field = field)
        if (onMain { service().viewForTest } != KeyboardView.STICKERS) click(KeyboardTags.STICKERS, inTyping = true)
        waitFor { onMain { panel().takeIf { it.isShown } } }
    }

    private fun service() = StickerImeService.active?.get() ?: fail("keyboard not running")

    private fun panel() = service().panelForTest ?: fail("no panel")

    private fun tab(tag: String) = click(tag)

    private fun click(tag: String, inTyping: Boolean = false) {
        val view = waitFor {
            onMain {
                val root: View = if (inTyping) service().typingForTest ?: fail("no letters") else panel()
                root.findViewWithTag<View>(tag)?.takeIf { it.isShown }
            }
        }
        onMain { view.performClick() }
    }

    /** Taps keys on the letters, switching from the sticker panel first if it is showing. */
    private fun type(keys: List<String>) {
        if (onMain { service().viewForTest } == KeyboardView.STICKERS) click(KeyboardTags.LETTERS)
        keys.forEach { click(it, inTyping = true) }
    }

    /** Letters map to their key tag; other tags pass through. */
    /** The text shown in suggestion slot [slot] (0 to 2), or null. Main thread. */
    private fun slotText(slot: Int): String? {
        val cell = service().typingForTest?.findViewWithTag<android.view.ViewGroup>(KeyboardTags.suggestion(slot))
        return (cell?.getChildAt(0) as? android.widget.TextView)?.text?.toString()
    }

    /** Centre of letter [c]'s key in the letters view, and the key's width. Main thread inside. */
    private fun keyCentre(c: Char): Triple<Float, Float, Float> = onMain {
        val typing = service().typingForTest!!
        val key = typing.findViewWithTag<View>(KeyboardTags.key(c.toString()))
        val r = android.graphics.Rect()
        key.getDrawingRect(r)
        typing.offsetDescendantRectToMyCoords(key, r)
        Triple(r.exactCenterX(), r.exactCenterY(), r.width().toFloat())
    }

    private fun dispatch(down: Long, action: Int, x: Float, y: Float) = onMain {
        val e = android.view.MotionEvent.obtain(down, android.os.SystemClock.uptimeMillis(), action, x, y, 0)
        service().typingForTest!!.dispatchTouchEvent(e)
        e.recycle()
    }

    private fun shiftState(): ShiftState = onMain { service().typingForTest!!.shift.state }

    private fun capsQuestions(): Int {
        var n = 0
        scenario.onActivity { n = it.capsQuestions.get() }
        return n
    }

    private fun waitingReads(): Int {
        var n = 0
        scenario.onActivity { n = it.waitingReads.get() }
        return n
    }

    /** Two fingers: [first] lands, then [second] while it is still down; then both lift. */
    private fun overlap(first: String, second: String, firstLiftsFirst: Boolean) = onMain {
        val typing = service().typingForTest!!
        val at = listOf(first, second).map {
            val key = typing.findViewWithTag<View>(keyTag(it))
            val r = android.graphics.Rect(0, 0, key.width, key.height)
            typing.offsetDescendantRectToMyCoords(key, r)
            android.view.MotionEvent.PointerCoords().apply {
                x = r.exactCenterX(); y = r.exactCenterY(); pressure = 1f; size = 1f
            }
        }
        val props = List(2) { android.view.MotionEvent.PointerProperties().apply { id = it } }
        val down = android.os.SystemClock.uptimeMillis()
        fun send(action: Int, vararg fingers: Int) {
            val e = android.view.MotionEvent.obtain(
                down, android.os.SystemClock.uptimeMillis(), action, fingers.size,
                fingers.map { props[it] }.toTypedArray(), fingers.map { at[it] }.toTypedArray(),
                0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0,
            )
            typing.dispatchTouchEvent(e)
            e.recycle()
        }
        val indexShift = android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT
        send(android.view.MotionEvent.ACTION_DOWN, 0)
        send(android.view.MotionEvent.ACTION_POINTER_DOWN or (1 shl indexShift), 0, 1)
        val lifts = if (firstLiftsFirst) 0 else 1
        send(android.view.MotionEvent.ACTION_POINTER_UP or (lifts shl indexShift), 0, 1)
        send(android.view.MotionEvent.ACTION_UP, 1 - lifts)
    }

    /** Traces [word] across the letter keys with a real finger's events: down, moves between keys, up. */
    private fun swipe(word: String) {
        if (onMain { service().viewForTest } == KeyboardView.STICKERS) click(KeyboardTags.LETTERS)
        val keys = word.map { keyCentre(it) }
        val down = android.os.SystemClock.uptimeMillis()
        dispatch(down, android.view.MotionEvent.ACTION_DOWN, keys[0].first, keys[0].second)
        for (i in 0 until keys.size - 1) {
            for (s in 1..6) {
                val t = s / 6f
                val x = keys[i].first + (keys[i + 1].first - keys[i].first) * t
                val y = keys[i].second + (keys[i + 1].second - keys[i].second) * t
                dispatch(down, android.view.MotionEvent.ACTION_MOVE, x, y)
                Thread.sleep(8)
            }
        }
        dispatch(down, android.view.MotionEvent.ACTION_UP, keys.last().first, keys.last().second)
    }

    /** Turns Clipboard history on (in memory) before the next field opens. */
    private fun withClipboardHistory(toolbar: Boolean = false) {
        keyboardSettings.settings.value = KeyboardSettings(clipboardHistory = true, toolbar = toolbar)
        waitFor { container.keyboardSettings.value.takeIf { it.clipboardHistory && it.toolbar == toolbar } }
    }

    /** Puts [text] on the clipboard from the test screen, marked sensitive if asked (Android 13+). */
    private fun copyText(text: String, sensitive: Boolean = false) = scenario.onActivity {
        wroteClipboard = true
        val clip = ClipData.newPlainText("test", text)
        if (sensitive && Build.VERSION.SDK_INT >= 33) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        it.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    }

    /**
     * Empties the phone's clipboard (what was on it before the test is gone either way) and the keyboard's history,
     * so no test copy, the password one included, stays behind.
     */
    private fun clearClipboard() {
        scenario.onActivity {
            val manager = it.getSystemService(ClipboardManager::class.java)
            if (Build.VERSION.SDK_INT >= 28) {
                manager.clearPrimaryClip()
            } else {
                manager.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }
        onMain { StickerImeService.active?.get()?.clearClipboardHistoryForTest() }
    }

    /** The view tagged [tag] in the letters view, if it is on screen. Main thread. */
    private fun shownInTyping(tag: String): View? =
        service().typingForTest?.findViewWithTag<View>(tag)?.takeIf { it.isShown }

    /** The clipboard chip on screen (toolbar or strip), or null. Main thread. */
    private fun shownChip(): View? = shownInTyping(KeyboardTags.CLIP_CHIP)

    /** The chip once it reads [description] for TalkBack, or null. */
    private fun chipWith(description: String): View? =
        onMain { shownChip()?.takeIf { it.contentDescription == description } }

    private fun containsShownText(view: View, text: String): Boolean = view.isShown && when (view) {
        is android.widget.TextView -> view.text.toString() == text
        is android.view.ViewGroup -> (0 until view.childCount).any { containsShownText(view.getChildAt(it), text) }
        else -> false
    }

    private fun keyTag(k: String) = if (k.length == 1) KeyboardTags.key(k) else k

    private fun scenarioText(field: (ImeTestActivity) -> EditText): String {
        var text = ""
        scenario.onActivity { text = field(it).text.toString() }
        return text
    }

    private fun tapSticker(sticker: Sticker) = click(KeyboardTags.sticker(sticker.id))

    /** The search results row, in order. Main thread. */
    private fun searchIds(): List<Long> {
        val row = service().searchForTest!!.findViewWithTag<RecyclerView>(KeyboardTags.SEARCH_RESULTS)
        return (row.adapter as StickerAdapter).currentList.map { it.id }
    }

    private fun gridIds(): Set<Long> = onMain {
        val grid = panel().findViewWithTag<RecyclerView>(KeyboardTags.GRID)
        (grid.adapter as StickerAdapter).currentList.map { it.id }.toSet()
    }

    private fun containsText(view: View, text: String): Boolean = when (view) {
        is android.widget.TextView -> view.text.toString() == text
        is android.view.ViewGroup -> (0 until view.childCount).any { containsText(view.getChildAt(it), text) }
        else -> false
    }

    /** Sends one finger event at [x], mid-height, to [view]; [down] is when the press began. */
    private fun touch(view: View, down: Long, action: Int, x: Float) = onMain {
        val now = android.os.SystemClock.uptimeMillis()
        val e = android.view.MotionEvent.obtain(down, now, action, x, view.height / 2f, 0)
        view.dispatchTouchEvent(e)
        e.recycle()
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun <T : Any> waitFor(timeoutMs: Long = 10_000, check: () -> T?): T {
        val end = System.currentTimeMillis() + timeoutMs
        var last: Throwable? = null
        while (System.currentTimeMillis() < end) {
            try {
                check()?.let { return it }
            } catch (e: Throwable) {
                last = e
            }
            Thread.sleep(100)
        }
        throw AssertionError("timed out", last)
    }

    companion object {
        private const val IME_ID = "app.kisscut.keys/.keyboard.StickerImeService"
        private var previousIme = ""

        private fun shell(cmd: String): String {
            val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)
            return android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
        }

        /** Select the sticker keyboard once for the class; switching per test races with the old keyboard. */
        @JvmStatic
        @org.junit.BeforeClass
        fun selectKeyboard() {
            previousIme = shell("settings get secure default_input_method").trim()
            shell("ime enable $IME_ID")
            shell("ime set $IME_ID")
        }

        @JvmStatic
        @org.junit.AfterClass
        fun restoreKeyboard() {
            if (previousIme.isNotEmpty() && previousIme != "null" && previousIme != IME_ID) {
                shell("ime set $previousIme")
            }
        }
    }
}

/** Keyboard settings in memory: tests never write the phone's real settings file (also used by PasswordChipsTest). */
internal class MemoryKeyboardSettings : KeyboardSettingsStore {
    override val settings = kotlinx.coroutines.flow.MutableStateFlow(KeyboardSettings())
    override suspend fun set(settings: KeyboardSettings) {
        this.settings.value = settings
    }
}
