@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)

import tooling.*
import java.security.MessageDigest
import java.util.HexFormat
import java.util.Properties
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.jetbrains.kotlin.gradle.internal.testing.TCServiceMessagesTestExecutionSpec
import org.jetbrains.kotlin.gradle.utils.processes.ProcessLaunchOptions
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest
import org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTestFramework
import org.jetbrains.kotlin.gradle.tasks.Kotlin2JsCompile

plugins {
    kotlin("multiplatform") version "2.5.0"
    id("com.android.kotlin.multiplatform.library") version "9.5.3"
    `maven-publish`
    signing
}

repositories {
    mavenCentral()
    google()
}

val localCandidate = providers.gradleProperty("localCandidate").orNull == "true"
val localRelease = providers.gradleProperty("localRelease").orNull == "true"
val centralSnapshot = providers.gradleProperty("centralSnapshot").orNull == "true"
require(listOf(localCandidate, localRelease, centralSnapshot).count { it } <= 1) {
    "Choose a single publication mode. Release rehearsals must stay local."
}
val suffix = when {
    localRelease -> ""
    localCandidate -> "-rc.1"
    else -> "-SNAPSHOT"
}
val repositoryName = when {
    localRelease -> "stable"
    localCandidate -> "candidate"
    else -> "maven"
}
val pin = Properties().apply { file("upstream.properties").inputStream().use(::load) }
val upstream = pin.getProperty("version")
group = "it.skrape"
val stableVersion = "$upstream-${pin.getProperty("revision")}"
version = "$stableVersion$suffix"

val sdk = layout.buildDirectory.dir("sdk")
// Keep __FILE__ in the C binaries independent of the publishing machine.
val engineSource = "build/source/${pin.getProperty("sha256")}"
val notices = layout.buildDirectory.file("NOTICES.txt")
val root = layout.projectDirectory.asFile
val offline = gradle.startParameter.isOffline
val prepareSource = tasks.register("prepareSource") {
    inputs.files("upstream.properties", "QUICKJS-LICENSE", "LICENSE")
    outputs.dir(engineSource)
    outputs.file(notices)
    doLast { root.prepareEngine(upstream, pin.getProperty("sha256"), offline) }
}

val reactor = layout.buildDirectory.file("web/quickjs.wasm")
val webSources = layout.buildDirectory.dir("web/generated")
val buildWeb = tasks.register("buildWeb") {
    val wasi = providers.environmentVariable("WASI_SDK_PATH")
    dependsOn(prepareSource)
    inputs.property("wasi", wasi.orElse("35"))
    inputs.dir(engineSource)
    inputs.files("native/wasi.c", "native/quickjs_kt.c", "native/quickjs_kt.h")
    outputs.dir(webSources)
    outputs.file(reactor)
    doLast { root.buildReactor(engineSource, wasi.orNull, offline) }
}

val webNoticeFile = layout.buildDirectory.file("web/NOTICES.txt")
val webNotices = tasks.register("webNotices") {
    val wasi = file("native/web-NOTICES.txt")
    dependsOn(prepareSource)
    inputs.files(notices, wasi)
    outputs.file(webNoticeFile)
    doLast { webNoticeFile.get().asFile.writeText(notices.get().asFile.readText() + "\n" + wasi.readText()) }
}

val provisionSysroots = tasks.register("provisionSysroots") {
    dependsOn("downloadKotlinNativeDistribution")
    doLast { root.provisionSysroots() }
}

val nativeTargets = objects.listProperty<String>()
val prepareNative = tasks.register("prepareNative") {
    dependsOn(prepareSource, provisionSysroots)
    inputs.dir(engineSource)
    inputs.files("native/quickjs_kt.c", "native/quickjs_kt.h", notices, "QUICKJS-LICENSE")
    inputs.property("targets", nativeTargets)
    outputs.dir(sdk)
    doLast {
        // Bound peak compiler memory on the macOS runner.
        Executors.newFixedThreadPool(3).use { pool ->
            pool.invokeAll(nativeTargets.get().map { target ->
                Callable { root.compileSdk(engineSource, target) }
            }).forEach { it.get() }
        }
    }
}

val buildJni = tasks.register("buildJni") {
    dependsOn(prepareNative)
    inputs.dir(sdk)
    inputs.files("native/jni.c", "native/quickjs_kt.h", notices)
    outputs.dir(layout.buildDirectory.dir("jni"))
    doLast { root.buildDesktopJni() }
}

abstract class AndroidJni : DefaultTask() {
    @get:OutputDirectory abstract val destination: DirectoryProperty
}

