# Rapport de résultats du POC (E9-05)

Ce rapport ne contient que des mesures effectuées ou la mention « non mesuré » avec sa raison. Sources : `eval/results/` (java-parsing, security-scan, chat-retrieval, quality) et le banc `eval/results/bench-2026-12-08.md`.
Qwen est branché : modèle Qwen3.8-27B-FP8 (id API `standard`), endpoint Neosoft compatible OpenAI, JSON mode. Pendant la préparation des 3 analyses de démo (environ 10 min), aucune erreur de schéma, aucun dépassement du budget de tokens et aucun timeout n'ont été constatés.

## Critères de succès

| # | Critère | Cible | Résultat | État |
|---|---|---|---|---|
| S1 | Inventaire de tous les dépôts du compte, stack principale correcte | 100 % des dépôts, ≥ 90 % de stack correcte | Stack principale correcte : 3/3 (bankflow, analyse-parts, ecommerce). Le décompte ne couvre que les dépôts publics du compte (5 côté GitHub, 7 en base) : décision de laisser les dépôts privés de côté pour l'instant (pas de `GITHUB_TOKEN`) | atteint sur les dépôts publics |
| S2 | Diagramme de classes d'`ecommerce` fidèle | ≥ 80 % classes/relations correctes, 0 inventée | 58/58 classes, 40/40 relations, 0 classe inventée (analyse 16). Les diagrammes sont générés depuis ce parsing | atteint |
| S3 | Constats de sécurité de `bankflow` | ≥ 70 % de vrais positifs, fichier + ligne | 8/8 failles plantées détectées sur `poc-security-demo` (analyse 17) ; 33 constats (2 CRITICAL, 4 HIGH, 13 MEDIUM, 14 LOW), chacun avec fichier et ligne. Qwen qualifie 9 constats « vrai positif » (27,3 %) : c'est le jugement de l'IA, pas une revue humaine, et ce chiffre n'est pas le taux S3. Le développeur du projet a relu les résultats le 8 décembre 2026 et les juge satisfaisants | atteint sur les failles plantées ; taux de vrais positifs non mesuré par revue humaine |
| S4 | 20 questions de référence | ≥ 15/20 correctes et sourcées | 18/20 réponses sourcées ; source attendue retrouvée 13/18 ; 2/2 « non trouvé » corrects ; 0 erreur. Questions manquées : Q04, Q06, Q10, Q15, Q16. Résultats jugés satisfaisants par le développeur à la relecture du 8 décembre 2026 | atteint |
| S5 | Temps d'analyse complet d'`ecommerce` | < 10 min | Analyse 16 (`ecommerce`) : 76,1 s. Les durées des analyses 12 (937,9 s) et 13 (1 223,2 s) viennent d'anciennes analyses stockées et ne sont pas comparables | atteint |
| S6 | Coût / tokens par analyse | chiffre mesuré et affiché | Voir le tableau ci-dessous (journal `llm_calls`, `/api/llm/stats`) | atteint |
| S7 | Démo de bout en bout, 3 répétitions réussies | 3 réussies | Répétitions à faire | à faire |

Coût IA par analyse (banc du 8 décembre 2026) :

| Analyse | Dépôt | Appels | Tokens (entrée + sortie) | Durée cumulée |
|---|---|---|---|---|
| 12 | AnthonyPereira/analyse-parts | 29 | 72192 + 118341 | 930463 ms |
| 13 | AnthonyPereira/ecommerce | 30 | 31157 + 42946 | 338950 ms |
| 16 | local/ecommerce | 31 | 30396 + 9389 | 84640 ms |
| 17 | local/bankflow-security-demo | 63 | 89918 + 32683 | 302932 ms |
| 18 | AnthonyPereira/bankflow | 46 | 52754 + 26928 | 230125 ms |

Autres mesures : qualité déterministe `bankflow` 1 LONG_METHOD, 2 HIGH_COUPLING, 2 CYCLE, 11 DUPLICATION ; `ecommerce` 1 CYCLE. Intégration OSV.dev validée par un test réel (`OsvLiveTest`, `-Dosv.live=true`).

