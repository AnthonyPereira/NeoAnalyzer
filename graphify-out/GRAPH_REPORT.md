# Graph Report - POC-neosoft  (2026-12-07)

## Corpus Check
- 183 files · ~95,079 words
- Verdict: corpus is large enough that graph structure adds value.

## Summary
- 1791 nodes · 5425 edges · 91 communities (46 shown, 45 thin omitted)
- Extraction: 92% EXTRACTED · 8% INFERRED · 0% AMBIGUOUS · INFERRED: 423 edges (avg confidence: 0.85)
- Token cost: 169,401 input · 0 output

## Community Hubs (Navigation)
- Indexation du chat
- Constructeurs des étapes
- Contrôleur et index du chat
- Détection de duplication
- Modèles TypeScript du front
- Détection des stacks
- Rendu UML Mermaid
- Annotations et mocks de test
- Configuration Angular
- Shell de l'application Angular
- Dépendances npm
- Contrôleurs chat et GitHub
- Tâches démo et banc
- Tests des endpoints
- Mode démo et sécurité démo
- Service API du front
- Gestion des erreurs API
- Contrôleur d'architecture IA
- Parseur Java
- Requêtes d'inventaire
- Résumé d'architecture IA
- Contrôleur d'analyse Java
- Filtrage des fichiers
- Dépôt des analyses
- Assertions AssertJ
- Règles de sécurité Java
- Assertions JUnit
- OSV et score CVSS
- Recherche du chat
- Contexte du pipeline
- Fin de vie des versions
- Requêtes du chat
- Service du chat
- Schémas des sorties IA
- Client GitHub
- Utilitaires du front
- Diagrammes et carte
- Page des dépôts
- Étape de scan sécurité
- Rapport de sécurité
- Dépôts GitHub
- Qualification IA des alertes
- Tests du pipeline
- Onglets qualité et sécurité
- Banc d'évaluation
- Modèle Java parsé
- Étape qualité
- Épopées du backlog
- Masquage des secrets
- Catalogue d'idées IA
- Tests du client LLM
- Stories socle et démo
- Composant diagramme Mermaid
- Explications qualité IA
- Configuration ingestion
- Tests du parseur Java
- Tests du scan sécurité
- Stories parsing et budget
- Règles d'architecture
- Onglet code
- Règles secrets et config
- Architecture du POC
- Masquage du contenu
- Clonage Git
- Domaine métier IA
- Extraits de code
- Données de test
- Tests qualité dépôts réels
- Tests inventaire dépôts réels
- Page catalogue
- Stories sécurité
- Tableau de bord
- Blocs de package IA
- Application Spring Boot
- Évaluation et journal IA
- Test de contexte
- Stories dépendances
- Stories couches et séquence
- Page HTML du front
- Story secrets config
- Épopée ingestion GitHub
- Épopée démo
- Épopée chatbot
- Épopée interface
- Épopée évaluation
- Artefact Maven

## God Nodes (most connected - your core abstractions)
1. `LlmClient` - 78 edges
2. `AnalysisContext` - 71 edges
3. `ApiService` - 44 edges
4. `ChatService` - 42 edges
5. `StackDetector` - 42 edges
6. `LlmCallContext` - 42 edges
7. `JavaSourceParser` - 41 edges
8. `AnalysisStep` - 35 edges
9. `AnalysisRepository` - 33 edges
10. `ChatIndexStep` - 30 edges

## Surprising Connections (you probably didn't know these)
- `Modules backend (com.neosoft.poc)` --semantically_similar_to--> `Architecture proposee (ingestion, analyse deterministe, couche IA, UI)`  [INFERRED] [semantically similar]
  docs/architecture.md → BACKLOG.md
- `Modules backend (com.neosoft.poc)` --conceptually_related_to--> `Stack technique (Spring Boot 4.2, Angular, SQLite, JavaParser, JGit)`  [INFERRED]
  docs/architecture.md → CLAUDE.md
- `README.md (POC Neosoft)` --references--> `Architecture du POC (docs)`  [EXTRACTED]
  README.md → docs/architecture.md
- `API REST /api (contrats)` --implements--> `E6-07 Rapport de securite priorise`  [INFERRED]
  docs/architecture.md → BACKLOG.md
- `Tables SQLite partagees (llm_calls, ai_results, findings, vulnerabilities, repos, analyses...)` --implements--> `Tracabilite (appels IA, SHA)`  [INFERRED]
  docs/architecture.md → CLAUDE.md

## Import Cycles
- None detected.

