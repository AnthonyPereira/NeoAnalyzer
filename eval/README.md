# Évaluation : vérité terrain et failles plantées

Ces fichiers servent à mesurer la qualité des résultats de NeoAnalyzer (stories E9-01 et E9-02).

## Fichiers

- `ground_truth/ecommerce.json` : vérité terrain du dépôt `ecommerce` (branche `master`) : modules, entités, endpoints, classes, relations, style d'architecture, cas d'usage. Extraction par lecture du code, avec fichier et ligne.
- `ground_truth/bankflow.json` : idem pour `bankflow` (branche `develop`, tous les services). Les annotations (`@interface`) et `package-info.java` ne sont pas listés dans `classes`.
- `ground_truth/questions.json` : 20 questions de référence pour le chatbot (8 `ecommerce`, 9 `bankflow`, 3 « patrimoine » avec `repo: "*"`), dont 2 dont la réponse attendue est `NOT_FOUND` (Q08, Q17).
- `ground_truth/bankflow-planted.json` : les 8 failles plantées (type, CWE, gravité, fichier, ligne, commit) sur la branche `poc-security-demo`, avec `baseSha`. Les lignes et chemins sont ceux de cette branche.

Les chemins sont relatifs à la racine du dépôt, séparateur `/`. Les SHA des dépôts analysés sont dans `commitSha` / `baseSha`.

## Branche `poc-security-demo`

Créée **localement** depuis `develop` dans le clone `workspace/gt/bankflow` (dossier ignoré par git), un commit par faille (`E9-02: faille plantée <type>`). Elle n'existe sur aucun dépôt distant. Les secrets sont factices.

## L'analyser plus tard

```
POST /api/repos/local
{"name": "bankflow-security-demo", "path": "<chemin absolu de workspace/gt/bankflow>", "branch": "poc-security-demo"}
```

## Règles

**Ne jamais fusionner cette branche, ne jamais la pousser** (ni vers `main`, ni ailleurs).
