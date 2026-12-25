import {useEffect,useState} from 'react'
import './analytics.css'

type Item = {id:number,name:string,sku?:string,code?:string}
type Group = {key:number | number[],count:number,units:number}
type Row = {id:number,createdAt:string,kind:string,productId:number,fromId:number,toId:number,qty:number,previousQty:number,actor:string}
type Day = {day:string,count:number,units:number}
type Low = {productId:number,locationId:number,qty:number,minQty:number}
type Panel = {daily:Day[],topRoutes:Group[],lowStock:Low[],totals:{count:number,units:number}}
const titles:Record<string,string>={dashboard:'Движение запасов',operations:'Журнал операций',report:'Отчёт по перемещениям'}
const kinds:Record<string,string>={transfer:'Перемещение',opening:'Ввод',correction:'Исправление'}
const day=(d:Date)=>d.toISOString().slice(0,10)
const month=new Intl.DateTimeFormat('sv-SE',{timeZone:'Europe/Minsk'}).format(new Date()).slice(0,7)
const last=day(new Date(Date.UTC(Number(month.slice(0,4)),Number(month.slice(5)),0)))
const initial={from:month+'-01',to:last,productId:'',locationId:''}
const stamp=new Intl.DateTimeFormat('ru-RU',{dateStyle:'short',timeStyle:'short',timeZone:'Europe/Minsk'})

