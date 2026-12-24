package com.recodex.studio.core.apk

import java.io.ByteArrayInputStream
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.zip.ZipFile

/**
 * Reads signature schemes and certificates from an APK without executing it.
 * v1 certificates come from META-INF PKCS#7 blocks. v2/v3 certificates come from the APK Signing Block.
 * This inspector extracts and identifies certificates; it does not claim that the APK is verified.
 */
object SignatureInspector {
    private const val APK_SIG_BLOCK_MAGIC = "APK Sig Block 42"
    private const val V2_BLOCK_ID = 0x7109871a
    private const val V3_BLOCK_ID: Int = -0x0FAC9740 // 0xf05368c0 (APK Signature Scheme v3) as a signed 32-bit block id
    private const val V31_BLOCK_ID = 0x1b93ad61
    private const val MAX_SIG_BLOCK_BYTES = 32 * 1024 * 1024
    private val V1_REGEX = Regex("^META-INF/.*\\.(RSA|DSA|EC)$", RegexOption.IGNORE_CASE)

    fun inspect(apkFile: File, zip: ZipFile, warnings: MutableList<String>): SignatureInfo {
        val schemes = mutableListOf<String>()
        val notes = mutableListOf<String>()
        val v1Certs = mutableListOf<CertInfo>()

        val v1Entries = zip.entries().asSequence()
            .filter { !it.isDirectory && V1_REGEX.matches(it.name) }
            .toList()
        if (v1Entries.isNotEmpty()) schemes += "v1 (JAR signing)"
        for (entry in v1Entries) {
            try {
                val block = zip.getInputStream(entry).use { input ->
                    val bytes = input.readNBytes(4 * 1024 * 1024 + 1)
                    if (bytes.size > 4 * 1024 * 1024) null else bytes
                } ?: continue
                val factory = CertificateFactory.getInstance("X.509")
                val certs = factory.generateCertificates(ByteArrayInputStream(block))
                certs.forEach { cert ->
                    (cert as? X509Certificate)?.let { v1Certs += it.toInfo() }
                }
            } catch (e: Exception) {
                warnings += "Could not read v1 signature block ${entry.name}: ${e.message}"
            }
        }

        val v2Certs = mutableListOf<CertInfo>()
        val v3Certs = mutableListOf<CertInfo>()
        try {
            val blocks = findSigningBlock(apkFile)
            if (blocks != null) {
                val pairs: Map<Int, ByteArray> = blocks.first
                val malformed: Boolean = blocks.second
                if (malformed) notes += "APK Signing Block footer size does not match its header."
                val v2Value: ByteArray? = pairs[V2_BLOCK_ID]
                if (v2Value != null) {
                    if (!schemes.contains("v2")) schemes.add("v2")
                    v2Certs.addAll(extractCertsFromSchemeBlock(v2Value, warnings))
                }
                val v3Value: ByteArray? = pairs[V3_BLOCK_ID]
                if (v3Value != null) {
                    if (!schemes.contains("v3")) schemes.add("v3")
                    v3Certs.addAll(extractCertsFromSchemeBlock(v3Value, warnings))
                }
                if (pairs.containsKey(V31_BLOCK_ID)) schemes.add("v3.1")
            }
        } catch (e: Exception) {
            warnings += "Could not parse APK Signing Block: ${e.message}"
        }

        if (schemes.isEmpty()) notes += "No signature scheme was found. The APK may be unsigned."
        notes += "Schemes and certificates are detected only. Full signature verification is not performed on device."
        return SignatureInfo(
            schemes = schemes,
            v1Certificates = v1Certs.distinctBy { it.sha256 },
            v2Certificates = v2Certs.distinctBy { it.sha256 },
            v3Certificates = v3Certs.distinctBy { it.sha256 },
            verified = false,
            notes = notes,
        )
    }

