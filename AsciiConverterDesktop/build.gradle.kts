import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.2.0"
    id("org.jetbrains.compose") version "1.8.2"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.0"
}

group = "com.dragonxash"
version = "1.0.0"

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.json:json:20250517")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    // WebP 编解码（内含各平台 native libwebp），用于 WebP 导出 + 动画 WebP 伪装。
    implementation("org.sejda.imageio:webp-imageio:0.1.6")
}

tasks.register<JavaExec>("selftest") {
    group = "verification"
    description = "Run headless core-algorithm self test"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.dragonxash.asciiconverter.desktop.SelfTest")
}

compose.desktop {
    application {
        mainClass = "com.dragonxash.asciiconverter.desktop.MainKt"
        nativeDistributions {
            targetFormats(org.jetbrains.compose.desktop.application.dsl.TargetFormat.Exe)
            packageName = "AsciiConverter"
            packageVersion = "1.0.0"
        }
    }
}
