package com.recodex.studio.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeNamesTest {
    @Test
    fun stripsTraversalAndHostileCharacters() {
        assertEquals("passwd", SafeNames.sanitizeFileName("../../etc/passwd"))
        assertEquals("evil.apk", SafeNames.sanitizeFileName("C:\\temp\\evil.apk"))
        assertFalse(SafeNames.sanitizeFileName("..").contains(".."))
        assertFalse(SafeNames.sanitizeFileName("a b;rm -rf").contains(" "))
        assertFalse(SafeNames.sanitizeFileName("a b;rm -rf").contains(";"))
        assertEquals("file", SafeNames.sanitizeFileName(""))
        assertEquals("file", SafeNames.sanitizeFileName(null))
        assertEquals("project_12", SafeNames.sanitizeDirName("project_12"))
        assertFalse(SafeNames.sanitizeDirName("../x/y").contains("/"))
        assertFalse(SafeNames.sanitizeDirName("../x/y").contains("."))
    }

    @Test
    fun keepsExtensionWhenTruncating() {
        val long = "a".repeat(300) + ".apk"
        val clean = SafeNames.sanitizeFileName(long)
        assertTrue(clean.endsWith(".apk"))
        assertTrue(clean.length <= 96)
    }

    @Test
    fun humanBytesFormats() {
        assertEquals("512 B", SafeNames.humanBytes(512))
        assertEquals("1.0 KB", SafeNames.humanBytes(1024))
        assertEquals("1.5 MB", SafeNames.humanBytes(1024L * 1024 + 512 * 1024))
    }

    @Test
    fun extractsExtensions() {
        assertEquals("apk", SafeNames.extensionOf("App.APK"))
        assertEquals("proto", SafeNames.extensionOf("addressbook.proto"))
        assertEquals("", SafeNames.extensionOf("README"))
    }
}
