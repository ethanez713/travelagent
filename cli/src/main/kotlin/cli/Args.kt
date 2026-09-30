package cli

/**
 * `--name value` for options and `--name` for flags, which is the whole grammar this harness
 * needs. Flags are declared rather than inferred: without the declaration `parse a.eml --dry-run
 * b.eml` silently swallows `b.eml` as the flag's value.
 */
class Args(argv: List<String>, flags: Set<String> = FLAGS) {

    val command: String = argv.firstOrNull() ?: "help"

    private val options = mutableMapOf<String, String?>()
    private val positionals = mutableListOf<String>()

    init {
        val rest = argv.drop(1)
        var index = 0
        while (index < rest.size) {
            val token = rest[index]
            val name = token.removePrefix("--")
            when {
                !token.startsWith("--") -> { positionals += token; index++ }
                name in flags -> { options[name] = null; index++ }
                rest.getOrNull(index + 1)?.startsWith("--") == false -> {
                    options[name] = rest[index + 1]; index += 2
                }
                else -> { options[name] = null; index++ }
            }
        }
    }

    val positional: List<String> get() = positionals

    fun flag(name: String) = options.containsKey(name)
    fun option(name: String): String? = options[name]
    fun int(name: String, default: Int): Int = options[name]?.toIntOrNull() ?: default

    companion object {
        val FLAGS = setOf("dry-run", "label", "all", "help", "attachments", "rescan", "rebuild")
    }
}