    /** Returns id -> value pairs, and whether the footer/header sizes disagree. */
    internal fun findSigningBlock(apkFile: File): Pair<Map<Int, ByteArray>, Boolean>? {
        val fileLen = apkFile.length()
        if (fileLen < 32) return null
        RandomAccessFile(apkFile, "r").use { raf ->
            val tailLen = minOf(fileLen, (22 + 0xFFFF + 32).toLong()).toInt()
            val tail = ByteArray(tailLen)
            raf.seek(fileLen - tailLen)
            raf.readFully(tail)
            var eocd = -1
            for (i in tailLen - 22 downTo 0) {
                if (tail[i] == 0x50.toByte() && tail[i + 1] == 0x4b.toByte() && tail[i + 2] == 0x05.toByte() && tail[i + 3] == 0x06.toByte()) {
                    val commentLen = tail.shortLE(i + 20)
                    if (i + 22 + commentLen == tailLen) { eocd = i; break }
                }
            }
            if (eocd < 0) return null
            val cdOffset = tail.intLE(eocd + 16).toLong() and 0xFFFFFFFFL
            if (cdOffset < 32 || cdOffset > fileLen) return null
            val footerStart = cdOffset - 24
            val footer = ByteArray(24)
            raf.seek(footerStart)
            raf.readFully(footer)
            val magic = String(footer, 8, 16, Charsets.US_ASCII)
            if (magic != APK_SIG_BLOCK_MAGIC) return null
            val footerSize = footer.longLE(0)
            if (footerSize < 24 || footerSize > cdOffset - 8) return null
            val blockStart = cdOffset - footerSize - 8
            if (blockStart < 0) return null
            if (footerSize + 8 > MAX_SIG_BLOCK_BYTES) return null
            val block = ByteArray((footerSize + 8).toInt())
            raf.seek(blockStart)
            raf.readFully(block)
            val headerSize = block.longLE(0)
            val pairs = LinkedHashMap<Int, ByteArray>()
            var pos = 8
            val pairsEnd = block.size - 24
            while (pos + 12 <= pairsEnd) {
                val len = block.longLE(pos)
                if (len < 4 || len > (pairsEnd - pos).toLong()) break
                val id = block.intLE(pos + 8)
                val valueStart = pos + 12
                val valueLen = (len - 4).toInt()
                if (valueLen < 0 || valueStart + valueLen > pairsEnd) break
                pairs[id] = block.copyOfRange(valueStart, valueStart + valueLen)
                pos = valueStart + valueLen
            }
            return pairs to (headerSize != footerSize)
        }
    }

    /** Extracts X.509 certificates from a v2/v3 signing scheme block. */
    internal fun extractCertsFromSchemeBlock(value: ByteArray, warnings: MutableList<String>): List<CertInfo> {
        val out = mutableListOf<CertInfo>()
        try {
            // signers: length-prefixed sequence of signer blocks.
            var p = 0
            fun readLen(): Int {
                if (p + 4 > value.size) throw ApkFormatException("truncated length")
                val len = value.intLE(p)
                p += 4
                if (len < 0 || p + len > value.size) throw ApkFormatException("invalid length $len")
                return len
            }
            val signersLen = readLen()
            val signersEnd = (p + signersLen).coerceAtMost(value.size)
            while (p + 4 <= signersEnd) {
                val signerLen = readLen()
                val signerEnd = (p + signerLen).coerceAtMost(signersEnd)
                if (p + 4 <= signerEnd) {
                    // signer -> signed data (length-prefixed)
                    val signedDataLen = readLen()
                    val signedEnd = (p + signedDataLen).coerceAtMost(signerEnd)
                    if (p + 4 <= signedEnd) {
                        // signed data -> digests (length-prefixed, skip), then certificates
                        val digestsLen = readLen()
                        p += digestsLen
                        if (p + 4 <= signedEnd) {
                            val certsLen = readLen()
                            val certsEnd = (p + certsLen).coerceAtMost(signedEnd)
                            var cp = p
                            while (cp + 4 <= certsEnd) {
                                val certLen = value.intLE(cp)
                                cp += 4
                                if (certLen <= 0 || cp + certLen > certsEnd) break
                                val der = value.copyOfRange(cp, cp + certLen)
                                parseDerCertificate(der)?.let { out += it }
                                cp += certLen
                            }
                        }
                    }
                }
                p = signerEnd
            }
        } catch (e: Exception) {
            warnings += "Could not extract certificates from signing block: ${e.message}"
        }
        return out
    }

    private fun parseDerCertificate(der: ByteArray): CertInfo? = try {
        val factory = CertificateFactory.getInstance("X.509")
        (factory.generateCertificate(ByteArrayInputStream(der)) as X509Certificate).toInfo()
    } catch (_: Exception) { null }

    private fun X509Certificate.toInfo(): CertInfo = CertInfo(
        subject = subjectX500Principal.name,
        issuer = issuerX500Principal.name,
        sha256 = MessageDigest.getInstance("SHA-256").digest(encoded).joinToString(":") { "%02X".format(it.toInt() and 0xFF) },
        serial = serialNumber.toString(16),
        notBefore = notBefore.toInstant().toString(),
        notAfter = notAfter.toInstant().toString(),
    )
}
