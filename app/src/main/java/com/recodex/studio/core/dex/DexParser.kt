package com.recodex.studio.core.dex

import com.recodex.studio.core.apk.shortLE
import com.recodex.studio.core.apk.intLE

/** Pure-Kotlin DEX parser for headers, IDs, class definitions, fields, methods and code items. */
object DexParser {
    private const val NO_INDEX = -1
    private const val ENDIAN_CONSTANT = 0x12345678
    private const val MAX_ITEMS = 2_000_000

    fun parse(name: String, bytes: ByteArray): DexFileData {
        if (bytes.size < 112) throw DexFormatException("DEX file is too small")
        val magic = String(bytes, 0, 4, Charsets.US_ASCII)
        if (magic != "dex\n") throw DexFormatException("Bad DEX magic")
        var version = String(bytes, 4, 3, Charsets.US_ASCII).trim { it <= ' ' || it == '\u0000' }
        if (version.isEmpty()) version = "?"
        if (bytes.intLE(40) != ENDIAN_CONSTANT) throw DexFormatException("Unsupported DEX endian tag")
        val fileSize = bytes.intLE(32)
        if (fileSize > bytes.size) throw DexFormatException("DEX header file_size is larger than the file")

        val stringIdsSize = bytes.intLE(56)
        val stringIdsOff = bytes.intLE(60)
        val typeIdsSize = bytes.intLE(64)
        val typeIdsOff = bytes.intLE(68)
        val protoIdsSize = bytes.intLE(72)
        val protoIdsOff = bytes.intLE(76)
        val fieldIdsSize = bytes.intLE(80)
        val fieldIdsOff = bytes.intLE(84)
        val methodIdsSize = bytes.intLE(88)
        val methodIdsOff = bytes.intLE(92)
        val classDefsSize = bytes.intLE(96)
        val classDefsOff = bytes.intLE(100)
        checkTable(bytes, "string_ids", stringIdsSize, stringIdsOff, 4)
        checkTable(bytes, "type_ids", typeIdsSize, typeIdsOff, 4)
        checkTable(bytes, "proto_ids", protoIdsSize, protoIdsOff, 12)
        checkTable(bytes, "field_ids", fieldIdsSize, fieldIdsOff, 8)
        checkTable(bytes, "method_ids", methodIdsSize, methodIdsOff, 8)
        checkTable(bytes, "class_defs", classDefsSize, classDefsOff, 32)

        val strings = List(stringIdsSize) { i ->
            val dataOff = bytes.intLE(stringIdsOff + i * 4)
            if (dataOff <= 0 || dataOff >= bytes.size) "string@$i" else readMutf8(bytes, dataOff)
        }
        val types = List(typeIdsSize) { i ->
            val descriptorIdx = bytes.intLE(typeIdsOff + i * 4)
            strings.getOrNull(descriptorIdx) ?: "Lunknown;"
        }
        val protos = List(protoIdsSize) { i ->
            val base = protoIdsOff + i * 12
            val shortyIdx = bytes.intLE(base)
            val returnIdx = bytes.intLE(base + 4)
            val paramsOff = bytes.intLE(base + 8)
            val params = readTypeList(bytes, paramsOff, types)
            DexProto(
                shorty = strings.getOrNull(shortyIdx) ?: "",
                returnType = types.getOrNull(returnIdx) ?: "V",
                parameters = params,
            )
        }
        val fieldRefs = List(fieldIdsSize) { i ->
            val base = fieldIdsOff + i * 8
            DexFieldRef(
                classDescriptor = types.getOrNull(bytes.shortLE(base)) ?: "Lunknown;",
                type = types.getOrNull(bytes.shortLE(base + 2)) ?: "Ljava/lang/Object;",
                name = strings.getOrNull(bytes.intLE(base + 4)) ?: "field$i",
            )
        }
        val methodRefs = List(methodIdsSize) { i ->
            val base = methodIdsOff + i * 8
            val classIdx = bytes.shortLE(base)
            val protoIdx = bytes.shortLE(base + 2)
            val nameIdx = bytes.intLE(base + 4)
            val proto = protos.getOrNull(protoIdx)
            DexMethodRef(
                classDescriptor = types.getOrNull(classIdx) ?: "Lunknown;",
                name = strings.getOrNull(nameIdx) ?: "method$i",
                parameters = proto?.parameters ?: emptyList(),
                returnType = proto?.returnType ?: "V",
            )
        }

        val classes = ArrayList<DexClass>(classDefsSize)
        for (i in 0 until classDefsSize) {
            val base = classDefsOff + i * 32
            val classIdx = bytes.intLE(base)
            val access = bytes.intLE(base + 4)
            val superIdx = bytes.intLE(base + 8)
            val interfacesOff = bytes.intLE(base + 12)
            val sourceIdx = bytes.intLE(base + 16)
            val classDataOff = bytes.intLE(base + 24)
            val descriptor = types.getOrNull(classIdx) ?: "Lunknown;"
            val interfaces = readTypeList(bytes, interfacesOff, types)
            val fields = ArrayList<DexField>()
            val methods = ArrayList<DexMethod>()
            if (classDataOff > 0 && classDataOff < bytes.size) {
                try {
                    readClassData(bytes, classDataOff, fieldRefs, strings, types, methodRefs, fields, methods)
                } catch (e: Exception) {
                    throw DexFormatException("Bad class_data for $descriptor: ${e.message}")
                }
            }
            classes += DexClass(
                descriptor = descriptor,
                accessFlags = access,
                superclass = if (superIdx == NO_INDEX) null else types.getOrNull(superIdx),
                interfaces = interfaces,
                sourceFile = if (sourceIdx == NO_INDEX) null else strings.getOrNull(sourceIdx),
                fields = fields,
                methods = methods,
                dexName = name,
            )
        }
        return DexFileData(
            name = name, version = version, bytes = bytes, strings = strings, types = types,
            protos = protos, fieldRefs = fieldRefs, methodRefs = methodRefs, classes = classes,
        )
    }

