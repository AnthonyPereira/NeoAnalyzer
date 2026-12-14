# Graph Report - POC-neosoft  (2026-12-14)

## Corpus Check
- 209 files · ~118,557 words
- Verdict: corpus is large enough that graph structure adds value.
- Unclassified: 15 file(s) not represented in the graph (top: (none) 6, .properties 3, .pptx 2)

## Summary
- 2181 nodes · 6741 edges · 100 communities (52 shown, 48 thin omitted)
- Extraction: 91% EXTRACTED · 9% INFERRED · 0% AMBIGUOUS · INFERRED: 579 edges (avg confidence: 0.85)
- Token cost: 354,230 input · 0 output

## Graph Freshness
- Built from commit: `65e4adb2`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- StackDetector
- map
- java.util.regex.Pattern
- arraylist
- InventoryQueries
- JavaGroundTruthTest
- LlmClient
- TokenBudget
- org.springframework.web.bind.annotation.GetMapping
- Configuration Angular
- org.junit.jupiter.api.Test
- Shell de l'application Angular
- org.springframework.context.annotation.Bean
- Utilitaires du front
- Dépendances npm
- ChatIndexStep
- Mode démo et sécurité démo
- Service API du front
- org.springframework.boot.test.context.SpringBootTest
- .status
- org.springframework.http.ResponseEntity
- VulnerableDependenciesStep
- Modèles TypeScript du front
- list
- Output
- mermaid-diagram.ts
- ChatService
- JavaSourceParser
- DuplicationDetector
- GitlabClient
- JavaRules
- SettingsService
- RepoController
- RepoSyncService
- BenchTask
- JavaAiTest
- LlmCallContext
- QualityStep
- RepoRepository
- DemoChatFallback
- GithubClient
- .chatJson
- .update
- LocalHostFilter.java
- .ask
- Page des dépôts
- .isConfigured
- FileFilter
- Épopées du backlog
- Onglets qualité et sécurité
- Catalogue d'idées IA
- Stories socle et démo
- org.springframework.jdbc.core.JdbcTemplate
- PipelineServiceTest
- ArchitectureSummaryStep
- SettingsControllerTest
- Onglet code
- Cloner
- ChatSource
- Stories parsing et budget
- Règles d'architecture
- AnalysisRepository
- Architecture du POC
- LlmCallLog
- ClonerNetworkTest.java
- MermaidDiagramComponent
- Page Paramètres (front)
- DemoChatFallbackTest
- Page catalogue
- NeoAnalyzerApplication.java
- Stories sécurité
- architecture-tab.spec.ts
- Tableau de bord
- Évaluation et journal IA
- SecurityScanTest
- E11-01 Paramètres dans l'application et compatibilité GitLab
- Stories dépendances
- Stories couches et séquence
- Page HTML du front
- Story secrets config
- Épopée ingestion GitHub
- Épopée démo
- Épopée chatbot
- Épopée interface
- Épopée évaluation
- SettingsRestartTest.java
- SecuritySummaryStep
- Importants
- Banc d'évaluation de NeoAnalyzer (2026-12-08)
- QualityRealReposTest
- OsvTest
- ChatText
- NeoAnalyzerApplicationTests.java
- com.neosoft:neoanalyzer

## God Nodes (most connected - your core abstractions)
1. `LlmClient` - 96 edges
2. `AnalysisContext` - 73 edges
3. `ChatService` - 49 edges
4. `ApiService` - 49 edges
5. `JavaSourceParser` - 46 edges
6. `AnalysisRepository` - 45 edges
7. `LlmCallContext` - 45 edges
8. `StackDetector` - 42 edges
9. `GithubClient` - 41 edges
10. `TokenBudget` - 37 edges

## Surprising Connections (you probably didn't know these)
- `Modules backend (com.neosoft.poc)` --semantically_similar_to--> `Architecture proposee (ingestion, analyse deterministe, couche IA, UI)`  [INFERRED] [semantically similar]
  docs/architecture.md → BACKLOG.md
- `Modules backend (com.neosoft.poc)` --conceptually_related_to--> `Stack technique (Spring Boot 4.2, Angular, SQLite, JavaParser, JGit)`  [INFERRED]
  docs/architecture.md → CLAUDE.md
