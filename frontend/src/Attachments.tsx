import { useCallback, useState } from 'react'
import type { Api, Task, Viewer } from './api'
import { useAction, useRemote } from './data'
import { Notice } from './ui'

type Attachment = { id: string; uploaderId: string; name: string; size: number }
type UploadSession = { id: string; partCount: number; partSize: number }
type SignedPart = { number: number; url: string; checksum: string; contentLength: number }

async function upload(api: Api, path: string, file: File, report: (progress: number) => void) {
  if (!/\.(pdf|jpe?g|png|txt|html)$/i.test(file.name) || !file.size || file.size > 256 * 1024 * 1024) {
    throw new Error('Выберите PDF, JPG, PNG, TXT или HTML размером до 256 МиБ.')
  }
  const session = await api.write<UploadSession>(path, 'POST', { name: file.name, size: file.size })
  const item = path + '/' + session.id
  try {
    const chunks = []
    const parts = []
    for (let index = 0; index < session.partCount; index++) {
      const chunk = file.slice(index * session.partSize, (index + 1) * session.partSize)
      const digest = new Uint8Array(await crypto.subtle.digest('SHA-256', await chunk.arrayBuffer()))
      chunks.push(chunk)
      parts.push({ number: index + 1, checksum: btoa(String.fromCharCode(...digest)) })
    }
    const signed = await api.write<SignedPart[]>(item + '/parts', 'POST', { parts })
    const tags = []
    for (const part of signed) {
      const url = new URL(part.url)
      if (url.protocol !== 'https:') throw new Error('Хранилище вернуло адрес без HTTPS.')
      const chunk = chunks[part.number - 1]
      if (!chunk || chunk.size !== part.contentLength) throw new Error('Сервер вернул неверный размер части.')
      const response = await fetch(url, {
        method: 'PUT', body: chunk, headers: { 'x-amz-checksum-sha256': part.checksum },
        credentials: 'omit', redirect: 'error', referrerPolicy: 'no-referrer',
      })
      const etag = response.headers.get('ETag')
      if (!response.ok || !etag) throw new Error('Не удалось загрузить часть файла.')
      tags.push({ number: part.number, etag })
      report(Math.floor(tags.length / signed.length * 100))
    }
    await api.write(item + '/complete', 'POST', { parts: tags.sort((first, second) => first.number - second.number) })
  } catch (failure) {
    await api.write(item + '/upload', 'DELETE').catch(() => undefined)
    throw failure
  }
}

export function Attachments({ api, path, task, viewer, onUpdate }: {
  api: Api; path: string; task: Task; viewer: Viewer; onUpdate: () => void
}) {
  const attachments = useRemote(useCallback((signal: AbortSignal) =>
    api.get<Attachment[]>(path, signal), [api, path]))
  const action = useAction()
  const [progress, setProgress] = useState<number>()
  const canAttach = task.allowedActions.includes('ATTACH')
  return <section className="detail-section">
    <h3>Вложения</h3>
    <Notice>{action.error || attachments.error}</Notice>
    {attachments.error && <button onClick={attachments.reload}>Обновить вложения</button>}
    {attachments.value?.length === 0 && <p className="muted">Вложений пока нет</p>}
    <ul className="rows">{attachments.value?.map(item => {
      const canDelete = canAttach && (task.card.author.id === viewer.id || item.uploaderId === viewer.id)
      return <li key={item.id}>
        <button className="text-button" disabled={action.busy} onClick={() => void action.run(async () => {
          const response = await api.response(path + '/' + item.id + '/download')
          const blob = new Blob([await response.blob()], { type: 'application/octet-stream' })
          const objectUrl = URL.createObjectURL(blob)
          const link = document.createElement('a')
          link.href = objectUrl
          link.download = item.name
          document.body.append(link)
          link.click()
          link.remove()
          setTimeout(() => URL.revokeObjectURL(objectUrl), 1000)
        })}>{item.name}<small>{new Intl.NumberFormat('ru').format(item.size)} байт</small></button>
        {canDelete && <button disabled={action.busy} onClick={() => {
          if (window.confirm('Удалить вложение?')) void action.run(async () => {
            await api.write(path + '/' + item.id, 'DELETE')
            attachments.reload()
            onUpdate()
          })
        }}>Удалить</button>}
      </li>
    })}</ul>
    {canAttach && <form className="stack" onSubmit={event => {
      event.preventDefault()
      const form = event.currentTarget
      const file = new FormData(form).get('file')
      if (!(file instanceof File)) return
      void action.run(async () => {
        setProgress(0)
        try {
          await upload(api, path, file, setProgress)
          form.reset()
          attachments.reload()
          onUpdate()
        } finally { setProgress(undefined) }
      })
    }}>
      <label>Добавить файл<input type="file" name="file" accept=".pdf,.jpg,.jpeg,.png,.txt,.html" required disabled={action.busy} /></label>
      <button disabled={action.busy}>Загрузить</button>
      {progress !== undefined && <progress aria-label="Загрузка файла" max={100} value={progress} />}
    </form>}
  </section>
}
