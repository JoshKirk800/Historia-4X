package com.unciv.logic

import com.unciv.json.json
import com.unciv.logic.map.HexCoord
import com.unciv.logic.map.tile.Tile
import com.unciv.logic.map.tile.TileNormalizer
import com.unciv.models.metadata.BaseRuleset
import com.unciv.testing.GdxTestRunner
import com.unciv.testing.TestGame
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(GdxTestRunner::class)
class ImprovementQueueProgressTests {
    private val entryClass = Class.forName("com.unciv.logic.map.tile.Tile\$ImprovementQueueEntry")
    private val queueField = Tile::class.java.getDeclaredField("improvementQueue").apply { isAccessible = true }
    private val contribute = entryClass.getDeclaredMethod("contributeWork", Int::class.javaPrimitiveType).apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    private fun entries(tile: Tile) = queueField.get(tile) as ArrayList<Any>
    private fun work(entry: Any, amount: Int) = contribute.invoke(entry, amount) as Boolean
    private fun progress(entry: Any) = entryClass.getDeclaredField("workProgress").apply { isAccessible = true }.getInt(entry)
    private fun tile(): Tile = TestGame(baseRuleset = BaseRuleset.Civ_V_BNW).apply { makeHexagonalMap(2) }.getTile(HexCoord(0, 0))

    @Test
    fun `old queue JSON stays byte identical and starts at whole turns`() {
        val tile = tile()
        tile.queueImprovement("Farm", 3)
        val entry = entries(tile).single()
        val old = "{\"improvement\":\"Farm\",\"turnsToImprovement\":3}"
        assertEquals(old, json().toJson(entry))
        val loaded = json().fromJson(entryClass, old)
        assertEquals(0, progress(loaded))
        assertTrue(work(loaded, 50))
        assertEquals(50, progress(loaded))
        assertTrue(work(loaded, 249))
        assertFalse(work(loaded, 1))
    }

    @Test
    fun `fraction survives save reload clone and renamed improvement`() {
        val tile = tile()
        tile.queueImprovement("Trading post", 2)
        assertTrue(work(entries(tile).single(), 50))
        val saved = json().toJson(tile)
        val loaded = json().fromJson(Tile::class.java, saved)
        assertEquals(50, progress(entries(loaded).single()))
        tile.migrateRenamedObjects(emptyMap(), mapOf("Trading post" to "Village"))
        assertEquals("Village", tile.improvementInProgress)
        assertEquals(50, progress(entries(tile).single()))
        val clone = tile.clone(false)
        assertEquals(50, progress(entries(clone).single()))
        assertTrue(work(entries(clone).single(), 100))
        assertEquals(50, progress(entries(tile).single()))
        assertFalse(work(entries(clone).single(), 50))
        assertFalse(work(entries(loaded).single(), 150))
    }

    @Test
    fun `queued entries retain their own work and replacement drops it`() {
        val tile = tile()
        tile.queueImprovement("Farm", 2)
        tile.queueImprovement("Repair", 3)
        assertTrue(work(entries(tile)[0], 50))
        assertTrue(work(entries(tile)[1], 125))
        assertEquals(listOf(50, 25), entries(tile).map(::progress))
        tile.stopWorkingOnImprovement()
        tile.queueImprovement("Repair", 3)
        assertEquals(0, progress(entries(tile).single()))
    }

    @Test
    fun `zero or negative work cannot reverse progress and excess finishes cleanly`() {
        val tile = tile()
        tile.queueImprovement("Farm", 1)
        val entry = entries(tile).single()
        assertTrue(work(entry, 50))
        assertTrue(work(entry, 0))
        assertTrue(work(entry, -25))
        assertEquals(50, progress(entry))
        assertFalse(work(entry, 200))
        assertEquals(0, progress(entry))
        assertEquals(0, tile.turnsToImprovement)
    }

    @Test
    fun `normalization retains valid fractional queue entry`() {
        val tile = tile()
        tile.queueImprovement("Farm", 2)
        assertTrue(work(entries(tile).single(), 50))
        TileNormalizer.normalizeToRuleset(tile, tile.ruleset)
        assertEquals(50, progress(entries(tile).single()))
    }
}