- `Scénario de démo (E10-01)` --references--> `Mode démo (réponses de chat enregistrées)`  [EXTRACTED]
  docs/demo-scenario.md → demo/README.md
- `Scénario de démo (E10-01)` --references--> `Branche locale poc-security-demo`  [EXTRACTED]
  docs/demo-scenario.md → eval/README.md
- `Rapport de résultats du POC (E9-05)` --cites--> `Parsing Java vs vérité terrain`  [EXTRACTED]
  docs/rapport-resultats.md → eval/results/java-parsing.md

## Import Cycles
- None detected.

## Hyperedges (group relationships)
- **Mesures d'évaluation du POC (parsing, sécurité, chat, qualité)** — eval_results_java_parsing_java_parsing, eval_results_security_scan_security_scan, eval_results_chat_retrieval_chat_retrieval, eval_results_quality_quality, eval_results_bench_2026_12_07_bench [EXTRACTED 0.85]
- **Garde-fous des appels IA (client unique, schema, budget, tracabilite)** — claude_single_llm_client, claude_schema_validation, claude_token_budget, claude_traceability [EXTRACTED 0.95]
- **Socle LLM (LlmClient, TokenBudget, MapReduce, SecretMasker)** — docs_architecture_llmclient, docs_architecture_tokenbudget, docs_architecture_mapreduce, docs_architecture_secretmasker [EXTRACTED 0.95]
- **Les trois idees fusionnees dans le POC (001, 003, 005)** — backlog_idea_001, backlog_idea_003, backlog_idea_005, backlog_epic_7 [EXTRACTED 0.95]
- **Préparation et déroulé de la démo** — docs_demo_scenario_scenario, docs_checklist_demo_securite_checklist, demo_readme_mode_demo, docs_presentation_presentation [INFERRED 0.85]

## Communities (100 total, 48 thin omitted)

### Community 0 - "StackDetector"
Cohesion: 0.09
Nodes (11): EolCheck, StackDetector, Acc, Dependency, Detection, PomInfo, RawDep, StackItem (+3 more)

### Community 2 - "java.util.regex.Pattern"
Cohesion: 0.07
Nodes (7): ConfigRules, Masking, SecretMasker, SecretRules, SecurityScanStep, FindingStore, RealReposScanTest

### Community 3 - "arraylist"
Cohesion: 0.07
Nodes (3): ChatMessage, LlmException, StepSkippedException

### Community 4 - "InventoryQueries"
Cohesion: 0.07
Nodes (7): DomainStep, InventoryController, InventoryQueries, RowCollector, TechUsage, RepoProfile, InventoryDbTest

### Community 5 - "JavaGroundTruthTest"
Cohesion: 0.11
Nodes (3): JavaGroundTruthTest, Result, MiniProject

### Community 6 - "LlmClient"
Cohesion: 0.16
Nodes (4): LlmClient, Config, Parsed, Reply

### Community 7 - "TokenBudget"
Cohesion: 0.12
Nodes (4): TokenBudget, Config, QualityController, TokenBudgetTest

### Community 9 - "org.springframework.web.bind.annotation.GetMapping"
Cohesion: 0.05
Nodes (18): AiStore, ArchitectureController, JavaController, JavaQueries, CallRow, tools.jackson.core.type.TypeReference<List<String>>, MermaidRenderer, ClassNode (+10 more)

### Community 10 - "Configuration Angular"
Cohesion: 0.05
Nodes (41): build, serve, test, builder, configurations, defaultConfiguration, options, cli (+33 more)

### Community 12 - "Shell de l'application Angular"
Cohesion: 0.10
Nodes (14): App, appConfig, routes, ChatPanelComponent, SILENT, errorInterceptor(), errorMessage(), ErrorService (+6 more)

### Community 13 - "org.springframework.context.annotation.Bean"
Cohesion: 0.11
Nodes (7): IngestConfig, JdkClientHttpRequestFactory, RestClientConfig, Body, Fake, Steps, TestConfig

