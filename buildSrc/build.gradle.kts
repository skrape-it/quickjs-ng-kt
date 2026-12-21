plugins { `kotlin-dsl` }

repositories { mavenCentral() }

dependencies {
    implementation(localGroovy())
    testImplementation(kotlin("test-junit5"))
    testImplementation("org.junit.jupiter:junit-jupiter:6.1.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test { useJUnitPlatform() }
