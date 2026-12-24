package com.recodex.studio.core.translate

/** Renders the shared translation IR into idiomatic code for each supported target. */
internal class CodeRenderer(private val target: SourceLanguage, private val diag: Diagnostics) {
    private data class VarInfo(val base: TypeBase, val elem: TypeBase? = null, val mutable: Boolean = true)

    private val out = StringBuilder()

    fun render(program: Program): String {
        out.setLength(0)
        when (target) {
            SourceLanguage.KOTLIN -> renderKotlin(program)
            SourceLanguage.JAVA -> renderJava(program)
            SourceLanguage.CPP -> renderCpp(program)
            SourceLanguage.PYTHON -> renderPython(program)
            SourceLanguage.JAVASCRIPT -> renderJavascript(program)
        }
        return out.toString().trimEnd() + "\n"
    }

    // ------------------------------------------------------------------ helpers
    private fun line(indent: Int, text: String) {
        out.append("    ".repeat(indent)).append(text).append('\n')
    }

    private fun containsValueReturn(stmts: List<Stmt>): Boolean = stmts.any { s ->
        when (s) {
            is Stmt.Return -> s.value != null
            is Stmt.If -> containsValueReturn(s.thenBody) || containsValueReturn(s.elseBody)
            is Stmt.While -> containsValueReturn(s.body)
            is Stmt.ForRange -> containsValueReturn(s.body)
            is Stmt.ForEach -> containsValueReturn(s.body)
            is Stmt.Block -> containsValueReturn(s.body)
            else -> false
        }
    }

    private fun effectiveVarType(decl: Stmt.VarDecl): TypeRef? {
        val t = decl.type
        if (t != null && t.base != TypeBase.UNKNOWN) return t
        val inferred = TypeNames.inferLiteralType(decl.init)
        if (inferred != null) return inferred
        return t
    }

    private fun varInfo(type: TypeRef?): VarInfo {
        if (type == null) return VarInfo(TypeBase.UNKNOWN)
        return VarInfo(type.base, type.element)
    }

    private fun hintOf(env: Map<String, VarInfo>, name: String?): TypeRef? {
        if (name == null) return null
        val v = env[name] ?: return null
        return TypeRef(v.base, v.elem)
    }

    // ---- target type names ----
    private fun kotlinBase(base: TypeBase): String = when (base) {
        TypeBase.INT -> "Int"; TypeBase.LONG -> "Long"; TypeBase.FLOAT -> "Float"; TypeBase.DOUBLE -> "Double"
        TypeBase.BOOL -> "Boolean"; TypeBase.STRING -> "String"; TypeBase.VOID -> "Unit"
        TypeBase.LIST -> "List<Any>"; TypeBase.UNKNOWN -> "Any"
    }
    private fun kotlinType(t: TypeRef?): String {
        if (t == null || t.base == TypeBase.UNKNOWN) return "Any"
        if (t.base == TypeBase.LIST) return "List<${if (t.element == null || t.element == TypeBase.UNKNOWN || t.element == TypeBase.LIST) "Any" else kotlinBase(t.element)}>"
        return kotlinBase(t.base)
    }

    private fun javaElem(base: TypeBase?): String = when (base) {
        TypeBase.INT -> "int"; TypeBase.LONG -> "long"; TypeBase.FLOAT -> "float"; TypeBase.DOUBLE -> "double"
        TypeBase.BOOL -> "boolean"; TypeBase.STRING -> "String"; else -> "Object"
    }
    private fun javaType(t: TypeRef?): String {
        if (t == null || t.base == TypeBase.UNKNOWN) return "Object"
        if (t.base == TypeBase.LIST) return javaElem(if (t.element == TypeBase.LIST) null else t.element) + "[]"
        return when (t.base) {
            TypeBase.INT -> "int"; TypeBase.LONG -> "long"; TypeBase.FLOAT -> "float"; TypeBase.DOUBLE -> "double"
            TypeBase.BOOL -> "boolean"; TypeBase.STRING -> "String"; TypeBase.VOID -> "void"; else -> "Object"
        }
    }

    private fun cppElem(base: TypeBase?): String = when (base) {
        TypeBase.INT -> "int"; TypeBase.LONG -> "long long"; TypeBase.FLOAT -> "float"; TypeBase.DOUBLE -> "double"
        TypeBase.BOOL -> "bool"; TypeBase.STRING -> "std::string"; else -> "int"
    }
    private fun cppType(t: TypeRef?): String {
        if (t == null || t.base == TypeBase.UNKNOWN) return "auto"
        if (t.base == TypeBase.LIST) return "std::vector<${cppElem(if (t.element == TypeBase.LIST) null else t.element)}>"
        return when (t.base) {
            TypeBase.INT -> "int"; TypeBase.LONG -> "long long"; TypeBase.FLOAT -> "float"; TypeBase.DOUBLE -> "double"
            TypeBase.BOOL -> "bool"; TypeBase.STRING -> "std::string"; TypeBase.VOID -> "void"; else -> "auto"
        }
    }

