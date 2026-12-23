package com.dmgallery.campfire

import org.junit.Assert.assertEquals
import org.junit.Test

class CouncilNamingTest {
    @Test
    fun pluralizesCommonFirstNames() {
        assertEquals("The Council of Ryans", CouncilNaming.councilName("Ryan"))
        assertEquals("The Council of Ryans", CouncilNaming.councilName("ryan"))
        assertEquals("The Council of Amandas", CouncilNaming.councilName("Amanda"))
        assertEquals("The Council of Tuckers", CouncilNaming.councilName("Tucker"))
        assertEquals("The Council of Henrys", CouncilNaming.councilName("Henry"))
    }

    @Test
    fun pluralizesSibilantEndings() {
        assertEquals("The Council of Jameses", CouncilNaming.councilName("James"))
        assertEquals("The Council of Alexes", CouncilNaming.councilName("Alex"))
        assertEquals("The Council of Joshes", CouncilNaming.councilName("Josh"))
        assertEquals("The Council of Mitches", CouncilNaming.councilName("Mitch"))
    }

    @Test
    fun handlesBlankAndWhitespace() {
        assertEquals("The Council", CouncilNaming.councilName(""))
        assertEquals("The Council", CouncilNaming.councilName("   "))
        assertEquals("The Council of Ryans", CouncilNaming.councilName("  ryan  "))
    }
}
