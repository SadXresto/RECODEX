package com.recodex.studio.core.dex

internal enum class RefKind { NONE, STRING, TYPE, FIELD, METHOD, PROTO, CALL_SITE, METHOD_HANDLE }

internal data class Opcode(val name: String, val format: String, val ref: RefKind = RefKind.NONE)

/** Dalvik instruction table (Dalvik bytecode format, Android 15 / DEX 041). */
internal object OpcodeTable {
    private val ops = arrayOfNulls<Opcode>(256)

    private fun put(index: Int, name: String, format: String, ref: RefKind = RefKind.NONE) {
        ops[index] = Opcode(name, format, ref)
    }

    init {
        put(0x00, "nop", "10x")
        put(0x01, "move", "12x"); put(0x02, "move/from16", "22x"); put(0x03, "move/16", "32x")
        put(0x04, "move-wide", "12x"); put(0x05, "move-wide/from16", "22x"); put(0x06, "move-wide/16", "32x")
        put(0x07, "move-object", "12x"); put(0x08, "move-object/from16", "22x"); put(0x09, "move-object/16", "32x")
        put(0x0a, "move-result", "11x"); put(0x0b, "move-result-wide", "11x"); put(0x0c, "move-result-object", "11x")
        put(0x0d, "move-exception", "11x")
        put(0x0e, "return-void", "10x"); put(0x0f, "return", "11x"); put(0x10, "return-wide", "11x"); put(0x11, "return-object", "11x")
        put(0x12, "const/4", "11n"); put(0x13, "const/16", "21s"); put(0x14, "const", "31i"); put(0x15, "const/high16", "21h")
        put(0x16, "const-wide/16", "21s"); put(0x17, "const-wide/32", "31i"); put(0x18, "const-wide", "51l"); put(0x19, "const-wide/high16", "21h")
        put(0x1a, "const-string", "21c", RefKind.STRING); put(0x1b, "const-string/jumbo", "31c", RefKind.STRING)
        put(0x1c, "const-class", "21c", RefKind.TYPE)
        put(0x1d, "monitor-enter", "11x"); put(0x1e, "monitor-exit", "11x")
        put(0x1f, "check-cast", "21c", RefKind.TYPE); put(0x20, "instance-of", "22c", RefKind.TYPE)
        put(0x21, "array-length", "12x"); put(0x22, "new-instance", "21c", RefKind.TYPE); put(0x23, "new-array", "22c", RefKind.TYPE)
        put(0x24, "filled-new-array", "35c", RefKind.TYPE); put(0x25, "filled-new-array/range", "3rc", RefKind.TYPE)
        put(0x26, "fill-array-data", "31t"); put(0x27, "throw", "11x")
        put(0x28, "goto", "10t"); put(0x29, "goto/16", "20t"); put(0x2a, "goto/32", "30t")
        put(0x2b, "packed-switch", "31t"); put(0x2c, "sparse-switch", "31t")
        put(0x2d, "cmpl-float", "23x"); put(0x2e, "cmpg-float", "23x")
        put(0x2f, "cmpl-double", "23x"); put(0x30, "cmpg-double", "23x"); put(0x31, "cmp-long", "23x")
        val ifCmp = listOf("if-eq", "if-ne", "if-lt", "if-ge", "if-gt", "if-le")
        ifCmp.forEachIndexed { i, n -> put(0x32 + i, n, "22t") }
        val ifZero = listOf("if-eqz", "if-nez", "if-ltz", "if-gez", "if-gtz", "if-lez")
        ifZero.forEachIndexed { i, n -> put(0x38 + i, n, "21t") }

        val arrayOps = listOf(
            "aget", "aget-wide", "aget-object", "aget-boolean", "aget-byte", "aget-char", "aget-short",
            "aput", "aput-wide", "aput-object", "aput-boolean", "aput-byte", "aput-char", "aput-short",
        )
        arrayOps.forEachIndexed { i, n -> put(0x44 + i, n, "23x") }

        val instanceOps = listOf(
            "iget", "iget-wide", "iget-object", "iget-boolean", "iget-byte", "iget-char", "iget-short",
            "iput", "iput-wide", "iput-object", "iput-boolean", "iput-byte", "iput-char", "iput-short",
        )
        instanceOps.forEachIndexed { i, n -> put(0x52 + i, n, "22c", RefKind.FIELD) }

        val staticOps = listOf(
            "sget", "sget-wide", "sget-object", "sget-boolean", "sget-byte", "sget-char", "sget-short",
            "sput", "sput-wide", "sput-object", "sput-boolean", "sput-byte", "sput-char", "sput-short",
        )
        staticOps.forEachIndexed { i, n -> put(0x60 + i, n, "21c", RefKind.FIELD) }

        val invoke = listOf("invoke-virtual", "invoke-super", "invoke-direct", "invoke-static", "invoke-interface")
        invoke.forEachIndexed { i, n -> put(0x6e + i, n, "35c", RefKind.METHOD) }
        invoke.forEachIndexed { i, n -> put(0x74 + i, "$n/range", "3rc", RefKind.METHOD) }

        val unary = listOf(
            "neg-int", "not-int", "neg-long", "not-long", "neg-float", "neg-double",
            "int-to-long", "int-to-float", "int-to-double", "long-to-int", "long-to-float", "long-to-double",
            "float-to-int", "float-to-long", "float-to-double", "double-to-int", "double-to-long", "double-to-float",
            "int-to-byte", "int-to-char", "int-to-short",
        )
        unary.forEachIndexed { i, n -> put(0x7b + i, n, "12x") }

        val binaryTypes = listOf("int", "long", "float", "double")
        val binaryKinds = listOf("add", "sub", "mul", "div", "rem", "and", "or", "xor", "shl", "shr", "ushr")
        val threeReg = listOf(
            "add-int", "sub-int", "mul-int", "div-int", "rem-int", "and-int", "or-int", "xor-int", "shl-int", "shr-int", "ushr-int",
            "add-long", "sub-long", "mul-long", "div-long", "rem-long", "and-long", "or-long", "xor-long", "shl-long", "shr-long", "ushr-long",
            "add-float", "sub-float", "mul-float", "div-float", "rem-float",
            "add-double", "sub-double", "mul-double", "div-double", "rem-double",
        )
        threeReg.forEachIndexed { i, n -> put(0x90 + i, n, "23x") }
        val twoAddr = mutableListOf<String>()
        for (t in binaryTypes) {
            val kinds = if (t == "float" || t == "double") binaryKinds.take(5) else binaryKinds
            for (k in kinds) twoAddr += "$k-$t/2addr"
        }
        twoAddr.forEachIndexed { i, n -> put(0xb0 + i, n, "12x") }

        val lit16 = listOf("add-int/lit16", "rsub-int", "mul-int/lit16", "div-int/lit16", "rem-int/lit16", "and-int/lit16", "or-int/lit16", "xor-int/lit16")
        lit16.forEachIndexed { i, n -> put(0xd0 + i, n, "22s") }
        val lit8 = listOf("add-int/lit8", "rsub-int/lit8", "mul-int/lit8", "div-int/lit8", "rem-int/lit8", "and-int/lit8", "or-int/lit8", "xor-int/lit8", "shl-int/lit8", "shr-int/lit8", "ushr-int/lit8")
        lit8.forEachIndexed { i, n -> put(0xd8 + i, n, "22b") }

        put(0xfa, "invoke-polymorphic", "45cc", RefKind.METHOD)
        put(0xfb, "invoke-polymorphic/range", "4rcc", RefKind.METHOD)
        put(0xfc, "invoke-custom", "35c", RefKind.CALL_SITE)
        put(0xfd, "invoke-custom/range", "3rc", RefKind.CALL_SITE)
        put(0xfe, "const-method-handle", "21c", RefKind.METHOD_HANDLE)
        put(0xff, "const-method-type", "21c", RefKind.PROTO)
    }

    operator fun get(index: Int): Opcode? = ops.getOrNull(index and 0xFF)

    fun width(format: String): Int = when (format) {
        "10x", "12x", "11n", "11x", "10t" -> 1
        "20t", "22x", "21t", "21s", "21h", "21c", "23x", "22b", "22t", "22s", "22c" -> 2
        "30t", "32x", "31i", "31t", "31c", "35c", "3rc" -> 3
        "45cc", "4rcc" -> 4
        "51l" -> 5
        else -> 1
    }
}
