import { useCallback, useState } from 'react'
import type { FormEvent } from 'react'
import { pageQuery, transitionInput } from './api'
import type { Api, Board, Challenge, Member, Page, Status, Task, TaskCard, Team, Viewer } from './api'
import { allPages, useAction, useRemote, useTeamEvents } from './data'
import { Dialog, Notice, TaskFields, Wordmark } from './ui'
import { date, initials, person, priorityLabel, statuses, statusLabel, taskFields, transitionLabel } from './format'
import { TaskDialog } from './TaskDialog'

type View = 'board' | 'list'
type Modal = 'team' | 'members' | 'new' | 'profile' | null

export function Workspace({ api, leave }: { api: Api; leave: () => void }) {
  const loadWorkspace = useCallback(async (signal: AbortSignal) => {
    const [viewer, teams] = await Promise.all([api.get<Viewer>('/api/user', signal), allPages<Team>(api, '/api/teams', signal)])
    return { viewer, teams }
  }, [api])
  const workspace = useRemote(loadWorkspace)
  const reloadWorkspace = workspace.reload
  const [selected, setSelected] = useState<string>()
  const [hidden, setHidden] = useState<string>()
  const [modal, setModal] = useState<Modal>(null)
  const [accessMessage, setAccessMessage] = useState('')
  const action = useAction()
  const teams = workspace.value?.teams.filter(item => item.id !== hidden) ?? []
  const team = teams.find(item => item.id === selected) ?? teams[0]
  const viewer = workspace.value?.viewer
  const onRemoved = useCallback((teamId: string) => {
    setHidden(teamId)
    setAccessMessage('Доступ к команде закрыт.')
    reloadWorkspace()
  }, [reloadWorkspace])

  function submitTeam(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const name = String(new FormData(event.currentTarget).get('name')).trim()
    void action.run(async () => {
      const created = await api.write<Team>('/api/teams', 'POST', { name })
      setSelected(created.id)
      workspace.reload()
      setModal(null)
    })
  }

  return <div className="shell">
    <aside className="sidebar">
      <Wordmark />
      <div className="side-heading"><span>Команды</span><button className="icon-button" aria-label="Создать команду" onClick={() => setModal('team')}>+</button></div>
      <nav aria-label="Команды">
        {teams.map(item => <button key={item.id} className={item.id === team?.id ? 'team-nav active' : 'team-nav'}
          aria-current={item.id === team?.id ? 'page' : undefined}
          onClick={() => { setSelected(item.id); setAccessMessage('') }}>
          <span className="team-letter">{initials(item.name)}</span><span>{item.name}</span>
        </button>)}
      </nav>
      {viewer && <button className="viewer" onClick={() => setModal('profile')}>
        <span className="avatar">{initials(person(viewer))}</span><span><strong>{person(viewer)}</strong><small>@{viewer.username}</small></span><span aria-hidden="true">⌄</span>
      </button>}
    </aside>
    <main className="main">
      <Notice>{accessMessage || workspace.error}</Notice>
      {action.error && modal === null && <Notice>{action.error}</Notice>}
      {workspace.error && <button onClick={workspace.reload}>Повторить загрузку</button>}
      {!workspace.value && !workspace.error && <p role="status">Загружаем рабочее пространство…</p>}
      {viewer && team && <TeamSpace key={team.id} api={api} team={team} viewer={viewer} onRemoved={onRemoved} />}
      {viewer && !team && <section className="empty-workspace">
        <h1>Создайте первую команду</h1>
        <p>Добавьте участников, чтобы назначать им задачи.</p>
        <button className="primary" onClick={() => setModal('team')}>Создать команду</button>
      </section>}
    </main>
    {modal === 'team' && <Dialog title="Новая команда" close={() => setModal(null)}>
      <Notice>{action.error}</Notice>
      <form className="stack" onSubmit={submitTeam}>
        <label>Название команды<input name="name" required maxLength={100} /></label>
        <button className="primary" disabled={action.busy}>Создать команду</button>
      </form>
    </Dialog>}
    {modal === 'profile' && viewer && <Profile api={api} viewer={viewer} reload={workspace.reload} close={() => setModal(null)} leave={leave} />}
  </div>
}

