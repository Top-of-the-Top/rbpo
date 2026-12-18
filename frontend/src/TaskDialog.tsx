import { useCallback, useState } from 'react'
import { ApiError, pageQuery, transitionInput } from './api'
import type { Api, Comment, Member, Page, Status, Task, Transition, Viewer } from './api'
import { Attachments } from './Attachments'
import { useAction, useRemote } from './data'
import { Dialog, Notice, TaskFields } from './ui'
import { date, person, priorityLabel, recurrenceLabel, statusLabel, taskFields, transitionLabel } from './format'

export function TaskDialog({ api, path, viewer, members, revision, onUpdate, close }: {
  api: Api; path: string; viewer: Viewer; members: Member[]; revision: number; onUpdate: () => void; close: () => void
}) {
  const remote = useRemote(useCallback((signal: AbortSignal) =>
    api.get<Task>(path, signal), [api, path]), revision)
  return <Dialog title={remote.value?.card.title ?? 'Задача'} close={close}>
    <Notice>{remote.error}</Notice>
    {remote.error && <button onClick={remote.reload}>Повторить загрузку карточки</button>}
    {!remote.value && !remote.error && <p role="status">Загружаем карточку…</p>}
    {remote.value && <TaskContent api={api} path={path} task={remote.value} viewer={viewer}
      members={members} onUpdate={onUpdate} close={close} />}
  </Dialog>
}

