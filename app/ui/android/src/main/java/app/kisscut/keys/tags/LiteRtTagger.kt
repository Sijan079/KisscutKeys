package app.kisscut.keys.tags

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import app.kisscut.keys.shared.core.tags.StickerTagger
import app.kisscut.keys.shared.core.tags.TagPicking
import app.kisscut.keys.shared.core.tags.TagScore
import app.kisscut.keys.shared.db.Sticker
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.tensorflow.lite.Interpreter
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * The on-device tagging model (M8): a small image model that copies SigLIP's image fingerprints, run with LiteRT.
 * Assets in `tagging/`: `tagger.tflite` (input 1 x 224 x 224 x 3 float RGB 0..255, output 1 x 768 fingerprint),
 * `tags.txt` (one tag word per line) and `tag_emb.bin` (one 768-float little-endian row per tag word).
 * A sticker's tags are the words whose fingerprints are closest to the image's, picked by [TagPicking].
 */
class LiteRtTagger(
    private val context: Context,
    private val originalOf: (Sticker) -> File?,
    /** One thread: the interpreter is not thread-safe. */
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
) : StickerTagger {
    override val version: Int = MODEL_VERSION

    private val words: List<String> by lazy {
        context.assets.open("$DIR/tags.txt").bufferedReader().readLines().filter { it.isNotBlank() }
    }
    private val tagEmb: FloatArray by lazy {
        val bytes = context.assets.open("$DIR/tag_emb.bin").use { it.readBytes() }
        val floats = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        FloatArray(floats.remaining()).also { floats.get(it) }
    }
    private val interpreter: Interpreter by lazy { Interpreter(mapModel(), Interpreter.Options().setNumThreads(2)) }

    override suspend fun tag(sticker: Sticker): List<TagScore>? = withContext(dispatcher) {
        val file = originalOf(sticker) ?: return@withContext null
        val image = loadForModel(file) ?: return@withContext null
        try {
            scores(fingerprint(image))
        } finally {
            image.recycle()
        }
    }

    /** The 768-number fingerprint of a SIZE x SIZE RGB image (unit length). */
    fun fingerprint(image: Bitmap): FloatArray {
        val pixels = IntArray(SIZE * SIZE)
        image.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        val input = ByteBuffer.allocateDirect(SIZE * SIZE * 3 * 4).order(ByteOrder.nativeOrder())
        for (p in pixels) {
            input.putFloat(((p shr 16) and 0xFF).toFloat())
            input.putFloat(((p shr 8) and 0xFF).toFloat())
            input.putFloat((p and 0xFF).toFloat())
        }
        input.rewind()
        val output = Array(1) { FloatArray(DIM) }
        interpreter.run(input, output)
        return output[0]
    }

    private fun scores(emb: FloatArray): List<TagScore> {
        var norm = 0f
        for (v in emb) norm += v * v
        norm = kotlin.math.sqrt(norm).coerceAtLeast(1e-6f)
        return words.indices.map { t ->
            var dot = 0f
            val base = t * DIM
            for (i in 0 until DIM) dot += emb[i] * tagEmb[base + i]
            TagScore(words[t], dot / norm)
        }.let(TagPicking::pick)
    }

    private fun mapModel(): MappedByteBuffer = context.assets.openFd("$DIR/tagger.tflite").use { fd ->
        FileInputStream(fd.fileDescriptor).channel.use {
            it.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
        }
    }

    companion object {
        /** Bump when the model, tag words or picking rule change: every sticker gets tagged again. */
        const val MODEL_VERSION = 2
        const val SIZE = 224
        const val DIM = 768
        private const val DIR = "tagging"

        /**
         * First frame, drawn over white, scaled to SIZE x SIZE (like training: alpha over white, then resize).
         * Big images are halved step by step first, so the final scale is gentle and close to the training resize.
         */
        fun loadForModel(file: File): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= SIZE * 2) sample *= 2
            var bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: return null
            while (bitmap.width >= SIZE * 2 && bitmap.height >= SIZE * 2) {
                val half = Bitmap.createScaledBitmap(bitmap, bitmap.width / 2, bitmap.height / 2, true)
                if (half !== bitmap) bitmap.recycle()
                bitmap = half
            }
            val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
            Canvas(out).apply {
                drawColor(Color.WHITE)
                drawBitmap(bitmap, null, Rect(0, 0, SIZE, SIZE), Paint(Paint.FILTER_BITMAP_FLAG))
            }
            bitmap.recycle()
            return out
        }
    }
}