function TeamSpace({ api, team, viewer, onRemoved }: { api: Api; team: Team; viewer: Viewer; onRemoved: (teamId: string) => void }) {
  const path = '/api/teams/' + team.id
  const [view, setView] = useState<View>('board')
  const [modal, setModal] = useState<Modal>(null)
  const [openTask, setOpenTask] = useState<string>()
  const [rework, setRework] = useState<Task>()
  const [drag, setDrag] = useState<TaskCard>()
  const [target, setTarget] = useState<Status>()
  const [sort, setSort] = useState('CREATED')
  const [direction, setDirection] = useState('DESC')
  const [revision, setRevision] = useState(0)
  const action = useAction()
  const readMembers = useCallback((signal: AbortSignal) => allPages<Member>(api, path + '/members', signal), [api, path])
  const members = useRemote(readMembers)
  const reloadMembers = members.reload
  const update = useCallback(() => setRevision(value => value + 1), [])
  const updateTeam = useCallback(() => {
    update()
    reloadMembers()
  }, [update, reloadMembers])
  const removedTeamId = team.id
  const closeTeam = useCallback(() => onRemoved(removedTeamId), [onRemoved, removedTeamId])
  const connected = useTeamEvents(api, path, updateTeam, closeTeam)

  function createTask(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    void action.run(async () => {
      const task = await api.write<TaskCard>(path + '/tasks', 'POST', {
        ...taskFields(form), assigneeId: new FormData(form).get('assigneeId'),
      })
      update()
      setModal(null)
      setOpenTask(task.id)
    })
  }

  function move(card: TaskCard, status: Status) {
    setDrag(undefined)
    setTarget(undefined)
    if (card.status === status) return
    void action.run(async () => {
      const task = await api.get<Task>(path + '/tasks/' + card.id)
      if (!task.allowedTransitions.includes(status) || task.card.version !== card.version) {
        update()
        throw new Error('Переход недоступен или карточка изменилась. Доска обновлена.')
      }
      if (task.card.status === 'IN_REVIEW' && status === 'IN_PROGRESS') {
        setRework(task)
        return
      }
      await api.write(path + '/tasks/' + card.id + '/transitions', 'POST', transitionInput(card.status, status, card.version, ''))
      update()
    }, update)
  }

  return <>
    <header className="main-header"><div className="breadcrumb">Команды <span aria-hidden="true">/</span> {team.name}</div>
      <span className="live" role="status"><i data-connected={connected} />{connected ? 'В сети' : 'Подключение…'}</span>
    </header>
    <div className="page-title"><div><h1>{team.name}</h1><p className="muted">Задачи команды</p></div>
      <div className="page-actions">
        <button onClick={() => setModal('members')}>Участники{members.value && ' · ' + members.value.length}</button>
        <button className="primary" onClick={() => setModal('new')}>＋ Новая задача</button>
      </div>
    </div>
    <div className="toolbar">
      <div className="view-switch" aria-label="Вид задач">
        <button aria-pressed={view === 'board'} onClick={() => setView('board')}>▥ Доска</button>
        <button aria-pressed={view === 'list'} onClick={() => setView('list')}>☰ Список</button>
      </div>
      {view === 'list' && <div className="toolbar-sort">
        <select aria-label="Сортировка" value={sort} onChange={event => setSort(event.target.value)}>
          <option value="CREATED">По созданию</option><option value="TITLE">По названию</option><option value="STATUS">По статусу</option>
          <option value="PRIORITY">По приоритету</option><option value="DUE_DATE">По сроку</option>
          <option value="ASSIGNEE">По исполнителю</option><option value="AUTHOR">По автору</option>
        </select>
        <button aria-label="Порядок сортировки" onClick={() => setDirection(direction === 'DESC' ? 'ASC' : 'DESC')}>{direction === 'DESC' ? '↓' : '↑'}</button>
      </div>}
      <button className="text-button refresh" onClick={updateTeam}>Обновить</button>
    </div>
    <Notice>{action.error}</Notice>
    {view === 'board'
      ? <BoardView api={api} path={path} revision={revision} open={setOpenTask}
          drag={drag} target={target} onTarget={setTarget} start={setDrag} move={move} />
      : <ListView key={sort + direction} api={api} path={path} revision={revision} sort={sort} direction={direction} open={setOpenTask} />}
    {modal === 'new' && <Dialog title="Новая задача" close={() => setModal(null)}>
      <Notice>{action.error || members.error}</Notice>
      <form className="stack" onSubmit={createTask}>
        <fieldset disabled={action.busy || !members.value?.some(member => member.id !== viewer.id)}>
          <TaskFields />
          <label>Исполнитель<select name="assigneeId" required defaultValue=""><option value="" disabled>Выберите участника</option>
            {members.value?.filter(member => member.id !== viewer.id).map(member => <option key={member.id} value={member.id}>{person(member)}</option>)}
          </select></label>
          <button className="primary">Создать задачу</button>
        </fieldset>
        {members.value && !members.value.some(member => member.id !== viewer.id) && <p className="muted">Сначала добавьте другого участника команды.</p>}
      </form>
    </Dialog>}
    {modal === 'members' && <TeamMembers api={api} path={path} team={team} viewer={viewer} members={members} close={() => setModal(null)} />}
    {openTask && <TaskDialog key={openTask} api={api} path={path + '/tasks/' + openTask} viewer={viewer}
      members={members.value ?? []} revision={revision} onUpdate={update} close={() => setOpenTask(undefined)} />}
    {rework && <Dialog title={transitionLabel('IN_REVIEW', 'IN_PROGRESS')} close={() => setRework(undefined)}>
      <form className="stack" onSubmit={event => {
        event.preventDefault()
        const reason = String(new FormData(event.currentTarget).get('reason'))
        void action.run(async () => {
          await api.write(path + '/tasks/' + rework.card.id + '/transitions', 'POST',
            transitionInput('IN_REVIEW', 'IN_PROGRESS', rework.card.version, reason))
          update()
          setRework(undefined)
        })
      }}>
        <Notice>{action.error}</Notice>
        <label>Причина возврата<textarea name="reason" required maxLength={2000} /></label>
        <button className="primary" disabled={action.busy}>Вернуть на доработку</button>
      </form>
    </Dialog>}
  </>
}

