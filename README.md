# Лабораторна №10 — Resilience

До викликів каталогу додано Retry та Circuit Breaker. Створення послуги підтримує ключ ідемпотентності. Фонову перевірку журналу подій захищено спільним блокуванням у БД.

## Що реалізовано

| Частина | Файли та зміни |
| --- | --- |
| Стійкість викликів | `reporting-service/.../catalog/ResilientCatalogLookup.java` реалізує три порти з попередньої роботи й огортає вибраний HTTP або gRPC клієнт. Контролер бізнес-дій не змінено. |
| Повторні спроби | `TemporaryCatalogFailure` дозволяє повтор лише для тимчасових помилок. HTTP: проблеми з’єднання, 408, 429, 502–504. gRPC: UNAVAILABLE, DEADLINE_EXCEEDED, RESOURCE_EXHAUSTED. Решта помилок не повторюються. |
| Circuit Breaker | Спільний для трьох дій. 404 не враховується як збій. У розімкненому стані запити не доходять до клієнта; після паузи виконуються пробні виклики. |
| Відхилення виклику | Fallback створює окремий `CatalogCircuitOpen`. `CatalogLookupErrors` повертає 503 з поясненням призупинення викликів. Звичайна недоступність залишається `CatalogUnavailable`. |
| Логи | `config/CatalogResilienceLogs.java` записує кожну повторну спробу та зміну стану Circuit Breaker. |
| Ідемпотентність | `catalog-service/.../idempotency/`: аспект для `POST /api/services`, транзакційне збереження відповіді в `creation_requests`. Ключ складається з JWT subject користувача та заголовка `Idempotency-Key`. |
| Планове завдання | `reporting-service/.../service/CatalogEventAudit.java` кожні 30 секунд записує кількість отриманих подій у `catalog_audit_runs`. `ScheduledLockConfig` використовує JDBC ShedLock і час БД. |
| Міграції | `006-creation-requests.yaml` у каталозі; `007-scheduled-lock.yaml` у сервісі звітів. |

Java-шляхи в таблиці починаються з `src/main/java/com/autoservice/`.

## Поведінка POST

Перший запит з ключем створює послугу й зберігає статус 201, `Location` та тіло відповіді. Повторний запит того самого користувача повертає збережену відповідь. Однаковий ключ іншого користувача є окремим запитом. Доступ до створення та повторної відповіді має роль ADMIN.

Запис ключа, створення послуги й подія outbox належать одній транзакції. Паралельні запити з однаковим ключем блокуються на рядку БД. Виняток або відповідь 5xx відкочує транзакцію, тому повтор залишається можливим. Без заголовка зберігається звичайна поведінка. Порожній ключ або ключ довший за 200 символів дає 400. При повторі використовується перша відповідь, навіть якщо тіло нового запиту відрізняється.

## Налаштування

Параметри містяться в `reporting-service/src/main/resources/application.yml` і можуть задаватися змінними середовища.

| Змінна | Типове значення |
| --- | --- |
| `CATALOG_RETRY_ATTEMPTS` | 3 спроби разом із першою |
| `CATALOG_RETRY_WAIT` | 200ms |
| `CATALOG_CIRCUIT_WINDOW` | 10 викликів |
| `CATALOG_CIRCUIT_MIN_CALLS` | 5 викликів |
| `CATALOG_CIRCUIT_THRESHOLD` | 50% збоїв |
| `CATALOG_CIRCUIT_WAIT` | 10s |
| `CATALOG_CIRCUIT_PROBES` | 2 пробні виклики |
| `MAINTENANCE_CRON` | `*/30 * * * * *` |
| `MAINTENANCE_LOCK_MIN` | PT25S |
| `MAINTENANCE_LOCK_MAX` | PT1M |
| `INSTANCE_ID` | випадковий UUID інстансу |

Retry огортає Circuit Breaker: кожна спроба враховується окремо. Відхилені виклики не повторюються. Таймаути HTTP та deadline gRPC залишилися з лабораторної №9 (`CATALOG_CONNECT_TIMEOUT_MS`, `CATALOG_READ_TIMEOUT_MS`, `CATALOG_DEADLINE_MS`).

`lock-at-most` обмежує час блокування після аварії процесу й має перевищувати максимальну тривалість завдання. `lock-at-least` не дозволяє двом інстансам послідовно виконати той самий короткий запуск. Інстанс, який не отримав блокування, пропускає виконання. Завдання має завершитися до `lock-at-most`; перевищення цього часу допускає паралельне виконання.

## Перевірка

Повна збірка з тестами та встановленням спільного контракту:

```bash
./mvnw clean install -Pintegration-tests
```

`CatalogResilienceTest` перевіряє реальні Spring AOP-декоратори: повтори трьох дій, обмеження спроб, 404, постійні помилки, перехід OPEN → HALF_OPEN → CLOSED та 503 без виклику клієнта. Тести HTTP/gRPC з попередньої роботи перевіряють транспортні помилки й таймаути.

`CatalogIntegrationTest` перевіряє ідемпотентний POST через захищений HTTP-контролер. `CreationRequestsTest` перевіряє одночасні запити, відкат і повтор після помилки та 5xx.

`TwoInstancesTest` запускає два окремі процеси `ReportingApplication` на різних HTTP-портах зі спільною H2 через TCP. Перевіряється відсутність подвійних запусків у журналі та продовження роботи другим інстансом після зупинки першого. Логи процесів знаходяться в `reporting-service/target/shedlock-node-a.log` і `shedlock-node-b.log`. Дві наявні перевірки RabbitMQ запускаються окремо зі справжнім брокером; без відповідної змінної середовища вони пропускаються.

Приклад двох інстансів зі спільною PostgreSQL після запуску інфраструктури через `docker compose up -d --wait`:

```bash
INSTANCE_ID=node-a ./mvnw -pl reporting-service spring-boot:run \
  -Dspring-boot.run.arguments="--server.port=8082 --spring.quartz.auto-startup=false"
```

В іншому терміналі:

```bash
INSTANCE_ID=node-b ./mvnw -pl reporting-service spring-boot:run \
  -Dspring-boot.run.arguments="--server.port=8083 --spring.quartz.auto-startup=false"
```

У цьому прикладі старі Quartz-завдання вимкнені, працює новий метод `@Scheduled` з ShedLock. Журнал виконань і стан блокування:

```bash
docker compose exec postgres psql -U autoservice -d autoservice \
  -c 'SELECT executed_at, instance_id, event_count FROM catalog_audit_runs ORDER BY id DESC LIMIT 10;' \
  -c 'SELECT * FROM shedlock;'
```

Приклади POST і трьох бізнес-дій знаходяться в `requests/lab10.http`. Для HTTP каталог працює на 8080, звіти — на 8082. Для gRPC каталог запускається з `CATALOG_GRPC_ENABLED=true`, звіти — з `CATALOG_TRANSPORT=grpc`.
