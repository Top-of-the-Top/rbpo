import type { Member, Priority, Recurrence, Status } from './api'

export const statuses: Status[] = ['TODO', 'IN_PROGRESS', 'IN_REVIEW', 'DONE']
export const statusLabel: Record<Status, string> = {
  TODO: 'К выполнению', IN_PROGRESS: 'В работе', IN_REVIEW: 'На проверке', DONE: 'Готово',
}
export const priorityLabel: Record<Priority, string> = { LOW: 'Низкий', NORMAL: 'Обычный', HIGH: 'Высокий' }
export const recurrenceLabel: Record<Recurrence, string> = {
  NONE: 'Без повторения', DAILY: 'Ежедневно', WEEKLY: 'Еженедельно', MONTHLY: 'Ежемесячно',
}
export const person = (member: Member) => member.displayName || member.username
export const initials = (name: string) => name.trim().split(/\s+/).slice(0, 2).map(word => word[0]).join('').toUpperCase()
export const date = (value: string) => new Intl.DateTimeFormat('ru', {
  dateStyle: 'medium', ...(value.length > 10 ? { timeStyle: 'short' } : { timeZone: 'UTC' }),
}).format(new Date(value))

export function transitionLabel(from: Status, to: Status) {
  if (to === 'IN_PROGRESS') return from === 'IN_REVIEW' ? 'Вернуть на доработку' : 'Взять в работу'
  return to === 'DONE' ? 'Принять результат' : 'Передать на проверку'
}

export function taskFields(form: HTMLFormElement) {
  const values = new FormData(form)
  const dueDate = values.get('dueDate') || null
  const recurrence = values.get('recurrence')
  if (recurrence !== 'NONE' && !dueDate) throw new Error('Для повторяющейся задачи укажите срок.')
  return { title: String(values.get('title')).trim(), description: values.get('description'), priority: values.get('priority'), dueDate, recurrence }
}
