package com.recodex.studio.core.apk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class ApkAnalyzerTest {

    private fun fixture(name: String): File {
        val url = javaClass.classLoader!!.getResource("fixtures/$name") ?: error("Missing fixture $name")
        return File(url.toURI())
    }

    @Test
    fun analyzesManifestPermissionsAndResources() {
        val report = ApkAnalyzer.analyze(fixture("sample-signed.apk"))
        val m = report.manifest
        assertEquals("com.example.sample", m.packageName)
        assertEquals(7L, m.versionCode)
        assertEquals("1.2.3", m.versionName)
        assertEquals(26, m.minSdk)
        assertEquals(35, m.targetSdk)
        assertEquals("Sample Analyzer", m.applicationLabel)
        assertFalse(m.debuggable)
        assertEquals(false, m.allowBackup)
        assertEquals(false, m.usesCleartextTraffic)
        assertEquals("com.example.sample.MainActivity", m.mainActivity)
        assertEquals(1, m.activities.size)
        assertEquals(1, m.services.size)
        assertEquals("com.example.sample.SyncService", m.services.first().name)
        assertEquals(false, m.services.first().exported)
        assertTrue(m.exportedComponents.contains("com.example.sample.MainActivity"))
        assertTrue(m.usesFeatures.contains("android.hardware.camera"))

        val permissions = report.permissions.associateBy { it.name }
        assertEquals(3, permissions.size)
        assertTrue(permissions.getValue("android.permission.CAMERA").dangerous)
        assertTrue(permissions.getValue("android.permission.READ_EXTERNAL_STORAGE").dangerous)
        assertFalse(permissions.getValue("android.permission.INTERNET").dangerous)

        val label = report.resources.firstOrNull { it.type == "string" && it.name == "app_name" }
        assertNotNull(label)
        assertEquals("Sample Analyzer", label!!.value)

        assertTrue(report.manifestXml.contains("package=\"com.example.sample\""))
        assertTrue(report.manifestXml.contains("uses-permission"))
        assertTrue(report.manifestXml.contains("android:name=\"android.permission.CAMERA\""))
        assertTrue(report.assets.any { it.path == "assets/note.txt" && it.sizeBytes > 0 })
        assertEquals(64, report.sha256.length)
        assertEquals(32, report.md5.length)
        assertFalse(report.lowRamTruncated)
    }

    @Test
    fun listsAndParsesDexClasses() {
        val report = ApkAnalyzer.analyze(fixture("sample-signed.apk"))
        assertEquals(1, report.dexFiles.size)
        val dex = report.dexFiles.first()
        assertEquals("classes.dex", dex.name)
        assertTrue(dex.version.isNotEmpty())
        assertTrue(dex.classCount >= 2)
        assertTrue(dex.methodCount > 5)
        val names = report.classes.map { it.className }
        assertTrue(names.contains("com.example.sample.MainActivity"))
        assertTrue(names.contains("com.example.sample.SyncService"))
    }

    @Test
    fun detectsV1V2V3SchemesAndCertificates() {
        val report = ApkAnalyzer.analyze(fixture("sample-signed.apk"))
        val sig = report.signatures
        assertTrue("Expected v1 scheme, got ${sig.schemes}", sig.schemes.any { it.startsWith("v1") })
        assertTrue("Expected v2 scheme, got ${sig.schemes}", sig.schemes.any { it.startsWith("v2") })
        assertTrue("Expected v3 scheme, got ${sig.schemes}", sig.schemes.any { it.startsWith("v3") })
        assertTrue(sig.v1Certificates.isNotEmpty())
        assertTrue(sig.v2Certificates.isNotEmpty())
        assertTrue(sig.v3Certificates.isNotEmpty())
        val cert = sig.v2Certificates.first()
        assertTrue(cert.subject.contains("RECODEX Test"))
        assertEquals(95, cert.sha256.length) // 32 bytes as colon-separated hex
        assertFalse("Inspector must not claim verification", sig.verified)
    }

    @Test
    fun unsignedApkReportsNoSchemes() {
        val report = ApkAnalyzer.analyze(fixture("sample-unsigned.apk"))
        assertTrue(report.signatures.schemes.isEmpty())
        assertTrue(report.signatures.notes.any { it.contains("No signature scheme") })
    }

    @Test
    fun rejectsNonApkAndBadExtension() {
        val tempDir = createTempDir(prefix = "recodex-test")
        try {
            val text = File(tempDir, "not-an-apk.apk").apply { writeText("this is not a zip file") }
            try {
                ApkAnalyzer.analyze(text)
                fail("Expected ApkFormatException")
            } catch (e: ApkFormatException) {
                assertTrue(e.message!!.contains("ZIP"))
            }
            val wrongExt = File(tempDir, "sample.zip").apply { writeText("PK\u0003\u0004") }
            try {
                ApkAnalyzer.analyze(wrongExt)
                fail("Expected ApkFormatException")
            } catch (e: ApkFormatException) {
                assertTrue(e.message!!.contains(".apk"))
            }
            val zipWithoutManifest = File(tempDir, "nomanifest.apk")
            java.util.zip.ZipOutputStream(zipWithoutManifest.outputStream()).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("hello.txt"))
                zip.write("hi".toByteArray())
                zip.closeEntry()
            }
            try {
                ApkAnalyzer.analyze(zipWithoutManifest)
                fail("Expected ApkFormatException")
            } catch (e: ApkFormatException) {
                assertTrue(e.message!!.contains("AndroidManifest.xml"))
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun lowRamModeCapsResourcesAndClasses() {
        val report = ApkAnalyzer.analyze(fixture("sample-signed.apk"), AnalyzeOptions(lowRamMode = true))
        assertEquals("com.example.sample", report.manifest.packageName)
        assertTrue(report.classes.size <= 1_200)
        assertTrue(report.resources.size <= 1_500)
    }

    @Test
    fun cancelsDuringAnalysis() {
        var called = false
        try {
            ApkAnalyzer.analyze(fixture("sample-signed.apk"), AnalyzeOptions(shouldCancel = { called = true; true }))
            fail("Expected cancellation")
        } catch (e: kotlinx.coroutines.CancellationException) {
            assertTrue(called)
        }
    }

    @Test
    fun binaryXmlCanBeParsedDirectly() {
        val file = fixture("sample-signed.apk")
        val bytes = ApkAnalyzer.readZipEntry(file, "AndroidManifest.xml")!!
        val root = BinaryXmlParser.parse(bytes)
        assertEquals("manifest", root.name)
        assertEquals("com.example.sample", root.attr("package")?.value)
        val app = root.child("application")!!
        assertEquals("false", app.attr("allowBackup")?.value)
        val activity = app.child("activity")!!
        assertEquals(".MainActivity", activity.attr("name")?.value)
        assertEquals("true", activity.attr("exported")?.value)
    }
}
