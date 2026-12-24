package com.recodex.studio.core.proto

/**
 * Hand-written parser for .proto schema files (proto2 and proto3). It supports messages, nested
 * types, enums, oneof, maps, services, RPCs and common options. It rejects malformed input with a
 * line and column instead of guessing.
 */
class ProtoParser(private val source: String, private val sourceName: String = "schema.proto") {

    private enum class Kind { IDENT, NUMBER, STRING, SYMBOL, EOF }
    private data class Token(val kind: Kind, val text: String, val line: Int, val col: Int)

    private var pos = 0
    private var line = 1
    private var col = 1
    private var current: Token = readToken()

    private val warnings = mutableListOf<String>()
    private var declaredSyntax: String? = null

    fun parse(): ProtoSchema {
        var syntax = "proto2"
        var syntaxSeen = false
        var packageName = ""
        var javaPackage: String? = null
        var javaMultipleFiles = false
        var outerClassname: String? = null
        val imports = mutableListOf<String>()
        val messages = mutableListOf<ProtoMessage>()
        val enums = mutableListOf<ProtoEnum>()
        val services = mutableListOf<ProtoService>()

        while (current.kind != Kind.EOF) {
            when (val kw = current.text) {
                ";" -> advance()
                "syntax" -> {
                    advance()
                    expectSymbol("=")
                    val value = unquote(expectKind(Kind.STRING, "syntax string").text)
                    expectSymbol(";")
                    if (value != "proto2" && value != "proto3") fail("Unsupported syntax \"$value\". Use \"proto2\" or \"proto3\".")
                    if (syntaxSeen) warnings += "Duplicate syntax statement; the last one wins."
                    syntax = value
                    syntaxSeen = true
                    declaredSyntax = value
                }
                "package" -> {
                    advance()
                    packageName = parseDottedName()
                    expectSymbol(";")
                }
                "import" -> {
                    advance()
                    if (current.text == "public" || current.text == "weak") { warnings += "Import modifier '${current.text}' is parsed as a plain import."; advance() }
                    imports += unquote(expectKind(Kind.STRING, "import path").text)
                    expectSymbol(";")
                }
                "option" -> {
                    val (name, value) = parseOption()
                    when (name) {
                        "java_package" -> javaPackage = value
                        "java_multiple_files" -> javaMultipleFiles = value == "true"
                        "java_outer_classname" -> outerClassname = value
                    }
                }
                "message" -> messages += parseMessage()
                "enum" -> enums += parseEnum()
                "service" -> services += parseService()
                "extend" -> fail("'extend' is not supported by Proto Studio.")
                else -> fail("Unexpected token '$kw' at top level.")
            }
        }
        if (!syntaxSeen) warnings += "No syntax statement found; proto2 is assumed."
        if (messages.isEmpty() && enums.isEmpty() && services.isEmpty()) {
            fail("The schema has no messages, enums or services.")
        }
        validateUniqueNames(messages, enums, services)
        return ProtoSchema(
            syntax = syntax, packageName = packageName, imports = imports,
            javaPackage = javaPackage, javaMultipleFiles = javaMultipleFiles, javaOuterClassname = outerClassname,
            messages = messages, enums = enums, services = services, sourceName = sourceName,
            warnings = warnings.toList(),
        )
    }

