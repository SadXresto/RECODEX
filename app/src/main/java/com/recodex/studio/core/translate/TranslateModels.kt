package com.recodex.studio.core.translate

enum class SourceLanguage(val id: String, val label: String, val extensions: List<String>) {
    KOTLIN("kotlin", "Kotlin", listOf("kt", "kts")),
    JAVA("java", "Java", listOf("java")),
    CPP("cpp", "C++", listOf("cpp", "cc", "cxx", "h", "hpp")),
    PYTHON("python", "Python", listOf("py")),
    JAVASCRIPT("javascript", "JavaScript", listOf("js", "mjs")),
}

enum class TypeBase { INT, LONG, FLOAT, DOUBLE, BOOL, STRING, LIST, VOID, UNKNOWN }

data class TypeRef(val base: TypeBase, val element: TypeBase? = null, val explicit: Boolean = true) {
    companion object {
        val UNKNOWN = TypeRef(TypeBase.UNKNOWN, null, false)
        val VOID = TypeRef(TypeBase.VOID, null, true)
        fun list(element: TypeBase?): TypeRef = TypeRef(TypeBase.LIST, element, true)
    }
}

sealed interface ETok {
    data class Id(val name: String) : ETok
    data class Num(val raw: String) : ETok
    data class Str(val value: String) : ETok
    data class Sym(val text: String) : ETok
}

data class Expr(val tokens: List<ETok>) {
    fun simpleId(): String? = (tokens.singleOrNull() as? ETok.Id)?.name
    fun isBareTrue(): Boolean = simpleId() == "true"
    fun isStringLiteral(): Boolean = tokens.singleOrNull() is ETok.Str
    fun containsSymbol(sym: String): Boolean = tokens.any { it is ETok.Sym && it.text == sym }
    fun describe(): String = tokens.joinToString(" ") { t ->
        when (t) {
            is ETok.Id -> t.name
            is ETok.Num -> t.raw
            is ETok.Str -> "\"${t.value}\""
            is ETok.Sym -> t.text
        }
    }
}

sealed interface Stmt {
    data class VarDecl(val name: String, val type: TypeRef?, val mutable: Boolean, val init: Expr?) : Stmt
    data class Assign(val target: Expr, val op: String, val value: Expr) : Stmt
    data class If(val cond: Expr, val thenBody: List<Stmt>, val elseBody: List<Stmt>) : Stmt
    data class While(val cond: Expr, val body: List<Stmt>) : Stmt
    data class ForRange(
        val varName: String,
        val start: Expr,
        val end: Expr,
        val op: String, // "<", "<=", ">", ">="
        val step: Expr, // positive magnitude
        val descending: Boolean,
        val body: List<Stmt>,
    ) : Stmt
    data class ForEach(val varName: String, val collection: Expr, val body: List<Stmt>) : Stmt
    data class Return(val value: Expr?) : Stmt
    data class Print(val values: List<Expr>, val newline: Boolean, val separator: String = " ") : Stmt
    data class ExprStmt(val expr: Expr) : Stmt
    data class Block(val body: List<Stmt>) : Stmt
    data object Break : Stmt
    data object Continue : Stmt
}

data class Param(val name: String, val type: TypeRef?, val default: Expr? = null)
data class Function(val name: String, val params: List<Param>, val returnType: TypeRef?, val body: List<Stmt>)

data class Program(
    val functions: List<Function>,
    val topLevel: List<Stmt>,
    val notes: List<String> = emptyList(),
    val unsupported: List<String> = emptyList(),
) {
    val hasValueReturn: Boolean = functions.any { f -> containsValueReturn(f.body) }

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
}

data class TranslationResult(
    val sourceLanguage: SourceLanguage,
    val target: SourceLanguage,
    val code: String,
    val notes: List<String>,
    val unsupported: List<String>,
    val detectedAutomatically: Boolean,
) {
    val needsReview: Boolean get() = unsupported.isNotEmpty() || notes.isNotEmpty()
}

/** Ordered, de-duplicated collector for notes and unsupported-feature reports. */
class Diagnostics {
    private val noteList = mutableListOf<String>()
    private val unsupportedList = mutableListOf<String>()
    private val noteSet = HashSet<String>()
    private val unsupportedSet = HashSet<String>()

    fun note(message: String) { if (noteSet.add(message)) noteList += message }
    fun unsupported(message: String) { if (unsupportedSet.add(message)) unsupportedList += message }
    val notes: List<String> get() = noteList.toList()
    val unsupported: List<String> get() = unsupportedList.toList()
    fun merge(other: Diagnostics) {
        other.notes.forEach(::note)
        other.unsupported.forEach(::unsupported)
    }
}

object TypeNames {
    private val intNames = setOf("int", "integer", "int32", "int32_t", "short", "byte", "uint32", "unsigned", "size_t", "i32")
    private val longNames = setOf("long", "int64", "int64_t", "uint64", "longlong", "i64")
    private val floatNames = setOf("float", "float32", "f32")
    private val doubleNames = setOf("double", "float64", "f64", "number")
    private val boolNames = setOf("bool", "boolean")
    private val stringNames = setOf("string", "str", "char*", "constchar*", "std::string", "cstring")
    private val voidNames = setOf("void", "unit", "none")

