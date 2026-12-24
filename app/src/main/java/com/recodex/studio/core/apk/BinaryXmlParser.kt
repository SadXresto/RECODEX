package com.recodex.studio.core.apk

/** Minimal XML node tree produced from Android binary XML (AXML). */
data class AxmlNode(
    val name: String,
    val namespace: String? = null,
    val attributes: List<AxmlAttribute> = emptyList(),
    val children: MutableList<AxmlNode> = mutableListOf(),
    val text: String? = null,
) {
    fun attr(name: String): AxmlAttribute? =
        attributes.firstOrNull { it.name == name || it.name.substringAfter(':') == name }

    fun child(name: String): AxmlNode? = children.firstOrNull { it.name == name }
    fun children(name: String): List<AxmlNode> = children.filter { it.name == name }
    fun all(block: (AxmlNode) -> Boolean): List<AxmlNode> {
        val out = mutableListOf<AxmlNode>()
        fun walk(node: AxmlNode) {
            if (block(node)) out += node
            node.children.forEach(::walk)
        }
        walk(this)
        return out
    }
}

data class AxmlAttribute(
    val namespace: String?,
    val name: String,
    val rawValue: String?,
    val value: String,
    val valueType: Int,
    val valueData: Int,
    val resourceId: Int = 0,
) {
    val isReference: Boolean get() = valueType == ResValue.TYPE_REFERENCE || valueType == ResValue.TYPE_DYNAMIC_REFERENCE
    val isString: Boolean get() = valueType == ResValue.TYPE_STRING
}

internal object ResValue {
    const val TYPE_NULL = 0x00
    const val TYPE_REFERENCE = 0x01
    const val TYPE_ATTRIBUTE = 0x02
    const val TYPE_STRING = 0x03
    const val TYPE_FLOAT = 0x04
    const val TYPE_DIMENSION = 0x05
    const val TYPE_FRACTION = 0x06
    const val TYPE_DYNAMIC_REFERENCE = 0x07
    const val TYPE_DYNAMIC_ATTRIBUTE = 0x08
    const val TYPE_INT_DEC = 0x10
    const val TYPE_INT_HEX = 0x11
    const val TYPE_INT_BOOLEAN = 0x12
    const val TYPE_FIRST_COLOR_INT = 0x1C
    const val TYPE_LAST_COLOR_INT = 0x1F

    fun format(type: Int, data: Int, strings: List<String>?): String = when (type) {
        TYPE_NULL -> if (data == 1) "@empty" else "@null"
        TYPE_REFERENCE -> "@0x%08x".format(data.toLong() and 0xFFFFFFFFL)
        TYPE_DYNAMIC_REFERENCE -> "@dynamic/0x%08x".format(data)
        TYPE_ATTRIBUTE -> "?0x%08x".format(data)
        TYPE_DYNAMIC_ATTRIBUTE -> "?dynamic/0x%08x".format(data)
        TYPE_STRING -> strings?.getOrNull(data) ?: "@string/$data"
        TYPE_FLOAT -> Float.fromBits(data).toString()
        TYPE_DIMENSION -> formatComplex(data, isFraction = false)
        TYPE_FRACTION -> formatComplex(data, isFraction = true)
        TYPE_INT_DEC -> data.toString()
        TYPE_INT_HEX -> "0x%08x".format(data)
        TYPE_INT_BOOLEAN -> if (data != 0) "true" else "false"
        in TYPE_FIRST_COLOR_INT..TYPE_LAST_COLOR_INT -> "#%08x".format(data)
        else -> "0x%08x (type 0x%02x)".format(data, type)
    }