    // ---------- declarations ----------
    private fun parseMessage(): ProtoMessage {
        expectKeyword("message")
        val name = expectKind(Kind.IDENT, "message name").text
        expectSymbol("{")
        val fields = mutableListOf<ProtoField>()
        val nestedMessages = mutableListOf<ProtoMessage>()
        val nestedEnums = mutableListOf<ProtoEnum>()
        val oneofs = mutableListOf<String>()
        while (!isSymbol("}")) {
            if (current.kind == Kind.EOF) fail("Unterminated message '$name'.")
            when (current.text) {
                ";" -> advance()
                "message" -> nestedMessages += parseMessage()
                "enum" -> nestedEnums += parseEnum()
                "option" -> parseOption()
                "reserved", "extensions" -> skipStatement()
                "oneof" -> {
                    advance()
                    val oneofName = expectKind(Kind.IDENT, "oneof name").text
                    if (oneofs.contains(oneofName)) fail("Duplicate oneof '$oneofName' in message '$name'.")
                    oneofs += oneofName
                    expectSymbol("{")
                    while (!isSymbol("}")) {
                        if (current.kind == Kind.EOF) fail("Unterminated oneof '$oneofName'.")
                        if (current.text == ";") { advance(); continue }
                        if (current.text == "option") { parseOption(); continue }
                        val type = parseTypeRef()
                        val fieldName = expectKind(Kind.IDENT, "field name").text
                        expectSymbol("=")
                        val number = parseFieldNumber()
                        val opts = parseFieldOptions()
                        expectSymbol(";")
                        fields += ProtoField(
                            name = fieldName, number = number, type = type, label = FieldLabel.NONE,
                            oneofName = oneofName, jsonName = opts.jsonName, deprecated = opts.deprecated,
                        )
                    }
                    expectSymbol("}")
                }
                "extend", "group" -> fail("'${current.text}' is not supported by Proto Studio.")
                "map" -> fields += parseMapField()
                "repeated", "optional", "required" -> {
                    val label = when (current.text) {
                        "repeated" -> FieldLabel.REPEATED
                        "optional" -> FieldLabel.OPTIONAL
                        else -> FieldLabel.REQUIRED
                    }
                    advance()
                    if (current.text == "map" || current.text == "group") fail("A ${label.name.lowercase()} label cannot be used with '${current.text}'.")
                    if (current.text == "repeated") fail("Duplicate field label.")
                    fields += parseField(label)
                }
                else -> {
                    if (declaredSyntax != "proto3") fail("Fields in proto2 must have a label: optional, required or repeated.")
                    fields += parseField(FieldLabel.NONE)
                }
            }
        }
        expectSymbol("}")
        return ProtoMessage(
            name = name, fields = fields, messages = nestedMessages, enums = nestedEnums,
            oneofs = oneofs,
        )
    }

    private fun parseField(label: FieldLabel): ProtoField {
        if (label == FieldLabel.REQUIRED && declaredSyntax == "proto3") fail("'required' is not allowed in proto3.")
        val line = current.line
        val type = parseTypeRef()
        val name = expectKind(Kind.IDENT, "field name").text
        expectSymbol("=")
        val number = parseFieldNumber()
        val opts = parseFieldOptions()
        expectSymbol(";")
        if (type.name in ProtoScalars.names) { /* scalar field */ }
        @Suppress("UNUSED_VARIABLE") val fieldLine = line
        return ProtoField(name = name, number = number, type = type, label = label, jsonName = opts.jsonName, deprecated = opts.deprecated)
    }

    private fun parseMapField(): ProtoField {
        expectKeyword("map")
        expectSymbol("<")
        val keyType = parseDottedName()
        if (!ProtoScalars.isMapKey(keyType)) fail("'$keyType' is not a valid map key type.")
        expectSymbol(",")
        val valueType = parseTypeRef()
        expectSymbol(">")
        val name = expectKind(Kind.IDENT, "map field name").text
        expectSymbol("=")
        val number = parseFieldNumber()
        val opts = parseFieldOptions()
        expectSymbol(";")
        return ProtoField(
            name = name, number = number, type = ProtoType(valueType.name, mapKey = keyType, mapValue = valueType.name),
            label = FieldLabel.REPEATED, jsonName = opts.jsonName, deprecated = opts.deprecated,
        )
    }

    private fun parseEnum(): ProtoEnum {
        expectKeyword("enum")
        val name = expectKind(Kind.IDENT, "enum name").text
        expectSymbol("{")
        val values = mutableListOf<ProtoEnumValue>()
        var allowAlias = false
        while (!isSymbol("}")) {
            if (current.kind == Kind.EOF) fail("Unterminated enum '$name'.")
            when {
                current.text == ";" -> advance()
                current.text == "option" -> {
                    val (optName, optValue) = parseOption()
                    if (optName == "allow_alias") allowAlias = optValue == "true"
                }
                current.text == "reserved" -> skipStatement()
                else -> {
                    val valueName = expectKind(Kind.IDENT, "enum value name").text
                    expectSymbol("=")
                    val number = parseSignedNumber()
                    parseFieldOptions()
                    expectSymbol(";")
                    values += ProtoEnumValue(valueName, number)
                }
            }
        }
        expectSymbol("}")
        if (values.isEmpty()) fail("Enum '$name' has no values.")
        val duplicate = values.groupBy { it.number }.entries.firstOrNull { it.value.size > 1 }
        if (duplicate != null && !allowAlias) fail("Enum '$name' reuses number ${duplicate.key}. Set option allow_alias = true to allow aliases.")
        values.groupBy { it.name }.entries.firstOrNull { it.value.size > 1 }?.let {
            fail("Enum '$name' has duplicate value name '${it.key}'.")
        }
        if (declaredSyntax == "proto3" && values.first().number != 0) {
            fail("The first enum value of '$name' must be zero in proto3.")
        }
        return ProtoEnum(name, values, allowAlias)
    }

