package com.arvqa.novelreader.books

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageCurlTest {
    @Test
    fun theFoldCrossesTheWholePage() {
        assertEquals(1000f to 1000f, foldAt(0f, 1000f, 2000f))
        val (top, bottom) = foldAt(1f, 1000f, 2000f)
        assertEquals(0f, top, 0.01f)
        assertEquals(0f, bottom, 0.01f)
    }

    @Test
    fun foldingMovesAPointToTheOtherSideOfTheFold() {
        val at = foldOver(Offset(900f, 300f), Offset(600f, 0f), Offset(600f, 2000f))
        assertEquals(300f, at.x, 0.01f)
        assertEquals(300f, at.y, 0.01f)
    }

    @Test
    fun onlyTheBottomCornerIsUpAtTheStart() {
        val (top, bottom) = foldAt(0.05f, 1000f, 2000f)
        val corners = liftedCorners(Offset(top, 0f), Offset(bottom, 2000f), 1000f, 2000f)
        assertEquals(3, corners.size)
        assertTrue(corners.all { it.x <= 1000f && it.y > 0f })
    }
}
