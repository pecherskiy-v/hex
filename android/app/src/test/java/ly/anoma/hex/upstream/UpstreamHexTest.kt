package ly.anoma.hex.upstream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The look for a new original Hex: a release tag read as the version it names, GitHub's answer parsed for
 * the latest one, and a version told of once. */
class UpstreamHexTest {
    @Test fun aTagReadsAsTheVersionItNames() {
        assertTrue(UpstreamHex.numbers("v0.3.1")!!.contentEquals(intArrayOf(0, 3, 1)))
        assertTrue(UpstreamHex.numbers("0.2.2")!!.contentEquals(intArrayOf(0, 2, 2)))
        assertNull(UpstreamHex.numbers("banana"))
        assertNull(UpstreamHex.numbers("v0.3"))
        assertNull(UpstreamHex.numbers("v1.2.x"))
        assertNull(UpstreamHex.numbers(""))
    }

    /** Whether one version is newer than another, as numbers: 0.10.0 over 0.9.9, a v either way, and a
     * tag not naming a version never newer than anything. */
    @Test fun aNewerVersionNamesItself() {
        assertTrue(UpstreamHex.isNewer("v0.3.0", "0.2.2"))
        assertTrue(UpstreamHex.isNewer("0.2.3", "v0.2.2"))
        assertTrue(UpstreamHex.isNewer("v0.10.0", "v0.9.9"))
        assertTrue(UpstreamHex.isNewer("1.0.0", "0.99.99"))
        assertFalse(UpstreamHex.isNewer("v0.2.2", "0.2.2"))
        assertFalse(UpstreamHex.isNewer("v0.2.1", "0.2.2"))
        assertFalse(UpstreamHex.isNewer("banana", "0.2.2"))
        assertFalse(UpstreamHex.isNewer("v0.2.2", "banana"))
        assertFalse(UpstreamHex.isNewer("", "0.2.2"))
    }

    @Test fun githubsAnswerNamesTheLatestRelease() {
        val answer = """{"url":"https://api.github.com/repos/anomalyco/hex/releases/1234",
            "tag_name":"v0.3.0","name":"Hex 0.3.0","draft":false,"prerelease":false,
            "html_url":"https://github.com/anomalyco/hex/releases/tag/v0.3.0",
            "assets":[{"name":"hex.apk","uploader":{"login":"anomaly"}}],
            "body":"A long release note"}"""
        assertEquals("v0.3.0" to "https://github.com/anomalyco/hex/releases/tag/v0.3.0", UpstreamHex.parseLatest(answer))
    }

    @Test fun anythingElseThanAXYZTagNamesNothing() {
        assertNull(UpstreamHex.parseLatest("{}"))
        assertNull(UpstreamHex.parseLatest("""{"tag_name":"banana"}"""))
        assertNull(UpstreamHex.parseLatest("""{"name":"Hex 0.3.0"}"""))
        assertNull(UpstreamHex.parseLatest("not json at all"))
        // A page that isn't an HTTPS address falls to the repo's releases page.
        assertEquals("0.3.0" to UpstreamHex.RELEASES, UpstreamHex.parseLatest("""{"tag_name":"0.3.0","html_url":"http://wrong.example"}"""))
    }

    /** One notification a version: the first look tells, the next one for the same tag doesn't, and a
     * newer one still does. */
    @Test fun aVersionIsToldOfOnce() {
        assertTrue(UpstreamHex.owesNotice("v0.3.0", null))
        assertFalse(UpstreamHex.owesNotice("v0.3.0", "v0.3.0"))
        assertTrue(UpstreamHex.owesNotice("v0.3.0", "v0.2.9"))
    }
}
