package com.recodex.studio.core.apk

/**
 * Parser for Android's compiled resource table (resources.arsc).
 * It reads the global string pool, type/key pools and simple or complex entries.
 * Configuration variants are de-duplicated by resource ID; the first (default) variant wins.
 */
object ResourceTableParser {
    private const val MAX_ENTRIES = 250_000

    fun parse(bytes: ByteArray, maxEntries: Int = MAX_ENTRIES): List<ResourceEntry> {
        if (bytes.size < 12) throw ApkFormatException("Resource table is too small")
        val reader = BinaryReader(bytes)
        val type = reader.u16()
        val headerSize = reader.u16()
        val totalSize = reader.u32().toInt()
        if (type != 0x0002) throw ApkFormatException("Not a resource table (type=0x${type.toString(16)})")
        val end = totalSize.coerceAtMost(bytes.size).let { if (it < 12) bytes.size else it }

        var globalStrings: List<String> = emptyList()
        val results = LinkedHashMap<Int, ResourceEntry>()

        var offset = headerSize
        while (offset + 8 <= end && results.size < maxEntries) {
            val chunkType = bytes.shortLE(offset)
            val chunkHeader = bytes.shortLE(offset + 2)
            val chunkSize = bytes.intLE(offset + 4)
            if (chunkSize < 8 || offset + chunkSize > end) break
            when (chunkType) {
                0x0001 -> if (globalStrings.isEmpty()) globalStrings = StringPool.parse(bytes, offset)
                0x0200 -> parsePackage(bytes, offset, end, globalStrings, results, maxEntries)
            }
            offset += chunkSize
        }
        return results.values.toList()
    }

    private fun parsePackage(
        bytes: ByteArray,
        pkgStart: Int,
        tableEnd: Int,
        globalStrings: List<String>,
        out: LinkedHashMap<Int, ResourceEntry>,
        maxEntries: Int,
    ) {
        val pkgType = bytes.shortLE(pkgStart)
        if (pkgType != 0x0200) return
        val headerSize = bytes.shortLE(pkgStart + 2)
        val pkgSize = bytes.intLE(pkgStart + 4)
        val pkgEnd = (pkgStart + pkgSize).coerceAtMost(tableEnd)
        if (headerSize < 284 || pkgStart + headerSize > pkgEnd) return
        val pkgId = bytes.intLE(pkgStart + 8)
        val typeStringsOffset = bytes.intLE(pkgStart + 268)
        val keyStringsOffset = bytes.intLE(pkgStart + 276)

        val typeStrings = try {
            if (typeStringsOffset > 0 && pkgStart + typeStringsOffset < pkgEnd) {
                StringPool.parse(bytes, pkgStart + typeStringsOffset)
            } else emptyList()
        } catch (_: Exception) { emptyList() }
        val keyStrings = try {
            if (keyStringsOffset > 0 && pkgStart + keyStringsOffset < pkgEnd) {
                StringPool.parse(bytes, pkgStart + keyStringsOffset)
            } else emptyList()
        } catch (_: Exception) { emptyList() }

        var offset = pkgStart + headerSize
        while (offset + 8 <= pkgEnd && out.size < maxEntries) {
            val chunkType = bytes.shortLE(offset)
            val chunkHeader = bytes.shortLE(offset + 2)
            val chunkSize = bytes.intLE(offset + 4)
            if (chunkSize < 8 || offset + chunkSize > pkgEnd) break
            if (chunkType == 0x0201) {
                parseTypeChunk(bytes, offset, chunkHeader, chunkSize, pkgId, typeStrings, keyStrings, globalStrings, out, maxEntries)
            }
            offset += chunkSize
        }
    }

