package com.recodex.studio.core.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TranslationEngineTest {

    @Test
    fun detectsLanguagesFromSourceAndFileName() {
        assertEquals(SourceLanguage.KOTLIN, TranslationEngine.detectLanguage("fun add(a: Int, b: Int): Int {\n    return a + b\n}\n"))
        assertEquals(SourceLanguage.JAVA, TranslationEngine.detectLanguage("public class Main {\n    public static void main(String[] args) {\n        System.out.println(\"hi\");\n    }\n}\n"))
        assertEquals(SourceLanguage.CPP, TranslationEngine.detectLanguage("#include <iostream>\nint add(int a, int b) {\n    return a + b;\n}\n"))
        assertEquals(SourceLanguage.CPP, TranslationEngine.detectLanguage("int add(int a, int b) {\n    return a + b;\n}\n"))
        assertEquals(SourceLanguage.PYTHON, TranslationEngine.detectLanguage("def add(a: int, b: int) -> int:\n    return a + b\n"))
        assertEquals(SourceLanguage.JAVASCRIPT, TranslationEngine.detectLanguage("function add(a, b) {\n    return a + b;\n}\n"))
        assertEquals(SourceLanguage.PYTHON, TranslationEngine.detectLanguage("print('x')", "tool.py"))
        assertEquals(null, TranslationEngine.detectLanguage("   "))
        assertEquals(null, TranslationEngine.detectLanguage("just some words without code"))
    }

    @Test
    fun translatesKotlinFunctionToPython() {
        val source = "fun add(a: Int, b: Int): Int {\n    return a + b\n}\n"
        val result = TranslationEngine.translate(source, SourceLanguage.PYTHON)
        assertEquals(SourceLanguage.KOTLIN, result.sourceLanguage)
        assertTrue(result.detectedAutomatically)
        assertTrue(result.code.contains("def add(a: int, b: int) -> int:"))
        assertTrue(result.code.contains("return a + b"))
        assertTrue(result.unsupported.toString(), result.unsupported.isEmpty())
    }

    @Test
    fun translatesKotlinGreetingToJavaCppAndJavascript() {
        val source = "fun greet(name: String): String {\n    return \"Hello, \" + name\n}\n"
        val java = TranslationEngine.translate(source, SourceLanguage.JAVA)
        assertTrue(java.code.contains("public class Main {"))
        assertTrue(java.code.contains("public static String greet(String name) {"))
        assertTrue(java.code.contains("return \"Hello, \" + name;"))

        val cpp = TranslationEngine.translate(source, SourceLanguage.CPP)
        assertTrue(cpp.code.contains("#include <string>"))
        assertTrue(cpp.code.contains("std::string greet(std::string name) {"))
        assertTrue(cpp.code.contains("return \"Hello, \" + name;"))

        val js = TranslationEngine.translate(source, SourceLanguage.JAVASCRIPT)
        assertTrue(js.code.contains("function greet(name) {"))
        assertTrue(js.code.contains("return \"Hello, \" + name;"))
    }

    @Test
    fun translatesKotlinLoopAndPrintToPython() {
        val source = """
            fun countdown(n: Int) {
                for (i in 5 downTo 1) {
                    println(i)
                }
                println("done")
            }
        """.trimIndent()
        val result = TranslationEngine.translate(source, SourceLanguage.PYTHON, SourceLanguage.KOTLIN)
        assertFalse(result.detectedAutomatically)
        assertTrue(result.code, result.code.contains("def countdown(n: int):"))
        assertTrue(result.code, result.code.contains("for i in range(5, 0, -1):"))
        assertTrue(result.code, result.code.contains("print(i)"))
        assertTrue(result.code, result.code.contains("print(\"done\")"))
    }

    @Test
    fun translatesPythonSumLoopToKotlinJavaCppAndJavascript() {
        val source = "def sum_to(n: int) -> int:\n    total = 0\n    for i in range(1, n + 1):\n        total += i\n    return total\n"
        val kotlin = TranslationEngine.translate(source, SourceLanguage.KOTLIN)
        assertEquals(SourceLanguage.PYTHON, kotlin.sourceLanguage)
        assertTrue(kotlin.code, kotlin.code.contains("fun sum_to(n: Int): Int {"))
        assertTrue(kotlin.code, kotlin.code.contains("var total = 0"))
        assertTrue(kotlin.code, kotlin.code.contains("for (i in 1 until n + 1) {"))
        assertTrue(kotlin.code, kotlin.code.contains("total += i"))
        assertTrue(kotlin.unsupported.toString(), kotlin.unsupported.isEmpty())

        val java = TranslationEngine.translate(source, SourceLanguage.JAVA)
        assertTrue(java.code, java.code.contains("public static int sum_to(int n) {"))
        assertTrue(java.code, java.code.contains("var total = 0;"))
        assertTrue(java.code, java.code.contains("for (var i = 1; i < n + 1; i++) {"))
        assertTrue(java.code, java.code.contains("total += i;"))
        assertTrue(java.code, java.code.contains("return total;"))

        val cpp = TranslationEngine.translate(source, SourceLanguage.CPP)
        assertTrue(cpp.code, cpp.code.contains("int sum_to(int n);"))
        assertTrue(cpp.code, cpp.code.contains("int sum_to(int n) {"))
        assertTrue(cpp.code, cpp.code.contains("auto total = 0;"))
        assertTrue(cpp.code, cpp.code.contains("for (auto i = 1; i < n + 1; i++) {"))
        assertTrue(cpp.code, cpp.code.contains("return total;"))

        val js = TranslationEngine.translate(source, SourceLanguage.JAVASCRIPT)
        assertTrue(js.code, js.code.contains("function sum_to(n) {"))
        assertTrue(js.code, js.code.contains("let total = 0;"))
        assertTrue(js.code, js.code.contains("for (let i = 1; i < n + 1; i++) {"))
        assertTrue(js.code, js.code.contains("return total;"))
    }

    @Test
    fun translatesPythonTopLevelAndIfToJavascript() {
        val source = """
            def is_even(n):
                if n % 2 == 0:
                    return True
                else:
                    return False

            count = 0
            for i in range(0, 4):
                if is_even(i):
                    count += 1
            print("evens:", count)
            print("end", end="")
        """.trimIndent()
        val result = TranslationEngine.translate(source, SourceLanguage.JAVASCRIPT)
        assertTrue(result.code, result.code.contains("function is_even(n) {"))
        assertTrue(result.code, result.code.contains("if (n % 2 == 0) {"))
        assertTrue(result.code, result.code.contains("return true;"))
        assertTrue(result.code, result.code.contains("return false;"))
        assertTrue(result.code, result.code.contains("let count = 0;"))
        assertTrue(result.code, result.code.contains("for (let i = 0; i < 4; i++) {"))
        assertTrue(result.code, result.code.contains("console.log(\"evens:\", count);"))
        assertTrue(result.code, result.code.contains("process.stdout.write(String(\"end\"));"))
        assertTrue(result.unsupported.toString(), result.unsupported.isEmpty())
    }

    @Test
    fun translatesJavascriptToPython() {
        val source = "function clamp(value, low, high) {\n    if (value < low) {\n        return low;\n    } else if (value > high) {\n        return high;\n    }\n    return value;\n}\n"
        val result = TranslationEngine.translate(source, SourceLanguage.PYTHON)
        assertTrue(result.code, result.code.contains("def clamp(value, low, high):"))
        assertTrue(result.code, result.code.contains("if value < low:"))
        assertTrue(result.code, result.code.contains("elif value > high:"))
        assertTrue(result.code, result.code.contains("return value"))
        assertTrue(result.unsupported.toString(), result.unsupported.isEmpty())
    }

    @Test
    fun translatesJavaClassMethodsAndReportsClassAsUnsupported() {
        val source = """
            public class Calculator {
                public static int square(int x) {
                    return x * x;
                }

                public static void main(String[] args) {
                    int total = 0;
                    for (int i = 1; i <= 3; i++) {
                        total += square(i);
                    }
                    System.out.println(total);
                }
            }
        """.trimIndent()
        val result = TranslationEngine.translate(source, SourceLanguage.PYTHON, SourceLanguage.JAVA)
        assertTrue(result.code, result.code.contains("def square(x: int) -> int:"))
        assertTrue(result.code, result.code.contains("return x * x"))
        assertTrue(result.code, result.code.contains("total: int = 0"))
        assertTrue(result.code, result.code.contains("for i in range(1, 4):"))
        assertTrue(result.code, result.code.contains("total += square(i)"))
        assertTrue(result.code, result.code.contains("print(total)"))
        assertTrue(result.unsupported.toString(), result.unsupported.any { it.contains("Classes") })
    }

    @Test
    fun translatesCppFunctionToJava() {
        val source = """
            #include <iostream>

            int factorial(int n) {
                int result = 1;
                for (int i = 2; i <= n; i++) {
                    result = result * i;
                }
                return result;
            }

            int main() {
                std::cout << "factorial: " << factorial(5) << std::endl;
                return 0;
            }
        """.trimIndent()
        val result = TranslationEngine.translate(source, SourceLanguage.JAVA, SourceLanguage.CPP)
        assertTrue(result.code, result.code.contains("public static int factorial(int n) {"))
        assertTrue(result.code, result.code.contains("int result = 1;"))
        assertTrue(result.code, result.code.contains("for (var i = 2; i <= n; i++) {"))
        assertTrue(result.code, result.code.contains("result = result * i;"))
        assertTrue(result.code, result.code.contains("System.out.println(\"factorial: \" + factorial(5));"))
        assertTrue(result.unsupported.toString(), result.unsupported.any { it.contains("Preprocessor") })
    }

    @Test
    fun translatesForEachAndListLength() {
        val source = "fun total(numbers: List<Int>): Int {\n    var s = 0\n    for (n in numbers) {\n        s += n\n    }\n    return s + numbers.size\n}\n"
        val java = TranslationEngine.translate(source, SourceLanguage.JAVA, SourceLanguage.KOTLIN)
        assertTrue(java.code, java.code.contains("public static int total(int[] numbers) {"))
        assertTrue(java.code, java.code.contains("for (var n : numbers) {"))
        assertTrue(java.code, java.code.contains("return s + numbers.length;"))

        val py = TranslationEngine.translate(source, SourceLanguage.PYTHON, SourceLanguage.KOTLIN)
        assertTrue(py.code, py.code.contains("def total(numbers: List[int]) -> int:"))
        assertTrue(py.code, py.code.contains("for n in numbers:"))
        assertTrue(py.code, py.code.contains("return s + len(numbers)"))
    }

    @Test
    fun translatesListLiteralAndPythonDynamicVariables() {
        val pySource = "nums = [1, 2, 3]\ntotal = 0\nfor n in nums:\n    total = total + n\nprint(total)\n"
        val java = TranslationEngine.translate(pySource, SourceLanguage.JAVA)
        assertTrue(java.code, java.code.contains("var nums = new int[]{1, 2, 3};"))
        assertTrue(java.code, java.code.contains("var total = 0;"))
        assertTrue(java.code, java.code.contains("total = total + n;"))
        assertTrue(java.code, java.code.contains("System.out.println(total);"))

        val kotlin = TranslationEngine.translate(pySource, SourceLanguage.KOTLIN)
        assertTrue(kotlin.code, kotlin.code.contains("var nums = mutableListOf(1, 2, 3)"))
        assertTrue(kotlin.code, kotlin.code.contains("fun main() {"))
        assertTrue(kotlin.code, kotlin.code.contains("println(total)"))
    }

    @Test
    fun reportsUnsupportedFeaturesInsteadOfGuessing() {
        val java = """
            public class Demo {
                public static int run() {
                    Runnable r = () -> System.out.println("x");
                    return 1;
                }
            }
        """.trimIndent()
        val result = TranslationEngine.translate(java, SourceLanguage.PYTHON, SourceLanguage.JAVA)
        assertTrue(result.needsReview)
        assertTrue(result.unsupported.toString(), result.unsupported.any { it.contains("Classes") })

        val py = "class Point:\n    def __init__(self, x):\n        self.x = x\n\ndef use():\n    p = Point()\n    return p\n"
        val pyResult = TranslationEngine.translate(py, SourceLanguage.KOTLIN, SourceLanguage.PYTHON)
        assertTrue(pyResult.unsupported.toString(), pyResult.unsupported.any { it.contains("Classes") })
        assertTrue(pyResult.code.contains("fun use()"))
        assertEquals(SourceLanguage.PYTHON, pyResult.sourceLanguage)
    }

    @Test
    fun translatesNestedControlFlowAndReturnsNullLiteral() {
        val source = "def find_first(n: int) -> int:\n    i = 0\n    while i < n:\n        if i * i > n:\n            break\n        i += 1\n    return None\n"
        val cpp = TranslationEngine.translate(source, SourceLanguage.CPP)
        assertTrue(cpp.code, cpp.code.contains("int find_first(int n) {"))
        assertTrue(cpp.code, cpp.code.contains("auto i = 0;"))
        assertTrue(cpp.code, cpp.code.contains("while (i < n) {"))
        assertTrue(cpp.code, cpp.code.contains("if (i * i > n) {"))
        assertTrue(cpp.code, cpp.code.contains("break;"))
        assertTrue(cpp.code, cpp.code.contains("i += 1;"))
        assertTrue(cpp.code, cpp.code.contains("return nullptr;"))
    }

    @Test
    fun rejectsInvalidRequests() {
        try {
            TranslationEngine.translate("   ", SourceLanguage.JAVA)
            fail("Expected empty source to be rejected")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("empty"))
        }
        try {
            TranslationEngine.translate("fun a() { return }", SourceLanguage.KOTLIN)
            fail("Expected same-language translation to be rejected")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("same"))
        }
        try {
            TranslationEngine.translate("some words without code", SourceLanguage.KOTLIN)
            fail("Expected undetectable source to be rejected")
        } catch (e: IllegalArgumentException) {
            assertNotNull(e.message)
        }
        val huge = "fun a() {\n" + "    println(1)\n".repeat(TranslationEngine.MAX_SOURCE_CHARS / 10) + "}\n"
        try {
            TranslationEngine.translate(huge, SourceLanguage.PYTHON, SourceLanguage.KOTLIN)
            fail("Expected oversized source to be rejected")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("too large"))
        }
    }

    @Test
    fun handlesEmptyFunctionBodyAndOperators() {
        val js = "function noop() {\n}\nfunction check(a, b) {\n    return a >= b && !(a === b);\n}\n"
        val py = TranslationEngine.translate(js, SourceLanguage.PYTHON, SourceLanguage.JAVASCRIPT)
        assertTrue(py.code, py.code.contains("def noop():"))
        assertTrue(py.code, py.code.contains("pass"))
        assertTrue(py.code, py.code.contains("return a >= b and not(a == b)"))
    }
}
