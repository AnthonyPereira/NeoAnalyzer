# Rapport de résultats du POC (E9-05)

Ce rapport ne contient que des mesures effectuées ou la mention « non mesuré » avec sa raison. Sources : `eval/results/` (java-parsing, security-scan, chat-retrieval, quality).
Aucune mesure ne dépend encore de Qwen : le modèle n'est pas branché.

## Critères de succès

| # | Critère | Cible | Résultat | État |
|---|---|---|---|---|
| S1 | Inventaire de tous les dépôts du compte, stack principale correcte | 100 % des dépôts, ≥ 90 % de stack correcte | Non mesuré : `GITHUB_TOKEN` non configuré, seuls les 5 dépôts publics sont visibles | non mesuré |
| S2 | Diagramme de classes d'`ecommerce` fidèle | ≥ 80 % classes/relations correctes, 0 inventée | Parsing : 58/58 classes, 0 inventée, 2/2 endpoints, 40/40 relations. Les diagrammes sont générés depuis ce parsing. Le jugement du développeur sur le diagramme affiché n'est pas recueilli | atteint sur le parsing ; jugement non mesuré |
| S3 | Constats de sécurité de `bankflow` | ≥ 70 % de vrais positifs, fichier + ligne | 8/8 failles plantées détectées ; constats `bankflow` : 2 CRITICAL, 4 HIGH, 13 MEDIUM, 14 LOW ; chaque constat porte fichier et ligne. Le taux de vrais positifs (revue humaine, qualification IA) n'est pas mesuré | partiel |
| S4 | 20 questions de référence | ≥ 15/20 correctes et sourcées | Sans modèle : hit@8 = 12/18 (source attendue retrouvée), 0/2 « non trouvé » (ne se tranche qu'avec le modèle). L'exactitude des réponses n'est pas mesurée | non mesuré |
| S5 | Temps d'analyse complet d'`ecommerce` | < 10 min | Non mesuré de bout en bout (étapes IA absentes). Parties déterministes : parsing d'`ecommerce` 465 ms, de `bankflow` ≈ 3,3 s (parsing 2 310 ms + métriques 47 ms) | non mesuré |
| S6 | Coût / tokens par analyse | chiffre mesuré et affiché | Journal des appels et totaux en place (`llm_calls`, `/api/llm/stats`) ; aucun chiffre sans modèle | non mesuré |
| S7 | Démo de bout en bout, 3 répétitions réussies | 3 réussies | Répétitions non faites (E10-04) | non mesuré |

Autres mesures : qualité déterministe `bankflow` 1 LONG_METHOD, 2 HIGH_COUPLING, 2 CYCLE, 11 DUPLICATION ; `ecommerce` 1 CYCLE. Constats `ecommerce` : 0 CRITICAL, 3 HIGH, 9 MEDIUM, 5 LOW. OSV.dev validé sur 3 dépendances connues.

## Méthode de mesure

- **Vérité terrain** : `eval/ground_truth/ecommerce.json` et `bankflow.json`, établies par lecture du code (classes, endpoints, relations, avec fichier et ligne). `JavaGroundTruthTest` compare le parsing à ces fichiers. Pour `bankflow`, la vérité terrain est sur `develop`, le clone mesuré est sur `poc-security-demo` (écarts attendus).
- **Failles plantées** : 8 failles (V1 injection SQL, V2 secret en dur, V3 endpoint non protégé, V4 MD5, V5 aléatoire non sûr, V6 CORS permissif, V7 injection de commande, V8 log sensible), une par commit, sur la branche locale `poc-security-demo` de `bankflow` ; `eval/ground_truth/bankflow-planted.json` donne fichier et ligne.
- **Chat** : 20 questions de `eval/ground_truth/questions.json` (8 `ecommerce`, 9 `bankflow`, 3 patrimoine), rejouées sans modèle. Succès = au moins un fichier attendu parmi les 8 premières sources.
- **Banc** : `--poc.task=bench` produit `eval/results/bench-<date>.md`. Les tests sur dépôts réels s'exécutent si `workspace/gt` existe ; `-Deval.write=true` régénère `eval/results/`.

## Limites constatées

- Le chat sans modèle manque 6 questions sur 18 (Q04, Q06, Q08 attendue « non trouvé », Q10, Q12, Q14, Q15 selon `chat-retrieval.md`, pour lesquelles la source attendue n'est pas dans les 8 premières ou ne se tranche pas) et ne détecte pas les réponses « non trouvé ».
- Le scan de sécurité signale aussi des secrets de moindre gravité dans des fichiers de test ; leur tri relève de la qualification IA et de la revue humaine, non mesurées.
- Seule une partie des appels est résolue par le solveur de symboles (ex. 138 sur 776 pour `bankflow`), ce qui limite la précision des séquences ; le diagramme IA est contraint aux paires d'appels réelles.
- Seul le Java est analysé en profondeur.
- Les diffs de refactorisation sont générés sur un extrait ; les lignes sont à vérifier.

## Risques résiduels

- Qwen : modèle, contexte, JSON mode, embeddings et débit non confirmés (BACKLOG §8, R1, R2, R8). Le contexte réel détermine le découpage des gros dépôts.
- Hallucinations et faux positifs (R3, R4) : atténués par le sourçage, la validation de schéma et la qualification sans suppression, non mesurés.
- Politique Neosoft sur l'envoi de code au modèle (R7) : non confirmée ; POC limité aux dépôts du compte `AnthonyPereira`.
- Secrets réels dans le dépôt public `ecommerce` (R6) : à changer côté infrastructure avant toute présentation (`docs/checklist-demo-securite.md`).

## Recommandation : go conditionnel

**Go pour poursuivre**, sous réserve que les mesures ci-dessous atteignent leurs cibles une fois Qwen branché. Le socle déterministe (parsing, diagrammes, détection des failles plantées) est mesuré et conforme ; la valeur de la couche IA n'est pas démontrée.

À mesurer :

1. Brancher Qwen (`LLM_BASE_URL`, `LLM_MODEL`, `LLM_CONTEXT_TOKENS`) et répondre aux questions BACKLOG §8.
2. S1 : configurer `GITHUB_TOKEN`, analyser tous les dépôts du compte, contrôler la stack principale de chacun (cible ≥ 90 %).
3. S2 : faire juger le diagramme de classes d'`ecommerce` par le développeur du projet.
4. S3 : relire les constats `bankflow` après qualification IA et calculer le taux de vrais positifs (cible ≥ 70 %).
5. S4 : rejouer les 20 questions avec le modèle et juger l'exactitude et les sources (cible ≥ 15/20 ; dont Q08 et Q17 attendues « non trouvé »).
6. S5 : chronométrer l'analyse complète d'`ecommerce` avec les étapes IA (cible < 10 min).
7. S6 : relever tokens et durées par analyse (`/api/llm/stats`).
8. S7 : trois répétitions chronométrées de la démo.

**No go** si, avec Qwen, S3 ou S4 restent sous leurs cibles malgré un réglage des prompts, ou si Neosoft n'autorise pas l'envoi du code au modèle.
