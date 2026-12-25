const {chromium} = require('playwright-core')
const tag = require('crypto').randomBytes(4).toString('hex')
;(async()=>{
  const browser = await chromium.launch({executablePath:process.argv[2]})
  try {
    const p=await browser.newPage()
    p.setDefaultTimeout(7000)
    const click=name=>p.getByRole('button',{name,exact:true}).click()
    const fill=(name,text)=>p.getByLabel(name).fill(text)
    const select=async(field,prefix)=>{
      const s=p.locator('select[name='+field+']')
      const option=s.locator('option').filter({hasText:prefix+tag})
      await s.selectOption(await option.getAttribute('value'))
    }
    await p.goto('http://127.0.0.1:18081/')
    await fill('Логин','admin')
    await fill('Пароль',process.env.SEED_PASSWORD)
    await click('Войти')
    await p.getByText('Склад',{exact:true}).click()
    await click('Товары')
    await fill('Артикул','UI'+tag)
    await fill('Название','Бумага')
    await click('Добавить')
    await p.getByText('UI'+tag,{exact:true}).waitFor()
    await click('Места хранения')
    for(const t of ['A','B']){
      await fill('Код',t+tag)
      await fill('Название','Склад '+t)
      await click('Добавить')
      await p.getByText(t+tag,{exact:true}).waitFor()
    }
    await click('Остатки')
    await select('productId','UI')
    await select('locationId','A')
    await fill('Количество','10')
    await click('Ввести остаток')
    await p.getByText('Остаток сохранён').waitFor()
    await click('Перемещение')
    for(const qty of ['4','9']){
      await select('productId','UI')
      await select('fromId','A')
      await select('toId','B')
      await fill('Количество',qty)
      await click('Переместить')
      await p.getByText(qty==='4'?'Перемещение выполнено':'Недостаточно товара. Доступно 6 шт.').waitFor()
      for(const [place,n] of [['A','6'],['B','4']]){
        await p.locator('tr').filter({hasText:'UI'+tag}).filter({hasText:place+tag}).getByText(n,{exact:true}).waitFor()
      }
    }
    console.log('Chromium OK',tag,'10 -> 6+4, refused 9')
    await click('Выйти')
  } finally { await browser.close() }
})().catch(e=>{console.error(e.message);process.exitCode=1})