val androidJni = tasks.register<AndroidJni>("buildAndroidJni") {
    dependsOn(prepareSource)
    val ndk = providers.environmentVariable("ANDROID_NDK_HOME").orElse(
        providers.environmentVariable("ANDROID_HOME").map { "$it/ndk/30.0.16248370" },
    )
    inputs.property("ndk", ndk)
    inputs.dir(engineSource)
    inputs.files("native/quickjs_kt.c", "native/quickjs_kt.h", "native/jni.c")
    destination.set(layout.buildDirectory.dir("androidJni"))
    doLast { root.buildAndroidJni(ndk.get(), engineSource, destination.get().asFile) }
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
    js { nodejs() }
    wasmJs { nodejs() }
    wasmWasi { wasmtime() }
    jvmToolchain(17)
    jvm { compilerOptions.jvmTarget.set(JvmTarget.JVM_17) }
    for (platform in listOf(
        macosArm64(), linuxX64(), linuxArm64(), mingwX64(),
        iosArm64(), iosSimulatorArm64(), iosX64(),
        tvosArm64(), tvosSimulatorArm64(),
        watchosArm64(), watchosDeviceArm64(), watchosSimulatorArm64(),
    )) {
        nativeTargets.add(platform.name)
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
        webMain { kotlin.srcDir(buildWeb.map { webSources.get() }) }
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

tasks.withType<Kotlin2JsCompile>().configureEach {
    compilerOptions.freeCompilerArgs.add("-Xklib-relative-path-base=$projectDir")
}

// Kotlin 2.5 exposes Wasmtime flags on run tasks only. Keep its native test reporter.
tasks.withType<KotlinJsTest>().matching { it.name == "wasmWasiWasmtimeTest" }.configureEach {
    dependsOn(buildWeb)
    inputs.file(reactor)
    doFirst {
        val delegate = checkNotNull(testFramework)
        val preload = listOf("--preload", "quickjs=${reactor.get().asFile.absolutePath}")
        testFramework = object : KotlinJsTestFramework by delegate {
            override fun createTestExecutionSpec(
                task: KotlinJsTest, launchOpts: ProcessLaunchOptions, nodeJsArgs: MutableList<String>, debug: Boolean,
            ): TCServiceMessagesTestExecutionSpec {
                val spec = delegate.createTestExecutionSpec(task, launchOpts, nodeJsArgs, debug) as TCServiceMessagesTestExecutionSpec
                return TCServiceMessagesTestExecutionSpec(launchOpts, preload + spec.processArgs, spec.checkExitCode,
                    spec.clientSettings, preload + spec.dryRunArgs.orEmpty())
            }
        }
    }
}

val apiDocs = tasks.register<Jar>("apiDocs") {
    archiveClassifier.set("javadoc")
    from("API.md", "LICENSE")
}

val targetDocs = tasks.register<Zip>("targetDocs") {
    archiveBaseName.set("target")
    archiveClassifier.set("javadoc")
    archiveExtension.set("jar")
    inputs.property("version", project.version)
    from("gradle/target-docs") { expand("version" to project.version) }
}

// Ship the generator and its inputs instead of base64 copies of the compiled engine.
val engineSources = setOf("sourcesJar", "jsSourcesJar", "wasmJsSourcesJar", "wasmWasiSourcesJar")
tasks.withType<org.gradle.jvm.tasks.Jar>().matching { it.name in engineSources }.configureEach {
    exclude("**/QuickJsBinary.kt")
    from("upstream.properties", "LICENSE", "QUICKJS-LICENSE")
    from("buildSrc/src/main/kotlin/tooling") {
        include("Tools.kt", "WebEngine.kt")
        into("tooling")
    }
    from("native") {
        into("native")
        include("quickjs_kt.c", "quickjs_kt.h", "wasi.c")
    }
}

publishing {
    repositories {
        if (centralSnapshot) {
            maven {
                name = "mavenCentral"
                url = uri("https://central.sonatype.com/repository/maven-snapshots/")
                credentials(PasswordCredentials::class)
                for (key in listOf("mavenCentralUsername", "mavenCentralPassword")) {
                    val value = providers.gradleProperty(key).orNull
                    require(!value.isNullOrBlank() && !value.startsWith("__SET_SONATYPE_")) { "Missing $key" }
                }
            }
        }
        maven {
            name = "staging"
            url = layout.buildDirectory.dir(repositoryName).get().asFile.toURI()
        }
    }
    publications.withType<MavenPublication>().configureEach {
        if (localRelease) artifact(if (name == "kotlinMultiplatform") apiDocs else targetDocs)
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
        val web = name in setOf("js", "wasmJs", "wasmWasi")
        artifact(if (web) webNoticeFile else notices) {
            builtBy(if (web) webNotices else prepareSource)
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

val bundleWasmWasi = tasks.register<Zip>("bundleWasmWasi") {
    dependsOn(buildWeb, webNotices)
    from(reactor, webNoticeFile)
    archiveClassifier.set("wasmWasi")
}
publishing.publications.named<MavenPublication>("kotlinMultiplatform") { artifact(bundleWasmWasi) }

val staged = layout.buildDirectory.dir(repositoryName)
val releaseVersion = version.toString()
val audit = tasks.register("auditRelease") {
    group = "verification"
    mustRunAfter("publishAllPublicationsToStagingRepository")
    doLast { root.audit(staged.get().asFile, releaseVersion) }
}

val verify = tasks.register("verify") {
    group = "verification"
    description = "Test the wrapper, audit local Maven artifacts and exercise the isolated consumer."
    dependsOn("jvmTest", "macosArm64Test", "jsNodeTest", "wasmJsNodeTest", "wasmWasiWasmtimeTest",
        "publishAllPublicationsToStagingRepository", audit)
    val mode = when {
        localRelease -> "localRelease"
        localCandidate -> "localCandidate"
        else -> null
    }
    doLast { root.verifyConsumer(mode, offline) }
}

tasks.register("verifyBrowser") {
    group = "verification"
    dependsOn(verify)
    val checkout = providers.gradleProperty("browserCheckout").orElse("../skrape.it")
    doLast { root.verifyBrowser(root.resolve(checkout.get()), staged.get().asFile, releaseVersion) }
}



tasks.register("snapshotDigests") {
    val directory = layout.buildDirectory.dir("distributions")
    doLast {
        val summary = File(System.getenv("GITHUB_STEP_SUMMARY"))
        val archives = directory.get().asFile.listFiles().orEmpty().filter {
            it.name.startsWith("quickjs-ng-kt-$releaseVersion-") && it.extension == "zip"
        }
        check(releaseVersion.endsWith("-SNAPSHOT") && archives.size == 4)
        for (archive in archives.sortedBy { it.name }) {
            val hash = MessageDigest.getInstance("SHA-256").digest(archive.readBytes())
            summary.appendText("${HexFormat.of().formatHex(hash)}  ${archive.name}\n")
        }
    }
}

tasks.register("checkUpstream") { doLast { root.checkUpstream(upstream) } }
tasks.register("planUpstreamUpdate") {
    val rehearse = providers.gradleProperty("rehearseUpstream").map(String::toBooleanStrict).orElse(false)
    val output = providers.environmentVariable("GITHUB_OUTPUT")
    doLast { root.planUpstreamUpdate(pin, rehearse.get(), File(output.get())) }
}

// Only an explicit candidate build can replace the SDK pins. Normal verification always reads them.
tasks.register("refreshSdkChecksums") {
    if (localCandidate) dependsOn("bundleLinuxArm64", "bundleLinuxX64", "bundleMacosArm64", "bundleWasmWasi")
    doLast {
        require(localCandidate) { "Use -PlocalCandidate=true to regenerate sdk.sha256" }
        root.writeCandidateChecksums(releaseVersion)
    }
}

tasks.register("checkRelease") { doLast { root.checkRelease(stableVersion) } }
tasks.register("verifySignatures") { doLast { root.verifySignatures(stableVersion) } }
tasks.register("deployCentral") { doLast { root.deployCentral(stableVersion) } }
tasks.register("verifyPublishedRelease") { doLast { root.verifyConsumer("centralRelease") } }
tasks.register("verifyPublishedSnapshot") { doLast { root.verifyConsumer("centralSnapshot") } }

// Sign a copy of the exact consumer-tested files. This task has no remote repository.
if (localRelease) {
    val signed = tasks.register<Sync>("signRelease") {
        dependsOn(audit)
        from(staged) {
            include("it/skrape/quickjs-ng-kt*/${project.version}/*")
            exclude("**/*.sha256", "**/*.sha512")
        }
        into(layout.buildDirectory.dir("signed"))
        outputs.upToDateWhen { false }
        val signer = signing
        val key = providers.environmentVariable("ORG_GRADLE_PROJECT_signingInMemoryKey")
        val keyId = providers.environmentVariable("ORG_GRADLE_PROJECT_signingInMemoryKeyId")
        val password = providers.environmentVariable("ORG_GRADLE_PROJECT_signingInMemoryKeyPassword")
        doLast {
            require(!key.orNull.isNullOrBlank() && !password.orNull.isNullOrBlank()) { "Missing signing credentials" }
            signer.useInMemoryPgpKeys(keyId.orNull?.takeIf(String::isNotBlank), key.get(), password.get())
            val checksums = setOf("md5", "sha1")
            val payloads = destinationDir.walkTopDown().filter { it.isFile && it.extension !in checksums }.toList()
            signer.sign(*payloads.toTypedArray())
            check(payloads.isNotEmpty() && payloads.all { it.resolveSibling("${it.name}.asc").isFile }) {
                "Missing release signatures"
            }
        }
    }
    tasks.register<Zip>("centralBundle") {
        from(signed)
        archiveClassifier.set("central")
        destinationDirectory.set(layout.buildDirectory.dir("central"))
    }
}
