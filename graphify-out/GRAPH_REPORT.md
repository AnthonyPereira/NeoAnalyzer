# Graph Report - POC-neosoft  (2026-12-07)

## Corpus Check
- Corpus is ~9,306 words - fits in a single context window. You may not need a graph.

## Summary
- 58 nodes · 101 edges · 6 communities
- Extraction: 92% EXTRACTED · 8% INFERRED · 0% AMBIGUOUS · INFERRED: 8 edges (avg confidence: 0.86)
- Token cost: 71,921 input · 0 output

## Community Hubs (Navigation)
- Catalogue d'idées et regroupements
- Règles d'architecture et stack
- Fiabilité IA et socle technique
- Pilotage du POC et epics transverses
- Sécurité, patrimoine et démo
- Analyse de code et UML

## God Nodes (most connected - your core abstractions)
1. `POC Plateforme d'intelligence du code et du patrimoine IT` - 24 edges
2. `Catalogue d'idees - Applications integrant l'IA v1.0` - 10 edges
3. `CLAUDE.md - POC Neosoft` - 8 edges
4. `Risques R1-R8 et questions ouvertes` - 7 edges
5. `001 AI Code Analyzer` - 7 edges
6. `EPIC 6 - Audit de securite applicative (005)` - 6 edges
7. `Regles d'architecture non negociables` - 6 edges
8. `003 AI IT Portfolio Analyzer` - 6 edges
9. `005 AI Application Security Auditor` - 6 edges
10. `Regroupement C - DevSecOps et gestion continue des risques` - 6 edges

## Surprising Connections (you probably didn't know these)
- `Toujours sourcer (fichier+ligne, fait vs deduit)` --semantically_similar_to--> `Distinguer faits et deductions de l'IA / citer les sources`  [INFERRED] [semantically similar]
  CLAUDE.md → graphify-out/converted/catalogue_idees_applications_IA_67ead0c1.md
- `EPIC 5 - Qualite et refactorisation (001)` --implements--> `001 AI Code Analyzer`  [EXTRACTED]
  BACKLOG.md → graphify-out/converted/catalogue_idees_applications_IA_67ead0c1.md
- `POC Plateforme d'intelligence du code et du patrimoine IT` --references--> `001 AI Code Analyzer`  [EXTRACTED]
  BACKLOG.md → graphify-out/converted/catalogue_idees_applications_IA_67ead0c1.md
- `POC Plateforme d'intelligence du code et du patrimoine IT` --references--> `003 AI IT Portfolio Analyzer`  [EXTRACTED]
  BACKLOG.md → graphify-out/converted/catalogue_idees_applications_IA_67ead0c1.md
- `POC Plateforme d'intelligence du code et du patrimoine IT` --references--> `005 AI Application Security Auditor`  [EXTRACTED]
  BACKLOG.md → graphify-out/converted/catalogue_idees_applications_IA_67ead0c1.md

## Hyperedges (group relationships)
- **Regles de fiabilite IA du POC (client unique, schema, budget tokens, sourcage)** — claude_single_llm_client_rule, claude_pydantic_validation_rule, claude_token_budget_rule, claude_always_source_rule, backlog_deterministic_first [INFERRED 0.85]
- **Idees sources du POC (001+003+005)** — backlog_poc_platform, graphify_out_converted_catalogue_idees_applications_ia_67ead0c1_001_ai_code_analyzer, graphify_out_converted_catalogue_idees_applications_ia_67ead0c1_003_ai_it_portfolio_analyzer, graphify_out_converted_catalogue_idees_applications_ia_67ead0c1_005_ai_application_security_auditor [EXTRACTED 1.00]

## Communities (6 total, 0 thin omitted)

### Community 0 - "Catalogue d'idées et regroupements"
Cohesion: 0.26
Nodes (12): 001 AI Code Analyzer, 002 AI Business Intelligence Analyzer, 003 AI IT Portfolio Analyzer, 004 AI Incident Knowledge Base, 006 AI Technology Watch, Catalogue d'idees - Applications integrant l'IA v1.0, Criteres d'evaluation et de priorisation, Regroupement A - Intelligence du patrimoine IT (+4 more)

