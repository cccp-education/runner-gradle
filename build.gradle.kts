import runner.distribution.AggregateCampaignAnalyticsTask
import runner.distribution.PlanCampaignCalendarTask
import runner.distribution.PublishCampaignToTikTokTask

// Fix conflit classpath : Gradle 9.6.1 épingle le Kotlin embarqué (strictly 2.5.0)
// en conflit avec les constraints platform workspace-bom (2.5.0) tirées transitivement
// via bakery-plugin → document-plugin → plantuml-plugin → workspace-bom.
buildscript {
    configurations.all {
        resolutionStrategy {
            force("org.jetbrains.kotlin:kotlin-stdlib:2.5.0")
            force("org.jetbrains:annotations:26.0.2-1")
            // The bakery-plugin POM pins its build-time workspace-bom; the runner
            // aligns the whole classpath on the latest published BOM so every site
            // baked through N3 resolves the newest constraints (bakery 0.0.27 now
            // pins BOM 0.0.100 itself -> document 0.0.24, plantuml 0.0.10,
            // codebase-plugin 0.0.18).
            // S-084 — the catalog 0.0.121 declares document-plugin 0.0.29 (P2,
            // structural delta) and plantuml-plugin 0.0.16 (every diagram type in
            // the syntax gate). No plugin override is needed anymore.
            force("education.cccp:workspace-bom:0.0.179")
            // PLT-DIAGRAM-OWNERSHIP US-5 (S-221) — CHE-DIAGRAM D1 (white diagrams).
            // The bake classpath pulls `net.sf.saxon:Saxon-HE:11.4` via
            // `document-plugin -> epubcheck:5.2.1`. PlantUML serialises its SVG
            // through that Saxon: 11.4 emits `xmlns=''` + hex entities on the root
            // child elements, which makes the browser stop rendering the SVG
            // (uniform white). Saxon 9.9.1-7 emits a correct SVG (visible render,
            // σ≈8700). Proven by fresh re-bake (cache cleared): 11.4 → 0 visible,
            // 9.9.1-7 → all diagrams visible.
            force("net.sf.saxon:Saxon-HE:9.9.1-7")
        }
    }
}

plugins {
    // MEM-CAT-ROLLOUT-5 (D7/C7) — alias from the published workspace catalog: no hardcoded
    // version anymore, the cross-borough source of truth drives the bakery plugin version.
    alias(ws.plugins.bakery)
}

val siteName: String = project.findProperty("siteName") as String?
    ?: throw GradleException("siteName property required. Usage: -PsiteName=<domain>")
val officePath = System.getenv("OFFICE_PATH") ?: "${System.getProperty("user.home")}/workspace/office"
val resolvedConfigPath: String = file("$officePath/sites/$siteName/site.yml").absolutePath

bakery { configPath = resolvedConfigPath }

// S-064 (décision pilote) — OPT-IN single-endpoint LLM override.
//
// The site's `ollama:` section is an N0 contract ([contracts.i18n.OllamaConfig])
// that guards the port range: `portStart must be >= 11437`. A port outside the
// pool (e.g. 11434, whose account still has quota while the pool is exhausted)
// cannot be expressed through the YAML. The bakery DSL `ia { }` with
// `enabled = true` is never overridden by the YAML (IaConfigResolver precedence),
// and a single endpoint uses the non-pooled LlmService — so it bypasses the
// contract port guard by construction.
//
// Default: absent → the legal pool from `site.yml` is used (backward compat).
// Usage: `-PllmSingleEndpoint=http://localhost:11434 [-PllmModel=...]`.
//
// CHE-DIAGRAM D2 / GBL-010 branche B — `-PllmPlantumlModel` routes the `[plantuml]`
// leaf (diagram *labels*) to a dedicated model. It is consumed **by bakery**
// (`registerMigrateContentI18nTask` reads the project property), so this shared
// runner never references the `ia.plantumlModelName` DSL property — it must keep
// compiling against the bakery *published* on Maven Central.
val llmSingleEndpoint: String? = project.findProperty("llmSingleEndpoint") as String?
if (llmSingleEndpoint != null) {
    bakery {
        ia {
            baseUrl = llmSingleEndpoint
            modelName = (project.findProperty("llmModel") as String?) ?: "nemotron-3-super:cloud"
            enabled = true
            timeout = java.time.Duration.ofSeconds(300)
        }
    }
}

// DOC-TRANSLATION-PIPELINE US-6/US-7 — opt-in assisted parsing repair.
// `-PiaParseRepairEnabled=true` enables the gemma4 patch proposer for
// `migrateContentI18n` (document re-validates every patch; default = no LLM call).
if ((project.findProperty("iaParseRepairEnabled") as String?)?.toBoolean() == true) {
    bakery {
        ia {
            parseRepairEnabled = true
        }
    }
}