    private fun checkTable(bytes: ByteArray, label: String, size: Int, off: Int, itemSize: Int) {
        if (size < 0 || size > MAX_ITEMS) throw DexFormatException("Bad $label size $size")
        if (size == 0) return
        val end = off.toLong() + size.toLong() * itemSize
        if (off < 0 || end > bytes.size) throw DexFormatException("$label table is outside the file")
    }

    private fun readTypeList(bytes: ByteArray, off: Int, types: List<String>): List<String> {
        if (off <= 0 || off + 4 > bytes.size) return emptyList()
        val size = bytes.intLE(off)
        if (size < 0 || size > 65535 || off + 4 + size * 2 > bytes.size) return emptyList()
        return List(size) { i ->
            types.getOrNull(bytes.shortLE(off + 4 + i * 2)) ?: "Ljava/lang/Object;"
        }
    }

    private fun readClassData(
        bytes: ByteArray,
        start: Int,
        fieldRefs: List<DexFieldRef>,
        strings: List<String>,
        types: List<String>,
        methodRefs: List<DexMethodRef>,
        outFields: MutableList<DexField>,
        outMethods: MutableList<DexMethod>,
    ) {
        var p = start
        fun uleb(): Int {
            var result = 0
            var shift = 0
            while (true) {
                if (p >= bytes.size) throw DexFormatException("uleb128 runs past end")
                val b = bytes[p++].toInt() and 0xFF
                result = result or ((b and 0x7F) shl shift)
                if (b and 0x80 == 0) break
                shift += 7
                if (shift > 28) throw DexFormatException("uleb128 is too long")
            }
            return result
        }
        val staticFields = uleb()
        val instanceFields = uleb()
        val directMethods = uleb()
        val virtualMethods = uleb()
        var fieldIdx = 0
        fun readFields(count: Int) {
            repeat(count) {
                fieldIdx += uleb()
                val access = uleb()
                val ref = fieldRefs.getOrNull(fieldIdx)
                outFields += DexField(access, ref?.type ?: "Ljava/lang/Object;", ref?.name ?: "field$fieldIdx")
            }
        }
        readFields(staticFields)
        fieldIdx = 0
        readFields(instanceFields)
        var methodIdx = 0
        fun readMethods(count: Int) {
            repeat(count) {
                methodIdx += uleb()
                val access = uleb()
                val codeOff = uleb()
                val ref = methodRefs.getOrNull(methodIdx)
                val code = if (codeOff > 0) readCode(bytes, codeOff, types) else null
                outMethods += DexMethod(
                    accessFlags = access,
                    name = ref?.name ?: "method$methodIdx",
                    parameters = ref?.parameters ?: emptyList(),
                    returnType = ref?.returnType ?: "V",
                    codeOffset = codeOff,
                    code = code,
                )
            }
        }
        readMethods(directMethods)
        methodIdx = 0
        readMethods(virtualMethods)
        @Suppress("UNUSED_VARIABLE") val unused = strings
    }

