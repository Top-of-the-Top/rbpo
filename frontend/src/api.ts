export type Session = { accessToken: string; refreshToken: string }
export type Challenge = { challengeId: string; expiresAt: string }
export type Status = 'TODO' | 'IN_PROGRESS' | 'IN_REVIEW' | 'DONE'
export type Priority = 'LOW' | 'NORMAL' | 'HIGH'
export type Recurrence = 'NONE' | 'DAILY' | 'WEEKLY' | 'MONTHLY'
export type Member = { id: string; username: string; displayName: string }
export type Viewer = Member & { notificationsEnabled: boolean }
export type Team = { id: string; name: string; myRole: 'CREATOR' | 'MEMBER' }
export type Page<T> = { nodes: T[]; pageInfo: { hasNextPage: boolean; endCursor: string | null } }
export type TaskCard = {
  id: string; title: string; status: Status; version: number; assignee: Member; author: Member
  priority: Priority; dueDate: string | null; overdue: boolean; subtaskCount: number
  completedSubtasks: number; hasComments: boolean; hasAttachments: boolean
}
export type Board = { columns: { status: Status; cards: Page<TaskCard> }[] }
export type Subtask = { id: string; title: string; done: boolean }
export type Comment = { id: string; author: Member; text: string; createdAt: string }
export type Transition = { version: number; actor: Member; fromStatus: Status; toStatus: Status; reason: string | null; occurredAt: string }
type Action = 'EDIT' | 'DELETE' | 'REASSIGN' | 'MANAGE_SUBTASKS' | 'TOGGLE_SUBTASK' | 'COMMENT' | 'ATTACH'
export type Task = {
  card: TaskCard; description: string; recurrence: Recurrence
  allowedActions: Action[]; allowedTransitions: Status[]
  subtasks: Subtask[]; comments: Page<Comment>; history: Page<Transition>
}

export class ApiError extends Error {
  status: number
  code: string

  constructor(status: number, code: string) {
    super(code)
    this.status = status
    this.code = code
  }
}

async function checked(response: Response) {
  if (!response.ok) {
    const body = await response.json().catch(() => null)
    throw new ApiError(response.status, body?.code ?? '')
  }
  return response
}

function jsonRequest(method: string, body?: unknown): RequestInit {
  return body === undefined ? { method } : {
    method, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body),
  }
}

async function read<T>(response: Response): Promise<T> {
  return response.status === 204 ? undefined as T : response.json()
}

export async function auth<T>(operation: string, body: unknown): Promise<T> {
  const response = await fetch('/api/auth/' + operation, {
    ...jsonRequest('POST', body), credentials: 'omit', redirect: 'error',
  })
  return read(await checked(response))
}

export async function resendCode(challengeId: string): Promise<Challenge | null> {
  try {
    return await auth<Challenge>('resend', { challengeId })
  } catch (error) {
    if (error instanceof ApiError && error.status === 400 && error.code === 'INVALID_CODE') return null
    throw error
  }
}

export function createApi(initial: Session, onExpire: () => void, send = fetch) {
  let session: Session | null = initial
  let pending: Promise<void> | null = null

  function expire() {
    if (!session) return
    session = null
    onExpire()
  }

  function refresh(previous: Session) {
    if (session !== previous) return Promise.resolve()
    pending ??= send('/api/auth/refresh', {
      ...jsonRequest('POST', { refreshToken: previous.refreshToken }), credentials: 'omit', redirect: 'error',
    }).then(checked).then(read<Session>).then(next => {
      if (session === previous) session = next
    }).catch(error => {
      if (error instanceof ApiError && [400, 401, 403].includes(error.status)) expire()
      throw error
    }).finally(() => { pending = null })
    return pending
  }

  async function response(path: string, init: RequestInit = {}) {
    if (!path.startsWith('/api/') || path.includes('\\')) throw new Error('Недопустимый путь API')
    const request = (current: Session) => {
      const headers = new Headers(init.headers)
      headers.set('Authorization', 'Bearer ' + current.accessToken)
      return send(path, { ...init, headers, credentials: 'omit', redirect: 'error' })
    }
    const previous = session
    if (!previous) throw new ApiError(401, 'UNAUTHORIZED')
    let result = await request(previous)
    if (result.status === 401) {
      await refresh(previous)
      if (!session) throw new ApiError(401, 'UNAUTHORIZED')
      result = await request(session)
      if (result.status === 401) expire()
    }
    return checked(result)
  }

  return {
    response,
    get: <T>(path: string, signal?: AbortSignal) => response(path, { signal }).then(read<T>),
    write: <T>(path: string, method: string, body?: unknown) => response(path, jsonRequest(method, body)).then(read<T>),
    async logout() {
      if (pending) await pending.catch(() => undefined)
      if (!session) return
      await checked(await send('/api/auth/logout', {
        ...jsonRequest('POST', { refreshToken: session.refreshToken }), credentials: 'omit', redirect: 'error',
      }))
      session = null
    },
  }
}

export type Api = ReturnType<typeof createApi>

export function transitionInput(from: Status, toStatus: Status, expectedVersion: number, reason: string) {
  if (from === 'IN_REVIEW' && toStatus === 'IN_PROGRESS') {
    if (!reason.trim()) throw new Error('Укажите причину возврата')
    return { toStatus, expectedVersion, reason: reason.trim() }
  }
  return { toStatus, expectedVersion }
}

export function pageQuery(cursor: string | null) {
  return cursor ? '&after=' + encodeURIComponent(cursor) : ''
}

const messages: Record<string, string> = {
  INVALID_INPUT: 'Проверьте заполнение полей.',
  INVALID_CREDENTIALS: 'Проверьте логин и пароль.',
  INVALID_CODE: 'Код неверный или истёк. Запросите новый код.',
  INVALID_ASSIGNEE: 'Выберите другого участника команды.',
  FORBIDDEN_ACTION: 'У вашей роли нет прав на это действие.',
  NOT_FOUND: 'Объект недоступен.',
  USER_NOT_FOUND: 'Участник с таким логином не найден.',
  ALREADY_MEMBER: 'Пользователь уже состоит в команде.',
  OPEN_TASKS: 'У участника есть открытые задачи.',
  STALE_VERSION: 'Задача уже изменилась. Проверьте обновлённую карточку.',
  INVALID_TRANSITION: 'Этот переход сейчас недоступен.',
  REASON_REQUIRED: 'Укажите причину возврата.',
  RATE_LIMITED: 'Слишком много запросов. Повторите позже.',
  UNAVAILABLE: 'Сервис временно недоступен.',
  USERNAME_TAKEN: 'Этот логин уже занят.',
  REGISTRATION_CONFLICT: 'Не удалось зарегистрировать эти учётные данные.',
  ATTACHMENT_LIMIT: 'На задаче уже достигнут лимит вложений.',
}

export function errorText(error: unknown) {
  if (error instanceof ApiError) return messages[error.code] ?? 'Запрос не выполнен. Код HTTP ' + error.status + '.'
  if (error instanceof Error && !(error instanceof TypeError)) return error.message
  return 'Не удалось связаться с Vedu. Проверьте соединение и повторите.'
}
