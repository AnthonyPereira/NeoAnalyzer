# Revue générale du code — 14 décembre 2026


**État au 14 décembre 2026 : points corrigés sur la branche `feature/corrections-revue-generale` (I28 reste à confirmer avec le vrai modèle).**
Quatre revues en lecture seule de `develop` (`3a7e58a`). Constats établis par lecture du code : aucun test n'a été lancé pour les reproduire.
Java : chemins relatifs à `backend/src/main/java/com/neosoft/neoanalyzer/`. Front : relatifs à `frontend/src/app/`.
Identifiants : **B** bloquant, **I** important, **S** suggestion.

## Bloquants

| Id | Constat | Où |
|---|---|---|
| B1 | Masquage faible dans l'onglet code, le chat, l'index et les prompts : clés JSON, `SECRET_KEY`, `glpat-`, JWT, PEM, `user:motdepasse@` passent en clair | `common/SecretMasker.java:9`, `chat/ChatIndexStep.java:358`, `chat/ChatService.java:110,491` |
| B2 | Ce même masquage abîme le code envoyé au modèle (`this.password = password;` devient `****`) : explications et diffs faux | `quality/CodeExcerpt.java:32` |
| B3 | `adminPassword`, `admin_password`, `ADMIN_TOKEN` jamais détectés (le motif `min\w*$` reconnaît « admin ») | `security/SecretRules.java:22,77` |
| B4 | L'explication IA peut être écrite sur un autre constat (`last_insert_rowid()` hors transaction) | `quality/QualityStep.java:260` |
| B5 | Chemin d'endpoint faux quand il vient d'une constante (`@GetMapping(ApiPaths.USERS)`) | `javaanalysis/JavaSourceParser.java:510,574` |

## Importants

### Secrets et sécurité
| Id | Constat | Où |
|---|---|---|
| I1 | Secret contenant espace, virgule, `;` ou `*` : fuite partielle ou non détecté | `security/Masking.java:19`, `security/SecretRules.java:67` |
| I2 | POST sans corps déclenchables par un site web tiers (CSRF) | `common/LocalHostFilter.java:25` |
| I3 | `permitAll` très large classé `LOW` | `security/JavaRules.java:312` |
| I4 | RSA/ECB/OAEP signalé à tort comme chiffrement faible | `security/JavaRules.java:168` |

### Résultats présentés comme des faits alors qu'ils sont faux ou incomplets
| Id | Constat | Où |
|---|---|---|
| I5 | « Aucune vulnérabilité » malgré des dépendances sans version non vérifiées | `security/VulnerableDependenciesStep.java:105` |
| I6 | Échecs de lecture des fiches OSV avalés | `security/VulnerableDependenciesStep.java:172` |
| I7 | Le chat répond « aucune faille » quand le scan a échoué | `chat/ChatService.java:198,335` |
| I8 | Nombre de failles plafonné à 30 | `chat/ChatService.java:332` |
| I9 | « Combien de projets en Java ? » renvoie le total des dépôts | `chat/ChatService.java:132` |
| I10 | « Java » remonte aussi les dépôts JavaScript, « react » remonte `reactor-core` | `inventory/InventoryQueries.java:347` |
| I11 | Le front affiche « aucune dépendance vulnérable » quand OSV n'a pas été vérifié | `pages/analysis/security-tab.ts:70` |
| I12 | Une erreur de chargement s'affiche comme un résultat vide ou un chargement sans fin | `pages/analysis/quality-tab.ts:54` et autres pages |
| I13 | Sources IA rattachées à un autre fichier de même nom | `javaai/SourceVerifier.java:27` |
| I14 | Preuves de la fiche métier jamais vérifiées | `inventory/DomainStep.java:72` |
| I15 | Faux `GOD_CLASS` sur les entités (accesseurs comptés) | `quality/QualityStep.java:133` |
| I16 | Source fausse pour les cycles de packages | `quality/QualityStep.java:182` |
| I17 | Appels inventés ou anonymes dans les chaînes d'appels | `javaanalysis/JavaSourceParser.java:689` |
| I18 | Diagramme de séquence tronqué sans avertissement | `uml/MermaidRenderer.java:311` |
| I19 | Score S3 du banc gonflé par un constat voisin | `demo/BenchTask.java:188` |
| I20 | Le mode démo peut rejouer la réponse d'un autre dépôt | `demo/DemoChatFallback.java:95` |
| I21 | Une réponse rejouée n'est pas signalée comme telle | `chat/chat-panel.ts:34` |