    private fun parseService(): ProtoService {
        expectKeyword("service")
        val name = expectKind(Kind.IDENT, "service name").text
        expectSymbol("{")
        val rpcs = mutableListOf<ProtoRpc>()
        while (!isSymbol("}")) {
            if (current.kind == Kind.EOF) fail("Unterminated service '$name'.")
            when (current.text) {
                ";" -> advance()
                "option" -> parseOption()
                "rpc" -> {
                    advance()
                    val rpcName = expectKind(Kind.IDENT, "RPC name").text
                    expectSymbol("(")
                    val clientStreaming = if (current.text == "stream") { advance(); true } else false
                    val request = parseDottedName(allowLeadingDot = true)
                    expectSymbol(")")
                    expectKeyword("returns")
                    expectSymbol("(")
                    val serverStreaming = if (current.text == "stream") { advance(); true } else false
                    val response = parseDottedName(allowLeadingDot = true)
                    expectSymbol(")")
                    if (isSymbol("{")) {
                        advance()
                        while (!isSymbol("}")) {
                            if (current.kind == Kind.EOF) fail("Unterminated RPC '$rpcName'.")
                            if (current.text == ";") { advance(); continue }
                            if (current.text == "option") { parseOption(); continue }
                            fail("Unexpected token '${current.text}' inside RPC '$rpcName'.")
                        }
                        expectSymbol("}")
                        if (isSymbol(";")) advance()
                    } else {
                        expectSymbol(";")
                    }
                    rpcs += ProtoRpc(rpcName, request, response, clientStreaming, serverStreaming)
                }
                else -> fail("Unexpected token '${current.text}' inside service '$name'.")
            }
        }
        expectSymbol("}")
        return ProtoService(name, rpcs)
    }

    // ---------- small grammar helpers ----------
    private data class FieldOptions(val jsonName: String? = null, val deprecated: Boolean = false)

    private fun parseFieldOptions(): FieldOptions {
        if (!isSymbol("[")) return FieldOptions()
        advance()
        var jsonName: String? = null
        var deprecated = false
        while (true) {
            val name = parseOptionName()
            expectSymbol("=")
            val value = parseConstant()
            if (name == "json_name") jsonName = value
            if (name == "deprecated") deprecated = value == "true"
            if (isSymbol(",")) { advance(); continue }
            break
        }
        expectSymbol("]")
        return FieldOptions(jsonName, deprecated)
    }

    private fun parseOption(): Pair<String, String> {
        expectKeyword2("option")
        val name = parseOptionName()
        expectSymbol("=")
        val value = parseConstant()
        expectSymbol(";")
        return name to value
    }

    private fun expectKeyword2(word: String) {
        if (current.text != word) fail("Expected '$word' but found '${current.text}'.")
        advance()
    }

    private fun parseOptionName(): String {
        val sb = StringBuilder()
        while (true) {
            if (isSymbol("(")) {
                advance()
                sb.append('(').append(parseDottedName())
                expectSymbol(")")
                sb.append(')')
            } else {
                sb.append(expectKind(Kind.IDENT, "option name").text)
            }
            if (isSymbol(".")) { advance(); sb.append('.') } else break
        }
        return sb.toString()
    }

    private fun parseConstant(): String {
        if (isSymbol("-") || isSymbol("+")) {
            val sign = current.text; advance()
            val t = current
            if (t.kind != Kind.NUMBER) fail("Expected a number after '$sign'.")
            advance()
            return sign + t.text
        }
        if (isSymbol("{")) {
            // Aggregate option value. Skip balanced braces; it does not affect generated code.
            var depth = 0
            do {
                if (current.kind == Kind.EOF) fail("Unterminated aggregate option value.")
                if (isSymbol("{")) depth++ else if (isSymbol("}")) depth--
                advance()
            } while (depth > 0)
            return "{...}"
        }
        return when (current.kind) {
            Kind.STRING -> { val t = unquote(current.text); advance(); t }
            Kind.NUMBER, Kind.IDENT -> { val t = current.text; advance(); t }
            else -> fail("Expected an option value but found '${current.text}'.")
        }
    }

