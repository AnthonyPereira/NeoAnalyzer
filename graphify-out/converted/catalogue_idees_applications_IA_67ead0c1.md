<!-- converted from catalogue_idees_applications_IA.docx -->

CATALOGUE D'IDÉES
Applications intégrant de l'intelligence artificielle
Recueil des concepts, fonctionnalités, cas d'usage et possibilités de regroupement
Version 1.0 — 4 décembre 2026

# 1. Objet du document
Ce document rassemble les idées d'applications utilisant l'intelligence artificielle identifiées à ce stade. Il sert de support de réflexion pour préciser les besoins, comparer les opportunités et décider si certaines fonctionnalités doivent être développées séparément ou réunies dans des applications communes.
Les concepts et fonctionnalités décrits sont des pistes de travail : ils ne constituent pas encore des décisions de réalisation, des spécifications techniques définitives ni des engagements de performance.
# 2. Synthèse des idées
| ID | Application | Domaine | Objectif principal |
| --- | --- | --- | --- |
| 001 | AI Code Analyzer | Développement logiciel | Comprendre le code existant, reconstruire l'architecture et guider la refactorisation. |
| 002 | AI Business Intelligence Analyzer | Analyse d'entreprise | Synthétiser des documents pour comprendre l'activité, les avantages concurrentiels et les problématiques d'une société. |
| 003 | AI IT Portfolio Analyzer | Patrimoine informatique | Analyser les dépôts d'une équipe pour cartographier les stacks, applications, métiers et contributions. |
| 004 | AI Incident Knowledge Base | Production / support | Structurer les historiques de bugs et incidents pour retrouver rapidement des solutions déjà connues. |
| 005 | AI Application Security Auditor | Cybersécurité applicative | Analyser une application pour détecter et expliquer les risques de sécurité. |
| 006 | AI Technology Watch | Veille technologique | Surveiller les stacks de l'entreprise, les vulnérabilités, l'obsolescence et les corrections disponibles. |
# 3. AI Code Analyzer — Rétro-ingénierie et compréhension du code
Domaine : Développement logiciel / Architecture
## Problématique
Sur les applications existantes, notamment anciennes ou peu documentées, comprendre rapidement les responsabilités, les dépendances et les choix d'architecture peut demander beaucoup de temps.
## Concept
Analyser un dépôt ou un projet logiciel pour reconstituer son architecture, générer des diagrammes UML, identifier les problèmes de conception et aider à prioriser les refactorisations.
## Fonctionnalités envisagées — analyse du code
- Importer un projet ou se connecter à un dépôt Git.
- Analyser les classes, interfaces, méthodes, modules et dépendances.
- Identifier les duplications, composants complexes et dépendances circulaires.
- Reconstruire les relations entre les composants.
## Fonctionnalités envisagées — génération UML
- Générer des diagrammes de classes, séquence, composants et packages.
- Représenter les dépendances entre modules et les interactions principales.
- Permettre de relier les éléments des diagrammes au code source correspondant.
## Fonctionnalités envisagées — qualité et refactorisation
- Repérer les problèmes de couplage, de cohésion et de responsabilités.
- Signaler des écarts possibles aux principes SOLID et des risques de maintenabilité.
- Expliquer les problèmes détectés et proposer des stratégies de refactorisation.
- Estimer la complexité et les risques des changements proposés.
- Préparer des propositions de modifications, sans les appliquer automatiquement sans validation.
## Valeur ajoutée et public cible
- Accélérer la prise en main d'un projet existant et produire une documentation technique exploitable.
- Public : développeurs, architectes logiciels, ESN et entreprises disposant d'applications complexes ou anciennes.
## Points à étudier
- Langages et écosystèmes pris en charge ; traitement des projets volumineux.
- Précision des analyses IA et complémentarité avec les outils déterministes d'analyse statique.
- Possibilité de fonctionner avec des modèles locaux et de préserver la confidentialité du code.
# 4. AI Business Intelligence Analyzer — Analyse documentaire d'une entreprise
Domaine : Intelligence économique / Analyse documentaire
## Problématique
Comprendre une entreprise exige souvent de consulter de nombreux documents : présentations, rapports financiers, documents stratégiques, études de marché et rapports d'activité. Leur synthèse peut être longue.
## Concept
Analyser un ensemble de documents fournis afin de produire une synthèse structurée de l'activité, du positionnement, des avantages concurrentiels et des problématiques de l'entreprise.
## Fonctionnalités envisagées — collecte et analyse
- Importer des PDF, documents Word, classeurs Excel et présentations PowerPoint.
- Extraire les informations clés et croiser les éléments entre plusieurs documents.
- Identifier les activités, produits, services, marchés et clients cibles.
## Fonctionnalités envisagées — analyse stratégique
- Identifier les avantages concurrentiels et le positionnement sur le marché.
- Faire ressortir les forces, faiblesses, problématiques et risques.
- Identifier les opportunités de développement et les informations manquantes.
## Fonctionnalités envisagées — restitution
- Générer une synthèse exécutive et une présentation des activités.
- Produire une cartographie des avantages concurrentiels et des enjeux.
- Permettre de poser des questions via un chatbot relié aux documents sources.
## Valeur ajoutée et public cible
- Comprendre rapidement une société sans devoir lire intégralement tous ses documents.
- Public : consultants, directions générales, investisseurs, cabinets de conseil, commerciaux et équipes d'audit.
## Points de vigilance
- Distinguer explicitement les faits présents dans les documents des déductions de l'IA.
- Associer les affirmations importantes à leurs sources, pages ou passages.
- Signaler les contradictions, les données manquantes et les documents potentiellement obsolètes.
# 5. AI IT Portfolio Analyzer — Cartographie du patrimoine informatique
Domaine : Gestion du patrimoine informatique / Architecture / Knowledge Management
## Problématique
Une équipe peut posséder de nombreux dépôts Git développés par différentes personnes et utilisant des technologies variées. Il devient difficile de connaître les applications, leurs liens, les domaines métier et la répartition des connaissances.
## Concept
Analyser les dépôts d'une équipe ou d'une organisation pour reconstruire une vision globale de son patrimoine informatique : stacks, applications, fonctions métier, dépendances et historique des contributions.
## Fonctionnalités envisagées — connexion et inventaire
- Se connecter à GitLab, GitHub ou Bitbucket.
- Analyser les repositories accessibles, les langages, frameworks, dépendances et fichiers de configuration.
- Identifier les pipelines CI/CD et certains éléments de déploiement.
## Fonctionnalités envisagées — compréhension métier et cartographie
- Déduire les fonctionnalités métier à partir du code, des noms, des README et des documents associés.
- Identifier les interactions entre applications et les domaines fonctionnels.
- Générer une cartographie applicative, technique et des dépendances.
## Fonctionnalités envisagées — contributions et connaissances
- Identifier les contributeurs historiques et les projets auxquels ils ont contribué.
- Repérer les zones de connaissance concentrées sur un nombre limité de personnes.
- Permettre de retrouver les contributeurs ayant travaillé sur une fonctionnalité ou un composant.
## Exemples de questions au chatbot
- Quelle application gère les paiements ?
- Quels projets utilisent Spring Boot ou une version ancienne de Java ?
- Quelles applications communiquent avec cette API ?
- Qui a contribué à ce composant ?
- Quelles applications risquent d'être difficiles à maintenir ?
## Valeur ajoutée et points de vigilance
- Donner une vision globale du patrimoine et réduire la dépendance aux connaissances individuelles.
- Public : DSI, responsables techniques, architectes logiciels, ESN et grandes équipes de développement.
- Encadrer l'accès aux dépôts et l'utilisation des données de contribution ; éviter d'utiliser les statistiques comme mesure individuelle de performance.
# 6. AI Incident Knowledge Base — Capitalisation des bugs et incidents
Domaine : Production / Support informatique / Knowledge Management
## Problématique
Les historiques d'incidents et de bugs peuvent être volumineux, peu structurés et difficiles à consulter. Lorsqu'un incident survient en production, une équipe peut refaire toute l'investigation alors qu'une solution existe déjà.
## Concept
Collecter la documentation et les historiques de résolution, les remettre en forme et proposer une recherche en langage naturel ainsi qu'un chatbot pour retrouver rapidement les incidents similaires et les solutions déjà appliquées.
## Fonctionnalités envisagées — collecte
- Importer des rapports d'incidents et comptes rendus techniques.
- Se connecter à Jira, Confluence ou à d'autres outils de ticketing et de documentation.
- Récupérer les historiques de résolution et procédures existantes.
## Fonctionnalités envisagées — structuration
- Extraire les symptômes, composants concernés, causes racines documentées et solutions appliquées.
- Identifier les incidents similaires et les regrouper par catégorie.
- Remettre en forme les documents et conserver les liens vers les sources originales.
## Fonctionnalités envisagées — assistant de résolution
- Permettre de décrire un problème en langage naturel.
- Retrouver les incidents historiques similaires.
- Présenter les causes et solutions précédemment observées, les contrôles à effectuer et les différences éventuelles.
- Fournir les références directes vers les tickets et documents sources.
## Exemple d'utilisation
Un développeur décrit une erreur rencontrée sur une API en production. L'application retrouve plusieurs incidents similaires, expose les solutions documentées et renvoie vers les tickets correspondants.
## Valeur ajoutée et public cible
- Réduire le temps de résolution, les investigations répétitives et la perte de connaissances.
- Public : équipes de développement, production, DevOps, support informatique et DSI.
## Points de vigilance
- Ne pas présenter une solution historique comme nécessairement valide pour le nouvel incident.
- Afficher la date, le contexte, la version applicative et la source de chaque solution.
- Prévoir une validation humaine avant toute action sur la production.
# 7. AI Application Security Auditor — Audit de sécurité applicative
Domaine : Cybersécurité / Développement logiciel
## Problématique
Des vulnérabilités peuvent être présentes dans le code, les dépendances ou l'architecture. Les audits demandent des compétences spécifiques et les problèmes ne sont pas toujours détectés assez tôt.
## Concept
Analyser le code source, les dépendances et certains éléments d'architecture pour détecter, expliquer et prioriser les risques de sécurité.
## Fonctionnalités envisagées — analyse du code
- Détecter les secrets et identifiants exposés.
- Rechercher les injections SQL potentielles et autres défauts de validation des entrées.
- Examiner l'authentification, les sessions et les contrôles d'accès.
- Identifier les mauvaises pratiques de chiffrement et les risques liés aux API.
## Fonctionnalités envisagées — dépendances et architecture
- Identifier les bibliothèques et versions utilisées, y compris les dépendances transitives.
- Repérer les versions associées à des vulnérabilités connues.
- Examiner les communications entre services, les composants sensibles et les frontières de confiance.
## Fonctionnalités envisagées — restitution
- Produire un rapport des vulnérabilités potentielles avec un niveau de criticité.
- Expliquer le risque et référencer les fichiers et lignes concernés.
- Proposer des corrections et prioriser les actions.
- Suivre l'état des constats et des corrections.
## Valeur ajoutée et public cible
- Aider les équipes à obtenir une première évaluation de sécurité et à détecter plus tôt certains problèmes.
- Public : développeurs, architectes, responsables sécurité, ESN et DSI.
## Points de vigilance
- L'IA complète les outils SAST, DAST et d'analyse des dépendances ; elle ne remplace pas un audit de sécurité professionnel.
- Les résultats doivent être vérifiés pour limiter les faux positifs et les vulnérabilités manquées.
- Les tests dynamiques doivent être réalisés uniquement sur des environnements et systèmes autorisés.
# 8. AI Technology Watch — Veille technologique et sécurité des stacks
Domaine : Veille technologique / Cybersécurité / Gestion des dépendances
## Problématique
Les technologies, frameworks et bibliothèques évoluent constamment. De nouvelles vulnérabilités sont publiées, et les équipes ne savent pas toujours si leur propre patrimoine est concerné, ni quelles corrections prioriser.
## Concept
Inventorier les technologies réellement utilisées par l'entreprise, surveiller les vulnérabilités et fins de support, puis identifier les projets impactés et proposer des actions correctives.
## Fonctionnalités envisagées — inventaire technologique
- Se connecter aux repositories et analyser les fichiers de dépendances.
- Identifier langages, frameworks, versions et dépendances transitives.
- Maintenir un inventaire centralisé des technologies utilisées par projet.
## Fonctionnalités envisagées — veille automatisée
- Surveiller les CVE, avis de sécurité des éditeurs et bulletins pertinents.
- Suivre les fins de support (End of Life) et les versions obsolètes.
- Mettre en correspondance les avis publiés avec les composants et versions inventoriés.
## Fonctionnalités envisagées — analyse d'impact
- Identifier les repositories et applications concernés par une vulnérabilité.
- Évaluer la criticité en tenant compte de la version, de l'exploitabilité et du contexte d'utilisation.
- Prioriser les applications et corrections à traiter.
## Fonctionnalités envisagées — assistance à la résolution
- Présenter les versions corrigées et les recommandations des éditeurs.
- Signaler les incompatibilités potentielles et proposer une stratégie de mise à jour.
- Préparer des tickets et des propositions de modification des fichiers de dépendances.
- Suivre les corrections et conserver leur historique.
## Exemple d'utilisation
Une vulnérabilité est publiée sur une bibliothèque. L'application vérifie si l'entreprise utilise une version concernée, identifie les repositories impactés, présente les versions corrigées et prépare les actions à réaliser.
## Valeur ajoutée et public cible
- Transformer une veille générale en veille contextualisée et exploitable.
- Public : DSI, RSSI, DevSecOps, architectes logiciels et équipes de développement.
## Points de vigilance
- S'appuyer sur des sources de vulnérabilités et avis éditeurs fiables et actualisés.
- Ne pas conclure qu'une application est exploitable sur la seule présence d'une dépendance vulnérable : vérifier les conditions d'utilisation et d'exposition.
- Tracer les sources, dates de vérification et règles de priorisation.
# 9. Possibilités de regroupement en applications communes
Les six idées ne nécessitent pas obligatoirement six produits indépendants. Plusieurs partagent des données, des connecteurs et des capacités d'analyse. Il peut être pertinent de concevoir des applications communes, avec des modules activables selon les besoins.
## 9.1 Plateforme de connaissance et d'intelligence du patrimoine informatique
Idées regroupées : 001 AI Code Analyzer + 003 AI IT Portfolio Analyzer.
Objectif : fournir une vision unifiée du code, des applications, des architectures, des technologies, des domaines métier et des dépendances d'une organisation.
- Analyser plusieurs repositories et consolider les résultats au niveau de l'équipe ou de l'organisation.
- Générer une cartographie des applications, des composants et de leurs relations.
- Produire des diagrammes UML et des vues d'architecture à plusieurs niveaux.
- Identifier les stacks et les versions utilisées dans chaque projet.
- Relier les composants aux fonctionnalités métier et aux contributeurs historiques.
- Proposer un chatbot permettant d'interroger l'ensemble du patrimoine informatique.
- Repérer les zones de complexité, de dette technique et de concentration de connaissances.
Bénéfice du regroupement : l'analyse d'un dépôt isolé devient une compréhension globale du système d'information. La cartographie de portefeuille fournit le contexte nécessaire à l'analyse détaillée du code.
## 9.2 Plateforme de support intelligent et de capitalisation technique
Idées regroupées : 004 AI Incident Knowledge Base + une partie de 003 AI IT Portfolio Analyzer.
Objectif : aider les équipes à résoudre les incidents en tenant compte de la documentation historique et de la connaissance du patrimoine applicatif.
- Centraliser les tickets, rapports, procédures et comptes rendus d'incidents.
- Relier les incidents aux applications, services, composants et versions concernés.
- Retrouver des incidents similaires et leurs solutions documentées.
- Identifier les équipes ou contributeurs historiquement associés à un composant.
- Fournir un assistant conversationnel avec réponses sourcées.
- Enrichir la base de connaissances après chaque incident résolu, avec validation humaine.
Bénéfice du regroupement : une réponse peut tenir compte non seulement du texte d'un ancien ticket, mais aussi de l'application, de sa version, de son architecture et de ses dépendances.
## 9.3 Plateforme DevSecOps et gestion continue des risques
Idées regroupées : 005 AI Application Security Auditor + 006 AI Technology Watch + une partie de 001 et 003.
Objectif : combiner l'analyse de sécurité du code et de l'architecture avec une surveillance continue des technologies et vulnérabilités affectant les applications.
- Inventorier les applications, leurs stacks et leurs dépendances.
- Analyser le code et l'architecture pour repérer les défauts de sécurité potentiels.
- Surveiller les CVE, avis éditeurs, versions corrigées et fins de support.
- Identifier les projets réellement concernés par une alerte.
- Prioriser les risques selon la criticité, l'exposition et le contexte d'utilisation.
- Proposer des corrections et générer des tickets de remédiation.
- Suivre les constats jusqu'à leur correction et conserver les preuves.
Bénéfice du regroupement : l'entreprise obtient une vision contextualisée du risque : la veille détecte une alerte, l'inventaire trouve les projets concernés et l'audit aide à comprendre les problèmes dans le code.
## 9.4 Assistant d'analyse d'entreprise et de préparation de mission
Idée regroupée : 002 AI Business Intelligence Analyzer, avec des extensions possibles vers les autres modules.
Objectif : analyser les documents d'une société pour préparer une mission, un audit, une proposition commerciale ou une prise de décision.
- Analyser les documents fournis et produire une synthèse exécutive.
- Identifier les activités, marchés, avantages concurrentiels et problématiques.
- Faire ressortir les enjeux numériques et technologiques lorsqu'ils sont documentés.
- Identifier les informations manquantes et les questions à poser.
- Créer un espace de questions-réponses sourcé sur les documents.
Bénéfice du regroupement : un outil d'analyse documentaire métier peut rester indépendant, tout en pouvant être connecté à des modules IT lorsqu'un audit ou une mission concerne le système d'information.
## 9.5 Vision cible : une suite modulaire plutôt qu'un produit monolithique
À terme, les regroupements précédents pourraient constituer une suite composée de plusieurs applications métier partageant un socle technique commun. Il n'est pas nécessaire de tout développer en une seule fois.
- Socle commun : gestion des utilisateurs, organisations, droits, espaces de travail et audit des accès.
- Connecteurs communs : GitLab, GitHub, Bitbucket, Jira, Confluence et sources documentaires.
- Moteur documentaire : ingestion, extraction, indexation, recherche sémantique et citations des sources.
- Couche IA : modèles, orchestration, outils spécialisés et politiques de validation.
- Catalogue de connaissances : applications, composants, technologies, incidents, vulnérabilités et documents.
- Restitution commune : tableaux de bord, rapports, recherche et assistants conversationnels.
Cette architecture permettrait de mutualiser les investissements sans mélanger les responsabilités métier. Chaque module pourrait être déployé, autorisé et commercialisé séparément si nécessaire.
# 10. Comparaison des regroupements
| Regroupement | Idées sources | Finalité | Complexité indicative |
| --- | --- | --- | --- |
| A — Intelligence du patrimoine IT | 001 + 003 | Cartographie, compréhension du code et des applications | Élevée |
| B — Support intelligent | 004 + partie de 003 | Recherche de solutions historiques contextualisées | Élevée |
| C — DevSecOps et risques | 005 + 006 + parties de 001/003 | Détection, contextualisation et suivi des risques | Élevée |
| D — Analyse d'entreprise | 002 | Synthèse documentaire et analyse stratégique | Moyenne |
| E — Suite modulaire | A + B + C + D | Socle commun avec modules indépendants | Très élevée |
Les niveaux de complexité sont indicatifs et relatifs : ils devront être réévalués après définition du périmètre, des sources de données, des exigences de sécurité et des intégrations attendues.
# 11. Socle technique et capacités transversales à étudier
- LLM : compréhension de documents et de code, synthèse, classification et assistance conversationnelle.
- RAG : interrogation de bases documentaires et techniques avec restitution des sources.
- Analyse déterministe : parsing de code, analyse statique, inventaire de dépendances et règles de sécurité.
- Agents spécialisés : orchestration de tâches d'analyse, de collecte et de vérification.
- Connecteurs : GitLab, GitHub, Bitbucket, Jira, Confluence et espaces documentaires.
- Sécurité : contrôle d'accès par organisation et projet, chiffrement, journalisation et cloisonnement des données.
- Déploiement : évaluer les options cloud, on-premise et modèles locaux selon la sensibilité des données.
- Traçabilité : conserver les sources, dates d'analyse, versions analysées, résultats et validations humaines.
# 12. Critères d'évaluation et de priorisation
Chaque idée ou regroupement pourra être évalué selon les critères suivants :
- Valeur métier : importance et fréquence du problème résolu.
- Gain de temps : réduction du travail manuel ou des investigations répétitives.
- Faisabilité technique : disponibilité des données, qualité des connecteurs et maturité des outils.
- Complexité de développement : périmètre, intégrations, traitements et maintenance.
- Coût d'exploitation : infrastructure, modèles IA, stockage et appels externes.
- Confidentialité : sensibilité du code, des documents et des données d'entreprise.
- Fiabilité : capacité à justifier les résultats, citer les sources et limiter les erreurs.
- Potentiel de commercialisation : nombre de clients concernés, différenciation et modèle économique.
# 13. Prochaines étapes proposées
- Valider les regroupements fonctionnels et déterminer si les modules doivent être indépendants ou intégrés.
- Choisir un premier cas d'usage limité, avec un résultat mesurable.
- Identifier les sources de données et les droits d'accès nécessaires.
- Définir les utilisateurs cibles et les parcours principaux.
- Établir une preuve de concept avec un jeu de données maîtrisé.
- Mesurer la qualité des résultats, le temps gagné et le coût d'exploitation.
- Décider ensuite du périmètre produit et de l'architecture cible.
# 14. Historique et statut du catalogue
Version 1.0 — 4 décembre 2026. Cette version rassemble six idées initiales et propose des regroupements fonctionnels. Les regroupements sont des pistes d'architecture produit, pas des décisions définitives.