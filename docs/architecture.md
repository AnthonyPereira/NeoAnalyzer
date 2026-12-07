# Contrats techniques du POC (source de vérité pour tous les modules)

Projet : `backend/` Spring Boot 4.2 (Java 21, Maven Wrapper `./mvnw`), `frontend/` Angular 22.
Package racine : `com.neosoft.poc`. Langue : code en anglais, commentaires / messages / UI en français.

## Pièges Spring Boot 4.2 (lire avant de coder)
- Jackson 3 : packages `tools.jackson.databind.*` (`JsonMapper`, `ObjectMapper`), annotations toujours `com.fasterxml.jackson.annotation.*`. Exceptions non vérifiées (`JacksonException`). Injecter le `JsonMapper` / `ObjectMapper` fourni par Spring.
- Starters de test : `spring-boot-starter-webmvc-test`, `-jdbc-test`, `-validation-test` (déjà dans le pom). `@MockBean` n'existe plus : `@MockitoBean` (`org.springframework.test.context.bean.override.mockito`).
- HTTP sortant : `RestClient` (`RestClient.Builder` injecté). Tests : `MockRestServiceServer.bindTo(builder)`.
- `pom.xml` est **figé** : ne pas ajouter de dépendance. Disponibles : webmvc, jdbc, validation, sqlite-jdbc 3.54, javaparser-symbol-solver-core 3.28.2, JGit 7.8.
- Base : SQLite, `JdbcTemplate` / `NamedParameterJdbcTemplate`, pool de 1 connexion. Dates en texte ISO-8601 (`Instant.now().toString()`). JSON stocké en TEXT.
- Schéma : `src/main/resources/schema.sql` (socle, propriété de E0) + **un fichier `schema-<module>.sql` par module** (chargés automatiquement, `CREATE TABLE IF NOT EXISTS` uniquement, pas de trigger ni de `BEGIN…END`). Ne jamais modifier le schéma d'un autre module.
- Tests : base `backend/target/test-poc.db` partagée par toutes les classes de test → chaque test insère ses propres lignes (ids uniques) et ne suppose pas une base vide.
- Le `.env` de la racine est importé (`spring.config.import=optional:file:../.env[.properties]`) ; lire les variables avec `@Value("${LLM_MODEL:}")`.

## Tables partagées

### schema.sql (socle E0 — T1)
```sql
CREATE TABLE IF NOT EXISTS llm_calls(
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER, purpose TEXT NOT NULL, model TEXT,
  prompt_tokens INTEGER, completion_tokens INTEGER, duration_ms INTEGER,
  status TEXT NOT NULL,            -- OK | INVALID_RETRY | INVALID | ERROR | BUDGET_EXCEEDED
  error TEXT, prompt_excerpt TEXT, -- 2000 premiers caractères, secrets masqués
  created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS ai_results(   -- toute sortie IA validée, au format JSON
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER, kind TEXT NOT NULL, -- ex. REPO_PROFILE, ARCHITECTURE_SUMMARY, IMPORTANT_CLASSES, SEQUENCE, SECURITY_SUMMARY
  item_key TEXT NOT NULL DEFAULT '', json TEXT NOT NULL, created_at TEXT NOT NULL,
  UNIQUE(analysis_id, kind, item_key));
CREATE TABLE IF NOT EXISTS findings(     -- constats sécurité ET qualité
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL,
  category TEXT NOT NULL,          -- SECURITY | QUALITY
  rule TEXT NOT NULL,              -- ex. SECRET_HARDCODED, SQL_INJECTION, GOD_CLASS, CYCLE
  title TEXT NOT NULL, severity TEXT NOT NULL, -- CRITICAL | HIGH | MEDIUM | LOW
  file_path TEXT, start_line INTEGER, end_line INTEGER,
  evidence TEXT,                   -- extrait de code, secrets TOUJOURS masqués
  principle TEXT,                  -- qualité : principe concerné (SRP, DIP, ...), sécurité : CWE
  ai_verdict TEXT,                 -- TRUE_POSITIVE | FALSE_POSITIVE | TO_CHECK | NULL (non qualifié)
  ai_explanation TEXT, ai_exploit TEXT, ai_fix TEXT, ai_effort TEXT, -- S | M | L
  ai_refactoring TEXT,             -- JSON : étapes ordonnées
  ai_diff TEXT,                    -- diff proposé, jamais appliqué
  status TEXT NOT NULL DEFAULT 'TODO', -- TODO | CONFIRMED | FALSE_POSITIVE | FIXED
  status_comment TEXT, extra TEXT, created_at TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS vulnerabilities(  -- rempli par la sécurité (E6-02)
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL, dependency_id INTEGER,
  ecosystem TEXT, name TEXT, version TEXT, vuln_id TEXT, aliases TEXT, summary TEXT,
  severity TEXT, cvss_score REAL, fixed_version TEXT, source_url TEXT, checked_at TEXT);
```

