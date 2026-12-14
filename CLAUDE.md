# CLAUDE.md — NeoAnalyzer : intelligence du code et du patrimoine IT

## Projet

NeoAnalyzer se branche sur des dépôts GitHub pour :
- **003** inventorier les dépôts (stacks, dépendances, domaine métier) ;
- **001** expliquer l'architecture d'une application Java, générer ses diagrammes UML, signaler les problèmes de conception ;
- **005** produire un pré-audit de sécurité priorisé ;
- répondre à des questions via un chatbot **sourcé**.

Sources de référence :
- `BACKLOG.md` : vision, périmètre, user stories (IDs `E<epic>-<n>`), plan de sprints, critères de succès. **Lire la story concernée avant de coder.**
- `catalogue_idees_applications_IA.docx` : catalogue d'idées d'origine.

Langue : documentation, UI, messages et commentaires en **français**. Code (noms de variables, fonctions) en anglais.

## Stack (validée le 7 décembre 2026 — mettre à jour ici si elle change)

- Backend : **Java 21+ (JDK 22 sur le poste) + Spring Boot 4.2**, build **Maven Wrapper** (`backend/mvnw`, pas de Maven installé). Un seul module, un package par fonctionnalité sous `com.neosoft.neoanalyzer`.
- Schémas des sorties IA : records Java + Jackson + Bean Validation (Jakarta).
- Parsing Java : **JavaParser** (+ symbol solver pour les chaînes d'appels).
- Stockage : SQLite (`sqlite-jdbc` + `JdbcTemplate`, FTS5 pour la recherche du chat) + clones locaux dans `workspace/` (ignoré par git), clonage via JGit.
- HTTP sortant (GitHub, LLM, OSV.dev) : `RestClient` de Spring.
- Front : **Angular** (standalone components) dans `frontend/`, diagrammes **Mermaid.js** (+ `svg-pan-zoom`), coloration avec highlight.js. En dev : `ng serve` avec proxy vers le backend ; pour la démo : build copié dans les ressources statiques de Spring Boot.
- LLM : **Qwen hébergé par Neosoft** : modèle `Qwen3.8-27B-FP8`, id API `standard`, endpoint compatible API OpenAI avec JSON mode (vérifié le 8 décembre 2026, story E0-01). Fenêtre de contexte, quotas et conservation du code : à confirmer.
- Vulnérabilités des dépendances : API publique OSV.dev.
- Tests : JUnit 5 (modèle simulé par `MockRestServiceServer`) ; Angular : tests unitaires par défaut du CLI.

## Commandes

- Backend : `cd backend && ./mvnw spring-boot:run` (port 8080) ; tests : `./mvnw test`.
- Front : `cd frontend && npm install && npm start` (port 4200, proxy `/api` → 8080).
- Démo (un seul serveur) : `cd frontend && npm ci && npx ng build`, puis `cd backend && ./mvnw spring-boot:run` → http://localhost:8080 (front lu dans `frontend/dist/frontend/browser/`). `NEOANALYZER_DEMO_MODE=true` dans `.env` active la bascule du chat sur `demo/chat-answers.json` après `NEOANALYZER_CHAT_TIMEOUT_SECONDS` (défaut 20) ; `NEOANALYZER_DEMO_RECORD=true` enregistre les réponses.
- Préparer les analyses de démo : `mkdir -p data` (à la racine : SQLite ne crée pas le dossier), puis `cd backend && ./mvnw -q spring-boot:run -Dspring-boot.run.arguments=--neoanalyzer.task=prepare-demo` (clones `ecommerce` et `bankflow` sur `poc-security-demo` sous `NEOANALYZER_GT_DIR`, défaut `../workspace/gt` ; port 8080 libre).
- Banc d'évaluation (S1–S6) : même commande avec `--neoanalyzer.task=bench` → `eval/results/bench-AAAA-MM-JJ.md`.
- Tests sur dépôts réels (si `workspace/gt` existe) : `./mvnw test` ; régénérer `eval/results/` : `./mvnw test -Deval.write=true` ; OSV réel : `-Dosv.live=true`.

## Configuration

Tout passe par `.env` (modèle dans `.env.example`, jamais de valeur réelle commitée) :
- `GITHUB_TOKEN`
- `GITLAB_URL`, `GITLAB_TOKEN` (facultatifs) ; ces valeurs sont aussi modifiables dans l'onglet Paramètres (E11-01)
- `LLM_BASE_URL`, `LLM_API_KEY`, `LLM_MODEL`, `LLM_CONTEXT_TOKENS`
- `EMBEDDINGS_MODEL` (si disponible)

## Règles d'architecture (non négociables)

1. **Analyse déterministe d'abord, IA ensuite.** La structure (classes, dépendances, endpoints, métriques, diagrammes de classes et de packages) vient du parsing, jamais de l'IA. L'IA interprète, explique, priorise et met en forme.
2. **Tout appel au modèle passe par le client LLM unique** (E0-03). Aucun appel HTTP direct au modèle ailleurs dans le code. Le modèle doit rester interchangeable par configuration.
3. **Toute sortie IA est validée par un schéma** (record Java + Bean Validation), avec une relance en cas d'échec, puis une erreur propre. L'UI ne reçoit jamais du texte brut non validé quand une structure est attendue.
4. **Respect du budget de tokens.** On compte avant d'envoyer, et on ne dépasse jamais `LLM_CONTEXT_TOKENS`. Les gros dépôts sont découpés par package (map → reduce). Ne jamais supposer que tout le dépôt tient dans le prompt.
5. **Traçabilité.** Chaque appel IA est journalisé (modèle, tokens, durée, analyse liée). Chaque analyse enregistre le SHA du commit analysé.
6. **Toujours sourcer.** Chaque affirmation, constat ou réponse du chat renvoie à un fichier et une ligne, ou à une fiche. On distingue « fait » et « déduit par l'IA ». Si rien n'est trouvé, le dire au lieu d'inventer.
7. **Les questions factuelles** (listes, comptes, « quels projets utilisent X ») sont répondues depuis la base, pas par le modèle.

## Sécurité et confidentialité

- **Secrets détectés toujours masqués** (`sk-****9f2`) dans l'UI, les logs, les rapports et les prompts de debug.
- `GITHUB_TOKEN`, `GITLAB_TOKEN` et `LLM_API_KEY` ne sont jamais loggés ni affichés.
- Seuls nom et version des dépendances partent vers OSV.dev, jamais de code.
- Données autorisées : **uniquement les dépôts du compte `AnthonyPereira`** (et, sur GitLab, les projets dont l'utilisateur est propriétaire). N'ajouter aucun dépôt d'un collègue ou de Neosoft sans accord explicite de l'utilisateur.
- Les vulnérabilités de démo sont plantées **uniquement** sur la branche `poc-security-demo` de `bankflow` (E9-02). Ne jamais les fusionner, ni pousser sur `main`.
- Les refactorisations et correctifs sont **proposés** (diff), jamais appliqués automatiquement aux dépôts analysés.
- Tout rapport de sécurité affiche : *« Pré-audit assisté par IA — ne remplace pas un audit de sécurité professionnel. »*

## Données de test

| Dépôt | Usage |
|---|---|
| `ecommerce` (Java ~178 Ko + Angular) | Cible principale 001, tient presque d'un bloc |
| `bankflow` (Java ~810 Ko + Angular) | Cible principale 005, test du découpage |
| `analyse-parts` (Java ~763 Ko) | Robustesse sur gros dépôt |
| Autres dépôts du compte (C, C++, C#, PHP, Python, Shell, Unity) | Diversité de stacks pour 003 |

Seul le Java est analysé en profondeur. Les autres langages sont limités à l'inventaire.

## Gestion des branches (Gitflow Atlassian — validé le 7 décembre 2026)

- `main` : versions livrées uniquement (fusion depuis `release/*` ou `hotfix/*`, avec tag `vX.Y.Z`).
- `develop` : branche d'intégration. **Aucun commit direct**, uniquement des fusions de branches de travail.
- `feature/<ID>-<sujet>` (ex. `feature/E3-01-parse-java`) : **toujours créée depuis `develop`**, une fonctionnalité par branche, fusionnée dans `develop` avec `git merge --no-ff`.
- `release/<version>` : créée depuis `develop` pour stabiliser une démo, fusionnée dans `main` **et** `develop`.
- `hotfix/<sujet>` : créée depuis `main`, fusionnée dans `main` **et** `develop`.
- **Revue obligatoire avant chaque fusion dans `develop`** : lancer le skill / agent `review-de-code` sur le diff `develop...feature/<branche>`. Pas de fusion si le verdict est bloquant : corriger sur la branche, puis relancer la revue.
- Exception : `poc-security-demo` (failles plantées, E9-02) vit à part, n'est jamais fusionnée dans `develop` ni `main`.
- Aucun push sans demande explicite de l'utilisateur.

## Façon de travailler

- Une story à la fois, citée par son ID dans les commits (`E3-01: parse Java classes`), sur une branche `feature/*` issue de `develop`.
- Respecter la Definition of Done (`BACKLOG.md` §9) : vérification sur un dépôt réel, schémas validés, sources affichées, aucun secret, tokens tracés, README à jour.
- Garder le code simple : c'est un prototype. Pas d'abstraction tant qu'il n'y a pas un deuxième cas d'usage réel.
- Hors périmètre (ne pas implémenter sans demande) : Bitbucket, Jira/Confluence, DAST, multi-utilisateur, application automatique de correctifs.
- Questions encore ouvertes sur Qwen (fenêtre de contexte, quotas, conservation du code) : voir `BACKLOG.md` §8. Ne pas présumer des réponses. Garder ces valeurs configurables.