    private fun pyType(t: TypeRef?): String? {
        if (t == null) return null
        return when (t.base) {
            TypeBase.INT, TypeBase.LONG -> "int"; TypeBase.FLOAT, TypeBase.DOUBLE -> "float"; TypeBase.BOOL -> "bool"
            TypeBase.STRING -> "str"; TypeBase.LIST -> "List[${t.element?.let { pyType(TypeRef(it)) } ?: "object"}]"
            TypeBase.VOID -> "None"; TypeBase.UNKNOWN -> null
        }
    }

    private fun quote(value: String): String = buildString(value.length + 2) {
        append('"')
        for (ch in value) when (ch) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
        }
        append('"')
    }

    // ------------------------------------------------------------------ expressions
    private fun renderExpr(expr: Expr?, env: Map<String, VarInfo>, hint: TypeRef? = null): String {
        if (expr == null) return ""
        return renderTokens(expr.tokens, env, hint)
    }

    private fun renderTokens(tokens: List<ETok>, env: Map<String, VarInfo>, hint: TypeRef?): String {
        val sb = StringBuilder()
        fun needsSpace(): Boolean {
            if (sb.isEmpty()) return false
            val last = sb.last()
            return !(last == ' ' || last == '(' || last == '[' || last == '.' || last == '!' || last == '~')
        }
        fun value(text: String) {
            if (text.isEmpty()) return
            if (needsSpace()) sb.append(' ')
            sb.append(text)
        }
        fun open(text: String) { while (sb.isNotEmpty() && sb.last() == ' ') sb.setLength(sb.length - 1); sb.append(text) }
        fun binary(op: String) { while (sb.isNotEmpty() && sb.last() == ' ') sb.setLength(sb.length - 1); if (sb.isNotEmpty()) sb.append(' '); sb.append(op).append(' ') }

        var i = 0
        while (i < tokens.size) {
            val t = tokens[i]
            when (t) {
                is ETok.Id -> {
                    if (t.name == "len" && (tokens.getOrNull(i + 1) as? ETok.Sym)?.text == "(") {
                        val close = matchingToken(tokens, i + 1, "(", ")")
                        if (close > i + 1) {
                            val argTokens = tokens.subList(i + 2, close)
                            val arg = renderTokens(argTokens, env, null)
                            val simple = (argTokens.singleOrNull() as? ETok.Id)?.name
                            val isStringLiteral = argTokens.singleOrNull() is ETok.Str
                            val simpleWrap = if (argTokens.size <= 1) arg else "($arg)"
                            when (target) {
                                SourceLanguage.PYTHON -> value("len($arg)")
                                SourceLanguage.JAVASCRIPT -> value("$simpleWrap.length")
                                SourceLanguage.KOTLIN -> value("$simpleWrap.count()")
                                SourceLanguage.CPP -> value("$simpleWrap.size()")
                                SourceLanguage.JAVA -> when {
                                    isStringLiteral -> value("$arg.length()")
                                    simple != null && env[simple]?.base == TypeBase.STRING -> value("$arg.length()")
                                    simple != null && env[simple] != null && env[simple]?.base != TypeBase.UNKNOWN -> value("$arg.length")
                                    else -> {
                                        diag.note("len(x) was mapped to x.length for Java arrays; if x is a String use x.length(), if a collection use x.size().")
                                        value("$simpleWrap.length")
                                    }
                                }
                            }
                            i = close + 1
                            continue
                        }
                    }
                    value(
                        when (t.name) {
                            "true" -> if (target == SourceLanguage.PYTHON) "True" else "true"
                            "false" -> if (target == SourceLanguage.PYTHON) "False" else "false"
                            "null" -> when (target) {
                                SourceLanguage.PYTHON -> "None"; SourceLanguage.CPP -> "nullptr"; else -> "null"
                            }
                            "this" -> if (target == SourceLanguage.PYTHON) "self" else "this"
                            else -> t.name
                        }
                    )
                }
                is ETok.Num -> value(t.raw)
                is ETok.Str -> value(quote(t.value))
                is ETok.Sym -> {
                    when (t.text) {
                        "(" -> open("(")
                        ")" -> open(")")
                        "[" -> {
                            val isLiteral = isListLiteralStart(tokens, i)
                            if (!isLiteral) { open("["); i++; continue }
                            val close = matchingToken(tokens, i, "[", "]")
                            if (close < 0) { open("["); i++; continue }
                            val inner = tokens.subList(i + 1, close)
                            val parts = splitTopLevel(inner, ",").filter { it.isNotEmpty() }
                            val firstTokens = parts.firstOrNull() ?: emptyList()
                            val inferredElem = TypeNames.inferLiteralType(Expr(firstTokens))?.base
                            val hintElem = hint?.takeIf { it.base == TypeBase.LIST }?.element
                            when (target) {
                                SourceLanguage.JAVASCRIPT, SourceLanguage.PYTHON -> {
                                    open("[")
                                    sb.append(renderTokens(inner, env, hint?.element?.let { TypeRef(it) }))
                                    open("]")
                                }
                                SourceLanguage.KOTLIN -> {
                                    open("mutableListOf(")
                                    sb.append(renderTokens(inner, env, null))
                                    open(")")
                                }
                                SourceLanguage.JAVA -> {
                                    val elem = hintElem ?: inferredElem
                                    val javaElemType = javaElem(if (elem == TypeBase.LIST) null else elem)
                                    open("new $javaElemType[]{")
                                    sb.append(renderTokens(inner, env, elem?.let { TypeRef(it) }))
                                    open("}")
                                }
                                SourceLanguage.CPP -> {
                                    var elem = hintElem ?: inferredElem
                                    if (elem == null || elem == TypeBase.LIST) {
                                        if (elem == null) diag.unsupported("A list literal without a known element type was generated as std::vector<int> for C++.")
                                        elem = TypeBase.INT
                                    }
                                    open("std::vector<${cppElem(elem)}>{")
                                    sb.append(renderTokens(inner, env, TypeRef(elem)))
                                    open("}")
                                }
                            }
                            i = close + 1
                            continue
                        }
                        "]" -> open("]")
                        "," -> { while (sb.isNotEmpty() && sb.last() == ' ') sb.setLength(sb.length - 1); sb.append(", ") }
                        "." -> { while (sb.isNotEmpty() && sb.last() == ' ') sb.setLength(sb.length - 1); sb.append('.') }
                        "!" -> {
                            if (target == SourceLanguage.PYTHON) {
                                if (needsSpace()) sb.append(' ')
                                sb.append("not ")
                                if ((tokens.getOrNull(i + 1) as? ETok.Sym)?.text != "(") {
                                    diag.note("'!' was translated to Python 'not'; check precedence in complex conditions.")
                                }
                            } else {
                                while (sb.isNotEmpty() && sb.last() == ' ') sb.setLength(sb.length - 1)
                                sb.append('!')
                            }
                        }
                        "&&" -> binary(if (target == SourceLanguage.PYTHON) "and" else "&&")
                        "||" -> binary(if (target == SourceLanguage.PYTHON) "or" else "||")
                        "==", "!=", "<", ">", "<=", ">=", "+", "-", "*", "/", "%", "=", "+=", "-=", "*=", "/=", "%=",
                        "&", "|", "^", "<<", ">>", "&=", "|=", "^=", "<<=", ">>=", "**" -> binary(t.text)
                        "~" -> { open("~"); sb.append("") }
                        "++", "--" -> { while (sb.isNotEmpty() && sb.last() == ' ') sb.setLength(sb.length - 1); sb.append(t.text) }
                        else -> value(t.text)
                    }
                }
            }
            i++
        }
        return sb.toString().trim()
    }

    private fun isListLiteralStart(tokens: List<ETok>, index: Int): Boolean {
        val prev = tokens.getOrNull(index - 1) ?: return true
        if (prev is ETok.Sym) {
            return prev.text in setOf("(", "[", "{", ",", "=", "+=", "-=", "*=", "/=", "%=", "&&", "||", "!", "==", "!=", "<", ">", "<=", ">=", "+", "-", "*", "/", "%", ":", "?")
        }
        return false
    }

    private fun matchingToken(tokens: List<ETok>, openIdx: Int, open: String, close: String): Int {
        var depth = 0
        for (i in openIdx until tokens.size) {
            val s = tokens[i] as? ETok.Sym ?: continue
            if (s.text == open) depth++
            if (s.text == close) { depth--; if (depth == 0) return i }
        }
        return -1
    }

    private fun adjustNumExpr(expr: Expr, env: Map<String, VarInfo>, delta: Int): String {
        val single = expr.tokens.singleOrNull()
        if (single is ETok.Num) {
            val v = single.raw.toLongOrNull()
            if (v != null) return (v + delta).toString()
        }
        return if (delta >= 0) "(${renderExpr(expr, env)}+$delta)" else "(${renderExpr(expr, env)}$delta)"
    }

    private fun negateStep(step: Expr, env: Map<String, VarInfo>): String {
        val single = step.tokens.singleOrNull()
        if (single is ETok.Num) return "-${single.raw}"
        return "-(${renderExpr(step, env)})"
    }

    private fun isOne(expr: Expr): Boolean = (expr.tokens.singleOrNull() as? ETok.Num)?.raw == "1"

    // ------------------------------------------------------------------ statements
    private fun renderStmts(stmts: List<Stmt>, indent: Int, env: MutableMap<String, VarInfo>, pyClass: String? = null) {
        stmts.forEach { renderStmt(it, indent, env, pyClass) }
    }

    private fun renderStmt(stmt: Stmt, indent: Int, env: MutableMap<String, VarInfo>, pyClass: String? = null) {
        when (stmt) {
            is Stmt.Block -> renderStmts(stmt.body, indent, env, pyClass)
            is Stmt.VarDecl -> renderVarDecl(stmt, indent, env)
            is Stmt.Assign -> renderAssign(stmt, indent, env)
            is Stmt.If -> renderIf(stmt, indent, env)
            is Stmt.While -> renderWhile(stmt, indent, env)
            is Stmt.ForRange -> renderForRange(stmt, indent, env)
            is Stmt.ForEach -> renderForEach(stmt, indent, env)
            is Stmt.Return -> {
                val value = stmt.value
                when (target) {
                    SourceLanguage.PYTHON -> line(indent, if (value == null) "return" else "return ${renderExpr(value, env)}")
                    else -> line(indent, if (value == null) "return;" else "return ${renderExpr(value, env)};")
                }
            }
            Stmt.Break -> line(indent, if (target == SourceLanguage.PYTHON) "break" else "break;")
            Stmt.Continue -> line(indent, if (target == SourceLanguage.PYTHON) "continue" else "continue;")
            is Stmt.Print -> renderPrint(stmt, indent, env)
            is Stmt.ExprStmt -> {
                val text = renderExpr(stmt.expr, env)
                when (target) {
                    SourceLanguage.PYTHON -> line(indent, text)
                    else -> line(indent, "$text;")
                }
            }
        }
    }

    private fun renderVarDecl(decl: Stmt.VarDecl, indent: Int, env: MutableMap<String, VarInfo>) {
        val type = effectiveVarType(decl)
        val init = decl.init
        when (target) {
            SourceLanguage.KOTLIN -> {
                var kw = if (decl.mutable) "var" else "val"
                val text = when {
                    init != null && type != null && type.base != TypeBase.UNKNOWN -> "$kw ${decl.name}: ${kotlinType(type)} = ${renderExpr(init, env, type)}"
                    init != null -> "$kw ${decl.name} = ${renderExpr(init, env)}"
                    type != null && type.base != TypeBase.UNKNOWN -> {
                        if (!decl.mutable) { diag.note("Uninitialized immutable variable '${decl.name}' was declared as 'var' in Kotlin."); kw = "var" }
                        "$kw ${decl.name}: ${kotlinType(type)}"
                    }
                    else -> {
                        diag.unsupported("Variable '${decl.name}' has no type or initializer; declared as 'var ${decl.name}: Any? = null' in Kotlin.")
                        "var ${decl.name}: Any? = null"
                    }
                }
                line(indent, text)
                env[decl.name] = varInfo(type).copy(mutable = decl.mutable)
            }
            SourceLanguage.JAVA -> {
                val text = when {
                    init != null && type != null && type.base != TypeBase.UNKNOWN -> "${javaType(type)} ${decl.name} = ${renderExpr(init, env, type)};"
                    init != null -> "var ${decl.name} = ${renderExpr(init, env)};"
                    type != null && type.base != TypeBase.UNKNOWN -> "${javaType(type)} ${decl.name};"
                    else -> {
                        diag.unsupported("Variable '${decl.name}' has no type or initializer; declared as Object in Java.")
                        "Object ${decl.name} = null;"
                    }
                }
                line(indent, text)
                env[decl.name] = varInfo(type).copy(mutable = decl.mutable)
            }
            SourceLanguage.CPP -> {
                val text = when {
                    type != null && type.base != TypeBase.UNKNOWN -> {
                        val base = "${cppType(type)} ${decl.name}"
                        if (init != null) "$base = ${renderExpr(init, env, type)};" else "$base;"
                    }
                    init != null -> "auto ${decl.name} = ${renderExpr(init, env)};"
                    else -> {
                        diag.unsupported("Variable '${decl.name}' has no type or initializer; declared as auto with value 0 in C++.")
                        "auto ${decl.name} = 0;"
                    }
                }
                line(indent, text)
                env[decl.name] = varInfo(type).copy(mutable = decl.mutable)
            }
            SourceLanguage.PYTHON -> {
                val annotation = if (type != null && type.base != TypeBase.UNKNOWN && decl.type?.explicit == true) pyType(type) else null
                val text = if (init != null) {
                    "${decl.name}${if (annotation != null) ": $annotation" else ""} = ${renderExpr(init, env, null)}"
                } else {
                    diag.note("Uninitialized variable '${decl.name}' was initialized to None for Python.")
                    "${decl.name}${if (annotation != null) ": $annotation" else ""} = None"
                }
                line(indent, text)
                env[decl.name] = varInfo(type).copy(mutable = true)
            }
            SourceLanguage.JAVASCRIPT -> {
                // 'let' is used for every local so later assignments from Python-style sources stay valid.
                val text = if (init != null) "let ${decl.name} = ${renderExpr(init, env)};" else "let ${decl.name};"
                line(indent, text)
                env[decl.name] = varInfo(type).copy(mutable = true)
            }
        }
    }

    private fun renderAssign(assign: Stmt.Assign, indent: Int, env: MutableMap<String, VarInfo>) {
        val simple = assign.target.simpleId()
        val known = simple != null && env.containsKey(simple)
        if (simple != null && !known && assign.op == "=") {
            val value = renderExpr(assign.value, env)
            val inferred = TypeNames.inferLiteralType(assign.value)
            when (target) {
                SourceLanguage.KOTLIN -> { line(indent, "var $simple = $value"); env[simple] = VarInfo(inferred?.base ?: TypeBase.UNKNOWN, inferred?.element) }
                SourceLanguage.JAVA -> { line(indent, "var $simple = $value;"); env[simple] = VarInfo(inferred?.base ?: TypeBase.UNKNOWN, inferred?.element) }
                SourceLanguage.CPP -> { line(indent, "auto $simple = $value;"); env[simple] = VarInfo(inferred?.base ?: TypeBase.UNKNOWN, inferred?.element) }
                SourceLanguage.JAVASCRIPT -> { line(indent, "let $simple = $value;"); env[simple] = VarInfo(inferred?.base ?: TypeBase.UNKNOWN, inferred?.element) }
                SourceLanguage.PYTHON -> { line(indent, "$simple = $value"); env[simple] = VarInfo(inferred?.base ?: TypeBase.UNKNOWN, inferred?.element) }
            }
            return
        }
        if (simple != null && !known && assign.op != "=" && target != SourceLanguage.PYTHON) {
            diag.unsupported("Variable '$simple' is updated with '${assign.op}' before it is declared; the generated code may need a declaration.")
        }
        val lhs = renderExpr(assign.target, env, hintOf(env, simple))
        val rhs = renderExpr(assign.value, env, hintOf(env, simple))
        val text = if (target == SourceLanguage.PYTHON) "$lhs ${assign.op} $rhs" else "$lhs ${assign.op} $rhs;"
        line(indent, text)
        if (simple != null && !env.containsKey(simple)) env[simple] = VarInfo(TypeNames.inferLiteralType(assign.value)?.base ?: TypeBase.UNKNOWN)
    }

    private fun renderPrint(print: Stmt.Print, indent: Int, env: MutableMap<String, VarInfo>) {
        val values = print.values.map { renderExpr(it, env) }
        val sep = print.separator
        when (target) {
            SourceLanguage.PYTHON -> {
                val args = values.joinToString(", ")
                val sepArg = if (sep != " " && values.size > 1) ", sep=${quote(sep)}" else ""
                val endArg = if (!print.newline) ", end=\"\"" else ""
                line(indent, "print($args$sepArg$endArg)")
            }
            SourceLanguage.KOTLIN -> {
                val text = when {
                    values.isEmpty() -> if (print.newline) "println()" else "print(\"\")"
                    values.size == 1 -> if (print.newline) "println(${values[0]})" else "print(${values[0]})"
                    else -> {
                        val joined = "listOf(${values.joinToString(", ")}).joinToString(${quote(sep)})"
                        if (print.newline) "println($joined)" else "print($joined)"
                    }
                }
                line(indent, text)
            }
            SourceLanguage.JAVA -> {
                val text = when {
                    values.isEmpty() -> if (print.newline) "System.out.println();" else "System.out.print(\"\");"
                    values.size == 1 -> "System.out.${if (print.newline) "println" else "print"}(${values[0]});"
                    else -> {
                        val firstIsString = print.values.first().isStringLiteral()
                        val joined = values.joinToString(if (sep.isEmpty()) " + " else " + ${quote(sep)} + ")
                        val prefix = if (firstIsString) "" else "\"\" + "
                        "System.out.${if (print.newline) "println" else "print"}($prefix$joined);"
                    }
                }
                line(indent, text)
            }
            SourceLanguage.CPP -> {
                val sb = StringBuilder("std::cout")
                values.forEach { sb.append(" << ").append(it) }
                if (print.newline) sb.append(" << std::endl") else if (values.isEmpty()) sb.append(" << \"\"")
                sb.append(';')
                line(indent, sb.toString())
            }
            SourceLanguage.JAVASCRIPT -> {
                val text = when {
                    print.newline -> if (values.size > 1 && sep != " ") "console.log([${values.joinToString(", ")}].join(${quote(sep)}));" else "console.log(${values.joinToString(", ")});"
                    values.isEmpty() -> "process.stdout.write(\"\");"
                    values.size == 1 -> "process.stdout.write(String(${values[0]}));"
                    else -> "process.stdout.write([${values.joinToString(", ")}].join(${quote(sep)}));"
                }
                line(indent, text)
            }
        }
    }

    private fun renderIf(stmt: Stmt.If, indent: Int, env: MutableMap<String, VarInfo>) {
        when (target) {
            SourceLanguage.PYTHON -> {
                line(indent, "if ${renderExpr(stmt.cond, env)}:")
                if (stmt.thenBody.isEmpty()) line(indent + 1, "pass") else renderStmts(stmt.thenBody, indent + 1, env)
                var currentElse = stmt.elseBody
                while (currentElse.isNotEmpty()) {
                    val single = currentElse.singleOrNull()
                    if (single is Stmt.If) {
                        line(indent, "elif ${renderExpr(single.cond, env)}:")
                        if (single.thenBody.isEmpty()) line(indent + 1, "pass") else renderStmts(single.thenBody, indent + 1, env)
                        currentElse = single.elseBody
                    } else {
                        line(indent, "else:")
                        renderStmts(currentElse, indent + 1, env)
                        currentElse = emptyList()
                    }
                }
            }
            else -> {
                line(indent, "if (${renderExpr(stmt.cond, env)}) {")
                renderStmts(stmt.thenBody, indent + 1, env)
                var currentElse = stmt.elseBody
                while (true) {
                    if (currentElse.isEmpty()) {
                        line(indent, "}")
                        break
                    }
                    val single = currentElse.singleOrNull()
                    if (single is Stmt.If) {
                        line(indent, "} else if (${renderExpr(single.cond, env)}) {")
                        renderStmts(single.thenBody, indent + 1, env)
                        currentElse = single.elseBody
                    } else {
                        line(indent, "} else {")
                        renderStmts(currentElse, indent + 1, env)
                        line(indent, "}")
                        break
                    }
                }
            }
        }
    }

    private fun renderWhile(stmt: Stmt.While, indent: Int, env: MutableMap<String, VarInfo>) {
        if (target == SourceLanguage.PYTHON) {
            line(indent, "while ${renderExpr(stmt.cond, env)}:")
            if (stmt.body.isEmpty()) line(indent + 1, "pass") else renderStmts(stmt.body, indent + 1, env)
        } else {
            line(indent, "while (${renderExpr(stmt.cond, env)}) {")
            renderStmts(stmt.body, indent + 1, env)
            line(indent, "}")
        }
    }

    private fun renderForRange(stmt: Stmt.ForRange, indent: Int, env: MutableMap<String, VarInfo>) {
        val start = renderExpr(stmt.start, env)
        val end = renderExpr(stmt.end, env)
        val step = renderExpr(stmt.step, env)
        when (target) {
            SourceLanguage.PYTHON -> {
                val endAdj: String
                val stepText: String
                if (!stmt.descending) {
                    endAdj = if (stmt.op == "<=") adjustNumExpr(stmt.end, env, 1) else end
                    stepText = if (isOne(stmt.step)) "" else ", $step"
                } else {
                    // range(start, stop, -step) is exclusive of stop.
                    endAdj = if (stmt.op == ">=") adjustNumExpr(stmt.end, env, -1) else end
                    stepText = ", ${negateStep(stmt.step, env)}"
                }
                line(indent, "for ${stmt.varName} in range($start, $endAdj$stepText):")
            }
            SourceLanguage.KOTLIN -> {
                val range = if (!stmt.descending) {
                    when (stmt.op) {
                        "<" -> "$start until $end"
                        else -> "$start..${if (stmt.op == "<=") end else end}"
                    }
                } else {
                    val endAdj = if (stmt.op == ">") adjustNumExpr(stmt.end, env, 1) else end
                    "$start downTo $endAdj"
                }
                val stepPart = if (isOne(stmt.step)) "" else " step $step"
                line(indent, "for (${stmt.varName} in $range$stepPart) {")
            }
            SourceLanguage.JAVA, SourceLanguage.CPP, SourceLanguage.JAVASCRIPT -> {
                val initPrefix = when (target) {
                    SourceLanguage.JAVA -> "var"; SourceLanguage.CPP -> "auto"; else -> "let"
                }
                val update = when {
                    isOne(stmt.step) && !stmt.descending -> "${stmt.varName}++"
                    isOne(stmt.step) && stmt.descending -> "${stmt.varName}--"
                    stmt.descending -> "${stmt.varName} -= $step"
                    else -> "${stmt.varName} += $step"
                }
                line(indent, "for ($initPrefix ${stmt.varName} = $start; ${stmt.varName} ${stmt.op} $end; $update) {")
            }
        }
        env[stmt.varName] = VarInfo(TypeBase.INT)
        if (stmt.body.isEmpty() && target == SourceLanguage.PYTHON) line(indent + 1, "pass") else renderStmts(stmt.body, indent + 1, env)
        if (target != SourceLanguage.PYTHON) line(indent, "}")
    }

    private fun renderForEach(stmt: Stmt.ForEach, indent: Int, env: MutableMap<String, VarInfo>) {
        val collName = stmt.collection.simpleId()
        val collInfo = collName?.let { env[it] }
        val elemBase: TypeBase? = if (collInfo?.base == TypeBase.LIST) collInfo.elem else null
        val coll = renderExpr(stmt.collection, env)
        when (target) {
            SourceLanguage.PYTHON -> line(indent, "for ${stmt.varName} in $coll:")
            SourceLanguage.KOTLIN -> line(indent, "for (${stmt.varName} in $coll) {")
            SourceLanguage.JAVA -> line(indent, "for (var ${stmt.varName} : $coll) {")
            SourceLanguage.CPP -> line(indent, "for (auto ${stmt.varName} : $coll) {")
            SourceLanguage.JAVASCRIPT -> line(indent, "for (let ${stmt.varName} of $coll) {")
        }
        env[stmt.varName] = VarInfo(elemBase ?: TypeBase.UNKNOWN, mutable = true)
        if (stmt.body.isEmpty() && target == SourceLanguage.PYTHON) line(indent + 1, "pass") else renderStmts(stmt.body, indent + 1, env)
        if (target != SourceLanguage.PYTHON) line(indent, "}")
    }

    // ------------------------------------------------------------------ functions
    private fun functionNeedsAnyReturn(fn: Function): Boolean = containsValueReturn(fn.body)

    private fun renderFunction(fn: Function, indent: Int, javaClass: Boolean = false) {
        val env = mutableMapOf<String, VarInfo>()
        when (target) {
            SourceLanguage.KOTLIN -> {
                val params = fn.params.joinToString(", ") { p ->
                    val type = p.type
                    if (type == null || type.base == TypeBase.UNKNOWN) {
                        diag.unsupported("Untyped parameter '${p.name}' of '${fn.name}' was mapped to Any for Kotlin.")
                        "${p.name}: Any"
                    } else "${p.name}: ${kotlinType(type)}"
                }
                var ret = fn.returnType
                val needsValue = functionNeedsAnyReturn(fn)
                val retText: String = when {
                    ret == null || ret.base == TypeBase.UNKNOWN -> {
                        if (needsValue) {
                            diag.unsupported("Return type of '${fn.name}' is dynamic and was mapped to Any for Kotlin.")
                            "Any"
                        } else "Unit"
                    }
                    ret.base == TypeBase.VOID -> "Unit"
                    else -> kotlinType(ret)
                }
                fn.params.forEach { env[it.name] = varInfo(it.type) }
                line(indent, "fun ${fn.name}($params): $retText {")
                renderStmts(fn.body, indent + 1, env)
                line(indent, "}")
                out.append('\n')
            }
            SourceLanguage.JAVA -> {
                val params = fn.params.joinToString(", ") { p ->
                    val type = p.type
                    if (type == null || type.base == TypeBase.UNKNOWN) {
                        diag.unsupported("Untyped parameter '${p.name}' of '${fn.name}' was mapped to Object for Java.")
                        "Object ${p.name}"
                    } else "${javaType(type)} ${p.name}"
                }
                var ret = fn.returnType
                val needsValue = functionNeedsAnyReturn(fn)
                val retText: String = when {
                    ret == null || ret.base == TypeBase.UNKNOWN -> {
                        if (needsValue) {
                            diag.unsupported("Return type of '${fn.name}' is dynamic and was mapped to Object for Java.")
                            "Object"
                        } else "void"
                    }
                    ret.base == TypeBase.VOID -> "void"
                    else -> javaType(ret)
                }
                fn.params.forEach { env[it.name] = varInfo(it.type) }
                val static = if (javaClass) "public static " else ""
                line(indent, "${static}${retText} ${fn.name}($params) {")
                renderStmts(fn.body, indent + 1, env)
                line(indent, "}")
                out.append('\n')
            }
            SourceLanguage.CPP -> {
                val params = fn.params.joinToString(", ") { p ->
                    val type = p.type
                    if (type == null || type.base == TypeBase.UNKNOWN) {
                        diag.unsupported("Untyped parameter '${p.name}' of '${fn.name}' was mapped to auto for C++ (requires C++20 for parameter auto).")
                        "auto ${p.name}"
                    } else "${cppType(type)} ${p.name}"
                }
                var ret = fn.returnType
                val needsValue = functionNeedsAnyReturn(fn)
                val retText: String = when {
                    fn.name == "main" && (ret == null || ret.base == TypeBase.VOID) -> "int"
                    ret == null || ret.base == TypeBase.UNKNOWN -> {
                        if (needsValue) {
                            diag.note("Return type of '${fn.name}' is deduced with auto for C++.")
                            "auto"
                        } else "void"
                    }
                    ret.base == TypeBase.VOID -> "void"
                    else -> cppType(ret)
                }
                fn.params.forEach { env[it.name] = varInfo(it.type) }
                val signatureParams = if (fn.name == "main" && fn.params.isEmpty()) "int argc, char** argv" else params
                line(indent, "$retText ${fn.name}($signatureParams) {")
                renderStmts(fn.body, indent + 1, env)
                if (fn.name == "main") line(indent + 1, "return 0;")
                line(indent, "}")
                out.append('\n')
            }
            SourceLanguage.PYTHON -> {
                val params = fn.params.joinToString(", ") { p ->
                    val hint = pyType(p.type)?.takeIf { it != "None" }
                    if (hint != null) "${p.name}: $hint" else p.name
                }
                var ret = fn.returnType
                val hint = pyType(ret)?.takeIf { it != "None" }
                fn.params.forEach { env[it.name] = varInfo(it.type) }
                line(indent, "def ${fn.name}($params)${if (hint != null) " -> $hint" else ""}:")
                if (fn.body.isEmpty()) line(indent + 1, "pass") else renderStmts(fn.body, indent + 1, env)
                out.append('\n')
            }
            SourceLanguage.JAVASCRIPT -> {
                val params = fn.params.joinToString(", ") { it.name }
                fn.params.forEach { env[it.name] = varInfo(it.type) }
                line(indent, "function ${fn.name}($params) {")
                renderStmts(fn.body, indent + 1, env)
                line(indent, "}")
                out.append('\n')
            }
        }
    }

    // ------------------------------------------------------------------ top-level layout
    private fun renderKotlin(program: Program) {
        program.functions.forEach { renderFunction(it, 0) }
        if (program.topLevel.isNotEmpty()) {
            if (program.functions.any { it.name == "main" }) {
                diag.unsupported("Top-level statements were skipped for Kotlin because a main function already exists.")
            } else {
                val env = mutableMapOf<String, VarInfo>()
                line(0, "fun main() {")
                renderStmts(program.topLevel, 1, env)
                line(0, "}")
                out.append('\n')
            }
        }
    }

    private fun renderJava(program: Program) {
        line(0, "public class Main {")
        program.functions.forEach { renderFunction(it, 1, javaClass = true) }
        if (program.topLevel.isNotEmpty()) {
            if (program.functions.any { it.name == "main" && it.params.isEmpty() }) {
                diag.unsupported("Top-level statements were emitted as a separate main method for Java; the existing main function may conflict.")
            }
            val env = mutableMapOf<String, VarInfo>()
            line(1, "public static void main(String[] args) {")
            renderStmts(program.topLevel, 2, env)
            line(1, "}")
            out.append('\n')
        }
        line(0, "}")
    }

    private fun renderCpp(program: Program) {
        line(0, "#include <algorithm>")
        line(0, "#include <iostream>")
        line(0, "#include <string>")
        line(0, "#include <vector>")
        out.append('\n')
        // Prototypes so functions can call each other regardless of order.
        program.functions.forEach { fn ->
            val ret = cppReturnType(fn)
            val params = fn.params.joinToString(", ") { p -> cppParamType(p) + " " + p.name }
            line(0, "$ret ${fn.name}($params);")
        }
        if (program.functions.isNotEmpty()) out.append('\n')
        program.functions.forEach { renderFunction(it, 0) }
        if (program.topLevel.isNotEmpty()) {
            if (program.functions.any { it.name == "main" }) {
                diag.unsupported("Top-level statements were skipped for C++ because a main function already exists.")
            } else {
                val env = mutableMapOf<String, VarInfo>()
                line(0, "int main() {")
                renderStmts(program.topLevel, 1, env)
                line(1, "return 0;")
                line(0, "}")
                out.append('\n')
            }
        }
    }

    private fun cppReturnType(fn: Function): String {
        val ret = fn.returnType
        return when {
            fn.name == "main" && (ret == null || ret.base == TypeBase.VOID) -> "int"
            ret == null || ret.base == TypeBase.UNKNOWN -> if (functionNeedsAnyReturn(fn)) "auto" else "void"
            ret.base == TypeBase.VOID -> "void"
            else -> cppType(ret)
        }
    }

    private fun cppParamType(p: Param): String {
        val t = p.type
        return if (t == null || t.base == TypeBase.UNKNOWN) {
            diag.unsupported("Untyped parameter '${p.name}' was mapped to auto for C++ (requires C++20 for parameter auto).")
            "auto"
        } else cppType(t)
    }

    private fun renderPython(program: Program) {
        if (program.functions.isNotEmpty() && program.topLevel.isNotEmpty()) diag.note("Functions are emitted before top-level statements so Python can resolve them.")
        program.functions.forEach { renderFunction(it, 0) }
        if (program.topLevel.isNotEmpty()) {
            val env = mutableMapOf<String, VarInfo>()
            renderStmts(program.topLevel, 0, env)
            out.append('\n')
        }
    }

    private fun renderJavascript(program: Program) {
        program.functions.forEach { renderFunction(it, 0) }
        if (program.topLevel.isNotEmpty()) {
            val env = mutableMapOf<String, VarInfo>()
            renderStmts(program.topLevel, 0, env)
            out.append('\n')
        }
    }
}
