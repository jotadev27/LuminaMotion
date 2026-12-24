package com.jotadev27.luminamotion

import com.jotadev27.luminamotion.core.media.BlackBars
import com.jotadev27.luminamotion.domain.model.ContentBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlackBarsTest {
    private val w = 90
    private val h = 160

    private fun frame(color: (x: Int, y: Int) -> Int) = IntArray(w * h) {
        val v = color(it % w, it / w)
        (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    }

    private fun boundsOf(frame: IntArray) =
        (BlackBars.detect(frame, w, h) as? BlackBars.Result.Found)?.bounds

    @Test
    fun `horizontal clip inside a vertical video is found`() {
        val b = boundsOf(frame { x, y -> if (y in 55..104) 60 + x else 0 })!!
        assertEquals(56f / h, b.top, 0.001f)
        assertEquals(104f / h, b.bottom, 0.001f)
        assertEquals(0f, b.left, 0f)
        assertEquals(1f, b.right, 0f)
    }

    @Test
    fun `slightly noisy bars still count as black`() {
        assertTrue(boundsOf(frame { x, y -> if (y in 40..119) 120 else (x * 7 + y) % 14 }) != null)
    }

    @Test
    fun `side bars are found`() {
        val b = boundsOf(frame { x, _ -> if (x in 20..69) 150 else 0 })!!
        assertEquals(21f / w, b.left, 0.001f)
        assertEquals(69f / w, b.right, 0.001f)
    }

    @Test
    fun `normal videos have no bars`() {
        assertEquals(BlackBars.Result.None, BlackBars.detect(frame { x, y -> 40 + (x + y) % 150 }, w, h))
    }

    @Test
    fun `object on a black background is not cropped`() {
        val circle = frame { x, y -> if ((x - 45) * (x - 45) + (y - 80) * (y - 80) < 900) 220 else 0 }
        assertEquals(BlackBars.Result.None, BlackBars.detect(circle, w, h))
    }

    @Test
    fun `dark sky only at the top is not a bar`() {
        assertEquals(BlackBars.Result.None, BlackBars.detect(frame { _, y -> if (y > 60) 130 else 0 }, w, h))
    }

    @Test
    fun `an all-black frame is inconclusive`() {
        assertEquals(BlackBars.Result.Unknown, BlackBars.detect(frame { _, _ -> 3 }, w, h))
    }

    @Test
    fun `bars are rejected if another frame has picture there`() {
        val bounds = ContentBounds(0f, 0.35f, 1f, 0.65f)
        assertTrue(BlackBars.isDarkOutside(bounds, frame { _, y -> if (y in 56..103) 200 else 0 }, w, h))
        assertFalse(BlackBars.isDarkOutside(bounds, frame { _, _ -> 90 }, w, h))
    }

    @Test
    fun `bounds survive being saved`() {
        val bounds = ContentBounds(0f, 0.35f, 1f, 0.65f)
        assertEquals(bounds, ContentBounds.parse(bounds.toString()))
        assertEquals(null, ContentBounds.parse(null))
        assertEquals(null, ContentBounds.parse("0.9,0,0.1,1"))
    }
}
