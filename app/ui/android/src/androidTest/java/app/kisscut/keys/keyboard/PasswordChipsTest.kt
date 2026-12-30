package app.kisscut.keys.keyboard

import android.os.Build
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.kisscut.keys.App
import app.kisscut.keys.AppContainer
import app.kisscut.keys.debug.FakeAutofillService
import app.kisscut.keys.debug.ImeTestActivity
import app.kisscut.keys.debug.LoginTestActivity
import app.kisscut.keys.keyboard.StickerImeService.Companion.passwordChipCountForTest
import app.kisscut.keys.keyboard.StickerImeService.Companion.typingForTest
import app.kisscut.keys.settings.KeyboardSettings
import app.kisscut.keys.shared.db.StickerDatabase
import app.kisscut.keys.shared.db.buildStickerDatabase
import org.junit.After
import org.junit.AfterClass
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The password manager's chips in the real keyboard (docs/TESTING.md, Keyboard), Android 11+. The debug-only
 * [FakeAutofillService] stands in for the password manager, so the phone's real one (and its accounts) is never
 * used; the phone's own autofill service and keyboard are put back after every test and again after the class.
 * Chips are counted through a test hook, never read.
 */
@RunWith(AndroidJUnit4::class)
class PasswordChipsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as App
    private lateinit var realContainer: AppContainer
    private lateinit var db: StickerDatabase
    private lateinit var dir: File
    private lateinit var scenario: ActivityScenario<LoginTestActivity>
    private val keyboardSettings = MemoryKeyboardSettings()

    @Before
    fun setUp() {
        assumeTrue("inline suggestions need Android 11", Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
        realContainer = app.container
        db = Room.inMemoryDatabaseBuilder(app, StickerDatabase::class.java).buildStickerDatabase()
        dir = File(app.filesDir, "ime-test").apply { deleteRecursively(); mkdirs() }
        // The toolbar on, so the top row is there to come back.
        keyboardSettings.settings.value = KeyboardSettings(toolbar = true)
        app.container = AppContainer(app, db, dir, keyboardSettings, learnedWordsDir = File(dir, "no_backup"))
        shell("settings put secure autofill_service $FAKE_SERVICE")
        scenario = ActivityScenario.launch(LoginTestActivity::class.java)
    }

    @After
    fun tearDown() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        FakeAutofillService.answerDelayMs = 0
        try {
            if (::scenario.isInitialized) scenario.close()
        } finally {
            try {
                if (::realContainer.isInitialized) app.container = realContainer
                if (::db.isInitialized) db.close()
                if (::dir.isInitialized) dir.deleteRecursively()
            } finally {
                restoreAutofill()
            }
        }
    }

    @Test
    fun loginFieldShowsTheChipsAndATapFillsTheLogin() {
        focus { it.username }
        val count = waitFor(timeoutMs = 20_000) { onMain { service().passwordChipCountForTest.takeIf { it > 0 } } }
        assertEquals(FakeAutofillService.ACCOUNTS.size, count)
        // The chips take the whole row: the toolbar is hidden under them.
        waitFor { onMain { shownInTyping(KeyboardTags.PASSWORD_ROW) } }
        assertEquals(null, onMain { shownInTyping(KeyboardTags.TOOLBAR) })

        // The chip's content lives in another process: tap it on the screen, as a finger would, once the keyboard has
        // finished sliding in (a tap during the slide misses the chip).
        Thread.sleep(KEYBOARD_SETTLES_MS)
        val (x, y) = onMain {
            val chip = shownInTyping(KeyboardTags.passwordChip(0)) ?: fail("no first chip")
            val at = IntArray(2)
            chip.getLocationOnScreen(at)
            (at[0] + chip.width / 2) to (at[1] + chip.height / 2)
        }
        shell("input tap $x $y")

        val account = FakeAutofillService.ACCOUNTS.first()
        waitFor { text { it.username }.takeIf { t -> t == account.username } }
        waitFor { text { it.password }.takeIf { t -> t == account.password } }
    }

    @Test
    fun toolbarComesBackWhenTheFieldChanges() {
        focus { it.username }
        waitFor(timeoutMs = 20_000) { onMain { service().passwordChipCountForTest.takeIf { it > 0 } } }

        focus { it.notes }
        waitFor { onMain { service().passwordChipCountForTest.takeIf { it == 0 } } }
        waitFor { onMain { shownInTyping(KeyboardTags.TOOLBAR) } }
        assertEquals(null, onMain { shownInTyping(KeyboardTags.PASSWORD_ROW) })
    }

    /** Leaving the login at any moment while the chips are on their way: they never show in the next field. */
    @Test
    fun chipsNeverShowInTheFieldAfterTheLogin() {
        focus { it.username }
        waitFor(timeoutMs = 20_000) { onMain { service().passwordChipCountForTest.takeIf { it > 0 } } }
        focus { it.notes }
        for (delay in listOf(0L, 50, 100, 200, 300, 400)) {
            scenario.onActivity { it.username.requestFocus() }
            Thread.sleep(delay)
            scenario.onActivity { it.notes.requestFocus() }
            val end = System.currentTimeMillis() + LATE_CHIPS_WAIT_MS
            Thread.sleep(300) // the switch itself
            while (System.currentTimeMillis() < end) {
                assertEquals(0, onMain { service().passwordChipCountForTest }, "left after $delay ms")
                Thread.sleep(50)
            }
        }
        assertEquals(null, onMain { shownInTyping(KeyboardTags.PASSWORD_ROW) })
    }

    /** A slow password manager answers after the login was left: no chips there, but they show back in the login. */
    @Test
    fun aLateAnswerWaitsForTheLogin() {
        scenario.close()
        FakeAutofillService.answerDelayMs = SLOW_ANSWER_MS
        scenario = ActivityScenario.launch(LoginTestActivity::class.java)
        val asked = System.currentTimeMillis()
        focus { it.username }
        focus { it.notes }
        assertTrue(System.currentTimeMillis() - asked < SLOW_ANSWER_MS, "too slow to leave before the answer")
        while (System.currentTimeMillis() < asked + SLOW_ANSWER_MS + LATE_CHIPS_WAIT_MS) {
            assertEquals(0, onMain { service().passwordChipCountForTest })
            Thread.sleep(50)
        }
        focus { it.username }
        waitFor { onMain { service().passwordChipCountForTest.takeIf { it > 0 } } }
    }

    /** Hiding the keyboard in the same field and showing it again brings the chips back. */
    @Test
    fun chipsComeBackAfterTheKeyboardHidesInTheSameField() {
        focus { it.username }
        waitFor(timeoutMs = 20_000) { onMain { service().passwordChipCountForTest.takeIf { it > 0 } } }

        scenario.onActivity {
            it.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.username.windowToken, 0)
        }
        waitFor { onMain { service().takeIf { s -> s.typingForTest?.isShown != true } } }
        assertEquals(0, onMain { service().passwordChipCountForTest })

        focus { it.username }
        val count = waitFor(timeoutMs = 20_000) { onMain { service().passwordChipCountForTest.takeIf { it > 0 } } }
        assertEquals(FakeAutofillService.ACCOUNTS.size, count)
    }

    /**
     * Password suggestions off clears the chips at once and asks for none in the next field, so the toolbar stays.
     * The chips are seen first, so the fake service is known to answer. Only this test's in-memory settings change.
     */
    @Test
    fun withPasswordSuggestionsOffNoChipsShow() {
        focus { it.username }
        waitFor(timeoutMs = 20_000) { onMain { service().passwordChipCountForTest.takeIf { it > 0 } } }

        keyboardSettings.settings.value = KeyboardSettings(toolbar = true, passwordSuggestions = false)
        waitFor { onMain { service().passwordChipCountForTest.takeIf { it == 0 } } }
        waitFor { onMain { shownInTyping(KeyboardTags.TOOLBAR) } }
        assertEquals(null, onMain { shownInTyping(KeyboardTags.PASSWORD_ROW) })

        // A new login field with the setting off: given time to answer, still no chips.
        focus { it.notes }
        focus { it.username }
        Thread.sleep(NO_CHIPS_WAIT_MS)
        assertEquals(0, onMain { service().passwordChipCountForTest })
        assertEquals(null, onMain { shownInTyping(KeyboardTags.PASSWORD_ROW) })
        waitFor { onMain { shownInTyping(KeyboardTags.TOOLBAR) } }
    }

    // ---------------------------------------------------------------------------------------------

    /** Focuses a field and waits for the letters to show (asking again while the window settles). */
    private fun focus(field: (LoginTestActivity) -> EditText) {
        var tries = 0
        waitFor(timeoutMs = 20_000) {
            if (++tries % 10 == 0) shell("ime set $IME_ID")
            scenario.onActivity { activity ->
                val view = field(activity)
                if (activity.hasWindowFocus()) {
                    view.requestFocus()
                    activity.getSystemService(InputMethodManager::class.java).showSoftInput(view, 0)
                }
            }
            Thread.sleep(200)
            var focused = false
            scenario.onActivity { focused = field(it).hasFocus() }
            onMain { StickerImeService.active?.get()?.typingForTest?.takeIf { focused && it.isShown } }
        }
    }

    private fun service() = StickerImeService.active?.get() ?: fail("keyboard not running")

    /** The view tagged [tag] in the letters view, if it is on screen. Main thread. */
    private fun shownInTyping(tag: String): View? =
        service().typingForTest?.findViewWithTag<View>(tag)?.takeIf { it.isShown }

    private fun text(field: (LoginTestActivity) -> EditText): String {
        var text = ""
        scenario.onActivity { text = field(it).text.toString() }
        return text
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
        private const val FAKE_SERVICE = "app.kisscut.keys/.debug.FakeAutofillService"

        /** How long a field with Password suggestions off gets to show chips it shouldn't (they come in ~0.2 s). */
        private const val NO_CHIPS_WAIT_MS = 3_000L

        /** The keyboard's slide onto the screen, with room to spare. */
        private const val KEYBOARD_SETTLES_MS = 1_000L

        /** How long a login's late chips get to show up in the next field. */
        private const val LATE_CHIPS_WAIT_MS = 1_500L

        /** A slow password manager's answer: long enough to leave the login first (Android gives up after 5 s). */
        private const val SLOW_ANSWER_MS = 3_000L
        private var previousIme = ""

        /** The phone's own autofill service before the class ran ("null" or empty: none was set). */
        private var previousAutofill: String? = null

        private fun shell(cmd: String): String {
            val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)
            return android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
        }

        @JvmStatic
        @BeforeClass
        fun selectKeyboardAndRememberAutofill() {
            assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            val previous = shell("settings get secure autofill_service").trim()
            // A killed run can leave the fake selected; "restoring" it would hide that the real one is gone.
            check(previous != FAKE_SERVICE) {
                "The test autofill service is still selected from an earlier run: pick the real password manager " +
                    "again in Settings, Passwords and autofill, then rerun."
            }
            previousAutofill = previous
            previousIme = shell("settings get secure default_input_method").trim()
            shell("ime enable $IME_ID")
            shell("ime set $IME_ID")
            showKeyboardOnce()
        }

        /**
         * Brings the keyboard up in a field without a login first. A login that is the first field after the keyboard
         * starts can get no chips: Android sometimes asks before the keyboard's window is ready (its request then has
         * no window token), and takes the chips back instead of drawing them.
         */
        private fun showKeyboardOnce() {
            ActivityScenario.launch(ImeTestActivity::class.java).use { scenario ->
                val end = System.currentTimeMillis() + 20_000
                var shown = false
                while (!shown && System.currentTimeMillis() < end) {
                    scenario.onActivity {
                        it.plain.requestFocus()
                        it.getSystemService(InputMethodManager::class.java).showSoftInput(it.plain, 0)
                        shown = StickerImeService.active?.get()?.typingForTest?.isShown == true
                    }
                    Thread.sleep(200)
                }
                check(shown) { "The keyboard didn't come up." }
            }
        }

        /** Puts the phone's own autofill service back exactly (or none, if none was set). */
        private fun restoreAutofill() {
            val previous = previousAutofill ?: return
            if (previous.isEmpty() || previous == "null") {
                shell("settings delete secure autofill_service")
            } else {
                shell("settings put secure autofill_service $previous")
            }
        }

        @JvmStatic
        @AfterClass
        fun restoreKeyboardAndAutofill() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
            restoreAutofill()
            if (previousIme.isNotEmpty() && previousIme != "null" && previousIme != IME_ID) {
                shell("ime set $previousIme")
            }
        }
    }
}
