package app.kisscut.keys.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Size
import android.view.View
import android.view.inputmethod.InlineSuggestion
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.ImageView
import android.widget.inline.InlinePresentationSpec
import androidx.annotation.RequiresApi
import androidx.core.graphics.createBitmap
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.common.ImageViewStyle
import androidx.autofill.inline.common.TextViewStyle
import androidx.autofill.inline.common.ViewStyle
import androidx.autofill.inline.v1.InlineSuggestionUi
import app.kisscut.keys.shared.core.autofill.PasswordChips
import java.io.ByteArrayOutputStream

/** One drawn password chip and the size it was drawn at, in pixels. */
internal class PasswordChipView(val view: View, val width: Int, val height: Int)

/** The chips to show: [scrolling] in the order given, [pinned] fixed at the row's end. Never both empty. */
internal class PasswordChipViews(val scrolling: List<PasswordChipView>, val pinned: List<PasswordChipView>) {
    /** The chips the row shows: all scrolling ones and the first pinned one (the row holds one pinned chip). */
    val count: Int get() = scrolling.size + minOf(pinned.size, 1)
}

/**
 * The password manager's chips (docs/KEYBOARD.md, Password suggestions), Android 11+ only: every `Inline*` class
 * stays in here, so the keyboard service has nothing to verify on Android 8 to 10. Asks with the keyboard's style,
 * keeps the answer in [PasswordChips] and has Android draw each chip; [onShown] gets the drawn chips, or null when
 * there are none. The keyboard never sees what a chip says: Android draws it in its own process and a tap goes
 * straight to the password manager. Nothing is logged. Main thread only.
 */