## Hyperedges (group relationships)
- **Garde-fous des appels IA (client unique, schema, budget, tracabilite)** — claude_single_llm_client, claude_schema_validation, claude_token_budget, claude_traceability [EXTRACTED 0.95]
- **Les trois idees fusionnees dans le POC (001, 003, 005)** — backlog_idea_001, backlog_idea_003, backlog_idea_005, backlog_epic_7 [EXTRACTED 0.95]
- **Socle LLM (LlmClient, TokenBudget, MapReduce, SecretMasker)** — docs_architecture_llmclient, docs_architecture_tokenbudget, docs_architecture_mapreduce, docs_architecture_secretmasker [EXTRACTED 0.95]
- **Mesures d'évaluation du POC (parsing, sécurité, chat, qualité)** — eval_results_java_parsing_java_parsing, eval_results_security_scan_security_scan, eval_results_chat_retrieval_chat_retrieval, eval_results_quality_quality, eval_results_bench_2026_12_07_bench [EXTRACTED 0.85]
- **Préparation et déroulé de la démo** — docs_demo_scenario_scenario, docs_checklist_demo_securite_checklist, demo_readme_mode_demo, docs_presentation_presentation [INFERRED 0.85]

## Communities (91 total, 45 thin omitted)

### Community 0 - "Indexation du chat"
Cohesion: 0.06
Nodes (16): ChatIndexStep, Chunk, MemberRow, TypeRow, ChatResponse, ChatService, Candidate, SearchException (+8 more)

### Community 1 - "Constructeurs des étapes"
Cohesion: 0.11
Nodes (16): EolChecker, InventoryStep, AiStore, ArchitectureController, ArchitectureSummaryStep, ImportantClassesStep, JavaMetricsStep, JavaParseStep (+8 more)

### Community 2 - "Contrôleur et index du chat"
Cohesion: 0.07
Nodes (4): SecretMasker, FileInfo, StepSkippedException, ConfigRules

### Community 3 - "Détection de duplication"
Cohesion: 0.07
Nodes (12): DuplicationDetector, Block, Duplicate, Norm, GraphAlgorithms, TypeRow, DuplicationDetectorTest, GraphAlgorithmsTest (+4 more)

### Community 4 - "Modèles TypeScript du front"
Cohesion: 0.06
Nodes (31): AiStep, AiVerdict, AnalysisRef, AnalysisStep, Architecture, ClassUml, DependencyItem, EolItem (+23 more)

### Community 6 - "Détection des stacks"
Cohesion: 0.15
Nodes (8): StackDetector, Acc, Dependency, Detection, PomInfo, RawDep, StackItem, StackDetectorTest

### Community 7 - "Rendu UML Mermaid"
Cohesion: 0.10
Nodes (12): CallRow, MermaidRenderer, ClassNode, Edge, Ids, MemberLine, NodeRef, PackageEdge (+4 more)

### Community 8 - "Annotations et mocks de test"
Cohesion: 0.13
Nodes (3): HealthTest, ReportTest, SpaForwardTest

### Community 9 - "Configuration Angular"
Cohesion: 0.05
Nodes (41): build, serve, test, builder, configurations, defaultConfiguration, options, cli (+33 more)

### Community 10 - "Shell de l'application Angular"
Cohesion: 0.09
Nodes (21): @angular/platform-browser@^22.2.0, App, appConfig, routes, ChatPanelComponent, Msg, SILENT, errorInterceptor() (+13 more)

### Community 11 - "Dépendances npm"
Cohesion: 0.07
Nodes (36): dependencies, @angular/common@^22.2.0, @angular/compiler@^22.2.0, @angular/core@^22.2.0, @angular/router@^22.2.0, highlight.js@^11.12.0, rxjs@~7.8.0, tslib@^2.3.0 (+28 more)

### Community 12 - "Contrôleurs chat et GitHub"
Cohesion: 0.10
Nodes (11): ChatController, GithubController, InventoryController, LlmCallLog, Call, Totals, LlmController, CallsResponse (+3 more)

### Community 14 - "Tests des endpoints"
Cohesion: 0.11
Nodes (3): FileEndpointTest, JavaApiTest, OsvTest

### Community 15 - "Mode démo et sécurité démo"
Cohesion: 0.07
Nodes (33): chat-answers.json, Mode démo (réponses de chat enregistrées), POC_DEMO_RECORD, Check-list sécurité avant démo, Branche poc-security-demo, Secrets réels dans ecommerce public, Étape Chat de la démo, Plan B si Qwen indisponible (+25 more)

### Community 17 - "Gestion des erreurs API"
Cohesion: 0.14
Nodes (4): ApiExceptionHandler, GithubException, LlmException, TokenBudgetExceededException

### Community 20 - "Requêtes d'inventaire"
Cohesion: 0.11
Nodes (5): InventoryQueries, RowCollector, TechUsage, QualityController, ReportController

### Community 21 - "Résumé d'architecture IA"
Cohesion: 0.15
Nodes (11): ArchitectureSummary, AttentionPoint, Flow, Module, SourceRef, PackageBatchSummary, PackageSummary, SequenceSteps (+3 more)