function mergePage<T extends { id: string }>(previous: Page<T>, next: Page<T>): Page<T> {
  const visible = new Set(previous.nodes.map(item => item.id))
  return { ...next, nodes: [...previous.nodes, ...next.nodes.filter(item => !visible.has(item.id))] }
}

function BoardView({ api, path, revision, open, drag, target, onTarget, start, move }: {
  api: Api; path: string; revision: number; open: (id: string) => void
  drag?: TaskCard; target?: Status; onTarget: (target?: Status) => void
  start: (card?: TaskCard) => void; move: (card: TaskCard, status: Status) => void
}) {
  const read = useCallback((signal: AbortSignal) => api.get<Board>(path + '/board?first=20', signal), [api, path])
  const board = useRemote(read, revision)
  const [extra, setExtra] = useState<{ base: Board; columns: Board['columns'] }>()
  const action = useAction()
  const columns = extra?.base === board.value ? extra?.columns : board.value?.columns

  function more(status: Status, page: Page<TaskCard>) {
    const base = board.value
    if (!base || !columns) return
    void action.run(async () => {
      const next = await api.get<Board>(path + '/board?first=20&status=' + status + pageQuery(page.pageInfo.endCursor))
      setExtra({ base, columns: columns.map(column => column.status === status
        ? { status, cards: mergePage(page, next.columns[0].cards) } : column) })
    })
  }

  return <>
    <Notice>{board.error || action.error}</Notice>
    {board.error && <button onClick={board.reload}>Повторить загрузку доски</button>}
    {!board.value && !board.error && <p role="status">Загружаем доску…</p>}
    {columns && <div className="board">{statuses.map(status => {
      const page = columns.find(column => column.status === status)?.cards
      return <section key={status} className="column" data-drop={target === status && drag?.status !== status}
        aria-label={statusLabel[status]}
        onDragOver={event => { if (drag) { event.preventDefault(); onTarget(status) } }}
        onDrop={event => { event.preventDefault(); if (drag) move(drag, status) }}>
        <header><span className={'status-dot ' + status} aria-hidden="true" /><h2>{statusLabel[status]}</h2><span className="column-count">{page?.nodes.length ?? 0}{page?.pageInfo.hasNextPage && '+'}</span></header>
        <div className="cards">
          {page?.nodes.map(card => <article draggable key={card.id} className="card"
            onDragStart={event => { event.dataTransfer.setData('text/plain', card.id); event.dataTransfer.effectAllowed = 'move'; start(card) }}
            onDragEnd={() => { start(); onTarget() }}>
            <button className="card-title" onClick={() => open(card.id)}>{card.title}</button>
            <div className="card-flags"><span className={'priority ' + card.priority}>{priorityLabel[card.priority]}</span>
              {card.dueDate && <span className={card.overdue ? 'overdue' : ''}>{card.overdue && 'Просрочено · '}{date(card.dueDate)}</span>}</div>
            <footer><span className="avatar">{initials(person(card.assignee))}</span><span>{person(card.assignee)}</span>
              {card.subtaskCount > 0 && <span className="check-count">✓ {card.completedSubtasks}/{card.subtaskCount}</span>}</footer>
          </article>)}
          {!page?.nodes.length && <p className="column-empty">Пока пусто</p>}
          {page?.pageInfo.hasNextPage && <button disabled={action.busy} onClick={() => more(status, page)}>Показать ещё</button>}
        </div>
      </section>
    })}</div>}
  </>
}