### Analyses, modèle et ingestion
| Id | Constat | Où |
|---|---|---|
| I22 | Dossiers `out`, `build`, `bin`… exclus à toute profondeur : classes Java perdues | `ingest/FileFilter.java:30` |
| I23 | Analyses en double (double clic) | `pipeline/PipelineService.java:70`, `pages/repos.ts:122` |
| I24 | Analyse sans IA réutilisée après configuration de l'IA | `ingest/AnalysisRepository.java:86` |
| I25 | « Lancer les analyses » sans effet après ajout de la clé du modèle | `settings/SettingsService.java:186` |
| I26 | La relance après JSON invalide dépasse le budget | `llm/LlmClient.java:154`, `javaai/ArchitectureSummaryStep.java:95` |
| I27 | `max_tokens` non envoyé, réponse coupée non détectée | `llm/LlmClient.java:208` |
| I28 | La réduction intermédiaire ne réduit pas sur les gros dépôts (à confirmer en réel) | `javaai/ArchitectureSummaryStep.java:102` |
| I29 | Modèle injoignable : pipeline bloqué longtemps puis étape `DONE` | `quality/QualityStep.java:95` |

### Interface
| Id | Constat | Où |
|---|---|---|
| I30 | La synthèse reste filtrée sur un package | `core/api.service.ts:40` |
| I31 | Données d'une application affichées sous une autre | `pages/analysis/architecture-tab.ts:93` et autres onglets |
| I32 | Un constat de qualité cité par le chat ouvre l'onglet Sécurité | `chat/chat-panel.ts:88` |
| I33 | Réserves sur le diff proposé perdues (`notes`) | `pages/analysis/quality-tab.ts:34` |
| I34 | Fichiers tronqués à 20 000 caractères sans avertissement | `pages/analysis/code-tab.ts:96` |

## Suggestions

| Id | Constat | Où |
|---|---|---|
| S1 | Clones jamais purgés | `pipeline/PipelineService.java:118` |
| S2 | Échec de lecture des langages : valeur connue effacée | `ingest/RepoSyncService.java:145` |
| S3 | Secrets d'environnement recopiés dans `.env` | `settings/SettingsService.java:153` |
| S4 | Paramètre mal typé renvoyé en 500 | `common/ApiExceptionHandler.java:64` |
| S5 | Réponse du modèle badgée « Fait », renvois `[n]` sans correspondance | `chat/ChatService.java:478` |
| S6 | Pas de protection contre l'injection de prompt par le code analysé | `security/SecurityQualificationStep.java:99` |
| S7 | Formule CVSS 3.0 appliquée aux vecteurs 3.1 | `security/Cvss.java:41` |
| S8 | Statut de qualité faux après un échec d'enregistrement | `pages/analysis/quality-tab.ts:69` |
| S9 | Formulaire Paramètres vide au premier affichage (à confirmer) | `pages/settings.ts:112` |
| S10 | Le polling peut redémarrer après avoir quitté la page | `pages/repos.ts:105` |
| S11 | Source « Tableau de bord » mal liée | `chat/chat-panel.ts:84` |
| S12 | Réponses du chat ni défilées ni annoncées | `chat/chat-panel.ts:22` |
| S13 | Tri et arborescence inutilisables au clavier | `pages/catalog.ts:24`, `pages/analysis/code-tab.ts:21` |
| S14 | Faux cycles avec les builders imbriqués | `javaanalysis/JavaMetricsStep.java:151` |
| S15 | Résolution de types : même package avant import explicite | `javaanalysis/JavaSourceParser.java:248` |

## Règles maison et restes du renommage

| Id | Constat |
|---|---|
| R1 | Dossiers interdits `common/` (backend) et `shared/` (front) |
| R2 | Plusieurs fonctions dont le nom ne commence pas par un verbe |
| R3 | `.env.example` et README : `workspace` au lieu de `../workspace` |
| R4 | Six variables non documentées, base de test mal décrite dans `docs/architecture.md` |
| R5 | `NEOANALYZER_GT_DIR` ignoré par quatre tests, constantes en doublon |
| R6 | En-têtes des anciens rapports de banc avec la nouvelle commande ; `graphify-out/` périmé |