    private fun formatComplex(data: Int, isFraction: Boolean): String {
        val radix = when ((data shr 4) and 0x3) {
            0 -> 1.0 / (1 shl 8)
            1 -> 1.0 / (1 shl 15)
            2 -> 1.0 / (1 shl 23)
            else -> 1.0 / (1 shl 31)
        }
        val mantissa = (data and 0xFFFFFF00.toInt()).toDouble()
        val unit = if (isFraction) 100.0 else -1.0
        if (isFraction) return "%.2f%%".format(mantissa * radix * 100.0)
        val value = mantissa * radix
        val suffix = when ((data shr 0) and 0xF) {
            0 -> "px"; 1 -> "dp"; 2 -> "sp"; 3 -> "pt"; 4 -> "in"; 5 -> "mm"; else -> "px"
        }
        return "$value$suffix".also { if (unit < 0) Unit }
    }
}

object StringPool {
    /** Parses a ResStringPool chunk that starts at [chunkStart] inside [data]. */
    fun parse(data: ByteArray, chunkStart: Int): List<String> {
        val reader = BinaryReader(data, chunkStart)
        val type = reader.u16()
        val headerSize = reader.u16()
        val chunkSize = reader.u32().toInt()
        if (type != 0x0001) throw ApkFormatException("Not a string pool chunk at $chunkStart (type=0x${type.toString(16)})")
        if (chunkSize < 28 || chunkStart + chunkSize > data.size) throw ApkFormatException("Bad string pool size")
        val stringCount = reader.u32().toInt()
        val styleCount = reader.u32().toInt()
        val flags = reader.u32().toInt()
        val stringsStart = reader.u32().toInt()
        reader.u32() // stylesStart
        if (stringCount < 0 || stringCount > 2_000_000) throw ApkFormatException("Bad string count $stringCount")
        val offsets = IntArray(stringCount) { reader.u32().toInt() }
        val isUtf8 = flags and 0x100 != 0
        val base = chunkStart + stringsStart
        val limit = chunkStart + chunkSize
        val result = ArrayList<String>(stringCount)
        for (i in 0 until stringCount) {
            val start = base + offsets[i]
            if (start < 0 || start >= limit || start >= data.size) {
                result += ""
                continue
            }
            result += if (isUtf8) readUtf8(data, start, limit) else readUtf16(data, start, limit)
        }
        // styleCount is read only to keep the layout explicit.
        @Suppress("UNUSED_VARIABLE") val ignoredStyles = styleCount
        return result
    }

    private fun readUtf8(data: ByteArray, start: Int, limit: Int): String {
        var p = start
        fun readLen(): Int {
            if (p >= limit) return 0
            val b = data[p].toInt() and 0xFF
            return if (b and 0x80 != 0) {
                if (p + 1 >= limit) return 0
                val v = ((b and 0x7F) shl 8) or (data[p + 1].toInt() and 0xFF)
                p += 2
                v
            } else {
                p += 1
                b
            }
        }
        readLen() // UTF-16 length (unused)
        val byteLen = readLen().coerceAtMost(limit - p)
        val sb = StringBuilder(byteLen)
        var i = 0
        while (i < byteLen) {
            val a = data[p + i].toInt() and 0xFF
            when {
                a and 0x80 == 0 -> { sb.append(a.toChar()); i += 1 }
                a and 0xE0 == 0xC0 && i + 1 < byteLen -> {
                    val b = data[p + i + 1].toInt() and 0xFF
                    sb.append((((a and 0x1F) shl 6) or (b and 0x3F)).toChar()); i += 2
                }
                a and 0xF0 == 0xE0 && i + 2 < byteLen -> {
                    val b = data[p + i + 1].toInt() and 0xFF
                    val c = data[p + i + 2].toInt() and 0xFF
                    sb.append((((a and 0x0F) shl 12) or ((b and 0x3F) shl 6) or (c and 0x3F)).toChar()); i += 3
                }
                else -> { sb.append('\uFFFD'); i += 1 }
            }
        }
        return sb.toString()
    }

    private fun readUtf16(data: ByteArray, start: Int, limit: Int): String {
        var p = start
        if (p + 2 > limit) return ""
        var len = data.shortLE(p)
        p += 2
        if (len and 0x8000 != 0) {
            if (p + 2 > limit) return ""
            len = ((len and 0x7FFF) shl 16) or data.shortLE(p)
            p += 2
        }
        val charCount = len.coerceAtMost((limit - p) / 2)
        val chars = CharArray(charCount) { i -> data.shortLE(p + i * 2).toChar() }
        return String(chars)
    }
}