    private fun readCode(bytes: ByteArray, off: Int, types: List<String>): DexCode? {
        if (off < 0 || off + 16 > bytes.size) return null
        val registersSize = bytes.shortLE(off)
        val insSize = bytes.shortLE(off + 2)
        val outsSize = bytes.shortLE(off + 4)
        val triesSize = bytes.shortLE(off + 6)
        val insnsSize = bytes.intLE(off + 12)
        if (insnsSize < 0 || insnsSize > 2_000_000) return null
        val insnsStart = off + 16
        val insnsEnd = insnsStart + insnsSize * 2
        if (insnsEnd > bytes.size) return null
        val insns = ShortArray(insnsSize) { i -> bytes.shortLE(insnsStart + i * 2).toShort() }
        val tries = ArrayList<DexTry>()
        if (triesSize > 0) {
            var triesStart = insnsEnd
            if (insnsSize % 2 == 1) triesStart += 2
            val triesEnd = triesStart + triesSize * 8
            if (triesEnd + 4 <= bytes.size) {
                val handlersStart = triesEnd
                for (i in 0 until triesSize) {
                    val base = triesStart + i * 8
                    val startAddr = bytes.intLE(base)
                    val insnCount = bytes.shortLE(base + 4)
                    val handlerOff = bytes.shortLE(base + 6)
                    val handlers = readCatchHandlers(bytes, handlersStart, handlerOff, types)
                    tries += DexTry(startAddr, insnCount, handlers)
                }
            }
        }
        return DexCode(registersSize, insSize, outsSize, insns, tries)
    }

    private fun readCatchHandlers(bytes: ByteArray, listStart: Int, handlerOff: Int, types: List<String>): List<DexCatchHandler> {
        var p = listStart + handlerOff
        if (p < 0 || p >= bytes.size) return emptyList()
        fun uleb(): Int {
            var result = 0
            var shift = 0
            while (true) {
                if (p >= bytes.size) throw DexFormatException("uleb128 runs past end")
                val b = bytes[p++].toInt() and 0xFF
                result = result or ((b and 0x7F) shl shift)
                if (b and 0x80 == 0) break
                shift += 7
                if (shift > 28) throw DexFormatException("uleb128 is too long")
            }
            return result
        }
        fun sleb(): Int {
            var result = 0
            var shift = 0
            var b: Int
            do {
                if (p >= bytes.size) throw DexFormatException("sleb128 runs past end")
                b = bytes[p++].toInt() and 0xFF
                result = result or ((b and 0x7F) shl shift)
                shift += 7
            } while (b and 0x80 != 0 && shift < 35)
            if (shift < 32 && (b and 0x40) != 0) result = result or (-1 shl shift)
            return result
        }
        val size = sleb()
        val count = kotlin.math.abs(size)
        if (count > 65535) return emptyList()
        val handlers = ArrayList<DexCatchHandler>()
        repeat(count) {
            val typeIdx = uleb()
            val addr = uleb()
            handlers += DexCatchHandler(types.getOrNull(typeIdx), addr)
        }
        if (size <= 0) {
            val addr = uleb()
            handlers += DexCatchHandler(null, addr)
        }
        return handlers
    }

    /** Decodes Modified UTF-8 as used by DEX string_data_item. */
    internal fun readMutf8(bytes: ByteArray, start: Int): String {
        var p = start
        // skip utf16_size uleb128
        var shift = 0
        while (p < bytes.size) {
            val b = bytes[p++].toInt() and 0xFF
            if (b and 0x80 == 0) break
            shift += 7
            if (shift > 28) break
        }
        val sb = StringBuilder()
        while (p < bytes.size) {
            val a = bytes[p++].toInt() and 0xFF
            if (a == 0) break
            when {
                a and 0x80 == 0 -> sb.append(a.toChar())
                a and 0xE0 == 0xC0 && p < bytes.size -> {
                    val b = bytes[p++].toInt() and 0xFF
                    sb.append((((a and 0x1F) shl 6) or (b and 0x3F)).toChar())
                }
                a and 0xF0 == 0xE0 && p + 1 < bytes.size -> {
                    val b = bytes[p++].toInt() and 0xFF
                    val c = bytes[p++].toInt() and 0xFF
                    sb.append((((a and 0x0F) shl 12) or ((b and 0x3F) shl 6) or (c and 0x3F)).toChar())
                }
                else -> sb.append('\uFFFD')
            }
        }
        return sb.toString()
    }
}
