# Parsing Java : comparaison avec la vérité terrain

Généré par `JavaGroundTruthTest` (analyse déterministe, aucun appel au modèle).

| Mesure | ecommerce | bankflow |
|---|---|---|
| Classes de la vérité terrain | 58 | 173 |
| Classes retrouvées | 58 (100,0 %) | 173 (100,0 %) |
| Classes inventées (hors vérité terrain, niveau supérieur, hors annotations) | 0 | 0 |
| Types imbriqués trouvés (hors comparaison) | 2 | 17 |
| Types enregistrés au total | 60 | 193 |
| Endpoints retrouvés | 2 / 2 | 32 / 32 |
| Endpoints enregistrés au total | 2 | 34 |
| Relations EXTENDS/IMPLEMENTS/FIELD retrouvées | 40 / 40 (100,0 %) | 107 / 107 (100,0 %) |
| Erreurs de parsing | 0 | 0 |
| Appels enregistrés | 113 | 776 |
| dont résolus par le symbol solver | 54 | 138 |
| Cycles (package + classe) | 1 | 2 |
| Blocs dupliqués | 4 | 55 |
| Durée du parsing (ms) | 189 | 1696 |
| Durée métriques/cycles/duplication (ms) | 12 | 43 |

Bankflow : vérité terrain établie sur `develop`, clone sur `poc-security-demo` (écarts attendus). Rapport seulement, sans assertion.
