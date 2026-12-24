package com.recodex.studio.core.dex

import com.recodex.studio.core.apk.ApkAnalyzer
import com.recodex.studio.core.decompile.ApkSourceService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DexSourceTest {
    private fun fixture(): File {
        val url = javaClass.classLoader!!.getResource("fixtures/sample-signed.apk") ?: error("Missing fixture")
        return File(url.toURI())
    }

    private fun dex(): DexFileData {
        val bytes = ApkAnalyzer.readZipEntry(fixture(), "classes.dex")!!
        return DexParser.parse("classes.dex", bytes)
    }

    @Test
    fun parsesDexStructures() {
        val dex = dex()
        assertTrue(dex.version.startsWith("03"))
        assertTrue(dex.strings.contains("Hello, stranger"))
        assertTrue(dex.types.contains("Lcom/example/sample/MainActivity;"))
        val cls = dex.findClass("Lcom/example/sample/MainActivity;")
        assertNotNull(cls)
        cls!!
        assertEquals("com.example.sample.MainActivity", cls.javaName)
        assertEquals("Landroid/app/Activity;", cls.superclass)
        val methodNames = cls.methods.map { it.name }
        assertTrue(methodNames.contains("add"))
        assertTrue(methodNames.contains("fib"))
        assertTrue(methodNames.contains("greet"))
        assertTrue(methodNames.contains("<init>"))
        val add = cls.methods.first { it.name == "add" }
        assertEquals(listOf("I", "I"), add.parameters)
        assertEquals("I", add.returnType)
        assertNotNull(add.code)
        assertTrue(add.code!!.insns.isNotEmpty())
        assertTrue(cls.fields.any { it.name == "TAG" })
    }

    @Test
    fun disassemblesSmaliWithRealInstructions() {
        val dex = dex()
        val cls = dex.findClass("Lcom/example/sample/MainActivity;")!!
        val smali = SmaliDisassembler.disassembleClass(dex, cls)
        assertTrue(smali.startsWith(".class"))
        assertTrue(smali.contains(".super"))
        assertTrue(smali.contains(".method public add(II)I"))
        assertTrue(smali.contains("add-int"))
        assertTrue(smali.contains("return"))
        assertTrue(smali.contains(".registers"))
        assertTrue(smali.contains(".end method"))
        assertTrue(smali.contains(".field"))
        // Smali for greet must reference the string pool.
        assertTrue(smali.contains("Hello, stranger"))
        assertFalse(smali.contains("unknown opcode"))
    }

    @Test
    fun reconstructsJavaWithJadxOnJvm() {
        val service = ApkSourceService(fixture(), createTempDir(prefix = "recodex-jadx"))
        val java = service.java("com.example.sample.MainActivity")
        assertNotNull(java)
        assertTrue("Unexpected source: ${java.javaSource.take(400)}", java.javaSource.contains("class MainActivity"))
        // The fixture DEX has no debug names, so JADX uses generated parameter names.
        assertTrue(java.javaSource.contains("public int add(int i, int i2)"))
        assertTrue(java.javaSource.contains("return i + i2;"))
        assertTrue(java.javaSource.contains("fib"))
        assertTrue(java.javaSource.contains("Hello, stranger"))
        assertEquals(null, java.error)
        assertTrue(java.methods.any { it.startsWith("fib") })
    }

    @Test
    fun smaliServiceMatchesParser() {
        val service = ApkSourceService(fixture(), createTempDir(prefix = "recodex-smali"))
        val smali = service.smali("classes.dex", "Lcom/example/sample/SyncService;")
        assertTrue(smali.contains("SyncService"))
        assertTrue(smali.contains("square"))
    }
}