### Community 14 - "Utilitaires du front"
Cohesion: 0.08
Nodes (20): AnalysisStep, Inventory, LlmCalls, LlmTotals, Profile, SecurityReport, objEntries(), sevClass() (+12 more)

### Community 15 - "Dépendances npm"
Cohesion: 0.07
Nodes (37): dependencies, @angular/common@^22.2.0, @angular/compiler@^22.2.0, @angular/core@^22.2.0, @angular/forms@^22.2.0, @angular/platform-browser@^22.2.0, @angular/router@^22.2.0, rxjs@~7.8.0 (+29 more)

### Community 17 - "ChatIndexStep"
Cohesion: 0.19
Nodes (4): ChatIndexStep, Chunk, MemberRow, TypeRow

### Community 18 - "Mode démo et sécurité démo"
Cohesion: 0.07
Nodes (33): chat-answers.json, Mode démo (réponses de chat enregistrées), POC_DEMO_RECORD, Check-list sécurité avant démo, Branche poc-security-demo, Secrets réels dans ecommerce public, Étape Chat de la démo, Plan B si Qwen indisponible (+25 more)

### Community 21 - ".status"
Cohesion: 0.07
Nodes (6): GithubClientTest, FileEndpointTest, JavaApiTest, HealthTest, SecurityReportTest, SpaForwardTest

### Community 22 - "org.springframework.http.ResponseEntity"
Cohesion: 0.08
Nodes (6): TokenBudgetExceededException, ReportController, SecurityController, StatusUpdate, SecurityReportService, ApiExceptionHandler

### Community 23 - "VulnerableDependenciesStep"
Cohesion: 0.16
Nodes (3): Cvss, VulnerableDependenciesStep, Dep

### Community 24 - "Modèles TypeScript du front"
Cohesion: 0.09
Nodes (28): Msg, AiStep, AiVerdict, AnalysisRef, Architecture, CatalogRow, ChatAnswer, ChatSourceCategory (+20 more)

### Community 26 - "Output"
Cohesion: 0.14
Nodes (9): JavaModel, Call, Dep, Endpoint, Member, Output, ParseError, Type (+1 more)

### Community 27 - "mermaid-diagram.ts"
Cohesion: 0.12
Nodes (12): mermaid@^12.4.1, svg-pan-zoom@^3.6.2, MapData, download(), DiagramNode, loadMermaid(), MermaidApi, queue (+4 more)

### Community 30 - "DuplicationDetector"
Cohesion: 0.15
Nodes (8): DuplicationDetector, Block, Duplicate, Norm, GraphAlgorithms, TypeRow, DuplicationDetectorTest, GraphAlgorithmsTest

### Community 31 - "GitlabClient"
Cohesion: 0.13
Nodes (4): GithubException, GitlabClient, Config, GitlabClientTest

### Community 32 - "JavaRules"
Cohesion: 0.19
Nodes (4): JavaRules, Endpoint, RepoFlags, ScanFinding

### Community 33 - "SettingsService"
Cohesion: 0.13
Nodes (6): SettingsController, SettingsService, Current, Settings, UpdateRequest, UpdateResult

### Community 34 - "RepoController"
Cohesion: 0.12
Nodes (5): ContentMasker, RepoController, BatchRequest, LocalRepoRequest, StartResult

### Community 37 - "JavaAiTest"
Cohesion: 0.07
Nodes (14): ChatAnswer, ArchitectureSummary, AttentionPoint, Flow, Module, SourceRef, ImportantClasses, PackageBatchSummary (+6 more)

### Community 38 - "LlmCallContext"
Cohesion: 0.27
Nodes (4): LlmCallContext, LlmClientTest, Answer, Fixture

### Community 39 - "QualityStep"
Cohesion: 0.21
Nodes (5): CodeExcerpt, QualityStep, Cand, tools.jackson.core.type.TypeReference<List<String>>, TypeInfo

### Community 40 - "RepoRepository"
Cohesion: 0.19
Nodes (3): GithubRepo, RepoRepository, RepoRepositoryTest

### Community 41 - "DemoChatFallback"
Cohesion: 0.18
Nodes (6): ChatController, ChatRequest, DemoChatFallback, Entry, TypeReference<List<Entry>>, TypeReference<List<Entry>>

