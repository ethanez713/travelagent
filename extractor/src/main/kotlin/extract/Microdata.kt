package extract

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jsoup.nodes.Element

/**
 * Gmail markup ships as either JSON-LD or microdata, carrying identical schema.org shapes.
 * Converting microdata into the JSON-LD shape lets one mapper serve both front-ends.
 */
object Microdata {

    /** An item is top-level unless it is a property of one around it, however deep it is nested. */
    fun itemsIn(root: Element): List<JsonObject> =
        root.select("[itemscope][itemtype]")
            .filter { !it.hasAttr("itemprop") || it.parents().none { parent -> parent.hasAttr("itemscope") } }
            .map(::toJson)

    private fun toJson(scope: Element): JsonObject {
        val fields = LinkedHashMap<String, MutableList<JsonElement>>()
        fields["@type"] = mutableListOf(JsonPrimitive(typeOf(scope)))

        for (property in propertiesOf(scope)) {
            val name = property.attr("itemprop")
            val value: JsonElement =
                if (property.hasAttr("itemscope")) toJson(property)
                else JsonPrimitive(valueOf(property))
            fields.getOrPut(name) { mutableListOf() }.add(value)
        }

        return JsonObject(fields.mapValues { (_, values) ->
            if (values.size == 1) values.single() else JsonArray(values)
        })
    }

    private fun typeOf(scope: Element) = scope.attr("itemtype").trimEnd('/').substringAfterLast('/')

    /** Descendants belonging to this scope — anything under a nested itemscope belongs to that one. */
    private fun propertiesOf(scope: Element): List<Element> =
        scope.select("[itemprop]").filter { property ->
            property !== scope && property.parents().takeWhile { it !== scope }.none { it.hasAttr("itemscope") }
        }

    private fun valueOf(element: Element): String = when {
        element.hasAttr("content") -> element.attr("content")
        element.hasAttr("datetime") -> element.attr("datetime")
        element.tagName() == "a" || element.tagName() == "link" -> element.attr("href")
        element.tagName() == "img" -> element.attr("src")
        else -> element.text()
    }.trim()
}
