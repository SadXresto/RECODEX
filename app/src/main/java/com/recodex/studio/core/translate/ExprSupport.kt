package com.recodex.studio.core.translate

internal enum class RTokKind { IDENT, NUMBER, STRING, SYMBOL }

internal data class RTok(
    val kind: RTokKind,
    val text: String,
    val line: Int = 1,
    val col: Int = 1,
) {
    fun isSym(s: String): Boolean = kind == RTokKind.SYMBOL && text == s
    fun isId(s: String): Boolean = kind == RTokKind.IDENT && text == s
}

/** Tokenizer shared by the C-like source parser and by all expression normalizers. */
internal fun scanTokens(text: String, lang: SourceLanguage, diag: Diagnostics, startLine: Int = 1): List<RTok> {
    val out = mutableListOf<RTok>()
    var i = 0
    var line = startLine
    var col = 1
    val python = lang == SourceLanguage.PYTHON
    val n = text.length

    fun advance(count: Int = 1) {
        repeat(count) {
            if (i < n) {
                if (text[i] == '\n') { line++; col = 1 } else col++
                i++
            }
        }
    }

    fun readStringLiteral(): Pair<String, Boolean> {
        val quote = text[i]
        advance()
        val sb = StringBuilder()
        var closed = false
        while (i < n) {
            val c = text[i]
            if (c == quote) { advance(); closed = true; break }
            if (c == '\n') break
            if (c == '\\' && i + 1 < n) {
                val e = text[i + 1]
                when (e) {
                    'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                    '\\' -> sb.append('\\'); '"' -> sb.append('"'); '\'' -> sb.append('\'')
                    '0' -> sb.append('\u0000')
                    else -> { sb.append('\\'); sb.append(e) }
                }
                advance(2)
                continue
            }
            if (lang == SourceLanguage.KOTLIN && c == '$' && i + 1 < n && (text[i + 1].isLetter() || text[i + 1] == '{')) {
                diag.unsupported("Kotlin string templates (\$name / \${...}) are not translated.")
            }
            sb.append(c)
            advance()
        }
        if (quote == '\'' && !python && lang != SourceLanguage.JAVASCRIPT && sb.length == 1) {
            diag.note("Character literals are translated as one-character strings.")
        }
        return sb.toString() to closed
    }

    while (i < n) {
        val ch = text[i]
        if (ch == '\n') { advance(); continue }
        if (ch == ' ' || ch == '\t' || ch == '\r') { advance(); continue }
        // Comments
        if (!python && ch == '/' && i + 1 < n && text[i + 1] == '/') {
            while (i < n && text[i] != '\n') advance()
            continue
        }
        if (!python && ch == '/' && i + 1 < n && text[i + 1] == '*') {
            val sl = line
            advance(2)
            var closed = false
            while (i < n) {
                if (text[i] == '*' && i + 1 < n && text[i + 1] == '/') { advance(2); closed = true; break }
                advance()
            }
            if (!closed) diag.unsupported("Unterminated block comment at line $sl.")
            continue
        }
        if (python && ch == '#') {
            while (i < n && text[i] != '\n') advance()
            continue
        }
        // C/C++ preprocessor directives
        if (lang == SourceLanguage.CPP && ch == '#') {
            diag.unsupported("Preprocessor directives (#include, #define) are not translated.")
            while (i < n && text[i] != '\n') advance()
            continue
        }
        // Python f-strings and raw strings with one-letter prefixes
        if (python && ch.isLetter() && i + 1 < n && (text[i + 1] == '"' || text[i + 1] == '\'') && ch.lowercaseChar() in setOf('f', 'r', 'b', 'u')) {
            val prefix = ch.lowercaseChar()
            if (prefix == 'f') diag.unsupported("f-strings are not translated; interpolation markers are kept as plain text.")
            val strLine = line
            val strCol = col
            advance()
            val (value, closed) = readStringLiteral()
            if (!closed) diag.unsupported("Unterminated string near line $strLine.")
            out += RTok(RTokKind.STRING, value, strLine, strCol)
            continue
        }
        if (ch == '"' || ch == '\'') {
            val startLine = line
            val startCol = col
            val (value, closed) = readStringLiteral()
            if (!closed) diag.unsupported("Unterminated string near line $startLine.")
            out += RTok(RTokKind.STRING, value, startLine, startCol)
            continue
        }
        if (!python && ch == '`') {
            val startLine = line
            val startCol = col
            advance()
            val sb = StringBuilder()
            var closed = false
            while (i < n) {
                if (text[i] == '`') { advance(); closed = true; break }
                if (text[i] == '\\' && i + 1 < n) { sb.append(text[i + 1]); advance(2) } else { sb.append(text[i]); advance() }
            }
            diag.unsupported("Template literals are not translated; interpolation markers are kept as plain text.")
            if (!closed) diag.unsupported("Unterminated template literal near line $startLine.")
            out += RTok(RTokKind.STRING, sb.toString(), startLine, startCol)
            continue
        }
        if (ch.isLetter() || ch == '_' || ch == '$') {
            val startLine = line
            val startCol = col
            val start = i
            while (i < n && (text[i].isLetterOrDigit() || text[i] == '_' || text[i] == '$')) advance()
            out += RTok(RTokKind.IDENT, text.substring(start, i), startLine, startCol)
            continue
        }
        if (ch.isDigit() || (ch == '.' && i + 1 < n && text[i + 1].isDigit())) {
            val startLine = line
            val startCol = col
            val start = i
            if (ch == '0' && i + 1 < n && (text[i + 1] == 'x' || text[i + 1] == 'X')) {
                advance(2)
                while (i < n && (text[i].isDigit() || text[i].lowercaseChar() in 'a'..'f')) advance()
            } else {
                while (i < n && (text[i].isDigit() || text[i] == '.' || text[i] == '_')) advance()
                if (i < n && (text[i] == 'e' || text[i] == 'E')) {
                    advance()
                    if (i < n && (text[i] == '+' || text[i] == '-')) advance()
                    while (i < n && text[i].isDigit()) advance()
                }
            }
            // Numeric type suffix (e.g. 10L, 1.0f)
            while (i < n && text[i].lowercaseChar() in setOf('l', 'u', 'f', 'd')) advance()
            out += RTok(RTokKind.NUMBER, text.substring(start, i), startLine, startCol)
            continue
        }
        // Multi-character symbols, longest first
        val multi = listOf(">>>=", "===", "!==", ">>>", "<<=", ">>=", "**=", "&&=", "||=", "==", "!=", "<=", ">=", "&&", "||", "++", "--", "+=", "-=", "*=", "/=", "%=", "->", "=>", "::", "<<", ">>", "**", "//", "..", "?.", "?:", "&=", "|=", "^=")
        val startLine = line
        val startCol = col
        val matched = multi.firstOrNull { text.startsWith(it, i) }
        if (matched != null) {
            advance(matched.length)
            out += RTok(RTokKind.SYMBOL, matched, startLine, startCol)
        } else if (ch in "{}[]()<>;=,.:+-*/%!&|^~?@") {
            advance()
            out += RTok(RTokKind.SYMBOL, ch.toString(), startLine, startCol)
        } else {
            diag.unsupported("Character '$ch' is not supported and was skipped.")
            advance()
        }
    }
    return out
}