### schema-ingest.sql (ingestion E1 — T2)
```sql
CREATE TABLE IF NOT EXISTS repos(
  id INTEGER PRIMARY KEY AUTOINCREMENT, full_name TEXT UNIQUE NOT NULL, name TEXT NOT NULL,
  private INTEGER NOT NULL DEFAULT 0, default_branch TEXT, main_language TEXT, languages TEXT, -- JSON {"Java": octets}
  size_kb INTEGER, pushed_at TEXT, html_url TEXT, clone_url TEXT, description TEXT,
  source TEXT NOT NULL DEFAULT 'GITHUB', -- GITHUB | LOCAL
  local_path TEXT, branch TEXT);         -- pour source LOCAL
CREATE TABLE IF NOT EXISTS analyses(
  id INTEGER PRIMARY KEY AUTOINCREMENT, repo_id INTEGER NOT NULL, commit_sha TEXT, branch TEXT,
  status TEXT NOT NULL,            -- PENDING | RUNNING | DONE | FAILED
  current_step TEXT, local_path TEXT, error TEXT, started_at TEXT, finished_at TEXT);
CREATE TABLE IF NOT EXISTS analysis_steps(
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL, step TEXT NOT NULL, step_order INTEGER NOT NULL,
  status TEXT NOT NULL,            -- PENDING | RUNNING | DONE | FAILED | SKIPPED
  message TEXT, started_at TEXT, finished_at TEXT, UNIQUE(analysis_id, step));
CREATE TABLE IF NOT EXISTS files(          -- fichiers retenus après filtrage (E1-04)
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL, path TEXT NOT NULL, -- chemin relatif, séparateur '/'
  language TEXT, size_bytes INTEGER, lines INTEGER, UNIQUE(analysis_id, path));
```