## Méthode de mesure

- **Vérité terrain** : `eval/ground_truth/ecommerce.json` et `bankflow.json`, établies par lecture du code (classes, endpoints, relations, avec fichier et ligne). `JavaGroundTruthTest` compare le parsing à ces fichiers. Pour `bankflow`, la vérité terrain est sur `develop`, le clone mesuré est sur `poc-security-demo` (écarts attendus).
- **Failles plantées** : 8 failles (V1 injection SQL, V2 secret en dur, V3 endpoint non protégé, V4 MD5, V5 aléatoire non sûr, V6 CORS permissif, V7 injection de commande, V8 log sensible), une par commit, sur la branche locale `poc-security-demo` de `bankflow` ; `eval/ground_truth/bankflow-planted.json` donne fichier et ligne.
- **Chat** : 20 questions de `eval/ground_truth/questions.json` (8 `ecommerce`, 9 `bankflow`, 3 patrimoine), rejouées avec Qwen par le banc. Succès = au moins un fichier attendu parmi les sources de la réponse.
- **Banc** : `--poc.task=bench` produit `eval/results/bench-AAAA-MM-JJ.md`. Les tests sur dépôts réels s'exécutent si `workspace/gt` existe ; `-Deval.write=true` régénère `eval/results/`.

## Limites constatées

- Le chat manque 5 questions sur 18 (Q04, Q06, Q10, Q15, Q16 : source attendue absente des sources) ; les 2 réponses « non trouvé » (Q08, Q17) sont correctes.
- Le taux de 27,3 % de constats qualifiés « vrai positif » est un jugement de l'IA ; le scan signale aussi des secrets de moindre gravité dans des fichiers de test. Il n'y a pas de revue humaine constat par constat.
- L'inventaire (S1) ne couvre que les dépôts publics du compte ; les dépôts privés sont laissés de côté pour l'instant.
- Seule une partie des appels est résolue par le solveur de symboles (ex. 138 sur 776 pour `bankflow`), ce qui limite la précision des séquences ; le diagramme IA est contraint aux paires d'appels réelles.
- Seul le Java est analysé en profondeur.
- Les diffs de refactorisation sont générés sur un extrait ; les lignes sont à vérifier.
- Les durées des analyses 12 et 13 viennent d'anciennes analyses stockées.

## Risques résiduels

- Qwen : contexte, débit et embeddings restent à confirmer (BACKLOG §8, R1, R2, R8) ; le contexte réel détermine le découpage des gros dépôts.
- Hallucinations et faux positifs (R3, R4) : atténués par le sourçage, la validation de schéma et la qualification sans suppression ; taux de vrais positifs non mesuré par revue humaine.
- Politique Neosoft sur l'envoi de code au modèle (R7) : non confirmée ; POC limité aux dépôts du compte `AnthonyPereira`.
- Secrets réels dans le dépôt public `ecommerce` (R6) : à changer côté infrastructure avant toute présentation (`docs/checklist-demo-securite.md`).

## Recommandation : go pour la démo, sous réserve des répétitions

**Go pour la démo**, sous réserve des trois répétitions chronométrées (S7), qui restent à faire. Avec Qwen, S2, S4, S5 et S6 sont atteints, S1 l'est sur les dépôts publics, et S3 détecte 8/8 failles plantées ; le développeur a jugé les résultats S3 et S4 satisfaisants le 8 décembre 2026.

Reste à faire :

1. S7 : trois répétitions chronométrées de la démo.
2. S3 : si un taux de vrais positifs mesuré est requis, relire les 33 constats `bankflow` à la main.
3. S1 : analyser les dépôts privés si le périmètre l'exige (`GITHUB_TOKEN`).

**No go** si les répétitions échouent de façon répétée, ou si Neosoft n'autorise pas l'envoi du code au modèle.