### Community 42 - "GithubClient"
Cohesion: 0.18
Nodes (3): GithubClient, Config, GithubController

### Community 47 - "Page des dépôts"
Cohesion: 0.12
Nodes (6): AnalysisDetail, Repo, StartResult, SyncStatus, ReposPage, REPO

### Community 48 - ".isConfigured"
Cohesion: 0.31
Nodes (3): QualityExplanation, RefactoringStep, QualityTest

### Community 49 - "FileFilter"
Cohesion: 0.14
Nodes (4): FileFilter, FileInfo, SimpleFileVisitor<>, FileFilterTest

### Community 50 - "Épopées du backlog"
Cohesion: 0.16
Nodes (16): BACKLOG.md (Backlog POC), EPIC 2 Inventaire et cartographie (003), EPIC 3 Analyse et comprehension du code (001), EPIC 4 Generation de diagrammes UML (001), EPIC 5 Qualite et refactorisation (001), EPIC 6 Audit de securite applicative (005), Idee 001 AI Code Analyzer, Idee 003 AI IT Portfolio Analyzer (+8 more)

### Community 51 - "Onglets qualité et sécurité"
Cohesion: 0.15
Nodes (5): Finding, FindingStatus, QualityTab, FINDING, SecurityTab

### Community 52 - "Catalogue d'idées IA"
Cohesion: 0.23
Nodes (14): 001 AI Code Analyzer, 002 AI Business Intelligence Analyzer, 003 AI IT Portfolio Analyzer, 004 AI Incident Knowledge Base, 005 AI Application Security Auditor, 006 AI Technology Watch, Catalogue d'idees - Applications integrant l'IA v1.0, Criteres d'evaluation et de priorisation (+6 more)

### Community 53 - "Stories socle et démo"
Cohesion: 0.19
Nodes (14): Definition of Ready / Done, E0-01 Cadrage Qwen, E0-03 Client LLM generique, E10-02 Mode demo avec resultats pre-calcules, Qwen heberge par Neosoft (LLM), CLAUDE.md (regles du projet), Mode demo (POC_DEMO_MODE), Configuration via .env (+6 more)

### Community 54 - "org.springframework.jdbc.core.JdbcTemplate"
Cohesion: 0.11
Nodes (11): PrepareDemoTask, EolChecker, InventoryStep, tools.jackson.core.type.TypeReference<Map<String, Number>>, ImportantClassesStep, JavaMetricsStep, JavaParseStep, AnalysisStep (+3 more)

### Community 56 - "ArchitectureSummaryStep"
Cohesion: 0.25
Nodes (3): ArchitectureSummaryStep, tools.jackson.core.type.TypeReference<List<String>>, MapReduce

### Community 58 - "Onglet code"
Cohesion: 0.17
Nodes (7): highlight.js@^11.12.0, FileContent, FileEntry, CodeTab, LANG, TreeNode, highlight.js

### Community 60 - "ChatSource"
Cohesion: 0.18
Nodes (3): Candidate, SearchException, ChatSource

