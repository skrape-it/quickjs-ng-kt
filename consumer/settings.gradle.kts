pluginManagement {
    repositories {
        mavenCentral()
        google()
    }
    resolutionStrategy.eachPlugin {
        if (requested.id.id == "org.jetbrains.kotlin.multiplatform") {
            useModule("org.jetbrains.kotlin:kotlin-gradle-plugin:${requested.version}")
        }
    }
}
rootProject.name = "independent-consumer"
