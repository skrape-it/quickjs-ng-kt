import java.util.Properties

plugins { kotlin("multiplatform") version "2.5.0" }

val pin = Properties().apply { file("../upstream.properties").inputStream().use(::load) }
val coordinate = "it.skrape:quickjs-ng-kt:${pin.getProperty("version")}-1-SNAPSHOT"

repositories {
    exclusiveContent {
        forRepository {
            maven {
                url = if (providers.gradleProperty("centralSnapshot").orNull == "true") {
                    uri("https://central.sonatype.com/repository/maven-snapshots/")
                } else {
                    file("../build/maven").toURI()
                }
                mavenContent { snapshotsOnly() }
            }
        }
        filter { includeGroup("it.skrape") }
    }
    mavenCentral()
}

kotlin {
    for (platform in listOf(macosArm64(), linuxArm64(), linuxX64())) {
        platform.binaries.executable()
    }
    sourceSets {
        commonMain.dependencies { implementation(coordinate) }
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
