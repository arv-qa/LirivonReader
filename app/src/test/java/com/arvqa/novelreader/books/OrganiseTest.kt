package com.arvqa.novelreader.books

import androidx.compose.ui.state.ToggleableState
import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.data.BookCategoryLink
import com.arvqa.novelreader.library.ReadingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrganiseTest {
    @Test
    fun choosesBooksByStatusAndCategory() {
        val a = Book(1, "a", "a", "A", null, addedAt = 1)
        val b = Book(2, "b", "b", "B", null, addedAt = 1, status = "Completed")
        val c = Book(3, "c", "c", "C", null, addedAt = 1, status = "Completed")
        val books = listOf(a, b, c)
        val links = listOf(BookCategoryLink(1, 7), BookCategoryLink(3, 7), BookCategoryLink(3, 8))
        assertEquals(books, chosen(books, links, null, null))
        assertEquals(listOf(a), chosen(books, links, ReadingStatus.Reading, null))
        assertEquals(listOf(a, c), chosen(books, links, null, 7))
        assertEquals(listOf(c), chosen(books, links, ReadingStatus.Completed, 7))
        assertTrue(chosen(books, links, null, 9).isEmpty())
    }

    @Test
    fun aCategoryOfSeveralBooksIsTickedOnlyWhenAllHaveIt() {
        val a = Book(1, "a", "a", "A", null, addedAt = 1)
        val b = Book(2, "b", "b", "B", null, addedAt = 1)
        val links = listOf(BookCategoryLink(1, 7), BookCategoryLink(2, 7), BookCategoryLink(2, 8), BookCategoryLink(3, 9))
        assertEquals(ToggleableState.On, inCategory(listOf(a, b), links, 7))
        assertEquals(ToggleableState.Indeterminate, inCategory(listOf(a, b), links, 8))
        assertEquals(ToggleableState.Off, inCategory(listOf(a, b), links, 9))
    }

    @Test
    fun goesOnWithTheBookOpenedLast() {
        val a = Book(1, "a", "a", "A", null, addedAt = 9)
        val b = Book(2, "b", "b", "B", null, addedAt = 1, lastReadAt = 5)
        val c = Book(3, "c", "c", "C", null, addedAt = 1, lastReadAt = 7)
        assertEquals(c, lastRead(listOf(a, b, c)))
        assertNull(lastRead(listOf(a)))
    }

    @Test
    fun removingSaysWhichFilesAreDeleted() {
        val file = Book(1, "a", "a", "A", null, addedAt = 1)
        val linked = Book(2, "b", "b", "B", null, addedAt = 1, link = "https://books.example/b.epub")
        assertTrue(lostWith(listOf(file, file)).endsWith("The files themselves are not deleted."))
        assertTrue(lostWith(listOf(file)).endsWith("The file itself is not deleted."))
        assertTrue(lostWith(listOf(linked, linked)).endsWith("The downloaded copies are deleted."))
        assertTrue(lostWith(listOf(linked)).endsWith("The downloaded copy is deleted."))
        assertTrue(lostWith(listOf(file, linked)).endsWith("files you added from your phone are not."))
    }

    @Test
    fun findsTheBookmarkOnThePage() {
        // Ten pages, so page three starts at 0.2.
        assertTrue(isOnPage(0.2, 0.2, 10))
        assertTrue(isOnPage(0.21, 0.2, 10))
        assertFalse(isOnPage(0.3, 0.2, 10))
        assertFalse(isOnPage(0.1, 0.2, 10))
        assertTrue(isOnPage(0.0, 0.0, 0))
    }
}
