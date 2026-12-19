# Индекс свидетельств

[Комплект ЕК3](EK3.md) · [Находки](FINDINGS.md) · [Решение](RELEASE_DECISION.md) · [Команды](VERIFICATION.md)

## Кандидат и граница

Код взят из коммита `540b28a241251b941a65d28d24d99d8448044bfa`. Документы в этой ветке дополняют его без изменения кода приложения. Полные ID собранных образов для этого коммита не зафиксированы

Сохранены тесты клиента, линт, сборка, npm audit и SBOM локальной установки на Windows с Node.js `v24.13.0` и npm `11.6.2`. Команды, коды завершения и SHA-256 файлов находятся в метаданных каждого результата

## Цепочки свойств

| ID | Свойство и связи | Код и проверка | Фактический результат и граница |
| --- | --- | --- | --- |
| E-01 | Изоляция команды, T-01, SR-01, D-01 | [TaskService](../backend/api/src/main/java/vedu/tasks/application/TaskService.java), [BoardScenarioTest](../backend/api/src/test/java/vedu/tasks/infrastructure/BoardScenarioTest.java), [BoardHttpTest](../backend/api/src/test/java/vedu/tasks/infrastructure/BoardHttpTest.java) | Проверки есть в коде, сохранённого прогона backend нет |
| E-02 | Пользователь из сессии, T-02, T-03, SR-04, SR-05, SR-07, D-02 | [TaskController](../backend/api/src/main/java/vedu/tasks/infrastructure/http/TaskController.java), [BearerFilter](../backend/api/src/main/java/vedu/infrastructure/web/BearerFilter.java), [BoardHttpTest](../backend/api/src/test/java/vedu/tasks/infrastructure/BoardHttpTest.java) | По коду actor берётся из Principal, результат HTTP-проверки кандидата ещё нужен |
| E-03 | Роли и переходы, T-04, T-05, T-06, SR-02, SR-03, SR-07, D-03 | [Task](../backend/api/src/main/java/vedu/tasks/domain/Task.java), [TaskTest](../backend/api/src/test/java/vedu/tasks/domain/TaskTest.java) | Матрица содержит 4 роли и все пары из 4 статусов, т.е. 64 сценария. Успешный прогон не сохранён |
| E-04 | Причина возврата и защита от гонки, T-07, SR-09, SR-17, D-03 | [TaskService](../backend/api/src/main/java/vedu/tasks/application/TaskService.java), [JdbcTasks](../backend/api/src/main/java/vedu/tasks/infrastructure/persistence/JdbcTasks.java), [BoardScenarioTest](../backend/api/src/test/java/vedu/tasks/infrastructure/BoardScenarioTest.java) | Есть тест одновременной приёмки с единственным следующим экземпляром, результат на стенде ещё нужен |
| E-05 | Повтор кода, сессия и безопасный маршрут, SR-10, SR-11, SR-14, SR-15 | Изменение `c297184`, [api.ts](../frontend/src/api.ts), [api.test.mjs](../frontend/tests/api.test.mjs), [TAP](evidence/2026-12-19/frontend-tests.tap), [метаданные](evidence/2026-12-19/frontend-tests.meta.json) | 7 тестов прошли. Проверены запрос нового challenge, обработка INVALID_CODE и 429, общая ротация, отказ сессии, причина возврата и ограничение Bearer. Ответы сервера подменены |
| E-06 | Причина и версия в запросе клиента, SR-09, SR-17 | [transitionInput](../frontend/src/api.ts), [тест клиента](../frontend/tests/api.test.mjs), [TAP](evidence/2026-12-19/frontend-tests.tap) | Передача версии и обязательность причины подтверждены на клиенте. Запись истории и конкурентное изменение в БД этим не проверяются |
| E-07 | Отзыв доступа и вложения, SR-18, SR-19, SR-20 | [AttachmentReadTest](../backend/api/src/test/java/vedu/tasks/infrastructure/attachments/AttachmentReadTest.java), [TeamEventsTest](../backend/api/src/test/java/vedu/teams/infrastructure/TeamEventsTest.java), [smoke](../deploy/smoke.py) | Код проверок есть, первичного результата для кандидата нет |
| E-08 | Текст не выполняется в браузере, SR-21 | [TaskDialog](../frontend/src/TaskDialog.tsx), [браузерный сценарий](VERIFICATION.md#браузерный-сценарий) | Результат браузерной проверки не сохранён. Наличие JSX само по себе её не заменяет |

Связи SR, T и D определены в [требованиях](SECURITY_REQUIREMENTS.md), [модели угроз](THREAT_MODEL.md) и [решениях](DESIGN_DECISIONS.md)

## Автоматизированные проверки

| ID | Класс | Область и настройки | Сохранённый результат |
| --- | --- | --- | --- |
| E-09 | Сборка и тесты | [CI](../.gitlab-ci.yml), backend build с JaCoCo, frontend lint, test и build | [Тесты](evidence/2026-12-19/frontend-tests.tap), [линт](evidence/2026-12-19/frontend-lint.txt) и [сборка](evidence/2026-12-19/frontend-build.txt) frontend прошли. Сведения о запуске в [test](evidence/2026-12-19/frontend-tests.meta.json), [lint](evidence/2026-12-19/frontend-lint.meta.json) и [build](evidence/2026-12-19/frontend-build.meta.json). Результат backend ещё нужен |
| E-10 | SAST | Semgrep по Java и TypeScript из [CI](../.gitlab-ci.yml), только ERROR | Отчёт кандидата не приложен, отсутствие сигналов других уровней не проверяется |
| E-11 | Секреты | Gitleaks по рабочей копии из [CI](../.gitlab-ci.yml) | Job `19144755605` на `c301e592` завершился с 10 сигналами. Они проверены как хеши исходников, см. [SEC-01](FINDINGS.md#sec-01-хеши-исходников-приняты-за-api-ключи) и [разбор](evidence/2026-12-19/gitleaks-triage.json). Формат метаданных изменён, повторный job ещё нужен. История Git этой командой не проверяется |
| E-12 | SCA | Trivy по библиотекам в JAR, npm audit по frontend | [npm audit](evidence/2026-12-19/frontend-audit.json) вернул 0 известных уязвимостей, [метаданные](evidence/2026-12-19/frontend-audit.meta.json). SCA backend ещё нужен. Trivy в CI ограничен HIGH и CRITICAL |
| E-13 | SBOM | CycloneDX локальной установки frontend, [метаданные](evidence/2026-12-19/frontend-sbom.meta.json) | [SBOM](evidence/2026-12-19/frontend-sbom.json) сохранён, содержит 160 компонентов на Windows. Состав Linux-сборки и backend ещё нужно зафиксировать. SBOM описывает состав, т.е. не заменяет SCA |
| E-14 | Образы | API и worker, системные пакеты и библиотеки | Старая запись IMG-01 требует исходного отчёта, полных ID и связи с кодом, см. [реестр](FINDINGS.md#img-01-сигнал-о-системных-пакетах-образов) |
| E-15 | DAST | [live-сценарий](../frontend/tests/live.mjs), [smoke](../deploy/smoke.py), HTTPS и синтетические аккаунты | Сохранённого прогона нет. Эти сценарии проверяют выбранные запросы и не означают обзор всех REST, GraphQL и SSE |

## Пересмотр

После изменения кода, зависимостей или образа нужно повторить затронутые проверки. Для старого результата следует указать исходный коммит, сравнить изменённые файлы и записать основание переноса. Без этого строка остаётся неподтверждённой
