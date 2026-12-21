package com.arvqa.novelreader.home

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class BannerTest {

    @Test
    fun ordinaryDaysShowTheirSeason() {
        val expected = listOf(
            Banner.Winter, Banner.Winter,
            Banner.Spring, Banner.Spring, Banner.Spring,
            Banner.Summer, Banner.Summer, Banner.Summer,
            Banner.Autumn, Banner.Autumn, Banner.Autumn,
            Banner.Winter,
        )
        assertEquals(expected, (1..12).map { bannerFor(LocalDate.of(2027, it, 15)) })
    }

    @Test
    fun christmasAndNewYearShowAroundTheirDates() {
        assertEquals(Banner.Winter, bannerFor(LocalDate.of(2026, 12, 19)))
        assertEquals(Banner.Christmas, bannerFor(LocalDate.of(2026, 12, 20)))
        assertEquals(Banner.Christmas, bannerFor(LocalDate.of(2026, 12, 26)))
        assertEquals(Banner.Winter, bannerFor(LocalDate.of(2026, 12, 30)))
        assertEquals(Banner.NewYear, bannerFor(LocalDate.of(2026, 12, 31)))
        assertEquals(Banner.NewYear, bannerFor(LocalDate.of(2027, 1, 2)))
        assertEquals(Banner.Winter, bannerFor(LocalDate.of(2027, 1, 3)))
    }

    @Test
    fun diwaliShowsForFiveDaysAroundItsMainDay() {
        assertEquals(Banner.Autumn, bannerFor(LocalDate.of(2027, 10, 26)))
        assertEquals(Banner.Diwali, bannerFor(LocalDate.of(2027, 10, 27)))
        assertEquals(Banner.Diwali, bannerFor(LocalDate.of(2027, 10, 31)))
        assertEquals(Banner.Autumn, bannerFor(LocalDate.of(2027, 11, 1)))
    }
}
