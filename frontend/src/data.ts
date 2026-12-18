import { useCallback, useEffect, useRef, useState } from 'react'
import { ApiError, errorText, pageQuery } from './api'
import type { Api, Page } from './api'

export async function allPages<T>(api: Api, path: string, signal: AbortSignal) {
  const items: T[] = []
  let cursor: string | null = null
  do {
    const page: Page<T> = await api.get<Page<T>>(path + '?first=50' + pageQuery(cursor), signal)
    items.push(...page.nodes)
    cursor = page.pageInfo.hasNextPage ? page.pageInfo.endCursor : null
  } while (cursor)
  return items
}

export function useRemote<T>(read: (signal: AbortSignal) => Promise<T>, version = 0) {
  const [result, setResult] = useState<{ value?: T; error?: string }>({})
  const [revision, setRevision] = useState(0)
  const reload = useCallback(() => setRevision(value => value + 1), [])
  useEffect(() => {
    const controller = new AbortController()
    void read(controller.signal).then(value => {
      if (!controller.signal.aborted) setResult({ value })
    }, failure => {
      if (!controller.signal.aborted) setResult({ error: errorText(failure) })
    })
    return () => controller.abort()
  }, [read, revision, version])
  return { ...result, reload }
}

export function useAction() {
  const guard = useRef(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  async function run(action: () => Promise<void>, onError?: (error: unknown) => void) {
    if (guard.current) return
    guard.current = true
    setBusy(true)
    setError('')
    try {
      await action()
    } catch (failure) {
      setError(errorText(failure))
      onError?.(failure)
    } finally {
      guard.current = false
      setBusy(false)
    }
  }
  return { busy, error, run }
}

export function useTeamEvents(api: Api, path: string, onUpdate: () => void, onRemoved: () => void) {
  const [connected, setConnected] = useState(false)
  useEffect(() => {
    const controller = new AbortController()
    let timer: ReturnType<typeof setTimeout>
    const connect = async () => {
      try {
        const response = await api.response(path + '/events', {
          headers: { Accept: 'text/event-stream' }, signal: controller.signal,
        })
        if (!response.body) throw new Error('Empty event stream')
        const reader = response.body.pipeThrough(new TextDecoderStream()).getReader()
        let buffer = ''
        while (true) {
          const { value, done } = await reader.read()
          if (done || controller.signal.aborted) break
          buffer += value
          const frames = buffer.split(/\r?\n\r?\n/)
          buffer = frames.pop() ?? ''
          if (frames.some(frame => /^event:\s*(ready|changed)\s*$/m.test(frame))) {
            setConnected(true)
            onUpdate()
          }
        }
      } catch (failure) {
        if (controller.signal.aborted) return
        if (failure instanceof ApiError && failure.status === 404) {
          onRemoved()
          return
        }
      }
      if (!controller.signal.aborted) {
        setConnected(false)
        timer = setTimeout(() => void connect(), 3000)
      }
    }
    void connect()
    return () => {
      controller.abort()
      clearTimeout(timer)
    }
  }, [api, path, onUpdate, onRemoved])
  return connected
}
