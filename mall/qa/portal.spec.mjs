import {test,expect} from '@playwright/test'
if(process.env.MALL_BROWSER_CHANNEL) test.use({channel:process.env.MALL_BROWSER_CHANNEL})
const base=process.env.MALL_UI || 'http://localhost:8086'
for (const [role, home] of Object.entries({ USER:'/user/home',SHOP:'/shop/home',RIDER:'/rider/tasks',ADMIN:'/admin' })) {
  test(role+' 从门户进入工作台',async({page})=>{
    const user=process.env['MALL_TEST_'+role+'_USER']
    const password=process.env['MALL_TEST_'+role+'_PASS']
    expect(user && password, '需要该角色的单角色测试账号').toBeTruthy()
    await page.goto(base+'/#/portal')
    await page.getByPlaceholder('请输入用户名',{exact:true}).fill(user)
    await page.getByPlaceholder('请输入密码',{exact:true}).fill(password)
    await page.locator('button.login-btn').click()
    await expect(page).toHaveURL(new RegExp('#'+home))
    if(role==='ADMIN'){
      await page.getByText('交易运行监控',{exact:true}).first().click()
      await expect(page.getByText('秒杀槽 3',{exact:true})).toBeVisible()
    }
  })
}
