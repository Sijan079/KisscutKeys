package app.kisscut.keys.keyboard

import android.text.InputType
import android.text.TextUtils
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.kisscut.keys.shared.core.words.Edit
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random
import kotlin.test.assertEquals

/** [CapsTracker] agrees with Android's own rule, which most text fields answer with. */
@RunWith(AndroidJUnit4::class)
class CapsTrackerAndroidTest {
    @Test
    fun agreesWithAndroidOnRandomText() {
        val random = Random(8)
        val alphabet = "abZ1 \t\n..!?,;\"'()[]-é’@"
        val modes = listOf(
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
            InputType.TYPE_TEXT_FLAG_CAP_WORDS,
            InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS,
        )
        repeat(20_000) {
            val text = String(CharArray(random.nextInt(0, 12)) { alphabet[random.nextInt(alphabet.length)] })
            val caps = CapsTracker().apply { atStart() }
            text.forEach { caps.applied(listOf(Edit.Commit(it.toString()))) }
            for (mode in modes) {
                val android = TextUtils.getCapsMode(text, text.length, mode) != 0
                assertEquals(android, caps.wanted(InputType.TYPE_CLASS_TEXT or mode), "mode $mode after <$text>")
            }
        }
    }
}
