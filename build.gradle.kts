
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
            force("education.cccp:workspace-bom:0.0.251")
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
    // GBL-002-DIST-EXTRACT (S-065) — capsule owns the distribution tasks (publishCampaignToTikTok,
    // planCampaignCalendar, aggregateCampaignAnalytics); the runner only applies the plugin.
    alias(ws.plugins.capsule)
    // RUN-SLD-1 (GBL-035) — document owns the trainer handout conversion; the runner only
    // wires the deck source and the aggregate orchestration task below.
    alias(ws.plugins.document)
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

// RUN-SLD-1 (GBL-035) — N3 orchestration: deck source → document handout, then optional
// multi-target delivery (Pages / Netlify) through the bakery tasks. No business logic here:
// document performs the conversion, bakery performs the deployment.
val deckSourceProperty: String? = project.findProperty("deck.source") as String?
if (deckSourceProperty != null) {
    document {
        source.set(layout.projectDirectory.file(deckSourceProperty))
    }
}
val deckFormat: String = ((project.findProperty("deck.format") as String?) ?: "pdf").lowercase()
val deckTargets: Set<String> =
    ((project.findProperty("deck.targets") as String?) ?: "")
        .split(",")
        .map { it.trim().lowercase() }
        .filter { it.isNotEmpty() }
        .toSet()

tasks.register("publishDeckHandout") {
    group = "deck"
    description =
        "RUN-SLD-1 — orchestre le handout de deck (document: convertDocumentToPdf|Html) " +
            "et la livraison multi-cible optionnelle (Pages/Netlify via bakery). " +
            "Propriétés : -Pdeck.source=<adoc>, -Pdeck.format=pdf|html, -Pdeck.targets=pages,netlify."
    dependsOn(if (deckFormat == "html") "convertDocumentToHtml" else "convertDocumentToPdf")
    if ("pages" in deckTargets) {
        dependsOn(tasks.matching { it.name == "publishSite" })
    }
    if ("netlify" in deckTargets) {
        dependsOn(tasks.matching { it.name == "publishSiteNetlify" })
    }
}


