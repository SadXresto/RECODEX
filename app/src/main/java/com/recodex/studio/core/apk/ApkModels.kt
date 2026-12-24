package com.recodex.studio.core.apk

import kotlinx.serialization.Serializable

@Serializable
data class CertInfo(
    val subject: String,
    val issuer: String,
    val sha256: String,
    val serial: String,
    val notBefore: String,
    val notAfter: String,
)

@Serializable
data class SignatureInfo(
    val schemes: List<String> = emptyList(),
    val v1Certificates: List<CertInfo> = emptyList(),
    val v2Certificates: List<CertInfo> = emptyList(),
    val v3Certificates: List<CertInfo> = emptyList(),
    val verified: Boolean = false,
    val notes: List<String> = emptyList(),
)

@Serializable
data class ComponentInfo(
    val name: String,
    val exported: Boolean? = null,
    val mainLauncher: Boolean = false,
)

@Serializable
data class ManifestInfo(
    val packageName: String = "",
    val versionCode: Long? = null,
    val versionName: String? = null,
    val minSdk: Int? = null,
    val targetSdk: Int? = null,
    val compileSdk: Int? = null,
    val applicationLabel: String? = null,
    val applicationClass: String? = null,
    val debuggable: Boolean = false,
    val allowBackup: Boolean? = null,
    val usesCleartextTraffic: Boolean? = null,
    val mainActivity: String? = null,
    val activities: List<ComponentInfo> = emptyList(),
    val services: List<ComponentInfo> = emptyList(),
    val receivers: List<ComponentInfo> = emptyList(),
    val providers: List<ComponentInfo> = emptyList(),
    val usesFeatures: List<String> = emptyList(),
    val usesLibraries: List<String> = emptyList(),
    val nativeLibraries: List<String> = emptyList(),
    val exportedComponents: List<String> = emptyList(),
    val permissionCount: Int = 0,
)

@Serializable
data class PermissionInfo(
    val name: String,
    val dangerous: Boolean = false,
    val group: String = "",
    val maxSdkVersion: Int? = null,
)

@Serializable
data class ResourceEntry(
    val id: Int,
    val type: String,
    val name: String,
    val value: String,
    val isReference: Boolean = false,
    val refId: Int = 0,
    val isComplex: Boolean = false,
)

@Serializable
data class AssetEntry(
    val path: String,
    val sizeBytes: Long,
)

@Serializable
data class DexInfo(
    val name: String,
    val sizeBytes: Long,
    val version: String,
    val classCount: Int,
    val methodCount: Int,
    val fieldCount: Int,
    val stringCount: Int,
)

@Serializable
data class ClassRef(
    val dexName: String,
    val descriptor: String,
    val className: String,
    val accessFlags: Int = 0,
)

@Serializable
data class ApkReport(
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val md5: String,
    val manifest: ManifestInfo,
    val manifestXml: String,
    val permissions: List<PermissionInfo> = emptyList(),
    val resources: List<ResourceEntry> = emptyList(),
    val assets: List<AssetEntry> = emptyList(),
    val signatures: SignatureInfo = SignatureInfo(),
    val dexFiles: List<DexInfo> = emptyList(),
    val classes: List<ClassRef> = emptyList(),
    val nativeLibraries: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val lowRamTruncated: Boolean = false,
    val analysedAt: Long = System.currentTimeMillis(),
) {
    val resourceCount: Int get() = resources.size
    val assetCount: Int get() = assets.size
    val classCount: Int get() = classes.size
}

/** Options that keep peak memory low on small devices. */
data class AnalyzeOptions(
    val lowRamMode: Boolean = false,
    val maxApkBytes: Long = 512L * 1024 * 1024,
    val maxDexBytes: Int = 64 * 1024 * 1024,
    val maxManifestBytes: Int = 8 * 1024 * 1024,
    val maxResourcesBytes: Int = 32 * 1024 * 1024,
    val onProgress: ((Float, String) -> Unit)? = null,
    val shouldCancel: () -> Boolean = { false },
)
