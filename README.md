# NeoAnalyzer : intelligence du code et du patrimoine IT

NeoAnalyzer se branche sur des dépôts GitHub pour inventorier les applications, expliquer l'architecture d'une
application Java et produire un pré-audit de sécurité priorisé.
L'analyse (structure, métriques, diagrammes, détection) est déterministe ; l'IA (Qwen, endpoint compatible OpenAI) interprète et explique.
Toute affirmation renvoie à un fichier et une ligne ; les secrets détectés sont toujours masqués.

Backend Spring Boot 4.2 (Java 21, SQLite, JavaParser, JGit), front Angular 22 avec Mermaid.js.

## Fonctionnalités

| Idée | Contenu |
|---|---|
| 003 Patrimoine | Liste des dépôts, inventaire (langages, frameworks, build, CI/CD, dépendances, fin de vie), domaine métier et résumé détaillé de chaque application (IA), catalogue, carte, tableau de bord |
| 001 Architecture Java | Parsing (types, membres, appels, endpoints), métriques, cycles, duplication ; diagrammes de classes, de packages et de séquence (Mermaid) ; résumé d'architecture et classes importantes (IA) ; problèmes de conception avec diff de refactorisation proposé (jamais appliqué) |
| 005 Sécurité | Scan déterministe (secrets, injections, Spring Security, crypto, CORS, logs sensibles), dépendances vulnérables via OSV.dev (nom et version uniquement), qualification IA des alertes, rapport JSON et Markdown, suivi du statut des constats. Bandeau : « Pré-audit assisté par IA — ne remplace pas un audit de sécurité professionnel. » |
| Chat | Questions sur le code et le patrimoine, réponses sourcées (fait / déduction / non trouvé) ; les questions sur le patrimoine s'appuient sur l'inventaire |

Contrats techniques et état réel du code : `docs/architecture.md`. Démo : `docs/demo-scenario.md`. Résultats : `docs/rapport-resultats.md`.

## Prérequis

- Java 21 ou plus
- Node 22 ou plus
- git

## Configuration

```bash
cp .env.example .env
```

Variables du fichier `.env` (jamais commité, aucune valeur réelle dans `.env.example`) :

| Variable | Rôle |
|---|---|
| `GITHUB_TOKEN` | jeton d'accès GitHub (sans lui, seuls les dépôts publics sont visibles) |
| `GITHUB_USER` | compte analysé (seul `AnthonyPereira` est accepté) |
| `GITLAB_URL` | instance GitLab, en `https://` (défaut `https://gitlab.com`) |
| `GITLAB_TOKEN` | jeton GitLab (`read_api` et `read_repository`) ; seuls les projets dont vous êtes propriétaire sont listés |
| `LLM_BASE_URL` | URL de base de l'API compatible OpenAI (ex. `https://hote/v1`) |
| `LLM_API_KEY` | clé de l'API (laisser vide si inutile) |
| `LLM_MODEL` | nom du modèle |
| `LLM_CONTEXT_TOKENS` | taille de contexte du modèle (défaut 32000) |
| `LLM_OUTPUT_RESERVE` | tokens réservés à la réponse (défaut 4000) |
| `LLM_JSON_MODE` | `false` si l'endpoint refuse `response_format` ; le JSON reste validé côté serveur (défaut `true`) |
| `LLM_TIMEOUT_SECONDS` | délai d'attente d'un appel au modèle (défaut 60) |
| `EMBEDDINGS_MODEL` | modèle d'embeddings, si disponible |
| `NEOANALYZER_WORKSPACE_DIR` | dossier des clones locaux (défaut `../workspace`) |
| `NEOANALYZER_DATA_DIR` | dossier de la base SQLite (défaut `../data`) |
| `NEOANALYZER_ENV_FILE` | chemin du fichier `.env` lu et réécrit par l'onglet Paramètres (défaut `../.env`) |
| `NEOANALYZER_EXCLUDES` | motifs de fichiers exclus du scan, séparés par des virgules (défaut vide) |
| `NEOANALYZER_DUP_MIN_LINES` | nombre minimal de lignes pour détecter une duplication (défaut 8) |
| `NEOANALYZER_MAX_QUALITY_AI` | nombre maximal de constats de qualité qualifiés par l'IA (défaut 20) |
| `NEOANALYZER_MAX_QUALIFY` | nombre maximal d'alertes sécurité qualifiées par l'IA (défaut 40) |
| `NEOANALYZER_DEMO_MODE` | `true` pour le mode démo (défaut `false`, voir ci-dessous) |
| `NEOANALYZER_CHAT_TIMEOUT_SECONDS` | en mode démo, délai configurable avant bascule sur une réponse enregistrée (défaut 20 s) |
| `NEOANALYZER_DEMO_RECORD` | `true` pour enregistrer les réponses du chat (défaut `false`) |
| `NEOANALYZER_DEMO_FILE` | fichier des réponses enregistrées (défaut `../demo/chat-answers.json`) |
| `NEOANALYZER_GT_DIR` | clones de référence pour `prepare-demo` (défaut `../workspace/gt`) |
| `NEOANALYZER_EVAL_DIR` | dossier de sortie du banc (défaut `../eval`) |

