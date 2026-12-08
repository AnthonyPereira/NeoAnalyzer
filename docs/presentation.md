---
marp: true
theme: default
paginate: true
title: POC intelligence du code et du patrimoine IT
---

# POC : intelligence du code et du patrimoine IT

Comprendre, auditer et interroger un patrimoine de dépôts GitHub

Neosoft

---

# Le problème

- Le patrimoine applicatif est mal connu : quelles applications, quelles technologies, quels risques.
- Comprendre une application Java demande de lire le code ; la documentation est absente ou périmée.
- Un pré-audit de sécurité est long et se fait rarement de façon systématique.

---

# La vision

Un outil qui se branche sur les dépôts et répond à trois besoins :

- **003** inventorier le patrimoine (stacks, dépendances, domaine métier) ;
- **001** expliquer l'architecture d'une application Java et générer ses diagrammes ;
- **005** produire un pré-audit de sécurité priorisé ;
- et répondre aux questions par un chatbot **sourcé**.

---

# Ce que fait le POC

- Tableau de bord, catalogue et carte des dépôts.
- Fiche application : architecture, diagrammes de classes, de packages et de séquence, qualité de conception.
- Rapport de sécurité : secrets, injections, configuration, dépendances vulnérables (OSV.dev).
- Chat avec sources (fichier et ligne).
- Seul le Java est analysé en profondeur ; les autres langages se limitent à l'inventaire.
- Rapport de sécurité : « Pré-audit assisté par IA — ne remplace pas un audit de sécurité professionnel. »

---

# Architecture : déterministe d'abord, IA ensuite

```
Dépôt GitHub -> clonage -> parsing Java (JavaParser) -> graphe, métriques, cycles
                        -> inventaire, scan sécurité, OSV.dev
                        -> base SQLite
                                 |
                  client LLM unique (Qwen, API compatible OpenAI)
                                 |
        résumé, explication, qualification, chat  ->  UI (Angular + Mermaid)
```

- La structure vient du parsing, jamais de l'IA ; l'IA interprète, explique, priorise.
- Les questions factuelles sont répondues depuis la base.

---

# Règles de confiance

- **Sources** : chaque constat ou réponse renvoie à un fichier et une ligne ; « fait » distingué de « déduit par l'IA ».
- **Aucune invention** : si rien n'est trouvé, le dire.
- **Secrets masqués** partout (UI, logs, rapports, prompts) ; seuls nom et version des dépendances partent vers OSV.dev.
- **Validation** : toute sortie IA est validée par un schéma, avec une relance, puis une erreur propre.
- **Budget de tokens** compté avant envoi ; chaque appel est journalisé ; le SHA du commit analysé est enregistré.
- Correctifs proposés (diff), jamais appliqués.

---

# Démonstration

1. Tableau de bord et carte
2. Fiche `ecommerce` : architecture, UML, séquence
3. Qualité : un constat et un diff proposé
4. Sécurité de `bankflow` : rapport et une faille
5. Chat : trois questions sourcées
6. Chiffres

Scénario détaillé : `docs/demo-scenario.md`

---

# Résultats mesurés (sans modèle)

| Mesure | Résultat |
|---|---|
| Parsing `ecommerce` | 58/58 classes, 0 inventée, 2/2 endpoints, 40/40 relations |
| Parsing `bankflow` | 173/173 classes, 32/32 endpoints, 107/107 relations, 0 erreur ; ≈ 2,4 s |
| Failles plantées détectées | 8/8 (branche locale `poc-security-demo`) ; rapports affichant « Pré-audit assisté par IA — ne remplace pas un audit de sécurité professionnel. » |
| Constats `bankflow` | 2 critiques, 4 élevés, 13 moyens, 14 faibles |
| Constats `ecommerce` | 0 critique, 3 élevés, 9 moyens, 5 faibles |
| Dépendances vulnérables (OSV.dev) | intégration validée par un test réel (`OsvLiveTest`, `-Dosv.live=true`) |
| Chat sans modèle | hit@8 : 12/18 |
| Qualité déterministe | `bankflow` : 1 méthode longue, 2 couplages élevés, 2 cycles, 11 duplications ; `ecommerce` : 1 cycle |

---

# Résultats avec Qwen

| Critère | Résultat |
|---|---|
| Inventaire (S1) | stack principale 3/3 correcte ; dépôts publics du compte seulement (privés laissés de côté, pas de jeton GitHub) |
| Diagramme de classes `ecommerce` (S2) | 58/58 classes, 40/40 relations, 0 inventée |
| Sécurité `bankflow` (S3) | 8/8 failles plantées détectées ; 33 constats, dont 9 qualifiés « vrai positif » par Qwen (jugement de l'IA, pas une revue humaine) ; résultats jugés satisfaisants par le développeur (8 décembre 2026) |
| Chat sourcé (S4) | 18/20 réponses sourcées, 13/18 avec la source attendue, 2/2 « non trouvé » corrects, 0 erreur ; jugé satisfaisant (8 décembre 2026) |
| Durée d'analyse `ecommerce` (S5) | 76,1 s (cible < 10 min) |
| Tokens par analyse (S6) | `ecommerce` : 31 appels, 30396 en entrée + 9389 en sortie ; détail dans `docs/rapport-resultats.md` |
| 3 répétitions de démo (S7) | à faire |

---|---|
| Taux de vrais positifs des constats (S3) | à mesurer avec Qwen |
| Exactitude des réponses du chat, 15/20 visés (S4) | à mesurer avec Qwen |
| Résumé d'architecture jugé fidèle | à mesurer avec Qwen |
| Coût et volume de tokens par analyse (S6) | à mesurer avec Qwen |
| Inventaire des 13 dépôts du compte (BACKLOG §3) (S1) | non mesuré : jeton GitHub non configuré, 5 dépôts publics visibles sans token |
| 3 répétitions de démo (S7) | non faites |

---

# Limites

- Java uniquement en profondeur.
- Le chat manque 5 questions sur 18 (Q04, Q06, Q10, Q15, Q16).
- Appels résolus par le solveur de symboles : une partie seulement (ex. 138 sur 776 pour `bankflow`).
- Les diffs sont générés sur un extrait de fichier ; lignes à vérifier.
- « Pré-audit assisté par IA — ne remplace pas un audit de sécurité professionnel. »

---

# Coûts

- Volume de tokens et durée de chaque appel IA : journalisés et affichés (onglet « Appels IA », `/api/llm/stats`).
- Coût par analyse : tokens et durées mesurés (voir `docs/rapport-resultats.md`).
- Coût d'infrastructure du modèle hébergé par Neosoft : à préciser.

---

# Suite

- Autres dépôts, avec accord explicite des propriétaires.
- GitLab (et Bitbucket), Jira et Confluence.
- Regroupement avec les idées 004 et 006.
- Répétitions de démo (S7) ; décision : go pour la démo sous réserve (`docs/rapport-resultats.md`).

---

# Questions ouvertes sur Qwen

- Modèle exact et taille de contexte réelle (`LLM_CONTEXT_TOKENS`) ?
- Mode JSON (`response_format`) supporté ? (`LLM_JSON_MODE`)
- Embeddings disponibles ? (`EMBEDDINGS_MODEL`)
- Débit et temps de réponse (bascule du chat en mode démo : délai configurable `POC_CHAT_TIMEOUT_SECONDS`, défaut 20 s) ?
- Politique de confidentialité sur le code envoyé au modèle.

Le modèle reste interchangeable par configuration.

---

# Merci

Questions