/** Parser for compiled AndroidManifest.xml (AXML) with namespace and attribute decoding. */
object BinaryXmlParser {
    fun parse(bytes: ByteArray): AxmlNode {
        if (bytes.size < 8) throw ApkFormatException("Manifest is too small")
        val reader = BinaryReader(bytes)
        val type = reader.u16()
        val headerSize = reader.u16()
        val totalSize = reader.u32().toInt()
        if (type != 0x0003) throw ApkFormatException("Not binary XML (type=0x${type.toString(16)})")
        val end = totalSize.coerceAtMost(bytes.size).let { if (it < 8) bytes.size else it }

        var strings: List<String> = emptyList()
        val resourceMap = mutableListOf<Int>()
        val namespaces = linkedMapOf<String, String>() // uri -> prefix
        val stack = ArrayDeque<AxmlNode>()
        var root: AxmlNode? = null

        var offset = headerSize
        while (offset + 8 <= end) {
            val chunkType = bytes.shortLE(offset)
            val chunkHeader = bytes.shortLE(offset + 2)
            val chunkSize = bytes.intLE(offset + 4)
            if (chunkSize < 8 || offset + chunkSize > end) break
            when (chunkType) {
                0x0001 -> strings = StringPool.parse(bytes, offset)
                0x0180 -> {
                    var p = offset + chunkHeader
                    while (p + 4 <= offset + chunkSize) {
                        resourceMap += bytes.intLE(p)
                        p += 4
                    }
                }
                0x0100 -> { // start namespace
                    if (chunkSize >= 24) {
                        val prefixIdx = bytes.intLE(offset + chunkHeader)
                        val uriIdx = bytes.intLE(offset + chunkHeader + 4)
                        val prefix = strings.getOrNull(prefixIdx).orEmpty()
                        val uri = strings.getOrNull(uriIdx).orEmpty()
                        namespaces[uri] = prefix
                    }
                }
                0x0101 -> { /* end namespace */ }
                0x0102 -> { // start element
                    if (chunkSize >= 36) {
                        val nsIdx = bytes.intLE(offset + chunkHeader)
                        val nameIdx = bytes.intLE(offset + chunkHeader + 4)
                        val attrStart = bytes.shortLE(offset + chunkHeader + 8)
                        val attrSize = bytes.shortLE(offset + chunkHeader + 10).let { if (it < 20) 20 else it }
                        val attrCount = bytes.shortLE(offset + chunkHeader + 12)
                        val elemName = strings.getOrNull(nameIdx) ?: "?"
                        val attrs = ArrayList<AxmlAttribute>(attrCount)
                        var ap = offset + chunkHeader + attrStart
                        for (i in 0 until attrCount) {
                            if (ap + 20 > offset + chunkSize) break
                            val aNsIdx = bytes.intLE(ap)
                            val aNameIdx = bytes.intLE(ap + 4)
                            val rawIdx = bytes.intLE(ap + 8)
                            val valueSize = bytes.shortLE(ap + 12)
                            val valueType = bytes[ap + 15].toInt() and 0xFF
                            val valueData = bytes.intLE(ap + 16)
                            val nsUri = strings.getOrNull(aNsIdx)
                            var aName = strings.getOrNull(aNameIdx).orEmpty()
                            var resid = 0
                            if (aName.isBlank() && aNameIdx in resourceMap.indices) {
                                resid = resourceMap[aNameIdx]
                                aName = AndroidAttrNames.nameFor(resid) ?: "attr_0x%08x".format(resid)
                            }
                            val prefix = nsUri?.let { namespaces[it] }?.takeIf { it.isNotBlank() }
                            val displayName = if (prefix != null) "$prefix:$aName" else aName
                            var value = ResValue.format(valueType, valueData, strings)
                            val rawString = if (rawIdx >= 0) strings.getOrNull(rawIdx) else null
                            if (valueType == ResValue.TYPE_STRING && rawString != null) value = rawString
                            if (valueType == ResValue.TYPE_REFERENCE && resid == 0) {
                                // Keep the raw reference; it can be resolved against resources.arsc.
                            }
                            attrs += AxmlAttribute(
                                namespace = prefix,
                                name = displayName,
                                rawValue = rawString,
                                value = value,
                                valueType = valueType,
                                valueData = valueData,
                                resourceId = resid,
                            )
                            ap += attrSize
                        }
                        val node = AxmlNode(
                            name = elemName,
                            namespace = strings.getOrNull(nsIdx),
                            attributes = attrs,
                        )
                        if (stack.isNotEmpty()) stack.last().children += node else if (root == null) root = node
                        stack.addLast(node)
                    }
                }
                0x0103 -> { // end element
                    if (stack.isNotEmpty()) stack.removeLast()
                }
                0x0104 -> { // CDATA
                    if (chunkSize >= 28) {
                        val cdIdx = bytes.intLE(offset + chunkHeader)
                        val text = strings.getOrNull(cdIdx)
                        if (text != null) stack.lastOrNull()?.let { node ->
                            node.children += AxmlNode("#text", text = text)
                        }
                    }
                }
            }
            offset += chunkSize
        }
        return root ?: throw ApkFormatException("Binary XML has no root element")
    }
}

