import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("multiplatform") version "2.5.0"
    id("com.android.kotlin.multiplatform.library") version "9.5.3"
    `maven-publish`
}

repositories {
    mavenCentral()
    google()
}

val localCandidate = providers.gradleProperty("localCandidate").orNull == "true"
val centralSnapshot = providers.gradleProperty("centralSnapshot").orNull == "true"
require(!localCandidate || !centralSnapshot) { "A release rehearsal must stay local" }
val suffix = if (localCandidate) "rc.1" else "SNAPSHOT"
val pin = Properties().apply { file("upstream.properties").inputStream().use(::load) }
val upstream = pin.getProperty("version")
group = "it.skrape"
version = "$upstream-${pin.getProperty("revision")}-$suffix"

val sdk = layout.buildDirectory.dir("sdk")
// Keep __FILE__ in the C binaries independent of the publishing machine.
val engineSource = "build/source/${pin.getProperty("sha256")}"
val notices = layout.buildDirectory.file("NOTICES.txt")
val prepareSource = tasks.register<Exec>("prepareSource") {
    inputs.files("upstream.properties", "QUICKJS-LICENSE", "LICENSE", "native/source.sh", "native/notices.py")
    outputs.dir(engineSource)
    outputs.file(notices)
    commandLine("bash", "native/source.sh", upstream, pin.getProperty("sha256"))
}

val prepareNative = tasks.register<Exec>("prepareNative") {
    dependsOn(prepareSource)
    inputs.dir(engineSource)
    inputs.files("native/build.sh", "native/quickjs_kt.c", "native/quickjs_kt.h", notices, "QUICKJS-LICENSE")
    outputs.dir(sdk)
    commandLine("bash", "native/build.sh", engineSource)
}

val buildJni = tasks.register<Exec>("buildJni") {
    dependsOn(prepareNative)
    inputs.dir(sdk)
    inputs.files("native/jni.c", "native/jni.sh", "native/quickjs_kt.h", notices)
    outputs.dir(layout.buildDirectory.dir("jni"))
    commandLine("bash", "native/jni.sh", System.getProperty("java.home"))
}

abstract class AndroidJni : Exec() {
    @get:OutputDirectory abstract val destination: DirectoryProperty
}

val androidJni = tasks.register<AndroidJni>("buildAndroidJni") {
    dependsOn(prepareSource)
    val ndk = providers.environmentVariable("ANDROID_NDK_HOME").orElse(
        providers.environmentVariable("ANDROID_HOME").map { "$it/ndk/30.0.16248370" },
    )
    inputs.property("ndk", ndk)
    inputs.dir(engineSource)
    inputs.files("native/android.sh", "native/quickjs_kt.c", "native/quickjs_kt.h", "native/jni.c")
    destination.set(layout.buildDirectory.dir("androidJni"))
    commandLine("bash", "native/android.sh", ndk.getOrElse(""), engineSource, destination.get())
}

val androidNotices = tasks.register<Sync>("androidNotices") {
    dependsOn(prepareSource)
    from(notices) { into("META-INF/quickjs-ng-kt") }
    into(layout.buildDirectory.dir("androidNotices"))
}

androidComponents.onVariants { variant ->
    checkNotNull(variant.sources.jniLibs).addGeneratedSourceDirectory(androidJni, AndroidJni::destination)
}

kotlin {
    explicitApi()
    android {
        namespace = "it.skrape.quickjs"
        compileSdk = 37
        minSdk = 26
        optimization.consumerKeepRules.file("native/consumer-rules.pro")
        compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
    }
    jvmToolchain(17)
    jvm { compilerOptions.jvmTarget.set(JvmTarget.JVM_17) }
    for (platform in listOf(
        macosArm64(), linuxX64(), linuxArm64(), mingwX64(),
        iosArm64(), iosSimulatorArm64(), iosX64(),
        tvosArm64(), tvosSimulatorArm64(),
        watchosArm64(), watchosDeviceArm64(), watchosSimulatorArm64(),
    )) {
        val folder = sdk.get().dir(platform.name).asFile
        val main = platform.compilations.getByName("main")
        main.compileTaskProvider.configure {
            compilerOptions.freeCompilerArgs.add("-Xklib-relative-path-base=$projectDir")
        }
        main.defaultSourceSet.kotlin.srcDir("src/interopMain/kotlin")
        main.cinterops.create("quickjs") {
            definitionFile.set(file("native/quickjs.def"))
            includeDirs(file("native"))
            // MinGW embeds the compiler working directory in the generated C stubs.
            compilerOpts("-fdebug-compilation-dir=.")
            extraOpts("-libraryPath", folder.absolutePath)
            tasks.named(interopProcessingTaskName) {
                dependsOn(prepareNative)
                inputs.files(folder.resolve("libquickjs.a"), folder.resolve("libquickjs_kt.a"))
            }
        }
    }
    sourceSets {
        jvmMain {
            kotlin.srcDir("src/jniMain/kotlin")
            resources.srcDir(buildJni)
        }
        androidMain {
            kotlin.srcDir("src/jniMain/kotlin")
            resources.srcDir(androidNotices)
        }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

publishing {
    repositories {
        if (centralSnapshot) {
            maven {
                name = "mavenCentral"
                url = uri("https://central.sonatype.com/repository/maven-snapshots/")
                credentials(PasswordCredentials::class)
            }
        }
        maven {
            name = "staging"
            url = layout.buildDirectory.dir(if (localCandidate) "candidate" else "maven").get().asFile.toURI()
        }
    }
    publications.withType<MavenPublication>().configureEach {
        pom {
            name.set("QuickJS-NG for Kotlin Multiplatform")
            description.set("Kotlin Multiplatform bindings and matching native SDKs for QuickJS-NG $upstream")
            url.set("https://github.com/skrape-it/quickjs-ng-kt")
            licenses {
                license {
                    name.set("MIT License")
                    url.set("https://opensource.org/licenses/MIT")
                    distribution.set("repo")
                }
            }
            developers {
                developer {
                    id.set("christian-draeger")
                    name.set("Christian Dräger")
                }
            }
            scm {
                url.set("https://github.com/skrape-it/quickjs-ng-kt")
                connection.set("scm:git:https://github.com/skrape-it/quickjs-ng-kt.git")
                developerConnection.set("scm:git:ssh://git@github.com/skrape-it/quickjs-ng-kt.git")
            }
        }
        artifact(notices) {
            builtBy(prepareSource)
            classifier = "notices"
            extension = "txt"
        }
    }
}

for (target in listOf("macosArm64", "linuxX64", "linuxArm64")) {
    val bundle = tasks.register<Zip>("bundle" + target.replaceFirstChar(Char::uppercase)) {
        dependsOn(prepareNative)
        from("LICENSE")
        from(sdk.map { it.dir(target) }) {
            include("libquickjs.a", "quickjs.h", "qjsc", "NOTICES.txt", "QUICKJS-LICENSE")
        }
        archiveClassifier.set(target)
    }
    publishing.publications.named<MavenPublication>("kotlinMultiplatform") { artifact(bundle) }
}
