package com.recodex.studio.core.apk

import com.recodex.studio.core.dex.DexFileData
import com.recodex.studio.core.dex.DexParser
import com.recodex.studio.core.dex.descriptorToJavaName
import kotlinx.coroutines.CancellationException
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Static APK analyzer. It reads only ZIP entries as data. It never executes, installs or modifies
 * the APK. All work happens on device.
 */
object ApkAnalyzer {
    private const val MAX_CLASSES = 30_000
    private const val MAX_CLASSES_LOW_RAM = 1_200
    private const val MAX_RESOURCES_LOW_RAM = 1_500
    private const val MAX_ASSETS = 5_000
    private const val MAX_ASSETS_LOW_RAM = 800
    private val DEX_REGEX = Regex("^classes(\\d*)\\.dex$")

    fun analyze(file: File, options: AnalyzeOptions = AnalyzeOptions()): ApkReport {
        fun checkpoint(progress: Float, stage: String) {
            if (options.shouldCancel()) throw CancellationException("Analysis cancelled")
            options.onProgress?.invoke(progress, stage)
        }

        if (!file.exists() || !file.isFile) throw ApkFormatException("File does not exist")
        if (!file.name.endsWith(".apk", ignoreCase = true)) throw ApkFormatException("File is not an .apk file")
        if (file.length() <= 0) throw ApkFormatException("File is empty")
        if (file.length() > options.maxApkBytes) {
            throw ApkFormatException("APK is larger than the ${options.maxApkBytes / (1024 * 1024)} MB import limit")
        }
        val header = ByteArray(4)
        file.inputStream().use { it.read(header) }
        if (header.size < 4 || header[0] != 'P'.code.toByte() || header[1] != 'K'.code.toByte()) {
            throw ApkFormatException("File is not a valid ZIP/APK archive")
        }
        checkpoint(0.03f, "Reading ZIP index")
        val warnings = ArrayList<String>()
        HashPair.compute(file).let { hashes ->
            ZipFile(file).use { zip ->
                val entries = zip.entries().asSequence().toList()
                val byName = entries.associateBy { it.name }

                // --- Resources table (needed to resolve manifest references) ---
                checkpoint(0.08f, "Parsing resources.arsc")
                var resources: List<ResourceEntry> = emptyList()
                var lowRamTruncated = false
                val arscEntry = byName["resources.arsc"]
                if (arscEntry != null) {
                    try {
                        val bytes = readLimited(zip, arscEntry, options.maxResourcesBytes)
                        val cap = if (options.lowRamMode) MAX_RESOURCES_LOW_RAM else 250_000
                        resources = ResourceTableParser.parse(bytes, cap)
                        if (resources.size >= cap) {
                            lowRamTruncated = options.lowRamMode
                            warnings += "Resource table listing was capped at ${resources.size} entries."
                        }
                    } catch (e: Exception) {
                        warnings += "resources.arsc could not be parsed: ${e.message}"
                    }
                } else {
                    warnings += "APK has no resources.arsc (resource-less APK)."
                }
                val resourceById = resources.associateBy { it.id }

                // --- Binary manifest ---
                checkpoint(0.18f, "Decoding AndroidManifest.xml")
                val manifestEntry = byName["AndroidManifest.xml"]
                    ?: throw ApkFormatException("Not an Android APK: AndroidManifest.xml is missing")
                val manifestBytes = readLimited(zip, manifestEntry, options.maxManifestBytes)
                val manifestRoot = BinaryXmlParser.parse(manifestBytes)
                val manifestInfo = ManifestAnalyzer.analyze(manifestRoot) { refId ->
                    ResourceTableParser.resolveString(refId, resources, resourceById)
                }
                val permissions = ManifestAnalyzer.permissions(manifestRoot)

                // --- Assets and native libraries ---
                val assetCap = if (options.lowRamMode) MAX_ASSETS_LOW_RAM else MAX_ASSETS
                val assetEntries = entries.asSequence()
                    .filter { !it.isDirectory && it.name.startsWith("assets/") }
                    .sortedBy { it.name }
                    .toList()
                if (assetEntries.size > assetCap) lowRamTruncated = true
                val assets = assetEntries.take(assetCap).map { AssetEntry(it.name, it.size.coerceAtLeast(0)) }
                val nativeLibs = entries.asSequence()
                    .filter { !it.isDirectory && it.name.startsWith("lib/") && it.name.endsWith(".so") }
                    .map { it.name }
                    .sorted()
                    .toList()

                // --- Signatures ---
                checkpoint(0.28f, "Inspecting signatures")
                val signatures = try {
                    SignatureInspector.inspect(file, zip, warnings)
                } catch (e: Exception) {
                    warnings += "Signature inspection failed: ${e.message}"
                    SignatureInfo(notes = listOf("Signature inspection failed."))
                }

                // --- DEX files ---
                val dexEntries = entries.asSequence()
                    .filter { !it.isDirectory && DEX_REGEX.matches(it.name) }
                    .sortedBy { dexIndex(it.name) }
                    .toList()
                if (dexEntries.isEmpty()) warnings += "APK has no classes*.dex files."
                val dexInfos = ArrayList<DexInfo>()
                val classRefs = ArrayList<ClassRef>()
                val classCap = if (options.lowRamMode) MAX_CLASSES_LOW_RAM else MAX_CLASSES
                var classesTruncated = false
                dexEntries.forEachIndexed { index, entry ->
                    val p = 0.34f + 0.56f * (index.toFloat() / dexEntries.size.coerceAtLeast(1))
                    checkpoint(p, "Analyzing ${entry.name}")
                    try {
                        val bytes = readLimited(zip, entry, options.maxDexBytes)
                        val dex: DexFileData = DexParser.parse(entry.name, bytes)
                        dexInfos += DexInfo(
                            name = entry.name,
                            sizeBytes = entry.size.coerceAtLeast(bytes.size.toLong()),
                            version = dex.version,
                            classCount = dex.classes.size,
                            methodCount = dex.methodCount,
                            fieldCount = dex.fieldCount,
                            stringCount = dex.stringCount,
                        )
                        for (cls in dex.classes) {
                            if (cls.descriptor.startsWith("L") && cls.descriptor.endsWith(";")) {
                                if (classRefs.size >= classCap) { classesTruncated = true; break }
                                classRefs += ClassRef(entry.name, cls.descriptor, descriptorToJavaName(cls.descriptor), cls.accessFlags)
                            }
                        }
                    } catch (e: Exception) {
                        warnings += "${entry.name} could not be parsed: ${e.message}"
                    }
                }
                if (classesTruncated) {
                    lowRamTruncated = lowRamTruncated || options.lowRamMode
                    warnings += "Class listing was capped at ${classRefs.size} entries" + if (options.lowRamMode) " by low-RAM mode." else "."
                }

                checkpoint(1f, "Done")
                return ApkReport(
                    fileName = file.name,
                    sizeBytes = file.length(),
                    sha256 = hashes.sha256,
                    md5 = hashes.md5,
                    manifest = manifestInfo,
                    manifestXml = AxmlPrinter.toXml(manifestRoot),
                    permissions = permissions,
                    resources = resources,
                    assets = assets,
                    signatures = signatures,
                    dexFiles = dexInfos,
                    classes = classRefs.sortedWith(compareBy({ it.className.lowercase() }, { it.dexName })),
                    nativeLibraries = nativeLibs,
                    warnings = warnings,
                    lowRamTruncated = lowRamTruncated,
                )
            }
        }
    }

