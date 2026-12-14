# Check-list sécurité avant une démo

À dérouler avant toute présentation ou partage d'écran.

## Secrets déjà présents dans les dépôts

- [ ] Le dépôt public `ecommerce` contient des secrets réels dans `src/main/resources/application.properties` (lignes 3 et 9). Ne jamais écrire ni montrer leur valeur. Ils sont à changer (rotation) côté infrastructure, car ils sont lisibles publiquement. NeoAnalyzer les signale en les masquant.
- [ ] Le scan signale d'autres secrets de moindre gravité dans `ecommerce` (fichiers de test, `application.yml`) : vérifier à l'écran qu'ils sont masqués avant de montrer le rapport.
- [ ] Relire les dépôts privés avant de les montrer (fichiers, extraits de code affichés dans l'onglet Code et dans les sources du chat).

## Branche de démonstration

- [ ] `poc-security-demo` (failles plantées de `bankflow`) reste locale : jamais fusionnée, jamais poussée (ni `main`, ni autre distant). Vérifier : `git -C workspace/gt/bankflow branch -r --contains poc-security-demo` ne renvoie rien.
- [ ] Les secrets de cette branche sont factices ; les montrer uniquement masqués.

## Configuration

- [ ] `.env` jamais partagé, jamais à l'écran, jamais commité (`git status` ne doit pas le lister).
- [ ] `GITHUB_TOKEN` et `LLM_API_KEY` ne figurent dans aucun log ni capture d'écran.
- [ ] Données limitées aux dépôts du compte `AnthonyPereira` ; aucun dépôt d'un collègue ou de Neosoft sans accord explicite.

## Contrôle de l'écran avant de commencer

- [ ] Parcourir : tableau de bord, fiche `ecommerce` (onglet Code), rapport de sécurité de `bankflow-security-demo`, onglet « Appels IA » (extraits de prompts) et réponses du chat : aucune valeur de secret en clair (forme attendue `sk-****9f2`).
- [ ] Ouvrir `demo/chat-answers.json` : aucune valeur de secret.
- [ ] Le bandeau « Pré-audit assisté par IA — ne remplace pas un audit de sécurité professionnel. » est visible sur le rapport.
- [ ] Fermer terminaux, éditeurs et onglets montrant `.env` ou les logs de démarrage.
