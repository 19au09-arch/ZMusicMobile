package com.zmusic.mobile.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HolidayThemeEngineTest {

    @Test
    fun resolveHolidayForDate_coversAllConfiguredHolidays() {
        val nyDec = HolidayThemeEngine.resolveHolidayForDate(month = 12, day = 31, year = 2026)
        assertNotNull(nyDec)
        assertEquals("new_year_2027", nyDec?.id)
        assertTrue(nyDec?.title?.contains("2027") == true)
        assertTrue(nyDec?.showSnow == true)

        val nyJan = HolidayThemeEngine.resolveHolidayForDate(month = 1, day = 1, year = 2026)
        assertEquals("new_year_2026", nyJan?.id)
        assertTrue(nyJan?.showSnow == true)

        assertEquals("christmas_2026", HolidayThemeEngine.resolveHolidayForDate(1, 7, 2026)?.id)
        assertEquals("old_new_year_2026", HolidayThemeEngine.resolveHolidayForDate(1, 14, 2026)?.id)
        assertEquals("valentine_2026", HolidayThemeEngine.resolveHolidayForDate(2, 14, 2026)?.id)
        assertEquals("defender_2026", HolidayThemeEngine.resolveHolidayForDate(2, 23, 2026)?.id)
        assertEquals("women_day_2026", HolidayThemeEngine.resolveHolidayForDate(3, 8, 2026)?.id)
        assertEquals("cosmonautics_2026", HolidayThemeEngine.resolveHolidayForDate(4, 12, 2026)?.id)
        assertEquals("may_day_2026", HolidayThemeEngine.resolveHolidayForDate(5, 1, 2026)?.id)
        assertEquals("victory_day_2026", HolidayThemeEngine.resolveHolidayForDate(5, 9, 2026)?.id)
        assertEquals("russia_day_2026", HolidayThemeEngine.resolveHolidayForDate(6, 12, 2026)?.id)
        assertEquals("knowledge_day_2026", HolidayThemeEngine.resolveHolidayForDate(9, 1, 2026)?.id)
        assertEquals("halloween_2026", HolidayThemeEngine.resolveHolidayForDate(10, 31, 2026)?.id)
    }

    @Test
    fun resolveHolidayForDate_returnsNullOnRegularDay() {
        assertNull(HolidayThemeEngine.resolveHolidayForDate(month = 7, day = 15, year = 2026))
        assertNull(HolidayThemeEngine.resolveHolidayForDate(month = 11, day = 10, year = 2026))
    }
}
