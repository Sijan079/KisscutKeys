package app.kisscut.keys.shared.core.tags

import kotlin.test.Test
import kotlin.test.assertEquals

class TagPickingTest {
    private fun scores(vararg values: Float) = values.mapIndexed { i, v -> TagScore("t$i", v) }

    @Test
    fun keepsUpToEightCloseTagsBestFirst() {
        val picked = TagPicking.pick(scores(0.10f, 0.20f, 0.19f, 0.18f, 0.17f, 0.16f, 0.16f, 0.16f, 0.16f, 0.16f))

        assertEquals(TagPicking.MAX_TAGS, picked.size)
        assertEquals("t1", picked.first().tag)
    }

    @Test
    fun dropsTagsFarBelowTheBest() {
        val picked = TagPicking.pick(scores(0.30f, 0.28f, 0.27f, 0.26f, 0.10f, 0.05f))

        assertEquals(listOf("t0", "t1", "t2", "t3"), picked.map { it.tag })
    }

    @Test
    fun alwaysKeepsAtLeastThree() {
        val picked = TagPicking.pick(scores(0.40f, 0.10f, 0.05f, 0.01f))

        assertEquals(listOf("t0", "t1", "t2"), picked.map { it.tag })
    }

    @Test
    fun noScoresGiveNoTags() {
        assertEquals(emptyList(), TagPicking.pick(emptyList()))
    }
}