### schema-inventory.sql (inventaire E2 — T4) — tables lues par d'autres modules
```sql
CREATE TABLE IF NOT EXISTS dependencies(
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL,
  ecosystem TEXT NOT NULL,         -- nom OSV : Maven | npm | PyPI | NuGet | Packagist
  name TEXT NOT NULL,              -- Maven : "groupId:artifactId"
  version TEXT, scope TEXT, direct INTEGER NOT NULL DEFAULT 1, source_file TEXT, source_line INTEGER);
CREATE TABLE IF NOT EXISTS repo_stack(
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL,
  kind TEXT NOT NULL,              -- LANGUAGE | FRAMEWORK | RUNTIME | BUILD | CICD | DATABASE
  name TEXT NOT NULL, version TEXT, source_file TEXT, source_line INTEGER);
```
(T4 peut ajouter d'autres tables dans son fichier.)

### schema-java.sql (analyse Java E3 — T5) — tables lues par d'autres modules
```sql
CREATE TABLE IF NOT EXISTS java_types(
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL, fqn TEXT NOT NULL, package TEXT, name TEXT NOT NULL,
  kind TEXT NOT NULL,              -- CLASS | INTERFACE | ENUM | RECORD | ANNOTATION
  file_path TEXT NOT NULL, start_line INTEGER, end_line INTEGER, annotations TEXT, -- JSON ["RestController", ...]
  extends_fqn TEXT, implements TEXT, -- JSON
  layer TEXT,                      -- CONTROLLER | SERVICE | REPOSITORY | ENTITY | CONFIG | DTO | OTHER
  loc INTEGER, method_count INTEGER, complexity INTEGER, fan_in INTEGER, fan_out INTEGER,
  UNIQUE(analysis_id, fqn));
CREATE TABLE IF NOT EXISTS java_members(
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL, type_id INTEGER NOT NULL,
  kind TEXT NOT NULL,              -- FIELD | METHOD | CONSTRUCTOR
  name TEXT NOT NULL, signature TEXT, type_name TEXT, visibility TEXT, is_static INTEGER, annotations TEXT,
  start_line INTEGER, end_line INTEGER, complexity INTEGER);
CREATE TABLE IF NOT EXISTS java_deps(
  analysis_id INTEGER NOT NULL, from_fqn TEXT NOT NULL, to_fqn TEXT NOT NULL,
  kind TEXT NOT NULL);             -- EXTENDS | IMPLEMENTS | FIELD | USES
CREATE TABLE IF NOT EXISTS endpoints(
  id INTEGER PRIMARY KEY AUTOINCREMENT, analysis_id INTEGER NOT NULL, http_method TEXT NOT NULL, path TEXT NOT NULL,
  controller_fqn TEXT NOT NULL, method_name TEXT NOT NULL, file_path TEXT NOT NULL, line INTEGER);
CREATE TABLE IF NOT EXISTS java_calls(
  analysis_id INTEGER NOT NULL, caller_fqn TEXT NOT NULL, caller_method TEXT NOT NULL,
  callee_fqn TEXT, callee_method TEXT NOT NULL, file_path TEXT, line INTEGER, resolved INTEGER NOT NULL);
```
(T5 ajoute aussi java_package_deps, java_cycles, duplicates, parse_errors… dans son fichier.)

## Interfaces Java partagées

### Socle (T1) — package `com.neosoft.poc.llm` et `com.neosoft.poc.common`
```java
public record ChatMessage(String role, String content) {
  public static ChatMessage system(String c); public static ChatMessage user(String c); public static ChatMessage assistant(String c); }
public record LlmCallContext(Long analysisId, String purpose) {}
public class LlmException extends RuntimeException {}               // erreur propre, message en français
public class TokenBudgetExceededException extends LlmException {}

@Service public class LlmClient {
  boolean isConfigured();                 // LLM_BASE_URL et LLM_MODEL renseignés
  String model();
  int contextTokens();                    // LLM_CONTEXT_TOKENS, défaut 32000
  String chat(List<ChatMessage> messages, LlmCallContext ctx);                       // texte libre (chat)
  <T> T chatJson(List<ChatMessage> messages, Class<T> type, LlmCallContext ctx);     // JSON validé (Jackson + Bean Validation), 1 relance avec l'erreur, sinon LlmException
  boolean embeddingsAvailable();          // EMBEDDINGS_MODEL renseigné
  float[] embed(String text, LlmCallContext ctx);
}
public final class TokenBudget {
  static int estimate(String text);                       // ceil(chars / 3), prudent
  static int estimate(List<ChatMessage> messages);
  static List<String> pack(List<String> items, int maxTokensPerChunk); // regroupe des blocs (ex. 1 par package) en lots sous le budget ; un bloc trop gros est tronqué avec la mention "[tronqué]"
  int inputBudget();                                       // contextTokens - réserve de sortie (LLM_OUTPUT_RESERVE, défaut 4000) - marge 10 %
}
@Service public class MapReduce {                         // E0-05
  <M, R> R run(List<String> chunks, Function<String, M> map, Function<List<M>, R> reduce);
}
public final class SecretMasker {                         // package com.neosoft.poc.common
  static String mask(String secret);      // "sk-live-abc123def9f2" -> "sk-****9f2" ; < 8 caractères -> "****"
  static String maskInText(String text);  // masque les valeurs après password=, secret=, token=, apikey=, Authorization: Bearer, clés AWS AKIA…, sk-…, ghp_/gho_…
}
```
Règles : aucun autre code n'appelle le modèle en HTTP. Chaque appel (réussi ou non) écrit une ligne `llm_calls`. Avant envoi : si `TokenBudget.estimate(messages) > inputBudget()` → ligne `BUDGET_EXCEEDED` + `TokenBudgetExceededException`, rien n'est envoyé. `GITHUB_TOKEN` / `LLM_API_KEY` jamais loggés.

### Pipeline (T2) — package `com.neosoft.poc.pipeline`
```java
public record AnalysisContext(long analysisId, long repoId, String repoFullName, String repoName,
                              java.nio.file.Path repoDir, String commitSha, List<String> files) {}  // files = chemins relatifs retenus ('/')
public interface AnalysisStep {          // tout bean Spring qui l'implémente est exécuté automatiquement
  String name();                         // libellé affiché, en français (ex. "Inventaire")
  int order();                           // ordre d'exécution
  void run(AnalysisContext ctx) throws Exception;
}
public class StepSkippedException extends RuntimeException {}  // étape ignorée (ex. "IA non configurée") → statut SKIPPED
```
Le pipeline exécute le clonage (order 10), puis toutes les étapes par `order` croissant. L'échec d'une étape est enregistré (FAILED + message) mais n'arrête pas les suivantes. Une analyse à la fois (exécuteur mono-thread).

Ordres réservés :
| order | étape | module |
|---|---|---|
| 10 | Clonage et filtrage | T2 |
| 100 | Inventaire (stack, dépendances, CI/CD) | T4 |
| 150 | Domaine métier (IA) | T4 |
| 200 | Parsing Java | T5 |
| 220 | Graphe, métriques, cycles, couches, duplication | T5 |
| 300 | Scan sécurité déterministe (secrets, injections, Spring Security, crypto) | T6 |
| 320 | Dépendances vulnérables (OSV.dev) | T6 |
| 400 | Résumé d'architecture (IA, map → reduce) | T7 |
| 420 | Classes importantes (IA) | T7 |
| 450 | Problèmes de conception (déterministe) + explication IA | T7 |
| 500 | Qualification des alertes de sécurité (IA) | T6 |
| 520 | Synthèse du rapport de sécurité | T6 |
| 900 | Indexation pour le chat | T8 |

Une étape IA lève `StepSkippedException("IA non configurée")` si `!llmClient.isConfigured()`. Les résultats déterministes restent toujours disponibles.

## API REST (préfixe `/api`, JSON, erreurs `{ "error": "message en français" }`)

Socle (T1) :
- `GET /api/health` → `{status:"UP", llmConfigured, model, contextTokens}`
- `GET /api/analyses/{id}/llm-calls` → `{calls:[{id,purpose,model,promptTokens,completionTokens,durationMs,status,error,createdAt}], totals:{count,promptTokens,completionTokens,durationMs}}`
- `GET /api/llm/stats` → mêmes totaux, toutes analyses confondues

Ingestion (T2) :
- `GET /api/github/me` → `{login, tokenConfigured}` ; 401 `{error}` si token invalide
- `GET /api/repos?refresh=true|false` → `[{id, fullName, name, private, defaultBranch, mainLanguage, languages, sizeKb, pushedAt, htmlUrl, description, source, latestAnalysis:{id,status,commitSha,finishedAt}|null}]`
- `POST /api/repos/{id}/analyses?force=false` → `{analysis, reused}` (réutilise si même SHA, E1-06)
- `POST /api/analyses/batch` body `{repoIds:[...]}` → `[{analysis, reused}]`
- `POST /api/repos/local` body `{name, path, branch}` → repo source LOCAL (ex. clone local de la branche `poc-security-demo`)
- `GET /api/analyses` → dernière analyse par dépôt ; `GET /api/analyses/{id}` → `{id, repoId, repoName, commitSha, branch, status, currentStep, startedAt, finishedAt, error, steps:[{step,order,status,message,startedAt,finishedAt}]}`
- `GET /api/analyses/{id}/files` → `[{path, language, sizeBytes, lines}]`
- `GET /api/analyses/{id}/file?path=...` → `{path, language, content}` (secrets masqués avec `SecretMasker.maskInText`, refus si chemin hors du dépôt)

Inventaire (T4) :
- `GET /api/analyses/{id}/inventory` → `{stack:[...], dependencies:[...], cicd:[...], profile:{summary,domain,keyFeatures,confidence,evidence,aiGenerated}|null, eol:[...]}`
- `GET /api/inventory/catalog` → `[{repoId, analysisId, name, private, domain, stack:[...], fileCount, pushedAt, riskScore}]`
- `GET /api/inventory/map` → `{nodes:[{id, type:"APP"|"TECH", label, domain, analysisId}], edges:[{from,to}]}`
- `GET /api/dashboard` → `{repoCount, analyzedCount, languages:{}, frameworks:{}, vulnerableDependencies, criticalFindings, byDomain:{}, byStack:{}, topRisks:[{analysisId, repoName, riskScore, critical, high}]}`

Java + UML (T5) :
- `GET /api/analyses/{id}/java/types?package=` ; `GET /api/analyses/{id}/java/types/{typeId}` (avec membres) ; `GET /api/analyses/{id}/java/packages`
- `GET /api/analyses/{id}/java/metrics/top?limit=10` ; `/java/cycles` ; `/java/endpoints` (`?format=csv`) ; `/java/duplicates` ; `/java/parse-errors` ; `/java/graph` (export JSON)
- `GET /api/analyses/{id}/java/endpoints/{endpointId}/call-chain` → `{endpoint, calls:[{fromFqn,fromMethod,toFqn,toMethod,filePath,line,resolved}]}`
- `GET /api/analyses/{id}/uml/class?package=&hideAccessors=true&view=summary|full` → `{mermaid, nodes:[{mermaidId, fqn, filePath, line}], truncated}`
- `GET /api/analyses/{id}/uml/package` → `{mermaid, nodes:[...], cycles:[[...]]}`
- `GET /api/analyses/{id}/uml/sequence/{endpointId}` → `{mermaid, uncertain:[...], aiFormatted:false}` (déterministe)

IA Java + qualité (T7) :
- `GET /api/analyses/{id}/architecture` → `{style, overview, modules:[{name, responsibility, sources}], flows:[{name, description, sources}], technologies:[...], attentionPoints:[{text, sources}], aiGenerated:true}` ; chaque `sources` = `[{filePath, line}]` vérifiées contre la table `files`
- `GET /api/analyses/{id}/uml/sequence/{endpointId}?ai=true` → même forme, `aiFormatted:true`, généré par l'IA à partir de la chaîne d'appels puis rendu en Mermaid côté serveur
- `GET /api/analyses/{id}/quality` → `{findings:[...], topComplex:[...]}` ; `POST /api/findings/{id}/refactoring` → `{steps, effort, diff}` (diff jamais appliqué)

Sécurité (T6) :
- `GET /api/analyses/{id}/security/report` → `{disclaimer:"Pré-audit assisté par IA — ne remplace pas un audit de sécurité professionnel.", summary, counts:{CRITICAL,HIGH,MEDIUM,LOW}, findings:[...], vulnerabilities:[...]}`
- `GET /api/analyses/{id}/security/report.md` (Markdown)
- `PATCH /api/findings/{id}` body `{status, comment}`

Chat (T8) :
- `POST /api/chat` body `{question, analysisId|null}` → `{answer, kind:"FACT"|"DEDUCTION"|"NOT_FOUND", sources:[{type:"CODE"|"FICHE"|"FINDING", label, analysisId, filePath, line}], durationMs}`
- `GET /api/chat/suggestions?analysisId=` → `[question, ...]` (4 à 6)

Rapport complet (T10) : `GET /api/analyses/{id}/report.md`.

## Façon de travailler (Gitflow)
- Chaque tâche travaille dans **son worktree**, sur sa branche `feature/*` issue de `develop`, et commite là (messages `E<epic>-<n>: ...` en français ou anglais, terminés par la ligne `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`).
- Pas de merge, pas de push, pas de changement de branche : l'orchestrateur fusionne après revue.
- Ne pas toucher aux fichiers d'un autre module, ni à `pom.xml`, `CLAUDE.md`, `BACKLOG.md`.
