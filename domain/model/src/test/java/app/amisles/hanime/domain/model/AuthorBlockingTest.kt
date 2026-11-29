package app.amisles.hanime.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthorBlockingTest {

    private fun video(id: String, author: String) = HanimeVideo(
        id = id,
        title = "t-$id",
        thumbnailUrl = "",
        duration = "",
        likeRate = "",
        viewCount = "",
        author = author,
        publishTime = "",
        videoUrl = "https://example.test/videos/hentai/$id"
    )

    @Test
    fun `author name is normalised before comparing`() {
        assertEquals("amagi", normalizeAuthorName("  Amagi  "))
        assertEquals("a b", normalizeAuthorName("A\u3000 B"))
        assertEquals("", normalizeAuthorName("   "))
    }

    @Test
    fun `blocked author matches regardless of spacing and case`() {
        assertTrue(isAuthorBlocked("AMAGI", setOf(" amagi ")))
        assertTrue(isAuthorBlocked("a  b", setOf("A B")))
        assertFalse(isAuthorBlocked("amagi", setOf("other")))
    }

    @Test
    fun `blank author is never blocked`() {
        assertFalse(isAuthorBlocked("", setOf("")))
        assertFalse(isAuthorBlocked("   ", setOf("")))
    }

    @Test
    fun `filtering keeps order and drops blocked authors only`() {
        val videos = listOf(
            video("1", "amagi"),
            video("2", "someone"),
            video("3", "AMAGI"),
            video("4", "")
        )
        val kept = videos.withoutBlockedAuthors(setOf("Amagi"))
        assertEquals(listOf("2", "4"), kept.map { it.id })
    }

    @Test
    fun `empty rule set returns the same list`() {
        val videos = listOf(video("1", "amagi"))
        assertTrue(videos === videos.withoutBlockedAuthors(emptySet()))
    }
}
