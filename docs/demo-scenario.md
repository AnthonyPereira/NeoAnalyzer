# Scénario de démo (E10-01), 10 à 12 minutes

URL : http://localhost:8080 (front compilé servi par Spring Boot, mode démo).
Dépôts : `ecommerce` (architecture, qualité), `bankflow-security-demo` (branche locale `poc-security-demo` de `bankflow`, sécurité).

## Prérequis la veille

1. `cd frontend && npm ci && npx ng build`.
2. Renseigner `.env` (Qwen si disponible), créer `data/` à la racine, libérer le port 8080, puis préparer les analyses (clones attendus sous `NEOANALYZER_GT_DIR`, défaut `../workspace/gt`) :
   `cd backend && ./mvnw -q spring-boot:run -Dspring-boot.run.arguments=--neoanalyzer.task=prepare-demo`.
3. Vérifier que `bankflow-security-demo` est enregistré (`POST /api/repos/local`, voir `eval/README.md`) et analysé.
4. `demo/chat-answers.json` est livré vide. Si Qwen est disponible : lancer une fois le chat avec `NEOANALYZER_DEMO_RECORD=true` et poser les questions de l'étape 5 pour enregistrer `demo/chat-answers.json`.
5. Mettre `NEOANALYZER_DEMO_MODE=true` dans `.env` puis lancer : `cd backend && ./mvnw spring-boot:run`.
6. Dérouler `docs/checklist-demo-securite.md` (aucun secret réel à l'écran).
7. Facultatif : répétition chronométrée (critère S7 : 3 répétitions réussies ; non faites, choix du développeur du 8 décembre 2026).

## Déroulé

### 1. Patrimoine (2 min)
- Page « Tableau de bord » : dépôts, langages, frameworks, dépendances vulnérables, constats critiques, risques principaux.
- Menu « Catalogue » : une ligne par dépôt (stack, domaine, risque).
- Menu « Carte » : applications et technologies. Message : tout vient de l'analyse des dépôts, sans saisie manuelle.

### 2. Fiche `ecommerce` (3 min)
- Menu « Catalogue » → clic sur `ecommerce` → onglet « Vue d'ensemble » (étapes du pipeline), puis « Architecture & UML ».
- Résumé d'architecture : style, modules, flux ; montrer les sources (fichier:ligne) et le badge « Généré par l'IA ».
- Diagramme de classes (vue « Synthèse ») : clic sur une classe → ouverture du code à la ligne. Rappeler : généré par le parsing, 0 classe inventée.
- Diagramme de packages : montrer le cycle `ecommerce.config` ↔ `ecommerce.domain.security`.
- Diagramme de séquence : choisir l'endpoint `POST /auth/login` (ou `GET /products`) ; cocher « Mise en forme IA » pour comparer. (Le dépôt n'a pas d'endpoint de commande : question Q08 du jeu de référence.)

### 3. Qualité (1 min 30)
- Onglet « Qualité » : constat `CYCLE` sur `DomainConfig.java:19` ; lire le titre, la règle, le principe.
- Si Qwen est branché : explication IA (badge « Généré par l'IA »), puis bouton « Proposer un diff » ; montrer le diff, préciser qu'il n'est jamais appliqué.
- Pour un exemple plus riche : fiche `bankflow`, `LONG_METHOD` sur `TransferService.createTransfer` (64 lignes).

### 4. Sécurité (2 min 30)
- Menu « Dépôts » ou « Catalogue » → `bankflow-security-demo` → onglet « Sécurité ».
- Montrer le bandeau « Pré-audit assisté par IA — ne remplace pas un audit de sécurité professionnel. », la synthèse et les compteurs.
- Déplier la faille V1 : injection SQL (`CustomerAdminService.java:60`, CRITICAL) : preuve masquée, explication, correctif proposé si Qwen est branché. Cliquer sur le fichier pour voir le code.
- Dire : 8 failles plantées sur 8 détectées (mesure `eval/results/security-scan.md`).
- Montrer le changement de statut d'un constat (À faire / Confirmé / Faux positif).

### 5. Chat (2 min)
Questions préparées (réponses récupérées correctement sans modèle d'après `eval/results/chat-retrieval.md`) :
1. `ecommerce` : « Où est calculé le prix TTC d'un produit ? » (Q01, source `CalculateProductPriceUseCase.java`).
2. `bankflow` : « Où est vérifié qu'un compte a un solde suffisant ? » (Q09, source `Account.java`).
3. Patrimoine, factuelle : « Quels projets ont un front Angular ? » (Q19, réponse issue de l'inventaire : `ecommerce` et `bankflow`).
Pour chaque réponse, montrer les sources et la distinction fait / déduction.
Optionnel : une question dont la réponse est « non trouvé » (Q08) pour montrer qu'on n'invente pas (exige le modèle ; sans modèle NeoAnalyzer ne sait pas la trancher).

### 6. Chiffres (1 min)
- Parsing : `ecommerce` 58/58 classes, `bankflow` 173/173, 0 classe inventée, 0 erreur de parsing ; parsing de `bankflow` ≈ 2,4 s.
- Sécurité : 8/8 failles plantées détectées.
- Onglet « Appels IA » : tokens et durées par appel (à citer seulement si Qwen est branché).
- Ce qui reste à mesurer : voir `docs/rapport-resultats.md`.

## Plan B si Qwen est indisponible
- Mode démo : les analyses sont pré-calculées ; le chat bascule seul sur `demo/chat-answers.json` après le délai `NEOANALYZER_CHAT_TIMEOUT_SECONDS` (défaut 20 s). Annoncer que la réponse est enregistrée.
- Résumé d'architecture, explication IA, diff : montrer les résultats déjà en cache (s'ils ont été produits la veille). Sinon, présenter le contenu déterministe (diagrammes, métriques, constats) et dire explicitement que la couche IA n'est pas branchée.
- Ne pas improviser de questions en direct : s'en tenir aux trois questions préparées.
- En dernier recours : captures d'écran préparées à l'avance et `docs/presentation.md`.
