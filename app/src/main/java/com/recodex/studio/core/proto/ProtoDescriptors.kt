package com.recodex.studio.core.proto

import com.google.protobuf.ByteString
import com.google.protobuf.DescriptorProtos
import com.google.protobuf.Descriptors
import com.google.protobuf.DynamicMessage
import com.google.protobuf.InvalidProtocolBufferException
import com.google.protobuf.UnknownFieldSet
import java.util.Base64

class ProtoModelException(message: String) : Exception(message)

/**
 * Builds real protobuf-java descriptors from the parsed schema, then decodes binary protobuf
 * payloads with DynamicMessage. No host protoc binary is needed.
 */
object ProtoDescriptors {

    fun buildFileDescriptor(schema: ProtoSchema): Descriptors.FileDescriptor {
        if (schema.imports.isNotEmpty()) {
            throw ProtoModelException(
                "Binary decoding needs a self-contained schema. This file imports: ${schema.imports.joinToString(", ")}. " +
                    "Merge or inline the imported types and try again."
            )
        }
        val symbols = ProtoSymbols(schema)
        val proto = DescriptorProtos.FileDescriptorProto.newBuilder()
            .setName(descriptorFileName(schema))
            .setPackage(schema.packageName)
            .setSyntax(schema.syntax)
        schema.enums.forEach { proto.addEnumType(buildEnum(it)) }
        schema.messages.forEach { proto.addMessageType(buildMessage(it, emptyList(), symbols, schema)) }
        schema.services.forEach { service ->
            val sb = DescriptorProtos.ServiceDescriptorProto.newBuilder().setName(service.name)
            service.rpcs.forEach { rpc ->
                val req = resolveMessage(rpc.requestType, emptyList(), symbols)
                val res = resolveMessage(rpc.responseType, emptyList(), symbols)
                sb.addMethod(
                    DescriptorProtos.MethodDescriptorProto.newBuilder()
                        .setName(rpc.name)
                        .setInputType(".${req.fullName}")
                        .setOutputType(".${res.fullName}")
                        .setClientStreaming(rpc.clientStreaming)
                        .setServerStreaming(rpc.serverStreaming)
                        .build()
                )
            }
            proto.addService(sb)
        }
        return try {
            Descriptors.FileDescriptor.buildFrom(proto.build(), emptyArray())
        } catch (e: Descriptors.DescriptorValidationException) {
            throw ProtoModelException("Invalid schema: ${e.message}")
        }
    }

    private fun descriptorFileName(schema: ProtoSchema): String {
        val base = schema.sourceName.substringAfterLast('/').substringAfterLast('\\').ifBlank { "schema.proto" }
        return if (base.endsWith(".proto")) base else "$base.proto"
    }