function TaskContent({ api, path, task, viewer, members, onUpdate, close }: {
  api: Api; path: string; task: Task; viewer: Viewer; members: Member[]; onUpdate: () => void; close: () => void
}) {
  const { card } = task
  const allowed = task.allowedActions
  const [edit, setEdit] = useState(false)
  const [returning, setReturning] = useState(false)
  const [tab, setTab] = useState('details')
  const action = useAction()
  const version = { expectedVersion: card.version }
  function change(operation: () => Promise<void>) {
    void action.run(async () => { await operation(); onUpdate() }, error => {
      if (error instanceof ApiError && ['STALE_VERSION', 'NOT_FOUND'].includes(error.code)) onUpdate()
    })
  }
  function move(status: Status, reason = '') {
    change(async () => {
      await api.write(path + '/transitions', 'POST', transitionInput(card.status, status, card.version, reason))
      setReturning(false)
    })
  }
  return <div className="task-detail">
    <div className="detail-meta"><span className="pill">{statusLabel[card.status]}</span><span>{priorityLabel[card.priority]} приоритет</span>
      {card.dueDate && <span className={card.overdue ? 'overdue' : ''}>{card.overdue && 'Просрочено · '}{date(card.dueDate)}</span>}</div>
    <dl className="detail-people"><div><dt>Автор</dt><dd>{person(card.author)}</dd></div><div><dt>Исполнитель</dt><dd>{person(card.assignee)}</dd></div>
      {task.recurrence !== 'NONE' && <div><dt>Повторение</dt><dd>{recurrenceLabel[task.recurrence]}</dd></div>}</dl>
    <Notice>{action.error}</Notice>
    <div className="dialog-actions">
      {task.allowedTransitions.map(status => <button key={status} className={status === 'IN_PROGRESS' && card.status === 'IN_REVIEW' ? '' : 'primary'}
        disabled={action.busy} onClick={() => card.status === 'IN_REVIEW' && status === 'IN_PROGRESS' ? setReturning(true) : move(status)}>
        {transitionLabel(card.status, status)}
      </button>)}
      {allowed.includes('EDIT') && <button disabled={action.busy} onClick={() => { setTab('details'); setEdit(!edit) }}>{edit ? 'Отмена' : 'Редактировать'}</button>}
      {allowed.includes('DELETE') && <button disabled={action.busy} onClick={() => {
        if (window.confirm('Удалить задачу?')) change(async () => {
          await api.write(path + '?expectedVersion=' + card.version, 'DELETE')
          close()
        })
      }}>Удалить задачу</button>}
    </div>
    {returning && task.card.status === 'IN_REVIEW' && <form className="stack detail-section" onSubmit={event => {
      event.preventDefault()
      move('IN_PROGRESS', String(new FormData(event.currentTarget).get('reason')))
    }}>
      <label>Причина возврата<textarea name="reason" maxLength={2000} required /></label>
      <div className="dialog-actions"><button className="primary" disabled={action.busy}>Вернуть на доработку</button>
        <button type="button" onClick={() => setReturning(false)}>Отмена</button></div>
    </form>}
    <div className="detail-tabs" aria-label="Сведения о задаче">
      {Object.entries({ details: 'Детали', comments: 'Комментарии', history: 'История', files: 'Вложения' }).map(([id, label]) =>
        <button key={id} aria-pressed={tab === id} onClick={() => setTab(id)}>{label}</button>)}
    </div>
    {tab === 'details' && <>
      {edit && allowed.includes('EDIT') ? <form key={card.version} className="stack detail-section" onSubmit={event => {
        event.preventDefault()
        const form = event.currentTarget
        change(async () => {
          await api.write(path, 'PUT', { ...taskFields(form), ...version })
          setEdit(false)
        })
      }}>
        <TaskFields task={{ ...card, description: task.description, recurrence: task.recurrence }} />
        <button className="primary" disabled={action.busy}>Сохранить</button>
      </form> : <section className="detail-section"><h3>Описание</h3><p className="preserve">{task.description || 'Описание не добавлено'}</p></section>}
      {allowed.includes('REASSIGN') && <form className="inline-form detail-section" onSubmit={event => {
        event.preventDefault()
        const assigneeId = new FormData(event.currentTarget).get('assigneeId')
        change(async () => { await api.write(path + '/assignee', 'PUT', { assigneeId, ...version }) })
      }}>
        <label>Сменить исполнителя<select key={card.assignee.id} name="assigneeId" defaultValue={card.assignee.id} required>
          {members.filter(member => member.id !== card.author.id).map(member => <option key={member.id} value={member.id}>{person(member)}</option>)}
        </select></label><button disabled={action.busy}>Назначить</button>
      </form>}
      <section className="detail-section"><h3>Подзадачи</h3>
        <ul className="rows">{task.subtasks.map((item, index) => <li key={item.id}>
          <label className="checkbox"><input type="checkbox" checked={item.done} disabled={action.busy || !allowed.includes('TOGGLE_SUBTASK')}
            onChange={event => {
              const done = event.target.checked
              change(async () => { await api.write(path + '/subtasks/' + item.id + '/completion', 'PUT', { done, ...version }) })
            }} />{item.title}</label>
          {allowed.includes('MANAGE_SUBTASKS') && <div className="row-actions">
            <button type="button" disabled={action.busy || index === 0} aria-label={'Поднять: ' + item.title} onClick={() => {
              const ids = task.subtasks.map(subtask => subtask.id)
              ids.splice(index, 1)
              ids.splice(index - 1, 0, item.id)
              change(async () => { await api.write(path + '/subtasks/order', 'PUT', { ids, ...version }) })
            }}>↑</button>
            <button disabled={action.busy} aria-label={'Переименовать: ' + item.title} onClick={() => {
              const title = window.prompt('Название подзадачи', item.title)?.trim()
              if (title && title !== item.title) change(async () => { await api.write(path + '/subtasks/' + item.id, 'PUT', { title, ...version }) })
            }}>Править</button>
            <button disabled={action.busy} aria-label={'Удалить: ' + item.title} onClick={() => {
              if (window.confirm('Удалить подзадачу?')) change(async () => {
                await api.write(path + '/subtasks/' + item.id + '?expectedVersion=' + card.version, 'DELETE')
              })
            }}>Удалить</button>
          </div>}
        </li>)}</ul>
        {task.subtasks.length === 0 && <p className="muted">Подзадач пока нет</p>}
        {allowed.includes('MANAGE_SUBTASKS') && <form className="inline-form" onSubmit={event => {
          event.preventDefault()
          const form = event.currentTarget
          const title = String(new FormData(form).get('title')).trim()
          change(async () => { await api.write(path + '/subtasks', 'POST', { title, ...version }); form.reset() })
        }}>
          <label>Новая подзадача<input name="title" maxLength={200} required /></label><button disabled={action.busy}>Добавить</button>
        </form>}
      </section>
    </>}
    {tab === 'comments' && <>
      {allowed.includes('COMMENT') && <form className="stack detail-section" onSubmit={event => {
        event.preventDefault()
        const form = event.currentTarget
        const text = String(new FormData(form).get('text')).trim()
        change(async () => { await api.write(path + '/comments', 'POST', { text }); form.reset() })
      }}>
        <label>Комментарий<textarea name="text" placeholder="Напишите комментарий. Упоминание — @логин" maxLength={4000} required /></label>
        <button className="primary" disabled={action.busy}>Отправить</button>
      </form>}
      <Timeline api={api} path={path + '/comments'} page={task.comments} render={(item: Comment) => <li key={item.id}>
        <div><strong>{person(item.author)}</strong><small>{date(item.createdAt)}</small><p className="preserve">{item.text}</p></div>
        {item.author.id === viewer.id && <button disabled={action.busy} onClick={() => {
          if (window.confirm('Удалить комментарий?')) change(async () => { await api.write(path + '/comments/' + item.id, 'DELETE') })
        }}>Удалить</button>}
      </li>} />
    </>}
    {tab === 'history' && <Timeline api={api} path={path + '/history'} page={task.history} render={(item: Transition) => <li key={item.version}>
      <div><strong>{statusLabel[item.fromStatus]} → {statusLabel[item.toStatus]}</strong><small>{person(item.actor)} · {date(item.occurredAt)}</small>
        {item.reason && <p className="preserve">{item.reason}</p>}</div>
    </li>} />}
    {tab === 'files' && <Attachments api={api} path={path + '/attachments'} task={task} viewer={viewer} onUpdate={onUpdate} />}
  </div>
}

function Timeline<T>({ api, path, page, render }: {
  api: Api; path: string; page: Page<T>; render: (item: T) => React.ReactNode
}) {
  const [loaded, setLoaded] = useState<{ base: Page<T>; page: Page<T> }>()
  const current = loaded?.base === page ? loaded.page : page
  const action = useAction()
  return <section className="detail-section">
    <Notice>{action.error}</Notice>
    {!current.nodes.length && <p className="muted">Записей пока нет</p>}
    <ul className="rows timeline">{current.nodes.map(render)}</ul>
    {current.pageInfo.hasNextPage && <button disabled={action.busy} onClick={() => void action.run(async () => {
      const next = await api.get<Page<T>>(path + '?first=20' + pageQuery(current.pageInfo.endCursor))
      setLoaded({ base: page, page: { ...next, nodes: [...current.nodes, ...next.nodes] } })
    })}>Показать ещё</button>}
  </section>
}
