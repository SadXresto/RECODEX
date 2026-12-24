package com.recodex.studio.core.translate

/**
 * Indentation-aware parser for the supported Python subset. Unsupported statements are skipped
 * and listed in [Diagnostics.unsupported].
 */
internal class PythonParser(private val source: String, private val diag: Diagnostics) {
    private data class PyLine(val indent: Int, val code: String, val lineNo: Int)

    private val lines: List<PyLine> = buildLogicalLines()
    private var idx = 0

    fun parse(): Program {
        val functions = mutableListOf<Function>()
        val topLevel = mutableListOf<Stmt>()
        while (idx < lines.size) {
            val line = lines[idx]
            if (line.indent > 0) {
                diag.unsupported("Unexpected indentation near line ${line.lineNo} was skipped.")
                idx++
                continue
            }
            val tokens = scanTokens(line.code, SourceLanguage.PYTHON, diag, line.lineNo)
            if (tokens.isEmpty()) { idx++; continue }
            when {
                tokens.getOrNull(0)?.isSym("@") == true -> {
                    diag.unsupported("Decorators are not translated.")
                    idx++
                }
                tokens.getOrNull(0)?.isId("def") == true -> {
                    idx++
                    functions += parseFunction(tokens, 0, line.lineNo)
                }
                tokens.getOrNull(0)?.isId("async") == true && tokens.getOrNull(1)?.isId("def") == true -> {
                    diag.unsupported("Async functions are translated as regular functions.")
                    idx++
                    functions += parseFunction(tokens.drop(1), 0, line.lineNo)
                }
                tokens.getOrNull(0)?.isId("class") == true -> {
                    diag.unsupported("Classes are not translated (class at line ${line.lineNo}).")
                    idx++
                    skipIndentedBlock(0)
                }
                else -> {
                    idx++
                    topLevel += parseLine(tokens, line.indent, line.lineNo)
                }
            }
        }
        return Program(functions, topLevel, diag.notes, diag.unsupported)
    }

    // ------------------------------------------------------------------ blocks
    private fun parseIndentedBlock(parentIndent: Int): List<Stmt> {
        if (idx >= lines.size || lines[idx].indent <= parentIndent) return emptyList()
        val childIndent = lines[idx].indent
        val body = mutableListOf<Stmt>()
        while (idx < lines.size && lines[idx].indent >= childIndent) {
            val line = lines[idx]
            if (line.indent > childIndent) {
                diag.unsupported("Inconsistent indentation near line ${line.lineNo} was skipped.")
                idx++
                continue
            }
            val tokens = scanTokens(line.code, SourceLanguage.PYTHON, diag, line.lineNo)
            if (tokens.isEmpty()) { idx++; continue }
            if (tokens[0].isId("def")) {
                diag.unsupported("Nested functions are not translated.")
                idx++
                skipIndentedBlock(childIndent)
                continue
            }
            if (tokens[0].isId("class")) {
                diag.unsupported("Classes are not translated.")
                idx++
                skipIndentedBlock(childIndent)
                continue
            }
            idx++
            body += parseLine(tokens, childIndent, line.lineNo)
            // A nested block ends when the indentation drops below childIndent; the loop condition handles it.
        }
        return body
    }

    private fun skipIndentedBlock(parentIndent: Int) {
        if (idx >= lines.size || lines[idx].indent <= parentIndent) return
        val childIndent = lines[idx].indent
        while (idx < lines.size && lines[idx].indent >= childIndent) idx++
    }