export function Analytics({api,page,demo}:{demo:boolean,api:(path:string)=>Promise<any>,page:string}) {
  const [products,setProducts]=useState<Item[]>([])
  const [places,setPlaces]=useState<Item[]>([])
  const [filter,setFilter]=useState(demo?{...initial,from:'2026-01-01',to:'2026-01-12'}:initial)
  const [kind,setKind]=useState('transfer')
  const [group,setGroup]=useState('product')
  const [index,setIndex]=useState(0)
  const [error,setError]=useState('')
  const [response,setResponse]=useState<{query:string,value:any}>()
  const query=JSON.stringify([page,filter,index,kind,group])
  const data=response?.query===query ? response.value : null
  const log=page==='operations', report=page==='report'
  useEffect(()=>{
    Promise.all([api('products'),api('locations')]).then(([p,l])=>{
      setProducts(p||[]); setPlaces(l||[])
    }).catch(()=>setError('Не удалось загрузить справочники'))
  },[])
  useEffect(()=>{
    let active=true
    setError('')
    const q=new URLSearchParams()
    Object.entries(filter).forEach(([key,value])=>{if(value) q.set(key,value)})
    if(filter.to) q.set('to',day(new Date(Date.parse(filter.to)+86400000)))
    if(log){q.set('kind',kind);q.set('page',String(index));q.set('size','10')}
    if(report) q.set('groupBy',group)
    api(page+'?'+q).then(r=>{if(active)setResponse({query,value:r})})
      .catch(e=>{if(active)setError(e instanceof TypeError?'Сервер недоступен':e.message)})
    return ()=>{active=false}
  },[page,filter,index,kind,group])
  function name(items:Item[],id:number) {
    const entry=items.find(e=>e.id===id)
    return entry ? (entry.sku ? entry.sku+' · ' : '')+entry.name : '№ '+id
  }
  function route(key:Group['key']) {
    return Array.isArray(key)?key.map(id=>name(places,id)).join(' → '):name(products,key)
  }
  function select(field:'productId'|'locationId',title:string,items:Item[]) {
    return <label>{title}<select value={filter[field]} onChange={e=>update(field,e.target.value)}>
      <option value="">Все</option>{items.map(i=><option key={i.id} value={i.id}>{name(items,i.id)}{i.code?' · '+i.code:''}</option>)}
    </select></label>
  }
  function update(key:string,value:string){setIndex(0);setFilter({...filter,[key]:value})}
  const panel:Panel=data
  const empty=<div className="empty">За выбранный период перемещений нет</div>
  const peak=Math.max(1,...(panel?.daily||[]).map(d=>d.count))
  return <section className="analytics">
    <div className="heading"><h1>{titles[page]}</h1>
      {products.some(p=>p.sku?.startsWith('DEMO-'))&&<b>Демо · синтетические данные</b>}</div>
    {demo&&<small>Учебный период 1–12 января 2026 года. Для новых операций выберите текущие даты.</small>}
    <div className="filters">
      <label>С<input type="date" value={filter.from} onChange={e=>update('from',e.target.value)}/></label>
      <label>По включительно<input type="date" value={filter.to} onChange={e=>update('to',e.target.value)}/></label>
      {select('productId','Товар',products)}{select('locationId','Место хранения',places)}
      {log&&<label>Операция<select value={kind} onChange={e=>{setIndex(0);setKind(e.target.value)}}>
        <option value="all">Все</option>{Object.entries(kinds).map(([k,v])=><option key={k} value={k}>{v}</option>)}</select></label>}
      {report&&<label>Группировать<select value={group} onChange={e=>setGroup(e.target.value)}>
        <option value="product">По товарам</option><option value="route">По маршрутам</option></select></label>}
    </div>
    <small>Время Минска · Место учитывается при отправке и получении</small>
    {error ? <p role="alert">{error}</p> : !data ? <div className="empty">Загрузка…</div> :
    log ? <>
      <h2>Всего операций · {data.total}</h2>
      {!data.total ? <div className="empty">Нет операций по выбранным условиям</div> :
      <div className="scroll"><table><thead><tr>{['Дата и время','Операция','Товар','Откуда','Куда','Шт.','Автор'].map(h=><th key={h}>{h}</th>)}</tr></thead>
      <tbody>{data.items.map((r:Row)=><tr key={r.id}><td>{stamp.format(new Date(r.createdAt))}</td>
        <td>{kinds[r.kind]}</td><td>{name(products,r.productId)}</td><td>{r.fromId?name(places,r.fromId):'—'}</td>
        <td>{name(places,r.toId)}</td><td>{r.previousQty? r.previousQty+' → ':''}{r.qty}</td><td>{r.actor}</td></tr>)}</tbody></table></div>}
      {data.total>10&&<footer><button disabled={!index} onClick={()=>setIndex(index-1)}>Назад</button>
        Страница {index+1} из {Math.ceil(data.total/10)}
        <button disabled={(index+1)*10>=data.total} onClick={()=>setIndex(index+1)}>Далее</button></footer>}
    </> : report ? !data.length ? empty :
    <div className="scroll"><table><thead><tr><th>{group==='product'?'Товар':'Маршрут'}</th><th>Перемещений</th><th>Количество, шт.</th></tr></thead>
      <tbody>{data.map((r:Group)=><tr key={String(r.key)}><td>{route(r.key)}</td><td>{r.count}</td><td>{r.units}</td></tr>)}</tbody></table></div> :
    <>
      <div className="metrics">{[['Перемещений',panel.totals.count],['Перемещено, шт.',panel.totals.units],['Ниже минимума сейчас',panel.lowStock.length]].map(([k,v])=><div key={k}>{k}<strong>{v}</strong></div>)}</div>
      <div className="plots">
        <div><h2>Перемещения по дням</h2>
          {!panel.totals.count ? empty : <div className="plot">{panel.daily.map((d,i)=>
            <div key={d.day} title={d.day+' · '+d.count+' операций · '+d.units+' шт.'}>
              <i style={{height:(100*d.count/peak)+'%'}}>{panel.daily.length<=31&&d.count>0?<b>{d.count}</b>:null}</i>
              <small>{i%Math.ceil(panel.daily.length/8)===0?d.day.slice(5).split('-').reverse().join('.'):''}</small>
            </div>)}</div>}</div>
        <div><h2>Маршруты по числу операций</h2>
          {panel.topRoutes.length===0 ? empty : panel.topRoutes.map(r=><div className="route" key={String(r.key)}>
            {route(r.key)}<strong>{r.count}</strong><i style={{width:100*r.count/panel.topRoutes[0].count+'%'}}/></div>)}</div>
      </div>
      <h2>Остатки ниже минимума</h2><small>На текущий момент, независимо от периода</small>
      {!panel.lowStock.length ? <div className="empty">Нет остатков ниже минимума</div> :
      <div className="scroll"><table><thead><tr><th>Товар</th><th>Место</th><th>Остаток, шт.</th><th>Минимум, шт.</th></tr></thead>
        <tbody>{panel.lowStock.map(r=><tr key={r.productId+'-'+r.locationId}><td>{name(products,r.productId)}</td>
          <td>{name(places,r.locationId)}</td><td className="low">{r.qty}</td><td>{r.minQty}</td></tr>)}</tbody></table></div>}
    </>}
  </section>
}