@RequiresApi(Build.VERSION_CODES.R)
internal class InlinePasswordChips(
    private val context: Context,
    private val onShown: (PasswordChipViews?) -> Unit,
) {
    private val chips = PasswordChips<InlineSuggestion>()
    private var ticket = 0L

    /** Bumped on every request, answer, hide and field end, so chips drawn for an older one are dropped. */
    private var generation = 0L

    /** The last chip backgrounds, kept while the theme and sizes stay the same. */
    private var backgrounds: Triple<Any, Icon, Icon>? = null

    /**
     * A request for a new field with the keyboard's [palette], or null when the password manager can't take the
     * style (Android then shows the manager's own popup).
     */
    fun request(uiExtras: Bundle, palette: KeyboardPalette): InlineSuggestionsRequest? {
        if (UiVersions.INLINE_UI_VERSION_1 !in UiVersions.getVersions(uiExtras)) return null
        ticket = chips.asked()
        generation++
        onShown(null)
        val metrics = context.resources.displayMetrics
        val sizes = passwordChipSizes(metrics.density, metrics.widthPixels)
        val styles = UiVersions.newStylesBuilder().addStyle(style(palette, sizes)).build()
        // One spec for all: Android uses the last spec for every chip past the list.
        val spec = InlinePresentationSpec.Builder(
            Size(sizes.minWidth, sizes.height),
            Size(sizes.maxWidth, sizes.height),
        ).setStyle(styles).build()
        return InlineSuggestionsRequest.Builder(listOf(spec))
            .setMaxSuggestionCount(InlineSuggestionsRequest.SUGGESTION_COUNT_UNLIMITED)
            .build()
    }

    /**
     * Stores the answer (a late one for an older field is ignored) and has Android draw each chip. Drawing happens in
     * Android's own process; the callbacks arrive on the main thread, and the chips show once all have come back.
     */
    fun answered(response: InlineSuggestionsResponse) {
        if (!chips.answered(ticket, response.inlineSuggestions) { it.info.isPinned }) return
        val gen = ++generation
        val all = chips.scrolling + chips.pinned
        if (all.isEmpty()) {
            onShown(null)
            return
        }
        val metrics = context.resources.displayMetrics
        val sizes = passwordChipSizes(metrics.density, metrics.widthPixels)
        val drawn = arrayOfNulls<PasswordChipView>(all.size)
        var left = all.size
        fun done() {
            if (--left > 0 || gen != generation) return
            val scrolling = drawn.take(chips.scrolling.size).filterNotNull()
            val pinned = drawn.drop(chips.scrolling.size).filterNotNull()
            onShown(if (scrolling.isEmpty() && pinned.isEmpty()) null else PasswordChipViews(scrolling, pinned))
        }
        all.forEachIndexed { i, suggestion ->
            val spec = suggestion.info.inlinePresentationSpec
            val wanted = if (i < chips.scrolling.size) sizes.chipWidth else sizes.pinnedWidth
            val width = wanted.coerceIn(spec.minSize.width, spec.maxSize.width)
            val height = sizes.height.coerceIn(spec.minSize.height, spec.maxSize.height)
            try {
                suggestion.inflate(context, Size(width, height), context.mainExecutor) { view ->
                    if (gen != generation) return@inflate
                    if (view != null) drawn[i] = PasswordChipView(view, width, height)
                    done()
                }
            } catch (_: IllegalArgumentException) {
                // A size outside what the manager allows: that chip is left out.
                done()
            }
        }
    }

    /** Switched off, or the keyboard is going away: the chips go, and an answer still on its way is ignored. */
    fun stop() {
        chips.stop()
        generation++
        onShown(null)
    }

    /**
     * The keyboard hid or the field ended: the chips go and any still being drawn are dropped, but the ticket stays.
     * Android sends the answer again when the keyboard comes back to the same field, and can end a field right after
     * asking for its chips. It sends no answer for a field that is no longer open.
     */
    fun hidden() {
        generation++
        onShown(null)
    }

    /**
     * The approved look (design: "Passwords" page): a pill on the key color with a 1 px line border, the manager's
     * icon tinted muted (a manager can keep a colored icon untinted with `Icon.setTintBlendMode(BlendMode.DST)`), the
     * username muted. The title (the login or site name) is made invisible: it crowded the username out of the chip.
     * Android draws it in another process, so the font is the
     * system sans-serif (our body font isn't there) and the pill is a picture at the chip size: the style has no corner
     * radius or border. Account chips and icon-only pinned chips are drawn at exactly their picture's size; a pinned
     * chip with text, or an unpinned icon-only one, would show its picture stretched.
     * RestrictedApi: `setBackground` and `setPadding` are public on these builders but inherited from a base class
     * marked library-only, which lint reports by mistake.
     */
    @SuppressLint("RestrictedApi")
    private fun style(palette: KeyboardPalette, sizes: PasswordChipSizes): InlineSuggestionUi.Style {
        val (chip, pinned) = backgrounds(palette, sizes)
        val muted = ColorStateList.valueOf(palette.muted)
        return InlineSuggestionUi.newStyleBuilder()
            .setChipStyle(
                ViewStyle.Builder().setBackground(chip).setPadding(dp(12), 0, dp(12), 0).build(),
            )
            .setStartIconStyle(
                ImageViewStyle.Builder()
                    .setMaxWidth(dp(ICON_DP))
                    .setMaxHeight(dp(ICON_DP))
                    .setScaleType(ImageView.ScaleType.FIT_CENTER)
                    .setTintList(muted)
                    .setPadding(0, 0, dp(8), 0)
                    .build(),
            )
            .setTitleStyle(
                TextViewStyle.Builder()
                    .setTextColor(Color.TRANSPARENT)
                    .setTextSize(HIDDEN_TITLE_SP)
                    .build(),
            )
            .setSubtitleStyle(
                TextViewStyle.Builder()
                    .setTextColor(palette.muted)
                    .setTextSize(SUBTITLE_SP)
                    .setTypeface(SANS, Typeface.NORMAL)
                    .setPadding(0, 0, 0, 0)
                    .build(),
            )
            .setSingleIconChipStyle(ViewStyle.Builder().setBackground(pinned).setPadding(0, 0, 0, 0).build())
            .setSingleIconChipIconStyle(
                ImageViewStyle.Builder()
                    .setMaxWidth(dp(ICON_DP))
                    .setMaxHeight(dp(ICON_DP))
                    .setScaleType(ImageView.ScaleType.FIT_CENTER)
                    .setTintList(muted)
                    .build(),
            )
            .build()
    }

    /** The account chip's and the pinned chip's pills, drawn once per theme and size. */
    private fun backgrounds(palette: KeyboardPalette, sizes: PasswordChipSizes): Pair<Icon, Icon> {
        val key = Triple(palette.raised, palette.line, sizes)
        backgrounds?.takeIf { it.first == key }?.let { return it.second to it.third }
        val chip = pill(palette, sizes.chipWidth, sizes.height, sizes.pillHeight)
        val pinned = pill(palette, sizes.pinnedWidth, sizes.height, sizes.pillHeight)
        backgrounds = Triple(key, chip, pinned)
        return chip to pinned
    }

    /**
     * A [width] x [height] picture with a [pillHeight] pill centred and clear bands above and below, as a PNG: a few
     * KB across processes, where raw pixels are ~200 KB.
     */
    private fun pill(palette: KeyboardPalette, width: Int, height: Int, pillHeight: Int): Icon {
        val bitmap = createBitmap(width, height)
        val top = (height - pillHeight) / 2
        rounded(palette.raised, pillHeight / 2f, stroke = 1, strokeColor = palette.line).apply {
            setBounds(0, top, width, top + pillHeight)
            draw(Canvas(bitmap))
        }
        val png = ByteArrayOutputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            it.toByteArray()
        }
        bitmap.recycle()
        return Icon.createWithData(png, 0, png.size)
    }

    private fun dp(v: Int) = context.dp(v)

    private companion object {
        const val ICON_DP = 18
        const val HIDDEN_TITLE_SP = 0.1f
        const val SUBTITLE_SP = 13f
        const val SANS = "sans-serif"
    }
}
