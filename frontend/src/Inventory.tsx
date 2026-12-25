import {useEffect, useRef, useState} from 'react'

type Entry = {id:number, name:string, sku?:string, code?:string, minQty?:number, active:boolean}
type Balance = {productId:number, locationId:number, qty:number, editable:boolean}
type Api = (path:string, method?:string, data?:object, key?:string) => Promise<any>
const names = ['Товары','Места хранения','Остатки','Перемещение']
const label = (e:Entry) => (e.sku || e.code) + ' · ' + e.name

export function Inventory({api}:{api:Api}) {
  const [tab,setTab] = useState(2)
  const [products,setProducts] = useState<Entry[]>([])
  const [locations,setLocations] = useState<Entry[]>([])
  const [balances,setBalances] = useState<Balance[]>([])
  const [editing,setEditing] = useState<Entry>()
  const [correct,setCorrect] = useState<Balance>()
  const [error,setError] = useState('')
  const [result,setResult] = useState('')
  const [busy,setBusy] = useState(true)
  const pending = useRef({body:'',key:''})
  const product = tab===0
  const catalog = product ? 'products' : 'locations'
  const transfer = tab===3
  const entries = product ? products : locations

  async function load() {
    const [p,l,b] = await Promise.all(['products','locations','balances'].map(path=>api(path)))
    setProducts(p || [])
    setLocations(l || [])
    setBalances(b || [])
  }
  useEffect(() => { load().catch(()=>setError('Не удалось загрузить склад')).finally(()=>setBusy(false)) },[])
  function change(i:number) {
    setEditing(undefined)
    setCorrect(undefined)
    setTab(i)
    setError('')
    setResult('')
  }
  async function save(path:string, method:string, data:object, form?:HTMLFormElement) {
    if (busy) return
    setBusy(true)
    setResult('')
    setError('')
    const body = JSON.stringify([path,method,data])
    try {
      if (tab>=2 && pending.current.body!==body) pending.current={body,key:crypto.randomUUID()}
      const response=await api(path,method,data,tab>=2 ? pending.current.key : undefined)
      if (!response) return
      pending.current={body:'',key:''}
      form?.reset()
      setEditing(undefined)
      setCorrect(undefined)
      setResult(tab<2 ? 'Запись сохранена' :
        (transfer ? 'Перемещение выполнено' : 'Остаток сохранён') + ' · № ' + response.id)
      try { await load() } catch { setError('Операция завершена. Обновите страницу для сверки остатков.') }
    } catch (e) {
      setError(e instanceof TypeError ? 'Нет ответа. Повторите отправку без изменения данных.' :
        e instanceof Error ? e.message : 'Ошибка сохранения')
    } finally { setBusy(false) }
  }
  function select(title:string, name:string, rows:Entry[]) {
    return <label>{title}<select name={name} required defaultValue="">
      <option value="" disabled>Выберите из списка</option>
      {rows.filter(e=>e.active).map(e=><option key={e.id} value={e.id}>{label(e)}</option>)}
    </select></label>
  }
  function find(rows:Entry[],id:number) {
    const e=rows.find(row=>row.id===id)
    return e ? label(e) : '№ '+id
  }
  return <section>
    <h1>Склад</h1>
    <nav>{names.map((n,i)=><button key={n} disabled={busy || tab===i} onClick={()=>change(i)}>{n}</button>)}</nav>
    {error && <p role="alert">{error}</p>}
    {result && <p className="ready" role="status">{result}</p>}
    {tab<2 ? <>
      <form key={catalog+editing?.id} onSubmit={e=>{
        e.preventDefault()
        const f=new FormData(e.currentTarget)
        const data={name:f.get('name'),...(product ? {minQty:Number(f.get('minQty'))} : {}),
          ...(!editing ? {[product?'sku':'code']:f.get('code')} : {})}
        void save(catalog+(editing?'/'+editing.id:''),editing?'PATCH':'POST',data,e.currentTarget)
      }}>
        {editing ? <h2>{label(editing)}</h2> : <label>{product?'Артикул':'Код'}<input required name="code" maxLength={120}/></label>}
        <label>Название<input name="name" required defaultValue={editing?.name} maxLength={120}/></label>
        {product && <label>Минимальный остаток<input type="number" required name="minQty" min="0" defaultValue={editing?.minQty ?? 0}/></label>}
        <button disabled={busy}>{editing?'Сохранить':'Добавить'}</button>
        {editing && <button type="button" onClick={()=>change(tab)}>Отмена</button>}
      </form>
      <div className="scroll"><table><thead><tr><th>{product?'Артикул':'Код'}</th><th>Название</th>{product&&<th>Мин.</th>}<th>Действия</th></tr></thead>
      <tbody>{entries.map(e=><tr key={e.id}><td>{e.sku||e.code}</td><td>{e.name}{!e.active&&' (отключено)'}</td>{product&&<td>{e.minQty}</td>}
        <td><button disabled={busy} onClick={()=>setEditing(e)}>Изменить</button>
        <button disabled={busy} onClick={()=>void save(catalog+'/'+e.id,'PATCH',{active:!e.active})}>{e.active?'Отключить':'Включить'}</button></td></tr>)}</tbody></table></div>
    </> : <>
      <h2>{transfer?'Перемещение':correct?'Исправление остатка':'Начальный остаток'}</h2>
      <form key={tab+':'+correct?.productId+':'+correct?.locationId} onSubmit={e=>{
        e.preventDefault()
        const f=new FormData(e.currentTarget)
        const data={productId:correct?.productId ?? Number(f.get('productId')),qty:Number(f.get('qty')),
          ...(transfer ? {fromId:Number(f.get('fromId')),toId:Number(f.get('toId'))}
            : {locationId:correct?.locationId ?? Number(f.get('locationId')),previousQty:correct?.qty})}
        void save(transfer?'transfers':'openings',correct?'PATCH':'POST',data,e.currentTarget)
      }}>
        {correct ? <strong>{find(products,correct.productId)} / {find(locations,correct.locationId)}</strong> : <>
          {select('Товар','productId',products)}
          {transfer ? <>{select('Откуда','fromId',locations)}{select('Куда','toId',locations)}</> : select('Место','locationId',locations)}
        </>}
        <label>Количество, шт.<input type="number" name="qty" min="1" max="2147483647" defaultValue={correct?.qty} required/></label>
        <button disabled={busy}>{transfer?'Переместить':correct?'Исправить остаток':'Ввести остаток'}</button>
        {correct && <button type="button" onClick={()=>change(tab)}>Отмена</button>}
      </form>
      {!balances.length ? <small>Остатков пока нет. Добавьте товар и место, затем введите остаток.</small> :
      <div className="scroll"><table><thead><tr><th>Товар</th><th>Место</th><th>Шт.</th><th></th></tr></thead>
        <tbody>{balances.map(b=><tr key={b.productId+'-'+b.locationId}><td>{find(products,b.productId)}</td>
          <td>{find(locations,b.locationId)}</td><td>{b.qty}</td>
          <td>{!transfer&&b.editable&&<button disabled={busy} onClick={()=>setCorrect(b)}>Исправить</button>}</td></tr>)}</tbody>
      </table></div>}
    </>}
  </section>
}
