const {chromium}=require('playwright-core')
const assert=require('node:assert/strict')
;(async()=>{
  const browser=await chromium.launch({executablePath:process.argv[2]})
  try {
    for(const role of ['user','admin']){
      const page=await browser.newPage({viewport:{width:1440,height:1040},deviceScaleFactor:2})
      page.setDefaultTimeout(9000)
      await page.goto('http://127.0.0.1:18085/')
      await page.getByLabel('Логин').fill(role+'@example.com')
      await page.getByLabel('Пароль').fill('12345678')
      await page.getByRole('button',{name:'Войти'}).click()
      await page.getByText('19',{exact:true}).waitFor()
      assert.deepEqual(await page.locator('.metrics strong').allTextContents(),['19','88','2'])
      assert.equal(await page.getByRole('link',{name:'Пользователи'}).count(),role==='admin'?1:0)
      assert.equal(await page.evaluate(async()=> (await fetch('/api/v1/users')).status),role==='admin'?200:403)
      if(role==='user' && process.argv[3]){
        await page.screenshot({path:process.argv[3]+'/dashboard.png',fullPage:true})
        await page.getByRole('link',{name:'Журнал'}).click()
        await page.getByText('Всего операций · 19').waitFor()
        await page.screenshot({path:process.argv[3]+'/journal.png',fullPage:true})
        await page.getByRole('link',{name:'Отчёт'}).click()
        await page.getByLabel('Группировать').selectOption('route')
        await page.getByText('Маршрут',{exact:true}).waitFor()
        await page.screenshot({path:process.argv[3]+'/report.png',fullPage:true})
      }
      await page.getByRole('button',{name:'Выйти'}).click()
      await page.getByText('Вход в систему').waitFor()
      await page.close()
      console.log(role,'OK, 19 transfers / 88 units / 2 low balances')
    }
  }finally{await browser.close()}
})().catch(e=>{console.error(e.message);process.exitCode=1})
