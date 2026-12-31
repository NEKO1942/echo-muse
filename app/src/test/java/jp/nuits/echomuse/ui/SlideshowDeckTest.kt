package jp.nuits.echomuse.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.random.Random

class SlideshowDeckTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun touch(dir: File, name: String): File = File(dir, name).apply { writeBytes(byteArrayOf(1)) }

    @Test fun listsOnlyImagesCaseInsensitively() {
        val dir = tmp.newFolder("slideshow")
        touch(dir, "a.jpg")
        touch(dir, "b.JPEG")
        touch(dir, "c.PNG")
        touch(dir, "d.webp")
        touch(dir, "e.WEBP")
        touch(dir, "notes.txt")
        touch(dir, "video.mp4")
        File(dir, "sub.jpg").mkdir()
        val names = SlideshowDeck.listImages(dir).map { it.name }
        assertEquals(listOf("a.jpg", "b.JPEG", "c.PNG", "d.webp", "e.WEBP"), names)
    }

    @Test fun missingOrNullDirectoryYieldsNoImages() {
        assertTrue(SlideshowDeck.listImages(null).isEmpty())
        assertTrue(SlideshowDeck.listImages(File(tmp.root, "does-not-exist")).isEmpty())
        val file = touch(tmp.root, "plain.jpg")
        assertTrue(SlideshowDeck.listImages(file).isEmpty())
    }

    @Test fun emptyDeckReturnsNull() {
        val deck = SlideshowDeck(Random(1))
        deck.reload(tmp.newFolder("empty"))
        assertEquals(0, deck.size)
        assertNull(deck.next())
    }

    @Test fun eachCycleShowsEveryPhotoExactlyOnce() {
        val dir = tmp.newFolder("photos")
        val expected = (1..7).map { touch(dir, "p$it.jpg").name }.toSet()
        val deck = SlideshowDeck(Random(42))
        deck.reload(dir)
        repeat(5) {
            val cycle = (1..7).map { deck.next()!!.name }
            assertEquals(expected, cycle.toSet())
            assertEquals(7, cycle.size)
        }
    }

    @Test fun neverRepeatsSamePhotoBackToBackAcrossCycles() {
        val dir = tmp.newFolder("many")
        (1..4).forEach { touch(dir, "img$it.jpg") }
        for (seed in 0 until 50) {
            val deck = SlideshowDeck(Random(seed))
            deck.reload(dir)
            var prev: String? = null
            repeat(200) {
                val cur = deck.next()!!.name
                assertTrue("seed=$seed repeated $cur", cur != prev)
                prev = cur
            }
        }
    }

    @Test fun singlePhotoIsShownRepeatedly() {
        val dir = tmp.newFolder("one")
        touch(dir, "only.png")
        val deck = SlideshowDeck(Random(3))
        deck.reload(dir)
        repeat(3) { assertEquals("only.png", deck.next()!!.name) }
    }

    @Test fun reloadAfterAddingPhotosPicksUpNewFiles() {
        val dir = tmp.newFolder("grow")
        touch(dir, "a.jpg")
        val deck = SlideshowDeck(Random(5))
        deck.reload(dir)
        assertEquals(1, deck.size)
        touch(dir, "b.jpg")
        deck.reload(dir)
        assertEquals(2, deck.size)
    }

    @Test fun sampleSizeKeepsImageAtLeastPanelSized() {
        assertEquals(1, SlideshowDeck.sampleSize(960, 480))
        assertEquals(1, SlideshowDeck.sampleSize(1280, 720))
        assertEquals(2, SlideshowDeck.sampleSize(1920, 960))
        assertEquals(4, SlideshowDeck.sampleSize(3840, 2160))
        assertEquals(1, SlideshowDeck.sampleSize(0, 0))
        // Tall image: width is the limiting dimension.
        assertEquals(1, SlideshowDeck.sampleSize(1000, 4000))
    }

    @Test fun previousWalksBackThroughHistoryAndNextReplaysIt() {
        val dir = tmp.newFolder("history")
        (1..6).forEach { touch(dir, "h$it.jpg") }
        val deck = SlideshowDeck(Random(11))
        deck.reload(dir)
        assertNull(deck.previous())
        val first = deck.next()!!
        assertEquals(first, deck.current())
        val second = deck.next()!!
        assertEquals(first, deck.previous())
        assertEquals(first, deck.current())
        assertEquals(second, deck.next())
        assertEquals(second, deck.current())
        val third = deck.next()!!
        assertEquals(second, deck.previous())
        assertEquals(first, deck.previous())
        assertNull(deck.previous())
        assertEquals(first, deck.current())
        assertEquals(second, deck.next())
        assertEquals(third, deck.next())
    }

    @Test fun previousAtBeginningReturnsNull() {
        val deck = SlideshowDeck(Random(2))
        assertNull(deck.previous())
        assertNull(deck.current())
        val dir = tmp.newFolder("begin")
        touch(dir, "a.jpg")
        touch(dir, "b.jpg")
        deck.reload(dir)
        deck.next()
        assertNull(deck.previous())
        deck.reload(tmp.newFolder("begin-empty"))
        assertNull(deck.previous())
    }

    @Test fun reloadClearsHistory() {
        val dir = tmp.newFolder("reset")
        (1..4).forEach { touch(dir, "r$it.jpg") }
        val deck = SlideshowDeck(Random(4))
        deck.reload(dir)
        deck.next()
        deck.next()
        deck.previous()
        deck.reload(dir)
        assertNull(deck.current())
        assertNull(deck.previous())
        val fresh = deck.next()!!
        assertNull(deck.previous())
        assertEquals(fresh, deck.current())
    }

    @Test fun historyIsCappedAndNeverRepeatsBackToBackWhileNavigating() {
        val dir = tmp.newFolder("cap")
        (1..5).forEach { touch(dir, "c$it.jpg") }
        val deck = SlideshowDeck(Random(8))
        deck.reload(dir)
        var prev = deck.next()!!
        repeat(120) {
            val cur = deck.next()!!
            assertTrue(cur != prev)
            prev = cur
        }
        var steps = 0
        while (deck.previous() != null) steps++
        assertEquals(SlideshowDeck.MAX_HISTORY - 1, steps)
    }
}