    // ------------------------------------------------------------------ lines
    private fun parseLine(tokens: List<RTok>, indent: Int, lineNo: Int): List<Stmt> {
        val first = tokens.firstOrNull() ?: return emptyList()
        if (first.kind == RTokKind.SYMBOL && first.text == "@") { diag.unsupported("Decorators are not translated."); return emptyList() }
        if (first.kind == RTokKind.IDENT) {
            when (first.text) {
                "if" -> return listOfNotNull(parseIf(tokens, indent, lineNo))
                "while" -> return listOfNotNull(parseWhile(tokens, indent, lineNo))
                "for" -> return listOfNotNull(parseFor(tokens, indent, lineNo))
                "return" -> {
                    val expr = tokens.drop(1)
                    return listOf(Stmt.Return(if (expr.isEmpty()) null else ExprNormalizer.normalize(expr, SourceLanguage.PYTHON, diag)))
                }
                "break" -> return listOf(Stmt.Break)
                "continue" -> return listOf(Stmt.Continue)
                "pass" -> return emptyList()
                "import", "from" -> { diag.unsupported("Imports are not translated (line $lineNo)."); return emptyList() }
                "class" -> { diag.unsupported("Classes are not translated."); skipIndentedBlock(indent); return emptyList() }
                "try" -> { diag.unsupported("Exception handling (try/except/finally) is not translated."); skipTryChain(indent); return emptyList() }
                "with" -> { diag.unsupported("with-blocks are not translated."); skipHeaderBlock(indent); return emptyList() }
                "raise", "assert", "del", "global", "nonlocal", "yield", "match", "async" -> {
                    diag.unsupported("'${first.text}' is not translated.")
                    if (first.text == "match") skipHeaderBlock(indent) else if (first.text == "async" && tokens.getOrNull(1)?.isId("for") == true) skipHeaderBlock(indent)
                    return emptyList()
                }
                "elif", "else", "except", "finally" -> {
                    diag.unsupported("Unexpected '${first.text}' without a matching block was skipped.")
                    return emptyList()
                }
            }
        }
        return parseSimple(tokens)
    }

    private fun stripTrailingColon(tokens: List<RTok>, lineNo: Int): Pair<List<RTok>, Boolean> {
        if (tokens.lastOrNull()?.isSym(":") == true) return tokens.dropLast(1) to true
        diag.unsupported("Expected ':' at the end of the statement near line $lineNo.")
        return tokens to false
    }

    private fun parseIf(tokens: List<RTok>, indent: Int, lineNo: Int): Stmt.If? {
        val (header, _) = stripTrailingColon(tokens.drop(1), lineNo)
        if (header.isEmpty()) { diag.unsupported("Empty if condition near line $lineNo."); skipIndentedBlock(indent); return null }
        val cond = ExprNormalizer.normalize(header, SourceLanguage.PYTHON, diag)
        val thenBody = parseIndentedBlock(indent)
        var elseBody: List<Stmt> = emptyList()
        if (idx < lines.size && lines[idx].indent == indent) {
            val nextTokens = scanTokens(lines[idx].code, SourceLanguage.PYTHON, diag, lines[idx].lineNo)
            when (nextTokens.firstOrNull()?.text) {
                "elif" -> {
                    idx++
                    parseIf(nextTokens, indent, lines[idx - 1].lineNo)?.let { elseBody = listOf(it) }
                }
                "else" -> {
                    val elseLine = lines[idx].lineNo
                    idx++
                    stripTrailingColon(nextTokens.drop(1), elseLine)
                    elseBody = parseIndentedBlock(indent)
                }
            }
        }
        return Stmt.If(cond, thenBody, elseBody)
    }

    private fun parseWhile(tokens: List<RTok>, indent: Int, lineNo: Int): Stmt.While? {
        val (header, _) = stripTrailingColon(tokens.drop(1), lineNo)
        if (header.isEmpty()) { diag.unsupported("Empty while condition near line $lineNo."); skipIndentedBlock(indent); return null }
        return Stmt.While(ExprNormalizer.normalize(header, SourceLanguage.PYTHON, diag), parseIndentedBlock(indent))
    }

