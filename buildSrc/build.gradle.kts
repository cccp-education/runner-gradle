plugins {
    kotlin("jvm") version "2.5.0"
}

repositories {
    mavenCentral()
    mavenLocal()
}

dependencies {
    // Build logic: Gradle task types + the shared N1 publication seam.
    implementation(gradleApi())
    implementation("education.cccp:video-kernel:0.9.2")
    implementation("com.fasterxml.jackson.core:jackson-databind:2.21.2")

    testImplementation("org.junit.jupiter:junit-jupiter:5.12.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.14.3")
    testImplementation("org.assertj:assertj-core:3.25.3")
}

kotlin {
    jvmToolchain(25)
}

tasks.withType<Test> {
    useJUnitPlatform()
}

// Gradle ProjectBuilder needs reflective access to java.lang on JDK 25.
tasks.withType<Test> {
    jvmArgs(
        "--add-opens=java.base/java.lang=ALL-UNNAMED",
        "--add-opens=java.base/java.util=ALL-UNNAMED",
    )
}
