package com.recodex.studio.core.proto

enum class FieldLabel { NONE, OPTIONAL, REQUIRED, REPEATED }

data class ProtoType(
    val name: String,
    val mapKey: String? = null,
    val mapValue: String? = null,
) {
    val isMap: Boolean get() = mapKey != null && mapValue != null
}

data class ProtoField(
    val name: String,
    val number: Int,
    val type: ProtoType,
    val label: FieldLabel = FieldLabel.NONE,
    val oneofName: String? = null,
    val jsonName: String? = null,
    val deprecated: Boolean = false,
) {
    val isRepeated: Boolean get() = label == FieldLabel.REPEATED || type.isMap
    val isRequired: Boolean get() = label == FieldLabel.REQUIRED
    val isOptional: Boolean get() = label == FieldLabel.OPTIONAL
}

data class ProtoEnumValue(val name: String, val number: Int)

data class ProtoEnum(
    val name: String,
    val values: List<ProtoEnumValue>,
    val allowAlias: Boolean = false,
)

data class ProtoMessage(
    val name: String,
    val fields: List<ProtoField> = emptyList(),
    val messages: List<ProtoMessage> = emptyList(),
    val enums: List<ProtoEnum> = emptyList(),
    val oneofs: List<String> = emptyList(),
)

data class ProtoRpc(
    val name: String,
    val requestType: String,
    val responseType: String,
    val clientStreaming: Boolean = false,
    val serverStreaming: Boolean = false,
)

data class ProtoService(val name: String, val rpcs: List<ProtoRpc>)

data class ProtoSchema(
    val syntax: String = "proto3",
    val packageName: String = "",
    val imports: List<String> = emptyList(),
    val javaPackage: String? = null,
    val javaMultipleFiles: Boolean = false,
    val javaOuterClassname: String? = null,
    val messages: List<ProtoMessage> = emptyList(),
    val enums: List<ProtoEnum> = emptyList(),
    val services: List<ProtoService> = emptyList(),
    val sourceName: String = "schema.proto",
    val warnings: List<String> = emptyList(),
) {
    val totalMessageCount: Int get() = countMessages(messages)
    val totalFieldCount: Int get() = countFields(messages)
    val totalEnumCount: Int get() = countEnums(messages) + enums.size
    val totalRpcCount: Int get() = services.sumOf { it.rpcs.size }
    val isProto3: Boolean get() = syntax == "proto3"

    companion object {
        fun countMessages(list: List<ProtoMessage>): Int = list.sumOf { 1 + countMessages(it.messages) }
        fun countFields(list: List<ProtoMessage>): Int = list.sumOf { it.fields.size + countFields(it.messages) }
        fun countEnums(list: List<ProtoMessage>): Int = list.sumOf { it.enums.size + countEnums(it.messages) }
    }
}

class ProtoParseException(val line: Int, val column: Int, message: String) :
    Exception("Line $line, column $column: $message")

object ProtoScalars {
    val names: Set<String> = setOf(
        "double", "float", "int32", "int64", "uint32", "uint64", "sint32", "sint64",
        "fixed32", "fixed64", "sfixed32", "sfixed64", "bool", "string", "bytes",
    )

    fun isScalar(name: String): Boolean = name in names
    fun isIntegral(name: String): Boolean = name in setOf(
        "int32", "int64", "uint32", "uint64", "sint32", "sint64", "fixed32", "fixed64", "sfixed32", "sfixed64",
    )
    fun isMapKey(name: String): Boolean = name in setOf(
        "int32", "int64", "uint32", "uint64", "sint32", "sint64", "fixed32", "fixed64", "sfixed32", "sfixed64", "bool", "string",
    )
}

/** Symbol table for messages and enums, used by the descriptor builder and code generators. */
data class ProtoSymbol(
    val fullName: String, // without leading dot, e.g. pkg.Outer.Inner
    val nestingPath: List<String>, // Outer, Inner
    val kind: SymbolKind,
)
enum class SymbolKind { MESSAGE, ENUM }

class ProtoSymbols(private val schema: ProtoSchema) {
    val byFullName: Map<String, ProtoSymbol> = buildMap {
        fun addEnum(e: ProtoEnum, prefix: List<String>) {
            val path = prefix + e.name
            val full = (listOf(schema.packageName).filter { it.isNotEmpty() } + path).joinToString(".")
            put(full, ProtoSymbol(full, path, SymbolKind.ENUM))
        }
        fun addMessage(m: ProtoMessage, prefix: List<String>) {
            val path = prefix + m.name
            val full = (listOf(schema.packageName).filter { it.isNotEmpty() } + path).joinToString(".")
            put(full, ProtoSymbol(full, path, SymbolKind.MESSAGE))
            m.enums.forEach { addEnum(it, path) }
            m.messages.forEach { addMessage(it, path) }
        }
        schema.enums.forEach { addEnum(it, emptyList()) }
        schema.messages.forEach { addMessage(it, emptyList()) }
    }

    /** Resolves a type reference as written in a field at [scope], following protobuf scoping rules. */
    fun resolve(typeName: String, scope: List<String>): ProtoSymbol? {
        val pkgParts = schema.packageName.split('.').filter { it.isNotEmpty() }
        if (typeName.startsWith(".")) return byFullName[typeName.removePrefix(".")]
        val parts = typeName.split('.').filter { it.isNotEmpty() }
        for (i in scope.size downTo 0) {
            val candidate = (pkgParts + scope.take(i) + parts).joinToString(".")
            byFullName[candidate]?.let { return it }
        }
        val pkgCandidate = (pkgParts + parts).joinToString(".")
        return byFullName[pkgCandidate] ?: byFullName[parts.joinToString(".")]
    }
}
