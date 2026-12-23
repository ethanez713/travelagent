package cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ArgsTest {

    @Test
    fun `an option takes the token after it`() {
        val args = Args(listOf("scan", "--account", "me@example.com", "--months", "6"))
        assertEquals("scan", args.command)
        assertEquals("me@example.com", args.option("account"))
        assertEquals(6, args.int("months", 12))
    }

    @Test
    fun `a flag before another option is not given that option's name as a value`() {
        val args = Args(listOf("scan", "--dry-run", "--months", "3"))
        assertTrue(args.flag("dry-run"))
        assertEquals(3, args.int("months", 12))
    }

    @Test
    fun `a declared flag does not swallow the positional after it`() {
        val args = Args(listOf("parse", "a.eml", "--shape", "b.eml"))
        assertEquals(listOf("a.eml", "b.eml"), args.positional)
        assertTrue(args.flag("shape"))
    }

    @Test
    fun `dump and from-corpus take a directory or nothing`() {
        val named = Args(listOf("scan", "--dump", "corpus", "--from-corpus=saved"))
        assertEquals("corpus", named.option("dump"))
        assertEquals("saved", named.option("from-corpus"))

        val bare = Args(listOf("scan", "--dump", "--dry-run"))
        assertTrue(bare.flag("dump"))
        assertEquals(null, bare.option("dump"))
        assertTrue(bare.flag("dry-run"))
    }

    @Test
    fun `a value can be joined to its option`() {
        assertEquals(6, Args(listOf("scan", "--months=6")).int("months", 12))
    }

    @Test
    fun `a command line that cannot be meant is refused, not guessed at`() {
        fun refused(vararg argv: String) = assertFailsWith<UsageError> { Args(argv.toList()).int("months", 12) }
        refused("scan", "--dryrun")
        refused("scan", "--months")
        refused("scan", "--months", "six")
        refused("scan", "--months", "0")
        refused("scan", "--dry-run=no")
    }

    @Test
    fun `a missing option falls back to its default`() {
        val args = Args(listOf("scan"))
        assertEquals(12, args.int("months", 12))
        assertFalse(args.flag("dry-run"))
        assertEquals(null, args.option("account"))
    }

    @Test
    fun `no arguments at all asks for help rather than failing`() {
        assertEquals("help", Args(emptyList()).command)
    }
}
