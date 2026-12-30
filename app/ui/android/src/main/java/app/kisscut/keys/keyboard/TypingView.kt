package app.kisscut.keys.keyboard

import android.annotation.SuppressLint
import app.kisscut.keys.shared.core.words.KeyLayout
import android.graphics.Paint
import android.graphics.Canvas
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.kisscut.keys.R
import app.kisscut.keys.shared.core.autofill.TopRowContent
import app.kisscut.keys.shared.core.autofill.topRowContent
import app.kisscut.keys.shared.core.clipboard.Clip
import app.kisscut.keys.shared.core.clipboard.clipAgeMinutes
import app.kisscut.keys.shared.core.clipboard.clipPreview

/**
 * The typing keyboard (docs/KEYBOARD.md, Typing layout): letters, `?123` and `=\<` pages, Shift with caps lock,
 * Backspace that repeats while held, an Enter key that shows the field's action and a sticker key.
 * Holding Space opens the keyboard list. With [topRow] on, a row above the keys shows the password manager's chips
 * while there are any ([showPasswordChips]), suggestions while a word is being typed and, between words, the toolbar
 * (Stickers and emoji, the clipboard chip, Clipboard if [clipboardButton], Settings) if [toolbar] is on, else the
 * clipboard chip or nothing; the row never changes height. With the toolbar, the sticker key leaves the bottom row.
 * The Clipboard button swaps the keys for the clipboard panel (copies, ABC, Backspace) under the same toolbar. It only
 * reports key presses through [actions]; it never sees the field's text, only the copies the keyboard hands it
 * ([showClip], [openClipboard]), and never what a password chip says (Android draws those).
 */
