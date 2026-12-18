import { useState } from 'react'
import type { FormEvent } from 'react'
import { auth, errorText } from './api'
import type { Challenge, Session } from './api'
import { Notice, Wordmark } from './ui'

type Mode = 'login' | 'register' | 'recover'
const titles: Record<Mode, string> = { login: 'Вход в Vedu', register: 'Создать аккаунт', recover: 'Восстановить пароль' }
const otpHint = 'Введите шестизначный код из письма.'

export function Auth({ enter, message }: { enter: (session: Session) => void; message: string }) {
  const [mode, setMode] = useState<Mode>('login')
  const [challenge, setChallenge] = useState<Challenge | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [feedback, setFeedback] = useState(message)

  async function perform(action: () => Promise<void>) {
    setBusy(true)
    setError('')
    setFeedback('')
    try { await action() } catch (failure) { setError(errorText(failure)) } finally { setBusy(false) }
  }

  function switchMode(next: Mode) {
    setMode(next)
    setChallenge(null)
    setError('')
    setFeedback('')
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const fields = Object.fromEntries(new FormData(event.currentTarget).entries())
    void perform(async () => {
      if (!challenge) {
        setChallenge(await auth<Challenge>(mode, fields))
      } else if (mode === 'recover') {
        await auth('recover/set', { ...fields, challengeId: challenge.challengeId })
        switchMode('login')
        setFeedback('Пароль обновлён. Войдите с новым паролем.')
      } else {
        enter(await auth<Session>('verify', { ...fields, challengeId: challenge.challengeId }))
      }
    })
  }

  return <main className="auth-page">
    <aside className="auth-brand"><Wordmark /><p>От задачи<br />до результата.</p></aside>
    <section className="auth-content">
      <div className="auth-mobile"><Wordmark /></div>
      <div className="auth-panel">
        <h1>{challenge ? 'Подтверждение входа' : titles[mode]}</h1>
        {challenge && <p className="muted">{otpHint}</p>}
        <Notice>{error}</Notice>
        {feedback && <p role="status" className="muted">{feedback}</p>}
        <form key={mode + (challenge ? '-confirm' : '')} onSubmit={submit} className="stack">
          <fieldset disabled={busy}>
            {challenge ? <>
              <label>Код из письма<input name="code" autoComplete="one-time-code" inputMode="numeric" pattern="[0-9]{6}" maxLength={6} required /></label>
              {mode === 'recover' && <label>Новый пароль<input name="newPassword" type="password" autoComplete="new-password" minLength={8} required /></label>}
            </> : <>
              <label>Логин<input name="username" autoComplete="username" minLength={3} maxLength={50} pattern="[a-zA-Z0-9._\-]+" required /></label>
              {mode === 'register' && <>
                <label>Имя<input name="displayName" autoComplete="name" maxLength={100} required /></label>
                <label>Эл. почта<input name="email" type="email" autoComplete="email" maxLength={254} required /></label>
              </>}
              {mode !== 'recover' && <label>Пароль<input name="password" type="password" autoComplete={mode === 'login' ? 'current-password' : 'new-password'} minLength={mode === 'register' ? 8 : undefined} required /></label>}
            </>}
            <button type="submit" className="primary">{busy ? 'Подождите…' : challenge ? 'Подтвердить' : mode === 'login' ? 'Войти' : 'Получить код'}</button>
          </fieldset>
        </form>
        <div className="auth-links">
          {challenge && mode !== 'recover' && <button className="text-button" disabled={busy} onClick={() => void perform(async () => {
            setChallenge(await auth<Challenge>('resend', { challengeId: challenge.challengeId }))
            setFeedback('Запрошен новый код.')
          })}>Отправить код снова</button>}
          {challenge || mode !== 'login'
            ? <button className="text-button" disabled={busy} onClick={() => switchMode('login')}>Вернуться ко входу</button>
            : <>
              <button className="text-button" disabled={busy} onClick={() => switchMode('register')}>Создать аккаунт</button>
              <button className="text-button" disabled={busy} onClick={() => switchMode('recover')}>Забыли пароль?</button>
            </>}
        </div>
      </div>
    </section>
  </main>
}
