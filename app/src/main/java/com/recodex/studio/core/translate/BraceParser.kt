package com.recodex.studio.core.translate

/**
 * Brace-language parser for the supported translation subset of Kotlin, Java, C++ and JavaScript.
 * Unsupported constructs are skipped and reported in [Diagnostics.unsupported]; the parser never
 * invents semantics for them.
 */
internal class BraceLanguageParser(
    private val lang: SourceLanguage,
    private val tokens: List<RTok>,
    private val diag: Diagnostics,
) {
    private var pos = 0
    private val controlKeywords = setOf("if", "for", "while", "switch", "catch", "return", "new", "sizeof", "print", "println", "function")

    private fun eof(): Boolean = pos >= tokens.size
    private fun peek(offset: Int = 0): RTok? = tokens.getOrNull(pos + offset)
    private fun isSym(s: String, offset: Int = 0): Boolean = peek(offset)?.isSym(s) == true
    private fun isId(s: String, offset: Int = 0): Boolean = peek(offset)?.isId(s) == true
    private fun advance(): RTok? = if (eof()) null else tokens[pos++]

    fun parse(): Program {
        val functions = mutableListOf<Function>()
        val topLevel = mutableListOf<Stmt>()
        while (!eof()) {
            if (isSym(";")) { advance(); continue }
            val mods = collectLeadingModifiersAndAnnotations()
            if (eof()) break
            val word = peek()?.text ?: break
            if (peek()?.kind == RTokKind.IDENT && word in setOf("class", "interface", "enum", "struct", "object", "trait", "record", "union")) {
                if (word == "class" || word == "object") {
                    diag.unsupported("Classes and objects are not translated as types (found '$word'). The wrapper is dropped and its methods are translated as plain functions.")
                    val className = peek(1)?.takeIf { it.kind == RTokKind.IDENT }?.text
                    advance()
                    functions += parseClassBody(className)
                } else {
                    diag.unsupported("Interfaces, enums, structs and unions are not translated (found '$word').")
                    skipDeclaration()
                }
                continue
            }
            if (peek()?.kind == RTokKind.IDENT && word in setOf("import", "package", "using", "namespace", "typedef", "template", "typealias")) {
                diag.unsupported("Imports, packages, namespaces and type aliases are not translated.")
                if (word == "namespace" || word == "template") { skipToBlockEndOrSemicolon() } else skipToSemicolon()
                continue
            }
            if (lang == SourceLanguage.KOTLIN && isId("fun")) {
                functions += parseKotlinFunction(mods)
                continue
            }
            if (lang == SourceLanguage.JAVASCRIPT && isId("function")) {
                parseJsFunction()?.let { functions += it }
                continue
            }
            if (isId("async") && peek(1)?.isId("function") == true) {
                advance()
                diag.unsupported("Async functions are translated as regular functions.")
                parseJsFunction()?.let { functions += it }
                continue
            }
            val before = pos
            val fn = tryParseCFunction(mods)
            if (fn != null) {
                if (fn !== SKIP_FUNCTION) functions += fn
                continue
            }
            if (pos != before) continue
            topLevel += parseStatement()
        }
        return Program(functions, topLevel, diag.notes, diag.unsupported)
    }

    /**
     * Parses the body of a class so its methods can be translated as plain functions.
     * Fields, constructors and initializers are skipped and reported as unsupported.
     */
    private fun parseClassBody(className: String?): List<Function> {
        val out = mutableListOf<Function>()
        // Skip the class header up to the opening brace (or a terminating semicolon).
        var angle = 0
        var paren = 0
        var foundBody = false
        while (!eof()) {
            val t = peek()!!
            if (t.isSym("<")) angle++
            if (t.isSym(">") && angle > 0) angle--
            if (t.isSym("(")) paren++
            if (t.isSym(")") && paren > 0) paren--
            if (angle == 0 && paren == 0) {
                if (t.isSym("{")) { advance(); foundBody = true; break }
                if (t.isSym(";")) { advance(); return out }
            }
            advance()
        }
        if (!foundBody) return out
        while (!eof() && !isSym("}")) {
            if (isSym(";")) { advance(); continue }
            val mods = collectLeadingModifiersAndAnnotations()
            if (eof()) break
            if (isSym("}")) break
            // Access labels such as "public:" in C++ classes.
            if (peek()?.kind == RTokKind.IDENT && peek(1)?.isSym(":") == true && peek()!!.text in setOf("public", "private", "protected")) {
                advance(); advance(); continue
            }
            val word = peek()?.text ?: break
            if (peek()?.kind == RTokKind.IDENT && word in setOf("class", "interface", "enum", "struct", "object", "trait", "record", "union")) {
                diag.unsupported("Nested types are not translated (found '$word').")
                skipDeclaration()
                continue
            }
            if (peek()?.kind == RTokKind.IDENT && word in setOf("import", "package", "using", "typedef", "template", "typealias")) {
                diag.unsupported("Imports, packages, namespaces and type aliases are not translated.")
                skipToBlockEndOrSemicolon()
                continue
            }
            if (lang == SourceLanguage.KOTLIN && isId("fun")) {
                out += parseKotlinFunction(mods)
                continue
            }
            // Constructors: ClassName(...) { ... } / constructor(...) { ... }
            if (peek()?.kind == RTokKind.IDENT && (word == "constructor" || (className != null && word == className)) && peek(1)?.isSym("(") == true) {
                diag.unsupported("Constructors are not translated (constructor '$word').")
                advance()
                skipBalanced("(", ")")
                while (!eof() && !isSym("{") && !isSym(";") && !isSym("}")) advance()
                if (isSym("{")) skipBalancedBraces()
                if (isSym(";")) advance()
                continue
            }
            if (lang == SourceLanguage.JAVASCRIPT && isId("function")) {
                parseJsFunction()?.let { out += it }
                continue
            }
            val before = pos
            val fn = tryParseCFunction(mods)
            if (fn != null) {
                if (fn !== SKIP_FUNCTION) out += fn
                continue
            }
            if (pos != before) continue
            diag.unsupported("Class fields and initializers are not translated (near '$word').")
            skipClassMember()
        }
        if (isSym("}")) advance()
        if (isSym(";")) advance()
        return out
    }

    /** Skips a field or initializer inside a class body without consuming the class closing brace. */
    private fun skipClassMember() {
        var angle = 0
        while (!eof()) {
            val t = peek()!!
            if (t.isSym("<")) angle++
            if (t.isSym(">") && angle > 0) angle--
            if (angle == 0) {
                if (t.isSym("{")) { skipBalancedBraces(); if (isSym(";")) advance(); return }
                if (t.isSym(";")) { advance(); return }
                if (t.isSym("}")) return
            }
            advance()
        }
    }

    private fun collectLeadingModifiersAndAnnotations(): List<String> {
        val mods = mutableListOf<String>()
        while (!eof()) {
            val t = peek()!!
            if (t.isSym("@")) {
                diag.note("Annotations and attributes are ignored.")
                advance()
                while (!eof() && (peek()!!.kind == RTokKind.IDENT || isSym("."))) advance()
                if (isSym("(")) skipBalanced("(", ")")
                continue
            }
            if (t.isSym("[") && isSym("[", 1)) {
                diag.note("Attributes are ignored.")
                advance(); advance()
                var depth = 2
                while (!eof() && depth > 0) {
                    if (isSym("[")) depth++
                    if (isSym("]")) depth--
                    advance()
                }
                continue
            }
            if (t.kind == RTokKind.IDENT && t.text in MODIFIERS) {
                mods += t.text
                advance()
                continue
            }
            break
        }
        if ("async" in mods) diag.unsupported("Async functions are translated as regular functions.")
        if ("suspend" in mods) diag.unsupported("suspend functions are translated as regular functions.")
        if ("template" in mods) diag.unsupported("Templates/generics on functions are not translated.")
        return mods
    }

    private fun parseKotlinFunction(mods: List<String>): Function {
        advance() // fun
        // Generic parameters: fun <T> name(...)
        if (isSym("<")) skipBalanced("<", ">")
        // Collect tokens before the first top-level '('; the last identifier is the function name.
        val sigTokens = mutableListOf<RTok>()
        while (!eof() && !isSym("(")) {
            if (isSym("{")) break
            sigTokens += advance()!!
        }
        val nameIdx = sigTokens.indexOfLast { it.kind == RTokKind.IDENT }
        if (nameIdx < 0 || !isSym("(")) {
            diag.unsupported("Malformed Kotlin function declaration; skipped.")
            skipToSemicolonOrBlock()
            return Function("unknown", emptyList(), null, emptyList())
        }
        val name = sigTokens[nameIdx].text
        if (nameIdx > 1 && sigTokens.getOrNull(nameIdx - 1)?.isSym(".") == true) {
            diag.unsupported("Extension functions are not translated (receiver type of '$name' was dropped).")
        }
        val paramTokens = collectBalanced("(", ")")
        val params = parseParams(paramTokens, SourceLanguage.KOTLIN)
        var returnType: TypeRef? = TypeRef(TypeBase.VOID)
        var body: List<Stmt> = emptyList()
        if (isSym(":")) {
            advance()
            val typeTokens = mutableListOf<RTok>()
            while (!eof() && !isSym("{") && !isSym("=")) typeTokens += advance()!!
            returnType = TypeNames.parse(typeTokens.joinToString(" ") { it.text }) ?: TypeRef.UNKNOWN
        }
        if (isSym("=")) {
            advance()
            val exprTokens = mutableListOf<RTok>()
            var depth = 0
            while (!eof()) {
                val t = peek()!!
                if (t.isSym(";") && depth == 0) { advance(); break }
                if (depth == 0 && t.isSym("}")) break
                if (t.isSym("(") || t.isSym("[") || t.isSym("{")) depth++
                if (t.isSym(")") || t.isSym("]") || t.isSym("}")) depth--
                exprTokens += advance()!!
            }
            body = listOf(Stmt.Return(ExprNormalizer.normalize(exprTokens, lang, diag)))
        } else if (isSym("{")) {
            body = parseBlock()
        } else {
            diag.unsupported("Function '$name' has no body; generated as an empty function.")
        }
        return Function(name, params, returnType, body)
    }

    private fun parseJsFunction(): Function? {
        advance() // function
        val nameTok = peek()
        if (nameTok?.kind != RTokKind.IDENT) {
            diag.unsupported("Anonymous functions are not translated.")
            skipToSemicolonOrBlock()
            return null
        }
        advance()
        if (!isSym("(")) { diag.unsupported("Malformed function '$nameTok.text'; skipped."); skipToSemicolonOrBlock(); return null }
        val paramTokens = collectBalanced("(", ")")
        val params = parseParams(paramTokens, SourceLanguage.JAVASCRIPT)
        val body = if (isSym("{")) parseBlock() else emptyList()
        return Function(nameTok.text, params, null, body)
    }

    private object SkipMarker

    private val SKIP_FUNCTION: Function = Function("", emptyList(), null, emptyList())

    /**
     * Detects `Type name(params) { ... }` in Java/C++ and `name(params) { ... }` in JavaScript.
     * Returns null when the current tokens are not a function, SKIP_FUNCTION for a prototype, or
     * null after consuming an unsupported declaration.
     */
    private fun tryParseCFunction(mods: List<String>): Function? {
        if (eof()) return null
        @Suppress("UNUSED_VARIABLE") val unusedMods = mods
        // Find the first top-level '(' before any of ; = { }
        var i = pos
        var angle = 0
        var bracket = 0
        while (i < tokens.size) {
            val t = tokens[i]
            if (t.isSym("<")) angle++
            if (t.isSym(">") && angle > 0) angle--
            if (t.isSym("[")) bracket++
            if (t.isSym("]") && bracket > 0) bracket--
            if (angle == 0 && bracket == 0) {
                if (t.isSym(";") || t.isSym("=") || t.isSym("{") || t.isSym("}")) return null
                if (t.isSym("(")) break
            }
            i++
        }
        if (i >= tokens.size) return null
        val openIdx = i
        if (openIdx == pos) return null
        val nameIdx = openIdx - 1
        val nameTok = tokens.getOrNull(nameIdx) ?: return null
        if (nameTok.kind != RTokKind.IDENT || nameTok.text in controlKeywords) return null
        // Matching close paren
        var depth = 0
        var closeIdx = -1
        for (j in openIdx until tokens.size) {
            if (tokens[j].isSym("(")) depth++
            if (tokens[j].isSym(")")) { depth--; if (depth == 0) { closeIdx = j; break } }
        }
        if (closeIdx < 0) return null
        val after = tokens.getOrNull(closeIdx + 1)
        val typeTokens = tokens.subList(pos, nameIdx)
        if (lang == SourceLanguage.JAVASCRIPT) {
            if (typeTokens.isNotEmpty()) return null // e.g. arrow assignment or calls
        } else {
            if (after?.isSym("{") != true && after?.isSym(";") != true) return null
            if (typeTokens.isEmpty() && lang != SourceLanguage.JAVASCRIPT) {
                // A bare `foo() {}` is not valid Java/C++; treat as a statement.
                return null
            }
        }
        if (after == null) return null
        if (after.isSym(";")) {
            // C/C++ prototype; skip it.
            pos = closeIdx + 2
            return SKIP_FUNCTION
        }
        if (!after.isSym("{")) return null
        val paramTokens = tokens.subList(openIdx + 1, closeIdx)
        val params = parseParams(paramTokens, lang)
        var returnType: TypeRef? = null
        if (lang != SourceLanguage.JAVASCRIPT && typeTokens.isNotEmpty()) {
            val rawType = typeTokens.joinToString(" ") { it.text }
            returnType = TypeNames.parse(rawType) ?: TypeRef.UNKNOWN
            if (TypeNames.parse(rawType) == null) diag.note("Type '$rawType' is not recognized; it was treated as a dynamic type.")
            if (rawType.contains("*") && !rawType.contains("char")) diag.unsupported("Pointer types are simplified to values.")
        }
        pos = closeIdx + 1
        val body = parseBlock()
        return Function(nameTok.text, params, returnType, body)
    }

    private fun parseParams(tokens: List<RTok>, lang: SourceLanguage): List<Param> {
        val parts = splitRawTopLevel(tokens, ",")
        val out = mutableListOf<Param>()
        for (raw in parts) {
            var part = raw.filterNot { it.isSym("@") }.toMutableList()
            // Strip annotations inside Java/Kotlin params: @NonNull String s
            while (part.isNotEmpty() && part.first().isSym("@")) {
                part.removeAt(0)
                while (part.isNotEmpty() && (part.first().kind == RTokKind.IDENT || part.first().isSym("."))) part.removeAt(0)
                if (part.isNotEmpty() && part.first().isSym("(")) { removeBalancedRaw(part, "(", ")") { false } }
            }
            if (part.isEmpty()) continue
            // Cut off default value at top-level '='
            val eq = findRawTopLevel(part, "=")
            if (eq >= 0) {
                diag.unsupported("Default parameter values are dropped.")
                part = part.subList(0, eq).toMutableList()
            }
            when (lang) {
                SourceLanguage.KOTLIN -> {
                    // name : Type
                    val colon = findRawTopLevel(part, ":")
                    val name = part.firstOrNull { it.kind == RTokKind.IDENT }?.text ?: continue
                    if (colon < 0) {
                        diag.unsupported("Untyped Kotlin parameter '$name' was treated as a dynamic type.")
                        out += Param(name, null)
                    } else {
                        val typeText = part.subList(colon + 1, part.size).joinToString(" ") { it.text }
                        out += Param(name, TypeNames.parse(typeText) ?: TypeRef.UNKNOWN)
                    }
                }
                SourceLanguage.JAVASCRIPT -> {
                    val spread = part.firstOrNull()?.isSym("...") == true || part.any { it.text == "..." }
                    val name = part.firstOrNull { it.kind == RTokKind.IDENT }?.text ?: continue
                    if (spread) diag.unsupported("Rest parameters are not translated.")
                    if (part.any { it.isSym("{") || it.isSym("[") }) diag.unsupported("Destructured parameters are not translated.")
                    out += Param(name, null)
                }
                SourceLanguage.JAVA, SourceLanguage.CPP -> {
                    val cleaned = part.filterNot { it.isId("final") || it.isId("const") }.toMutableList()
                    if (cleaned.any { it.isId("varargs") || it.isSym("...") }) {
                        diag.unsupported("Varargs parameters are translated as list parameters.")
                    }
                    // Trailing [] after the name: `int a[]`
                    var trailingArray = false
                    while (cleaned.size >= 3 && cleaned.last().isSym("]") && cleaned[cleaned.size - 2].isSym("[")) {
                        cleaned.removeAt(cleaned.size - 1); cleaned.removeAt(cleaned.size - 1)
                        trailingArray = true
                    }
                    val nameIdx = cleaned.indexOfLast { it.kind == RTokKind.IDENT }
                    if (nameIdx <= 0) {
                        diag.unsupported("Unsupported parameter form '${part.joinToString(" ") { it.text }}' was skipped.")
                        continue
                    }
                    val name = cleaned[nameIdx].text
                    val typeToks = cleaned.subList(0, nameIdx).toMutableList()
                    if (trailingArray) { typeToks += RTok(RTokKind.SYMBOL, "["); typeToks += RTok(RTokKind.SYMBOL, "]") }
                    if (typeToks.any { it.isSym("*") && !typeToks.joinToString("") { t -> t.text }.contains("char*") }) {
                        diag.unsupported("Pointer parameters are simplified to value parameters.")
                    }
                    val typeText = typeToks.joinToString(" ") { it.text }
                    out += Param(name, TypeNames.parse(typeText) ?: TypeRef.UNKNOWN)
                }
                else -> {}
            }
        }
        return out
    }

    // ------------------------------------------------------------------ statements
    private fun parseBlock(): List<Stmt> {
        if (!isSym("{")) {
            diag.unsupported("Expected a '{' block; continued with the next statement.")
            return emptyList()
        }
        advance()
        val body = mutableListOf<Stmt>()
        while (!eof() && !isSym("}")) {
            if (isSym(";")) { advance(); continue }
            body += parseStatement()
        }
        if (isSym("}")) advance() else diag.unsupported("Unbalanced '{' block; recovered at end of input.")
        return body
    }

    private fun parseBody(): List<Stmt> {
        if (isSym("{")) return parseBlock()
        if (eof()) return emptyList()
        return parseStatement()
    }

    private fun parseStatement(): List<Stmt> {
        if (eof()) return emptyList()
        val t = peek()!!
        if (t.isSym("@")) {
            collectLeadingModifiersAndAnnotations()
            return if (eof()) emptyList() else parseStatement()
        }
        if (t.isSym("{")) return listOf(Stmt.Block(parseBlock()))
        if (t.isSym(";")) { advance(); return emptyList() }
        if (t.kind == RTokKind.IDENT) {
            when (t.text) {
                "if" -> return listOfNotNull(parseIf())
                "while" -> return listOfNotNull(parseWhile())
                "for" -> return listOfNotNull(parseFor())
                "return" -> {
                    advance()
                    val rest = collectSimpleTokens()
                    val expr = if (rest.tokens.isEmpty()) null else ExprNormalizer.normalize(rest.tokens, lang, diag)
                    return listOf(Stmt.Return(expr))
                }
                "break" -> { advance(); consumeOptionalSemicolon(); return listOf(Stmt.Break) }
                "continue" -> { advance(); consumeOptionalSemicolon(); return listOf(Stmt.Continue) }
                "switch", "when", "match" -> {
                    diag.unsupported("'${t.text}' blocks are not translated.")
                    skipControlConstruct()
                    return emptyList()
                }
                "do" -> {
                    diag.unsupported("do-while loops are not translated.")
                    skipControlConstruct()
                    return emptyList()
                }
                "try" -> {
                    diag.unsupported("Exception handling (try/catch/finally) is not translated.")
                    skipTryConstruct()
                    return emptyList()
                }
                "throw" -> {
                    diag.unsupported("throw statements are not translated.")
                    skipToSemicolonOrBlock()
                    return emptyList()
                }
                "synchronized" -> {
                    diag.unsupported("synchronized blocks are not translated.")
                    skipControlConstruct()
                    return emptyList()
                }
                "else" -> {
                    diag.unsupported("Unexpected else without a matching if was skipped.")
                    advance()
                    return parseStatement()
                }
            }
        }
        return parseSimpleStatement()
    }

    private fun parseIf(): Stmt.If? {
        advance() // if
        if (!isSym("(")) { diag.unsupported("Malformed if condition; statement skipped."); skipToSemicolonOrBlock(); return null }
        val cond = ExprNormalizer.normalize(collectBalanced("(", ")"), lang, diag)
        val thenBody = parseBody()
        var elseBody: List<Stmt> = emptyList()
        if (isId("else")) {
            advance()
            elseBody = if (isId("if")) listOfNotNull(parseIf()) else parseBody()
        }
        return Stmt.If(cond, thenBody, elseBody)
    }

    private fun parseWhile(): Stmt.While? {
        advance() // while
        if (!isSym("(")) { diag.unsupported("Malformed while condition; statement skipped."); skipToSemicolonOrBlock(); return null }
        val cond = ExprNormalizer.normalize(collectBalanced("(", ")"), lang, diag)
        return Stmt.While(cond, parseBody())
    }

    private fun parseFor(): Stmt? {
        advance() // for
        if (!isSym("(")) { diag.unsupported("Malformed for loop; statement skipped."); skipToSemicolonOrBlock(); return null }
        val header = collectBalanced("(", ")")
        val stmt = parseForHeader(header)
        val body = parseBody()
        return when (stmt) {
            is Stmt.ForRange -> stmt.copy(body = body)
            is Stmt.ForEach -> stmt.copy(body = body)
            else -> {
                if (stmt == null) diag.unsupported("This for-loop form is not supported; the loop was skipped.")
                null
            }
        }
    }

    private fun parseForHeader(h: List<RTok>): Stmt? {
        if (h.isEmpty()) return null
        val semi1 = findRawTopLevel(h, ";")
        if (semi1 >= 0) {
            val semi2 = findRawTopLevel(h, ";", semi1 + 1)
            if (semi2 < 0) return null
            val init = h.subList(0, semi1)
            val cond = h.subList(semi1 + 1, semi2)
            val update = h.subList(semi2 + 1, h.size)
            // init: [type] name = start
            val eq = findRawTopLevel(init, "=")
            if (eq <= 0) return null
            val initLeft = init.subList(0, eq)
            val varName = initLeft.lastOrNull()?.takeIf { it.kind == RTokKind.IDENT }?.text ?: return null
            val start = ExprNormalizer.normalize(init.subList(eq + 1, init.size), lang, diag)
            // cond: name op end
            val opIdx = cond.indexOfFirst { it.kind == RTokKind.SYMBOL && it.text in setOf("<", "<=", ">", ">=") }
            if (opIdx <= 0) return null
            if (cond.getOrNull(opIdx - 1)?.text != varName) return null
            val op = cond[opIdx].text
            val end = ExprNormalizer.normalize(cond.subList(opIdx + 1, cond.size), lang, diag)
            if (cond.subList(0, opIdx - 1).isNotEmpty()) return null
            // update: i++ | ++i | i-- | --i | i += step | i -= step
            val upd = update.map { it.text }
            var descending = false
            var step: Expr
            if (upd.size == 2 && upd[1] == "++" && upd[0] == varName) { step = Expr(listOf(ETok.Num("1"))) }
            else if (upd.size == 2 && upd[0] == "++" && upd[1] == varName) { step = Expr(listOf(ETok.Num("1"))) }
            else if (upd.size == 2 && upd[1] == "--" && upd[0] == varName) { descending = true; step = Expr(listOf(ETok.Num("1"))) }
            else if (upd.size == 2 && upd[0] == "--" && upd[1] == varName) { descending = true; step = Expr(listOf(ETok.Num("1"))) }
            else if (update.firstOrNull()?.text == varName && update.getOrNull(1)?.text in setOf("+=", "-=")) {
                descending = update[1].text == "-="
                step = ExprNormalizer.normalize(update.subList(2, update.size), lang, diag)
            } else return null
            val positiveOp = op == "<" || op == "<="
            if (positiveOp == descending) return null
            return Stmt.ForRange(varName, start, end, op, step, descending, emptyList())
        }
        // for-each / range forms
        val sepIdx = findRawTopLevelAny(h, setOf("in", "of", ":"))
        if (sepIdx < 0) return null
        val sep = h[sepIdx].text
        if (lang == SourceLanguage.JAVASCRIPT && sep == "in") {
            diag.unsupported("JavaScript for...in iterates object keys and is not translated.")
            return null
        }
        if (lang == SourceLanguage.CPP && sep == ":") {
            // C++ range-for with "auto&": fine
        }
        val prefix = h.subList(0, sepIdx)
        val varName = prefix.lastOrNull { it.kind == RTokKind.IDENT && it.text !in setOf("let", "const", "var", "final", "auto", "int", "long", "double", "float", "bool", "char", "String", "string") }?.text
            ?: prefix.lastOrNull()?.takeIf { it.kind == RTokKind.IDENT }?.text
            ?: return null
        val suffix = h.subList(sepIdx + 1, h.size)
        if (lang == SourceLanguage.KOTLIN && sep == "in") {
            // range forms: start .. end [step s], start until end [step s], start downTo end [step s]
            val stepIdx = findRawTopLevelId(suffix, "step")
            val rangePart = if (stepIdx >= 0) suffix.subList(0, stepIdx) else suffix
            val stepExpr = if (stepIdx >= 0) ExprNormalizer.normalize(suffix.subList(stepIdx + 1, suffix.size), lang, diag) else Expr(listOf(ETok.Num("1")))
            val opIdx = findRawTopLevelAny(rangePart, setOf("..", "until", "downTo"))
            if (opIdx >= 0) {
                val opText = rangePart[opIdx].text
                val start = ExprNormalizer.normalize(rangePart.subList(0, opIdx), lang, diag)
                val end = ExprNormalizer.normalize(rangePart.subList(opIdx + 1, rangePart.size), lang, diag)
                return when (opText) {
                    ".." -> Stmt.ForRange(varName, start, end, "<=", stepExpr, false, emptyList())
                    "until" -> Stmt.ForRange(varName, start, end, "<", stepExpr, false, emptyList())
                    else -> Stmt.ForRange(varName, start, end, ">=", stepExpr, true, emptyList())
                }
            }
        }
        val collection = ExprNormalizer.normalize(suffix, lang, diag)
        return Stmt.ForEach(varName, collection, emptyList())
    }

    private data class Simple(val tokens: List<RTok>, val terminated: Boolean)

    private fun collectSimpleTokens(): Simple {
        val out = mutableListOf<RTok>()
        var depth = 0
        val newlineSensitive = lang == SourceLanguage.KOTLIN || lang == SourceLanguage.JAVASCRIPT
        val continuingSymbols = setOf(
            "=", "+", "-", "*", "/", "%", "==", "!=", "<", ">", "<=", ">=", "&&", "||", ".", ",",
            ":", "(", "[", "->", "=>", "?", "+=", "-=", "*=", "/=", "%=",
        )
        while (!eof()) {
            val t = peek()!!
            // Kotlin and JavaScript end statements at a newline when brackets are balanced and the
            // previous token does not require a continuation.
            if (newlineSensitive && out.isNotEmpty() && depth == 0) {
                val prev = out.last()
                val prevContinues = prev.kind == RTokKind.SYMBOL && prev.text in continuingSymbols
                if (t.line > prev.line && !prevContinues) break
            }
            if (t.isSym("(") || t.isSym("[") || t.isSym("{")) depth++
            if (t.isSym(")") || t.isSym("]") || t.isSym("}")) {
                if (depth == 0) break
                depth--
            }
            if (t.isSym(";") && depth == 0) { advance(); return Simple(out, true) }
            out += advance()!!
        }
        if (eof() && out.isNotEmpty()) diag.note("A statement near line ${out.first().line} has no ';'. Semicolons are required for this source language.")
        return Simple(out, false)
    }

    private fun consumeOptionalSemicolon() {
        if (isSym(";")) advance()
    }

    private fun parseSimpleStatement(): List<Stmt> {
        val simple = collectSimpleTokens()
        val toks = simple.tokens
        if (toks.isEmpty()) return emptyList()
        // Print forms
        printFromTokens(toks)?.let { return listOf(it) }
        if (toks.first().text in setOf("printf") || (toks.size > 2 && toks[0].text == "System" && toks.take(4).any { it.text == "printf" })) {
            diag.unsupported("printf-style formatted output is not translated.")
            return emptyList()
        }
        // Kotlin val / var
        if (toks.first().isId("val") || toks.first().isId("var")) {
            val mutable = toks.first().isId("var")
            val rest = toks.drop(1)
            if (rest.firstOrNull()?.isSym("(") == true) {
                diag.unsupported("Destructuring declarations are not translated.")
                return emptyList()
            }
            val name = rest.firstOrNull()?.takeIf { it.kind == RTokKind.IDENT }?.text ?: return emptyList()
            val afterName = rest.drop(1)
            val colon = findRawTopLevel(afterName, ":")
            val eq = findRawTopLevel(afterName, "=")
            var type: TypeRef? = null
            if (colon >= 0) {
                val end = if (eq >= 0) eq else afterName.size
                if (end > colon + 1) type = TypeNames.parse(afterName.subList(colon + 1, end).joinToString(" ") { it.text })
            }
            var init: Expr? = null
            if (eq >= 0) {
                val rhs = afterName.subList(eq + 1, afterName.size)
                if (rhs.isEmpty()) { diag.unsupported("Variable '$name' has an empty initializer; skipped."); return emptyList() }
                init = normalizeInit(rhs)
                if (type == null || type!!.base == TypeBase.UNKNOWN) {
                    val inferred = TypeNames.inferLiteralType(init)
                    if (inferred != null) type = inferred
                }
            }
            if (init == null && (type == null || type.base == TypeBase.UNKNOWN)) {
                diag.unsupported("Variable '$name' has no type or initializer and cannot be translated safely.")
                return emptyList()
            }
            return listOf(Stmt.VarDecl(name, type, mutable, init))
        }
        // JS let / const / var
        if (lang == SourceLanguage.JAVASCRIPT && toks.first().text in setOf("let", "const", "var")) {
            val mutable = toks.first().text != "const"
            val rest = toks.drop(1)
            val parts = splitRawTopLevel(rest, ",")
            val decls = mutableListOf<Stmt>()
            for (p in parts) {
                if (p.isEmpty()) continue
                val name = p.firstOrNull()?.takeIf { it.kind == RTokKind.IDENT }?.text
                if (name == null) { diag.unsupported("Unsupported variable declaration was skipped."); continue }
                if (p.getOrNull(1)?.isSym(":") == true) diag.unsupported("TypeScript-style type annotations are not translated.")
                val eq = findRawTopLevel(p, "=")
                val init = if (eq >= 0) normalizeInit(p.subList(eq + 1, p.size)) else null
                val inferred = TypeNames.inferLiteralType(init)
                decls += Stmt.VarDecl(name, inferred, mutable, init)
            }
            return if (decls.size == 1) decls else listOf(Stmt.Block(decls))
        }
        // Java / C++ variable declarations (before generic assignment detection)
        if (lang == SourceLanguage.JAVA || lang == SourceLanguage.CPP) {
            parseJavaCppVarDecl(toks)?.let { return it }
        }
        // Increment / decrement statements
        val incDec = parseIncDec(toks)
        if (incDec != null) return listOf(incDec)
        // Assignment
        val assignIdx = findAssignmentOp(toks)
        if (assignIdx > 0) {
            val op = toks[assignIdx].text
            val lhsTokens = toks.subList(0, assignIdx)
            val rhsTokens = toks.subList(assignIdx + 1, toks.size)
            if (rhsTokens.isEmpty()) { diag.unsupported("Assignment without a right-hand side was skipped."); return emptyList() }
            val lhs = ExprNormalizer.normalize(lhsTokens, lang, diag)
            val rhs = normalizeInit(rhsTokens)
            return listOf(Stmt.Assign(lhs, op, rhs))
        }
        // Expression statement
        return listOf(Stmt.ExprStmt(ExprNormalizer.normalize(toks, lang, diag)))
    }

    /** Normalizes an initializer; `{a, b}` brace initializers become shared list literals. */
    private fun normalizeInit(tokens: List<RTok>): Expr {
        if (tokens.size >= 2 && tokens.first().isSym("{") && tokens.last().isSym("}")) {
            val inner = tokens.subList(1, tokens.size - 1)
            val expr = ExprNormalizer.normalize(inner, lang, diag)
            return Expr(listOf(ETok.Sym("[")) + expr.tokens + listOf(ETok.Sym("]")))
        }
        return ExprNormalizer.normalize(tokens, lang, diag)
    }

    private fun parseJavaCppVarDecl(toks: List<RTok>): List<Stmt>? {
        val eq = findRawTopLevel(toks, "=")
        val lhs = if (eq >= 0) toks.subList(0, eq) else toks
        if (lhs.isEmpty()) return null
        // Name may be followed by [] (e.g. int a[] = {...})
        var work = lhs.toMutableList()
        var trailingArray = false
        while (work.size >= 3 && work.last().isSym("]") && work[work.size - 2].isSym("[")) {
            work.removeAt(work.size - 1); work.removeAt(work.size - 1)
            trailingArray = true
        }
        val nameTok = work.lastOrNull() ?: return null
        if (nameTok.kind != RTokKind.IDENT || nameTok.text in controlKeywords) return null
        val typeToks = work.dropLast(1)
        if (typeToks.isEmpty()) return null
        // The token before the name must not be a member-access dot (a.b = 1).
        if (typeToks.last().isSym(".")) return null
        // Type tokens must look like a type, not an expression.
        val allowedTypeSymbols = setOf("::", "<", ">", ",", "[", "]", "*", "&", "?", ".")
        if (typeToks.any { it.kind == RTokKind.NUMBER || it.kind == RTokKind.STRING }) return null
        if (typeToks.any { it.kind == RTokKind.SYMBOL && it.text !in allowedTypeSymbols }) return null
        if (typeToks.any { it.isSym("(") || it.isSym(")") || it.isSym("+") || it.isSym("-") || it.isSym("/") }) return null
        // C++ `std::cout <<` style statements start with known identifiers but have <<; rejected above (not allowed).
        // Reject keywords that indicate a statement, not a declaration.
        if (typeToks.size == 1 && typeToks[0].kind == RTokKind.IDENT && typeToks[0].text in setOf("return", "throw", "delete")) return null
        if (trailingArray) {
            typeToks.toMutableList().also { it += RTok(RTokKind.SYMBOL, "["); it += RTok(RTokKind.SYMBOL, "]") }
        }
        val typeTokens = (if (trailingArray) typeToks + listOf(RTok(RTokKind.SYMBOL, "["), RTok(RTokKind.SYMBOL, "]")) else typeToks)
        val rawType = typeTokens.joinToString(" ") { it.text }
        if (eq < 0) {
            // Declaration without initializer. Reject obvious expression statements like `foo bar` is fine.
            if (typeToks.size == 1 && typeToks[0].kind == RTokKind.IDENT && typeToks[0].text in setOf("break", "continue")) return null
        }
        val init = if (eq >= 0) {
            val rhs = toks.subList(eq + 1, toks.size)
            if (rhs.isEmpty()) { diag.unsupported("Variable '${nameTok.text}' has an empty initializer; skipped."); return emptyList() }
            normalizeInit(rhs)
        } else null
        var type = TypeNames.parse(rawType)
        if (type == null && typeToks.isNotEmpty()) {
            // Unknown declared class/struct type: treat as dynamic but keep going.
            diag.note("Type '$rawType' is not a primitive/list type; it was treated as dynamic.")
            type = TypeRef.UNKNOWN
        }
        if ((type == null || type.base == TypeBase.UNKNOWN) && init != null) {
            val inferred = TypeNames.inferLiteralType(init)
            if (inferred != null) type = inferred
        }
        if (typeToks.any { it.isId("const") || it.isId("constexpr") }) { /* immutable hint */ }
        return listOf(Stmt.VarDecl(nameTok.text, type ?: TypeRef.UNKNOWN, true, init))
    }

    private fun parseIncDec(toks: List<RTok>): Stmt.Assign? {
        if (toks.size == 2 && (toks[1].isSym("++") || toks[1].isSym("--")) && toks[0].kind == RTokKind.IDENT) {
            val op = if (toks[1].isSym("++")) "+=" else "-="
            return Stmt.Assign(Expr(listOf(ETok.Id(toks[0].text))), op, Expr(listOf(ETok.Num("1"))))
        }
        if (toks.size == 2 && (toks[0].isSym("++") || toks[0].isSym("--")) && toks[1].kind == RTokKind.IDENT) {
            val op = if (toks[0].isSym("++")) "+=" else "-="
            return Stmt.Assign(Expr(listOf(ETok.Id(toks[1].text))), op, Expr(listOf(ETok.Num("1"))))
        }
        return null
    }

    private fun printFromTokens(toks: List<RTok>): Stmt.Print? {
        fun argsInside(openIdx: Int): List<List<RTok>>? {
            if (toks.getOrNull(openIdx)?.isSym("(") != true) return null
            var depth = 0
            var close = -1
            for (i in openIdx until toks.size) {
                if (toks[i].isSym("(")) depth++
                if (toks[i].isSym(")")) { depth--; if (depth == 0) { close = i; break } }
            }
            if (close < 0 || close != toks.lastIndex) return null
            val inner = toks.subList(openIdx + 1, close)
            return if (inner.isEmpty()) emptyList() else splitRawTopLevel(inner, ",")
        }
        val texts = toks.map { it.text }
        // println(...) / print(...) (Kotlin style, also accepted elsewhere)
        if ((texts.firstOrNull() == "println" || texts.firstOrNull() == "print") && toks.getOrNull(1)?.isSym("(") == true) {
            val args = argsInside(1) ?: return null
            return Stmt.Print(args.filter { it.isNotEmpty() }.map { ExprNormalizer.normalize(it, lang, diag) }, newline = texts.first() == "println")
        }
        // System.out.println(...) / System.out.print(...)
        val javaPrint = when {
            texts.take(5) == listOf("System", ".", "out", ".", "println") -> true
            texts.take(5) == listOf("System", ".", "out", ".", "print") -> false
            else -> null
        }
        if (javaPrint != null) {
            val args = argsInside(5) ?: return null
            return Stmt.Print(args.filter { it.isNotEmpty() }.map { ExprNormalizer.normalize(it, lang, diag) }, newline = javaPrint)
        }
        // console.log(...)
        if (texts.take(3).joinToString(".") == "console.log" && toks.getOrNull(3)?.isSym("(") == true) {
            val args = argsInside(3) ?: return null
            return Stmt.Print(args.filter { it.isNotEmpty() }.map { ExprNormalizer.normalize(it, lang, diag) }, newline = true)
        }
        // std::cout << a << b << std::endl;  /  cout << ...
        var i = 0
        if (texts.take(3) == listOf("std", "::", "cout")) i = 3 else if (texts.firstOrNull() == "cout") i = 1 else return null
        if (toks.getOrNull(i)?.isSym("<<") != true) return null
        val rest = toks.subList(i + 1, toks.size)
        val parts = splitRawTopLevel(rest, "<<")
        val exprs = mutableListOf<Expr>()
        var newline = false
        for ((idx, part) in parts.withIndex()) {
            if (part.isEmpty()) continue
            val partText = part.joinToString("") { it.text }
            val isEndl = partText == "std::endl" || partText == "endl" || partText == "std::flush"
            val strExpr = if (part.size == 1 && part[0].kind == RTokKind.STRING) part[0].text else null
            if (isEndl) {
                if (partText != "std::flush") newline = true
                continue
            }
            if (idx == parts.lastIndex && strExpr == "\n") { newline = true; continue }
            // Ignore std::boolalpha / std::fixed manipulators
            if (partText.startsWith("std::boolalpha") || partText.startsWith("std::fixed")) continue
            exprs += ExprNormalizer.normalize(part, lang, diag)
        }
        return Stmt.Print(exprs, newline, separator = "")
    }

    // ------------------------------------------------------------------ token utilities
    private fun collectBalanced(open: String, close: String): List<RTok> {
        if (!isSym(open)) return emptyList()
        advance()
        val out = mutableListOf<RTok>()
        var depth = 1
        while (!eof()) {
            val t = advance()!!
            if (t.isSym(open)) depth++
            if (t.isSym(close)) {
                depth--
                if (depth == 0) return out
            }
            out += t
        }
        diag.unsupported("Unbalanced '$open' ... '$close' was recovered at end of input.")
        return out
    }

    private fun skipBalanced(open: String, close: String) {
        collectBalanced(open, close)
    }

    private fun skipToSemicolon() {
        var depth = 0
        while (!eof()) {
            val t = advance()!!
            if (t.isSym("(") || t.isSym("[") || t.isSym("{")) depth++
            if (t.isSym(")") || t.isSym("]") || t.isSym("}")) depth = (depth - 1).coerceAtLeast(0)
            if (t.isSym(";") && depth == 0) return
        }
    }

    private fun skipBalancedBraces() {
        var depth = 0
        var started = false
        while (!eof()) {
            val t = advance()!!
            if (t.isSym("{")) { depth++; started = true }
            if (t.isSym("}")) { depth--; if (started && depth <= 0) return }
        }
    }

    /** Skips a declaration such as class/struct: everything up to the end of its block or statement. */
    private fun skipDeclaration() {
        var depth = 0
        while (!eof()) {
            val t = peek()!!
            if (t.isSym("(") || t.isSym("[") || t.isSym("<")) { advance(); continue }
            if (t.isSym("{") && depth == 0) {
                skipBalancedBraces()
                if (isSym(";")) advance()
                return
            }
            if (t.isSym(";") && depth == 0) { advance(); return }
            advance()
        }
    }

    private fun skipToBlockEndOrSemicolon() {
        while (!eof()) {
            val t = peek()!!
            if (t.isSym("{")) { skipBalancedBraces(); if (isSym(";")) advance(); return }
            if (t.isSym(";")) { advance(); return }
            advance()
        }
    }

    private fun skipControlConstruct() {
        // switch/when/do/synchronized: skip optional (...) and a balanced block, plus a trailing while(...) for do-while.
        while (!eof()) {
            val t = peek()!!
            if (t.isSym("(")) {
                val open = pos
                skipBalanced("(", ")")
                if (pos > open + 1 && peek()?.isSym("{") == true) { skipBalancedBraces(); break }
                if (peek()?.isSym(";") == true) { advance(); break }
                if (peek()?.isId("while") == true) {
                    advance()
                    if (isSym("(")) skipBalanced("(", ")")
                    if (isSym(";")) advance()
                    break
                }
                continue
            }
            if (t.isSym("{")) { skipBalancedBraces(); break }
            if (t.isSym(";")) { advance(); break }
            if (t.kind == RTokKind.IDENT && t.text in setOf("switch", "when", "match", "do", "synchronized", "try")) { advance(); continue }
            advance()
        }
    }

    private fun skipTryConstruct() {
        while (!eof()) {
            if (isSym("{")) skipBalancedBraces()
            val t = peek() ?: break
            if (t.isId("catch") || t.isId("finally")) {
                advance()
                if (isSym("(")) skipBalanced("(", ")")
                if (isSym("{")) skipBalancedBraces()
                continue
            }
            if (t.isSym(";")) advance()
            break
        }
    }

    private fun skipToSemicolonOrBlock() {
        while (!eof()) {
            if (isSym(";")) { advance(); return }
            if (isSym("{")) { skipBalancedBraces(); return }
            if (isSym("}")) return
            advance()
        }
    }

    companion object {
        val MODIFIERS = setOf(
            "public", "private", "protected", "internal", "static", "final", "constexpr", "inline",
            "extern", "virtual", "override", "open", "abstract", "sealed", "data", "value", "inner", "companion",
            "suspend", "async", "export", "default", "mutable", "operator", "infix", "tailrec", "lateinit",
            "noinline", "crossinline", "vararg", "explicit", "friend", "volatile", "transient",
        )
    }
}