    private fun skipStatement() {
        // reserved / extensions: consume everything up to the terminating ';'.
        var depth = 0
        while (current.kind != Kind.EOF) {
            if (isSymbol("{") || isSymbol("[") || isSymbol("(")) depth++
            if (isSymbol("}") || isSymbol("]") || isSymbol(")")) depth--
            if (isSymbol(";") && depth <= 0) { advance(); return }
            advance()
        }
        fail("Unterminated statement; expected ';'.")
    }

    private fun parseTypeRef(): ProtoType {
        val name = parseDottedName(allowLeadingDot = true)
        return ProtoType(name)
    }

    private fun parseDottedName(allowLeadingDot: Boolean = false): String {
        val sb = StringBuilder()
        if (allowLeadingDot && isSymbol(".")) { advance(); sb.append('.') }
        sb.append(expectKind(Kind.IDENT, "identifier").text)
        while (isSymbol(".")) {
            advance()
            sb.append('.').append(expectKind(Kind.IDENT, "identifier after '.'").text)
        }
        return sb.toString()
    }

    private fun parseFieldNumber(): Int {
        val token = current
        if (token.kind != Kind.NUMBER) fail("Expected a field number.")
        advance()
        val number = parseInteger(token.text) ?: failAt(token, "Invalid field number '${token.text}'.")
        if (number < 1 || number > 536_870_911) failAt(token, "Field number $number is out of range (1..536870911).")
        if (number in 19_000..19_999) failAt(token, "Field number $number is reserved for the protobuf implementation (19000..19999).")
        return number
    }

    private fun parseSignedNumber(): Int {
        val negative = if (isSymbol("-")) { advance(); true } else { if (isSymbol("+")) advance(); false }
        val token = current
        if (token.kind != Kind.NUMBER) fail("Expected an integer.")
        advance()
        val value = parseInteger(token.text) ?: failAt(token, "Invalid integer '${token.text}'.")
        return if (negative) -value else value
    }

    private fun parseInteger(text: String): Int? = try {
        if (text.startsWith("0x", ignoreCase = true)) text.substring(2).toLong(16).toInt() else text.toLong().toInt()
    } catch (_: Exception) { null }

    private fun validateUniqueNames(messages: List<ProtoMessage>, enums: List<ProtoEnum>, services: List<ProtoService>) {
        val topNames = mutableListOf<String>()
        fun checkMessage(m: ProtoMessage, prefix: String) {
            val fieldNumbers = HashMap<Int, String>()
            val fieldNames = HashSet<String>()
            for (f in m.fields) {
                if (!fieldNames.add(f.name)) fail("Message $prefix${m.name} has duplicate field name '${f.name}'.")
                fieldNumbers.put(f.number, f.name)?.let { fail("Message $prefix${m.name} reuses field number ${f.number} for '${it}' and '${f.name}'.") }
            }
            m.messages.forEach { checkMessage(it, "$prefix${m.name}.") }
        }
        for (m in messages) {
            if (!topNames.add(m.name)) fail("Duplicate top-level name '${m.name}'.")
            checkMessage(m, "")
        }
        for (e in enums) if (!topNames.add(e.name)) fail("Duplicate top-level name '${e.name}'.")
        for (s in services) if (!topNames.add(s.name)) fail("Duplicate top-level name '${s.name}'.")
    }

    // ---------- lexer ----------
    private fun advance() { current = readToken() }

    private fun peekText(): String = current.text
    private fun isSymbol(s: String): Boolean = current.kind == Kind.SYMBOL && current.text == s

    private fun expectSymbol(s: String) {
        if (!isSymbol(s)) fail("Expected '$s' but found '${describe(current)}'.")
        advance()
    }

    private fun expectKeyword(word: String) {
        if (current.kind != Kind.IDENT || current.text != word) fail("Expected '$word' but found '${describe(current)}'.")
        advance()
    }

