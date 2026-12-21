package com.arvqa.novelreader.home

import java.time.LocalDate
import java.time.MonthDay

/** What the home screen banner shows: a festival around its date, otherwise the season. */
enum class Banner(val title: String, val line: String) {
    Winter("Winter reading", "Curl up with the next chapter."),
    Spring("Spring reading", "Fresh chapters are blooming."),
    Summer("Summer reading", "Long days, long chapters."),
    Autumn("Autumn reading", "Falling leaves, turning pages."),
    Christmas("Merry Christmas", "A cosy chapter by the tree."),
    NewYear("Happy New Year", "New year, new stories."),
    Diwali("Happy Diwali", "Light a lamp, open a chapter."),
}

/** Diwali's main day (Lakshmi Puja) moves with the lunar calendar, so it is listed by year. */
private val DIWALI = listOf(
    LocalDate.of(2026, 11, 8),
    LocalDate.of(2027, 10, 29),
    LocalDate.of(2028, 10, 17),
    LocalDate.of(2029, 11, 5),
    LocalDate.of(2030, 10, 26),
    LocalDate.of(2031, 11, 14),
    LocalDate.of(2032, 11, 2),
    LocalDate.of(2033, 10, 22),
    LocalDate.of(2034, 11, 10),
    LocalDate.of(2035, 10, 30),
)

/**
 * Christmas shows from 20 to 26 December, New Year from 31 December to 2 January, and
 * Diwali for the five days around its main day. Seasons go by month, as in the northern
 * hemisphere.
 */
fun bannerFor(date: LocalDate): Banner {
    val day = MonthDay.from(date)
    return when {
        day >= MonthDay.of(12, 20) && day <= MonthDay.of(12, 26) -> Banner.Christmas
        day >= MonthDay.of(12, 31) || day <= MonthDay.of(1, 2) -> Banner.NewYear
        DIWALI.any { date >= it.minusDays(2) && date <= it.plusDays(2) } -> Banner.Diwali
        else -> when (date.monthValue) {
            12, 1, 2 -> Banner.Winter
            3, 4, 5 -> Banner.Spring
            6, 7, 8 -> Banner.Summer
            else -> Banner.Autumn
        }
    }
}
