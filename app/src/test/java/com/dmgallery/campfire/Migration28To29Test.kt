package com.dmgallery.campfire

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class Migration28To29Test {

    @Test
    fun testClueEntityFoundIsDerivedFromStatusSingleSourceOfTruth() {
        val hidden = ClueEntity("c1", "camp1", "C1", title = "Note", text = "Hidden note", status = "HIDDEN")
        val found = hidden.copy(status = "FOUND")
        val spent = hidden.copy(status = "SPENT")

        assertFalse(hidden.found)
        assertTrue(found.found)
        assertTrue(spent.found)
        assertEquals("CLUE", hidden.recordType)
        assertTrue(hidden.active)
        assertFalse(hidden.plainSight)
        assertEquals("", hidden.triggerSkill)
        assertEquals(0, hidden.triggerDc)
    }

    @Test
    fun testLocationEntityHasBaseDescriptionAndLayoutNotesAndLocationEventDaoWorks() = runBlocking {
        val dao = InMemoryStoryDao()
        val loc = LocationEntity(
            id = "camp1_L1",
            campaignId = "camp1",
            rosterId = "L1",
            name = "Red Rock Inn",
            region = "Smoke-stained tavern",
            baseDescription = "Smoke-stained tavern with a cellar hatch.",
            layoutNotes = "Bar on north wall, Back Booth in southwest corner."
        )
        dao.saveLocation(loc)
        val loadedLoc = dao.getLocations("camp1").first()
        assertEquals("Smoke-stained tavern with a cellar hatch.", loadedLoc.baseDescription)
        assertEquals("Bar on north wall, Back Booth in southwest corner.", loadedLoc.layoutNotes)

        val e1 = LocationEventEntity("e1", "camp1", "camp1_L1", turnNumber = 3, day = 1, minute = 600, text = "Tessa wiped the counter.", source = "SCRIBE")
        val e2 = LocationEventEntity("e2", "camp1", "camp1_L1", turnNumber = 5, day = 1, minute = 620, text = "Back Booth table cracked.", source = "APP")
        val eOther = LocationEventEntity("e3", "camp1", "camp1_L2", turnNumber = 4, day = 1, minute = 610, text = "Square bell tolled.", source = "APP")
        dao.saveLocationEvents(listOf(e2, e1, eOther))

        val innEvents = dao.getLocationEvents("camp1", "camp1_L1")
        assertEquals(2, innEvents.size)
        assertEquals("e1", innEvents[0].id)
        assertEquals("e2", innEvents[1].id)

        dao.deleteLocationEventsForCampaign("camp1")
        assertTrue(dao.getAllLocationEvents("camp1").isEmpty())
    }

    @Test
    fun testMigration28To29SqlSequenceCoversLocationClueAndLocationEvent() = runBlocking {
        val executed = mutableListOf<String>()
        val recordingConn = object : SQLiteConnection {
            override fun prepare(sql: String): SQLiteStatement {
                executed.add(sql)
                return object : SQLiteStatement {
                    override fun bindBlob(index: Int, value: ByteArray) {}
                    override fun bindDouble(index: Int, value: Double) {}
                    override fun bindLong(index: Int, value: Long) {}
                    override fun bindText(index: Int, value: String) {}
                    override fun bindNull(index: Int) {}
                    override fun getBlob(index: Int): ByteArray = ByteArray(0)
                    override fun getDouble(index: Int): Double = 0.0
                    override fun getLong(index: Int): Long = 0L
                    override fun getText(index: Int): String = ""
                    override fun isNull(index: Int): Boolean = true
                    override fun getColumnCount(): Int = 0
                    override fun getColumnName(index: Int): String = ""
                    override fun getColumnType(index: Int): Int = 0
                    override fun step(): Boolean = false
                    override fun reset() {}
                    override fun clearBindings() {}
                    override fun close() {}
                }
            }

            override fun close() {}
        }

        MIGRATION_28_29.migrate(recordingConn)

        assertTrue(executed.any { it.contains("ALTER TABLE `location` ADD COLUMN `baseDescription`") })
        assertTrue(executed.any { it.contains("ALTER TABLE `location` ADD COLUMN `layoutNotes`") })
        assertTrue(executed.any { it.contains("UPDATE `location` SET `baseDescription` = `region`") })
        assertTrue(executed.any { it.contains("CREATE TABLE IF NOT EXISTS `clue_new`") && !it.contains("`found` ") })
        assertTrue(executed.any { it.contains("CASE WHEN `found` != 0 THEN 'FOUND' ELSE 'HIDDEN' END") })
        assertTrue(executed.any { it.contains("CREATE TABLE IF NOT EXISTS `location_event`") })
        assertTrue(executed.any { it.contains("index_location_event_campaignId") })
        assertTrue(executed.any { it.contains("index_location_event_locationId") })
    }
}
