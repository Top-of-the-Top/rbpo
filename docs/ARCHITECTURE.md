# Архитектура Vedu

[Граница системы](#граница-системы) · [Модули API](#модули-api) · [Данные и транзакции](#данные-и-транзакции) · [Проверки](#проверки). Сценарии продукта определены в [USE_CASES.md](USE_CASES.md), проверяемые свойства перечислены в [SECURITY_REQUIREMENTS.md](SECURITY_REQUIREMENTS.md).

## Граница системы

Фактические результаты проверок и их границы находятся в [индексе ЕК3](EVIDENCE_INDEX.md), команды повторного запуска в [VERIFICATION](VERIFICATION.md)

| Компонент | Ответственность | Реализация |
| --- | --- | --- |
| Nginx | Принимает HTTPS, направляет запросы и SSE в API по HTTPS, передаёт части файлов в MinIO. Внутренний маршрут почты закрыт. | [Входные маршруты](../deploy/nginx/default.conf.template) |
| API | Один процесс Spring Boot MVC, REST и GraphQL вызывают сценарии одного модульного монолита. API проверяет сессию, роль и членство. | [Запуск](../backend/api/src/main/java/vedu/VeduApiApplication.java), [маршруты и доступ](../backend/api/src/main/java/vedu/infrastructure/web), [контракт](BACKEND_API.md) |
| Worker | Получает из RabbitMQ идентификатор задания. Запрашивает письмо через внутренний API и передаёт его SMTP. | [Обработчик](../backend/worker/src/main/java/vedu/notifications/MailConsumer.java), [получение письма](../backend/api/src/main/java/vedu/tasks/infrastructure/notifications/MailboxController.java) |
| Shared | Общая библиотека типов сообщений, конфигурации RabbitMQ и клиента публикации. | [Контракты](../backend/shared/src/main/java/vedu/shared/broker/api), [топология](../backend/shared/src/main/java/vedu/shared/broker/internal/BrokerConfig.java) |

Состав сервисов, сети и переменные заданы в [Compose](../docker-compose.yml). Порядок запуска, повторы доставки, DLQ и загрузка частей описаны в [DELIVERY.md](DELIVERY.md).

## Модули API

| Пакет | Сценарии и проверки | Точка входа |
| --- | --- | --- |
| `auth` | Регистрация, вход, выход, повторная отправка кода, ротация токенов. Смена и восстановление пароля расширяют [группу A](USE_CASES.md#группа-a-учётная-запись-и-аутентификация). | [Контроллер](../backend/api/src/main/java/vedu/auth/infrastructure/http/AuthController.java), [сессии](../backend/api/src/main/java/vedu/auth/application/services/SessionService.java) |
| `user` | Профиль, учётные данные, настройка писем о назначениях. Публичный профиль не содержит адреса почты и хэша пароля. | [Сервис](../backend/api/src/main/java/vedu/user/application/UserService.java), [адаптер JDBC](../backend/api/src/main/java/vedu/user/infrastructure/JdbcUsers.java) |
| `teams` | Состав команды, доступ к ней, авторизация подписок и уведомления об изменениях. | [Сервис](../backend/api/src/main/java/vedu/teams/application/TeamService.java), [SSE](../backend/api/src/main/java/vedu/teams/infrastructure/TeamEvents.java) |
| `tasks` | Доска, список, карточка, переходы, история, повторение, подзадачи, комментарии, вложения и уведомление исполнителя. | [Домен](../backend/api/src/main/java/vedu/tasks/domain), [сценарии](../backend/api/src/main/java/vedu/tasks/application), [адаптеры](../backend/api/src/main/java/vedu/tasks/infrastructure) |

Зависимости направлены внутрь каждого пакета по схеме `infrastructure → application → domain`. Прикладной слой объявляет порты. Например, [AccountsConfiguration](../backend/api/src/main/java/vedu/infrastructure/AccountsConfiguration.java) связывает сценарии с адаптерами JWT и шифрования почты. Модуль задач использует [TeamMembership](../backend/api/src/main/java/vedu/teams/application/ports/TeamMembership.java) для проверки членства. Метод `asMember` удерживает блокировку членства до конца операции. Это защищает и открытие SSE от гонки с исключением пользователя.

[ModuleBoundaryTest](../backend/api/src/test/java/vedu/architecture/ModuleBoundaryTest.java) разбирает импорты Java в API, worker и shared. Тест проверяет направление зависимостей между слоями, отсутствие циклов между бизнес-модулями и доступ к брокеру через `shared.broker.api`. Полные имена типов без `import`, рефлексия и межтабличные связи SQL требуют отдельного ревью.

## Данные и транзакции

| Состояние | Что сохраняется и как меняется | Реализация |
| --- | --- | --- |
| Учётная запись | PostgreSQL хранит нормализованную зашифрованную почту, BCrypt-хэш пароля, настройки и версию учётных данных. При смене пароля обновление проверяет прежнюю версию и увеличивает её. | [Схема](../backend/api/src/main/resources/db/migration), [работа с паролем](../backend/api/src/main/java/vedu/auth/application/services/AuthService.java) |
| Подтверждение | Redis хранит назначение и данные попытки на пять минут. HMAC со специальным ключом даёт шесть цифр по идентификатору попытки. Погашение, исчерпание пяти попыток и замена кода используют атомарные операции Redis. | [Выдача](../backend/api/src/main/java/vedu/auth/application/services/OtpService.java), [проверка](../backend/api/src/main/java/vedu/auth/infrastructure/redis/RedisOneTimeRepository.java) |
| Сессия | JWT содержит идентификатор пользователя и сессии, тип и срок. Redis связывает сессию с пользователем и версией учётных данных. Ротация и выход погашают запись через GETDEL. При загрузке защищённого ресурса API сверяет текущую версию в БД. | [Настройки TTL](../backend/api/src/main/resources/application.yaml), [хранилище](../backend/api/src/main/java/vedu/auth/infrastructure/redis/RedisRefreshTokenStore.java) |
| Команда и задача | После проверки членства сервер применяет [матрицу ролей](USE_CASES.md#412-матрицы-прав-и-переходов). Смена статуса требует актуальной версии, история и состояние фиксируются вместе. Уведомление о назначении сохраняется в транзакции с назначением. | [Проектные решения](DESIGN_DECISIONS.md), [запись outbox](../backend/api/src/main/java/vedu/tasks/infrastructure/notifications/AssignmentRows.java) |
| Файлы | PostgreSQL хранит метаданные и сессию загрузки. MinIO хранит содержимое под ключом, созданным сервером. В карточку попадают только готовые объекты. | [Порты](../backend/api/src/main/java/vedu/tasks/application/ports), [обработка вложений](../backend/api/src/main/java/vedu/tasks/infrastructure/attachments) |

## Проверки

Полная сборка требует JDK 25 и отдельных тестовых PostgreSQL, Redis, RabbitMQ и MinIO. Задайте адреса сервисов, учётные данные и одноразовые ключи по [примеру CI](../.gitlab-ci.yml). Для [интеграции с MinIO](../backend/api/src/test/java/vedu/tasks/infrastructure/attachments/MinioStoreTest.java) задайте `VEDU_MINIO_TEST=true`, `MINIO_ENDPOINT`, `MINIO_ACCESS_KEY`, `MINIO_SECRET_KEY`. Разрешайте создание бакета через `VEDU_MINIO_BOOTSTRAP=true` только в одноразовом хранилище.

```sh
cd backend
./gradlew build coverageSummary --continue
```

[Gradle](../backend/build.gradle.kts) проверяет пороги JaCoCo отдельно для API, shared и worker. В каждом модуле требуется не менее 80% по строкам и по ветвям. Результаты доступны в `<модуль>/build/reports/jacoco/test/html/index.html` и `<модуль>/build/reports/jacoco/test/jacocoTestReport.xml`. Команда `coverageSummary` суммирует счётчики XML. Чтобы запустить только матрицу ролей, выполните `./gradlew :api:test --tests vedu.tasks.domain.TaskTest`.

[AuthFlowTest](../backend/api/src/test/java/vedu/auth/infrastructure/AuthFlowTest.java) сверяет маршруты MVC с OpenAPI. Контракты сохраняются в `api/build/reports/openapi.json` и `api/build/reports/schema.graphqls`. [BoardHttpTest](../backend/api/src/test/java/vedu/tasks/infrastructure/BoardHttpTest.java) проверяет REST, GraphQL и SSE, [BoardScenarioTest](../backend/api/src/test/java/vedu/tasks/infrastructure/BoardScenarioTest.java) — права, конкурентную приёмку и число запросов к PostgreSQL.

В [GitLab CI](../.gitlab-ci.yml) Semgrep проверяет Java-код, Trivy ищет уязвимости уровней HIGH и CRITICAL в собранных JAR, Gitleaks проверяет файлы рабочей копии без истории Git. Сквозной сценарий и замер нагрузки описаны в [DELIVERY.md](DELIVERY.md#локальный-стенд).