### Community 22 - "Contrôleur d'analyse Java"
Cohesion: 0.17
Nodes (4): JavaController, JavaQueries, tools.jackson.core.type.TypeReference<List<String>>, SpaForwardController

### Community 23 - "Filtrage des fichiers"
Cohesion: 0.13
Nodes (3): FileFilter, SimpleFileVisitor<>, FileFilterTest

### Community 24 - "Dépôt des analyses"
Cohesion: 0.14
Nodes (3): AnalysisRepository, PipelineService, StartResult

### Community 25 - "Assertions AssertJ"
Cohesion: 0.12
Nodes (3): EolCheckerTest, Fixture, OsvLiveTest

### Community 26 - "Règles de sécurité Java"
Cohesion: 0.19
Nodes (3): JavaRules, Endpoint, ScanFinding

### Community 28 - "OSV et score CVSS"
Cohesion: 0.15
Nodes (3): Cvss, VulnerableDependenciesStep, Dep

### Community 29 - "Recherche du chat"
Cohesion: 0.21
Nodes (3): ChatMessage, LlmCallContext, Reply

### Community 31 - "Fin de vie des versions"
Cohesion: 0.14
Nodes (4): EolCheck, tools.jackson.core.type.TypeReference<Map<String, Number>>, RepoProfile, InventoryDbTest

### Community 32 - "Requêtes du chat"
Cohesion: 0.15
Nodes (4): ChatRequest, RepoController, BatchRequest, LocalRepoRequest

### Community 34 - "Schémas des sorties IA"
Cohesion: 0.16
Nodes (3): ChatAnswer, ImportantClasses, RefactoringDiff

### Community 36 - "Utilitaires du front"
Cohesion: 0.17
Nodes (11): @angular/forms@^22.2.0, Refactoring, SecurityReport, sevClass(), SEVERITIES, sevRank(), shortSha(), STATUSES (+3 more)

### Community 37 - "Diagrammes et carte"
Cohesion: 0.12
Nodes (12): mermaid@^12.4.1, svg-pan-zoom@^3.6.2, MapData, download(), MapPage, DiagramNode, loadMermaid(), MermaidApi (+4 more)

### Community 38 - "Page des dépôts"
Cohesion: 0.17
Nodes (4): AnalysisDetail, Repo, StartResult, ReposPage

### Community 39 - "Étape de scan sécurité"
Cohesion: 0.20
Nodes (3): RepoFlags, SecurityScanStep, RealReposScanTest

### Community 42 - "Qualification IA des alertes"
Cohesion: 0.19
Nodes (4): SecurityQualificationStep, Qualification, SecuritySummary, SecurityReportTest

### Community 43 - "Tests du pipeline"
Cohesion: 0.17
Nodes (4): PipelineServiceTest, Body, Fake, Steps

### Community 44 - "Onglets qualité et sécurité"
Cohesion: 0.18
Nodes (4): Finding, FindingStatus, QualityTab, SecurityTab

### Community 46 - "Modèle Java parsé"
Cohesion: 0.19
Nodes (8): JavaModel, Call, Dep, Endpoint, Member, Output, ParseError, Type

### Community 47 - "Étape qualité"
Cohesion: 0.27
Nodes (4): QualityStep, Cand, tools.jackson.core.type.TypeReference<List<String>>, TypeInfo

### Community 48 - "Épopées du backlog"
Cohesion: 0.16
Nodes (16): BACKLOG.md (Backlog POC), EPIC 2 Inventaire et cartographie (003), EPIC 3 Analyse et comprehension du code (001), EPIC 4 Generation de diagrammes UML (001), EPIC 5 Qualite et refactorisation (001), EPIC 6 Audit de securite applicative (005), Idee 001 AI Code Analyzer, Idee 003 AI IT Portfolio Analyzer (+8 more)

### Community 50 - "Catalogue d'idées IA"
Cohesion: 0.23
Nodes (14): 001 AI Code Analyzer, 002 AI Business Intelligence Analyzer, 003 AI IT Portfolio Analyzer, 004 AI Incident Knowledge Base, 005 AI Application Security Auditor, 006 AI Technology Watch, Catalogue d'idees - Applications integrant l'IA v1.0, Criteres d'evaluation et de priorisation (+6 more)

### Community 52 - "Stories socle et démo"
Cohesion: 0.19
Nodes (14): Definition of Ready / Done, E0-01 Cadrage Qwen, E0-03 Client LLM generique, E10-02 Mode demo avec resultats pre-calcules, Qwen heberge par Neosoft (LLM), CLAUDE.md (regles du projet), Mode demo (POC_DEMO_MODE), Configuration via .env (+6 more)

