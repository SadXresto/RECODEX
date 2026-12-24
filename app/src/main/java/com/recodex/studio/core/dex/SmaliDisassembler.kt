package com.recodex.studio.core.dex

/**
 * Human-readable Smali disassembler built on [DexParser]. It decodes instruction formats, branch
 * labels, switch/array payloads and try/catch regions. It is a viewer, not an assembler.
 */
object SmaliDisassembler {

    fun disassembleClass(file: DexFileData, clazz: DexClass): String = buildString {
        val classFlags = accessFlagKeywords(clazz.accessFlags, FlagKind.CLASS)
        append(".class")
        if (classFlags.isNotEmpty()) append(' ').append(classFlags)
        append(' ').append(clazz.descriptor).append('\n')
        append(".super ").append(clazz.superclass ?: "Ljava/lang/Object;").append('\n')
        clazz.sourceFile?.let { append(".source \"").append(it.replace("\"", "\\\"")).append("\"\n") }
        if (clazz.interfaces.isNotEmpty()) {
            append('\n')
            clazz.interfaces.forEach { append(".implements ").append(it).append('\n') }
        }
        val staticFields = clazz.fields.filter { it.accessFlags and 0x8 != 0 }
        val instanceFields = clazz.fields.filter { it.accessFlags and 0x8 == 0 }
        if (staticFields.isNotEmpty()) {
            append("\n# static fields\n")
            staticFields.forEach { f ->
                append(".field ").append(accessFlagKeywords(f.accessFlags, FlagKind.FIELD)).append(' ')
                    .append(f.descriptor).append('\n')
            }
        }
        if (instanceFields.isNotEmpty()) {
            append("\n# instance fields\n")
            instanceFields.forEach { f ->
                append(".field ").append(accessFlagKeywords(f.accessFlags, FlagKind.FIELD)).append(' ')
                    .append(f.descriptor).append('\n')
            }
        }
        val direct = clazz.methods.filter { it.accessFlags and 0x8 != 0 || it.accessFlags and 0x2 != 0 || it.isConstructor }
        val virtual = clazz.methods.filter { it !in direct }
        if (direct.isNotEmpty()) {
            append("\n# direct methods\n")
            direct.forEach { append('\n').append(disassembleMethod(file, it)).append('\n') }
        }
        if (virtual.isNotEmpty()) {
            append("\n# virtual methods\n")
            virtual.forEach { append('\n').append(disassembleMethod(file, it)).append('\n') }
        }
    }

    fun disassembleMethod(file: DexFileData, method: DexMethod): String = buildString {
        val flags = accessFlagKeywords(method.accessFlags, FlagKind.METHOD)
        append(".method")
        if (flags.isNotEmpty()) append(' ').append(flags)
        append(' ').append(method.name).append(method.descriptor.removePrefix(method.name)).append('\n')
        val code = method.code
        if (code == null) {
            append("    # No code item (abstract or native method)\n")
            append(".end method")
            return@buildString
        }
        append("    .registers ").append(code.registersSize).append('\n')
        val body = renderCode(file, code)
        if (body.isNotEmpty()) {
            append('\n')
            append(body)
            if (!body.endsWith("\n")) append('\n')
        }
        append(".end method")
    }

