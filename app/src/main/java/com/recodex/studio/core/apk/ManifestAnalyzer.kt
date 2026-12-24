package com.recodex.studio.core.apk

/** Extracts structured facts from a parsed binary AndroidManifest.xml. */
object ManifestAnalyzer {

    fun analyze(
        root: AxmlNode,
        resolveRef: (Int) -> String? = { null },
    ): ManifestInfo {
        val pkg = root.attr("package")?.value.orEmpty()
        val usesSdk = root.child("uses-sdk")
        val application = root.child("application")
        val permissions = root.children("uses-permission") + root.children("uses-permission-sdk-23")

        fun resolveComponentName(raw: String?): String {
            val name = raw?.trim().orEmpty()
            return when {
                name.isEmpty() -> ""
                name.startsWith(".") -> pkg + name
                !name.contains('.') -> "$pkg.$name"
                else -> name
            }
        }

        fun parseComponents(tag: String): List<ComponentInfo> {
            val list = ArrayList<ComponentInfo>()
            for (node in application?.children(tag).orEmpty()) {
                val name = resolveComponentName(node.attr("name")?.value)
                val exportedAttr = node.attr("exported")?.value?.toBooleanStrictOrNull()
                val filters = node.children("intent-filter")
                val isMain = filters.any { filter ->
                    filter.children("action").any { it.attr("name")?.value == "android.intent.action.MAIN" } &&
                        filter.children("category").any { it.attr("name")?.value == "android.intent.category.LAUNCHER" }
                }
                list += ComponentInfo(name = name, exported = exportedAttr, mainLauncher = isMain)
            }
            return list
        }

        val activities = parseComponents("activity") + parseComponents("activity-alias")
        val services = parseComponents("service")
        val receivers = parseComponents("receiver")
        val providers = parseComponents("provider")
        val mainActivity = activities.firstOrNull { it.mainLauncher }?.name

        val exported = ArrayList<String>()
        fun collectExported(tag: String, components: List<ComponentInfo>) {
            for ((index, node) in application?.children(tag).orEmpty().withIndex()) {
                val comp = components.getOrNull(index) ?: continue
                val hasFilter = node.children("intent-filter").isNotEmpty()
                if (comp.exported == true || (comp.exported == null && hasFilter && tag != "provider")) {
                    exported += comp.name
                }
            }
        }
        val activityCount = application?.children("activity").orEmpty().size
        collectExported("activity", activities.take(activityCount))
        collectExported("activity-alias", activities.drop(activityCount))
        collectExported("service", services)
        collectExported("receiver", receivers)
        collectExported("provider", providers)

        val labelAttr = application?.attr("label")
        val rawLabel = labelAttr?.let { attr ->
            when {
                attr.valueType == ResValue.TYPE_REFERENCE || attr.valueType == ResValue.TYPE_DYNAMIC_REFERENCE ->
                    resolveRef(attr.valueData) ?: attr.value
                else -> attr.value
            }
        }
        val appClass = application?.attr("name")?.value?.let { resolveComponentName(it) }

        return ManifestInfo(
            packageName = pkg,
            versionCode = root.attr("versionCode")?.value?.toLongOrNull()
                ?: root.attr("versionCodeMajor")?.value?.toLongOrNull(),
            versionName = root.attr("versionName")?.value,
            minSdk = usesSdk?.attr("minSdkVersion")?.value?.toIntOrNull(),
            targetSdk = usesSdk?.attr("targetSdkVersion")?.value?.toIntOrNull(),
            compileSdk = root.attr("compileSdkVersion")?.value?.toIntOrNull(),
            applicationLabel = rawLabel?.takeIf { it.isNotBlank() && !it.startsWith("@0x") },
            applicationClass = appClass,
            debuggable = application?.attr("debuggable")?.value == "true",
            allowBackup = application?.attr("allowBackup")?.value?.toBooleanStrictOrNull(),
            usesCleartextTraffic = application?.attr("usesCleartextTraffic")?.value?.toBooleanStrictOrNull(),
            mainActivity = mainActivity,
            activities = activities,
            services = services,
            receivers = receivers,
            providers = providers,
            usesFeatures = root.children("uses-feature").mapNotNull { it.attr("name")?.value }.distinct(),
            usesLibraries = (application?.children("uses-library").orEmpty()).mapNotNull { it.attr("name")?.value }.distinct(),
            exportedComponents = exported.distinct(),
            permissionCount = permissions.mapNotNull { it.attr("name")?.value }.distinct().size,
        )
    }