### Community 61 - "Stories parsing et budget"
Cohesion: 0.18
Nodes (11): E0-04 Sorties structurees fiables, E0-05 Budget de tokens et decoupage (map-reduce), E2-09 Concentration de connaissance (Won't), E3-01 Parser le code Java, E3-06 Resume d'architecture par l'IA, E4-01 Diagramme de classes deterministe, E6-06 Qualification des constats par l'IA, E6-07 Rapport de securite priorise (+3 more)

### Community 62 - "Règles d'architecture"
Cohesion: 0.22
Nodes (3): LlmClient, Tables SQLite partagees (llm_calls, ai_results, findings, vulnerabilities, repos, analyses...), TokenBudget

### Community 65 - "Architecture du POC"
Cohesion: 0.22
Nodes (9): Architecture proposee (ingestion, analyse deterministe, couche IA, UI), Architecture du POC (docs), AnalysisContext, AnalysisStep (interface pipeline), Ecarts au contrat initial, Modules backend (com.neosoft.poc), Etapes du pipeline (ordres 10 a 900), Pieges Spring Boot 4.2 (Jackson 3, MockitoBean, pom fige) (+1 more)

### Community 67 - "LlmCallLog"
Cohesion: 0.22
Nodes (5): LlmCallLog, Call, Totals, LlmController, CallsResponse

### Community 74 - "Stories sécurité"
Cohesion: 0.40
Nodes (5): E6-01 Detecter les secrets exposes, E9-02 Failles plantees (branche poc-security-demo), Masquage des secrets, Securite et confidentialite, SecretMasker

### Community 75 - "architecture-tab.spec.ts"
Cohesion: 0.29
Nodes (4): ArchitectureTab, create(), ENDPOINT, flushTab()

### Community 77 - "Évaluation et journal IA"
Cohesion: 0.50
Nodes (4): E0-06 Journal des appels IA, E9-03 Banc d'evaluation automatise, Criteres de succes S1-S7, Banc d'evaluation (--poc.task=bench)

### Community 91 - "Importants"
Cohesion: 0.20
Nodes (9): Analyses, modèle et ingestion, Bloquants, Importants, Interface, Revue générale du code — 14 décembre 2026, Règles maison et restes du renommage, Résultats présentés comme des faits alors qu'ils sont faux ou incomplets, Secrets et sécurité (+1 more)

### Community 92 - "Banc d'évaluation de NeoAnalyzer (2026-12-08)"
Cohesion: 0.25
Nodes (7): Banc d'évaluation de NeoAnalyzer (2026-12-08), S1 : inventaire, S2 : parsing Java (ecommerce), S3 : sécurité (bankflow-security-demo), S4 : chat sourcé (20 questions), S5 : durée des analyses, S6 : coût IA par analyse

## Knowledge Gaps
- **47 isolated node(s):** `com.neosoft:neoanalyzer`, `POC_DEMO_RECORD`, `Branche poc-security-demo`, `Secrets réels dans ecommerce public`, `Étape Chat de la démo` (+42 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 351 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **48 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `LlmClient` connect `LlmClient` to `java.util.regex.Pattern`, `arraylist`, `InventoryQueries`, `TokenBudget`, `org.springframework.web.bind.annotation.GetMapping`, `ChatIndexStep`, `org.springframework.boot.test.context.SpringBootTest`, `.status`, `list`, `ChatService`, `SettingsService`, `JavaAiTest`, `LlmCallContext`, `QualityStep`, `.chatJson`, `.ask`, `.isConfigured`, `org.springframework.jdbc.core.JdbcTemplate`, `PipelineServiceTest`, `ArchitectureSummaryStep`, `SettingsControllerTest`, `AnalysisRepository`, `Contrôleur et index du chat`, `LlmCallLog`, `SettingsRestartTest.java`, `SecuritySummaryStep`?**
  _High betweenness centrality (0.049) - this node is a cross-community bridge._
- **What connects `com.neosoft:neoanalyzer`, `POC_DEMO_RECORD`, `Branche poc-security-demo` to the rest of the system?**
  _47 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `StackDetector` be split into smaller, more focused modules?**
  _Cohesion score 0.09182692307692308 - nodes in this community are weakly interconnected._
- **Why does `StackDetector` connect `StackDetector` to `map`, `java.util.regex.Pattern`, `arraylist`, `org.springframework.jdbc.core.JdbcTemplate`?**
  _High betweenness centrality (0.035) - this node is a cross-community bridge._
- **Should `map` be split into smaller, more focused modules?**
  _Cohesion score 0.09878048780487805 - nodes in this community are weakly interconnected._
- **Why does `ArchitectureSummaryStep` connect `ArchitectureSummaryStep` to `arraylist`, `JavaAiTest`, `LlmClient`, `TokenBudget`, `org.springframework.web.bind.annotation.GetMapping`, `org.springframework.jdbc.core.JdbcTemplate`?**
  _High betweenness centrality (0.023) - this node is a cross-community bridge._
- **Should `java.util.regex.Pattern` be split into smaller, more focused modules?**
  _Cohesion score 0.07017543859649122 - nodes in this community are weakly interconnected._