package xyz.znix.xftl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.znix.xftl.rendering.ShelfPacker
import kotlin.random.Random

/**
 * The texture atlas packer (docs/PORTING_NOTES.md): cells must never overlap nor leave
 * the atlas, whatever the arrival order, and the packer must say when it is full.
 */
class ShelfPackerTest {
    private fun x(cell: Int) = cell and 0xFFFF
    private fun y(cell: Int) = cell ushr 16

    @Test
    fun cellsStayInsideAndNeverOverlap() {
        val size = 256
        val packer = ShelfPacker(size)
        val random = Random(42)
        val placed = ArrayList<IntArray>()

        while (true) {
            val w = 1 + random.nextInt(60)
            val h = 1 + random.nextInt(40)
            val cell = packer.allocate(w, h)
            if (cell < 0) break

            val x = x(cell)
            val y = y(cell)
            assertTrue("$w x $h at $x,$y leaves the atlas", x + w <= size && y + h <= size)
            for (p in placed) {
                val overlaps = x < p[0] + p[2] && p[0] < x + w && y < p[1] + p[3] && p[1] < y + h
                assertFalse("$w x $h at $x,$y overlaps ${p[2]} x ${p[3]} at ${p[0]},${p[1]}", overlaps)
            }
            placed.add(intArrayOf(x, y, w, h))
        }

        assertTrue("only ${placed.size} cells packed into $size px", placed.size > 40)
    }

    @Test
    fun rejectsCellsLargerThanTheAtlas() {
        assertEquals(-1, ShelfPacker(64).allocate(65, 1))
        assertEquals(-1, ShelfPacker(64).allocate(1, 65))
        assertEquals(0, ShelfPacker(64).allocate(64, 64))
    }

    @Test
    fun reusesShelvesOfSimilarHeightAndOpensNewOnes() {
        val packer = ShelfPacker(100)

        val first = packer.allocate(10, 10)
        assertEquals(0, x(first))
        assertEquals(0, y(first))

        // Taller than the first shelf: a new shelf below it.
        val taller = packer.allocate(10, 12)
        assertEquals(0, x(taller))
        assertEquals(10, y(taller))

        // Fits the first shelf (10 >= 8 and 10 <= 8 + 4): placed next to the first cell.
        val shorter = packer.allocate(10, 8)
        assertEquals(10, x(shorter))
        assertEquals(0, y(shorter))

        // Fills the rest of the first shelf; the next one of that size goes to the
        // second shelf (12 >= 10, not much taller) instead of opening a third.
        assertEquals(20, x(packer.allocate(80, 10)))
        val next = packer.allocate(80, 10)
        assertEquals(10, x(next))
        assertEquals(10, y(next))

        // Shelves at y = 0 and 10 are 22 px: 78 px remain, 79 do not.
        assertEquals(-1, packer.allocate(1, 79))
        assertEquals(22, y(packer.allocate(1, 78)))

        // No room for a new shelf: a tiny cell settles for the shortest shelf with
        // room, the second one (x = 90).
        val settled = packer.allocate(1, 1)
        assertEquals(90, x(settled))
        assertEquals(10, y(settled))
    }
}