// ------------------------------ raw token helpers ------------------------------
internal fun findRawTopLevel(tokens: List<RTok>, text: String, from: Int = 0): Int {
    var depth = 0
    for (i in from until tokens.size) {
        val t = tokens[i]
        if (t.kind == RTokKind.SYMBOL) {
            when (t.text) {
                "(", "[", "{" -> depth++
                ")", "]", "}" -> depth = (depth - 1).coerceAtLeast(0)
            }
            if (depth == 0 && t.text == text) return i
        }
    }
    return -1
}

internal fun findRawTopLevelId(tokens: List<RTok>, id: String): Int {
    var depth = 0
    for (i in tokens.indices) {
        val t = tokens[i]
        if (t.kind == RTokKind.SYMBOL) {
            when (t.text) {
                "(", "[", "{" -> depth++
                ")", "]", "}" -> depth = (depth - 1).coerceAtLeast(0)
            }
        }
        if (depth == 0 && t.isId(id)) return i
    }
    return -1
}

internal fun findRawTopLevelAny(tokens: List<RTok>, texts: Set<String>): Int {
    var depth = 0
    for (i in tokens.indices) {
        val t = tokens[i]
        if (t.kind == RTokKind.SYMBOL) {
            when (t.text) {
                "(", "[", "{" -> depth++
                ")", "]", "}" -> depth = (depth - 1).coerceAtLeast(0)
            }
        }
        if (depth == 0 && t.text in texts) return i
    }
    return -1
}

