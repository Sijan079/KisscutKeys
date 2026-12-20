package app.kisscut.keys.tags

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.kisscut.keys.shared.core.tags.TagPicking
import app.kisscut.keys.shared.db.Sticker
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The phone runs the shipped model on a CC0 Kenney character and must get the fingerprint the PC got for it
 * (samples/scripts/make_app_assets.py). Catches image loading that differs from training: premultiplied alpha,
 * a missing white background, channel order or scaling.
 */
@RunWith(AndroidJUnit4::class)
class LiteRtTaggerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext

    private fun fixtureFile(): File = File(app.cacheDir, "tagger-fixture.png").apply {
        instrumentation.context.assets.open("tagging/fixture.png").use { input ->
            outputStream().use { input.copyTo(it) }
        }
    }

    private fun pcFingerprint(): FloatArray {
        val bytes = instrumentation.context.assets.open("tagging/fixture_fingerprint.bin").use { it.readBytes() }
        val floats = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        return FloatArray(floats.remaining()).also { floats.get(it) }
    }

    private fun cosine(a: FloatArray, b: FloatArray): Float {
        var dot = 0f
        var na = 0f
        var nb = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        return dot / sqrt(na * nb)
    }

    private fun sticker(file: String) = Sticker(
        filePath = file, thumbPath = file, mimeType = "image/png", isAnimated = false, hasAlpha = true,
        hash = file, collectionId = null, addedAt = 0,
    )

    @Test
    fun phoneFingerprintMatchesThePc() {
        val tagger = LiteRtTagger(app, originalOf = { null })
        val image = assertNotNull(LiteRtTagger.loadForModel(fixtureFile()))

        val similarity = cosine(tagger.fingerprint(image), pcFingerprint())

        assertTrue(similarity >= 0.98f, "phone vs PC fingerprint cosine $similarity")
    }

    @Test
    fun tagsTheFixtureLikeThePc() = runTest {
        val file = fixtureFile()
        val tagger = LiteRtTagger(app, originalOf = { file })

        val tags = assertNotNull(tagger.tag(sticker("fixture"))).map { it.tag }

        assertTrue(tags.size in TagPicking.MIN_TAGS..TagPicking.MAX_TAGS, "got $tags")
        // The PC's top three are dancing, cheering, waving; near-ties may swap one.
        val top = tags.take(TagPicking.MIN_TAGS)
        assertTrue(top.count { it in setOf("dancing", "cheering", "waving") } >= 2, "got $tags")
    }

    @Test
    fun unreadableFileGivesNoTags() = runTest {
        val junk = File(app.cacheDir, "not-an-image.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val tagger = LiteRtTagger(app, originalOf = { junk })

        assertNull(tagger.tag(sticker("junk")))
    }
}