    private fun clean(raw: String): String {
        val noSpace = raw.replace(Regex("\\s+"), " ")
            .replace("const ", "").replace("&", "").replace("final", "").trim()
        return noSpace.replace(" ", "").lowercase()
    }

    /** Normalizes a type token string from any supported language. */
    fun parse(raw: String?): TypeRef? {
        if (raw.isNullOrBlank()) return null
        val s = raw.trim()
        val cleaned = clean(s)
        if (cleaned.isEmpty()) return null

        // List/array/vector forms: list<int>, List<Int>, vector<int>, std::vector<std::string>, int[], int[10], list[int]
        val compact = s.replace(Regex("\\bconst\\b"), "").replace("&", "").replace(" ", "")
        val generic = Regex("^(?:java\\.util\\.)?(?:list|arraylist|vector|std::vector|array|mutablelistof|listof|sequence|set|hashset)<(.+)>$", RegexOption.IGNORE_CASE)
            .matchEntire(compact)
        if (generic != null) {
            val inner = parse(generic.groupValues[1])
            return TypeRef.list(inner?.base)
        }
        val pyGeneric = Regex("^(?:typing\\.)?(?:list|sequence|array)\\[(.+)]$", RegexOption.IGNORE_CASE).matchEntire(compact)
        if (pyGeneric != null) return TypeRef.list(parse(pyGeneric.groupValues[1])?.base)
        if (cleaned.endsWith("[]")) return TypeRef.list(parse(compact.removeSuffix("[]"))?.base)
        if (cleaned.endsWith("*") && cleaned != "char*") return TypeRef.list(parse(compact.removeSuffix("*"))?.base)
        if (cleaned in stringNames) return TypeRef(TypeBase.STRING)
        if (cleaned in voidNames) return TypeRef(TypeBase.VOID)
        if (cleaned in boolNames) return TypeRef(TypeBase.BOOL)
        if (cleaned in intNames || cleaned.startsWith("unsigned") || cleaned.startsWith("uint")) return TypeRef(TypeBase.INT)
        if (cleaned in longNames || cleaned.startsWith("long") || cleaned.startsWith("uint64") || cleaned.startsWith("int64")) return TypeRef(TypeBase.LONG)
        if (cleaned in floatNames) return TypeRef(TypeBase.FLOAT)
        if (cleaned in doubleNames) return TypeRef(TypeBase.DOUBLE)
        if (cleaned in setOf("any", "object", "var", "auto", "dynamic")) return TypeRef.UNKNOWN
        if (cleaned == "list" || cleaned == "arraylist" || cleaned == "vector" || cleaned == "array" || cleaned == "set") return TypeRef.list(null)
        return TypeRef(TypeBase.UNKNOWN)
    }

    fun inferLiteralType(expr: Expr?): TypeRef? {
        if (expr == null) return null
        val toks = expr.tokens
        if (toks.size == 1) {
            return when (val t = toks[0]) {
                is ETok.Num -> if (t.raw.contains('.') || t.raw.contains('e', true)) TypeRef(TypeBase.DOUBLE) else TypeRef(TypeBase.INT)
                is ETok.Str -> TypeRef(TypeBase.STRING)
                is ETok.Id -> when (t.name) {
                    "true", "false" -> TypeRef(TypeBase.BOOL)
                    else -> null
                }
                else -> null
            }
        }
        if ((toks.firstOrNull() as? ETok.Sym)?.text == "[" && (toks.lastOrNull() as? ETok.Sym)?.text == "]") {
            val first = splitTopLevel(toks.drop(1).dropLast(1), ",").firstOrNull()?.let { Expr(it) }
            return TypeRef.list(inferLiteralType(first)?.base)
        }
        if (toks.any { it is ETok.Sym && it.text in setOf("==", "!=", "<", ">", "<=", ">=", "&&", "||") }) {
            return TypeRef(TypeBase.BOOL)
        }
        if ((toks.firstOrNull() as? ETok.Id)?.name == "len") return TypeRef(TypeBase.INT)
        // Arithmetic on numeric literals/identifiers: infer double if any decimal literal appears.
        if (toks.any { it is ETok.Num && (it.raw.contains('.') || it.raw.contains('e', true)) }) return TypeRef(TypeBase.DOUBLE)
        if (toks.any { it is ETok.Num } && toks.all { it is ETok.Num || it is ETok.Id || (it is ETok.Sym && it.text in setOf("+", "-", "*", "/", "%", "(", ")")) }) {
            return TypeRef(TypeBase.INT)
        }
        return null
    }
}

/** Splits a token list on a separator at bracket depth zero. */
fun splitTopLevel(tokens: List<ETok>, separator: String): List<List<ETok>> {
    val out = mutableListOf<List<ETok>>()
    var depth = 0
    var current = mutableListOf<ETok>()
    for (t in tokens) {
        if (t is ETok.Sym) {
            when (t.text) {
                "(", "[", "{" -> depth++
                ")", "]", "}" -> depth = (depth - 1).coerceAtLeast(0)
            }
            if (depth == 0 && t.text == separator) {
                out += current
                current = mutableListOf()
                continue
            }
        }
        current += t
    }
    out += current
    return out
}
