plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

group = "com.recodex.studio"
version = "1.0.0"

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    // Core parsers and decompilers (shared with the Android app)
    implementation("io.github.skylot:jadx-core:1.4.7") {
        exclude(group = "org.slf4j", module = "slf4j-api")
    }
    implementation("io.github.skylot:jadx-dex-input:1.4.7") {
        exclude(group = "org.slf4j", module = "slf4j-api")
    }
    implementation("com.google.guava:guava:33.3.1-jre")
    implementation("org.slf4j:slf4j-nop:2.0.6")
    implementation("com.google.protobuf:protobuf-java:3.21.12")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
}

kotlin {
    sourceSets {
        main {
            // Share the pure-Kotlin core parsers with the Android app. Android-only
            // packages (UI, Room data layer, WorkManager worker) are excluded.
            kotlin.srcDir("../app/src/main/java")
            kotlin.exclude(
                "com/recodex/studio/MainActivity.kt",
                "com/recodex/studio/RecodexApplication.kt",
                "com/recodex/studio/data/**",
                "com/recodex/studio/ui/**",
                "com/recodex/studio/worker/**",
            )
        }
    }
}

compose.desktop {
    application {
        mainClass = "com.recodex.studio.desktop.DesktopAppKt"
        nativeDistributions {
            packageName = "RECODEX"
            packageVersion = "1.0.0"
            description = "RECODEX — Android APK Reverse Engineering Studio"
            vendor = "RECODEX"
            modules("java.sql", "java.naming", "java.logging", "java.xml", "java.management", "jdk.unsupported")
        }
    }
}
