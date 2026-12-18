import { useState } from 'react'
import { createApi } from './api'
import type { Api } from './api'
import { Auth } from './Auth'
import { Workspace } from './Workspace'

export function App() {
  const [api, setApi] = useState<Api | null>(null)
  const [message, setMessage] = useState('')
  if (api) return <Workspace api={api} leave={() => setApi(null)} />
  return <Auth message={message} enter={session => {
    setMessage('')
    setApi(createApi(session, () => {
      setMessage('Сессия истекла. Войдите снова.')
      setApi(null)
    }))
  }} />
}