    private fun buildEnum(e: ProtoEnum): DescriptorProtos.EnumDescriptorProto {
        val eb = DescriptorProtos.EnumDescriptorProto.newBuilder().setName(e.name)
        e.values.forEach { eb.addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder().setName(it.name).setNumber(it.number)) }
        if (e.allowAlias) eb.setOptions(DescriptorProtos.EnumOptions.newBuilder().setAllowAlias(true))
        return eb.build()
    }

    private fun buildMessage(
        message: ProtoMessage,
        scope: List<String>,
        symbols: ProtoSymbols,
        schema: ProtoSchema,
    ): DescriptorProtos.DescriptorProto {
        val path = scope + message.name
        val mb = DescriptorProtos.DescriptorProto.newBuilder().setName(message.name)
        message.messages.forEach { mb.addNestedType(buildMessage(it, path, symbols, schema)) }
        message.enums.forEach { mb.addEnumType(buildEnum(it)) }

        val oneofNames = message.oneofs.toMutableList()
        val oneofIndex = { name: String ->
            var idx = oneofNames.indexOf(name)
            if (idx < 0) { oneofNames += name; idx = oneofNames.size - 1 }
            idx
        }
        val syntheticOneofs = mutableListOf<String>()

        for (field in message.fields) {
            val fb = DescriptorProtos.FieldDescriptorProto.newBuilder()
                .setName(field.name)
                .setNumber(field.number)
            if (field.deprecated) fb.setOptions(DescriptorProtos.FieldOptions.newBuilder().setDeprecated(true))
            if (field.jsonName != null) fb.setJsonName(field.jsonName)
            if (field.type.isMap) {
                val entryName = mapEntryName(field.name, mb.nestedTypeList.map { it.name })
                val key = buildMapComponent(field.type.mapKey!!, 1, "key", path, symbols)
                val value = buildMapComponent(field.type.mapValue!!, 2, "value", path, symbols)
                val entry = DescriptorProtos.DescriptorProto.newBuilder()
                    .setName(entryName)
                    .setOptions(DescriptorProtos.MessageOptions.newBuilder().setMapEntry(true))
                    .addField(key)
                    .addField(value)
                    .build()
                mb.addNestedType(entry)
                fb.setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_REPEATED)
                fb.setType(DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE)
                fb.setTypeName(".${(listOf(schema.packageName).filter { it.isNotEmpty() } + path + entryName).joinToString(".")}")
            } else {
                val label = when {
                    field.label == FieldLabel.REPEATED -> DescriptorProtos.FieldDescriptorProto.Label.LABEL_REPEATED
                    field.label == FieldLabel.REQUIRED -> DescriptorProtos.FieldDescriptorProto.Label.LABEL_REQUIRED
                    else -> DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL
                }
                fb.setLabel(label)
                val scalar = scalarType(field.type.name)
                if (scalar != null) {
                    fb.setType(scalar)
                } else {
                    val symbol = symbols.resolve(field.type.name, path)
                        ?: throw ProtoModelException("Unknown type '${field.type.name}' in field '${message.name}.${field.name}'.")
                    fb.setTypeName(".${symbol.fullName}")
                    fb.setType(
                        if (symbol.kind == SymbolKind.ENUM) DescriptorProtos.FieldDescriptorProto.Type.TYPE_ENUM
                        else DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE
                    )
                }
            }
            val oneof = field.oneofName
            if (oneof != null) {
                fb.setOneofIndex(oneofIndex(oneof))
            } else if (schema.isProto3 && field.label == FieldLabel.OPTIONAL) {
                // proto3 optional is encoded as a synthetic single-field oneof.
                val synthetic = "_${field.name}"
                syntheticOneofs += synthetic
                fb.setOneofIndex(message.oneofs.size + syntheticOneofs.size - 1)
                fb.setProto3Optional(true)
            }
            mb.addField(fb)
        }
        for (name in oneofNames + syntheticOneofs) {
            mb.addOneofDecl(DescriptorProtos.OneofDescriptorProto.newBuilder().setName(name))
        }
        return mb.build()
    }

    private fun buildMapComponent(
        typeName: String,
        number: Int,
        name: String,
        scope: List<String>,
        symbols: ProtoSymbols,
    ): DescriptorProtos.FieldDescriptorProto {
        val fb = DescriptorProtos.FieldDescriptorProto.newBuilder()
            .setName(name).setNumber(number)
            .setLabel(DescriptorProtos.FieldDescriptorProto.Label.LABEL_OPTIONAL)
        val scalar = scalarType(typeName)
        if (scalar != null) {
            fb.setType(scalar)
        } else {
            val symbol = symbols.resolve(typeName, scope)
                ?: throw ProtoModelException("Unknown map value type '$typeName'.")
            fb.setTypeName(".${symbol.fullName}")
            fb.setType(
                if (symbol.kind == SymbolKind.ENUM) DescriptorProtos.FieldDescriptorProto.Type.TYPE_ENUM
                else DescriptorProtos.FieldDescriptorProto.Type.TYPE_MESSAGE
            )
        }
        return fb.build()
    }

    private fun mapEntryName(fieldName: String, existing: List<String>): String {
        val base = fieldName.split('_').filter { it.isNotEmpty() }.joinToString("") { it.replaceFirstChar(Char::uppercaseChar) } + "Entry"
        var name = base
        var i = 2
        while (existing.contains(name)) { name = "${base}$i"; i++ }
        return name
    }

    private fun scalarType(name: String): DescriptorProtos.FieldDescriptorProto.Type? = when (name) {
        "double" -> DescriptorProtos.FieldDescriptorProto.Type.TYPE_DOUBLE
        "float" -> DescriptorProtos.FieldDescriptorProto.Type.TYPE_FLOAT
        "int64" -> DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT64
        "uint64" -> DescriptorProtos.FieldDescriptorProto.Type.TYPE_UINT64
        "int32" -> DescriptorProtos.FieldDescriptorProto.Type.TYPE_INT32
        "fixed64" -> DescriptorProtos.FieldDescriptorProto.Type.TYPE_FIXED64
        "fixed32" -> DescriptorProtos.FieldDescriptorProto.Type.TYPE_FIXED32
        "bool" -> DescriptorProtos.FieldDescriptorProto.Type.TYPE_BOOL
        "string" -> DescriptorProtos.FieldDescriptorProto.Type.TYPE_STRING
        "bytes" -> DescriptorProtos.FieldDescriptorProto.Type.TYPE_BYTES
        "uint32" -> DescriptorProtos.FieldDescriptorProto.Type.TYPE_UINT32
        "sfixed32" -> DescriptorProtos.FieldDescriptorProto.Type.TYPE_SFIXED32
        "sfixed64" -> DescriptorProtos.FieldDescriptorProto.Type.TYPE_SFIXED64
        "sint32" -> DescriptorProtos.FieldDescriptorProto.Type.TYPE_SINT32
        "sint64" -> DescriptorProtos.FieldDescriptorProto.Type.TYPE_SINT64
        else -> null
    }

    private fun resolveMessage(typeName: String, scope: List<String>, symbols: ProtoSymbols): ProtoSymbol {
        val symbol = symbols.resolve(typeName, scope) ?: throw ProtoModelException("Unknown RPC type '$typeName'.")
        if (symbol.kind != SymbolKind.MESSAGE) throw ProtoModelException("'$typeName' is not a message, so it cannot be used in an RPC.")
        return symbol
    }

    // ---------- decoding ----------

    fun topLevelMessages(schema: ProtoSchema): List<String> = schema.messages.map { m ->
        if (schema.packageName.isBlank()) m.name else "${schema.packageName}.${m.name}"
    }

    /** Decodes [bytes] as [messageName] and returns a readable tree. Throws ProtoModelException on bad data. */
    fun decode(schema: ProtoSchema, messageName: String, bytes: ByteArray, maxBytes: Int = 2 * 1024 * 1024): String {
        if (bytes.isEmpty()) throw ProtoModelException("The binary input is empty.")
        if (bytes.size > maxBytes) throw ProtoModelException("Binary input is larger than the ${maxBytes / (1024 * 1024)} MB decode limit.")
        val file = buildFileDescriptor(schema)
        val descriptor = findMessage(file, messageName, schema)
            ?: throw ProtoModelException("Message '$messageName' was not found in the schema.")
        val message = try {
            DynamicMessage.parseFrom(descriptor, bytes)
        } catch (e: InvalidProtocolBufferException) {
            throw ProtoModelException("Invalid protobuf data: ${e.message}")
        } catch (e: Exception) {
            throw ProtoModelException("Could not decode protobuf data: ${e.message}")
        }
        val sb = StringBuilder()
        sb.append(descriptor.fullName).append(" {\n")
        renderMessage(message, 1, sb)
        sb.append("}\n")
        return sb.toString()
    }

    private fun findMessage(file: Descriptors.FileDescriptor, name: String, schema: ProtoSchema): Descriptors.Descriptor? {
        var clean = name.removePrefix(".")
        if (schema.packageName.isNotEmpty() && clean.startsWith(schema.packageName + ".")) {
            clean = clean.removePrefix(schema.packageName + ".")
        }
        val parts = clean.split('.').filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        var current = file.findMessageTypeByName(parts.first()) ?: return null
        for (part in parts.drop(1)) {
            current = current.findNestedTypeByName(part) ?: return null
        }
        return current
    }

    private fun renderMessage(message: DynamicMessage, depth: Int, sb: StringBuilder) {
        if (depth > 32) { sb.append("  ".repeat(depth)).append("... (max depth)\n"); return }
        val indent = "  ".repeat(depth)
        val fields = message.descriptorForType.fields.sortedBy { it.number }
        for (field in fields) {
            // hasField() is only valid for singular fields that track presence.
            if (!field.isRepeated && field.hasPresence() && !message.hasField(field)) continue
            val value = message.getField(field)
            if (field.isRepeated) {
                @Suppress("UNCHECKED_CAST")
                val list = value as List<Any>
                for (item in list) renderFieldValue(field, item, indent, depth, sb, repeatedItem = true)
            } else {
                renderFieldValue(field, value, indent, depth, sb, repeatedItem = false)
            }
        }
        // Unknown fields are shown by number so data is never silently dropped.
        val unknown = try { message.unknownFields.asMap() } catch (_: Throwable) { emptyMap() }
        for ((number, fieldSet) in unknown) {
            for (field in fieldSet.varintList) sb.append(indent).append("unknown_").append(number).append(": ").append(field).append('\n')
            for (field in fieldSet.fixed32List) sb.append(indent).append("unknown_").append(number).append(": 0x").append(Integer.toHexString(field)).append('\n')
            for (field in fieldSet.fixed64List) sb.append(indent).append("unknown_").append(number).append(": 0x").append(java.lang.Long.toHexString(field)).append('\n')
            for (field in fieldSet.lengthDelimitedList) sb.append(indent).append("unknown_").append(number).append(": 0x").append(field.toByteArray().joinToString("") { "%02x".format(it) }).append('\n')
        }
    }

    private fun renderFieldValue(
        field: Descriptors.FieldDescriptor,
        value: Any,
        indent: String,
        depth: Int,
        sb: StringBuilder,
        repeatedItem: Boolean,
    ) {
        val label = field.name
        if (field.isMapField) {
            val entry = value as DynamicMessage
            val keyField = entry.descriptorForType.findFieldByName("key")
            val valueField = entry.descriptorForType.findFieldByName("value")
            val key = formatScalar(keyField, entry.getField(keyField))
            val mapValue = entry.getField(valueField)
            if (valueField.javaType == Descriptors.FieldDescriptor.JavaType.MESSAGE) {
                sb.append(indent).append(label).append(": {\n")
                sb.append(indent).append("  key: ").append(key).append('\n')
                sb.append(indent).append("  value {\n")
                renderMessage(mapValue as DynamicMessage, depth + 2, sb)
                sb.append(indent).append("  }\n")
                sb.append(indent).append("}\n")
            } else {
                sb.append(indent).append(label).append(": { key: ").append(key).append(", value: ")
                    .append(formatScalar(valueField, mapValue)).append(" }\n")
            }
            return
        }
        when (field.javaType) {
            Descriptors.FieldDescriptor.JavaType.MESSAGE -> {
                sb.append(indent).append(label).append(if (repeatedItem) " {\n" else " {\n")
                renderMessage(value as DynamicMessage, depth + 1, sb)
                sb.append(indent).append("}\n")
            }
            Descriptors.FieldDescriptor.JavaType.ENUM -> sb.append(indent).append(label).append(": ").append(formatScalar(field, value)).append('\n')
            else -> sb.append(indent).append(label).append(": ").append(formatScalar(field, value)).append('\n')
        }
    }

    private fun formatScalar(field: Descriptors.FieldDescriptor, value: Any): String = when (field.javaType) {
        Descriptors.FieldDescriptor.JavaType.STRING -> quote(value as String)
        Descriptors.FieldDescriptor.JavaType.BYTE_STRING -> {
            val bytes = (value as ByteString).toByteArray()
            val printable = bytes.all { it in 32..126 }
            if (printable) quote(String(bytes, Charsets.UTF_8)) + " # hex: " + bytes.joinToString("") { "%02x".format(it) }
            else "base64:" + Base64.getEncoder().encodeToString(bytes)
        }
        Descriptors.FieldDescriptor.JavaType.BOOLEAN -> value.toString()
        Descriptors.FieldDescriptor.JavaType.ENUM -> (value as Descriptors.EnumValueDescriptor).name
        else -> value.toString()
    }

    private fun quote(s: String): String = buildString(s.length + 2) {
        append('"')
        for (ch in s) when (ch) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
        }
        append('"')
    }
}

/** Parses hex text such as "08 96 01" or "0x08,0x96,0x01" into bytes. */
object HexInput {
    fun parse(text: String): ByteArray {
        val cleaned = text.replace(Regex("0x", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("[\\s,;:_-]"), "")
        if (cleaned.isEmpty()) throw ProtoModelException("Enter hex bytes, for example: 08 96 01")
        if (cleaned.length % 2 != 0) throw ProtoModelException("Hex input has an odd number of digits (${cleaned.length}).")
        if (!cleaned.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
            val bad = cleaned.first { !(it.isDigit() || it.lowercaseChar() in 'a'..'f') }
            throw ProtoModelException("Invalid hex character '$bad'. Use only 0-9 and A-F.")
        }
        return ByteArray(cleaned.length / 2) { i -> cleaned.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }
}
