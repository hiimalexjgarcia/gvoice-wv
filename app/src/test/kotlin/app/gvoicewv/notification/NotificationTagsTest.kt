package app.gvoicewv.notification

import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationTagsTest {

    @Test
    fun `null or blank account leaves the tag untouched`() {
        assertEquals("gv:abc", NotificationTags.resolve(null, "gv:abc"))
        assertEquals("gv:abc", NotificationTags.resolve("", "gv:abc"))
        assertEquals("gv:abc", NotificationTags.resolve("   ", "gv:abc"))
    }

    @Test
    fun `account id namespaces the tag`() {
        assertEquals("acct:a1:gv:abc", NotificationTags.resolve("a1", "gv:abc"))
    }

    @Test
    fun `different accounts produce different tags for the same base tag`() {
        val a = NotificationTags.resolve("a1", "gv:dup")
        val b = NotificationTags.resolve("a2", "gv:dup")
        assertEquals(false, a == b)
    }
}