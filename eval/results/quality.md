# Qualité de conception (E5-01, déterministe, sans IA)

Règles : GOD_CLASS (loc > 500 ou méthodes > 30 ou complexité > 80), LONG_METHOD (> 60 lignes), COMPLEX_METHOD (> 15), HIGH_COUPLING (fan-out > 15), CYCLE, DUPLICATION (≥ 20 lignes), LAYER_VIOLATION (contrôleur → dépôt).

| Règle | ecommerce | bankflow |
|---|---|---|
| GOD_CLASS | 0 | 0 |
| LONG_METHOD | 0 | 1 |
| COMPLEX_METHOD | 0 | 0 |
| HIGH_COUPLING | 0 | 2 |
| CYCLE | 1 | 2 |
| DUPLICATION | 0 | 11 |
| LAYER_VIOLATION | 0 | 0 |

## Exemples — ecommerce

- `ecommerce/src/main/java/ecommerce/config/DomainConfig.java:19` — CYCLE — Cycle de dépendances (PACKAGE) : ecommerce.config → ecommerce.domain.security → ecommerce.config

## Exemples — bankflow

- `services/banking-service/src/main/java/com/bankflow/banking/application/transfer/TransferService.java:66` — LONG_METHOD — Méthode trop longue : TransferService.createTransfer (64 lignes)
- `services/banking-service/src/main/java/com/bankflow/banking/api/error/ApiExceptionHandler.java:42` — HIGH_COUPLING — Couplage élevé : ApiExceptionHandler dépend de 20 classes
- `services/banking-service/src/main/java/com/bankflow/banking/domain/money/Currency.java:4` — CYCLE — Cycle de dépendances (PACKAGE) : com.bankflow.banking.domain.money → com.bankflow.banking.domain.money.exception → com.bankflow.banking.domain.money
- `services/analytics-fraud-service/src/main/java/com/bankflow/analytics/infrastructure/security/SecurityConfig.java:26` — DUPLICATION — Bloc dupliqué de 71 lignes entre services/analytics-fraud-service/src/main/java/com/bankflow/analytics/infrastructure/security/SecurityConfig.java:26 et services/notification-service/src/main/java/com/bankflow/notification/infrastructure/security/SecurityConfig.java:26

Pré-audit assisté par IA — ne remplace pas un audit professionnel (ici : règles déterministes uniquement).