function ListView({ api, path, revision, sort, direction, open }: {
  api: Api; path: string; revision: number; sort: string; direction: string; open: (id: string) => void
}) {
  const listPath = path + '/tasks?first=20&sort=' + sort + '&direction=' + direction
  const list = useRemote(useCallback((signal: AbortSignal) =>
    api.get<Page<TaskCard>>(listPath, signal), [api, listPath]), revision)
  const [extra, setExtra] = useState<{ base: Page<TaskCard>; page: Page<TaskCard> }>()
  const page = extra?.base === list.value ? extra?.page : list.value
  const action = useAction()
  return <>
    <Notice>{list.error || action.error}</Notice>
    {list.error && <button onClick={list.reload}>Повторить загрузку списка</button>}
    {!page && !list.error && <p role="status">Загружаем список…</p>}
    {page && <div className="list-wrap"><table className="task-table">
      <thead><tr><th>Задача</th><th>Статус</th><th>Исполнитель</th><th>Приоритет</th><th>Срок</th></tr></thead>
      <tbody>{page.nodes.map(card => <tr key={card.id}>
        <td><button className="text-button" onClick={() => open(card.id)}>{card.title}</button></td>
        <td>{statusLabel[card.status]}</td><td>{person(card.assignee)}</td>
        <td>{priorityLabel[card.priority]}</td><td className={card.overdue ? 'overdue' : ''}>{card.dueDate ? date(card.dueDate) : '—'}</td>
      </tr>)}</tbody>
    </table>{page.nodes.length === 0 && <p className="column-empty">В команде пока нет задач</p>}</div>}
    {page?.pageInfo.hasNextPage && list.value && <button disabled={action.busy} onClick={() => {
      const base = list.value
      if (base) void action.run(async () => setExtra({ base, page: mergePage(page,
        await api.get<Page<TaskCard>>(listPath + pageQuery(page.pageInfo.endCursor))) }))
    }}>Показать ещё</button>}
  </>
}