Les variables GitHub, GitLab et modèle se modifient aussi dans l'onglet **Paramètres** de l'application : le `.env` est réécrit, les valeurs sont appliquées sans redémarrage et les analyses peuvent être lancées à l'enregistrement. Les jetons et la clé ne sont jamais renvoyés au navigateur.

La liste des dépôts est resynchronisée avec les comptes à l'ouverture de la page « Dépôts » puis chaque minute. Un dépôt disparu du compte est masqué ; ses analyses sont conservées et réapparaissent avec lui.

L'API n'a pas d'authentification : elle n'écoute que sur `127.0.0.1`.

Sans `LLM_BASE_URL` et `LLM_MODEL`, l'IA est désactivée : les analyses déterministes restent disponibles, les étapes IA sont marquées ignorées.

## Lancement en développement

Backend (http://localhost:8080, santé : `/api/health`) :

```bash
cd backend && ./mvnw spring-boot:run
```

Front (http://localhost:4200) :

```bash
cd frontend && npm install && npm start
```

## Lancement en démo

Le front compilé est servi par Spring Boot, sur un seul port :

```bash
cd frontend && npm ci && npx ng build
cd ../backend && ./mvnw spring-boot:run
```

Ouvrir http://localhost:8080. Avec `NEOANALYZER_DEMO_MODE=true` dans `.env`, les analyses sont pré-calculées ; seul le chat est en direct et bascule sur
une réponse enregistrée (`demo/chat-answers.json`) si le modèle ne répond pas dans `NEOANALYZER_CHAT_TIMEOUT_SECONDS` secondes (défaut 20).
`demo/chat-answers.json` est livré vide : l'alimenter avec Qwen la veille, en lançant avec `NEOANALYZER_DEMO_RECORD=true`.

## Préparer les analyses de démo

Avant une démo (de préférence la veille), analyser les dépôts de démo et mettre les résultats en cache :

```bash
mkdir -p data
cd backend && ./mvnw -q spring-boot:run -Dspring-boot.run.arguments=--neoanalyzer.task=prepare-demo
```

Prérequis : dossier `data/` à la racine, port 8080 libre, clones sous `NEOANALYZER_GT_DIR` (`ecommerce` et `bankflow` sur la branche `poc-security-demo`). `AnthonyPereira/bankflow` est ajouté si l'API GitHub répond.

La branche `poc-security-demo` de `bankflow` (failles plantées) reste locale ; voir `eval/README.md` pour l'analyser via `POST /api/repos/local`.
Le rapport complet d'une analyse est disponible via `GET /api/analyses/{id}/report.md`.

## Banc d'évaluation

```bash
cd backend && ./mvnw -q spring-boot:run -Dspring-boot.run.arguments=--neoanalyzer.task=bench
```

Produit `eval/results/bench-AAAA-MM-JJ.md`. Vérité terrain et failles plantées : `eval/README.md`.

## Tests

```bash
cd backend && ./mvnw test
```

Les tests sur dépôts réels (vérité terrain, scan des failles plantées, récupération du chat) ne s'exécutent que si `workspace/gt` existe.
Pour régénérer les fichiers de `eval/results/` : `./mvnw test -Deval.write=true`.

## Façon de travailler

Gitflow (branches `feature/*` issues de `develop`), stories citées dans les commits, règles d'architecture : voir `CLAUDE.md`.

## Arborescence

```
backend/            Spring Boot (com.neosoft.neoanalyzer : chat, github, ingest, inventory, javaai, javaanalysis, llm, pipeline, quality, security, web, uml)
frontend/           Angular 22 (pages : tableau de bord, dépôts, catalogue, carte, fiche application ; panneau de chat)
eval/               vérité terrain, failles plantées, résultats mesurés
docs/               architecture, scénario de démo, présentation, rapport de résultats, check-list sécurité
demo/               réponses enregistrées du chat (mode démo)
workspace/          clones locaux (ignoré par git)
BACKLOG.md          vision, user stories, plan
CLAUDE.md           règles du projet
```

## Limites connues

- Seul le Java est analysé en profondeur ; les autres langages se limitent à l'inventaire.
- Qwen est branché : les mesures dépendant du modèle sont dans `docs/rapport-resultats.md` et `eval/results/bench-2026-12-08.md`.
- Sans modèle, le chat répond depuis la recherche plein texte : hit@8 12/18, et il ne sait pas répondre « non trouvé ».
- Sans `GITHUB_TOKEN`, seuls les dépôts publics sont visibles.
- Les diffs de refactorisation sont proposés, jamais appliqués ; ils sont générés sur un extrait de fichier (lignes à vérifier).
- « Pré-audit assisté par IA — ne remplace pas un audit de sécurité professionnel. »
