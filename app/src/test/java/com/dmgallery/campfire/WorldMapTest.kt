package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test

class WorldMapTest {

    @Test
    fun testNormalizeAndHeadOf() {
        assertEquals("gilded goose", WorldMap.normalize("The Gilded Goose"))
        assertEquals("oakhollow bakery kitchen", WorldMap.normalize("Oakhollow Bakery, kitchen"))
        assertEquals("Oakhollow Bakery", WorldMap.headOf("Oakhollow Bakery, kitchen"))
        assertEquals("The Gilded Goose", WorldMap.headOf("The Gilded Goose, back room"))
        assertEquals("Town Gate", WorldMap.headOf("Town Gate (main entrance)"))
    }

    @Test
    fun testMatchPlace() {
        val places = listOf("Oakhollow Bakery", "Old Mill", "The Gilded Goose", "Town Gate")

        assertEquals(0, WorldMap.matchPlace("Oakhollow Bakery", places))
        assertEquals(0, WorldMap.matchPlace("Oakhollow Bakery, back kitchen", places))
        assertEquals(2, WorldMap.matchPlace("Upstairs at the Gilded Goose", places))
        assertEquals(2, WorldMap.matchPlace("Gilded Goose", places))
        assertEquals(3, WorldMap.matchPlace("Town Gate", places))
        assertNull(WorldMap.matchPlace("Unknown Wilderness", places))
    }

    @Test
    fun testBuildLayoutWithVisitedAndUnvisited() {
        val p1 = NoteData(
            WorldMap.KIND,
            "Town Square",
            linkedMapOf(
                "Description" to "A bustling cobble square",
                WorldMap.CONNECTED to "Bakery, Tavern",
                WorldMap.VISITED to "yes"
            )
        )
        val p2 = NoteData(
            WorldMap.KIND,
            "Bakery",
            linkedMapOf(
                "Description" to "Smells like fresh sourdough bread",
                WorldMap.CONNECTED to "Town Square",
                WorldMap.VISITED to "no"
            )
        )
        val p3 = NoteData(
            WorldMap.KIND,
            "Tavern",
            linkedMapOf(
                "Description" to "Rowdy local pub",
                WorldMap.CONNECTED to "Town Square",
                WorldMap.VISITED to "yes"
            )
        )

        val e1 = KbEntryEntity("1", "kb1", WorldMap.TOPIC, "Town Square", p1.render(), false, 100L, 100L, "")
        val e2 = KbEntryEntity("2", "kb1", WorldMap.TOPIC, "Bakery", p2.render(), false, 200L, 200L, "")
        val e3 = KbEntryEntity("3", "kb1", WorldMap.TOPIC, "Tavern", p3.render(), false, 300L, 300L, "")

        // Scene at Town Square
        val scene = NoteData(
            "SCENE",
            "Current Scene",
            linkedMapOf("Location" to "Town Square", "Situation" to "Resting by fountain")
        )
        val eScene = KbEntryEntity("s", "kb1", "SCENE", "Current Scene", scene.render(), true, 400L, 400L, "")

        val layout = WorldMap.buildLayout(listOf(e1, e2, e3, eScene))

        assertEquals(3, layout.nodes.size)
        val townSquareNode = layout.nodes.first { it.name == "Town Square" }
        val bakeryNode = layout.nodes.first { it.name == "Bakery" }
        val tavernNode = layout.nodes.first { it.name == "Tavern" }

        assertTrue(townSquareNode.visited)
        assertTrue(townSquareNode.current)
        assertFalse(bakeryNode.visited)
        assertFalse(bakeryNode.current)
        assertTrue(tavernNode.visited)
        assertFalse(tavernNode.current)

        // Connected edges
        assertEquals(2, layout.edges.size)
        val neighbours = layout.neighbours(townSquareNode.id)
        assertEquals(2, neighbours.size)
        assertTrue(neighbours.any { it.name == "Bakery" })
        assertTrue(neighbours.any { it.name == "Tavern" })
    }
}
