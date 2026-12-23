package cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import ledger.ReAuthRequired

class OAuthTest {

    @Test
    fun `only Google's answer to this consent is taken`() {
        assertNull(OAuth.redirectOutcome(null, "s1"), "a favicon request")
        assertNull(OAuth.redirectOutcome("code=injected", "s1"))
        assertNull(OAuth.redirectOutcome("code=injected&state=other", "s1"))
        assertEquals("abc", OAuth.redirectOutcome("state=s1&code=abc", "s1")!!.getOrThrow())
    }

    @Test
    fun `an escaped code is decoded once`() {
        assertEquals("4/0A%2Fb+c", OAuth.redirectOutcome("state=s1&code=4%2F0A%252Fb%2Bc", "s1")!!.getOrThrow())
    }

    @Test
    fun `a refusal says why`() {
        val failure = assertFailsWith<ReAuthRequired> {
            OAuth.redirectOutcome("state=s1&error=access_denied", "s1")!!.getOrThrow()
        }
        assertTrue("access_denied" in failure.message!!)
    }

    @Test
    fun `the consent URL carries the state the redirect is checked against`() {
        val url = OAuth.authorizationUrl(OAuthClient("id", "secret"), "http://127.0.0.1:1", "verifier", "s1")
        assertTrue("&state=s1&" in url, url)
        assertTrue("secret" !in url)
    }
}