    private fun renderCode(file: DexFileData, code: DexCode): String {
        val units = code.insns
        val unitAt = { i: Int -> units[i].toInt() and 0xFFFF }
        val payloadWidths = HashMap<Int, Int>()
        val payloadSwitchBase = HashMap<Int, Int>() // payload address -> owning switch address
        val labels = sortedSetOf<Int>()
        val payloads = sortedSetOf<Int>()

        fun payloadWidth(addr: Int): Int {
            if (addr < 0 || addr + 2 > units.size) return 1
            val ident = unitAt(addr)
            return when (ident and 0xFF) {
                0x01 -> {
                    if (addr + 4 > units.size) 1
                    else 4 + unitAt(addr + 1) * 2
                }
                0x02 -> {
                    if (addr + 2 > units.size) 1
                    else 2 + unitAt(addr + 1) * 4
                }
                0x03 -> {
                    if (addr + 4 > units.size) 1
                    else {
                        val elementWidth = unitAt(addr + 1)
                        val size = unitAt(addr + 2) or (unitAt(addr + 3) shl 16)
                        val bytes = elementWidth.toLong() * size.toLong()
                        4 + ((bytes + 1) / 2).toInt()
                    }
                }
                else -> 1
            }
        }

        // Pass 1: find instruction boundaries, payloads, branch targets and labels.
        var addr = 0
        var guard = 0
        while (addr < units.size && guard++ < 1_000_000) {
            val u0 = unitAt(addr)
            val low = u0 and 0xFF
            if (low == 0x00 && (u0 shr 8) in 1..3) {
                val w = payloadWidth(addr).coerceAtMost(units.size - addr)
                payloadWidths[addr] = w
                payloads += addr
                addr += w
                continue
            }
            val op = OpcodeTable[low] ?: break
            val width = OpcodeTable.width(op.format).coerceAtMost(units.size - addr)
            when (op.format) {
                "10t" -> labels += addr + signExtend(u0 shr 8, 8)
                "20t" -> if (addr + 1 < units.size) labels += addr + signExtend(unitAt(addr + 1), 16)
                "30t" -> if (addr + 2 < units.size) labels += addr + s32(unitAt(addr + 1), unitAt(addr + 2))
                "21t" -> if (addr + 1 < units.size) labels += addr + signExtend(unitAt(addr + 1), 16)
                "22t" -> if (addr + 1 < units.size) labels += addr + signExtend(unitAt(addr + 1), 16)
                "31t" -> if (addr + 2 < units.size) {
                    val payloadAddr = addr + s32(unitAt(addr + 1), unitAt(addr + 2))
                    if (payloadAddr in 0 until units.size) {
                        payloadSwitchBase[payloadAddr] = addr
                        if (low == 0x2b || low == 0x2c) {
                            if (unitAt(payloadAddr) == 0x0100 && payloadAddr + 4 <= units.size) {
                                val size = unitAt(payloadAddr + 1)
                                for (i in 0 until size) {
                                    val t = payloadAddr + 4 + i * 2
                                    if (t + 1 < units.size) labels += addr + s32(unitAt(t), unitAt(t + 1))
                                }
                            } else if (unitAt(payloadAddr) == 0x0200 && payloadAddr + 2 <= units.size) {
                                val size = unitAt(payloadAddr + 1)
                                val targetsBase = payloadAddr + 2 + size * 2
                                for (i in 0 until size) {
                                    val t = targetsBase + i * 2
                                    if (t + 1 < units.size) labels += addr + s32(unitAt(t), unitAt(t + 1))
                                }
                            }
                        } else if (low == 0x26) {
                            labels += payloadAddr
                        }
                    }
                }
            }
            addr += width.coerceAtLeast(1)
        }
        for (t in code.tries) {
            labels += t.startAddr
            labels += t.startAddr + t.insnCount
            t.handlers.forEach { labels += it.addr }
        }

        val sb = StringBuilder()
        // Try/catch directives come before the instructions in Smali.
        code.tries.forEachIndexed { ti, t ->
            t.handlers.forEach { h ->
                if (h.typeDescriptor == null) {
                    sb.append("    .catchall {:l_${hex(t.startAddr)} .. :l_${hex(t.startAddr + t.insnCount)}} :l_${hex(h.addr)}\n")
                } else {
                    sb.append("    .catch ${h.typeDescriptor} {:l_${hex(t.startAddr)} .. :l_${hex(t.startAddr + t.insnCount)}} :l_${hex(h.addr)}\n")
                }
            }
            @Suppress("UNUSED_VARIABLE") val tiUnused = ti
        }

        // Pass 2: emit labels, payload data and formatted instructions.
        addr = 0
        guard = 0
        while (addr < units.size && guard++ < 1_000_000) {
            if (addr in labels) sb.append("    :l_${hex(addr)}\n")
            val payloadWidth = payloadWidths[addr]
            if (payloadWidth != null) {
                appendPayload(sb, units, addr, payloadSwitchBase[addr] ?: addr)
                addr += payloadWidth.coerceAtLeast(1)
                continue
            }
            val u0 = unitAt(addr)
            val low = u0 and 0xFF
            val op = OpcodeTable[low]
            if (op == null) {
                sb.append("    nop # unknown opcode 0x").append("%02x".format(low)).append('\n')
                addr += 1
                continue
            }
            val width = OpcodeTable.width(op.format)
            if (addr + width > units.size) break
            val rendered = try {
                formatInstruction(file, units, addr, u0, op, ::label)
            } catch (e: Exception) {
                "${op.name} # undecodable: ${e.message}"
            }
            sb.append("    ").append(rendered).append('\n')
            addr += width
        }
        return sb.toString()
    }

