# Vedu — системная спецификация

Исходный проект для обсуждения. Актуальные операции описаны в [контракте API](BACKEND_API.md), порядок запуска тестов — в [архитектуре бэкенда](ARCHITECTURE.md#проверки). [Границы системы](#границы-системы) · [Сессии и очереди](#сессии-и-очереди) · [Вложения](#вложения) · [Контракт фронтенда](#контракт-фронтенда) · [Проверки](#проверки).

Это историческая спецификация, подготовленная для версии `89adf52`. Она сохраняет ход проектирования, но не служит текущим контрактом или результатом проверки

Актуальные операции описаны в [BACKEND_API](BACKEND_API.md), реализация в [ARCHITECTURE](ARCHITECTURE.md), результаты в [комплекте ЕК3](EK3.md). Правила продукта заданы в [паспорте](../PROJECT.md#8-минимальное-функциональное-ядро), [use cases](USE_CASES.md) и [требованиях безопасности](SECURITY_REQUIREMENTS.md)

## Границы системы

| Пакет API | Ответственность |
| --- | --- |
| `auth` | Регистрация и вход с проверкой почты, пароль, одноразовые коды, access/refresh и завершение сессии. |
| `user` | Учётная запись, профиль, поиск по логину и настройки уведомлений. Почта доступна через серверные сценарии, которым она нужна для доставки. |
| `teams` | Создание команды, состав и проверка членства. Состав меняет создатель команды. |
| `tasks` | Задачи, назначение, переходы, доска и карточка. Подзадачи, комментарии и метаданные вложений входят в этот пакет по мере реализации. |

`api` — модульный монолит на Spring Boot MVC. GraphQL-резолверы и REST-контроллеры вызывают прикладные сценарии. `domain` хранит бизнес-правила, `application` координирует сценарии и объявляет порты, `infrastructure` подключает PostgreSQL, Redis, RabbitMQ, MinIO и HTTP. `worker` — отдельный процесс с обработчиками почты. `shared` содержит контракты сообщений и клиент брокера. [Архитектура репозитория](ARCHITECTURE.md)

| Переход | Кто выполняет |
| --- | --- |
| `TODO → IN_PROGRESS` | Назначенный исполнитель. |
| `IN_PROGRESS → IN_REVIEW` | Назначенный исполнитель. |
| `IN_REVIEW → DONE` | Автор задачи. |
| `IN_REVIEW → IN_PROGRESS` | Автор задачи. Причина обязательна и хранится вместе с актором и временем. |

`DONE` — конечный статус. Автор и исполнитель — разные участники одной команды. Сервер определяет актора по сессии, проверяет членство и роль. Переход требует актуальной версии задачи. Статус и история меняются в одной транзакции PostgreSQL. [Матрица прав и переходов](USE_CASES.md#412-матрицы-прав-и-переходов) · [D-01–D-03](DESIGN_DECISIONS.md)

## Сессии и очереди

Регистрация и вход создают запрос подтверждения почты (`challengeId`). API даёт фронтенду результат постановки задания в RabbitMQ. Сессию создаёт только успешная проверка кода. Срок кода и число попыток ограничены. Повторная доставка одного задания использует код той же попытки, а явный запрос нового кода аннулирует предыдущий. Ошибки входа и ответ для занятой почты следуют UC-01/02 и SR-12. [Сценарии входа](USE_CASES.md#uc-01-регистрация-с-подтверждением-почты) · [SR-10–SR-15](SECURITY_REQUIREMENTS.md#набор-требований)

| Exchange `vedu.events` | Рабочая очередь | Доставка |
| --- | --- | --- |
| `otp.send` | `vedu.otp` | Короткий TTL, `expiresAt` и проверка актуальности попытки перед SMTP. При истечении срока задание завершается. Пользователь запрашивает новый код через UI. DLQ для OTP не нужна. |
| `email.send` | `vedu.email` | Ограниченные отложенные повторы для временных сбоев. При исчерпании попыток или постоянной ошибке — `vedu.email.dlq`. |

API отслеживает подтверждение публикации и возврат сообщений без маршрута. Worker подтверждает задание после принятия письма SMTP-сервером. Повторная доставка возможна в обеих очередях, пока задание допускает обработку. Код, токены и ссылки с подписью исключаются из логов. Подтверждение SMTP означает приём письма почтовым сервером. Получение кода пользователем проверяет `/verify`. [RabbitMQ confirms](https://www.rabbitmq.com/docs/confirms) · [RabbitMQ TTL](https://www.rabbitmq.com/docs/ttl) · [SMTP](https://www.rfc-editor.org/rfc/rfc5321.html#section-4.2.5)

Для уведомления о назначении задачи `tasks` сохраняет изменение и запись outbox в одной транзакции PostgreSQL. Членство получателя и его настройка проверяются при постановке письма и перед его отправкой. Фронтенд показывает и меняет настройку, бэкенд хранит и применяет её. Настройка распространяется на продуктовые письма. Почтовый код относится к сценарию входа. Для корреляции публикаций и повторов используется стабильный `messageId`. SMTP может принять повторную отправку. [Transactional outbox](https://docs.aws.amazon.com/prescriptive-guidance/latest/cloud-design-patterns/transactional-outbox.html)

## Вложения

| Шаг | Что происходит |
| --- | --- |
| Открыть загрузку | API проверяет роль, состояние задачи, заявленный размер и квоту. Выдаёт `attachmentId`, создаёт приватный `objectKey` и сохраняет связку пользователя, команды, задачи и `uploadId`. |
| Получить ссылки | Браузер считает SHA‑256 каждой части. API проверяет сессию и подписывает `UploadPart` на конкретный объект, номер части и ожидаемый `x-amz-checksum-sha256`. MinIO сверяет контрольную сумму принятых байтов. Ссылки короткоживущие. |
| Загрузить части | Браузер отправляет `PUT` напрямую на `https://uploads.<домен>`. Nginx передаёт тело потоком в MinIO. Части можно отправлять параллельно и повторять по отдельности. |
| Завершить загрузку | API повторно проверяет права, берёт объект и `uploadId` из своей записи, проверяет список частей и итоговый размер. MinIO собирает объект. API публикует вложение в карточке после потоковой проверки допустимости типа с дедлайном. Повтор завершения использует тот же `attachmentId` и учитывает случай, когда MinIO уже собрал объект. |
| Скачать или удалить | API применяет правила UC-27/28. Скачивание выдаётся через авторизованный HTTP-ответ с `Content-Disposition: attachment`. Незавершённые multipart-сессии подлежат остановке и очистке. |

В первом релизе присоединение файла завершается через API и MinIO. Отдельная очередь появится, если потребуется фоновая обработка содержимого. Nginx публикует HTTPS-вход на `443`, маршруты приложения идут в Spring, маршрут загрузки — в S3 API MinIO. Порт MinIO и консоль остаются во внутренней сети. Прокси сохраняет подписанные host, путь и параметры, ограничивает тело части, активные запросы и таймаут бездействия. CORS разрешает `PUT` с домена фронтенда, заголовок checksum и чтение `ETag`. На общем хосте бюджет входящего трафика загрузок нужно проверять отдельно от лимита соединений. [UC-26–UC-28](USE_CASES.md#uc-26-прикрепить-файл-к-задаче) · [MinIO S3 API и SHA‑256](https://docs.min.io/aistor/developers/s3-api-compatibility/) · [CORS MinIO](https://docs.min.io/aistor/administration/cors-configuration/)

Для прямой загрузки граница SR-20 требует уточнения: ограничение размера действует уже на входе, фактическое содержимое проверяется в закрытой временной области до публикации вложения. Временный объект нельзя скачать из карточки. Если для курса проверка должна предшествовать любой записи байтов в хранилище, для этого сценария понадобится загрузка через API. [SR-20 и SR-24](SECURITY_REQUIREMENTS.md#набор-требований)

## Контракт фронтенда

| Транспорт | Что выполняет |
| --- | --- |
| REST `/api/auth/*` | Начало входа, проверка и переотправка OTP, ротация и отзыв refresh-токена. |
| `POST /api/graphql` | Чтение и изменение данных продукта. Тело `{operationName, query, variables}`. Access-токен передаётся в `Authorization: Bearer …`. |
| `PUT` на подписанный URL | Байты части файла поступают в MinIO через прокси. |
| REST `GET /api/teams/{teamId}/tasks/{taskId}/attachments/{attachmentId}/download` | Авторизованная потоковая выдача готового файла. |

В Spring Boot путь задаёт `spring.graphql.http.path`. На фронтенде храним именованные операции и передаём параметры в `variables`. TypeScript-типы выводятся из схемы и документов операций, чтобы несовпадение формы запроса со схемой выявлялось в сборке. [HTTP-транспорт Spring GraphQL](https://docs.spring.io/spring-boot/reference/web/spring-graphql.html)

### Вход и выход

| REST-операция | Вход | Результат |
| --- | --- | --- |
| `POST /api/auth/register` | `username`, `displayName`, `email`, `password` | `202` и `challengeId`, `expiresAt`. |
| `POST /api/auth/login` | `username`, `password` | `202` и `challengeId`, `expiresAt`. |
| `POST /api/auth/verify` | `challengeId`, `code` | `200` и пара `accessToken`, `refreshToken` после проверки. |
| `POST /api/auth/resend` | `challengeId` | `202` и новый `challengeId`, `expiresAt`. При превышении лимита — `429`. |
| `POST /api/auth/refresh` | `refreshToken` | `200` и новая пара токенов. |
| `POST /api/auth/logout` | `refreshToken` | `204` после отзыва refresh-токена. |

Фронтенд показывает экран ввода кода после `202`. После успешного `verify` он открывает список команд. При `401` от защищённого HTTP-входа клиент выполняет один общий refresh для параллельных запросов. Повтор исходной операции допустим, если сервер отклонил запрос на этапе аутентификации. При сетевом таймауте мутации клиент перечитывает состояние или повторяет только операцию с явно определённой идемпотентностью.

### Операции GraphQL

| Сценарий | Операции и данные |
| --- | --- |
| Пользователь открывает приложение | `viewer` возвращает свой профиль. `myTeams(first, after)` отдаёт команды пользователя и его роль в каждой. |
| Создаёт команду и добавляет коллегу | `createTeam(input)`, `addTeamMember(input)`. Ввод для добавления — `teamId` и `username`. `teamMembers(teamId, first, after)` служит для выбора исполнителя. |
| Выбирает команду и открывает доску | `board(teamId, columns)`. Каждая колонка возвращает страницу карточек и собственный курсор. |
| Открывает карточку и создаёт задачу | `task(teamId, taskId)` возвращает детали. `createTask(input)` принимает команду, название, описание и исполнителя, автор определяется по токену. |
| Перемещает карточку | `moveTask(input)` принимает `teamId`, `taskId`, `toStatus`, `expectedVersion`, `reason`. На успехе возвращает сохранённую карточку с новой версией. |
| Прикрепляет файл и меняет настройки | После ядра: `beginAttachmentUpload`, `signAttachmentParts`, `completeAttachmentUpload`, `abortAttachmentUpload`, `deleteAttachment`, `updateNotificationPreferences`. GraphQL управляет сессией, а `PUT` передаёт байты. |

### Схема первого сквозного сценария

```graphql
schema {
  query: Query
  mutation: Mutation
}

type Query {
  viewer: Viewer!
  myTeams(first: Int! = 20, after: String): TeamConnection!
  teamMembers(teamId: ID!, first: Int! = 20, after: String): MemberConnection
  board(teamId: ID!, columns: [BoardColumnInput!]): Board
  task(teamId: ID!, taskId: ID!): TaskDetails
}

type Mutation {
  createTeam(input: CreateTeamInput!): TeamPayload!
  addTeamMember(input: AddTeamMemberInput!): MemberPayload!
  createTask(input: CreateTaskInput!): CreateTaskPayload!
  moveTask(input: MoveTaskInput!): MoveTaskPayload!
}

type Viewer {
  id: ID!
  username: String!
  displayName: String!
}

type Team {
  id: ID!
  name: String!
  myRole: TeamRole!
}

enum TeamRole { CREATOR MEMBER }

type TeamConnection { nodes: [Team!]!, pageInfo: PageInfo! }
type MemberConnection { nodes: [UserSummary!]!, pageInfo: PageInfo! }

input CreateTeamInput { name: String! }
input AddTeamMemberInput { teamId: ID!, username: String! }
input CreateTaskInput {
  teamId: ID!
  title: String!
  description: String!
  assigneeId: ID!
}

type TeamPayload { team: Team, error: UserError }
type MemberPayload { member: UserSummary, error: UserError }
type CreateTaskPayload { task: TaskCard, error: UserError }

type UserError {
  code: UserErrorCode!
  field: String
}

enum UserErrorCode {
  NOT_FOUND
  FORBIDDEN_ACTION
  INVALID_INPUT
  USER_NOT_FOUND
  ALREADY_MEMBER
  INVALID_ASSIGNEE
}

enum TaskStatus {
  TODO
  IN_PROGRESS
  IN_REVIEW
  DONE
}

input BoardColumnInput {
  status: TaskStatus!
  first: Int! = 20
  after: String
}

type Board {
  teamId: ID!
  columns: [BoardColumn!]!
}

type BoardColumn {
  status: TaskStatus!
  cards: TaskCardConnection!
}

type TaskCardConnection {
  nodes: [TaskCard!]!
  pageInfo: PageInfo!
}

type PageInfo {
  hasNextPage: Boolean!
  endCursor: String
}

type TaskCard {
  id: ID!
  title: String!
  status: TaskStatus!
  version: Int!
  assignee: UserSummary!
}

type UserSummary {
  id: ID!
  username: String!
}

type TaskDetails {
  card: TaskCard!
  description: String!
  author: UserSummary!
  allowedTransitions: [TaskStatus!]!
}

input MoveTaskInput {
  teamId: ID!
  taskId: ID!
  toStatus: TaskStatus!
  expectedVersion: Int!
  reason: String
}

type MoveTaskPayload {
  task: TaskCard
  error: MoveTaskError
}

type MoveTaskError {
  code: MoveTaskErrorCode!
}

enum MoveTaskErrorCode {
  NOT_FOUND
  FORBIDDEN_ACTION
  STALE_VERSION
  INVALID_TRANSITION
  REASON_REQUIRED
}
```

```graphql
query OpenBoard($teamId: ID!, $columns: [BoardColumnInput!]) {
  board(teamId: $teamId, columns: $columns) {
    teamId
    columns {
      status
      cards {
        nodes { id title status version assignee { id username } }
        pageInfo { hasNextPage endCursor }
      }
    }
  }
}

mutation MoveTask($input: MoveTaskInput!) {
  moveTask(input: $input) {
    task { id status version }
    error { code }
  }
}
```

Первый запрос отправляется с `variables: { "teamId": "team-42" }` и получает первые страницы четырёх колонок. Для догрузки клиент передаёт `columns: [{ "status": "IN_REVIEW", "first": 20, "after": "курсор" }]`. Предложенные пределы — до четырёх уникальных статусов, 20 карточек по умолчанию и 50 максимум на колонку. Курсор задаёт позицию в стабильной сортировке, ограничен текущей командой и колонкой. На каждой догрузке повторяется проверка членства. Прочитанные строки ограничиваются `first + 1`; количество SQL-запросов не растёт с количеством карточек. [UC-20](USE_CASES.md#uc-20-просмотр-доски-команды)

При переносе UI может временно переставить карточку. При успехе он применяет сохранённый статус и версию и обновляет затронутые колонки. При ошибке восстанавливает карточку. При `STALE_VERSION` перечитывает актуальную доску. Подписки и автоматические обновления относятся к UC-23. [UC-23](USE_CASES.md#uc-23-обновление-доски-и-списка-в-реальном-времени-системное-действие)

### Ошибки и ограничения

| Результат | Как его обрабатывает клиент |
| --- | --- |
| Пропущен или просрочен access-токен | HTTP `401` до выполнения GraphQL. Клиент обновляет сессию один раз либо возвращает пользователя на вход. |
| Запрашиваемый ресурс отсутствует или скрыт от пользователя | Одинаковый ответ в обоих случаях. Предложение для GraphQL-чтения — `null` для поля и `errors[].extensions.code = NOT_FOUND`. Для `moveTask` — тот же код в типизированной ошибке результата. |
| Роль, версия или переход не позволяют выполнить действие | Мутация возвращает `task: null` и код ошибки. У успешного результата есть `task`, поле `error` равно `null`. |
| Некорректный GraphQL-запрос или инфраструктурный сбой | Клиент проверяет структуру ответа и верхнеуровневый `errors`, включая ответы с HTTP `200`. Ответ сервера не содержит стеков и внутренних данных. |

D-01 описывает отказ через HTTP `404`. Для GraphQL следует согласовать указанное отображение `NOT_FOUND` и закрепить тестом неразличимость двух случаев. REST-скачивание использует HTTP `404`. Для GraphQL ограничиваются размер запроса, глубина, сложность и размеры страниц. Клиентские поля сортировки принимаются из фиксированного набора. [D-01](DESIGN_DECISIONS.md#d-01-проверка-членства-перед-доступом-к-ресурсу-команды) · [Черновик GraphQL over HTTP](https://graphql.github.io/graphql-over-http/draft/)

## Проверки

| Сквозной сценарий | Критерий приёмки |
| --- | --- |
| Вход | Пара токенов появляется только после `verify`. Просроченный, использованный и исчерпавший попытки код отклоняются. Rate limit не создаёт лишнее письмо. [SR-10–SR-14](SECURITY_REQUIREMENTS.md#набор-требований) |
| Команда и доска | Участник получает четыре колонки. Догрузка одной колонки сохраняет порядок. Ответы для чужой и отсутствующей команды совпадают. [UC-04–UC-06](USE_CASES.md#uc-04-создание-команды) · [SR-01](SECURITY_REQUIREMENTS.md#набор-требований) |
| Переход задачи | Проверяется вся матрица ролей и переходов. При конкурирующих приёмках проходит одна. Возврат без причины не меняет состояние. [SR-02, SR-03, SR-07, SR-09, SR-17](SECURITY_REQUIREMENTS.md#набор-требований) |
| Почтовые уведомления | При временном сбое отправка повторяется с задержкой. Исчерпанное обычное письмо попадает в DLQ. Просроченный OTP не отправляется. |
| Вложения | Ошибочная SHA‑256 отклоняется. Повтор части или `complete` не создаёт второе вложение. Смена команды, превышение лимита и недопустимое содержимое не дают опубликовать объект. [SR-18–SR-20](SECURITY_REQUIREMENTS.md#набор-требований) |
| Нагрузка и CI | На стенде отдельно измеряются RPS, p95 и ошибки для входа, открытия доски и догрузки колонки. Параллельная загрузка максимального разрешённого файла проверяет влияние на API. В CI входят сборки и тесты, затем SAST, проверка зависимостей и поиск секретов. |
