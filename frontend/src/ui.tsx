import { useEffect, useRef } from 'react'
import type { ReactNode } from 'react'
import type { Priority, Recurrence } from './api'
import { priorityLabel, recurrenceLabel } from './format'

export function Notice({ children }: { children: ReactNode }) {
  return children ? <p className="notice" role="alert">{children}</p> : null
}

export function Wordmark() {
  return <div className="wordmark"><span aria-hidden="true">V</span> Vedu</div>
}

export function Dialog({ title, children, close }: { title: string; children: ReactNode; close: () => void }) {
  const ref = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    const dialog = ref.current
    dialog?.showModal()
    return () => dialog?.close()
  }, [])
  return <dialog ref={ref} aria-label={title} onCancel={event => { event.preventDefault(); close() }}>
    <div className="dialog-head"><h2>{title}</h2><button className="icon-button" aria-label="Закрыть" onClick={close}>×</button></div>
    {children}
  </dialog>
}

export function TaskFields({ task }: { task?: { title: string; description: string; priority: Priority; dueDate: string | null; recurrence: Recurrence } }) {
  return <>
    <label>Название<input name="title" required maxLength={200} defaultValue={task?.title} /></label>
    <label>Описание<textarea name="description" rows={3} maxLength={10000} defaultValue={task?.description} /></label>
    <div className="form-grid">
      <label>Приоритет<select name="priority" defaultValue={task?.priority ?? 'NORMAL'}>
        {Object.entries(priorityLabel).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
      </select></label>
      <label>Срок<input name="dueDate" type="date" defaultValue={task?.dueDate ?? ''} /></label>
    </div>
    <label>Повторение<select name="recurrence" defaultValue={task?.recurrence ?? 'NONE'}>
      {Object.entries(recurrenceLabel).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
    </select></label>
  </>
}