    private fun parseFor(tokens: List<RTok>, indent: Int, lineNo: Int): Stmt? {
        val (header, _) = stripTrailingColon(tokens.drop(1), lineNo)
        val inIdx = findRawTopLevelId(header, "in")
        if (inIdx <= 0 || inIdx >= header.lastIndex) {
            diag.unsupported("Unsupported for-loop header near line $lineNo.")
            skipIndentedBlock(indent)
            return null
        }
        val targetTokens = header.subList(0, inIdx)
        if (targetTokens.size != 1 || targetTokens[0].kind != RTokKind.IDENT) {
            diag.unsupported("Tuple targets in for loops are not translated (line $lineNo).")
            skipIndentedBlock(indent)
            return null
        }
        val varName = targetTokens[0].text
        val iterTokens = header.subList(inIdx + 1, header.size)
        // range(...)
        if (iterTokens.firstOrNull()?.isId("range") == true && iterTokens.getOrNull(1)?.isSym("(") == true) {
            var depth = 0
            var close = -1
            for (i in 1 until iterTokens.size) {
                if (iterTokens[i].isSym("(")) depth++
                if (iterTokens[i].isSym(")")) { depth--; if (depth == 0) { close = i; break } }
            }
            if (close == iterTokens.lastIndex) {
                val args = splitRawTopLevel(iterTokens.subList(2, close), ",").filter { it.isNotEmpty() }
                if (args.isEmpty() || args.size > 3) {
                    diag.unsupported("range() with ${args.size} arguments is not supported (line $lineNo).")
                    skipIndentedBlock(indent)
                    return null
                }
                val start: Expr
                val end: Expr
                val rawStep: List<RTok>
                when (args.size) {
                    1 -> { start = Expr(listOf(ETok.Num("0"))); end = ExprNormalizer.normalize(args[0], SourceLanguage.PYTHON, diag); rawStep = emptyList() }
                    2 -> {
                        start = ExprNormalizer.normalize(args[0], SourceLanguage.PYTHON, diag)
                        end = ExprNormalizer.normalize(args[1], SourceLanguage.PYTHON, diag)
                        rawStep = emptyList()
                    }
                    else -> {
                        start = ExprNormalizer.normalize(args[0], SourceLanguage.PYTHON, diag)
                        end = ExprNormalizer.normalize(args[1], SourceLanguage.PYTHON, diag)
                        rawStep = args[2]
                    }
                }
                var descending = false
                val step: Expr = if (rawStep.isEmpty()) Expr(listOf(ETok.Num("1"))) else {
                    val stepText = rawStep.joinToString(" ") { it.text }
                    val stepExpr = ExprNormalizer.normalize(rawStep, SourceLanguage.PYTHON, diag)
                    val single = stepExpr.tokens.singleOrNull()
                    val negSingle = stepExpr.tokens.size == 2 && stepExpr.tokens[0].isSymText("-") && stepExpr.tokens[1] is ETok.Num
                    when {
                        single is ETok.Num -> { descending = single.raw.startsWith("-"); if (descending) Expr(listOf(ETok.Num(single.raw.removePrefix("-")))) else stepExpr }
                        negSingle -> { descending = true; Expr(listOf(stepExpr.tokens[1])) }
                        else -> {
                            diag.unsupported("A non-literal range() step is not translated (line $lineNo): $stepText")
                            skipIndentedBlock(indent)
                            return null
                        }
                    }
                }
                val stmt = Stmt.ForRange(varName, start, end, if (descending) ">" else "<", step, descending, emptyList())
                val body = parseIndentedBlock(indent)
                skipForElse(indent, lineNo)
                return stmt.copy(body = body)
            }
        }
        val body = parseIndentedBlock(indent)
        skipForElse(indent, lineNo)
        return Stmt.ForEach(varName, ExprNormalizer.normalize(iterTokens, SourceLanguage.PYTHON, diag), body)
    }

    private fun skipForElse(indent: Int, lineNo: Int) {
        if (idx < lines.size && lines[idx].indent == indent) {
            val toks = scanTokens(lines[idx].code, SourceLanguage.PYTHON, diag, lines[idx].lineNo)
            if (toks.firstOrNull()?.isId("else") == true) {
                diag.unsupported("for...else is not translated (line $lineNo).")
                idx++
                skipIndentedBlock(indent)
            }
        }
    }

