# Проверки бэкенда

[Сборка](#сборка) · [Анализаторы](#анализаторы) · [Локальная проверка](#локальная-проверка). Все команды GitLab описаны в [конфигурации CI](../.gitlab-ci.yml), запуск отдельного стенда — в [DELIVERY.md](DELIVERY.md).

## Сборка

| Шаг | Что требуется |
| --- | --- |
| Runner | Изолированная сеть на задание, поддержка контейнеров и сервисов, доступ к реестрам образов, Gradle, Maven Central, базе Trivy и правилам Semgrep. |
| Сервисы | PostgreSQL 17, Redis 8, RabbitMQ 4.3.6 и MinIO. CI запускает пустые хранилища и генерирует отдельные ключи JWT, OTP, шифрования почты и связи с worker. |
| Тесты | В каталоге `backend` команда `./gradlew --no-daemon build` запускает все три модуля на JDK 25. Профиль `test` разрешает HTTP внутри тестового процесса и изолирует ключи лимитов Redis между запусками. При ручном запуске API вне Compose включите TLS и укажите сертификат и закрытый ключ по образцу [рабочего сервиса](../docker-compose.yml). [Тест рабочего режима](../backend/api/src/test/java/vedu/auth/infrastructure/ProductionWebTest.java) отдельно проверяет требование HTTPS и закрытие документации. |
| MinIO | Для [реального интеграционного сценария](../backend/api/src/test/java/vedu/tasks/infrastructure/attachments/MinioStoreTest.java) нужны `VEDU_MINIO_TEST=true`, `MINIO_ENDPOINT`, `MINIO_ACCESS_KEY`, `MINIO_SECRET_KEY`. В CI параметр `VEDU_MINIO_BOOTSTRAP=true` разрешает создать бакет в одноразовом сервисе. Локально используйте отдельное тестовое хранилище. |
| Артефакты | JUnit XML по каждому модулю, исполняемые JAR API и worker, [описание REST](BACKEND_API.md) в формате OpenAPI 3.1 и объединённая схема GraphQL. Тесты сохраняют `openapi.json` и `schema.graphqls` в `backend/api/build/reports/`. Срок хранения в CI — три дня. |

## Анализаторы

| Проверка | Область и условие отказа | Отчёт |
| --- | --- | --- |
| [Semgrep](https://docs.semgrep.dev/cli-reference) 1.189.0 | Java-код трёх модулей, набор `p/java`. Находка уровня ERROR или сбой запуска останавливает проверку. | `semgrep.json` |
| [Trivy](https://trivy.dev/docs/latest/coverage/language/java/) 0.77.0 | `trivy rootfs` проверяет библиотеки внутри двух собранных JAR. При HIGH, CRITICAL, ошибке загрузки базы или отсутствии списка пакетов проверка завершается с ошибкой. | `trivy.json` |
| [Gitleaks](https://github.com/gitleaks/gitleaks#dir) 8.30.1 | Режим `dir` проверяет файлы текущей рабочей копии без истории Git. Обнаруженный секрет блокирует проверку. Значения скрыты через `--redact`. | `gitleaks.json` |

## Локальная проверка

Запуск выполнен локально с контейнерами проверок. YAML разобран через PyYAML, команды проверены через `sh -n`. Удалённый pipeline в GitLab не запускался. Набор правил и база уязвимостей меняются при обновлении источников.

| Проверка | Результат |
| --- | --- |
| Gradle с MinIO | 191 тест, включая 170 в API, 13 в shared и 8 в worker. Ошибок и пропусков нет. |
| Swagger | 44 операции на 35 маршрутах, 48 схем. [Тест контракта](../backend/api/src/test/java/vedu/auth/infrastructure/AuthFlowTest.java) сверяет пути и успешные ответы с зарегистрированными методами Spring MVC. |
| GraphQL | [Экспорт](../backend/api/src/test/java/vedu/VeduApiApplicationTests.java) из схемы запущенного API содержит шесть запросов и семь мутаций. Имена, типы и аргументы совпадают с [исходными SDL](../backend/api/src/main/resources/graphql). |
| Semgrep | 20 правил уровня ERROR на 124 файлах Java, находок нет. |
| Gitleaks | Находок в проверенных файлах нет. |
| Trivy | Первый отчёт по двум JAR содержал 28 записей HIGH и CRITICAL, включая повторения одних и тех же библиотек в API и worker. После обновления [Spring Boot](../backend/build.gradle.kts) повторный анализ обоих JAR охватил 147 записей пакетов и не нашёл записей этих уровней. |

Обновления применились через [Spring Boot BOM 4.1.4](https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot-dependencies/4.1.4/spring-boot-dependencies-4.1.4.pom). Версии проверены по содержимому собранных архивов и отчёту Trivy.

| Библиотека | До | После |
| --- | --- | --- |
| Jackson 2 Core и Databind | 2.21.5 | 2.21.9 |
| Jackson 3 Core и Databind | 3.1.5 | 3.1.9 |
| Tomcat Embed Core | 11.0.24 | 11.0.30 |
| RabbitMQ Java Client | 5.30.0 | 5.37.1 |
| Guava внутри GraphQL Java | 32.1.2-jre | 33.8.0-jre |
