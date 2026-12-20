import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType.DEBUG

plugins {
    kotlin("multiplatform") version "2.5.0"
    id("com.android.kotlin.multiplatform.library") version "9.5.3"
}

val localCandidate = providers.gradleProperty("localCandidate").orNull == "true"
val centralSnapshot = providers.gradleProperty("centralSnapshot").orNull == "true"
require(!localCandidate || !centralSnapshot) { "A release rehearsal must stay local" }
val suffix = if (localCandidate) "rc.1" else "SNAPSHOT"
val pin = Properties().apply { file("../upstream.properties").inputStream().use(::load) }
val coordinate = "it.skrape:quickjs-ng-kt:${pin.getProperty("version")}-${pin.getProperty("revision")}-$suffix"

repositories {
    exclusiveContent {
        forRepository {
            maven {
                url = if (centralSnapshot) {
                    uri("https://central.sonatype.com/repository/maven-snapshots/")
                } else {
                    file(if (localCandidate) "../build/candidate" else "../build/maven").toURI()
                }
                mavenContent { if (localCandidate) releasesOnly() else snapshotsOnly() }
            }
        }
        filter { includeGroup("it.skrape") }
    }
    mavenCentral()
    google()
}

val linkConsumers by tasks.registering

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

for (target in listOf("macosArm64", "linuxX64", "linuxArm64")) {
    val sdk = configurations.create("sdk" + target.replaceFirstChar(Char::uppercase))
    dependencies.add(sdk.name, "$coordinate:$target@zip")
    tasks.register<Sync>(sdk.name) {
        from(provider { zipTree(sdk.singleFile) })
        into(layout.buildDirectory.dir("sdk/$target"))
        filesMatching("qjsc") { permissions { unix("755") } }
    }
}
