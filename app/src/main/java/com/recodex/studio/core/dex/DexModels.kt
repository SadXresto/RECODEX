package com.recodex.studio.core.dex

class DexFormatException(message: String) : Exception(message)

data class DexProto(
    val shorty: String,
    val returnType: String,
    val parameters: List<String>,
)

data class DexFieldRef(
    val classDescriptor: String,
    val type: String,
    val name: String,
) {
    val descriptor: String get() = "$classDescriptor->$name:$type"
}

data class DexMethodRef(
    val classDescriptor: String,
    val name: String,
    val parameters: List<String>,
    val returnType: String,
) {
    val descriptor: String get() = "$classDescriptor->$name(${parameters.joinToString("")})$returnType"
}

data class DexField(
    val accessFlags: Int,
    val type: String,
    val name: String,
) {
    val descriptor: String get() = "$name:$type"
}

class DexCode(
    val registersSize: Int,
    val insSize: Int,
    val outsSize: Int,
    val insns: ShortArray,
    val tries: List<DexTry>,
)

data class DexTry(
    val startAddr: Int,
    val insnCount: Int,
    val handlers: List<DexCatchHandler>,
)

data class DexCatchHandler(
    val typeDescriptor: String?,
    val addr: Int,
)

data class DexMethod(
    val accessFlags: Int,
    val name: String,
    val parameters: List<String>,
    val returnType: String,
    val codeOffset: Int,
    val code: DexCode?,
) {
    val descriptor: String get() = "$name(${parameters.joinToString("")})$returnType"
    val isConstructor: Boolean get() = name == "<init>" || name == "<clinit>"
}

data class DexClass(
    val descriptor: String,
    val accessFlags: Int,
    val superclass: String?,
    val interfaces: List<String>,
    val sourceFile: String?,
    val fields: List<DexField>,
    val methods: List<DexMethod>,
    val dexName: String,
) {
    val javaName: String get() = descriptorToJavaName(descriptor)
    val simpleName: String get() = javaName.substringAfterLast('.')
}

class DexFileData(
    val name: String,
    val version: String,
    val bytes: ByteArray,
    val strings: List<String>,
    val types: List<String>,
    val protos: List<DexProto>,
    val fieldRefs: List<DexFieldRef>,
    val methodRefs: List<DexMethodRef>,
    val classes: List<DexClass>,
) {
    private val classByDescriptor: Map<String, DexClass> = classes.associateBy { it.descriptor }

    fun type(index: Int): String = types.getOrNull(index) ?: "Lunknown;"
    fun string(index: Int): String = strings.getOrNull(index) ?: "string@$index"
    fun fieldRef(index: Int): DexFieldRef? = fieldRefs.getOrNull(index)
    fun methodRef(index: Int): DexMethodRef? = methodRefs.getOrNull(index)
    fun protoRef(index: Int): DexProto? = protos.getOrNull(index)
    fun findClass(descriptor: String): DexClass? = classByDescriptor[descriptor]
    val stringCount: Int get() = strings.size
    val methodCount: Int get() = methodRefs.size
    val fieldCount: Int get() = fieldRefs.size
}

fun descriptorToJavaName(descriptor: String): String {
    if (descriptor.startsWith("L") && descriptor.endsWith(";")) {
        return descriptor.substring(1, descriptor.length - 1).replace('/', '.')
    }
    return when (descriptor) {
        "V" -> "void"; "Z" -> "boolean"; "B" -> "byte"; "S" -> "short"; "C" -> "char"
        "I" -> "int"; "J" -> "long"; "F" -> "float"; "D" -> "double"
        else -> {
            var dims = 0
            var i = 0
            while (i < descriptor.length && descriptor[i] == '[') { dims++; i++ }
            val base = if (i < descriptor.length) descriptorToJavaName(descriptor.substring(i)) else "Object"
            base + "[]".repeat(dims)
        }
    }
}

fun javaNameToDescriptor(name: String): String {
    val dims = name.count { it == '[' }
    val base = name.substringBefore('[')
    val primitive = when (base) {
        "void" -> "V"; "boolean" -> "Z"; "byte" -> "B"; "short" -> "S"; "char" -> "C"
        "int" -> "I"; "long" -> "J"; "float" -> "F"; "double" -> "D"
        else -> "L${base.replace('.', '/')};"
    }
    return "[".repeat(dims) + primitive
}

fun accessFlagKeywords(flags: Int, kind: FlagKind): String {
    val pairs: List<Pair<Int, String>> = when (kind) {
        FlagKind.CLASS -> listOf(
            0x1 to "public", 0x2 to "private", 0x4 to "protected", 0x8 to "static",
            0x10 to "final", 0x200 to "interface", 0x400 to "abstract", 0x1000 to "synthetic",
            0x2000 to "annotation", 0x4000 to "enum",
        )
        FlagKind.FIELD -> listOf(
            0x1 to "public", 0x2 to "private", 0x4 to "protected", 0x8 to "static",
            0x10 to "final", 0x40 to "volatile", 0x80 to "transient", 0x1000 to "synthetic", 0x4000 to "enum",
        )
        FlagKind.METHOD -> listOf(
            0x1 to "public", 0x2 to "private", 0x4 to "protected", 0x8 to "static",
            0x10 to "final", 0x20 to "synchronized", 0x40 to "bridge", 0x80 to "varargs",
            0x100 to "native", 0x400 to "abstract", 0x800 to "strictfp", 0x1000 to "synthetic",
            0x10000 to "constructor", 0x20000 to "declared-synchronized",
        )
    }
    return pairs.filter { flags and it.first != 0 }.joinToString(" ") { it.second }
}

enum class FlagKind { CLASS, FIELD, METHOD }