    fun permissions(root: AxmlNode): List<PermissionInfo> {
        val nodes = root.children("uses-permission") + root.children("uses-permission-sdk-23")
        return nodes.mapNotNull { it.attr("name")?.value }
            .filter { it.isNotBlank() }
            .distinct()
            .map { name ->
                val short = name.removePrefix("android.permission.")
                PermissionInfo(
                    name = name,
                    dangerous = DangerousPermissions.groups.containsKey(short),
                    group = DangerousPermissions.groups[short] ?: "Normal / signature",
                )
            }
            .sortedWith(compareByDescending<PermissionInfo> { it.dangerous }.thenBy { it.name })
    }

    /** Friendly list of well-known dangerous runtime permissions, grouped like the platform docs. */
    object DangerousPermissions {
        val groups: Map<String, String> = buildMap {
            fun add(group: String, vararg names: String) { names.forEach { put(it, group) } }
            add("Calendar", "READ_CALENDAR", "WRITE_CALENDAR")
            add("Call log", "READ_CALL_LOG", "WRITE_CALL_LOG", "PROCESS_OUTGOING_CALLS")
            add("Camera", "CAMERA")
            add("Contacts", "READ_CONTACTS", "WRITE_CONTACTS", "GET_ACCOUNTS")
            add("Location", "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION")
            add("Microphone", "RECORD_AUDIO")
            add("Phone", "READ_PHONE_STATE", "READ_PHONE_NUMBERS", "CALL_PHONE", "ANSWER_PHONE_CALLS", "ACCEPT_HANDOVER", "USE_SIP")
            add("Physical activity", "ACTIVITY_RECOGNITION")
            add("Sensors", "BODY_SENSORS", "BODY_SENSORS_BACKGROUND")
            add("SMS", "SEND_SMS", "RECEIVE_SMS", "READ_SMS", "RECEIVE_WAP_PUSH", "RECEIVE_MMS")
            add("Storage", "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO")
            add("Notifications", "POST_NOTIFICATIONS")
            add("Nearby devices", "BLUETOOTH_SCAN", "BLUETOOTH_CONNECT", "BLUETOOTH_ADVERTISE", "NEARBY_WIFI_DEVICES", "UWB_RANGING")
        }
    }
}

object AxmlPrinter {
    fun toXml(root: AxmlNode): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        printNode(root, sb, 0, isRoot = true)
        return sb.toString()
    }

    private fun printNode(node: AxmlNode, sb: StringBuilder, depth: Int, isRoot: Boolean = false) {
        if (node.name == "#text") {
            sb.append(escape(node.text.orEmpty()))
            return
        }
        val indent = "  ".repeat(depth)
        sb.append(indent).append('<').append(node.name)
        if (isRoot) sb.append("\n").append(indent).append("    xmlns:android=\"http://schemas.android.com/apk/res/android\"")
        for (attr in node.attributes) {
            sb.append("\n").append(indent).append("    ").append(attr.name).append("=\"").append(escape(attr.value)).append('"')
        }
        val elementChildren = node.children.filter { it.name != "#text" }
        val textChildren = node.children.filter { it.name == "#text" }
        if (elementChildren.isEmpty() && textChildren.isEmpty()) {
            sb.append(" />\n")
            return
        }
        sb.append(">\n")
        if (elementChildren.isEmpty()) {
            sb.append(indent).append("  ").append(escape(textChildren.joinToString("") { it.text.orEmpty() })).append('\n')
        } else {
            elementChildren.forEach { printNode(it, sb, depth + 1) }
        }
        sb.append(indent).append("</").append(node.name).append(">\n")
    }

    private fun escape(text: String): String = buildString(text.length + 8) {
        for (ch in text) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }
}
