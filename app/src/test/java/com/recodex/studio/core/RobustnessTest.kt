package com.recodex.studio.core

import com.recodex.studio.core.apk.ApkAnalyzer
import com.recodex.studio.core.apk.ApkFormatException
import com.recodex.studio.core.apk.ApkReport
import com.recodex.studio.core.apk.AnalyzeOptions
import com.recodex.studio.core.dex.DexFormatException
import com.recodex.studio.core.dex.DexParser
import com.recodex.studio.core.proto.ProtoCodeGen
import com.recodex.studio.core.proto.ProtoParseException
import com.recodex.studio.core.proto.ProtoParser
import com.recodex.studio.core.proto.ProtoTarget
import com.recodex.studio.core.translate.SourceLanguage
import com.recodex.studio.core.translate.TranslationEngine
import com.recodex.studio.data.SafeNames
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Export, large-input and error-recovery checks across the core engines. */
class RobustnessTest {

    private fun fixture(name: String): File {
        val url = javaClass.classLoader!!.getResource("fixtures/$name") ?: error("Missing fixture $name")
        return File(url.toURI())
    }

    @Test
    fun reportExportsToJsonAndRoundTripsFromDisk() {
        val report = ApkAnalyzer.analyze(fixture("sample-signed.apk"))
        val json = Json { prettyPrint = true; encodeDefaults = true; ignoreUnknownKeys = true }
        val text = json.encodeToString(ApkReport.serializer(), report)
        assertTrue(text.contains("\"packageName\": \"com.example.sample\""))
        assertTrue(text.contains("\"versionName\": \"1.2.3\""))
        assertTrue(text.contains("\"schemes\""))
        assertTrue(text.length > 500)

        val dir = Files.createTempDirectory("recodex-export").toFile()
        try {
            // Export names go through the same sanitizer as repository generated files.
            val safe = SafeNames.sanitizeFileName("../evil report.json", "report.json")
            assertEquals("evil_report.json", safe)
            val out = File(dir, safe)
            out.writeText(text)
            val decoded = json.decodeFromString(ApkReport.serializer(), out.readText())
            assertEquals(report.manifest.packageName, decoded.manifest.packageName)
            assertEquals(report.manifest.versionCode, decoded.manifest.versionCode)
            assertEquals(report.permissions.size, decoded.permissions.size)
            assertEquals(report.classes.size, decoded.classes.size)
            assertEquals(report.dexFiles.size, decoded.dexFiles.size)
            assertEquals(report.signatures.schemes, decoded.signatures.schemes)
            assertEquals(report.signatures.v2Certificates.first().sha256, decoded.signatures.v2Certificates.first().sha256)
            assertEquals(report.resourceCount, decoded.resourceCount)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sanitizerBlocksTraversalAndUnsafeNames() {
        assertEquals("passwd", SafeNames.sanitizeFileName("../../etc/passwd"))
        assertEquals("file", SafeNames.sanitizeFileName(".."))
        assertEquals("file", SafeNames.sanitizeFileName(""))
        assertEquals("evil_report.json", SafeNames.sanitizeFileName("C:\\temp\\evil report.json"))
        assertFalse(SafeNames.sanitizeFileName("a b;rm -rf /").contains(";"))
        assertFalse(SafeNames.sanitizeFileName("a b;rm -rf /").contains(" "))
        assertEquals("project_12", SafeNames.sanitizeDirName("project_12"))
        assertTrue(SafeNames.sanitizeDirName("../../x y").none { it == '.' || it == ' ' || it == '/' })
        assertTrue(SafeNames.extensionOf("Report.JSON") == "json")
        assertEquals("1.0 KB", SafeNames.humanBytes(1024))
    }

    @Test
    fun rejectsOversizedApkUsingConfiguredLimit() {
        try {
            // The signed fixture is larger than 1 KB.
            ApkAnalyzer.analyze(fixture("sample-signed.apk"), AnalyzeOptions(maxApkBytes = 1024))
            fail("Expected the APK size limit to reject the file")
        } catch (e: ApkFormatException) {
            assertTrue(e.message!!.contains("larger than"))
        }
    }

    @Test
    fun truncatedApkFailsToAnalyzeCleanly() {
        val bytes = fixture("sample-signed.apk").readBytes()
        val dir = Files.createTempDirectory("recodex-truncated").toFile()
        try {
            val truncated = File(dir, "truncated.apk")
            truncated.writeBytes(bytes.copyOf(bytes.size / 2))
            try {
                ApkAnalyzer.analyze(truncated)
                fail("Expected a truncated APK to fail")
            } catch (e: Exception) {
                // ZipFile throws ZipException; the worker catches Throwable and marks the project FAILED.
                assertNotNull(e.message)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun nonZipFileNamedApkIsRejectedBeforeParsing() {
        val dir = Files.createTempDirectory("recodex-fake").toFile()
        try {
            val fake = File(dir, "fake.apk")
            fake.writeText("this is not a zip archive")
            try {
                ApkAnalyzer.analyze(fake)
                fail("Expected ApkFormatException")
            } catch (e: ApkFormatException) {
                assertTrue(e.message!!.contains("ZIP"))
            }
            val wrongExt = File(dir, "real.txt")
            wrongExt.writeBytes(fixture("sample-signed.apk").readBytes())
            try {
                ApkAnalyzer.analyze(wrongExt)
                fail("Expected ApkFormatException")
            } catch (e: ApkFormatException) {
                assertTrue(e.message!!.contains(".apk"))
            }
            val empty = File(dir, "empty.apk")
            empty.createNewFile()
            try {
                ApkAnalyzer.analyze(empty)
                fail("Expected ApkFormatException")
            } catch (e: ApkFormatException) {
                assertTrue(e.message!!.contains("empty"))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun truncatedDexIsRejectedWithDexFormatException() {
        try {
            DexParser.parse("classes.dex", byteArrayOf(1, 2, 3, 4))
            fail("Expected DexFormatException")
        } catch (e: DexFormatException) {
            assertNotNull(e.message)
        }
        val real = ApkAnalyzer.readZipEntry(fixture("sample-signed.apk"), "classes.dex")!!
        try {
            DexParser.parse("classes.dex", real.copyOf(real.size / 3))
            fail("Expected DexFormatException for a truncated DEX")
        } catch (e: DexFormatException) {
            assertNotNull(e.message)
        }
    }

    @Test
    fun malformedProtoThrowsParseExceptionWithLocation() {
        try {
            ProtoParser("syntax = \"proto3\";\nmessage Broken {\n  string name = ;\n}\n", "broken.proto").parse()
            fail("Expected ProtoParseException")
        } catch (e: ProtoParseException) {
            assertTrue(e.line >= 3)
            assertTrue(e.message!!.contains("Line"))
        }
    }

    @Test
    fun largeSchemaParsesAndGeneratesCode() {
        val sb = StringBuilder("syntax = \"proto3\";\npackage big;\n\n")
        repeat(120) { i ->
            sb.append("message Msg").append(i).append(" {\n")
            sb.append("  string name = 1;\n  int32 count = 2;\n  bool active = 3;\n  repeated string tags = 4;\n  double score = 5;\n")
            sb.append("}\n\n")
        }
        sb.append("service BigService {\n  rpc Get (Msg0) returns (Msg119);\n}\n")
        val source = sb.toString()
        assertTrue(source.length > 8_000)
        val schema = ProtoParser(source, "big.proto").parse()
        assertEquals(120, schema.totalMessageCount)
        assertEquals(600, schema.totalFieldCount)
        assertEquals(1, schema.totalRpcCount)
        val files = ProtoCodeGen.generate(schema, ProtoTarget.KOTLIN)
        assertEquals(1, files.size)
        assertTrue(files[0].content.contains("data class Msg0("))
        assertTrue(files[0].content.contains("data class Msg119("))
        assertTrue(files[0].content.contains("interface BigService"))
        assertTrue(files[0].content.length > 10_000)
        val javaFiles = ProtoCodeGen.generate(schema, ProtoTarget.JAVA)
        assertTrue(javaFiles.first().content.contains("Msg119"))
    }

    @Test
    fun translationHandlesManyFunctionsAndStaysWithinLimits() {
        val sb = StringBuilder()
        repeat(100) { i ->
            sb.append("fun f").append(i).append("(a: Int): Int {\n    return a + ").append(i).append("\n}\n\n")
        }
        val source = sb.toString()
        assertTrue(source.length < TranslationEngine.MAX_SOURCE_CHARS)
        val result = TranslationEngine.translate(source, SourceLanguage.PYTHON, SourceLanguage.KOTLIN, "many.kt")
        assertEquals(SourceLanguage.KOTLIN, result.sourceLanguage)
        assertTrue(result.code.contains("def f0(a: int) -> int:"))
        assertTrue(result.code.contains("def f99(a: int) -> int:"))
        assertTrue(result.unsupported.toString(), result.unsupported.isEmpty())
        assertFalse(result.code.contains("fun "))
    }

    @Test
    fun invalidSourceLanguageCombinationsAreReportedNotGuessed() {
        // A Python-looking snippet sent explicitly as JavaScript yields output plus review notes,
        // or a clear error; the engine never silently swaps languages.
        val result = runCatching {
            TranslationEngine.translate("x = 1\ny = 2\n", SourceLanguage.KOTLIN, SourceLanguage.JAVASCRIPT, "input.js")
        }
        result.fold(
            onSuccess = { r ->
                assertEquals(SourceLanguage.JAVASCRIPT, r.sourceLanguage)
                assertTrue(r.code, r.code.contains("var x = 1"))
                assertTrue(r.code, r.code.contains("var y = 2"))
            },
            onFailure = { e -> assertNotNull(e.message) },
        )
        // Unsupported language detection returns a clear error instead of picking a random target.
        try {
            TranslationEngine.translate("???", SourceLanguage.JAVA)
            fail("Expected detection failure")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("detect"))
        }
    }
}