    private fun parseSimple(tokens: List<RTok>): List<Stmt> {
        // print(...)
        if (tokens.firstOrNull()?.isId("print") == true) {
            if (tokens.getOrNull(1)?.isSym("(") != true) {
                diag.unsupported("Python 2 style print statements are not translated; use print(...).")
                return emptyList()
            }
            var depth = 0
            var close = -1
            for (i in 1 until tokens.size) {
                if (tokens[i].isSym("(")) depth++
                if (tokens[i].isSym(")")) { depth--; if (depth == 0) { close = i; break } }
            }
            if (close != tokens.lastIndex) { diag.unsupported("Could not parse print(...) call; skipped."); return emptyList() }
            val inner = tokens.subList(2, close)
            val args = if (inner.isEmpty()) emptyList() else splitRawTopLevel(inner, ",")
            var newline = true
            val values = mutableListOf<Expr>()
            for (arg in args) {
                if (arg.isEmpty()) continue
                val eq = findRawTopLevel(arg, "=")
                if (eq > 0 && arg.getOrNull(0)?.kind == RTokKind.IDENT && arg.size >= 3) {
                    val kw = arg[0].text
                    val valueToks = arg.subList(eq + 1, arg.size)
                    when (kw) {
                        "end" -> {
                            val emptyString = valueToks.size == 1 && valueToks[0].kind == RTokKind.STRING && valueToks[0].text.isEmpty()
                            if (emptyString) newline = false else diag.unsupported("print(end=...) other than an empty string is not translated.")
                        }
                        "sep" -> diag.note("print(sep=...) separators default to spaces in the generated code.")
                        "flush" -> { /* no effect on translated code */ }
                        else -> diag.unsupported("print keyword argument '$kw' is not translated.")
                    }
                    continue
                }
                values += ExprNormalizer.normalize(arg, SourceLanguage.PYTHON, diag)
            }
            return listOf(Stmt.Print(values, newline))
        }
        // Assignment / annotated assignment
        val opIdx = findPythonAssignmentOp(tokens)
        if (opIdx > 0) {
            val op = tokens[opIdx].text
            val lhs = tokens.subList(0, opIdx)
            val rhs = tokens.subList(opIdx + 1, tokens.size)
            if (rhs.isEmpty()) { diag.unsupported("Assignment without a right-hand side was skipped."); return emptyList() }
            val value = normalizePyInit(rhs)
            // Annotated declaration: name : type = value
            val colon = findRawTopLevel(lhs, ":")
            if (op == "=" && colon > 0) {
                val name = lhs.firstOrNull()?.takeIf { it.kind == RTokKind.IDENT }?.text
                if (name == null || colon != 1) { diag.unsupported("Unsupported annotated assignment was skipped."); return emptyList() }
                val typeText = lhs.subList(colon + 1, lhs.size).joinToString(" ") { it.text }
                val declared = TypeNames.parse(typeText) ?: TypeRef.UNKNOWN
                val inferred = if (declared.base == TypeBase.UNKNOWN) TypeNames.inferLiteralType(value) else null
                return listOf(Stmt.VarDecl(name, inferred ?: declared, true, value))
            }
            // Tuple unpacking
            if (lhs.any { it.isSym(",") }) {
                diag.unsupported("Tuple unpacking assignments are not translated.")
                return emptyList()
            }
            if (lhs.size == 1 && lhs[0].kind == RTokKind.IDENT && op == "=") {
                // Plain assignment. Static targets auto-declare unknown variables in the renderer.
                return listOf(Stmt.Assign(Expr(listOf(ETok.Id(lhs[0].text))), "=", value))
            }
            val target = ExprNormalizer.normalize(lhs, SourceLanguage.PYTHON, diag)
            val normOp = when (op) {
                "//=" -> { diag.note("'//=' was translated as '/='. Check rounding for negative values."); "/=" }
                "**=" -> { diag.unsupported("The power assignment '**=' is not translated."); "**=" }
                else -> op
            }
            if (normOp == "**=") return emptyList()
            return listOf(Stmt.Assign(target, normOp, value))
        }
        // Plain expression statement (e.g. a function call)
        return listOf(Stmt.ExprStmt(ExprNormalizer.normalize(tokens, SourceLanguage.PYTHON, diag)))
    }