    private fun label(addr: Int): String = ":l_${hex(addr)}"

    private fun hex(addr: Int): String = "%04x".format(addr and 0xFFFF)

    private fun appendPayload(sb: StringBuilder, units: ShortArray, addr: Int, switchAddr: Int) {
        fun u(i: Int): Int = if (i in units.indices) units[i].toInt() and 0xFFFF else 0
        if (addr >= units.size) return
        when (u(addr) and 0xFF) {
            0x01 -> {
                val size = u(addr + 1)
                val firstKey = s32(u(addr + 2), u(addr + 3))
                sb.append("    .packed-switch 0x").append(Integer.toHexString(firstKey)).append('\n')
                for (i in 0 until size) {
                    val t = addr + 4 + i * 2
                    if (t + 1 >= units.size) break
                    val target = switchAddr + s32(u(t), u(t + 1))
                    sb.append("        ").append(label(target)).append(" # key 0x").append(Integer.toHexString(firstKey + i)).append('\n')
                }
            }
            0x02 -> {
                val size = u(addr + 1)
                sb.append("    .sparse-switch\n")
                val keysBase = addr + 2
                val targetsBase = keysBase + size * 2
                for (i in 0 until size) {
                    val k = keysBase + i * 2
                    val t = targetsBase + i * 2
                    if (k + 1 >= units.size || t + 1 >= units.size) break
                    val key = s32(u(k), u(k + 1))
                    val target = switchAddr + s32(u(t), u(t + 1))
                    sb.append("        0x").append(Integer.toHexString(key)).append(" -> ").append(label(target)).append('\n')
                }
            }
            0x03 -> {
                val elementWidth = u(addr + 1)
                val size = u(addr + 2) or (u(addr + 3) shl 16)
                sb.append("    .array-data ").append(elementWidth).append('\n')
                var p = addr + 4
                val count = size.coerceAtMost(512)
                for (i in 0 until count) {
                    if (p + (elementWidth + 1) / 2 > units.size) break
                    sb.append("        ")
                    when (elementWidth) {
                        1 -> sb.append("0x%02xt".format(u(p) and 0xFF))
                        2 -> sb.append("0x%04xt".format(u(p)))
                        4 -> sb.append("0x%08x".format(s32(u(p), u(p + 1)))).append('t')
                        8 -> sb.append("0x%016xL".format(
                            (u(p).toLong() or (u(p + 1).toLong() shl 16) or (u(p + 2).toLong() shl 32) or (u(p + 3).toLong() shl 48))
                        ))
                        else -> sb.append("0x").append("%04x".format(u(p)))
                    }
                    sb.append('\n')
                    p += (elementWidth + 1) / 2
                }
                if (size > count) sb.append("        # ... ").append(size - count).append(" more elements\n")
                sb.append("    .end array-data\n")
            }
        }
    }