### Community 1 - "Règles d'architecture et stack"
Cohesion: 0.20
Nodes (8): Architecture proposee (ingestion, analyse, couche IA, UI), Definition of Ready / Definition of Done, E0-03 Client LLM generique, OSV.dev, Qwen heberge par Neosoft (LLM), Configuration .env (GITHUB_TOKEN, LLM_*), CLAUDE.md - POC Neosoft, Stack Python/FastAPI/Pydantic/tree-sitter/SQLite/Mermaid

### Community 2 - "Fiabilité IA et socle technique"
Cohesion: 0.20
Nodes (7): E0-04 Sorties structurees fiables, E0-05 Budget de tokens et decoupage map-reduce, E0-06 Journal des appels IA, E9-02 Failles plantees branche poc-security-demo, EPIC 0 - Socle technique et cadrage, Depot analyse-parts, Depot bankflow (cible 005)

### Community 3 - "Pilotage du POC et epics transverses"
Cohesion: 0.22
Nodes (10): EPIC 1 - Connexion GitHub et ingestion, EPIC 5 - Qualite et refactorisation (001), EPIC 7 - Assistant conversationnel source (RAG), EPIC 8 - Restitution et interface, EPIC 9 - Qualite des resultats IA et evaluation, Personas (Lea, Karim, Sophie, Marc, Presentateur), POC Plateforme d'intelligence du code et du patrimoine IT, Plan de release (sprints S0-S5) (+2 more)

### Community 4 - "Sécurité, patrimoine et démo"
Cohesion: 0.32
Nodes (8): E10-02 Mode demo pre-calcule, E2-09 Concentration de connaissance (Won't), E6-06 Qualification des constats par l'IA, EPIC 10 - Preparation de la demonstration, EPIC 2 - Inventaire et cartographie du patrimoine (003), EPIC 6 - Audit de securite applicative (005), Risques R1-R8 et questions ouvertes, 005 AI Application Security Auditor

### Community 5 - "Analyse de code et UML"
Cohesion: 0.40
Nodes (5): E3-01 Parser le code Java, E4-01 Diagramme de classes deterministe, EPIC 3 - Analyse et comprehension du code (001), EPIC 4 - Generation de diagrammes UML (001), Depot ecommerce (cible 001)

## Knowledge Gaps
- **8 isolated node(s):** `Depot ecommerce (cible 001)`, `Depot analyse-parts`, `Personas (Lea, Karim, Sophie, Marc, Presentateur)`, `E0-06 Journal des appels IA`, `EPIC 1 - Connexion GitHub et ingestion` (+3 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 8 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `POC Plateforme d'intelligence du code et du patrimoine IT` connect `Pilotage du POC et epics transverses` to `Catalogue d'idées et regroupements`, `Règles d'architecture et stack`, `Fiabilité IA et socle technique`, `Sécurité, patrimoine et démo`, `Analyse de code et UML`?**
  _High betweenness centrality (0.567) - this node is a cross-community bridge._
- **What connects `Depot ecommerce (cible 001)`, `Depot analyse-parts`, `Personas (Lea, Karim, Sophie, Marc, Presentateur)` to the rest of the system?**
  _8 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Why does `CLAUDE.md - POC Neosoft` connect `Règles d'architecture et stack` to `Catalogue d'idées et regroupements`, `Fiabilité IA et socle technique`, `Pilotage du POC et epics transverses`, `Sécurité, patrimoine et démo`?**
  _High betweenness centrality (0.217) - this node is a cross-community bridge._
- **Why does `Catalogue d'idees - Applications integrant l'IA v1.0` connect `Catalogue d'idées et regroupements` to `Règles d'architecture et stack`, `Pilotage du POC et epics transverses`, `Sécurité, patrimoine et démo`?**
  _High betweenness centrality (0.175) - this node is a cross-community bridge._