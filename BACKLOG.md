# Backlog NeoAnalyzer — Plateforme d'intelligence du code et du patrimoine IT

> Idées sources : **001 AI Code Analyzer** + **003 AI IT Portfolio Analyzer** + **005 AI Application Security Auditor**
> (regroupements A et C du *Catalogue d'idées v1.0*)
> Rédigé du point de vue du Product Owner — version 1.0 — 7 décembre 2026

---

## 1. Vision produit

**Pour** les équipes techniques de Neosoft (architectes, tech leads, développeurs, responsables sécurité)
**qui** doivent comprendre rapidement des applications existantes, peu documentées ou réparties sur de nombreux dépôts,
**la plateforme** est un outil d'analyse assisté par IA
**qui** se branche sur des dépôts GitHub, cartographie le patrimoine, explique l'architecture d'une application, génère ses diagrammes UML et signale les risques de qualité et de sécurité, **en citant toujours le code source**.
**Contrairement à** un outil d'analyse statique seul, elle **explique** et **priorise** en langage naturel ; **contrairement à** un chatbot généraliste, chaque affirmation est **reliée à un fichier et une ligne**.

### Objectif de NeoAnalyzer

Démontrer en présentation, sur des dépôts réels, que le modèle **Qwen hébergé par Neosoft** permet de :
1. inventorier un ensemble de dépôts et en déduire stacks et domaines métier (003) ;
2. reconstituer l'architecture d'une application et produire des diagrammes UML exploitables (001) ;
3. produire un premier rapport de sécurité priorisé et sourcé (005) ;
4. répondre à des questions sur le code via un chatbot qui cite ses sources.

### Critères de succès de NeoAnalyzer (mesurables)

| # | Critère | Cible |
|---|---|---|
| S1 | Inventaire de tous les dépôts du compte de test, sans intervention manuelle | 100 % des dépôts listés, stack principale correcte ≥ 90 % |
| S2 | Diagramme de classes de `ecommerce` jugé fidèle par le développeur du projet | ≥ 80 % des classes/relations correctes, 0 classe inventée |
| S3 | Constats de sécurité sur `bankflow` | ≥ 70 % de vrais positifs après revue humaine, chaque constat avec fichier + ligne |
| S4 | Réponses du chatbot sur un jeu de 20 questions de référence | ≥ 15/20 correctes et sourcées |
| S5 | Temps d'analyse complet d'un dépôt de taille moyenne (`ecommerce`) | < 10 min |
| S6 | Coût / volume de tokens par analyse | mesuré et affiché (pas de cible, on veut le chiffre) |
| S7 | Démo de bout en bout jouable sans incident | 3 répétitions réussies |

---

## 2. Périmètre

### Dans le périmètre
- Connexion **GitHub** uniquement (token personnel), dépôts publics et privés de l'auteur.
- Langage analysé en profondeur : **Java** (Spring). Inventaire seul pour les autres langages.
- LLM : **Qwen via l'endpoint Neosoft** (supposé compatible API OpenAI — à confirmer, cf. §8).
- Analyse statique **déterministe d'abord**, IA ensuite pour interpréter, expliquer et prioriser.
- Interface web simple, mono-utilisateur, exécution locale.

### Hors périmètre (reporté)
- GitLab / Bitbucket, Jira / Confluence.
- Application automatique de refactorisations ou de correctifs (propositions seulement).
- Tests dynamiques (DAST) — uniquement sur environnements autorisés, donc exclus de NeoAnalyzer.
- Multi-utilisateur, gestion des droits, multi-organisation.
- Analyse fine des contributions entre plusieurs personnes (données insuffisantes tant que seuls mes dépôts sont utilisés — cf. risque R5).
- Création de tickets de remédiation.

---

## 3. Jeu de données

Données = **mes propres dépôts GitHub** (compte `AnthonyPereira`). D'autres dépôts (collègues, Neosoft) seront ajoutés plus tard, **après accord explicite**.

| Dépôt | Visibilité | Contenu | Rôle dans le projet |
|---|---|---|---|
| `ecommerce` | public | Java ~178 Ko + Angular | **Cible principale 001** (tient dans une fenêtre de contexte raisonnable) |
| `bankflow` | public | Java ~810 Ko + Angular, Docker, SQL | **Cible principale 005** + test de découpage des gros dépôts pour 001 |
| `analyse-parts` | public | Java ~763 Ko + Angular, Docker, SQL | Second gros dépôt Java, validation de la robustesse |
| `Bomberman`, `Tetris`, `labyrinthe`, `leekwars`, `Siam`, `ssh_unix_C`, `ProjetUnity`, `ProjetMobilite`, `Projets`, `deploy-platform` | mixte | C, C++, C#, PHP, Python, Shell, Unity | **Diversité de stacks pour 003** (inventaire, domaines) |

> ⚠️ Les dépôts privés sont les miens : leur envoi au Qwen Neosoft est un choix personnel. Ne pas les afficher en présentation sans les avoir relus.

---

## 4. Personas

| Persona | Besoin principal | Idée |
|---|---|---|
| **Léa, architecte / tech lead** | Comprendre une application inconnue en une heure au lieu d'une semaine | 001 |
| **Karim, développeur** arrivant sur un projet | Savoir où se trouve la logique métier et quoi refactoriser | 001 |
| **Sophie, responsable sécurité / DevSecOps** | Une première évaluation des risques, priorisée et vérifiable | 005 |
| **Marc, DSI / manager technique** | Une vue d'ensemble : quelles applis, quelles stacks, quels risques | 003 |
| **Présentateur** (moi) | Une démo fluide, reproductible, impressionnante | transverse |

---

## 5. Architecture proposée (pour éclairer les enablers)

```
 GitHub API ──► Ingestion ──► Stockage local (clone + SQLite)
                                   │
              ┌────────────────────┼──────────────────────┐
              ▼                    ▼                      ▼
   Inventaire (003)     Analyse déterministe     Scan sécurité déterministe
   langages, deps,      parsing Java (AST),      secrets, patterns, deps
   CI/CD, README        graphe dépendances,      vulnérables (OSV.dev)
              │         métriques, cycles                 │
              └────────────┬───────┴──────────────┬───────┘
                           ▼                      ▼
                 Couche IA (Qwen Neosoft) : résumés, UML, explications,
                 priorisation, chatbot RAG — sortie JSON validée
                           │
                           ▼
           API backend ──► UI web (dashboard, diagrammes Mermaid, rapports, chat)
```

Stack **validée le 7 décembre 2026** : backend **Java 21 + Spring Boot 4.2** (Maven Wrapper), **JavaParser** pour le parsing, **SQLite** (FTS5 pour la recherche), JGit pour le clonage, front **Angular + Mermaid.js**, recherche plein texte seule (aucun modèle d'embeddings sur l'endpoint Neosoft, cf. §8). Détail et commandes : `CLAUDE.md`.

---

## 6. Backlog

Légende — Priorité **MoSCoW** : **M** Must · **S** Should · **C** Could · **W** Won't (pour cette version)
Estimation en **points** (Fibonacci). Une story = une valeur démontrable.

### EPIC 0 — Socle technique et cadrage *(enablers)*

| ID | Story | Prio | Pts |
|---|---|---|---|
| E0-01 | Cadrage Qwen | M | 2 |
| E0-02 | Squelette applicatif | M | 3 |
| E0-03 | Client LLM générique | M | 5 |
| E0-04 | Sorties structurées fiables | M | 5 |
| E0-05 | Budget de tokens et découpage | M | 5 |
| E0-06 | Journal des appels IA | M | 3 |
| E0-07 | Gestion des secrets de configuration | M | 1 |

**E0-01 — Cadrage Qwen.** *En tant qu'équipe, je veux connaître précisément le modèle Qwen disponible, afin de dimensionner les traitements.*
- Modèle exact, version, taille de fenêtre de contexte, débit et limites d'appels documentés.
- Compatibilité API OpenAI, support du *function calling* / JSON mode, disponibilité d'un modèle d'embeddings vérifiés.
- Règles Neosoft sur l'envoi de code (publics / privés) confirmées par écrit.
- Un appel de test réussi depuis le poste de dev.

**E0-02 — Squelette applicatif.** *En tant que développeur, je veux un projet initialisé (backend Spring Boot, front Angular, base SQLite, lancement en une commande), afin de livrer dès le Sprint 1.*
- `README` avec lancement en une commande ; config via `.env` (exemple fourni, aucun secret commité).
- Endpoint `/health` OK ; front affiche une page d'accueil.

**E0-03 — Client LLM générique.** *En tant que développeur, je veux un client unique pour appeler Qwen, afin de changer de modèle sans toucher au métier.*
- URL, modèle, clé configurables ; timeout, 3 reprises avec backoff, gestion des erreurs de quota.
- Possibilité de basculer sur un autre fournisseur compatible OpenAI par configuration.

**E0-04 — Sorties structurées fiables.** *En tant que développeur, je veux que les réponses du modèle soient validées contre un schéma, afin que l'UI ne casse jamais.*
- Schémas (records Java + Bean Validation) par type de réponse.
- Réponse invalide → une relance avec le message d'erreur → sinon erreur propre affichée.
- Taux de réponses valides mesuré (cible ≥ 95 %).

**E0-05 — Budget de tokens et découpage.** *En tant que système, je veux découper un dépôt trop gros pour la fenêtre de Qwen, afin d'analyser aussi `bankflow` et `analyse-parts`.*
- Comptage de tokens avant envoi ; découpage par package / module.
- Stratégie map → reduce : résumé par package, puis synthèse globale.
- Aucun appel ne dépasse la fenêtre de contexte configurée.

**E0-06 — Journal des appels IA.** *En tant que PO, je veux tracer chaque appel (prompt, tokens, durée, modèle), afin de mesurer coûts et performances (critère S6).*
- Stockage en base ; vue récapitulative par analyse (nb d'appels, tokens, durée totale).

**E0-07 — Gestion des secrets de configuration.** Token GitHub et clé Qwen uniquement en variables d'environnement, jamais loggés, `.gitignore` à jour.

---

### EPIC 1 — Connexion GitHub et ingestion *(commun 001 / 003 / 005)*

| ID | Story | Prio | Pts |
|---|---|---|---|
| E1-01 | Connecter un compte GitHub | M | 2 |
| E1-02 | Lister et sélectionner les dépôts | M | 3 |
| E1-03 | Récupérer le code d'un dépôt | M | 3 |
| E1-04 | Filtrer les fichiers non pertinents | M | 2 |
| E1-05 | Suivre l'avancement d'une analyse | S | 3 |
| E1-06 | Ré-analyser un dépôt modifié | C | 3 |

**E1-01 — Connecter un compte GitHub.** *En tant qu'utilisateur, je veux fournir un token GitHub, afin que l'outil accède à mes dépôts.*
- Token validé (login affiché) ; message clair si token invalide ou droits insuffisants.

**E1-02 — Lister et sélectionner les dépôts.** *En tant que Marc (DSI), je veux voir tous les dépôts accessibles et choisir ceux à analyser.*
- Nom, visibilité, langage principal, taille, date de mise à jour affichés.
- Sélection multiple ; badge « privé » visible.

**E1-03 — Récupérer le code d'un dépôt.** *En tant que système, je veux cloner (shallow) la branche par défaut, afin d'analyser le code localement.*
- Commit SHA analysé enregistré (traçabilité) ; dépôts > 50 Mo refusés avec message.

**E1-04 — Filtrer les fichiers non pertinents.** Exclusion de `node_modules`, `target`, `dist`, binaires, images, fichiers générés, *lockfiles* (gardés pour les dépendances seulement). Liste d'exclusion configurable.

**E1-05 — Suivre l'avancement.** *En tant qu'utilisateur, je veux voir l'étape en cours et la progression, afin de savoir quand l'analyse sera prête.* Étapes : clonage → inventaire → parsing → IA → terminé ; erreurs affichées par étape.

**E1-06 — Ré-analyser un dépôt modifié.** Si le SHA a changé, proposer une ré-analyse ; sinon réutiliser le résultat (cache).

---

### EPIC 2 — Inventaire et cartographie du patrimoine *(003)*

| ID | Story | Prio | Pts |
|---|---|---|---|
| E2-01 | Détecter les langages et frameworks | M | 3 |
| E2-02 | Extraire les dépendances et versions | M | 5 |
| E2-03 | Détecter CI/CD et déploiement | S | 2 |
| E2-04 | Déduire le domaine métier d'un dépôt | M | 3 |
| E2-05 | Catalogue des applications | M | 3 |
| E2-06 | Carte du patrimoine | S | 5 |
| E2-07 | Détecter les technologies obsolètes | S | 3 |
| E2-08 | Historique des contributions | C | 3 |
| E2-09 | Indicateur de concentration de connaissance | W | — |
| E2-10 | Résumé de chaque application fait par IA | M | 2 |

**E2-01 — Langages et frameworks.** *En tant que Marc, je veux connaître la stack de chaque dépôt.*
- Langages (API GitHub) + frameworks détectés de façon déterministe (`pom.xml`, `build.gradle`, `package.json`, `requirements.txt`, `*.csproj`, `composer.json`, `CMakeLists.txt`…) : Spring Boot, Angular, Unity, etc.
- Version Java / Node / Spring détectée quand elle est déclarée.

**E2-02 — Dépendances et versions.** *En tant que Sophie, je veux la liste des dépendances directes de chaque dépôt avec leur version, afin de préparer l'analyse de vulnérabilités (E5).*
- Maven et npm obligatoires ; autres écosystèmes en *best effort*.
- Dépendances transitives : Could (via `mvn dependency:tree` / lockfile si présent).

**E2-03 — CI/CD et déploiement.** Détection de `Dockerfile`, `docker-compose`, `.github/workflows`, scripts shell de déploiement ; affichés sur la fiche.

**E2-04 — Domaine métier.** *En tant que Marc, je veux une description fonctionnelle de chaque dépôt, même sans README.*
- L'IA reçoit README + arborescence + noms des classes/entités principales, et renvoie : résumé (≤ 3 phrases), domaine (ex. « banque », « e-commerce », « jeu »), fonctionnalités clés, niveau de confiance.
- Mention explicite « déduit par l'IA » et éléments ayant servi à la déduction.

**E2-05 — Catalogue des applications.** Tableau filtrable : nom, domaine, stack, nb de fichiers, dernière activité, score de risque (alimenté par E5), lien vers la fiche détaillée.

**E2-06 — Carte du patrimoine.** *En tant que Marc, je veux une vue graphique de mes applications regroupées par domaine et par stack.*
- Graphe ou *treemap* : applications ↔ technologies partagées (ex. qui utilise Spring Boot, Angular, PostgreSQL).
- Clic sur un nœud → fiche de l'application.

**E2-07 — Technologies obsolètes.** Signaler les versions en fin de support (Java, Spring Boot, Angular, Node) via une table de référence (endoflife.date). Source et date de vérification affichées.

**E2-08 — Historique des contributions.** Contributeurs et nombre de commits par dépôt / par dossier. ⚠️ Données limitées (un seul contributeur) — à valoriser quand d'autres dépôts seront autorisés. Ne jamais présenter comme une mesure de performance individuelle.

**E2-09 — Concentration de connaissance.** *Won't* pour cette version : sans données multi-contributeurs, la fonctionnalité serait vide. Réévaluer après accord pour d'autres dépôts.

**E2-10 — Résumé de chaque application par IA.** *En tant que Marc, je veux un résumé détaillé de chaque dépôt, rédigé par l'IA, afin de comprendre l'application sans ouvrir le code.*
- Apport par rapport à E2-04 : E2-04 donne une fiche courte (résumé ≤ 3 phrases, domaine, fonctionnalités clés). E2-10 l'étend en un résumé détaillé (1 à 2 paragraphes, ≤ 200 mots) : finalité, utilisateurs visés, fonctionnalités principales, grandes briques techniques. Même appel IA (`REPO_PROFILE`) enrichi d'un champ, pas de deuxième appel ni de deuxième schéma.
- Tous les dépôts analysés, Java ou non (pour les dépôts non Java : README + arborescence + manifestes uniquement).
- Le résumé d'architecture Java (E3-06) reste distinct (vue technique) : E2-10 ne le recalcule pas, la fiche renvoie vers lui quand il existe.
- Affiché sur la fiche du dépôt et en aperçu dans le catalogue (E2-05), avec la mention « déduit par l'IA », les éléments sources et le SHA du commit analysé.
- Si rien n'est déductible (dépôt sans README ni code exploitable), afficher « indéterminé » au lieu d'inventer.

---

### EPIC 3 — Analyse et compréhension du code *(001)*

| ID | Story | Prio | Pts |
|---|---|---|---|
| E3-01 | Parser le code Java | M | 8 |
| E3-02 | Graphe de dépendances entre packages | M | 5 |
| E3-03 | Métriques de complexité | M | 3 |
| E3-04 | Détecter les dépendances circulaires | S | 3 |
| E3-05 | Détecter le code dupliqué | C | 5 |
| E3-06 | Résumé d'architecture par l'IA | M | 5 |
| E3-07 | Identifier les couches et points d'entrée | M | 3 |
| E3-08 | Explorer le code depuis l'UI | S | 3 |

**E3-01 — Parser le code Java.** *En tant que système, je veux extraire classes, interfaces, enums, méthodes, champs, annotations, héritages et imports, afin d'avoir une base factuelle avant l'IA.*
- Chaque élément est stocké avec fichier + ligne de début/fin.
- 100 % des fichiers `.java` de `ecommerce` parsés sans erreur (erreurs listées sinon).

**E3-02 — Graphe de dépendances.** Graphe classe → classe et package → package construit à partir des imports, de l'héritage et des types utilisés. Exportable en JSON.

**E3-03 — Métriques.** Par classe : nb de lignes, nb de méthodes, complexité cyclomatique, couplage entrant/sortant. Top 10 des classes les plus complexes affiché.

**E3-04 — Cycles.** Détection des cycles entre packages et entre classes ; affichés avec le chemin complet.

**E3-05 — Duplication.** Détection de blocs dupliqués (≥ N lignes, seuil configurable) avec localisation.

**E3-06 — Résumé d'architecture.** *En tant que Léa, je veux une explication en français de l'architecture de l'application, afin de la comprendre sans lire tout le code.*
- Entrée de l'IA : structure extraite (E3-01/02/03) + extraits ciblés, **pas** le code brut entier.
- Sortie : style d'architecture (ex. couches Spring MVC), modules et responsabilités, flux principaux, technologies, points d'attention.
- Chaque affirmation renvoie à au moins un fichier source cliquable.
- Fonctionne aussi sur `bankflow` grâce au découpage (E0-05).

**E3-07 — Couches et points d'entrée.** Identification des controllers / endpoints REST (verbe + URL), services, repositories, entités JPA, configuration. Liste des endpoints exportable.

**E3-08 — Explorer le code.** Arborescence + visualisation d'un fichier avec coloration syntaxique et saut à une ligne donnée (cible de tous les liens « source »).

---

### EPIC 4 — Génération de diagrammes UML *(001)*

| ID | Story | Prio | Pts |
|---|---|---|---|
| E4-01 | Diagramme de classes | M | 5 |
| E4-02 | Diagramme de packages / composants | M | 3 |
| E4-03 | Diagramme de séquence d'un cas d'usage | S | 5 |
| E4-04 | Lier les éléments du diagramme au code | S | 3 |
| E4-05 | Filtrer et zoomer les diagrammes | S | 3 |
| E4-06 | Exporter les diagrammes | C | 2 |

**E4-01 — Diagramme de classes.** *En tant que Léa, je veux un diagramme de classes fidèle au code.*
- Généré **de façon déterministe** à partir du parsing (Mermaid ou PlantUML) : pas d'invention possible.
- Vue par package ; l'IA sélectionne seulement les classes « importantes » pour une vue synthétique.
- Rendu dans l'UI.

**E4-02 — Packages / composants.** Vue haut niveau des modules et de leurs dépendances (issue de E3-02), cycles en rouge.

**E4-03 — Séquence.** *En tant que Karim, je veux voir le déroulé d'un appel, par ex. « passer une commande ».*
- L'utilisateur choisit un endpoint (E3-07) ; le système suit la chaîne d'appels controller → service → repository et l'IA la met en forme en diagramme de séquence.
- Les appels non résolus sont marqués « incertain ».

**E4-04 — Liens vers le code.** Clic sur une classe du diagramme → ouverture du fichier à la bonne ligne (E3-08).

**E4-05 — Filtrer / zoomer.** Masquer getters/setters, filtrer par package, zoom et déplacement.

**E4-06 — Export.** PNG / SVG et source Mermaid / PlantUML.

---

### EPIC 5 — Qualité et refactorisation *(001)*

| ID | Story | Prio | Pts |
|---|---|---|---|
| E5-01 | Détecter les problèmes de conception | M | 5 |
| E5-02 | Expliquer un problème | M | 3 |
| E5-03 | Proposer une stratégie de refactorisation | S | 5 |
| E5-04 | Estimer effort et risque | C | 3 |
| E5-05 | Générer un diff de refactorisation (non appliqué) | C | 5 |

**E5-01 — Problèmes de conception.** *En tant que Léa, je veux une liste des problèmes de conception priorisés.*
- Heuristiques déterministes (classes trop grosses, couplage fort, cycles, méthodes trop longues) + analyse IA ciblée sur ces classes (violations SOLID probables, responsabilités mélangées).
- Chaque constat : catégorie, gravité, fichier + lignes, principe concerné.

**E5-02 — Expliquer.** Pour chaque constat, explication pédagogique (pourquoi c'est un problème, conséquence concrète dans ce code).

**E5-03 — Stratégie de refactorisation.** Proposition d'étapes (extraire une classe, introduire une interface, casser un cycle…) avec ordre recommandé.

**E5-04 — Effort / risque.** Estimation T-shirt (S/M/L) basée sur le nombre de classes impactées (graphe E3-02) et la complexité.

**E5-05 — Diff proposé.** Code modifié proposé sous forme de diff, **jamais appliqué automatiquement**, bouton « copier ».

---

### EPIC 6 — Audit de sécurité applicative *(005)*

| ID | Story | Prio | Pts |
|---|---|---|---|
| E6-01 | Détecter les secrets exposés | M | 3 |
| E6-02 | Détecter les dépendances vulnérables | M | 5 |
| E6-03 | Détecter les injections potentielles | M | 5 |
| E6-04 | Analyser authentification et contrôles d'accès | S | 5 |
| E6-05 | Détecter les mauvaises pratiques crypto et config | S | 3 |
| E6-06 | Qualification des constats par l'IA | M | 5 |
| E6-07 | Rapport de sécurité priorisé | M | 3 |
| E6-08 | Suivi de l'état des constats | C | 3 |

**E6-01 — Secrets exposés.** *En tant que Sophie, je veux repérer les mots de passe, clés et tokens présents dans le code et la configuration.*
- Détection par motifs + entropie (`application.properties`, `.env`, Dockerfile, code).
- **Valeur toujours masquée dans l'UI et les logs** (ex. `sk-****9f2`).
- Historique Git : Could.

**E6-02 — Dépendances vulnérables.** *En tant que Sophie, je veux savoir quelles dépendances ont des CVE connues.*
- Croisement des dépendances E2-02 avec **OSV.dev** (API publique, n'envoie que nom + version, jamais de code).
- Affiche CVE, gravité (CVSS), version corrigée, source et date de vérification.

**E6-03 — Injections.** Recherche de concaténations dans les requêtes SQL/JPQL, `@Query` natives, `Runtime.exec`, désérialisation non sûre, entrées non validées dans les controllers.

**E6-04 — Authentification et accès.** Analyse de la configuration Spring Security : endpoints non protégés, CORS permissif, CSRF désactivé, gestion des sessions/JWT. Croisement avec la liste des endpoints (E3-07).

**E6-05 — Crypto et configuration.** Algorithmes faibles (MD5, SHA1 pour mots de passe), aléatoire non sécurisé, mode debug / stacktraces exposées, logs de données sensibles.

**E6-06 — Qualification par l'IA.** *En tant que Sophie, je veux que chaque alerte soit examinée dans son contexte, afin de réduire les faux positifs.*
- L'IA reçoit l'alerte + le code environnant et renvoie : vrai positif probable / faux positif probable / à vérifier, explication, scénario d'exploitation, correction proposée.
- L'alerte d'origine n'est jamais supprimée, seulement qualifiée.

**E6-07 — Rapport priorisé.** Rapport par dépôt : synthèse, constats triés par criticité (Critique / Haute / Moyenne / Basse), fichier + ligne, explication, correction. Bandeau permanent : *« Pré-audit assisté par IA — ne remplace pas un audit de sécurité professionnel. »* Export Markdown / PDF : Should.

**E6-08 — Suivi.** Statut par constat : à traiter / confirmé / faux positif / corrigé, avec commentaire. Comparaison entre deux analyses : Won't.

---

### EPIC 7 — Assistant conversationnel sourcé *(001 + 003 + 005)*

| ID | Story | Prio | Pts |
|---|---|---|---|
| E7-01 | Indexer le code et les résultats d'analyse | M | 5 |
| E7-02 | Poser une question sur un dépôt | M | 5 |
| E7-03 | Poser une question sur tout le patrimoine | S | 3 |
| E7-04 | Réponses toujours sourcées | M | 3 |
| E7-05 | Questions suggérées | S | 1 |

**E7-01 — Indexation.** Découpage du code par classe/méthode + fiches d'inventaire + constats ; recherche plein texte (aucun modèle d'embeddings disponible à ce jour, cf. §8 ; hybride si un modèle le devient).

**E7-02 — Question sur un dépôt.** *En tant que Karim, je veux demander « où est calculé le montant d'un virement ? » et obtenir une réponse précise.* Réponse en < 15 s, en français, avec extraits de code.

**E7-03 — Question sur le patrimoine.** Exemples à couvrir : « Quels projets utilisent Spring Boot ? », « Quelle application gère les paiements ? », « Quelles applis ont une dépendance vulnérable critique ? ». Les questions factuelles (listes, comptes) sont répondues depuis la base, pas inventées.

**E7-04 — Sources.** Chaque réponse liste les fichiers/lignes ou fiches utilisés, cliquables. Si l'information n'est pas trouvée : réponse « je ne trouve pas d'élément dans le code analysé », pas d'invention. Distinction visible entre **fait** et **déduction**.

**E7-05 — Questions suggérées.** 4 à 6 questions proposées selon le contexte (dépôt ou patrimoine).

---

### EPIC 8 — Restitution et interface

| ID | Story | Prio | Pts |
|---|---|---|---|
| E8-01 | Tableau de bord du patrimoine | M | 5 |
| E8-02 | Fiche application | M | 5 |
| E8-03 | Onglet Architecture & UML | M | 3 |
| E8-04 | Onglet Qualité | M | 2 |
| E8-05 | Onglet Sécurité | M | 3 |
| E8-06 | Panneau de chat | M | 3 |
| E8-07 | Charte graphique de présentation | S | 2 |
| E8-08 | Export du rapport complet | C | 3 |

**E8-01 — Tableau de bord.** Indicateurs : nb de dépôts, langages, frameworks, dépendances vulnérables, constats critiques ; répartition par stack et par domaine ; top risques.

**E8-02 — Fiche application.** En-tête (domaine, stack, SHA, date d'analyse, coût IA) + onglets E8-03 à E8-05 + chat contextualisé.

**E8-03 / 04 / 05.** Restitution des epics 3-4, 5 et 6 dans la fiche.

**E8-06 — Chat.** Panneau latéral disponible partout, contexte = page courante.

**E8-07 — Charte.** Thème sobre et lisible au vidéoprojecteur (contraste, taille de police), logo de NeoAnalyzer.

**E8-08 — Export.** Rapport complet d'un dépôt (architecture + UML + qualité + sécurité) en Markdown/PDF.

---

### EPIC 9 — Qualité des résultats IA et évaluation

| ID | Story | Prio | Pts |
|---|---|---|---|
| E9-01 | Jeu de vérité terrain | M | 3 |
| E9-02 | Failles plantées sur une branche de test | M | 3 |
| E9-03 | Banc d'évaluation automatisé | S | 5 |
| E9-04 | Comparaison avec un outil classique | C | 3 |
| E9-05 | Rapport de résultats de NeoAnalyzer | M | 2 |

**E9-01 — Vérité terrain.** Pour `ecommerce` et `bankflow` (que je connais) : liste attendue des modules, endpoints, entités, et **20 questions/réponses de référence** pour le chatbot.

**E9-02 — Failles plantées.** Branche `poc-security-demo` sur `bankflow` (ou fork) avec ~8 vulnérabilités connues (injection SQL, secret en dur, endpoint non protégé, MD5…), pour mesurer le taux de détection **et** garantir une démo sécurité parlante. Ne jamais fusionner sur `main`.

**E9-03 — Banc d'évaluation.** Script qui rejoue questions et détections et calcule les critères S2 à S5.

**E9-04 — Comparaison.** Résultats comparés à SpotBugs / Semgrep / OWASP Dependency-Check sur les mêmes dépôts : ce que l'IA ajoute, ce qu'elle rate.

**E9-05 — Rapport.** Synthèse chiffrée des critères S1-S7, coûts, limites constatées, recommandation go / no go.

---

### EPIC 10 — Préparation de la démonstration

| ID | Story | Prio | Pts |
|---|---|---|---|
| E10-01 | Scénario de démo | M | 2 |
| E10-02 | Mode démo avec résultats pré-calculés | M | 3 |
| E10-03 | Support de présentation | M | 3 |
| E10-04 | Répétitions | M | 1 |

**E10-01 — Scénario.** 10-12 min : (1) patrimoine et carte → (2) fiche `ecommerce` : architecture + UML + séquence « passer une commande » → (3) qualité : un problème expliqué + refacto → (4) sécurité `bankflow` : rapport et une faille expliquée → (5) chat : 3 questions préparées → (6) chiffres de NeoAnalyzer.

**E10-02 — Mode démo.** Analyses pré-calculées et mises en cache ; seul le chat est en direct. Basculement automatique sur une réponse enregistrée si Qwen ne répond pas en 20 s.

**E10-03 — Support.** Slides : problème, vision, démo, résultats mesurés (E9-05), limites, suite (autres dépôts, GitLab, Jira, regroupement avec 004/006).

**E10-04 — Répétitions.** 3 répétitions chronométrées réussies (critère S7) ; vérifier qu'aucun secret réel n'apparaît à l'écran.

### Épopée E11 — Paramètres et forges (ajout du 14 décembre 2026)

**E11-01 — Paramètres dans l'application et compatibilité GitLab.** *En tant qu'utilisateur, je veux configurer les comptes et le modèle depuis l'interface, afin de lancer les analyses sans modifier de fichier ni redémarrer.*
Critères : onglet « Paramètres » qui lit et réécrit `.env` (secrets jamais renvoyés au navigateur) ; application à chaud ; analyses lancées à l'enregistrement si demandé ; dépôts GitHub et projets GitLab possédés par le titulaire du jeton ; liste resynchronisée avec les comptes (un dépôt disparu est masqué, ses analyses conservées).

---

## 7. Plan de release (sprints d'une semaine, 1 à 2 développeurs)

| Sprint | Objectif de sprint | Stories | Démo de fin de sprint |
|---|---|---|---|
| **S0** | Socle prêt, Qwen joignable | E0-01 à E0-07, E1-01 à E1-04 | Appel Qwen + liste de mes dépôts |
| **S1** | Patrimoine visible (003) | E1-05, E2-01 à E2-05, E2-07, E2-10, E8-01 | Catalogue + tableau de bord de mes 13 dépôts |
| **S2** | Comprendre `ecommerce` (001) | E3-01 à E3-04, E3-06, E3-07, E4-01, E4-02, E8-02, E8-03 | Résumé d'architecture + diagrammes de classes/packages |
| **S3** | Sécurité (005) + qualité | E6-01 à E6-03, E6-06, E6-07, E5-01, E5-02, E8-04, E8-05, E9-02 | Rapport de sécurité de `bankflow` |
| **S4** | Chat + gros dépôts | E7-01, E7-02, E7-04, E7-03, E0-05 (validation sur `bankflow`), E3-08, E4-03, E4-04, E8-06 | Questions sourcées sur le code et le patrimoine |
| **S5** | Mesure et démo | E9-01, E9-03, E9-05, E10-01 à E10-04, E8-07, + *Should* restants | Répétition générale |

**MVP de démo = toutes les stories Must** (~160 pts). Les *Should* et *Could* sont pris dans l'ordre si la vélocité le permet.
Durée estimée : **5 à 6 semaines** à 1 développeur assisté par IA ; **3 à 4 semaines** à 2 développeurs.

---

## 8. Risques et questions ouvertes

| # | Risque | Impact | Mitigation |
|---|---|---|---|
| R1 | Fenêtre de contexte de Qwen trop petite (ex. 32k tokens) | `bankflow` / `analyse-parts` non analysables d'un bloc | Déterministe d'abord, IA sur structures résumées ; découpage map-reduce (E0-05) |
| R2 | Sorties JSON instables | UI cassée en démo | Validation de schéma + relance (E0-04) ; mode démo pré-calculé (E10-02) |
| R3 | Hallucinations (classes ou failles inventées) | Perte de crédibilité | UML généré depuis le parsing ; chaque affirmation sourcée ; qualification sans suppression (E6-06) |
| R4 | Faux positifs sécurité | Rapport peu fiable | Qualification IA + revue humaine + failles plantées pour mesurer (E9-02) |
| R5 | Un seul contributeur dans les dépôts de test | Partie « contributions » de 003 vide | Fonction reportée (E2-09) ; demander l'accord pour d'autres dépôts |
| R6 | Vraie faille ou vrai secret dans un dépôt public montré en présentation | Exposition | Revue avant démo, masquage des secrets, corriger les vraies failles avant de présenter |
| R7 | Politique Neosoft sur l'envoi de code au modèle | Blocage | Confirmer en E0-01 ; NeoAnalyzer limité à mes propres dépôts |
| R8 | Lenteur de l'endpoint Qwen | Démo lente | Cache, pré-calcul, streaming des réponses du chat |

**Questions à poser à Neosoft (bloquantes pour E0-01) :**
1. Quel modèle Qwen exactement (Qwen2.5-Coder, Qwen3…), quelle taille, quelle fenêtre de contexte ?
2. L'endpoint est-il compatible API OpenAI ? Supporte-t-il le JSON mode / *function calling* ?
3. Un modèle d'embeddings est-il disponible sur la même infrastructure ?
4. Limites de débit / quotas ? NeoAnalyzer peut-il tourner depuis mon poste ?
5. Le code envoyé est-il journalisé ou conservé côté serveur ?
6. Qui valide l'utilisation de dépôts de collègues ou de l'entreprise par la suite ?

**Réponses obtenues (8 décembre 2026) :**
1. Modèle `Qwen3.8-27B-FP8` servi par vLLM, id API `standard` (`LLM_MODEL=standard`, base `/models/Qwen--Qwen3.8-27B-FP8` d'après `/models`). Variantes listées, non testées : `standard-high-qwen-3-8`, `standard-max-qwen-3-8`. Fenêtre de contexte : à confirmer (`LLM_CONTEXT_TOKENS=32000` est une valeur prudente par défaut, non mesurée).
2. Oui : endpoint compatible API OpenAI (`/models`, `/chat/completions`) ; JSON mode (`response_format: json_object`) vérifié. *Function calling* non testé.
3. Aucun modèle d'embeddings listé : recherche plein texte seule (FTS5).
Questions 4 à 6 : sans réponse à ce jour.

---

## 9. Definition of Ready / Definition of Done

**Ready** — une story peut entrer en sprint si : la valeur est exprimée (« afin de »), les critères d'acceptation sont testables, les dépendances sont levées, le dépôt de test concerné est identifié, l'estimation est faite.

**Done** — une story est terminée si :
- critères d'acceptation vérifiés sur au moins un dépôt réel (`ecommerce` ou `bankflow`) ;
- toute sortie IA est validée par schéma et toute affirmation affichée est reliée à une source ;
- aucun secret dans le code, les logs ou l'UI ;
- tokens et durée des appels IA tracés ;
- README mis à jour si le lancement ou la configuration change ;
- développée sur une branche `feature/*` issue de `develop` (Gitflow Atlassian, cf. `CLAUDE.md`), revue par `review-de-code` sans point bloquant, puis fusionnée dans `develop` (`--no-ff`) ;
- démontrée au PO.

---

## 10. Suite après cette version (hors backlog actuel)

- Ouvrir à d'autres dépôts (collègues, Neosoft) → activer la concentration de connaissance (003).
- Connecteur Bitbucket (GitLab : fait en E11-01), puis Jira / Confluence → rapprochement avec **004 Incident Knowledge Base**.
- Veille continue des CVE et fins de support → **006 Technology Watch** (regroupement C complet).
- Autres langages (TypeScript/Angular en priorité, déjà présent dans mes dépôts).
- Multi-utilisateur, droits par projet, déploiement on-premise.