    private fun formatInstruction(
        file: DexFileData,
        units: ShortArray,
        addr: Int,
        u0raw: Int,
        op: Opcode,
        label: (Int) -> String,
    ): String {
        fun u(i: Int): Int = units[addr + i].toInt() and 0xFFFF
        val aa = (u0raw shr 8) and 0xFF
        val a = (u0raw shr 8) and 0xF
        val b = (u0raw shr 12) and 0xF
        val name = op.name
        fun reg(i: Int) = "v$i"
        fun ref(kind: RefKind, index: Int): String = when (kind) {
            RefKind.STRING -> quote(file.string(index))
            RefKind.TYPE -> file.type(index)
            RefKind.FIELD -> file.fieldRef(index)?.descriptor ?: "field@$index"
            RefKind.METHOD -> file.methodRef(index)?.descriptor ?: "method@$index"
            RefKind.PROTO -> file.protoRef(index)?.let { "(${it.parameters.joinToString("")})${it.returnType}" } ?: "proto@$index"
            RefKind.CALL_SITE -> "call_site@$index"
            RefKind.METHOD_HANDLE -> "method_handle@$index"
            RefKind.NONE -> index.toString()
        }
        fun regList(): String {
            val count = ((u0raw shr 12) and 0xF).coerceAtMost(5)
            val g = (u0raw shr 8) and 0xF
            val u2 = u(2)
            val regs = listOf(u2 and 0xF, (u2 shr 4) and 0xF, (u2 shr 8) and 0xF, (u2 shr 12) and 0xF, g).take(count)
            return regs.joinToString(", ", "{", "}") { reg(it) }
        }
        fun regRange(): String {
            val count = aa
            val first = u(2)
            return when {
                count == 0 -> "{}"
                count == 1 -> "{${reg(first)}}"
                else -> "{${reg(first)} .. ${reg(first + count - 1)}}"
            }
        }
        return when (op.format) {
            "10x" -> name
            "12x" -> "$name ${reg(a)}, ${reg(b)}"
            "11n" -> "$name ${reg(a)}, #${signExtend(b, 4)}"
            "11x" -> "$name ${reg(aa)}"
            "10t" -> "$name ${label(addr + signExtend(aa, 8))}"
            "20t" -> "$name ${label(addr + signExtend(u(1), 16))}"
            "30t" -> "$name ${label(addr + s32(u(1), u(2)))}"
            "22x" -> "$name ${reg(aa)}, ${reg(u(1))}"
            "21t" -> "$name ${reg(aa)}, ${label(addr + signExtend(u(1), 16))}"
            "21s" -> "$name ${reg(aa)}, #${if (name.startsWith("const-wide")) s16(u(1)).toLong().toString() + "L" else s16(u(1)).toString()}"
            "21h" -> {
                val raw = u(1)
                if (name.startsWith("const-wide")) {
                    val value = raw.toShort().toLong() shl 48
                    "$name ${reg(aa)}, #0x${java.lang.Long.toHexString(value)}L"
                } else {
                    val value = raw.toShort().toInt() shl 16
                    "$name ${reg(aa)}, #0x${Integer.toHexString(value)}"
                }
            }
            "21c" -> "$name ${reg(aa)}, ${ref(op.ref, u(1))}"
            "23x" -> "$name ${reg(aa)}, ${reg(u(1) and 0xFF)}, ${reg((u(1) shr 8) and 0xFF)}"
            "22b" -> "$name ${reg(aa)}, ${reg(u(1) and 0xFF)}, #${signExtend((u(1) shr 8) and 0xFF, 8)}"
            "22t" -> "$name ${reg(a)}, ${reg(b)}, ${label(addr + signExtend(u(1), 16))}"
            "22s" -> "$name ${reg(a)}, ${reg(b)}, #${s16(u(1))}"
            "22c" -> "$name ${reg(a)}, ${reg(b)}, ${ref(op.ref, u(1))}"
            "30t" -> "$name ${label(addr + s32(u(1), u(2)))}"
            "32x" -> "$name ${reg(u(1))}, ${reg(u(2))}"
            "31i" -> "$name ${reg(aa)}, #${if (name.startsWith("const-wide")) s32(u(1), u(2)).toLong().toString() + "L" else s32(u(1), u(2)).toString()}"
            "31t" -> {
                val target = addr + s32(u(1), u(2))
                "$name ${reg(aa)}, ${label(target)}"
            }
            "31c" -> "$name ${reg(aa)}, ${ref(op.ref, u(1) or (u(2) shl 16))}"
            "35c" -> "$name ${regList()}, ${ref(op.ref, u(1))}"
            "3rc" -> "$name ${regRange()}, ${ref(op.ref, u(1))}"
            "51l" -> {
                val value = u(1).toLong() or (u(2).toLong() shl 16) or (u(3).toLong() shl 32) or (u(4).toLong() shl 48)
                "$name ${reg(aa)}, #${value}L"
            }
            "45cc" -> "$name ${regList()}, ${ref(RefKind.METHOD, u(1))}, ${ref(RefKind.PROTO, u(3))}"
            "4rcc" -> "$name ${regRange()}, ${ref(RefKind.METHOD, u(1))}, ${ref(RefKind.PROTO, u(3))}"
            else -> name
        }
    }

    private fun s16(v: Int): Int = v.toShort().toInt()
    private fun s32(lo: Int, hi: Int): Int = (lo and 0xFFFF) or (hi shl 16)
    private fun signExtend(value: Int, bits: Int): Int {
        val shift = 32 - bits
        return (value shl shift) shr shift
    }

    internal fun quote(value: String): String = buildString(value.length + 2) {
        append('"')
        for (ch in value) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20 || ch.code > 0x7E) append("\\u%04x".format(ch.code)) else append(ch)
            }
        }
        append('"')
    }
}
