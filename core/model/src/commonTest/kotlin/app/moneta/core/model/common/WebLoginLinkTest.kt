package app.moneta.core.model.common

import kotlin.test.Test
import kotlin.test.assertEquals

class WebLoginLinkTest {

    @Test
    fun `WHEN the link of the site is read EXPECT its code`() {
        // Prepare
        val link = webLoginLink("https://example.invalid/", "ABC234")

        // Do
        val actual = link to parseWebLoginLink(link)

        // Check
        assertEquals("https://example.invalid/weblogin#c=ABC234" to "ABC234", actual)
    }

    @Test
    fun `WHEN there is no site EXPECT the link of the app and its code`() {
        // Prepare
        val link = webLoginLink(null, "ABC234")

        // Do
        val actual = link to parseWebLoginLink(link)

        // Check
        assertEquals("moneta://weblogin?c=ABC234" to "ABC234", actual)
    }

    @Test
    fun `WHEN the code is lower case EXPECT upper case`() {
        // Do
        val actual = parseWebLoginLink(" moneta://weblogin/?c=abc234 ")

        // Check
        assertEquals("ABC234", actual)
    }

    @Test
    fun `WHEN the link is not a web sign-in EXPECT null`() {
        // Prepare
        val links = listOf(
            "moneta://join?code=ABCD2345", "https://example.invalid/join?c=ABCD2345", "https://example.invalid/weblogin",
            "https://example.invalid/webloginx#c=ABC234", "http://example.invalid/weblogin#c=ABC234", "moneta://weblogin?c=ABC23",
            "moneta://weblogin?c=ABC2345", "moneta://weblogin?c=ABC-34", "https://example.invalid/app/#/weblogin#c=ABC234",
        )

        // Do
        val actual = links.associateWith(::parseWebLoginLink)

        // Check
        assertEquals(links.associateWith { null }, actual)
    }

    @Test
    fun `WHEN an invitation parser gets a web sign-in link EXPECT null`() {
        // Do
        val actual = listOf(webLoginLink(null, "ABC234"), webLoginLink("https://example.invalid", "ABC234")).map(::parseJoinLink)

        // Check
        assertEquals(listOf(null, null), actual)
    }
}
