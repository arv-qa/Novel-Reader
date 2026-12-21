package com.arvqa.novelreader.library

import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingStatusTest {
    @Test
    fun savedNamesReadBackAndAnythingElseIsReading() {
        assertEquals(ReadingStatus.OnHold, ReadingStatus.from("OnHold"))
        assertEquals(ReadingStatus.Reading, ReadingStatus.from(null))
        assertEquals(ReadingStatus.Reading, ReadingStatus.from("Rereading"))
    }
}