    /** Lists DEX entries without fully parsing them (used for quick metadata checks). */
    fun dexEntries(file: File): List<String> {
        ZipFile(file).use { zip ->
            return zip.entries().asSequence()
                .filter { !it.isDirectory && DEX_REGEX.matches(it.name) }
                .map { it.name }
                .sortedBy { dexIndex(it) }
                .toList()
        }
    }

    fun readZipEntry(file: File, name: String, maxBytes: Int = 64 * 1024 * 1024): ByteArray? {
        ZipFile(file).use { zip ->
            val entry = zip.getEntry(name) ?: return null
            return readLimited(zip, entry, maxBytes)
        }
    }

    private fun dexIndex(name: String): Int {
        val digits = name.removePrefix("classes").removeSuffix(".dex")
        return if (digits.isEmpty()) 1 else digits.toIntOrNull() ?: Int.MAX_VALUE
    }

    private fun readLimited(zip: ZipFile, entry: ZipEntry, maxBytes: Int): ByteArray {
        if (entry.size > maxBytes) throw ApkFormatException("${entry.name} exceeds the ${maxBytes / (1024 * 1024)} MB limit")
        zip.getInputStream(entry).use { input ->
            val out = ByteArrayOutputStream(minOf(entry.size.coerceAtLeast(0), 1_048_576L).toInt().coerceAtLeast(64))
            val buffer = ByteArray(64 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) throw ApkFormatException("${entry.name} exceeds the ${maxBytes / (1024 * 1024)} MB limit")
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }
    }

    private data class HashPair(val sha256: String, val md5: String) {
        companion object {
            fun compute(file: File): HashPair {
                val sha = MessageDigest.getInstance("SHA-256")
                val md5 = MessageDigest.getInstance("MD5")
                file.inputStream().use { input ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        sha.update(buffer, 0, read)
                        md5.update(buffer, 0, read)
                    }
                }
                return HashPair(sha.digest().joinToString("") { "%02x".format(it) }, md5.digest().joinToString("") { "%02x".format(it) })
            }
        }
    }
}