// ── GBL-002-1 — Distribution TikTok (runner N3, opt-in) ──────────────────────
// Consomme le `CampaignBundle` de capsule (CAP-VIRAL) via `viral-campaign.json`
// et publie une cellule (platform=TIKTOK, language) à travers le seam N1
// `video.kernel.publish`. Désactivé par défaut : `-PpublishTikTok=true`.
// Credentials : `tiktok.yaml` gitignoré (D6), jamais dans le build script.
tasks.register<PublishCampaignToTikTokTask>("publishCampaignToTikTok") {
    group = "distribution"
    description = "GBL-002-1 — distribute a CampaignBundle cell to TikTok (opt-in, degraded without network/credentials)"
    publishEnabled.set((project.findProperty("publishTikTok") as String?)?.toBoolean() ?: false)
    strict.set((project.findProperty("tiktokStrict") as String?)?.toBoolean() ?: false)
    // GBL-002-4 — mock without credentials (`-PtiktokMock=true`), report marked mock=true.
    mock.set((project.findProperty("tiktokMock") as String?)?.toBoolean() ?: false)
    language.set((project.findProperty("tiktokLanguage") as String?) ?: "fr")
    (project.findProperty("tiktokManifest") as String?)?.let {
        manifestFile.set(layout.projectDirectory.file(it))
    }
    credentialsFile.set(layout.projectDirectory.file((project.findProperty("tiktokCredentials") as String?) ?: "tiktok.yaml"))
    (project.findProperty("tiktokOutput") as String?)?.let {
        outputFile.set(layout.projectDirectory.file(it))
    } ?: outputFile.set(layout.buildDirectory.file("distribution/tiktok-publication.json"))
}

// ── GBL-002-2 — Calendrier éditorial déterministe (runner N3) ────────────────
// 2-3 capsules/semaine, ordre déterministe, dédoublonnage par bundle, skip des
// bundles déjà publiés (rapports de distribution). Sortie read-only pour le
// pilote et les dashboards.
tasks.register<PlanCampaignCalendarTask>("planCampaignCalendar") {
    group = "distribution"
    description = "GBL-002-2 — plan the editorial calendar from CampaignBundle cells (deterministic, skips published)"
    (project.findProperty("calendarManifest") as String?)?.let {
        manifestFile.set(layout.projectDirectory.file(it))
    }
    (project.findProperty("calendarPublished") as String?)?.let { path ->
        val file = layout.projectDirectory.file(path).asFile
        if (file.isDirectory) {
            publishedReports.from(fileTree(file) { include("*.json") })
        } else {
            publishedReports.from(file)
        }
    }
    start.set((project.findProperty("calendarStart") as String?) ?: java.time.LocalDate.now().toString())
    perWeek.set(((project.findProperty("calendarPerWeek") as String?) ?: "3").toInt())
    outputFile.set(layout.buildDirectory.file("distribution/campaign-calendar.json"))
}

// ── GBL-002-3 — Agrégat analytics read-only (ALGER / Brooklin Flow) ──────────
// Ingestion des rapports de distribution (fichiers JSON), agrégat exposé aux
// dashboards. Aucune écriture plateforme, aucune décision de contenu (D4).
tasks.register<AggregateCampaignAnalyticsTask>("aggregateCampaignAnalytics") {
    group = "distribution"
    description = "GBL-002-3 — read-only aggregate of the distribution reports (ALGER/Brooklin Flow)"
    val reportsPath = project.findProperty("analyticsReports") as String?
    if (reportsPath != null) {
        val file = layout.projectDirectory.file(reportsPath).asFile
        if (file.isDirectory) {
            reportFiles.from(fileTree(file) { include("*.json") })
        } else {
            reportFiles.from(file)
        }
    } else {
        reportFiles.from(
            fileTree(layout.buildDirectory.dir("distribution")) {
                include("*.json")
                exclude("campaign-calendar.json")
                exclude("campaign-analytics.json")
            },
        )
    }
    outputFile.set(layout.buildDirectory.file("distribution/campaign-analytics.json"))
}

// GBL-002 — ordering: analytics reads the reports produced by the publishers,
// and the calendar may read a publication report. Explicit ordering avoids
// Gradle's implicit-dependency validation on build/distribution.
tasks.named("planCampaignCalendar") { mustRunAfter("publishCampaignToTikTok") }
tasks.named("aggregateCampaignAnalytics") { mustRunAfter("publishCampaignToTikTok", "planCampaignCalendar") }
