package app.kisscut.keys.keyboard

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PasswordChipSizesTest {
    @Test
    fun phoneGetsFixedChipsInsideTheRange() {
        // 392 dp wide at 2.75x (the user's Redmi).
        val s = passwordChipSizes(density = 2.75f, screenWidthPx = 1080)
        assertEquals(132, s.minWidth)
        assertEquals(1080 - 2 * 22, s.maxWidth)
        assertEquals(132, s.height)
        assertEquals(99, s.pillHeight)
        assertEquals(462, s.chipWidth)
        assertEquals(s.minWidth, s.pinnedWidth)
    }

    @Test
    fun narrowScreenCutsTheChipToTheMaximum() {
        val s = passwordChipSizes(density = 1f, screenWidthPx = 150)
        assertEquals(134, s.maxWidth)
        assertEquals(134, s.chipWidth)
    }

    @Test
    fun maximumNeverFallsBelowTheMinimum() {
        val s = passwordChipSizes(density = 1f, screenWidthPx = 40)
        assertEquals(48, s.minWidth)
        assertEquals(48, s.maxWidth)
        assertEquals(48, s.chipWidth)
        assertTrue(s.pinnedWidth in s.minWidth..s.maxWidth)
    }

    @Test
    fun chipIsTheFullTouchTargetWithThePillInside() {
        val s = passwordChipSizes(density = 1f, screenWidthPx = 400)
        assertEquals(TOOLBAR_DP, s.height)
        assertEquals(PASSWORD_CHIP_DP, s.pillHeight)
        assertTrue(s.height >= 48 && s.pillHeight < s.height)
    }
}
