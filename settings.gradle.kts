pluginManagement.repositories.mavenLocal()
pluginManagement.repositories.mavenCentral()
pluginManagement.repositories.gradlePluginPortal()

// GBL-014 — the publication channel is a build property, never a branch.
val publicationChannel = providers.gradleProperty("channel").getOrElse("central")

// ── MEM-CAT-ROLLOUT-5 — Catalog workspace served by JitPack (CNV-17) ──
dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
    versionCatalogs {
        create("ws") {
            // GBL-014 — one catalogue per channel, same versions (no mixing).
            from(
                if (publicationChannel == "central") {
                    "education.cccp:workspace-catalog:0.0.161"
                } else {
                    "com.github.cccp-education.workspace-bom:workspace-catalog:0.0.136"
                },
            )
        }
    }
}
if (publicationChannel == "jitpack") {
    // CNV-16 — JitPack mirror for the education.cccp.build.* conventions
    // (bypasses Sonatype / Gradle Plugin Portal). The JitPack tag is pinned while
    // the canonical plugin declarations may stay on the released version.
    pluginManagement.repositories.maven("https://jitpack.io")
    pluginManagement.resolutionStrategy.eachPlugin {
        when {
            requested.id.id.startsWith("education.cccp.build.") ->
                useModule("com.github.cccp-education.conventions-gradle:conventions-plugin:0.0.19")

            // CNV-16 — bakery 0.0.36 (BKY-CI-MIRROR / pushCiMirror) is served from
            // JitPack (Central quota blocked, Portal not the pilot target).
            requested.id.id == "education.cccp.bakery" ->
                useModule("com.github.cccp-education.bakery-gradle:bakery-plugin:0.0.43")
        }
    }
}

rootProject.name = "runner-gradle"
if (publicationChannel == "jitpack") {
    dependencyResolutionManagement.repositories.maven("https://jitpack.io")
}
