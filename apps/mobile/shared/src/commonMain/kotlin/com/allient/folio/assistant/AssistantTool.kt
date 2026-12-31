package com.allient.folio.assistant

import com.allient.folio.JObject

/** One thing the assistant can do in Folio. Its [description] is read by the model with every request, so it is short. */
class AssistantTool(val name: String, val description: String, val fields: List<Field> = emptyList(), val run: suspend (JObject) -> ToolAnswer) {
    /** The JSON schema of what it takes, built once: the same bytes each time, or the service's cache is lost. */
    val schema: JObject = jObject("type" to "object", "properties" to JObject().apply { fields.forEach { put(it.name, it.schema()) } },
        "required" to jArray(fields.filter { it.required }.map { it.name }))

    /** What is missing or of the wrong kind in [input], said so that the model can put it right; null when all is well. */
    fun complaint(input: JObject): String? = fields.firstNotNullOfOrNull { field ->
        val value = input.opt(field.name)
        when {
            input.isNull(field.name) -> if (field.required) "\"${field.name}\" is missing" else null
            !field.fits(value) -> "\"${field.name}\" must be ${field.kind.said}"
            field.choices.isNotEmpty() && value !in field.choices -> "\"${field.name}\" must be one of ${field.choices.joinToString()}"
            else -> null
        }
    }
}

enum class FieldKind(val json: String, val said: String) { Text("string", "a text"), Whole("integer", "a whole number"), YesNo("boolean", "true or false"), Texts("array", "a list of texts"), Items("array", "a list of objects") }

class Field(val name: String, val kind: FieldKind, val description: String = "", val required: Boolean = true, val choices: List<String> = emptyList(), val items: List<Field> = emptyList()) {
    internal fun schema(): JObject = jObject("type" to kind.json, "description" to description.ifEmpty { null }, "enum" to choices.takeIf { it.isNotEmpty() }?.let(::jArray),
        "items" to when (kind) {
            FieldKind.Texts -> jObject("type" to "string")
            FieldKind.Items -> jObject("type" to "object", "properties" to JObject().apply { items.forEach { put(it.name, it.schema()) } }, "required" to jArray(items.filter { it.required }.map { it.name }))
            else -> null
        })

    internal fun fits(value: Any?) = when (kind) {
        FieldKind.Text -> value is String
        FieldKind.Whole -> value is Int || value is Long || value is Double && value % 1.0 == 0.0
        FieldKind.YesNo -> value is Boolean
        FieldKind.Texts, FieldKind.Items -> value is com.allient.folio.JArray
    }
}

/** What a tool found or did: [text] for the model, [done] a few words for the person when something in Folio changed. */
class ToolAnswer(val text: String, val done: String? = null, val failed: Boolean = false, val picture: String? = null) {
    companion object { fun failed(why: String) = ToolAnswer(why, failed = true) }
}
