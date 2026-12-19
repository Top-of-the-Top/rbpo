# Проектные решения

[Требования](SECURITY_REQUIREMENTS.md) · [Угрозы](THREAT_MODEL.md) · [Свидетельства](EVIDENCE_INDEX.md) · [Допуск](RELEASE_DECISION.md)

## Приоритетные связи

| Решение | Угрозы | Требования | Проверки |
| --- | --- | --- | --- |
| D-01 | T-01 | SR-01 | [E-01](EVIDENCE_INDEX.md#цепочки-свойств) |
| D-02 | T-02, T-03 | SR-04, SR-05, SR-07 | [E-02](EVIDENCE_INDEX.md#цепочки-свойств) |
| D-03 | T-04, T-05, T-06, T-07 | SR-02, SR-03, SR-07, SR-09, SR-17 | [E-03 и E-04](EVIDENCE_INDEX.md#цепочки-свойств) |

### D-01 Проверка членства перед доступом к ресурсу команды

Доска, задача и файл открываются по ID. Одного знания ID недостаточно для доступа, т.к. пользователь должен состоять в нужной команде

В [TaskService](../backend/api/src/main/java/vedu/tasks/application/TaskService.java) операции проходят через `teams.asMember`. При чтении и записи задачи её ID дополнительно связан с ID команды в [JdbcTasks](../backend/api/src/main/java/vedu/tasks/infrastructure/persistence/JdbcTasks.java). Для чужого участника ресурс недоступен с ответом 404

Проверка членства явная, её можно найти в начале операции. Ограничение запросом SQL дополняет её и не подменяет проверку роли. Для SSE используются [StreamAuthorization](../backend/api/src/main/java/vedu/teams/infrastructure/StreamAuthorization.java) и [TeamEvents](../backend/api/src/main/java/vedu/teams/infrastructure/TeamEvents.java)

| Вариант | Причина выбора или ограничение |
| --- | --- |
| Явная проверка членства и ограничение команды в запросе | Используется в коде. Видна граница операции, а запрос не смешивает задачи разных команд |
| Только фильтрация строк через JOIN | Сама по себе не покрывает открытие подписки, загрузку и действия без чтения списка задач. Для каждого пути всё равно нужно проверить доступ |

Тесты [BoardScenarioTest](../backend/api/src/test/java/vedu/tasks/infrastructure/BoardScenarioTest.java) и [BoardHttpTest](../backend/api/src/test/java/vedu/tasks/infrastructure/BoardHttpTest.java) проверяют чужой доступ. [TeamEventsTest](../backend/api/src/test/java/vedu/teams/infrastructure/TeamEventsTest.java) проверяет подписки. Сохранённого прогона кандидата пока нет, см. E-01 и E-07

Новый маршрут требует отдельной проверки. Наличие общей функции не доказывает, что её вызвали во всех местах

### D-02 Пользователь определяется только из токена

Клиент управляет телом запроса, поэтому не должен выбирать, от чьего имени выполняется действие

[BearerFilter](../backend/api/src/main/java/vedu/infrastructure/web/BearerFilter.java) получает проверенную сессию через SessionService. [TaskController](../backend/api/src/main/java/vedu/tasks/infrastructure/http/TaskController.java) берёт actor из Principal. В DTO создания задачи нет поля автора, а [TaskService](../backend/api/src/main/java/vedu/tasks/application/TaskService.java) записывает переданный сервером actor

Назначение исполнителя и смена статуса идут отдельными операциями. Домен проверяет роль, а клиентские `allowedActions` и `allowedTransitions` нужны только для интерфейса

[BoardHttpTest](../backend/api/src/test/java/vedu/tasks/infrastructure/BoardHttpTest.java) и [BoardScenarioTest](../backend/api/src/test/java/vedu/tasks/infrastructure/BoardScenarioTest.java) содержат проверки доступа и полей задачи. Результат кандидата ещё нужно сохранить по E-02

Это решение не подтверждает весь жизненный цикл сессии. OTP, отзыв и ротация требуют своих проверок, т.е. успешная проверка автора задачи не заменяет тесты аутентификации

### D-03 Серверная таблица переходов и проверка роли в одной операции

Клиент может отправить любой статус, поэтому допустимые переходы определяет [Task](../backend/api/src/main/java/vedu/tasks/domain/Task.java)

| Переход | Кто выполняет |
| --- | --- |
| TODO → IN_PROGRESS | Исполнитель |
| IN_PROGRESS → IN_REVIEW | Исполнитель |
| IN_REVIEW → DONE | Автор |
| IN_REVIEW → IN_PROGRESS | Автор с обязательной причиной |
| Любой другой переход | Отклоняется, DONE остаётся конечным состоянием |

Домен сверяет ожидаемую версию задачи. [JdbcTasks](../backend/api/src/main/java/vedu/tasks/infrastructure/persistence/JdbcTasks.java) при записи берёт строку через `FOR UPDATE`, а [TaskService](../backend/api/src/main/java/vedu/tasks/application/TaskService.java) сохраняет переход и историю в рамках операции. При приёмке повторяющейся задачи создаётся следующий экземпляр

[TaskTest](../backend/api/src/test/java/vedu/tasks/domain/TaskTest.java) перебирает все 64 сочетания роли и пары статусов. [BoardScenarioTest](../backend/api/src/test/java/vedu/tasks/infrastructure/BoardScenarioTest.java) проверяет одновременную приёмку и единственный следующий экземпляр. Успешный прогон этих тестов на кандидате ещё не сохранён, см. E-03 и E-04

Проверка домена не доказывает работу транзакции. Для гонки нужен тест с реальной БД, т.к. ошибка границы транзакции не видна в тесте чистого объекта Task
