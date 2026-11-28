# Лабораторна №11 — Auditing

До каталогу додано аудит трьох сутностей, історію змін та CSV-імпорт послуг через Spring Batch. Додатково реалізовано історію на рівні PostgreSQL через тригер.

## Аудит та історія

| Файли в `catalog-service/src/main/java/com/autoservice/` | Призначення |
| --- | --- |
| `audit/AuditableEntity.java`, `config/AuditingConfig.java` | Spring Data JPA заповнює `createdAt`, `createdBy`, `updatedAt`, `updatedBy`. |
| `audit/CurrentAuditor.java` | Автор із SecurityContext: `preferred_username` для JWT/OIDC або ім’я автентифікованого користувача. Без користувача, для anonymous та неавтентифікованого контексту використовується `system`. |
| `entity/ServiceItem.java`, `Workshop.java`, `Mechanic.java` | Три сутності з audit fields та `@Audited`. Майстерні й механіки мають невеликі адміністративні довідники. |
| `audit/AuditRevision.java`, `AuditRevisionListener.java` | Номер ревізії, час та автор транзакції. |
| `audit/EntityHistory.java`, `controller/HistoryController.java` | Версії ADD, MOD, DEL із даними сутності; доступ лише ADMIN. |
| `controller/AuditDirectoryController.java` | Створення та зміна майстерень і механіків, доступ лише ADMIN. |

Історія читається через `GET /api/admin/history/{type}/{id}`, де `type`: `services`, `workshops` або `mechanics`. Кожна версія містить `revision`, `time`, `author`, `operation`, `data`. Для видалення Envers зберігає останній стан. Невідомий тип дає 400, відсутня історія — порожній список.

`ServiceItem.importSource` виключене через `@NotAudited`: ім’я завантаженого файлу є технічною інформацією, а не зміною послуги. Зміна лише цього поля оновлює audit fields, але не створює нової ревізії. Самі audit fields також не дублюються в таблицях Envers; автор і час кожної версії зберігаються в `audit_revisions`.

Для старих рядків міграція задає автора `migration`, час виконання міграції та код `legacy-{id}`. Попередня історія не відновлюється заднім числом. Нові послуги з REST отримують унікальний код автоматично; CSV задає сталий код для пошуку й оновлення.

Довідники: `POST /api/admin/directory/workshops` з полями `name`, `address`; `POST /api/admin/directory/mechanics` з полями `name`, `specialty`. Оновлення — `PUT` на ті самі шляхи з `/{id}`. У відповіді доступні audit fields.

## CSV-імпорт

`config/CatalogImportConfig.java` визначає job, step та окремий обмежений executor. Job не запускається автоматично зі стартом застосунку.

- `FlatFileItemReader` читає UTF-8 CSV по рядках, перевіряє заголовок і зберігає номер рядка.
- `CatalogRowProcessor` перевіряє код, числа та наявні правила `ServiceRequest`. Нову послугу створює, наявну знаходить за кодом і змінює, незмінену відфільтровує через `null`.
- `CatalogImportWriter` зберігає послуги через JPA, щоб працювали audit fields та Envers, і записує події outbox. Повтор коду всередині chunk не створює другу послугу.
- `ImportSkipLog` логує номер і причину кожного пропущеного рядка. Пропускаються помилки структури CSV та бізнес-валідації. Перевищення ліміту або неочікувана помилка БД завершує job зі статусом FAILED. Попередні підтверджені chunks залишаються в БД.
- `ImportIdentity` встановлює автора `batch:serviceImport` на робочому потоці й очищає контекст після job. Людина, яка запустила імпорт, окремо зберігається в параметрі `requestedBy`.

Формат CSV та приклад знаходяться в `requests/lab11-services.csv`:

```csv
code,name,description,price,durationMinutes
oil-change,Заміна масла,Заміна моторної оливи,500.00,45
```

Код складається з латинських літер, цифр, `_` та `-`, довжина до 64 символів. Ціна додатна, до двох знаків після крапки; тривалість — 1–1440 хвилин. Для тривалості понад 60 хвилин опис обов’язковий. Текст із комою береться в подвійні лапки. Заголовок має точно відповідати прикладу.

### REST

`POST /api/admin/imports` приймає multipart-поле `file` і повертає **202** з `executionId`. Обробка продовжується на окремому потоці. `GET /api/admin/imports/{executionId}` повертає `status`, `exitCode`, `read`, `write`, `filter`, `skip`. Обидва endpoints доступні лише ADMIN, невідомий id дає 404.

