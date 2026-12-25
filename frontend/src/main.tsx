import {Analytics} from "./Analytics"
import { useState, useEffect } from 'react'
import { createRoot } from 'react-dom/client'
import { Health } from './Health'
import './style.css'
import {Inventory} from './Inventory'

const roles = { ADMIN: 'Администратор', OPERATOR: 'Оператор' }
type User = { id: number, login: string, active: boolean, role: keyof typeof roles }

async function api(path: string, method = 'GET', data?: object, key?: string) {
  const headers = new Headers({ 'Content-Type': 'application/json' })
  if (key) headers.set('Idempotency-Key', key)
  if (method !== 'GET') {
    const csrf = await fetch('/api/v1/csrf', { cache: 'no-store' })
    if (!csrf.ok) throw Error('Не удалось подтвердить запрос')
    headers.set('X-CSRF-TOKEN', (await csrf.json()).token)
  }
  const res = await fetch('/api/v1/' + path, { method, headers, body: JSON.stringify(data) })
  if (res.status === 204) return
  if (res.status === 401 && !(method === 'POST' && path === 'session')) {
    window.dispatchEvent(new Event('expired'))
    return
  }
  const result = await res.json()
  if (!res.ok) throw Error(result.message || 'Ошибка запроса')
  return result
}

function App() {
  const [me, setMe] = useState<User | null>(null)
  const [demo,setDemo] = useState(false)
  const [users, setUsers] = useState<User[]>([])
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(true)
  const [route, setRoute] = useState(location.hash)
  const admin = me?.role === 'ADMIN'

  function clear() {
    setDemo(false)
    setMe(null)
    setUsers([])
    location.hash = ''
  }
  async function run(action: () => Promise<void>) {
    setBusy(true)
    setError('')
    try { await action() }
    catch (e) { setError(e instanceof Error && !(e instanceof TypeError) ? e.message : 'Сервер недоступен') }
    finally { setBusy(false) }
  }
  useEffect(() => {
    const navigate = () => setRoute(location.hash)
    window.addEventListener('hashchange', navigate)
    window.addEventListener('expired', clear)
    void run(async () => {
      const session = await api('session')
      if (session) setDemo((await api('mode')).demo)
      setMe(session || null)
    })
    return () => {
      window.removeEventListener('hashchange', navigate)
      window.removeEventListener('expired', clear)
    }
  }, [])
  async function refresh() { setUsers(await api('users') || []) }
  useEffect(() => {
    if (admin && route === '#users') void run(refresh)
    if (me && !admin && route === '#users') location.hash = ''
  }, [admin, route, me])
  function patch(id: number, change: Partial<User>) {
    void run(async () => {
      await api('users/' + id, 'PATCH', change)
      await refresh()
    })
  }
  return <main>
    <header><span aria-hidden="true">⇄</span> StockFlow</header>
    {error && <p role="alert">{error}</p>}
    {!me ? <form onSubmit={e => {
      e.preventDefault()
      const data = Object.fromEntries(new FormData(e.currentTarget))
      void run(async () => {
        const user = await api('session', 'POST', data)
        const local = (await api('mode')).demo
        setDemo(local)
        setMe(user)
        if (local) location.hash = 'dashboard'
      })
    }}>
      <h1>Вход в систему</h1>
      <label>Логин<input name="login" autoComplete="username" required /></label>
      <label>Пароль<input name="password" type="password" autoComplete="current-password" required /></label>
      <button disabled={busy}>Войти</button>
    </form> : <>
      <div className="bar">{me.login} · {roles[me.role]}
        <button disabled={busy} onClick={() => void run(async () => {
          await api('session', 'DELETE')
          clear()
        })}>Выйти</button>
      </div>
      <nav><a href="#">Обзор</a><a href="#inventory">Склад</a><a href="#dashboard">Панель</a><a href="#operations">Журнал</a><a href="#report">Отчёт</a>{admin && <a href="#users">Пользователи</a>}</nav>
      {admin && route === '#users' ? <>
        <h1>Пользователи</h1>
        <form onSubmit={e => {
          e.preventDefault()
          const form = e.currentTarget
          const data = Object.fromEntries(new FormData(form))
          void run(async () => {
            await api('users', 'POST', data)
            form.reset()
            await refresh()
          })
        }}>
          <label>Логин<input name="login" required autoComplete="off" /></label>
          <small>3–40 символов, латиница, цифры, точка, дефис или подчёркивание</small>
          <label>Пароль<input name="password" required type="password" minLength={12} autoComplete="new-password" /></label>
          <small>Минимум 12 символов, максимум 72 байта</small>
          <label>Роль<select name="role"><option value="OPERATOR">Оператор</option><option value="ADMIN">Администратор</option></select></label>
          <button disabled={busy}>Создать пользователя</button>
        </form>
        {users.map(u => <article key={u.id}>
          <strong>{u.login}</strong>
          <select aria-label={'Роль ' + u.login} value={u.role} disabled={busy || u.id === me.id}
            onChange={e => patch(u.id, {role:e.target.value as User['role']})}>
            <option value="OPERATOR">Оператор</option><option value="ADMIN">Администратор</option>
          </select>
          <button disabled={busy || u.id === me.id} onClick={() => patch(u.id,{active:!u.active})}>
            {u.active ? 'Отключить' : 'Включить'}
          </button>
        </article>)}
      </> : route === '#inventory' ? <Inventory api={api} /> : ["#dashboard","#operations","#report"].includes(route) ? <Analytics demo={demo} api={api} page={route.slice(1)} /> : <Health />}
    </>}
  </main>
}

createRoot(document.getElementById('root')!).render(<App />)
