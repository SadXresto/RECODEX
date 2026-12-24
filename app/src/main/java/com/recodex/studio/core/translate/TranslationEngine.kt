package com.recodex.studio.core.translate

/**
 * Subset source-to-source translator. It parses a small shared statement IR and renders it in a
 * target language. Anything outside the subset is reported in [TranslationResult.unsupported]
 * instead of being guessed. The result is never claimed to be correct without compiling it with
 * the target toolchain.
 */
object TranslationEngine {
    /** Source size limit that keeps translation responsive in the UI process. */
    const val MAX_SOURCE_CHARS: Int = 300_000
    const val MAX_FUNCTIONS: Int = 400

    val SUPPORTED_FEATURES: List<String> = listOf(
        "Functions with typed or untyped parameters (Kotlin, Java, C++, JavaScript, Python subset)",
        "Variable declarations and assignments (val/var/let/const, typed Java/C++ declarations, Python module variables)",
        "Arithmetic, comparison and logical operators",
        "if / else if / else and while loops",
        "C-style for loops, range loops (for i in range(...), until, downTo, ..) and for-each loops",
        "return, break and continue",
        "Print statements: println/print, System.out.print(ln), std::cout, console.log, Python print()",
        "String, number and boolean literals; simple list/array/vector literals",
        "len(x), x.length, x.length(), x.size() length expressions",
    )

    val KNOWN_LIMITATIONS: List<String> = listOf(
        "Classes, interfaces, structs, objects, enums and inheritance are reported as unsupported and skipped.",
        "Imports, packages, namespaces and preprocessor directives are skipped and reported.",
        "Lambdas, method/member calls (except length), exceptions, generics, pointers and reflection are not translated.",
        "Python tuples, dicts, slices, comprehensions, decorators, generators and async code are not translated.",
        "JavaScript objects, arrays methods, promises, template literals and modules are not translated.",
        "List indexing and mutation are only supported where the target keeps the same expression valid.",
        "Dynamic types from Python/JavaScript are mapped to Any/Object/auto with a note; review the result.",
        "Integer division, bitwise operators, operators on mixed numeric types and rounding may differ per language.",
        "Python 'range()' semantics are mapped with until/downTo/<= adjustments; check boundary values.",
        "Translated code is never compiled or executed by RECODEX. Verify it with the target toolchain before use.",
    )