SHA-256 вмісту визначає файл незалежно від його назви. Повтор без дозволу повертає **409**, зокрема після невдалого або примусового попереднього запуску. `POST /api/admin/imports?rerun=true` створює новий JobInstance. Він читає файл з початку; уже застосовані незмінені записи фільтруються. Звичайний restart для цього job вимкнений, свідомий повтор завжди задається через `rerun=true`.

`ImportFiles` відхиляє шляхи, `..`, зворотні слеші, двокрапки, керівні символи, порожні файли й розширення, відмінне від `.csv`. Оригінальна назва не використовується як шлях: файл зберігається з випадковим ім’ям у налаштованій папці. Неприйняті повторні завантаження видаляються. Прийняті файли залишаються для перевірки; папка `data/imports/` виключена з Git.

| Параметр у `application.yml` | Змінна середовища | Типове значення |
| --- | --- | --- |
| `catalog.import.directory` | `CATALOG_IMPORT_DIRECTORY` | `./data/imports` у робочій папці застосунку |
| `catalog.import.chunk-size` | `CATALOG_IMPORT_CHUNK_SIZE` | 100 |
| `catalog.import.skip-limit` | `CATALOG_IMPORT_SKIP_LIMIT` | 20 |
| `catalog.import.queue-capacity` | `CATALOG_IMPORT_QUEUE_CAPACITY` | 4 |

Один job виконується за раз у потоці `catalog-import-`. Максимальний файл — 50 MB, multipart-запит — 51 MB. CSV читається порціями, а не повністю в пам’ять.

## Міграції та додатковий пункт

`008-auditing.yaml` створює довідники, audit fields, `audit_revisions` та три таблиці `*_aud`. `009-spring-batch.yaml` створює `BATCH_*` і послідовності. SQL-схеми взято з Spring Batch 5.2.6, для PostgreSQL та H2 окремо.

`spring.jpa.hibernate.ddl-auto=validate`, `spring.batch.jdbc.initialize-schema=never`. Схему створює тільки Liquibase.

`010-database-history.yaml` застосовується лише для PostgreSQL: функція `record_service_item_change()` та тригер записують INSERT, UPDATE, DELETE в `service_item_db_history`. Зберігаються старий і новий рядок у JSONB, час та користувач БД. Цей користувач — обліковий запис PostgreSQL, а не JWT-користувач; автора дії застосунку фіксує Envers. Тригер працює й для прямих SQL-змін, які JPA auditing та Envers не бачать.

```sql
SELECT created_at, created_by, updated_at, updated_by FROM service_items;
SELECT service_id, operation, changed_at, database_user, old_data, new_data
FROM service_item_db_history ORDER BY id;
```

## Перевірка

```bash
./mvnw clean install -Pintegration-tests
```

Тести перевіряють автора зі SecurityContext і сценарій без користувача, історію трьох сутностей, видалення, `@NotAudited`, обмеження ADMIN, створення/оновлення/фільтр CSV, skip і його ліміт, збереження попереднього chunk, статус, повтор файлу, `rerun`, однакові коди та path traversal. У тестовому профілі chunk size і skip limit дорівнюють 2. Збережено перевірку unit-покриття з попередніх робіт.

`PostgresAuditingIntegrationTest` додатково перевіряє тригер на прямому SQL та сумісність із Envers. Для окремої порожньої тестової PostgreSQL цей тест і звичайні інтеграційні перевірки запускаються так:

```bash
RUN_POSTGRES_TESTS=true ./mvnw -pl catalog-service -am verify -Pintegration-tests \
  -Dspring.datasource.url=jdbc:postgresql://localhost:55432/autoservice_test \
  -Dspring.datasource.username=autoservice \
  -Dspring.datasource.password=autoservice_dev \
  -Dspring.datasource.driver-class-name=org.postgresql.Driver
```

Тестова база має існувати до запуску. Інтеграційні тести очищають її дані, тому для них використовується окрема БД. Без `RUN_POSTGRES_TESTS=true` два PostgreSQL-тести пропускаються; дві наявні перевірки RabbitMQ також потребують окремого запуску з брокером.

HTTP-приклади для токена, довідників, history, завантаження CSV та статусу знаходяться в `requests/lab11.http`.
