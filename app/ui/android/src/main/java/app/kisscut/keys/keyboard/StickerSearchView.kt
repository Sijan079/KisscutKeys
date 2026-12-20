package app.kisscut.keys.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.kisscut.keys.R
import app.kisscut.keys.shared.db.Sticker
import java.io.File

/**
 * The results row that sits on top of the letters while searching stickers (docs/KEYBOARD.md, Sticker search). The
 * keyboard grows by this row; the letters keep their size. The search line (back button and what was typed) goes in
 * the letters' top row; with no top row it sits in this view instead ([lineInside]). The view only shows what it is
 * given ([render]); the keyboard routes the keys into the search.
 */
@SuppressLint("ViewConstructor")
class StickerSearchView(
    context: Context,
    private val palette: KeyboardPalette,
    thumbnailOf: (Sticker) -> File?,
    onSticker: (Sticker) -> Unit,
    private val onClose: () -> Unit,
    /** The letters have no top row: the search line goes above the results, in this view. */
    private val lineInside: Boolean,
) : LinearLayout(context) {

    private val adapter = StickerAdapter(palette, thumbnailOf, onSticker, tileSizePx = context.dp(TILE_DP))
    private val results = RecyclerView(context).apply {
        tag = KeyboardTags.SEARCH_RESULTS
        layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
        adapter = this@StickerSearchView.adapter
        clipToPadding = false
        setPadding(dp(4), 0, dp(4), 0)
        addItemDecoration(Gap(dp(3)))
        itemAnimator = null
        overScrollMode = OVER_SCROLL_NEVER
    }
    private val empty = TextView(context).apply {
        tag = KeyboardTags.SEARCH_EMPTY
        text = context.getString(R.string.kb_search_empty)
        textSize = 15f
        setTextColor(palette.muted)
        applyBodyFont(700)
        gravity = Gravity.CENTER
        visibility = GONE
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val hint = TextView(context).apply {
        textSize = 13f
        setTextColor(palette.text)
        applyBodyFont(700)
        gravity = Gravity.CENTER
        background = rounded(palette.raised, dp(16f), dp(1), palette.line)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        visibility = GONE
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val hideHint = Runnable { hint.visibility = GONE }
    private val queryText = TextView(context).apply {
        textSize = 16f
        setTextColor(palette.text)
        setHintTextColor(palette.muted)
        hint = context.getString(R.string.kb_search_open)
        applyBodyFont(600)
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.START
        gravity = Gravity.CENTER_VERTICAL
    }

    /** Not an editable field (the letters below type into the search), so the caret is drawn: after the text. */
    private val caret = View(context).apply {
        background = rounded(palette.lime, dp(1f))
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Back button and the search field with what was typed; placed by the keyboard (see [lineInside]). */
    val line: View = searchLine()

    private var scrolledQuery: String? = null

    /** Collection names by id, for the results' content descriptions. */
    var collectionNames: Map<Long, String>
        get() = adapter.collectionNames
        set(value) {
            adapter.collectionNames = value
        }

    init {
        orientation = VERTICAL
        background = panelBackground(context, palette)
        setPadding(dp(4), dp(10), dp(4), 0)
        if (lineInside) addView(line, LayoutParams(MATCH, dp(TOOLBAR_DP)).apply { bottomMargin = dp(4) })
        val content = FrameLayout(context).apply {
            addView(results, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(empty, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(hint, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        }
        addView(content, LayoutParams(MATCH, dp(TILE_DP + 6)))
    }

    /** Draws [state]: what was typed, and the results (recents while nothing is typed). */
    fun render(state: KeyboardSearchState) {
        queryText.text = state.query
        // Before the placeholder while nothing is typed, after the text once something is.
        val field = caret.parent as LinearLayout
        val caretFirst = field.indexOfChild(caret) < field.indexOfChild(queryText)
        if (caretFirst != state.query.isEmpty()) {
            field.removeView(caret)
            field.addView(caret, field.indexOfChild(queryText) + if (state.query.isEmpty()) 0 else 1)
        }
        // The query is announced as part of the field: "Search stickers, cat".
        val spoken = listOf(context.getString(R.string.kb_search_open), state.query).filter { it.isNotEmpty() }
        line.findViewWithTag<View>(KeyboardTags.SEARCH_LINE)?.contentDescription = spoken.joinToString(", ")
        // Back to the best match once a new query's own results are in (not on the old ones shown meanwhile).
        val arrived = state.loaded && state.query != scrolledQuery
        if (arrived) scrolledQuery = state.query
        adapter.submitList(state.stickers) { if (arrived) results.scrollToPosition(0) }
        val none = state.loaded && state.stickers.isEmpty() && state.query.isNotBlank()
        empty.visibility = if (none) VISIBLE else GONE
        results.visibility = if (none) INVISIBLE else VISIBLE
    }

    /** A short message over the results ("Copied. Paste to send."). */
    fun showHint(text: String) {
        hint.text = text
        hint.visibility = VISIBLE
        removeCallbacks(hideHint)
        postDelayed(hideHint, HINT_MS)
    }

    fun clearHint() {
        removeCallbacks(hideHint)
        hint.visibility = GONE
    }

    /** The text of the hint on screen, or null (for tests). */
    val hintText: CharSequence? get() = hint.text.takeIf { hint.isVisible }

    override fun onDetachedFromWindow() {
        removeCallbacks(hideHint)
        super.onDetachedFromWindow()
    }

    private fun searchLine(): View = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val close = ImageButton(context).apply {
            tag = KeyboardTags.SEARCH_CLOSE
            setImageResource(R.drawable.ic_kb_back)
            imageTintList = ColorStateList.valueOf(palette.text)
            contentDescription = context.getString(R.string.kb_search_close)
            background = rounded(android.graphics.Color.TRANSPARENT, dp(24f))
            scaleType = ImageView.ScaleType.CENTER
            setOnClickListener { onClose() }
        }
        val field = LinearLayout(context).apply {
            tag = KeyboardTags.SEARCH_LINE
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = android.graphics.drawable.InsetDrawable(
                rounded(palette.raised, dp(20f), dp(1), palette.lime),
                0, dp(4), 0, dp(4),
            )
            setPadding(dp(14), 0, dp(14), 0)
            addView(
                ImageView(context).apply {
                    setImageResource(R.drawable.ic_kb_search)
                    imageTintList = ColorStateList.valueOf(palette.muted)
                    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) },
            )
            queryText.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(queryText, LayoutParams(WRAP, WRAP))
            addView(caret, LayoutParams(dp(2), dp(20)).apply { marginStart = dp(1) })
            // A long query is cut at its start, leaving room for the caret after it (icon 26 dp, caret 3 dp).
            addOnLayoutChangeListener { field, _, _, _, _, _, _, _, _ ->
                val room = field.width - field.paddingLeft - field.paddingRight - dp(29)
                if (room > 0 && queryText.maxWidth != room) field.post { queryText.maxWidth = room }
            }
        }
        addView(close, LayoutParams(dp(TOOLBAR_DP), dp(TOOLBAR_DP)))
        addView(field, LayoutParams(0, MATCH).apply { weight = 1f; marginEnd = dp(4) })
    }

    private fun dp(v: Int) = context.dp(v)
    private fun dp(v: Float) = context.dp(v)

    private class Gap(private val half: Int) : RecyclerView.ItemDecoration() {
        override fun getItemOffsets(
            outRect: android.graphics.Rect,
            view: View,
            parent: RecyclerView,
            state: RecyclerView.State,
        ) = outRect.set(half, half, half, half)
    }

    private companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

        /** Results tiles, as on the board (72 px at 390 px wide); about five show on a phone. */
        const val TILE_DP = 68
        const val HINT_MS = 2500L
    }
}