    private fun parseTypeChunk(
        bytes: ByteArray,
        chunkStart: Int,
        headerSize: Int,
        chunkSize: Int,
        pkgId: Int,
        typeStrings: List<String>,
        keyStrings: List<String>,
        globalStrings: List<String>,
        out: LinkedHashMap<Int, ResourceEntry>,
        maxEntries: Int,
    ) {
        val chunkEnd = chunkStart + chunkSize
        if (chunkStart + 20 > chunkEnd) return
        val typeId = bytes[chunkStart + 8].toInt() and 0xFF
        val flags = bytes[chunkStart + 9].toInt() and 0xFF
        val entryCount = bytes.intLE(chunkStart + 12)
        val entriesStart = bytes.intLE(chunkStart + 16)
        if (entryCount < 0 || entryCount > 1_000_000) return
        val typeName = typeStrings.getOrNull(typeId - 1) ?: return
        val indexStart = chunkStart + headerSize
        val dataStart = chunkStart + entriesStart
        val sparse = flags and 0x01 != 0
        val offset16 = flags and 0x02 != 0
        val offsets = ArrayList<Pair<Int, Int>>(entryCount) // entry index -> byte offset
        if (sparse) {
            if (indexStart + entryCount * 4 > chunkEnd) return
            for (i in 0 until entryCount) {
                val idx = bytes.shortLE(indexStart + i * 4)
                val off = bytes.shortLE(indexStart + i * 4 + 2) * 4
                offsets += idx to off
            }
        } else if (offset16) {
            if (indexStart + entryCount * 2 > chunkEnd) return
            for (i in 0 until entryCount) {
                val raw = bytes.shortLE(indexStart + i * 2)
                if (raw != 0xFFFF) offsets += i to raw * 4
            }
        } else {
            if (indexStart + entryCount * 4 > chunkEnd) return
            for (i in 0 until entryCount) {
                val raw = bytes.intLE(indexStart + i * 4)
                if (raw != -1) offsets += i to raw
            }
        }
        for ((entryIndex, relOffset) in offsets) {
            if (out.size >= maxEntries) return
            val e = dataStart + relOffset
            if (e + 8 > chunkEnd) continue
            val entrySize = bytes.shortLE(e)
            val entryFlags = bytes.shortLE(e + 2)
            val keyIdx = bytes.intLE(e + 4)
            val resId = (pkgId shl 24) or (typeId shl 16) or (entryIndex and 0xFFFF)
            if (out.containsKey(resId)) continue
            val keyName = keyStrings.getOrNull(keyIdx) ?: "res_0x%04x".format(entryIndex)
            if (entryFlags and 0x0001 != 0) { // complex/bag entry
                out[resId] = ResourceEntry(
                    id = resId, type = typeName, name = keyName,
                    value = "(complex value)", isComplex = true,
                )
                continue
            }
            val valuePos = e + entrySize
            if (valuePos + 8 > chunkEnd) continue
            val valueType = bytes[valuePos + 3].toInt() and 0xFF
            val valueData = bytes.intLE(valuePos + 4)
            val display = ResValue.format(valueType, valueData, globalStrings)
            val ref = valueType == ResValue.TYPE_REFERENCE || valueType == ResValue.TYPE_DYNAMIC_REFERENCE
            out[resId] = ResourceEntry(
                id = resId,
                type = typeName,
                name = keyName,
                value = display,
                isReference = ref,
                refId = if (ref) valueData else 0,
            )
        }
    }

    /**
     * Resolves a resource ID to a display string. References are followed up to [maxDepth] hops.
     * Returns null when the ID is not a simple string-valued resource.
     */
    fun resolveString(id: Int, entries: List<ResourceEntry>, byId: Map<Int, ResourceEntry> = entries.associateBy { it.id }, maxDepth: Int = 6): String? {
        var current = id
        repeat(maxDepth) {
            val entry = byId[current] ?: return null
            if (entry.isComplex) return null
            if (entry.isReference) {
                current = entry.refId
                return@repeat
            }
            val value = entry.value
            return if (value.startsWith("@0x") || value == "@null" || value == "@empty") null else value
        }
        return null
    }
}