internal fun splitRawTopLevel(tokens: List<RTok>, sep: String): List<List<RTok>> {
    val out = mutableListOf<List<RTok>>()
    var depth = 0
    var current = mutableListOf<RTok>()
    for (t in tokens) {
        if (t.kind == RTokKind.SYMBOL) {
            when (t.text) {
                "(", "[", "{" -> depth++
                ")", "]", "}" -> depth = (depth - 1).coerceAtLeast(0)
            }
            if (depth == 0 && t.text == sep) { out += current; current = mutableListOf(); continue }
        }
        current += t
    }
    out += current
    return out
}

private fun findAssignmentOp(tokens: List<RTok>): Int {
    var depth = 0
    val ops = setOf("=", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<=", ">>=", "&&=", "||=")
    for (i in tokens.indices) {
        val t = tokens[i]
        if (t.kind == RTokKind.SYMBOL) {
            when (t.text) {
                "(", "[", "{" -> depth++
                ")", "]", "}" -> depth = (depth - 1).coerceAtLeast(0)
            }
            if (depth == 0 && t.text in ops) return i
        }
    }
    return -1
}

private fun removeBalancedRaw(list: MutableList<RTok>, open: String, close: String, predicate: (RTok) -> Boolean) {
    if (list.isEmpty() || !list[0].isSym(open)) return
    var depth = 0
    var i = 0
    while (i < list.size) {
        if (list[i].isSym(open)) depth++
        if (list[i].isSym(close)) { depth--; if (depth == 0) { repeat(i + 1) { list.removeAt(0) }; return } }
        i++
    }
}