    /** Returns a language inferred from the file extension first, then from source heuristics. */
    fun detectLanguage(source: String, fileName: String? = null): SourceLanguage? {
        if (!fileName.isNullOrBlank()) {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            if (ext.isNotEmpty()) {
                SourceLanguage.values().firstOrNull { ext in it.extensions }?.let { return it }
            }
        }
        val text = source.trim()
        if (text.isEmpty()) return null
        val scores = mutableMapOf<SourceLanguage, Int>()
        fun score(lang: SourceLanguage, weight: Int, regex: Regex) {
            val count = regex.findAll(text).count()
            if (count > 0) scores[lang] = (scores[lang] ?: 0) + count * weight
        }

        // Python
        score(SourceLanguage.PYTHON, 6, Regex("(?m)^\\s*def\\s+\\w+\\s*\\(.*\\)\\s*(->.*)?:\\s*$"))
        score(SourceLanguage.PYTHON, 4, Regex("(?m)^\\s*(from\\s+\\w+\\s+import|import\\s+\\w+)"))
        score(SourceLanguage.PYTHON, 5, Regex("(?m)^\\s*(elif\\s+.*:|if\\s+__name__\\s*==)"))
        score(SourceLanguage.PYTHON, 4, Regex("(?m)^\\s*(for|if|while|else)\\s+.*:\\s*$"))
        score(SourceLanguage.PYTHON, 3, Regex("\\b(True|False|None)\\b"))
        score(SourceLanguage.PYTHON, 3, Regex("\\bprint\\s*\\("))
        score(SourceLanguage.PYTHON, 2, Regex("\\brange\\s*\\("))

        // Kotlin
        score(SourceLanguage.KOTLIN, 7, Regex("\\bfun\\s+\\w+\\s*\\("))
        score(SourceLanguage.KOTLIN, 5, Regex("\\b(val|var)\\s+\\w+\\s*(:[^=\\n]+)?="))
        score(SourceLanguage.KOTLIN, 4, Regex("\\b(data\\s+class|sealed\\s+class|object\\s+\\w+)\\b"))
        score(SourceLanguage.KOTLIN, 3, Regex("\\bwhen\\s*\\("))
        score(SourceLanguage.KOTLIN, 3, Regex("\\b(readLine|println)\\s*\\("))
        score(SourceLanguage.KOTLIN, 2, Regex("\\)\\s*:\\s*(Int|Long|Double|Float|Boolean|String|Unit|List<)"))

        // Java
        score(SourceLanguage.JAVA, 6, Regex("\\bSystem\\.out\\.print(ln)?\\s*\\("))
        score(SourceLanguage.JAVA, 5, Regex("\\bpublic\\s+(static\\s+)?(final\\s+)?(class|interface|enum)\\b"))
        score(SourceLanguage.JAVA, 4, Regex("\\b(private|protected)\\s+(static\\s+)?(final\\s+)?(void|int|long|double|float|boolean|String)\\b"))
        score(SourceLanguage.JAVA, 4, Regex("\\bString\\s*\\[\\s*]\\s*\\w+"))
        score(SourceLanguage.JAVA, 3, Regex("\\b(implements|extends)\\s+[A-Z]\\w*"))
        score(SourceLanguage.JAVA, 2, Regex("\\bboolean\\b"))
        score(SourceLanguage.JAVA, 2, Regex("\\bnew\\s+[A-Z]\\w*\\s*\\("))

        // C++
        score(SourceLanguage.CPP, 7, Regex("(?m)^\\s*#\\s*(include|define|pragma)\\b"))
        score(SourceLanguage.CPP, 6, Regex("\\bstd\\s*::"))
        score(SourceLanguage.CPP, 4, Regex("\\busing\\s+namespace\\b"))
        score(SourceLanguage.CPP, 4, Regex("\\b(cout|cin|cerr)\\s*<<"))
        score(SourceLanguage.CPP, 3, Regex("\\b(vector|string|map|set)<"))
        score(SourceLanguage.CPP, 3, Regex("\\bnullptr\\b"))
        score(SourceLanguage.CPP, 3, Regex("\\b(int|void|double|float|long|bool)\\s+main\\s*\\("))
        score(SourceLanguage.CPP, 2, Regex("(?m)^\\s*(int|void|double|float|long|long long|bool|std::string)\\s+\\w+\\s*\\([^)]*\\)\\s*\\{"))

        // JavaScript
        score(SourceLanguage.JAVASCRIPT, 6, Regex("\\bfunction\\s+\\w+\\s*\\("))
        score(SourceLanguage.JAVASCRIPT, 5, Regex("\\bconsole\\.log\\s*\\("))
        score(SourceLanguage.JAVASCRIPT, 4, Regex("\\b(const|let)\\s+\\w+\\s*="))
        score(SourceLanguage.JAVASCRIPT, 4, Regex("==="))
        score(SourceLanguage.JAVASCRIPT, 3, Regex("=>"))
        score(SourceLanguage.JAVASCRIPT, 3, Regex("\\b(document|window|module\\.exports|require)\\b"))
        score(SourceLanguage.JAVASCRIPT, 3, Regex("\\b(var|function)\\s+\\w+"))

        // Disambiguate common overlaps: Java-like top-level typed functions without class markers are C++.
        if ((scores[SourceLanguage.JAVA] ?: 0) > 0 &&
            (scores[SourceLanguage.CPP] ?: 0) > 0 &&
            !Regex("\\b(class|interface|enum|public|private|protected|System\\.out|String\\[)").containsMatchIn(text)
        ) {
            scores[SourceLanguage.JAVA] = 0
        }
        val best = scores.filterValues { it > 0 }.maxByOrNull { it.value } ?: return null
        return best.key
    }

    fun extensionFor(language: SourceLanguage): String = when (language) {
        SourceLanguage.KOTLIN -> "kt"
        SourceLanguage.JAVA -> "java"
        SourceLanguage.CPP -> "cpp"
        SourceLanguage.PYTHON -> "py"
        SourceLanguage.JAVASCRIPT -> "js"
    }

    fun translate(
        source: String,
        target: SourceLanguage,
        sourceLanguage: SourceLanguage? = null,
        fileName: String? = null,
    ): TranslationResult {
        if (source.isBlank()) throw IllegalArgumentException("Source code is empty.")
        if (source.length > MAX_SOURCE_CHARS) {
            throw IllegalArgumentException("Source code is too large to translate (${source.length} characters; limit $MAX_SOURCE_CHARS). Split the file into smaller parts.")
        }
        val detectedAutomatically = sourceLanguage == null
        val lang = sourceLanguage ?: detectLanguage(source, fileName)
            ?: throw IllegalArgumentException("Could not detect the source language. Select the source language manually.")
        if (lang == target) {
            throw IllegalArgumentException("Source language and target language are the same (${lang.label}). Choose a different target.")
        }
        val diag = Diagnostics()
        val program: Program = when (lang) {
            SourceLanguage.PYTHON -> PythonParser(source, diag).parse()
            SourceLanguage.KOTLIN, SourceLanguage.JAVA, SourceLanguage.CPP, SourceLanguage.JAVASCRIPT -> {
                val tokens = scanTokens(source, lang, diag)
                BraceLanguageParser(lang, tokens, diag).parse()
            }
        }
        if (program.functions.size > MAX_FUNCTIONS) {
            throw IllegalArgumentException("Too many functions to translate (${program.functions.size}; limit $MAX_FUNCTIONS). Split the file into smaller parts.")
        }
        if (program.functions.isEmpty() && program.topLevel.isEmpty()) {
            diag.unsupported("No supported statements were found in the source; nothing was translated.")
        }
        val code = CodeRenderer(target, diag).render(program)
        return TranslationResult(
            sourceLanguage = lang,
            target = target,
            code = code,
            notes = diag.notes,
            unsupported = diag.unsupported,
            detectedAutomatically = detectedAutomatically,
        )
    }
}