### Community 54 - "Explications qualité IA"
Cohesion: 0.36
Nodes (3): QualityExplanation, RefactoringStep, QualityTest

### Community 58 - "Stories parsing et budget"
Cohesion: 0.18
Nodes (11): E0-04 Sorties structurees fiables, E0-05 Budget de tokens et decoupage (map-reduce), E2-09 Concentration de connaissance (Won't), E3-01 Parser le code Java, E3-06 Resume d'architecture par l'IA, E4-01 Diagramme de classes deterministe, E6-06 Qualification des constats par l'IA, E6-07 Rapport de securite priorise (+3 more)

### Community 59 - "Règles d'architecture"
Cohesion: 0.22
Nodes (3): LlmClient, Tables SQLite partagees (llm_calls, ai_results, findings, vulnerabilities, repos, analyses...), TokenBudget

### Community 60 - "Onglet code"
Cohesion: 0.20
Nodes (5): FileContent, FileEntry, CodeTab, LANG, TreeNode

### Community 63 - "Architecture du POC"
Cohesion: 0.22
Nodes (9): Architecture proposee (ingestion, analyse deterministe, couche IA, UI), Architecture du POC (docs), AnalysisContext, AnalysisStep (interface pipeline), Ecarts au contrat initial, Modules backend (com.neosoft.poc), Etapes du pipeline (ordres 10 a 900), Pieges Spring Boot 4.2 (Jackson 3, MockitoBean, pom fige) (+1 more)

### Community 72 - "Stories sécurité"
Cohesion: 0.40
Nodes (5): E6-01 Detecter les secrets exposes, E9-02 Failles plantees (branche poc-security-demo), Masquage des secrets, Securite et confidentialite, SecretMasker

### Community 78 - "Évaluation et journal IA"
Cohesion: 0.50
Nodes (4): E0-06 Journal des appels IA, E9-03 Banc d'evaluation automatise, Criteres de succes S1-S7, Banc d'evaluation (--poc.task=bench)

## Knowledge Gaps
- **45 isolated node(s):** `Criteres d'evaluation et de priorisation`, `Socle technique transversal (LLM, RAG, analyse deterministe, agents)`, `com.neosoft:poc`, `Depot analyse-parts`, `Personas (Lea, Karim, Sophie, Marc, Presentateur)` (+40 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 304 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **45 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `StackDetector` connect `Détection des stacks` to `Constructeurs des étapes`, `Contrôleur et index du chat`?**
  _High betweenness centrality (0.034) - this node is a cross-community bridge._
- **What connects `Criteres d'evaluation et de priorisation`, `Socle technique transversal (LLM, RAG, analyse deterministe, agents)`, `com.neosoft:poc` to the rest of the system?**
  _45 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `Indexation du chat` be split into smaller, more focused modules?**
  _Cohesion score 0.06031746031746032 - nodes in this community are weakly interconnected._
- **Why does `LlmClient` connect `Constructeurs des étapes` to `Indexation du chat`, `Service du chat`, `Contrôleur et index du chat`, `Domaine métier IA`, `Rapport de sécurité`, `Annotations et mocks de test`, `Qualification IA des alertes`, `Contrôleurs chat et GitHub`, `Tâches démo et banc`, `Santé du client LLM`, `Étape qualité`, `Requêtes d'inventaire`, `Résumé d'architecture IA`, `Explications qualité IA`, `Assertions AssertJ`, `Recherche du chat`, `Contexte du pipeline`, `Fin de vie des versions`?**
  _High betweenness centrality (0.033) - this node is a cross-community bridge._
- **Should `Constructeurs des étapes` be split into smaller, more focused modules?**
  _Cohesion score 0.10765027322404372 - nodes in this community are weakly interconnected._
- **Why does `AnalysisContext` connect `Contexte du pipeline` to `Indexation du chat`, `Constructeurs des étapes`, `Contrôleur et index du chat`, `Détection de duplication`, `Annotations et mocks de test`, `Tâches démo et banc`, `Tests des endpoints`, `Contrôleur d'architecture IA`, `Résumé d'architecture IA`, `Dépôt des analyses`, `Assertions AssertJ`, `OSV et score CVSS`, `Recherche du chat`, `Fin de vie des versions`, `Service du chat`, `Étape de scan sécurité`, `Qualification IA des alertes`, `Tests du pipeline`, `Modèle Java parsé`, `Étape qualité`, `Explications qualité IA`, `Tests du scan sécurité`, `Domaine métier IA`, `Données de test`, `Tests qualité dépôts réels`?**
  _High betweenness centrality (0.030) - this node is a cross-community bridge._
- **Should `Contrôleur et index du chat` be split into smaller, more focused modules?**
  _Cohesion score 0.07481005260081823 - nodes in this community are weakly interconnected._