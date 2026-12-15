// GBL-002-DIST-EXTRACT (S-065) — the distribution logic (runner.distribution)
// moved to its owners: the pure TikTok pieces to video-kernel (N1) and the
// publisher/calendar/analytics/tasks to capsule (N2). This buildSrc is kept
// (the CI contract still runs `./gradlew -p buildSrc test`) but it no longer
// carries any business logic.
plugins {
    kotlin("jvm") version "2.5.0"
}

repositories {
    mavenCentral()
    mavenLocal()
}

kotlin {
    jvmToolchain(25)
}
