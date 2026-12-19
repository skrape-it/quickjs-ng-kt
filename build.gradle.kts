import java.util.Properties

plugins {
    kotlin("multiplatform") version "2.5.0"
    `maven-publish`
}

repositories { mavenCentral() }

val pin = Properties().apply { file("upstream.properties").inputStream().use(::load) }
val upstream = pin.getProperty("version")
group = "it.skrape"
version = "$upstream-dev.1"

val sdk = layout.buildDirectory.dir("sdk")
val prepareNative = tasks.register<Exec>("prepareNative") {
    inputs.files("upstream.properties", "QUICKJS-LICENSE")
    inputs.dir("native")
    outputs.dir(sdk)
    outputs.file(layout.buildDirectory.file("NOTICES.txt"))
    commandLine("bash", "native/build.sh", upstream, pin.getProperty("sha256"))
}

kotlin {
    explicitApi()
    for (platform in listOf(macosArm64(), linuxX64(), linuxArm64())) {
        val folder = sdk.get().dir(platform.name).asFile
        val main = platform.compilations.getByName("main")
        main.defaultSourceSet.kotlin.srcDir("src/interopMain/kotlin")
        main.cinterops.create("quickjs") {
            definitionFile.set(file("native/quickjs.def"))
            includeDirs(file("native"))
            extraOpts("-libraryPath", folder.absolutePath)
            tasks.named(interopProcessingTaskName) {
                dependsOn(prepareNative)
                inputs.files(folder.resolve("libquickjs.a"), folder.resolve("libquickjs_kt.a"))
            }
        }
    }
    sourceSets {
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

publishing {
    repositories {
        maven {
            name = "staging"
            url = layout.buildDirectory.dir("maven").get().asFile.toURI()
        }
    }
    publications.withType<MavenPublication>().configureEach {
        pom {
            name.set("QuickJS-NG for Kotlin/Native")
            description.set("Kotlin/Native bindings and matching native SDKs for QuickJS-NG $upstream")
            url.set("https://github.com/skrape-it/quickjs-ng-kt")
            scm { url.set("https://github.com/skrape-it/quickjs-ng-kt") }
        }
        artifact(layout.buildDirectory.file("NOTICES.txt")) {
            builtBy(prepareNative)
            classifier = "notices"
            extension = "txt"
        }
    }
}

for (target in listOf("macosArm64", "linuxX64", "linuxArm64")) {
    val bundle = tasks.register<Zip>("bundle" + target.replaceFirstChar(Char::uppercase)) {
        dependsOn(prepareNative)
        from(sdk.map { it.dir(target) }) {
            include("libquickjs.a", "quickjs.h", "qjsc", "NOTICES.txt", "QUICKJS-LICENSE")
        }
        archiveClassifier.set(target)
    }
    publishing.publications.named<MavenPublication>("kotlinMultiplatform") { artifact(bundle) }
}