@SuppressLint("ViewConstructor")
class TypingView(
    context: Context,
    private val palette: KeyboardPalette,
    private val actions: Actions,
    private val feedback: KeyFeedback,
    private val numberRow: Boolean = false,
    private val toolbar: Boolean = false,
    private val topRow: Boolean = toolbar,
    /** Clipboard history is on: the toolbar has a Clipboard button. */
    private val clipboardButton: Boolean = false,
) : LinearLayout(context) {

    interface Actions {
        fun onText(text: String)
        fun onBackspace()

        /** Moves the cursor [chars] characters; negative is left. */
        fun onMoveCursor(chars: Int)
        fun onEnter()
        fun onStickers()

        /** Opens the system keyboard list (hold Space). */
        fun onSwitchKeyboard()

        /** Toolbar: the app's Settings screen. */
        fun onSettings()

        /** A tapped suggestion; [keep] when it is the word as typed, chosen over a correction. */
        fun onSuggestion(word: String, keep: Boolean)

        /** Swipe typing is on and allowed in this field (asked when a finger goes down on a letter). */
        fun canSwipe(): Boolean

        /** A finished swipe: [path] is x0, y0, x1, y1, ... in this view's coordinates, over [layout]. */
        fun onSwipe(path: FloatArray, layout: KeyLayout)

        /** The swipe trail's width at its head, in dp (Settings, Trail thickness); asked when a swipe starts. */
        fun trailWidthDp(): Float

        /** Toolbar: the Clipboard button; the keyboard answers with [openClipboard]. */
        fun onClipboard()

        /** The chip or a panel row was tapped: paste [clip]; false if it has gone since (nothing pasted). */
        fun onPasteClip(clip: Clip): Boolean
    }

    val shift = ShiftLogic()
    var page: TypingPage = TypingPage.LETTERS
        private set
    private var enter: EnterAction = EnterAction.NewLine
    private var enterActionId = EditorInfo.IME_ACTION_UNSPECIFIED
    private var stickersAllowed = true
    private val letterLabels = mutableListOf<Pair<TextView, String>>()
    private var shiftIcon: ImageView? = null
    private val popups = KeyPopups(context, palette, this)
    private val swipe = SwipeTracker()

    /** The text key (or Space) under a finger that has not typed yet, and what lifting that finger does. */
    private var heldKey: HeldKey? = null

    private class HeldKey(val view: View, val release: () -> Unit)

    private val trail = SwipeTrail()
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = palette.lime
        alpha = 200
        strokeWidth = context.dp(12f).toFloat()
    }
    private var toolbarIcons: View? = null
    private var strip: LinearLayout? = null
    private var slots: List<StripSlot?> = emptyList()
    private var clip: Clip? = null
    private var toolbarChip: FrameLayout? = null

    /** The password manager's chips, or null; the row holding them is rebuilt with the keys, the chips moved over. */
    private var passwords: PasswordChipViews? = null
    private var passwordRow: View? = null
    private var passwordChipsLayout: LinearLayout? = null
    private var passwordPinned: FrameLayout? = null

    /** The clipboard panel shows in place of the keys; [clipboardClips] newest first, aged from [clipboardNow]. */
    var clipboardOpen = false
        private set
    private var clipboardClips: List<Clip> = emptyList()
    private var clipboardNow = 0L

    /** Sticker search is open ([showSearch]): the top row shows [searchLine], if given, over everything else. */
    var searching = false
        private set
    private var searchLine: View? = null
    private var searchHolder: FrameLayout? = null

    init {
        orientation = VERTICAL
        background = panelBackground(context, palette)
        setPadding(dp(4), dp(10), dp(4), dp(8))
        ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            v.setPadding(dp(4), dp(10), dp(4), dp(8) + nav)
            insets
        }
        build()
    }

    fun showPage(to: TypingPage) {
        if (to == page) return
        page = to
        build()
    }

    /** Sets the Enter key for the current field. */
    fun setEnter(action: EnterAction) {
        if (action == enter) return
        enter = action
        enterActionId = (action as? EnterAction.Action)?.id ?: EditorInfo.IME_ACTION_UNSPECIFIED
        build()
    }

    /** Off in password fields: the sticker key is dimmed and does nothing. */
    fun setStickersAllowed(allowed: Boolean) {
        if (stickersAllowed == allowed) return
        stickersAllowed = allowed
        build()
    }

    /** Call after Shift or auto-capitals change, to redraw letters and the Shift icon. */
    fun refreshShift() {
        for ((view, letter) in letterLabels) view.text = shift.apply(letter)
        shiftIcon?.let { icon ->
            icon.setImageResource(
                when (shift.state) {
                    ShiftState.OFF -> R.drawable.ic_kb_shift
                    ShiftState.ONCE -> R.drawable.ic_kb_shift_on
                    ShiftState.LOCKED -> R.drawable.ic_kb_shift_lock
                },
            )
            (icon.parent as View).contentDescription = context.getString(
                when (shift.state) {
                    ShiftState.OFF -> R.string.kb_key_shift
                    ShiftState.ONCE -> R.string.kb_key_shift_on
                    ShiftState.LOCKED -> R.string.kb_key_caps_lock
                },
            )
        }
    }

    /** Closes the key preview and alternates; call when the keyboard hides. */
    fun dismissPopups() = popups.dismissAll()

    override fun onDetachedFromWindow() {
        popups.dismissAll()
        super.onDetachedFromWindow()
    }

    /** The newest copy for the chip, or null for none (the field has text, or nothing is copied). */
    fun showClip(newClip: Clip?) {
        if (newClip == clip) return
        clip = newClip
        renderTopRow()
    }

    /** The password manager's drawn chips, or null when there are none (docs/KEYBOARD.md, Password suggestions). */
    internal fun showPasswordChips(chips: PasswordChipViews?) {
        if (chips === passwords) return
        passwords = chips
        fillPasswordRow()
        renderTopRow()
    }

    /** Shows the clipboard panel with [clips] (normal copies, newest first), their ages counted from [now]. */
    fun openClipboard(clips: List<Clip>, now: Long) {
        clipboardClips = clips
        clipboardNow = now
        clipboardOpen = true
        build()
    }

    /**
     * Opens or closes sticker search (docs/KEYBOARD.md, Sticker search). While open, the top row shows [line] (the
     * search line; null when the results row holds it) in place of words, chips and the toolbar, and the letters lose
     * their rounded top, since the results row sits above them.
     */
    fun showSearch(on: Boolean, line: View?) {
        searching = on
        searchLine = if (on) line else null
        // A background brings its drawable's own padding with it: put the keys' padding back.
        val (left, top, right, bottom) = listOf(paddingLeft, paddingTop, paddingRight, paddingBottom)
        background = if (on) {
            android.graphics.drawable.ColorDrawable(palette.panel)
        } else {
            panelBackground(context, palette)
        }
        setPadding(left, top, right, bottom)
        if (on) closeClipboard()
        renderTopRow()
    }

    /** Back to the keys (ABC, a new field, the sticker panel). */
    fun closeClipboard() {
        if (!clipboardOpen) return
        clipboardOpen = false
        clipboardClips = emptyList()
        build()
    }

    private fun build() {
        popups.dismissAll()
        removeAllViews()
        heldKey = null
        letterLabels.clear()
        shiftIcon = null
        toolbarChip = null
        passwordRow = null
        passwordChipsLayout = null
        passwordPinned = null
        if (topRow) addView(topRowView(), LayoutParams(MATCH, dp(TOOLBAR_DP)))
        if (clipboardOpen) {
            addView(clipboardList(), LayoutParams(MATCH, 0).apply { weight = 1f })
            addView(clipboardBottomRow(), LayoutParams(MATCH, dp(48)).apply { topMargin = dp(2) })
            showSuggestions(slots)
            return
        }
        for (row in typingRows(page, numberRow, toolbar)) {
            val line = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER
            }
            // The middle letter row is narrower: half a key of space on each side, as on most keyboards.
            val inset = page == TypingPage.LETTERS && row.size == 9
            if (inset) line.addView(View(context), LayoutParams(0, MATCH).apply { weight = 0.5f })
            for (key in row) line.addView(keyView(key), LayoutParams(0, MATCH).apply { weight = key.weight })
            if (inset) line.addView(View(context), LayoutParams(0, MATCH).apply { weight = 0.5f })
            addView(line, LayoutParams(MATCH, 0).apply { weight = 1f })
        }
        refreshShift()
        showSuggestions(slots)
    }

    /**
     * Swipe typing: watches every touch on its way to the keys. A finger that goes down on a letter and travels
     * most of a key away (and has left that key) becomes a swipe: the key gets CANCEL (it types nothing), the trail
     * is drawn and the path goes to [Actions.onSwipe]. Never with a second finger, on other pages, with the
     * accents open, with TalkBack exploring by touch, or where [Actions.canSwipe] says no.
     */
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipe.reset()
                val start = letterAt(e.x, e.y)
                if (start != null && page == TypingPage.LETTERS && !popups.alternatesShown && !touchExploring() &&
                    actions.canSwipe()
                ) {
                    swipe.arm(e.x, e.y, start, keyLayout())
                }
            }
            MotionEvent.ACTION_MOVE -> if (swipe.armed && !swipe.active && swipe.leftStartKey(e.x, e.y)) {
                if (popups.alternatesShown) {
                    swipe.reset()
                } else {
                    swipe.start(e.x, e.y)
                    popups.dismissAll()
                    trail.clear()
                    trailPaint.strokeWidth = context.dp(actions.trailWidthDp()).toFloat()
                    trail.add(swipe.startX, swipe.startY, e.downTime)
                    trail.add(e.x, e.y, e.eventTime)
                    invalidate()
                    return true
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                swipe.reset()
                // Fast typing: the next finger lands before this one lifts. Type its key now, before the new key
                // hears of its press, so letters come out in the order they were pressed.
                releaseHeldKey()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (!swipe.active) swipe.reset()
        }
        return swipe.active
    }

    /** Types the held key (only if it is [view], when given); lifting its finger later does nothing more. */
    private fun releaseHeldKey(view: View? = heldKey?.view) {
        val key = heldKey?.takeIf { it.view === view } ?: return
        heldKey = null
        key.release()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!swipe.active) return super.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                for (h in 0 until e.historySize) {
                    add(e.getHistoricalX(h), e.getHistoricalY(h), e.getHistoricalEventTime(h))
                }
                add(e.x, e.y, e.eventTime)
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                add(e.x, e.y, e.eventTime)
                val layout = swipe.layout
                val path = swipe.path()
                swipe.reset()
                // The trail fades out on its own (see dispatchDraw).
                invalidate()
                if (layout != null) actions.onSwipe(path, layout)
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                swipe.reset()
                trail.clear()
                invalidate()
            }
        }
        return true
    }

    private fun add(x: Float, y: Float, time: Long) {
        swipe.add(x, y)
        trail.add(x, y, time)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        // Only the last moments of the swipe show, fading toward the tail; keep redrawing until all of it is gone.
        if (trail.draw(canvas, trailPaint, android.os.SystemClock.uptimeMillis())) postInvalidateOnAnimation()
    }

    private fun touchExploring(): Boolean = context
        .getSystemService(android.view.accessibility.AccessibilityManager::class.java)
        ?.isTouchExplorationEnabled == true

    /** The letter key under (x, y), from the live key views. */
    private fun letterAt(x: Float, y: Float): Char? {
        val r = android.graphics.Rect()
        for ((label, letter) in letterLabels) {
            val cell = label.parent as View
            cell.getDrawingRect(r)
            offsetDescendantRectToMyCoords(cell, r)
            if (r.contains(x.toInt(), y.toInt())) return letter[0]
        }
        return null
    }

    /** Where every letter key is right now (number row, height and top row all move them). */
    private fun keyLayout(): KeyLayout {
        val r = android.graphics.Rect()
        val letters = CharArray(letterLabels.size)
        val xs = FloatArray(letterLabels.size)
        val ys = FloatArray(letterLabels.size)
        var width = 0f
        letterLabels.forEachIndexed { i, (label, letter) ->
            val cell = label.parent as View
            cell.getDrawingRect(r)
            offsetDescendantRectToMyCoords(cell, r)
            letters[i] = letter[0]
            xs[i] = r.exactCenterX()
            ys[i] = r.exactCenterY()
            width += r.width()
        }
        return KeyLayout(letters, xs, ys, keyWidth = if (letters.isEmpty()) 1f else width / letters.size)
    }

    /** The row above the keys: the toolbar icons (if on) under the suggestion strip, which covers them while shown. */
    private fun topRowView() = FrameLayout(context).apply {
        toolbarIcons = if (toolbar) toolbarRow().also { addView(it, FrameLayout.LayoutParams(MATCH, MATCH)) } else null
        strip = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            tag = KeyboardTags.STRIP
            visibility = GONE
        }.also { addView(it, FrameLayout.LayoutParams(MATCH, MATCH)) }
        passwordRow = passwordRowView().also { addView(it, FrameLayout.LayoutParams(MATCH, MATCH)) }
        fillPasswordRow()
        searchHolder = FrameLayout(context).apply { visibility = GONE }
            .also { addView(it, FrameLayout.LayoutParams(MATCH, MATCH)) }
    }

    /**
     * The password chips' row: a sideways-scrolling part (TalkBack scrolls it with its scroll actions; each chip
     * carries the password manager's own description) and, beside it, a holder for the pinned chip, so the two never
     * overlap. Hidden until chips show.
     */
    private fun passwordRowView() = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        tag = KeyboardTags.PASSWORD_ROW
        visibility = GONE
        val chips = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, dp(PASSWORD_ROW_MARGIN_DP), 0)
        }
        passwordChipsLayout = chips
        addView(
            android.widget.HorizontalScrollView(context).apply {
                contentDescription = context.getString(R.string.kb_password_chips)
                isHorizontalScrollBarEnabled = false
                overScrollMode = OVER_SCROLL_NEVER
                addView(chips, FrameLayout.LayoutParams(WRAP, MATCH))
            },
            LayoutParams(0, MATCH).apply { weight = 1f },
        )
        passwordPinned = FrameLayout(context).apply {
            tag = KeyboardTags.PASSWORD_PINNED
            visibility = GONE
        }.also { addView(it, LayoutParams(WRAP, MATCH).apply { marginEnd = dp(PASSWORD_ROW_MARGIN_DP) }) }
    }

    /** Moves the current chips into the current row (the views outlive a rebuild, so they leave the old one first). */
    private fun fillPasswordRow() {
        val row = passwordChipsLayout ?: return
        val pinned = passwordPinned ?: return
        row.removeAllViews()
        pinned.removeAllViews()
        val chips = passwords
        chips?.scrolling?.forEachIndexed { i, chip ->
            chip.view.tag = KeyboardTags.passwordChip(i)
            row.addView(
                detached(chip.view),
                LayoutParams(chip.width, chip.height).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    marginStart = dp(PASSWORD_ROW_MARGIN_DP)
                },
            )
        }
        chips?.pinned?.firstOrNull()?.let { chip ->
            pinned.addView(
                detached(chip.view),
                FrameLayout.LayoutParams(chip.width, chip.height, Gravity.CENTER_VERTICAL).apply {
                    marginStart = dp(PASSWORD_ROW_MARGIN_DP)
                },
            )
        }
        pinned.visibility = if (chips?.pinned.isNullOrEmpty()) GONE else VISIBLE
        (row.parent as? View)?.scrollTo(0, 0)
    }

    private fun detached(view: View): View {
        (view.parent as? ViewGroup)?.removeView(view)
        return view
    }

    /** Shows [newSlots] (from [stripSlots]); an empty list shows the toolbar, the clipboard chip or a blank row. */
    fun showSuggestions(newSlots: List<StripSlot?>) {
        slots = newSlots
        renderTopRow()
    }

    /**
     * Draws what [topRowContent] picks: the password chips, words, the clipboard chip, or the toolbar or a blank row.
     * The password chips are only shown or hidden here (they are placed by [fillPasswordRow]).
     */
    private fun renderTopRow() {
        val strip = strip ?: return
        strip.removeAllViews()
        val holder = searchHolder
        val line = searchLine
        if (holder != null && line != null && searching) {
            if (line.parent !== holder) holder.addView(detached(line), FrameLayout.LayoutParams(MATCH, MATCH))
            holder.visibility = VISIBLE
            strip.visibility = GONE
            toolbarIcons?.visibility = INVISIBLE
            passwordRow?.visibility = GONE
            return
        }
        holder?.removeAllViews()
        holder?.visibility = GONE
        val shown = clip
        val content = topRowContent(
            passwords = passwords != null,
            words = slots.isNotEmpty(),
            clip = shown != null,
            toolbar = toolbar,
            clipboardOpen = clipboardOpen,
        )
        toolbarChip?.let { holder ->
            holder.removeAllViews()
            if (content == TopRowContent.CLIP_IN_TOOLBAR && shown != null) {
                holder.addView(chipView(shown), FrameLayout.LayoutParams(MATCH, MATCH))
            }
        }
        passwordRow?.visibility = if (content == TopRowContent.PASSWORDS) VISIBLE else GONE
        if (content == TopRowContent.PASSWORDS) {
            strip.visibility = GONE
            toolbarIcons?.visibility = INVISIBLE
            return
        }
        if (content == TopRowContent.CLIP_IN_STRIP && shown != null) {
            strip.visibility = VISIBLE
            strip.addView(
                chipView(shown),
                LayoutParams(0, MATCH).apply {
                    weight = 1f
                    setMargins(dp(8), 0, dp(8), 0)
                },
            )
            return
        }
        if (content != TopRowContent.WORDS) {
            strip.visibility = GONE
            toolbarIcons?.visibility = VISIBLE
            return
        }
        toolbarIcons?.visibility = INVISIBLE
        strip.visibility = VISIBLE
        slots.forEachIndexed { i, slot ->
            if (i > 0) {
                strip.addView(
                    View(context).apply { setBackgroundColor(palette.line) },
                    LayoutParams(dp(1), dp(20)),
                )
            }
            strip.addView(slotView(i, slot), LayoutParams(0, MATCH).apply { weight = 1f })
        }
    }

    private fun slotView(index: Int, slot: StripSlot?) = FrameLayout(context).apply {
        tag = KeyboardTags.suggestion(index)
        if (slot == null) return@apply
        addView(
            TextView(context).apply {
                text = slot.label
                textSize = 16f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                setTextColor(if (slot.kind == SlotKind.KEEP) palette.muted else palette.text)
                applyBodyFont(if (slot.kind == SlotKind.BEST || slot.kind == SlotKind.FIX) 800 else 600)
                if (slot.kind == SlotKind.KEEP) setTypeface(typeface, android.graphics.Typeface.ITALIC)
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER).apply { setMargins(dp(6), 0, dp(6), 0) },
        )
        if (slot.kind == SlotKind.FIX) {
            addView(
                View(context).apply { background = rounded(palette.lime, dp(2f)) },
                FrameLayout.LayoutParams(dp(28), dp(3), Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM)
                    .apply { bottomMargin = dp(6) },
            )
        }
        contentDescription = if (slot.kind == SlotKind.KEEP) {
            context.getString(R.string.kb_suggestion_keep, slot.word)
        } else {
            slot.word
        }
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), keyShape(palette.raised))
            addState(intArrayOf(), null)
        }
        isClickable = true
        isFocusable = true
        setOnClickListener {
            tap(it)
            actions.onSuggestion(slot.word, keep = slot.kind == SlotKind.KEEP)
        }
    }

    private fun keyView(key: Key): View = when (key) {
        is Key.Text -> {
            val letter = key.text.length == 1 && key.text[0].isLetter()
            textKey(key.text, special = false, tag = KeyboardTags.key(key.text)).also { cell ->
                if (letter) letterLabels += (cell.getChildAt(0) as TextView) to key.text
                val main = { if (letter) shift.apply(key.text) else key.text }
                // TalkBack and tests tap through the click; a finger goes through pressWithPopups.
                cell.setOnClickListener {
                    tap(it)
                    actions.onText(main())
                }
                pressWithPopups(cell, key.text, main)
            }
        }
        Key.Space -> textKey(context.getString(R.string.kb_key_space), special = false, tag = KeyboardTags.SPACE)
            .apply {
                (getChildAt(0) as TextView).textSize = 15f
                contentDescription = context.getString(R.string.kb_key_space)
                setOnClickListener {
                    tap(it)
                    actions.onText(" ")
                }
                ViewCompat.addAccessibilityAction(this, context.getString(R.string.kb_switch_keyboard)) { _, _ ->
                    actions.onSwitchKeyboard()
                    true
                }
                slideCursor(this)
            }
        is Key.Page -> {
            val label = when (key.to) {
                TypingPage.LETTERS -> R.string.kb_page_letters
                TypingPage.SYMBOLS -> R.string.kb_page_symbols
                TypingPage.MORE_SYMBOLS -> R.string.kb_page_more_symbols
            }
            textKey(context.getString(label), special = true, tag = KeyboardTags.page(key.to.name)).apply {
                (getChildAt(0) as TextView).textSize = 15f
                setOnClickListener {
                    tap(it)
                    showPage(key.to)
                }
            }
        }
        Key.Shift -> iconKey(R.drawable.ic_kb_shift, R.string.kb_key_shift, special = true, tag = KeyboardTags.SHIFT)
            .apply {
                shiftIcon = getChildAt(0) as ImageView
                if (page != TypingPage.LETTERS) visibility = INVISIBLE
                setOnClickListener {
                    tap(it)
                    shift.tap(System.currentTimeMillis())
                    refreshShift()
                }
            }
        Key.Backspace ->
            iconKey(R.drawable.ic_kb_backspace, R.string.kb_backspace, special = true, KeyboardTags.KEY_BACKSPACE)
            .apply { repeatWhileHeld(this) }
        Key.Enter -> {
            val (icon, label) = when (enterActionId) {
                EditorInfo.IME_ACTION_SEND -> R.drawable.ic_kb_send to R.string.kb_key_send
                EditorInfo.IME_ACTION_SEARCH -> R.drawable.ic_kb_search to R.string.kb_key_search
                EditorInfo.IME_ACTION_DONE -> R.drawable.ic_kb_done to R.string.kb_key_done
                EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_NEXT -> R.drawable.ic_kb_next to R.string.kb_key_go
                else -> R.drawable.ic_kb_enter to R.string.kb_key_enter
            }
            iconKey(icon, label, special = true, tag = KeyboardTags.ENTER, fill = palette.lime, ink = palette.onLime)
                .apply {
                    setOnClickListener {
                        tap(it)
                        actions.onEnter()
                    }
                }
        }
        Key.Stickers ->
            iconKey(R.drawable.ic_kb_sticker, R.string.kb_key_stickers, special = true, KeyboardTags.STICKERS)
            .apply {
                isEnabled = stickersAllowed
                alpha = if (stickersAllowed) 1f else 0.4f
                setOnClickListener {
                    tap(it)
                    actions.onStickers()
                }
            }
    }

    /**
     * Stickers and emoji on the left, then the clipboard chip (or the "Clipboard" title while the panel shows), then
     * Clipboard (lit while the panel shows) and Settings on the right; flat icons, no key fill.
     */
    private fun toolbarRow() = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        tag = KeyboardTags.TOOLBAR
        fun button(
            icon: Int,
            label: Int,
            testTag: String,
            enabled: Boolean = true,
            lit: Boolean = false,
            onTap: () -> Unit,
        ) =
            FrameLayout(context).apply {
                tag = testTag
                contentDescription = context.getString(label)
                background = if (lit) {
                    keyShape(palette.lime)
                } else {
                    StateListDrawable().apply {
                        addState(intArrayOf(android.R.attr.state_pressed), keyShape(palette.raised))
                        addState(intArrayOf(), null)
                    }
                }
                isSelected = lit
                isEnabled = enabled
                alpha = if (enabled) 1f else 0.4f
                isClickable = true
                isFocusable = true
                addView(
                    ImageView(context).apply {
                        setImageResource(icon)
                        imageTintList = ColorStateList.valueOf(if (lit) palette.onLime else palette.text)
                        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                    },
                    FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER),
                )
                setOnClickListener {
                    tap(it)
                    onTap()
                }
            }
        val stickers = button(
            R.drawable.ic_kb_sticker,
            R.string.kb_key_stickers,
            KeyboardTags.TOOLBAR_STICKERS,
            stickersAllowed,
        ) { actions.onStickers() }
        val settings = button(R.drawable.ic_kb_settings, R.string.kb_keyboard_settings, KeyboardTags.TOOLBAR_SETTINGS) {
            actions.onSettings()
        }
        addView(stickers, LayoutParams(dp(TOOLBAR_DP), MATCH))
        val middle = LayoutParams(0, MATCH).apply {
            weight = 1f
            setMargins(dp(4), 0, dp(4), 0)
        }
        if (clipboardOpen) {
            addView(
                TextView(context).apply {
                    text = context.getString(R.string.kb_clipboard)
                    textSize = 16f
                    setTextColor(palette.text)
                    applyBodyFont(800)
                    gravity = Gravity.CENTER_VERTICAL
                    maxLines = 1
                    ViewCompat.setAccessibilityHeading(this, true)
                },
                middle,
            )
        } else {
            toolbarChip = FrameLayout(context).also { addView(it, middle) }
        }
        if (clipboardButton) {
            val clipboard = button(
                R.drawable.ic_kb_clipboard,
                R.string.kb_clipboard,
                KeyboardTags.TOOLBAR_CLIPBOARD,
                lit = clipboardOpen,
            ) { if (clipboardOpen) closeClipboard() else actions.onClipboard() }
            addView(clipboard, LayoutParams(dp(TOOLBAR_DP), MATCH))
        }
        addView(settings, LayoutParams(dp(TOOLBAR_DP), MATCH))
    }

    /**
     * The newest copy as a 34 dp pill in the 48 dp row: its text on one line cut off with an ellipsis, or eight dots
     * and a lime lock for a sensitive copy. A tap pastes it.
     */
    private fun chipView(c: Clip) = FrameLayout(context).apply {
        tag = KeyboardTags.CLIP_CHIP
        val preview = clipPreview(c.text)
        contentDescription = if (c.isSensitive) {
            context.getString(R.string.kb_clip_paste_sensitive)
        } else {
            context.getString(R.string.kb_clip_paste, preview)
        }
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), chipShape(palette.line))
            addState(intArrayOf(), chipShape(palette.raised))
        }
        isClickable = true
        isFocusable = true
        val content = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            if (c.isSensitive) {
                addView(
                    ImageView(context).apply {
                        setImageResource(R.drawable.ic_kb_lock)
                        imageTintList = ColorStateList.valueOf(palette.lime)
                        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                    },
                    LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(6) },
                )
            }
            addView(
                TextView(context).apply {
                    text = if (c.isSensitive) SENSITIVE_DOTS else preview
                    textSize = 14f
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setTextColor(palette.text)
                    applyBodyFont(600)
                    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                LayoutParams(WRAP, WRAP),
            )
        }
        addView(
            content,
            FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER_VERTICAL or Gravity.START)
                .apply { setMargins(dp(14), 0, dp(14), 0) },
        )
        setOnClickListener {
            tap(it)
            actions.onPasteClip(c)
        }
    }

    private fun chipShape(color: Int): Drawable =
        InsetDrawable(rounded(color, dp(17f)), 0, dp((TOOLBAR_DP - CHIP_DP) / 2), 0, dp((TOOLBAR_DP - CHIP_DP) / 2))

    /** The clipboard panel's list: normal copies newest first, or "Nothing copied". */
    private fun clipboardList(): View {
        if (clipboardClips.isEmpty()) {
            return TextView(context).apply {
                tag = KeyboardTags.CLIP_EMPTY
                text = context.getString(R.string.kb_clip_empty)
                textSize = 15f
                setTextColor(palette.muted)
                applyBodyFont(600)
                gravity = Gravity.CENTER
            }
        }
        val list = LinearLayout(context).apply {
            tag = KeyboardTags.CLIP_LIST
            orientation = VERTICAL
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }
        clipboardClips.forEachIndexed { i, c -> list.addView(clipRow(i, c), LayoutParams(MATCH, WRAP)) }
        return ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            addView(list)
        }
    }

    /**
     * One copy: up to two lines of its text and its age on the right, at least 48 dp tall. A tap pastes it, and the
     * row shows a lime check and "Pasted" for [PASTED_MS], then its text again.
     */
    private fun clipRow(index: Int, c: Clip) = LinearLayout(context).apply {
        tag = KeyboardTags.clipRow(index)
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(48)
        val preview = clipPreview(c.text)
        contentDescription = context.getString(R.string.kb_clip_paste, preview)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), rowShape(palette.line))
            addState(intArrayOf(), rowShape(palette.raised))
        }
        setPadding(dp(14), dp(10), dp(14), dp(10))
        isClickable = true
        isFocusable = true
        val text = TextView(context).apply {
            this.text = preview
            textSize = 15f
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(palette.text)
            applyBodyFont(600)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val pasted = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = GONE
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
            addView(
                ImageView(context).apply {
                    setImageResource(R.drawable.ic_kb_done)
                    imageTintList = ColorStateList.valueOf(palette.lime)
                    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(8) },
            )
            addView(
                TextView(context).apply {
                    this.text = context.getString(R.string.kb_clip_pasted)
                    textSize = 15f
                    setTextColor(palette.text)
                    applyBodyFont(700)
                },
                LayoutParams(WRAP, WRAP),
            )
        }
        val age = TextView(context).apply {
            this.text = context.getString(R.string.kb_clip_age, clipAgeMinutes(c.copiedAt, clipboardNow))
            textSize = 13f
            setTextColor(palette.muted)
            applyBodyFont(700)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        addView(text, LayoutParams(0, WRAP).apply { weight = 1f })
        addView(pasted, LayoutParams(0, WRAP).apply { weight = 1f })
        addView(age, LayoutParams(WRAP, WRAP).apply { marginStart = dp(12) })
        val revert = Runnable {
            pasted.visibility = GONE
            text.visibility = VISIBLE
            age.visibility = VISIBLE
        }
        setOnClickListener {
            tap(it)
            if (actions.onPasteClip(c)) {
                text.visibility = GONE
                age.visibility = INVISIBLE
                pasted.visibility = VISIBLE
                removeCallbacks(revert)
                postDelayed(revert, PASTED_MS)
            }
        }
    }

    private fun rowShape(color: Int): Drawable = InsetDrawable(rounded(color, dp(12f)), dp(3), dp(3), dp(3), dp(3))

    /** ABC (back to the letters) and Backspace under the clipboard list. */
    private fun clipboardBottomRow() = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val letters = textKey(context.getString(R.string.kb_page_letters), special = true, KeyboardTags.CLIP_LETTERS)
            .apply {
                (getChildAt(0) as TextView).textSize = 15f
                contentDescription = context.getString(R.string.kb_key_letters)
                setOnClickListener {
                    tap(it)
                    closeClipboard()
                }
            }
        val backspace =
            iconKey(R.drawable.ic_kb_backspace, R.string.kb_backspace, special = true, KeyboardTags.CLIP_BACKSPACE)
                .apply { repeatWhileHeld(this) }
        addView(letters, LayoutParams(0, MATCH).apply { weight = 1.5f })
        addView(View(context), LayoutParams(0, MATCH).apply { weight = 7f })
        addView(backspace, LayoutParams(0, MATCH).apply { weight = 1.5f })
    }

    /**
     * A finger on a text key: the preview shows on press and the key types on release, or as soon as another finger
     * lands ([releaseHeldKey]). A second finger on the same key presses it again. Holding a key that has alternates
     * opens them; sliding picks one and releasing types it. TalkBack gets each alternate as an action on the key
     * ("Type é").
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun pressWithPopups(cell: FrameLayout, key: String, main: () -> String) {
        val upper = { shift.state != ShiftState.OFF }
        val hasAlternates = alternates(key, upper = false).isNotEmpty()
        val open = Runnable { popups.showAlternates(cell, alternates(key, upper())) }
        cell.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    v.isPressed = true
                    tap(v)
                    popups.showPreview(v, main())
                    if (hasAlternates) v.postDelayed(open, LONG_PRESS_MS)
                    heldKey = HeldKey(v) {
                        v.isPressed = false
                        v.removeCallbacks(open)
                        val picked = popups.chosen
                        if (popups.alternatesShown) popups.dismissAll() else popups.hidePreview(v)
                        actions.onText(picked ?: main())
                    }
                }
                MotionEvent.ACTION_MOVE -> if (heldKey?.view === v) popups.moveFinger(e.x)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> releaseHeldKey(v)
                MotionEvent.ACTION_CANCEL -> {
                    if (heldKey?.view === v) heldKey = null
                    v.isPressed = false
                    v.removeCallbacks(open)
                    popups.dismissAll()
                }
            }
            true
        }
        alternates(key, upper = false).forEachIndexed { i, option ->
            ViewCompat.addAccessibilityAction(cell, context.getString(R.string.kb_type_alternate, option)) { _, _ ->
                actions.onText(alternates(key, upper())[i])
                true
            }
        }
    }

    /**
     * Space: a tap types a space (at once when another finger lands, like the letters), a slide moves the cursor and
     * types nothing, and holding still opens the keyboard list and types nothing. TalkBack taps type a space; its
     * actions menu has "Switch keyboard".
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun slideCursor(view: View) {
        val slide = CursorSlide(ViewConfiguration.get(context).scaledTouchSlop.toFloat(), dp(SLIDE_STEP_DP).toFloat())
        val hold = Runnable {
            heldKey = null
            view.isPressed = false
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            actions.onSwitchKeyboard()
        }
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    tap(v)
                    slide.down(e.x)
                    v.postDelayed(hold, SPACE_HOLD_MS)
                    heldKey = HeldKey(v) {
                        v.isPressed = false
                        v.removeCallbacks(hold)
                        actions.onText(" ")
                    }
                }
                MotionEvent.ACTION_MOVE -> if (slide.sliding || heldKey?.view === v) {
                    val chars = slide.move(e.x)
                    if (slide.sliding) {
                        v.removeCallbacks(hold)
                        if (heldKey?.view === v) heldKey = null
                    }
                    if (chars != 0) {
                        v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        actions.onMoveCursor(chars)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    v.isPressed = false
                    v.removeCallbacks(hold)
                    releaseHeldKey(v)
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (heldKey?.view === v) heldKey = null
                    v.isPressed = false
                    v.removeCallbacks(hold)
                }
            }
            true
        }
    }

    /** Deletes once on press, then repeats until the finger lifts. TalkBack taps delete once. */
    @SuppressLint("ClickableViewAccessibility")
    private fun repeatWhileHeld(view: View) {
        val repeat = object : Runnable {
            override fun run() {
                actions.onBackspace()
                view.postDelayed(this, REPEAT_MS)
            }
        }
        view.setOnClickListener { actions.onBackspace() }
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    tap(v)
                    actions.onBackspace()
                    v.postDelayed(repeat, FIRST_REPEAT_MS)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    v.removeCallbacks(repeat)
                }
            }
            true
        }
    }

    private fun textKey(label: String, special: Boolean, tag: String): FrameLayout = cell(special, tag).apply {
        addView(
            TextView(context).apply {
                text = label
                textSize = 21f
                setTextColor(palette.text)
                applyBodyFont(600)
                gravity = Gravity.CENTER
                maxLines = 1
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER),
        )
        contentDescription = label
    }

    private fun iconKey(
        icon: Int,
        label: Int,
        special: Boolean,
        tag: String,
        fill: Int? = null,
        ink: Int = palette.text,
    ): FrameLayout = cell(special, tag, fill).apply {
        addView(
            ImageView(context).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(ink)
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER),
        )
        contentDescription = context.getString(label)
    }

    /** A key: rounded fill with a small gap around it, darker while pressed. */
    private fun cell(special: Boolean, testTag: String, fill: Int? = null) = FrameLayout(context).apply {
        tag = testTag
        val base = fill ?: if (special) palette.line else palette.raised
        val pressed = if (special || fill != null) palette.raised else palette.line
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), keyShape(pressed))
            addState(intArrayOf(), keyShape(base))
        }
        isClickable = true
        isFocusable = true
        minimumHeight = dp(42)
    }

    private fun keyShape(color: Int): Drawable = InsetDrawable(rounded(color, dp(9f)), dp(3), dp(4), dp(3), dp(4))

    private fun tap(v: View) = feedback.tap(v)

    private fun dp(v: Int) = context.dp(v)
    private fun dp(v: Float) = context.dp(v)

    private companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        const val FIRST_REPEAT_MS = 400L
        const val REPEAT_MS = 60L
        const val LONG_PRESS_MS = 350L

        /** Longer than a letter's accents: a slow tap on Space must still type a space. */
        const val SPACE_HOLD_MS = 500L
        const val SLIDE_STEP_DP = 12

        /** The chip's pill height inside the 48 dp row (design: "Clipboard" page, option C). */
        const val CHIP_DP = 34

        /** How long a pasted panel row shows "Pasted". */
        const val PASTED_MS = 2000L

        /** A sensitive copy on the chip: eight bullets, built here (not text to translate). */
        val SENSITIVE_DOTS = "\u2022".repeat(8)
    }
}