    private fun expectKind(kind: Kind, what: String): Token {
        if (current.kind != kind) fail("Expected $what but found '${describe(current)}'.")
        val t = current
        advance()
        return t
    }

    private fun describe(t: Token): String = if (t.kind == Kind.EOF) "end of file" else t.text

    private fun fail(message: String): Nothing = throw ProtoParseException(current.line, current.col, message)

    private fun failAt(token: Token, message: String): Nothing = throw ProtoParseException(token.line, token.col, message)

    private fun unquote(raw: String): String {
        if (raw.length < 2) return raw
        val quote = raw.first()
        if (quote != '"' && quote != '\u0027') return raw
        val inner = raw.substring(1, raw.length - 1)
        val sb = StringBuilder(inner.length)
        var i = 0
        while (i < inner.length) {
            val c = inner[i]
            if (c == '\\' && i + 1 < inner.length) {
                i++
                when (val e = inner[i]) {
                    'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                    '\\' -> sb.append('\\'); '"' -> sb.append('"'); '\'' -> sb.append('\'')
                    else -> sb.append(e)
                }
            } else sb.append(c)
            i++
        }
        return sb.toString()
    }

    private fun readToken(): Token {
        while (pos < source.length) {
            val ch = source[pos]
            if (ch == '\n') { pos++; line++; col = 1; continue }
            if (ch == ' ' || ch == '\t' || ch == '\r') { pos++; col++; continue }
            if (ch == '/' && pos + 1 < source.length && source[pos + 1] == '/') {
                while (pos < source.length && source[pos] != '\n') { pos++; col++ }
                continue
            }
            if (ch == '/' && pos + 1 < source.length && source[pos + 1] == '*') {
                val startLine = line; val startCol = col
                pos += 2; col += 2
                var closed = false
                while (pos + 1 < source.length) {
                    if (source[pos] == '*' && source[pos + 1] == '/') { pos += 2; col += 2; closed = true; break }
                    if (source[pos] == '\n') { pos++; line++; col = 1 } else { pos++; col++ }
                }
                if (!closed) throw ProtoParseException(startLine, startCol, "Unterminated block comment.")
                continue
            }
            break
        }
        if (pos >= source.length) return Token(Kind.EOF, "", line, col)
        val startLine = line
        val startCol = col
        val ch = source[pos]
        if (ch.isLetter() || ch == '_') {
            val start = pos
            while (pos < source.length && (source[pos].isLetterOrDigit() || source[pos] == '_')) { pos++; col++ }
            return Token(Kind.IDENT, source.substring(start, pos), startLine, startCol)
        }
        if (ch.isDigit()) {
            val start = pos
            if (ch == '0' && pos + 1 < source.length && (source[pos + 1] == 'x' || source[pos + 1] == 'X')) {
                pos += 2; col += 2
                while (pos < source.length && (source[pos].isDigit() || source[pos].lowercaseChar() in 'a'..'f')) { pos++; col++ }
            } else {
                while (pos < source.length && (source[pos].isDigit() || source[pos] == '.')) { pos++; col++ }
            }
            return Token(Kind.NUMBER, source.substring(start, pos), startLine, startCol)
        }
        if (ch == '"' || ch == '\'') {
            val quote = ch
            val start = pos
            pos++; col++
            var closed = false
            while (pos < source.length) {
                val c = source[pos]
                if (c == '\\' && pos + 1 < source.length) { pos += 2; col += 2; continue }
                if (c == '\n') break
                pos++; col++
                if (c == quote) { closed = true; break }
            }
            if (!closed) throw ProtoParseException(startLine, startCol, "Unterminated string literal.")
            return Token(Kind.STRING, source.substring(start, pos), startLine, startCol)
        }
        if (ch in "{}[]()<>;=,.:+-") {
            pos++; col++
            return Token(Kind.SYMBOL, ch.toString(), startLine, startCol)
        }
        throw ProtoParseException(startLine, startCol, "Unexpected character '$ch'.")
    }
}

object ProtoParserFacade {
    fun parse(source: String, sourceName: String = "schema.proto"): ProtoSchema =
        ProtoParser(source, sourceName).parse()

    fun tryParse(source: String, sourceName: String = "schema.proto"): Result<ProtoSchema> =
        runCatching { parse(source, sourceName) }
}
