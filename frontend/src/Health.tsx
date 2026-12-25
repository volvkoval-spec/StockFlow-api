import { useEffect, useState } from 'react'

const messages = {
  pending: 'Проверяем подключение…',
  ready: 'Сервер и база данных доступны',
  database: 'База данных недоступна',
  offline: 'Нет ответа от сервера'
}

export function Health() {
  const [state, setState] = useState<keyof typeof messages>('pending')
  async function check() {
    setState('pending')
    try {
      const response = await fetch('/api/v1/health', {
        cache: 'no-store', signal: AbortSignal.timeout(8000)
      })
      const { status } = await response.json()
      if (response.ok && status === 'UP') setState('ready')
      else setState(status === 'DOWN' ? 'database' : 'offline')
    } catch {
      setState('offline')
    }
  }

  useEffect(() => { void check() }, [])
  return <section>
    <h1>Состояние системы</h1>
    <p role="status" className={state}>{messages[state]}</p>
    <button disabled={state === 'pending'} onClick={check}>Проверить ещё раз</button>
  </section>
}
