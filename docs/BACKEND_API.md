# Vedu. Контракт клиентского API

[Вход](#вход) · [REST](#rest) · [GraphQL](#graphql) · [Обновления](#обновления) · [Вложения](#вложения) · [Ошибки](#ошибки)

Все пути приведены от корня HTTPS-сервера. JSON передаётся с `Content-Type: application/json`. Для защищённых запросов нужен `Authorization: Bearer <accessToken>`. Идентификаторы объектов — UUID. На [локальном стенде](DELIVERY.md#локальный-стенд) доступны Swagger UI `/swagger-ui/index.html` и OpenAPI `/v3/api-docs`. В основной конфигурации они отключены до явного включения `API_DOCS_ENABLED=true`.

## Вход

В [сценариях входа](USE_CASES.md#группа-a-учётная-запись-и-аутентификация) ответ `202` содержит `challengeId` и `expiresAt`. Активный код действует пять минут, допускает пять попыток. Для повторной отправки используйте последний `challengeId`. Новый запрос заменяет предыдущую попытку. Лимит отправки на идентификатор — три письма за пять минут.

| Метод и путь | Поля JSON | Успех |
| --- | --- | --- |
| `POST /api/auth/register` | `username`, `displayName`, `email`, `password` | `202`. Логин 3–50 символов, латиница, цифры и `._-`. Пароль от 8 символов до 72 байт UTF-8. |
| `POST /api/auth/login` | `username`, `password` | `202`. |
| `POST /api/auth/resend` | `challengeId` | `202` с другим идентификатором. |
| `POST /api/auth/verify` | `challengeId`, `code` строкой из шести цифр | `200` с `accessToken` и `refreshToken`. |
| `POST /api/auth/refresh` | `refreshToken` | `200` с новой парой. Перезапустите поток обновлений с новым токеном. |
| `POST /api/auth/logout` | `refreshToken` | `204`, сессия завершена. |
| `POST /api/auth/recover` | `username` | `202`. |
| `POST /api/auth/recover/set` | `challengeId`, `code`, `newPassword` | `204`, сессии отозваны. |
| `POST /api/auth/change-password` | `currentPassword` | Нужен Bearer. `202`. |
| `POST /api/auth/change-password/confirm` | `challengeId`, `code`, `newPassword` | Нужен Bearer. `204`, сессии отозваны. |
| `GET /api/user` | Без тела | Нужен Bearer. Профиль с `notificationsEnabled`. |
| `PUT /api/user/notifications` | `notificationsEnabled` типа Boolean | Нужен Bearer. Обновлённый профиль. Переключатель управляет письмами о назначении задач. |

## REST

Каждый следующий маршрут требует сессии. Сервер определяет автора по сессии. [Матрица прав](USE_CASES.md#412-матрицы-прав-и-переходов) применяется отдельно для каждой операции. Например, создатель команды, назначенный исполнителем, может передать задачу на проверку. Принимает её автор.

У страниц форма `{nodes, pageInfo: {hasNextPage, endCursor}}`. Параметр `first` принимает 1–50, начальный размер 20. При `hasNextPage=true` передайте `endCursor` как `after` с теми же параметрами выборки.

| Команды | Тело или параметры | Успех |
| --- | --- | --- |
| `POST /api/teams` | `name`, до 100 символов | `201`, команда с `myRole=CREATOR`. |
| `GET /api/teams` | `first`, `after` | Страница команд с ролями `CREATOR` или `MEMBER`. |
| `GET /api/teams/{teamId}/members` | `first`, `after` | Страница участников с логинами. |
| `POST /api/teams/{teamId}/members` | `username` | `201`, добавленный участник. |
| `DELETE /api/teams/{teamId}/members/{userId}` | Без тела | `204`. При `409 OPEN_TASKS` ответ содержит до 50 `blockingTaskIds` и признак `hasMore`. |
| `GET /api/teams/{teamId}/board` | `first`, необязательный `status`, для одной колонки также `after` | Колонки `TODO`, `IN_PROGRESS`, `IN_REVIEW`, `DONE`. Окно завершённых задач задаёт `board.completed-days`, исходно 30 дней. Список включает все завершённые задачи. |

Полный путь к коллекции задач — `/api/teams/{teamId}/tasks`. В таблице приведены продолжения этого пути. В `expectedVersion` передавайте версию, которую видел пользователь. Изменения самой задачи и подзадач возвращают обновлённую карточку с новой версией. Поля приоритета принимают `LOW`, `NORMAL` и `HIGH`. Срок — дата `YYYY-MM-DD`, просрочка определяется по UTC. Для `DAILY`, `WEEKLY`, `MONTHLY` обязателен срок. При приёмке сервер создаёт один экземпляр от предыдущей даты с обнулёнными отметками подзадач. `NONE` отключает повторение.

| Метод и продолжение пути | Тело или параметры | Действие |
| --- | --- | --- |
| `GET` | `first`, `after`, `direction=ASC/DESC`, `sort=CREATED/TITLE/STATUS/PRIORITY/ASSIGNEE/AUTHOR/DUE_DATE` | Список, изначально `CREATED DESC`, совпадения разрешаются по ID. |
| `POST` | `title`, `description`, `assigneeId`, необязательные `priority`, `dueDate`, `recurrence` | `201`, карточка в `TODO`. Исполнитель — другой участник команды. |
| `GET /{taskId}` | Без тела | Карточка, разрешённые действия и переходы, подзадачи, первые страницы истории и комментариев. |
| `PUT /{taskId}` | `title`, `description`, `priority`, `dueDate` либо null, `recurrence`, `expectedVersion` | Обновление автором до завершения задачи. |
| `PUT /{taskId}/assignee` | `assigneeId`, `expectedVersion` | Переназначение автором в `TODO`. |
| `PUT /{taskId}/recurrence` | `recurrence`, `expectedVersion` | Изменение повторения автором. |
| `DELETE /{taskId}` | `expectedVersion` в query | `204`, удаление автором в любом статусе. |
| `POST /{taskId}/transitions` | `toStatus`, `expectedVersion`, для возврата `reason` | Переход по кнопке или перетаскиванием. |
| `GET /{taskId}/history` | `first`, `after` | Страница переходов с исполнителем действия, временем и причиной возврата. |
| `GET /{taskId}/subtasks` | Без тела | Массив в порядке автора, до 100 элементов. |
| `POST /{taskId}/subtasks` | `title`, `expectedVersion` | `201`, добавление автором. |
| `PUT /{taskId}/subtasks/{childId}` | `title`, `expectedVersion` | Переименование автором. |
| `PUT /{taskId}/subtasks/order` | `ids` всех подзадач без повторов, `expectedVersion` | Изменение порядка автором. |
| `PUT /{taskId}/subtasks/{childId}/completion` | `done` типа Boolean, `expectedVersion` | Отметка автором или исполнителем. |
| `DELETE /{taskId}/subtasks/{childId}` | `expectedVersion` в query | Удаление автором. |
| `GET /{taskId}/comments` | `first`, `after` | Страница комментариев от новых к старым. |
| `POST /{taskId}/comments` | `text`, до 4000 символов | `201`, комментарий с массивом ID упомянутых через `@логин` участников. Разрешено и в `DONE`. |
| `DELETE /{taskId}/comments/{commentId}` | Без тела | `204`, удаление своего комментария. |

## GraphQL

`POST /api/graphql` принимает JSON с полями `operationName`, `query` и `variables`. [Основная схема](../backend/api/src/main/resources/graphql/board.graphqls), [профиль](../backend/api/src/main/resources/graphql/viewer.graphqls) и [вложения](../backend/api/src/main/resources/graphql/attachments.graphqls) образуют единый контракт. Максимальная глубина — 12, сложность — 250, вес каждого корневого поля и `TaskDetails.attachments` — 25, остальных полей — 1. Каждый псевдоним поля учитывается отдельно.

| Сценарий | Запросы | Мутации |
| --- | --- | --- |
| Профиль | `viewer` | `updateNotificationPreferences` |
| Состав команды | `myTeams`, `teamMembers` | `createTeam`, `addTeamMember`, `removeTeamMember` |
| Задачи | `board`, `taskList`, `task` | `createTask`, `reassignTask`, `moveTask` |

### Открытие доски

В `variables` для [OpenBoard](../backend/api/src/test/resources/contracts/OpenBoard.graphql) достаточно `teamId`. Для догрузки одной колонки задайте `columns` из одного объекта с её `status`, `first` и предыдущим `endCursor` в `after`. Допустимы от одной до четырёх разных колонок. Путь до карточек — `data.board.columns[i].cards.nodes`.

```graphql
query OpenBoard($teamId: ID!, $columns: [BoardColumnInput!]) {
  board(teamId: $teamId, columns: $columns) {
    teamId
    columns {
      status
      cards {
        nodes { id title version assignee { id username } priority dueDate overdue }
        pageInfo { endCursor hasNextPage }
      }
    }
  }
}
```

[Тест счётчика SQL](../backend/api/src/test/java/vedu/tasks/infrastructure/BoardScenarioTest.java) вызывает `TaskService.board` на PostgreSQL и перехватывает подготовку выражений JDBC. Пустая доска и доска с 21 задачей в каждом статусе, из которых возвращается 80 карточек, требуют по два SQL-запроса. Первый проверяет членство, второй загружает страницы через `LATERAL`, включая исполнителей, авторов и признаки связанных данных. Измерение исключает проверку сессии, другие корневые поля и загрузку отдельной карточки.

### Открытие и перенос карточки

[OpenTask](../backend/api/src/test/resources/contracts/OpenTask.graphql) принимает `teamId` и `taskId`, возвращает детали, первые страницы истории и комментариев, метаданные вложений. [MoveTask](../backend/api/src/test/resources/contracts/MoveTask.graphql) принимает `variables.input`. Все три документа проходят [HTTP-тест](../backend/api/src/test/java/vedu/tasks/infrastructure/BoardHttpTest.java).

```graphql
mutation MoveTask($input: MoveTaskInput!) {
  moveTask(input: $input) {
    task { id status version }
    error { code }
  }
}
```

Пример переменных для возврата автором из `IN_REVIEW`. Подставьте идентификаторы и текущую версию из карточки.

```json
{
  "input": {
    "teamId": "0173dd53-3a1c-4c87-aca2-70990cef2f51",
    "taskId": "fc79b4ab-f3f8-49ba-88be-c33070c0ee98",
    "toStatus": "IN_PROGRESS",
    "expectedVersion": 2,
    "reason": "Добавь проверку пустой страницы."
  }
}
```

На успехе примените `data.moveTask.task`. При ошибке восстановите исходную колонку и проверьте `data.moveTask.error.code`. Обрабатывайте также верхнеуровневый массив `errors`, в том числе при HTTP `200`. Для отсутствующего и скрытого объекта чтение даёт `null` в соответствующем поле и `errors[].extensions.code=NOT_FOUND`.

## Обновления

| Шаг | Протокол [UC-23](USE_CASES.md#uc-23-обновление-доски-и-списка-в-реальном-времени-системное-действие) |
| --- | --- |
| Подключение | `GET /api/teams/{teamId}/events` через `fetch` с заголовками `Authorization` и `Accept: text/event-stream`. Не передавайте токен в URL. |
| События | На `ready` и `changed` перечитайте видимую доску или список. Полезная нагрузка — `{}`. Изменения объединяются за 250 мс. |
| Потеря связи | Переподключитесь с действующей сессией и перечитайте данные. История событий не воспроизводится. При `404` закройте представление команды. |
| Права и лимиты | До 5 потоков на пользователя, 500 на экземпляр API. При изменениях и каждые три секунды сервер проверяет группу подписок одним чтением Redis и одним запросом PostgreSQL. Отозванная сессия или потеря членства закрывает поток. |
| Развёртывание | Рассылка событий локальна одному экземпляру API. Для нескольких реплик потребуется общий канал уведомлений. |

## Вложения

Базовый путь — `/api/teams/{teamId}/tasks/{taskId}/attachments`. Разрешены PDF, JPG/JPEG, PNG, TXT и HTML. На задачу допускается до 10 вложений, файл от одного байта до 256 МиБ. [Роли и ограничения](USE_CASES.md#uc-26-прикрепить-файл-к-задаче) проверяются повторно при завершении загрузки.

| Метод и продолжение пути | Передача |
| --- | --- |
| `POST` | Передайте `name` и `size` в байтах. Сохраните `id`, `partSize`, `partCount`, `expiresAt`. Размер части 8 МиБ, последняя может быть короче. |
| `POST /{id}/parts` | Передайте `parts`, массив объектов с `number` от 1 и `checksum` в Base64 от SHA-256 исходных байтов части. В ответе — `number`, `url`, `checksum`, `contentLength`. |
| `PUT` на полученный URL | Отправьте байты нужной части с `x-amz-checksum-sha256` и точной длиной, без Bearer приложения. Сохраните `ETag` ответа. Нельзя менять подписанный URL. |
| `POST /{id}/complete` | Передайте упорядоченный массив `parts` с `number` и `etag`. После успешной проверки сервер вернёт метаданные. |
| `DELETE /{id}/upload` | Прервать свою незавершённую загрузку. |
| `GET` | Список опубликованных вложений. |
| `GET /{id}/download` | Авторизованное скачивание с `Content-Disposition: attachment`. |
| `DELETE /{id}` | До завершения задачи автор может удалить любое вложение, текущий исполнитель — только своё. |

## Ошибки

Ответы REST содержат `code`. [Требования безопасности](SECURITY_REQUIREMENTS.md) запрещают раскрывать детали БД и существование чужих объектов.

| HTTP | Коды и действие клиента |
| --- | --- |
| `400` | `INVALID_INPUT`, `INVALID_ASSIGNEE`, `REASON_REQUIRED`, `INVALID_CODE`, `INTEGRITY_FAILURE`. Исправьте данные. |
| `401` | `UNAUTHORIZED` на защищённом маршруте — выполните один общий refresh. `INVALID_REFRESH_TOKEN` требует нового входа. Для `INVALID_CREDENTIALS` проверьте логин и пароль. |
| `403` | `FORBIDDEN_ACTION` — действие недоступно для текущей роли. `HTTPS_REQUIRED` — нужен защищённый канал. |
| `404` | `NOT_FOUND` для отсутствующего или скрытого объекта. `USER_NOT_FOUND` при добавлении неизвестного логина. |
| `409` | `STALE_VERSION` — перечитайте карточку. Остальные конфликты — `INVALID_TRANSITION`, `TASK_CLOSED`, `ALREADY_MEMBER`, `OPEN_TASKS`, `USERNAME_TAKEN`, `REGISTRATION_CONFLICT`, `UPLOAD_CLOSED`, `ATTACHMENT_LIMIT`. |
| `413` | `PAYLOAD_TOO_LARGE`. Запросы API до 256 КиБ, без chunked encoding. Байты вложений отправляются на подписанные URL. |
| `429` | `RATE_LIMITED`. Снизьте частоту запросов или число подключений. |
| `503` | `UNAVAILABLE`. Перед повтором изменения перечитайте состояние объекта. |
