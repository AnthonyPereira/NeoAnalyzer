# POC Neosoft : intelligence du code et du patrimoine IT

POC qui se branche sur des dépôts GitHub pour inventorier les applications (stacks, dépendances, domaine métier),
expliquer l'architecture d'une application Java (diagrammes UML, problèmes de conception), produire un pré-audit de
sécurité priorisé et répondre à des questions via un chatbot sourcé.

Backend Spring Boot 4.2 (Java 21, SQLite), front Angular. Contrats techniques : `docs/architecture.md`.

## Prérequis

- Java 21 ou plus
- Node 22 ou plus

## Configuration

```bash
cp .env.example .env
```

Variables du fichier `.env` (jamais commité, aucun secret dans `.env.example`) :

| Variable | Rôle |
|---|---|
| `GITHUB_TOKEN` | jeton d'accès GitHub |
| `GITHUB_USER` | compte analysé (défaut `AnthonyPereira`) |
| `LLM_BASE_URL` | URL de base de l'API compatible OpenAI (ex. `https://hote/v1`) |
| `LLM_API_KEY` | clé de l'API (laisser vide si inutile) |
| `LLM_MODEL` | nom du modèle |
| `LLM_CONTEXT_TOKENS` | taille de contexte du modèle (défaut 32000) |
| `LLM_OUTPUT_RESERVE` | tokens réservés à la réponse (défaut 4000) |
| `LLM_JSON_MODE` | mettre `false` si l'endpoint refuse `response_format` (JSON mode) ; le JSON reste validé côté serveur (défaut `true`) |
| `LLM_TIMEOUT_SECONDS` | délai d'attente d'un appel au modèle (défaut 60) |
| `EMBEDDINGS_MODEL` | modèle d'embeddings, si disponible |
| `POC_WORKSPACE_DIR` | dossier des clones locaux (défaut `workspace`) |

Sans `LLM_BASE_URL` et `LLM_MODEL`, l'IA est désactivée : les analyses déterministes restent disponibles.

## Lancement

Backend (http://localhost:8080, santé : `/api/health`) :

```bash
cd backend && ./mvnw spring-boot:run
```

Front (http://localhost:4200) :

```bash
cd frontend && npm install && npm start
```

## Tests

```bash
cd backend && ./mvnw test
```

## Façon de travailler

Gitflow, stories et règles d'architecture : voir `CLAUDE.md`.
