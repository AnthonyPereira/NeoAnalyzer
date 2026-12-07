# Mode démo

Réponses de chat enregistrées, rejouées si le modèle est lent ou indisponible.

- `POC_DEMO_MODE=true` : `POST /api/chat` attend le modèle au plus `POC_CHAT_TIMEOUT_SECONDS` (20 s par défaut) ;
  en cas de dépassement ou d'erreur, la réponse enregistrée dans `chat-answers.json` est renvoyée avec `recorded: true`.
- `POC_DEMO_RECORD=true` : chaque réponse réussie (hors NOT_FOUND) est ajoutée à `chat-answers.json`
  (remplacée si la même question existe déjà pour le même dépôt).
- `POC_DEMO_FILE` : chemin du fichier (défaut `../demo/chat-answers.json`, depuis `backend/`).

Correspondance sur la question normalisée (minuscules, sans accents ni ponctuation).
Préparer l'enregistrement : lancer le backend avec le modèle, `POC_DEMO_RECORD=true`, puis poser les questions de la démo.