/** Normalizes source-language expression tokens to the shared operator/literal form. */
internal object ExprNormalizer {
    private val numberSuffix = Regex("^(\\d[\\d_]*\\.?[\\d_]*)(?:[uUlLfFdD]+)$")
    private val hexSuffix = Regex("^(0[xX][0-9a-fA-F_]+)[uUlL]+$")

    fun normalize(tokens: List<RTok>, lang: SourceLanguage, diag: Diagnostics): Expr {
        val out = mutableListOf<ETok>()
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i]
            when (t.kind) {
                RTokKind.IDENT -> {
                    val mapped: ETok? = when (t.text) {
                        "true", "True" -> ETok.Id("true")
                        "false", "False" -> ETok.Id("false")
                        "null", "None", "nullptr", "NULL" -> ETok.Id("null")
                        "this", "self" -> ETok.Id("this")
                        "and" -> ETok.Sym("&&")
                        "or" -> ETok.Sym("||")
                        "not" -> ETok.Sym("!")
                        "is" -> { diag.note("'is' was translated as '=='."); ETok.Sym("==") }
                        "in" -> { diag.unsupported("The membership operator 'in' is not translated."); ETok.Id("in") }
                        "new", "delete" -> ETok.Id(t.text)
                        "typeof", "instanceof", "await", "yield", "sizeof" -> { diag.unsupported("'${t.text}' is not translated."); ETok.Id(t.text) }
                        else -> ETok.Id(t.text)
                    }
                    if (mapped != null) out += mapped
                }
                RTokKind.NUMBER -> {
                    var raw = t.text.replace("_", "")
                    raw = if (raw.startsWith("0x", true) || raw.startsWith("0X")) hexSuffix.replace(raw, "$1") else numberSuffix.replace(raw, "$1")
                    out += ETok.Num(raw)
                }
                RTokKind.STRING -> out += ETok.Str(t.text)
                RTokKind.SYMBOL -> {
                    val sym: ETok = when (t.text) {
                        "===" -> ETok.Sym("==")
                        "!==" -> ETok.Sym("!=")
                        "//" -> { diag.note("Integer division '//' was translated as '/'. Check rounding for negative values."); ETok.Sym("/") }
                        "**" -> { diag.unsupported("The power operator '**' is not translated."); ETok.Sym("**") }
                        "->", "=>" -> { diag.unsupported("Lambdas and function pointers are not translated."); ETok.Sym(t.text) }
                        "?.", "?:", "??" -> { diag.unsupported("Null-safe access / Elvis operators are not translated."); ETok.Sym(t.text) }
                        else -> ETok.Sym(t.text)
                    }
                    out += sym
                }
            }
            i++
        }
        var result = normalizeListLiterals(out, lang, diag)
        result = convertLengthMembers(result)
        flagExpressionFeatures(result, diag)
        return Expr(result)
    }

    /** Converts listOf(...), std::vector<T>{...}, new T[]{...}, List.of(...) to a shared [..] literal. */
    private fun normalizeListLiterals(tokens: List<ETok>, lang: SourceLanguage, diag: Diagnostics): List<ETok> {
        val out = mutableListOf<ETok>()
        var i = 0
        fun isSym(tok: ETok?, s: String) = tok is ETok.Sym && tok.text == s
        fun isId(tok: ETok?, s: String) = tok is ETok.Id && tok.name == s
        while (i < tokens.size) {
            val t = tokens[i]
            // Kotlin listOf / mutableListOf / arrayOf / intArrayOf ...
            val kotlinListFn = t is ETok.Id && (t.name in setOf("listOf", "mutableListOf", "arrayListOf", "arrayOf", "intArrayOf", "longArrayOf", "doubleArrayOf", "floatArrayOf", "booleanArrayOf"))
            if (kotlinListFn) {
                var j = i + 1
                if (isSym(tokens.getOrNull(j), "<")) {
                    var d = 1; j++
                    while (j < tokens.size && d > 0) {
                        if (isSym(tokens[j], "<")) d++
                        if (isSym(tokens[j], ">")) d--
                        j++
                    }
                }
                if (isSym(tokens.getOrNull(j), "(")) {
                    val close = matchingForward(tokens, j, "(", ")")
                    if (close > j) {
                        out += ETok.Sym("["); out.addAll(normalizeListLiterals(tokens.subList(j + 1, close), lang, diag)); out += ETok.Sym("]")
                        i = close + 1
                        continue
                    }
                }
            }
            // C++ std::vector<int>{...} or vector<int>{...}
            if ((isId(t, "std") && isSym(tokens.getOrNull(i + 1), "::") && isId(tokens.getOrNull(i + 2), "vector")) || isId(t, "vector")) {
                var j = if (isId(t, "std")) i + 3 else i + 1
                if (isSym(tokens.getOrNull(j), "<")) {
                    var d = 1; j++
                    while (j < tokens.size && d > 0) {
                        if (isSym(tokens[j], "<")) d++
                        if (isSym(tokens[j], ">")) d--
                        j++
                    }
                    if (isSym(tokens.getOrNull(j), "{")) {
                        val close = matchingForward(tokens, j, "{", "}")
                        if (close > j) {
                            out += ETok.Sym("["); out.addAll(tokens.subList(j + 1, close)); out += ETok.Sym("]")
                            i = close + 1
                            continue
                        }
                    }
                }
            }
            // Java new int[]{...} (type tokens already normalized from Java arrays)
            if (isId(t, "new") && isSym(tokens.getOrNull(i + 1), "[")) {
                // can occur after rewriting "new int[]" below; handled by parser for declarations
            }
            if (isId(t, "new") && tokens.getOrNull(i + 1) is ETok.Id) {
                var j = i + 2
                while (j < tokens.size && (isSym(tokens[j], ".") || isSym(tokens[j], "[") || isSym(tokens[j], "]") || tokens[j] is ETok.Id)) {
                    if (isSym(tokens[j], "{")) break
                    j++
                }
                if (isSym(tokens.getOrNull(j), "{")) {
                    val close = matchingForward(tokens, j, "{", "}")
                    if (close > j) {
                        out += ETok.Sym("["); out.addAll(tokens.subList(j + 1, close)); out += ETok.Sym("]")
                        i = close + 1
                        continue
                    }
                }
            }
            @Suppress("UNUSED_VARIABLE") val unusedLang = lang
            out += t
            i++
        }
        // Java array creation: new Type [ ] { ... } -> [ ... ] and List.of / Arrays.asList -> [ ... ]
        val result = mutableListOf<ETok>()
        i = 0
        while (i < out.size) {
            val t = out[i]
            if (isId(t, "new")) {
                var j = i + 1
                // skip type name parts (Id, ., [ , ])
                while (j < out.size && (out[j] is ETok.Id || isSym(out[j], ".") || isSym(out[j], "[") || isSym(out[j], "]"))) j++
                if (isSym(out.getOrNull(j), "{")) {
                    val close = matchingForward(out, j, "{", "}")
                    if (close > j) {
                        result += ETok.Sym("["); result.addAll(out.subList(j + 1, close)); result += ETok.Sym("]")
                        i = close + 1
                        continue
                    }
                } else if (isSym(out.getOrNull(j), "[") || (j > i + 1 && isSym(out[j - 1], "]"))) {
                    diag.unsupported("Sized array creation with 'new' is not translated; use a list literal.")
                }
            }
            val listFactory = (isId(t, "List") && isSym(out.getOrNull(i + 1), ".") && isId(out.getOrNull(i + 2), "of")) ||
                (isId(t, "Arrays") && isSym(out.getOrNull(i + 1), ".") && isId(out.getOrNull(i + 2), "asList"))
            if (listFactory && isSym(out.getOrNull(i + 3), "(")) {
                val open = i + 3
                val close = matchingForward(out, open, "(", ")")
                if (close > open) {
                    result += ETok.Sym("["); result.addAll(out.subList(open + 1, close)); result += ETok.Sym("]")
                    i = close + 1
                    continue
                }
            }
            // .add(x) / .push_back(x) style is not transformed; member calls will be flagged.
            result += t
            i++
        }
        return result
    }

    /** Converts x.length, x.length(), x.size, x.size() into len(x). */
    private fun convertLengthMembers(tokens: List<ETok>): List<ETok> {
        if (tokens.size < 3) return tokens
        val out = mutableListOf<ETok>()
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i]
            val isLength = t is ETok.Sym && t.text == "." && tokens.getOrNull(i + 1) is ETok.Id &&
                (tokens[i + 1] as ETok.Id).name in setOf("length", "size")
            if (isLength) {
                var after = i + 2
                if (tokens.getOrNull(after) is ETok.Sym && (tokens[after] as ETok.Sym).text == "(" &&
                    tokens.getOrNull(after + 1) is ETok.Sym && (tokens[after + 1] as ETok.Sym).text == ")") {
                    after += 2
                }
                // Find the operand immediately before the dot.
                if (out.isNotEmpty()) {
                    val end = out.size
                    var start = end - 1
                    val last = out.last()
                    if (last is ETok.Sym && (last.text == ")" || last.text == "]")) {
                        val openChar = if (last.text == ")") "(" else "["
                        var depth = 0
                        var k = end - 1
                        while (k >= 0) {
                            val s = out[k] as? ETok.Sym
                            if (s?.text == last.text) depth++
                            if (s?.text == openChar) { depth--; if (depth == 0) break }
                            k--
                        }
                        start = if (k > 0 && out[k - 1] is ETok.Id) k - 1 else k
                    }
                    val operand = out.subList(start, end).toList()
                    // Do not transform if operand is a literal only.
                    if (operand.any { it is ETok.Id || it is ETok.Sym && it.text == "]" }) {
                        repeat(end - start) { out.removeAt(out.size - 1) }
                        out += ETok.Id("len")
                        out += ETok.Sym("(")
                        out.addAll(operand)
                        out += ETok.Sym(")")
                        i = after
                        continue
                    }
                }
            }
            out += t
            i++
        }
        return out
    }

    private fun flagExpressionFeatures(tokens: List<ETok>, diag: Diagnostics) {
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i]
            if (t is ETok.Id && t.name in setOf("new", "delete")) {
                diag.unsupported("Object/array creation or deletion with '${t.name}' is not translated.")
            }
            if (t is ETok.Sym) {
                when (t.text) {
                    "." -> {
                        val next = tokens.getOrNull(i + 1) as? ETok.Id
                        val after = tokens.getOrNull(i + 2)
                        if (next != null && after is ETok.Sym && after.text == "(") {
                            diag.unsupported("Method call '.${next.name}(...)' is not translated.")
                        } else if (next != null) {
                            diag.unsupported("Member access '.${next.name}' is not translated.")
                        }
                    }
                    "?" -> diag.unsupported("The conditional (ternary) operator is not translated.")
                    "++", "--" -> diag.unsupported("Increment/decrement inside an expression is not translated.")
                    "?", "::", "->", "=>" -> diag.unsupported("Advanced operator '${t.text}' is not translated.")
                    "&", "|", "^", "~", "<<", ">>" -> diag.note("Bitwise operator '${t.text}' may need a target-specific rewrite (for example, Kotlin uses and/or/xor/shl/shr).")
                }
            }
            i++
        }
    }

    internal fun matchingForward(tokens: List<ETok>, openIndex: Int, open: String, close: String): Int {
        var depth = 0
        for (i in openIndex until tokens.size) {
            val s = tokens[i] as? ETok.Sym ?: continue
            if (s.text == open) depth++
            if (s.text == close) { depth--; if (depth == 0) return i }
        }
        return -1
    }
}

/** Helpers shared by parsers and the renderer for list literals. */
internal fun ETok.isSymText(s: String): Boolean = this is ETok.Sym && text == s
internal fun ETok.isIdText(s: String): Boolean = this is ETok.Id && name == s

internal fun splitExprTopLevel(tokens: List<ETok>, separator: String): List<List<ETok>> = splitTopLevel(tokens, separator)