    private fun normalizePyInit(tokens: List<RTok>): Expr = ExprNormalizer.normalize(tokens, SourceLanguage.PYTHON, diag)

    private fun parseFunction(tokens: List<RTok>, indent: Int, lineNo: Int): Function {
        // tokens[0] == def
        val nameTok = tokens.getOrNull(1)
        if (nameTok?.kind != RTokKind.IDENT) {
            diag.unsupported("Malformed function definition near line $lineNo; skipped.")
            skipIndentedBlock(indent)
            return Function("unknown", emptyList(), null, emptyList())
        }
        val name = nameTok.text
        if (tokens.getOrNull(2)?.isSym("(") != true) {
            diag.unsupported("Malformed parameter list for '$name' near line $lineNo; skipped.")
            skipIndentedBlock(indent)
            return Function(name, emptyList(), null, emptyList())
        }
        var depth = 0
        var close = -1
        for (i in 2 until tokens.size) {
            if (tokens[i].isSym("(")) depth++
            if (tokens[i].isSym(")")) { depth--; if (depth == 0) { close = i; break } }
        }
        if (close < 0) {
            diag.unsupported("Unbalanced parameter list for '$name'; skipped.")
            skipIndentedBlock(indent)
            return Function(name, emptyList(), null, emptyList())
        }
        val params = parseParams(tokens.subList(3, close))
        var returnType: TypeRef? = null
        val after = tokens.subList(close + 1, tokens.size)
        if (after.firstOrNull()?.isSym("->") == true) {
            val typeToks = after.drop(1).let { if (it.lastOrNull()?.isSym(":") == true) it.dropLast(1) else it }
            val typeText = typeToks.joinToString(" ") { it.text }
            returnType = TypeNames.parse(typeText) ?: TypeRef.UNKNOWN
        } else if (after.lastOrNull()?.isSym(":") != true) {
            diag.unsupported("Expected ':' after function signature near line $lineNo.")
        }
        val body = parseIndentedBlock(indent)
        return Function(name, params, returnType, body)
    }

    private fun parseParams(tokens: List<RTok>): List<Param> {
        val out = mutableListOf<Param>()
        for (raw in splitRawTopLevel(tokens, ",")) {
            var part = raw.toMutableList()
            if (part.isEmpty()) continue
            if (part.first().isSym("*") || part.first().isSym("**") || part.first().isSym("/")) {
                diag.unsupported("Positional-only, *args and **kwargs parameters are not translated.")
                continue
            }
            val eq = findRawTopLevel(part, "=")
            if (eq >= 0) {
                diag.unsupported("Default parameter values are dropped.")
                part = part.subList(0, eq).toMutableList()
            }
            val name = part.firstOrNull()?.takeIf { it.kind == RTokKind.IDENT }?.text ?: continue
            val colon = findRawTopLevel(part, ":")
            val type = if (colon >= 0 && colon < part.size - 1) {
                TypeNames.parse(part.subList(colon + 1, part.size).joinToString(" ") { it.text }) ?: TypeRef.UNKNOWN
            } else null
            out += Param(name, type)
        }
        return out
    }

