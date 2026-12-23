package cli

/** A command line this harness cannot act on. Guessing would scan with a setting nobody asked for. */
class UsageError(message: String) : IllegalArgumentException(message)

/**
 * `--name value` or `--name=value` for options and `--name` for flags. Every name is declared:
 * without that `parse a.eml --shape b.eml` swallows `b.eml` as the flag's value, and a mistyped
 * `--dryrun` writes to the ledger.
 */
class Args(argv: List<String>) {

    val command: String = argv.firstOrNull() ?: "help"

    private val options = mutableMapOf<String, String?>()
    private val positionals = mutableListOf<String>()

    init {
        val rest = ArrayDeque(argv.drop(1))
        while (rest.isNotEmpty()) {
            val token = rest.removeFirst()
            if (!token.startsWith("--")) {
                positionals += token
                continue
            }
            val name = token.removePrefix("--").substringBefore('=')
            val inline = token.substringAfter('=', "").takeIf { '=' in token }
            fun next() = rest.firstOrNull()?.takeUnless { it.startsWith("--") }?.also { rest.removeFirst() }
            options[name] = when (name) {
                in FLAGS -> if (inline == null) null else throw UsageError("--$name takes no value")
                in OPTIONAL_VALUE -> inline ?: next()
                in OPTIONS -> inline ?: next() ?: throw UsageError("--$name needs a value")
                else -> throw UsageError("unknown option --$name")
            }
        }
    }

    val positional: List<String> get() = positionals

    fun flag(name: String) = options.containsKey(name)
    fun option(name: String): String? = options[name]
    fun int(name: String, default: Int): Int {
        val value = options[name] ?: return default
        return value.toIntOrNull()?.takeIf { it > 0 }
            ?: throw UsageError("--$name needs a whole number above zero, not '$value'")
    }

    private companion object {
        val FLAGS = setOf("dry-run", "help", "rescan", "shape")
        val OPTIONAL_VALUE = setOf("dump", "from-corpus")
        val OPTIONS = setOf("account", "months", "max-messages", "today", "home", "regions", "top")
    }
}
