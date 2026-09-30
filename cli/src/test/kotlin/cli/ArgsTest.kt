package cli

import kotlin.test.Test
import kotlin.test.assertEquals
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
        val args = Args(listOf("parse", "a.eml", "--dry-run", "b.eml"))
        assertEquals(listOf("a.eml", "b.eml"), args.positional)
        assertTrue(args.flag("dry-run"))
    }

    @Test
    fun `every flag the commands accept is declared, or it eats an argument`() {
        assertEquals(
            setOf("dry-run", "label", "all", "help", "attachments", "rescan", "rebuild"),
            Args.FLAGS,
        )
    }

    @Test
    fun `dump and from-corpus take an optional value, so they are options and not flags`() {
        // Declaring them as flags would make `--dump corpus` lose the directory; leaving them
        // undeclared is what lets the value be omitted. `scan` takes no positionals, so there
        // is nothing after them for the value form to swallow.
        assertTrue("dump" !in Args.FLAGS && "from-corpus" !in Args.FLAGS)

        val named = Args(listOf("scan", "--dump", "corpus", "--from-corpus", "saved"))
        assertEquals("corpus", named.option("dump"))
        assertEquals("saved", named.option("from-corpus"))

        val bare = Args(listOf("scan", "--dump", "--rebuild"))
        assertTrue(bare.flag("dump"))
        assertEquals(null, bare.option("dump"))
        assertTrue(bare.flag("rebuild"))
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
