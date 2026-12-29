package ly.anoma.hex.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Live text to the main thread: only the newest of what piled up while a post was on its way. */
class LivePostsTest {
    @Test fun theNewestTextGoesOncePerPost() {
        val queue = ArrayList<Runnable>()
        val shown = ArrayList<String>()
        val posts = LivePosts({ queue += it }) { shown += it }
        posts.offer("При")
        posts.offer("Привет")
        posts.offer("Привет, как")
        // One post on its way: the two later texts wait for it and only the newest shows.
        assertEquals(1, queue.size)
        queue.removeAt(0).run()
        assertEquals(listOf("Привет, как"), shown)
        posts.offer("Привет, как дела")
        assertEquals(1, queue.size)
        queue.removeAt(0).run()
        assertEquals(listOf("Привет, как", "Привет, как дела"), shown)
        assertTrue(queue.isEmpty())
    }

    @Test fun theEndDropsWhatWaited() {
        val queue = ArrayList<Runnable>()
        val shown = ArrayList<String>()
        val posts = LivePosts({ queue += it }) { shown += it }
        posts.offer("a")
        posts.offer("b")
        posts.clear()
        queue.removeAt(0).run()
        assertTrue(shown.isEmpty())
        assertTrue(queue.isEmpty())
    }
}
