import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation("com.squareup.okio:okio:3.10.2")
    implementation("com.microsoft.onnxruntime:onnxruntime:1.20.0")
    implementation(fileTree("libs") { include("*.jar") })
}

compose.desktop {
    application {
        mainClass = "com.factory.ledger.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "FactoryLedger"
            packageVersion = "3.0.0"
            description = "Factory Ledger for Windows"
            vendor = "FactoryLedger"
            modules("java.sql", "java.naming")
            windows {
                menuGroup = "Factory Ledger"
                shortcut = true
                upgradeUuid = "6f2d1a7c-8a3e-4a51-9c2b-2f7d1b0e9a41"
            }
        }
    }
}
