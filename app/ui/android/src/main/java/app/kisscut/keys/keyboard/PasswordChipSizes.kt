package app.kisscut.keys.keyboard

/**
 * Password chip sizes in pixels (docs/KEYBOARD.md, Password suggestions). Android needs real pixel sizes to draw a
 * chip (wrap-content fails without a word), so every scrolling chip gets the same [chipWidth] and the pinned one
 * [pinnedWidth]; [minWidth] to [maxWidth] is the range the keyboard asks the password manager for. Each chip is
 * [height] tall (the row, so the whole 48 dp touch target reaches the chip) with a [pillHeight] pill drawn centred.
 */
internal data class PasswordChipSizes(
    val minWidth: Int,
    val maxWidth: Int,
    val height: Int,
    val pillHeight: Int,
    val chipWidth: Int,
    val pinnedWidth: Int,
)

/** Sizes for a screen [screenWidthPx] wide at [density] (pixels per dp). */
internal fun passwordChipSizes(density: Float, screenWidthPx: Int): PasswordChipSizes {
    fun px(dp: Int) = (dp * density + 0.5f).toInt()
    val min = px(PASSWORD_CHIP_MIN_WIDTH_DP)
    val max = (screenWidthPx - 2 * px(PASSWORD_ROW_MARGIN_DP)).coerceAtLeast(min)
    return PasswordChipSizes(
        minWidth = min,
        maxWidth = max,
        height = px(TOOLBAR_DP),
        pillHeight = px(PASSWORD_CHIP_DP),
        chipWidth = px(PASSWORD_CHIP_WIDTH_DP).coerceIn(min, max),
        pinnedWidth = min,
    )
}

/** The pill's height inside the 48 dp toolbar row (design: "Passwords" page); the chip itself is the row's height. */
internal const val PASSWORD_CHIP_DP = 36

/** Narrowest chip: a 48 dp touch target, enough for the pinned chip's icon. */
internal const val PASSWORD_CHIP_MIN_WIDTH_DP = 48

/** Every account chip: two fit on a phone and the third is cut off at the edge, so the row reads as scrolling. */
internal const val PASSWORD_CHIP_WIDTH_DP = 168

/** Space at the row's ends and between chips. */
internal const val PASSWORD_ROW_MARGIN_DP = 8
