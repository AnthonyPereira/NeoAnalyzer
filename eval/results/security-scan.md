# Scan de sécurité déterministe : vérification réelle

Pré-audit automatique (règles E6-01, E6-03, E6-04, E6-05). Aucune valeur de secret n'apparaît dans ce fichier.

## bankflow (branche poc-security-demo) : failles plantées

Taux de détection : **8/8**

| Id | Type | Emplacement | Détectée |
|---|---|---|---|
| V1 | SQL_INJECTION | `CustomerAdminService.java:60` | oui (SQL_INJECTION, CRITICAL) |
| V2 | HARDCODED_SECRET | `application.yaml:73` | oui (SECRET_API_KEY, HIGH) |
| V3 | UNPROTECTED_ENDPOINT | `SecurityConfig.java:69` | oui (PERMIT_ALL, HIGH) |
| V4 | WEAK_PASSWORD_HASH | `ApplicationConfig.java:29` | oui (WEAK_HASH, HIGH) |
| V5 | INSECURE_RANDOM | `RefreshTokenService.java:40` | oui (INSECURE_RANDOM, MEDIUM) |
| V6 | CORS_PERMISSIVE | `SecurityConfig.java:107` | oui (CORS_PERMISSIVE, HIGH) |
| V7 | COMMAND_INJECTION | `AccountController.java:119` | oui (COMMAND_INJECTION, CRITICAL) |
| V8 | SENSITIVE_LOGGING | `LoginService.java:55` | oui (SENSITIVE_LOGGING, MEDIUM) |

Constats par sévérité : {CRITICAL=2, HIGH=4, MEDIUM=13, LOW=14}

## ecommerce (rapport seulement)

Constats par sévérité : {CRITICAL=0, HIGH=3, MEDIUM=9, LOW=5}

Secrets détectés (fichier:ligne, valeur masquée) :

- `ecommerce/src/main/resources/application.properties:3` SECRET_HARDCODED HIGH
- `ecommerce/src/main/resources/application.properties:9` SECRET_HARDCODED HIGH
- `ecommerce/src/main/resources/application.yml:10` SECRET_HARDCODED HIGH
- `ecommerce/src/test/java/ecommerce/domain/service/LoginUseCaseTest.java:25` SECRET_HARDCODED MEDIUM
- `frontend-ecommerce/src/app/login/login/login.spec.ts:82` SECRET_HARDCODED MEDIUM
- `frontend-ecommerce/src/app/login/login/login.spec.ts:99` SECRET_HARDCODED MEDIUM
- `frontend-ecommerce/src/app/login/login/login.spec.ts:115` SECRET_HARDCODED MEDIUM
- `frontend-ecommerce/src/app/login/login/login.spec.ts:130` SECRET_HARDCODED MEDIUM
- `frontend-ecommerce/src/app/login/login/login.spec.ts:145` SECRET_HARDCODED MEDIUM
- `frontend-ecommerce/src/app/login/login/login.spec.ts:160` SECRET_HARDCODED MEDIUM
- `frontend-ecommerce/src/app/services/auth-service.spec.ts:19` SECRET_HARDCODED MEDIUM
- `frontend-ecommerce/src/app/services/auth-service.spec.ts:28` SECRET_HARDCODED MEDIUM

Répartition par règle (bankflow) : {SECRET_HARDCODED=11, PERMIT_ALL=9, CSRF_DISABLED=6, WEAK_HASH=1, SQL_INJECTION=1, SENSITIVE_LOGGING=1, SECRET_API_KEY=1, INSECURE_RANDOM=1, CORS_PERMISSIVE=1, COMMAND_INJECTION=1}

Répartition par règle (ecommerce) : {SECRET_HARDCODED=12, PERMIT_ALL=2, SHOW_SQL=1, MISSING_VALIDATION=1, CSRF_DISABLED=1}