/** Common framework attribute resource IDs used when an obfuscated manifest stores blank names. */
internal object AndroidAttrNames {
    private val names = mapOf(
        0x01010001 to "label", 0x01010002 to "icon", 0x01010003 to "name",
        0x0101000e to "enabled", 0x0101000f to "debuggable", 0x01010010 to "exported",
        0x01010018 to "authorities", 0x0101001d to "launchMode", 0x0101020c to "minSdkVersion",
        0x0101021b to "versionCode", 0x0101021c to "versionName", 0x01010270 to "targetSdkVersion",
        0x01010280 to "allowBackup", 0x010104ec to "usesCleartextTraffic", 0x01010271 to "maxSdkVersion",
        0x01010572 to "compileSdkVersion", 0x01010573 to "compileSdkVersionCodename",
        0x01010024 to "value", 0x01010025 to "resource", 0x01010027 to "mimeType",
        0x01010028 to "scheme", 0x01010029 to "host", 0x0101002a to "port", 0x0101002b to "path",
        0x0101002c to "pathPrefix", 0x0101002d to "pathPattern", 0x0101002e to "pathAdvancedPattern",
        0x0101002f to "pathSuffix", 0x01010030 to "pathAdvancedSuffix", 0x01010031 to "pathSuffixPattern",
        0x01010032 to "mimeGroup", 0x01010033 to "targetPackage", 0x01010034 to "process",
        0x01010035 to "taskAffinity", 0x01010036 to "multiprocess", 0x01010037 to "finishOnTaskLaunch",
        0x01010038 to "clearTaskOnLaunch", 0x01010039 to "stateNotNeeded", 0x0101003a to "excludeFromRecents",
        0x0101003b to "authorities", 0x0101003c to "syncable", 0x0101003d to "initOrder",
        0x0101003e to "grantUriPermissions", 0x0101003f to "priority", 0x01010040 to "launchMode",
        0x01010041 to "screenOrientation", 0x01010042 to "configChanges", 0x01010043 to "description",
        0x01010044 to "targetClass", 0x01010045 to "backupAgent", 0x01010046 to "allowTaskReparenting",
        0x01010047 to "windowSoftInputMode", 0x01010204 to "required", 0x0101026c to "installLocation",
        0x0101028e to "largeHeap", 0x01010232 to "hardwareAccelerated", 0x0101048f to "extractNativeLibs",
        0x010104ea to "networkSecurityConfig", 0x01010527 to "requestLegacyExternalStorage",
        0x0101057a to "foregroundServiceType",
    )
    fun nameFor(id: Int): String? = names[id]
}