function TeamMembers({ api, path, team, viewer, members, close }: {
  api: Api; path: string; team: Team; viewer: Viewer
  members: { value?: Member[]; error?: string; reload: () => void }; close: () => void
}) {
  const action = useAction()
  return <Dialog title="Участники команды" close={close}>
    <Notice>{action.error || members.error}</Notice>
    <ul className="rows">{members.value?.map(member => <li key={member.id}>
      <span className="avatar">{initials(person(member))}</span>
      <span><strong>{person(member)}</strong><small>@{member.username}</small></span>
      {team.myRole === 'CREATOR' && member.id !== viewer.id && <button disabled={action.busy} onClick={() => {
        if (window.confirm('Удалить участника из команды?')) void action.run(async () => {
          await api.write(path + '/members/' + member.id, 'DELETE')
          members.reload()
        })
      }}>Удалить</button>}
    </li>)}</ul>
    {team.myRole === 'CREATOR' && <form className="inline-form" onSubmit={event => {
      event.preventDefault()
      const form = event.currentTarget
      const username = String(new FormData(form).get('username')).trim()
      void action.run(async () => {
        await api.write(path + '/members', 'POST', { username })
        form.reset()
        members.reload()
      })
    }}>
      <label>Логин участника<input name="username" required maxLength={50} /></label>
      <button className="primary" disabled={action.busy}>Добавить</button>
    </form>}
  </Dialog>
}

function Profile({ api, viewer, reload, close, leave }: {
  api: Api; viewer: Viewer; reload: () => void; close: () => void; leave: () => void
}) {
  const action = useAction()
  const [challenge, setChallenge] = useState<Challenge>()
  return <Dialog title="Профиль" close={close}>
    <p><strong>{person(viewer)}</strong> <span className="muted">@{viewer.username}</span></p>
    <Notice>{action.error}</Notice>
    <label className="checkbox"><input type="checkbox" checked={viewer.notificationsEnabled} disabled={action.busy} onChange={event => {
      const notificationsEnabled = event.target.checked
      void action.run(async () => { await api.write('/api/user/notifications', 'PUT', { notificationsEnabled }); reload() })
    }} /> Письма о назначении задач</label>
    <form className="stack" key={challenge?.challengeId ?? 'start'} onSubmit={event => {
      event.preventDefault()
      const fields = Object.fromEntries(new FormData(event.currentTarget))
      void action.run(async () => {
        if (!challenge) setChallenge(await api.write<Challenge>('/api/auth/change-password', 'POST', fields))
        else {
          await api.write('/api/auth/change-password/confirm', 'POST', { ...fields, challengeId: challenge.challengeId })
          leave()
        }
      })
    }}>
      <h3>Смена пароля</h3>
      {challenge ? <>
        <label>Код из письма<input name="code" required inputMode="numeric" pattern="[0-9]{6}" maxLength={6} autoComplete="one-time-code" /></label>
        <label>Новый пароль<input name="newPassword" type="password" required minLength={8} autoComplete="new-password" /></label>
      </> : <label>Текущий пароль<input name="currentPassword" type="password" required autoComplete="current-password" /></label>}
      <button disabled={action.busy}>{challenge ? 'Изменить пароль' : 'Получить код'}</button>
    </form>
    <div className="dialog-actions"><button disabled={action.busy} onClick={() => void action.run(async () => { await api.logout(); leave() })}>Выйти</button></div>
  </Dialog>
}
