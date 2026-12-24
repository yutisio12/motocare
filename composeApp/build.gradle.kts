import java.io.File
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.sqldelight)
}

kotlin {
    android {
        namespace = "com.motocare.app"
        compileSdk {
            version = release(37) {
                minorApiLevel = 1
            }
        }
        minSdk = 24
        androidResources {
            enable = true
        }
        withHostTest {
            isIncludeAndroidResources = true
        }
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    // iosX64 is intentionally omitted: coil-network-ktor3 does not publish an
    // iosX64 variant. Physical devices (iosArm64) and Apple-silicon simulators
    // (iosSimulatorArm64) are the supported iOS targets.
    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
        }
    }

    sourceSets {
        commonMain {
            kotlin.srcDir(layout.buildDirectory.dir("generated/appconfig/kotlin"))
        }

        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.compose.material3)
            implementation(libs.compose.components.resources)
            implementation(libs.compose.material.icons.extended)

            implementation(libs.androidx.lifecycle.viewmodel.compose)
            implementation(libs.androidx.lifecycle.runtime.compose)
            implementation(libs.androidx.navigation.compose)

            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.datetime)

            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)
            implementation(libs.ktor.client.logging)

            implementation(libs.supabase.postgrest)
            implementation(libs.supabase.auth)
            implementation(libs.supabase.storage)

            implementation(libs.koin.core)
            implementation(libs.koin.compose)
            implementation(libs.koin.compose.viewmodel)

            implementation(libs.sqldelight.runtime)
            implementation(libs.sqldelight.coroutines)

            implementation(libs.xmlutil.core)
            implementation(libs.xmlutil.serialization)

            implementation(libs.coil.compose)
            implementation(libs.coil.network.ktor3)

            implementation(libs.multiplatform.settings)
            implementation(libs.multiplatform.settings.no.arg)
        }

        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.core.ktx)
            implementation(libs.androidx.exifinterface)
            implementation(libs.kotlinx.coroutines.android)
            implementation(libs.ktor.client.okhttp)
            implementation(libs.sqldelight.android.driver)
            implementation(libs.koin.android)
            implementation(libs.play.services.location)
            implementation(libs.play.services.auth)
        }

        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
            implementation(libs.sqldelight.native.driver)
        }

        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.turbine)
        }

        getByName("androidHostTest").dependencies {
            implementation(kotlin("test-junit"))
            implementation(libs.junit)
            implementation(libs.sqldelight.sqlite.driver)
            implementation(libs.ktor.client.mock)
        }
    }
}

compose.resources {
    packageOfResClass = "com.motocare.app.generated.resources"
}

sqldelight {
    databases {
        create("MotoCareDatabase") {
            packageName.set("com.motocare.app.data.local.db")
        }
    }
}

// ============================================================================
// Runtime configuration (never committed)
// ============================================================================
// Values are read from untracked local.properties or environment variables at
// build time and generated into a Kotlin object. No secret is ever embedded in
// tracked files; the client only ever needs the Supabase anon key (never the
// service_role key).

val generatedAppConfigDir = layout.buildDirectory.dir("generated/appconfig/kotlin")

val generateAppConfig = tasks.register("generateAppConfig") {
    val outputDir = generatedAppConfigDir
    val rootDir = rootProject.projectDir
    outputs.dir(outputDir)
    outputs.upToDateWhen { false }
    doLast {
        val props = Properties()
        val localFile = File(rootDir, "local.properties")
        if (localFile.exists()) {
            localFile.inputStream().use { stream -> props.load(stream) }
        }
        fun value(envName: String, propName: String): String =
            (System.getenv(envName) ?: props.getProperty(propName) ?: "").trim()

        fun escape(raw: String): String = raw
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("$", "\\$")
            .replace("\r", "")

        val supabaseUrl = value("SUPABASE_URL", "motocare.supabase.url")
        val supabaseAnonKey = value("SUPABASE_ANON_KEY", "motocare.supabase.anonKey")
        val driveFolder = value("DRIVE_BACKUP_FOLDER", "motocare.drive.folder").ifBlank { "MotoCare Backups" }
        val driveScope = value("DRIVE_SCOPE", "motocare.drive.scope").ifBlank {
            "https://www.googleapis.com/auth/drive.file"
        }

        val target = outputDir.get().asFile.resolve("com/motocare/app/core/config/AppConfig.kt")
        target.parentFile.mkdirs()
        target.writeText(
            """
            |// GENERATED FILE — do not edit. Values come from local.properties or environment.
            |package com.motocare.app.core.config
            |
            |object AppConfig {
            |    const val supabaseUrl: String = "${escape(supabaseUrl)}"
            |    const val supabaseAnonKey: String = "${escape(supabaseAnonKey)}"
            |    const val driveBackupFolder: String = "${escape(driveFolder)}"
            |    const val driveScope: String = "${escape(driveScope)}"
            |
            |    val isSupabaseConfigured: Boolean
            |        get() = supabaseUrl.isNotBlank() && supabaseAnonKey.isNotBlank()
            |}
            |""".trimMargin(),
        )
    }
}

tasks.configureEach {
    if (name.startsWith("compile")) {
        dependsOn(generateAppConfig)
    }
}
