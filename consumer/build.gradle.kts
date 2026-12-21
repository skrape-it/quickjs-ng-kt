@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)

import java.security.MessageDigest
import java.util.HexFormat
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType.DEBUG
import org.jetbrains.kotlin.gradle.targets.wasm.wasmtime.WasmtimeExec

plugins {
    kotlin("multiplatform") version "2.5.0"
    id("com.android.kotlin.multiplatform.library") version "9.5.3"
}

val localCandidate = providers.gradleProperty("localCandidate").orNull == "true"
val localRelease = providers.gradleProperty("localRelease").orNull == "true"
val centralSnapshot = providers.gradleProperty("centralSnapshot").orNull == "true"
val centralRelease = providers.gradleProperty("centralRelease").orNull == "true"
require(listOf(localCandidate, localRelease, centralSnapshot, centralRelease).count { it } <= 1) {
    "Choose a single publication mode. Release rehearsals must stay local."
}
val suffix = when {
    localRelease || centralRelease -> ""
    localCandidate -> "-rc.1"
    else -> "-SNAPSHOT"
}
val pin = Properties().apply { file("../upstream.properties").inputStream().use(::load) }
val coordinate = "it.skrape:quickjs-ng-kt:${pin.getProperty("version")}-${pin.getProperty("revision")}$suffix"

repositories {
    exclusiveContent {
        forRepository {
            maven {
                url = when {
                    centralRelease -> uri("https://repo.maven.apache.org/maven2/")
                    centralSnapshot -> uri("https://central.sonatype.com/repository/maven-snapshots/")
                    localRelease -> file("../build/stable").toURI()
                    localCandidate -> file("../build/candidate").toURI()
                    else -> file("../build/maven").toURI()
                }
                mavenContent {
                    if (centralRelease || localRelease || localCandidate) releasesOnly() else snapshotsOnly()
                }
            }
        }
        filter { includeGroup("it.skrape") }
    }
    mavenCentral()
    google()
}

val reactor = layout.buildDirectory.file("sdk/wasmWasi/quickjs.wasm")
val linkConsumers = tasks.register("linkConsumers")

kotlin {
    android {
        namespace = "it.skrape.quickjs.consumer"
        compileSdk = 37
        minSdk = 26
        withDeviceTestBuilder { sourceSetTreeName = "test" }.configure {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
        compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
    }
    js {
        useEsModules()
        nodejs()
        binaries.executable()
    }
    wasmJs {
        nodejs()
        binaries.executable()
    }
    wasmWasi {
        wasmtime {
            wasmtimeRunArgs.add("--preload")
            wasmtimeRunArgs.add(reactor.map { "quickjs=${it.asFile.absolutePath}" })
        }
        binaries.executable()
    }
    jvmToolchain(17)
    val desktop = jvm { compilerOptions.jvmTarget.set(JvmTarget.JVM_17) }
    val main = desktop.compilations.getByName("main")
    tasks.register<JavaExec>("runJvmConsumer") {
        classpath(main.output.allOutputs, main.runtimeDependencyFiles)
        mainClass.set("MainKt")
        jvmArgs("--enable-native-access=ALL-UNNAMED", "-Xcheck:jni")
    }
    for (platform in listOf(
        macosArm64(), linuxX64(), linuxArm64(), mingwX64(),
        iosArm64(), iosSimulatorArm64(), iosX64(),
        tvosArm64(), tvosSimulatorArm64(),
        watchosArm64(), watchosDeviceArm64(), watchosSimulatorArm64(),
    )) {
        platform.binaries.executable(listOf(DEBUG)) {
            val link = linkTaskProvider
            linkConsumers.configure { dependsOn(link) }
        }
    }
    sourceSets {
        commonMain.dependencies { implementation(coordinate) }
        named("androidDeviceTest") {
            dependencies {
                implementation("androidx.test.ext:junit:1.3.0")
                implementation("androidx.test:runner:1.7.0")
            }
        }
    }
}

val reviewedSdks = file("../sdk.sha256").readLines().associate { line ->
    line.substringAfterLast('-').removeSuffix(".zip") to line.substringBefore(' ')
}
for ((target, expectedDigest) in reviewedSdks) {
    val sdk = configurations.create("sdk" + target.replaceFirstChar(Char::uppercase))
    dependencies.add(sdk.name, "$coordinate:$target@zip")
    tasks.register<Sync>(sdk.name) {
        from(provider {
            val archive = sdk.singleFile
            val digest = MessageDigest.getInstance("SHA-256").digest(archive.readBytes())
            check(HexFormat.of().formatHex(digest) == expectedDigest) {
                "Unreviewed SDK ${archive.name}"
            }
            zipTree(archive)
        })
        into(layout.buildDirectory.dir("sdk/$target"))
        filesMatching("qjsc") { permissions { unix("755") } }
    }
}

tasks.withType<WasmtimeExec>().configureEach {
    dependsOn("sdkWasmWasi")
    inputs.file(reactor)
}

tasks.register("verifyConsumer") {
    group = "verification"
    dependsOn("runJvmConsumer", "jsNodeProductionRun", "wasmJsNodeProductionRun", "wasmWasiWasmtimeProductionRun",
        "assembleAndroidDeviceTest", "runDebugExecutableMacosArm64", linkConsumers, "sdkMacosArm64", "sdkLinuxX64", "sdkLinuxArm64")
    val output = layout.buildDirectory.get().asFile
    doLast {
        val script = output.resolve("answer.js").apply { writeText("globalThis.answer = 42") }
        val header = output.resolve("answer.h")
        check(ProcessBuilder(output.resolve("sdk/macosArm64/qjsc").path, "-C", "-s", "-N", "answer_js",
            "-o", header.path, script.path).inheritIO().start().waitFor() == 0)
        check("answer_js_size" in header.readText())
    }
}