    // ------------------------------------------------------------------ logical lines
    private fun stripPythonComment(line: String): String {
        var quote: Char? = null
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if (quote != null) {
                if (c == '\\') { i += 2; continue }
                if (c == quote) quote = null
            } else {
                if (c == '"' || c == '\'') quote = c
                else if (c == '#') return line.substring(0, i)
            }
            i++
        }
        return line
    }

    private fun bracketDelta(code: String): Int {
        var quote: Char? = null
        var depth = 0
        var i = 0
        while (i < code.length) {
            val c = code[i]
            if (quote != null) {
                if (c == '\\') { i += 2; continue }
                if (c == quote) quote = null
            } else {
                when (c) {
                    '"', '\'' -> quote = c
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> depth--
                }
            }
            i++
        }
        return depth
    }

    private fun buildLogicalLines(): List<PyLine> {
        val physical = source.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val out = mutableListOf<PyLine>()
        var buffer = StringBuilder()
        var bufferIndent = 0
        var bufferLine = 1
        var depth = 0
        var triple: String? = null
        var lineNo = 0
        for (raw in physical) {
            lineNo++
            if (triple != null) {
                val close = raw.indexOf(triple)
                if (close >= 0) {
                    triple = null
                    val after = raw.substring(close + 3).trim()
                    if (after.isNotEmpty() && !after.startsWith("#")) diag.unsupported("Text after a triple-quoted string near line $lineNo is not supported.")
                }
                continue
            }
            var indent = 0
            var p = 0
            while (p < raw.length && (raw[p] == ' ' || raw[p] == '\t')) {
                indent += if (raw[p] == '\t') 4 else 1
                p++
            }
            val stripped = raw.substring(p)
            if (buffer.isEmpty()) {
                if (stripped.isBlank() || stripped.startsWith("#")) continue
                val docQuote = listOf("\"\"\"", "'''").firstOrNull { stripped.startsWith(it) }
                if (docQuote != null) {
                    val rest = stripped.substring(3)
                    val close = rest.indexOf(docQuote)
                    if (close < 0) triple = docQuote
                    else {
                        val after = rest.substring(close + 3).trim()
                        if (after.isNotEmpty() && !after.startsWith("#")) diag.unsupported("Text after a docstring near line $lineNo is not supported.")
                    }
                    continue
                }
                if (stripped.contains("\"\"\"") || stripped.contains("'''")) {
                    diag.unsupported("Triple-quoted strings are not translated (line $lineNo).")
                    continue
                }
                bufferIndent = indent
                bufferLine = lineNo
            }
            var codePart = stripPythonComment(raw).trim()
            if (codePart.isEmpty()) continue
            // Inline triple quotes inside a continued expression
            if (codePart.contains("\"\"\"") || codePart.contains("'''")) {
                diag.unsupported("Triple-quoted strings are not translated (line $lineNo).")
                if (buffer.isEmpty()) continue
            }
            if (codePart.endsWith("\\")) codePart = codePart.dropLast(1).trimEnd()
            if (buffer.isNotEmpty()) buffer.append(' ')
            buffer.append(codePart)
            depth += bracketDelta(codePart)
            val continues = depth > 0 || stripPythonComment(raw).trimEnd().endsWith("\\")
            if (!continues) {
                out += PyLine(bufferIndent, buffer.toString().trim(), bufferLine)
                buffer = StringBuilder()
                depth = 0
            }
        }
        if (buffer.isNotEmpty()) out += PyLine(bufferIndent, buffer.toString().trim(), bufferLine)
        return out
    }

    private fun skipHeaderBlock(indent: Int) {
        skipIndentedBlock(indent)
    }

    private fun skipTryChain(indent: Int) {
        skipIndentedBlock(indent)
        while (idx < lines.size && lines[idx].indent == indent) {
            val toks = scanTokens(lines[idx].code, SourceLanguage.PYTHON, diag, lines[idx].lineNo)
            val kw = toks.firstOrNull()?.text
            if (kw in setOf("except", "else", "finally")) {
                idx++
                skipIndentedBlock(indent)
            } else break
        }
    }
}

private fun findPythonAssignmentOp(tokens: List<RTok>): Int {
    var depth = 0
    val ops = setOf("=", "+=", "-=", "*=", "/=", "%=", "//=", "**=", "&=", "|=", "^=", ">>=", "<<=", "@=")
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
