import {test,expect} from '@playwright/test'
if(process.env.MALL_BROWSER_CHANNEL)test.use({channel:process.env.MALL_BROWSER_CHANNEL})
const base=process.env.MALL_UI||'http://127.0.0.1:8086'
test('四端同一笔配送订单',async({browser})=>{
  test.skip(process.env.MALL_WRITE_TESTS!=='1','需要隔离验收库')
  test.setTimeout(70000)
  expect(base).toMatch(/^http:\/\/(localhost|127\.0\.0\.1):\d+$/)
  const contexts=[]
  async function login(role,home){
    const ctx=await browser.newContext()
    contexts.push(ctx)
    const p=await ctx.newPage()
    await p.goto(base+'/#/portal')
    await p.getByPlaceholder('请输入用户名',{exact:true}).fill(process.env['MALL_TEST_'+role+'_USER'])
    await p.getByPlaceholder('请输入密码',{exact:true}).fill(process.env['MALL_TEST_'+role+'_PASS'])
    await p.locator('button.login-btn').click()
    await expect(p).toHaveURL(new RegExp('#'+home))
    return p
  }
  async function call(p,path,method='GET',body){
    const result=await p.evaluate(async({path,method,body})=>{
      const r=await fetch('/api/'+path,{method,headers:{Authorization:'Bearer '+localStorage.getItem('token'),'Content-Type':'application/json'},body:JSON.stringify(body)})
      return r.json()
    },{path,method,body})
    expect(result.code,path+' '+result.msg).toBe(200)
    return result.data
  }
  try{
    const user=await login('USER','/user/home')
    const shop=await login('SHOP','/shop/home')
    const rider=await login('RIDER','/rider/tasks')
    const admin=await login('ADMIN','/admin')
    const [addr]=await call(user,'user/address')
    const [dish]=await call(user,'shop/1/dishes')
    const {orderNo:no}=await call(user,'order','POST',{shopId:1,addressId:addr.id,items:[{dishId:dish.id,num:1}],idempotentKey:'e2e_'+Date.now()})
    await user.goto(base+'/#/user/order/'+no)
    await user.getByText('去支付',{exact:true}).first().click()
    await expect.poll(async()=>Number((await call(user,'order/'+no)).order.status)).toBe(2)
    await shop.goto(base+'/#/shop/orders')
    await shop.locator('.order-card').filter({hasText:no}).getByText('接单',{exact:true}).click()
    await expect.poll(async()=>Number((await call(user,'order/'+no)).order.status)).toBe(3)
    await call(rider,'dispatch/rider/online','PUT')
    await call(rider,'dispatch/rider/pool/'+no+'/grab','POST')
    await call(shop,'shop/order/'+no+'/finish-cooking','PUT')
    await rider.reload()
    await expect(rider.getByText('订单 '+no,{exact:true}).first()).toBeVisible({timeout:12000})
    await call(rider,'dispatch/rider/order/'+no+'/picked','PUT')
    await call(rider,'dispatch/rider/order/'+no+'/delivered','PUT')
    await user.reload()
    await user.getByText('确认收货',{exact:true}).first().click()
    await user.locator('.van-dialog__confirm').click()
    await expect.poll(async()=>Number((await call(user,'order/'+no)).order.status)).toBe(6)
    await admin.goto(base+'/#/admin/orders')
    await expect(admin.getByText(no,{exact:true}).first()).toBeVisible()
    const trace=await call(admin,'order/ops/trace?orderNo='+no)
    expect(Number(trace.history.at(-1).to)).toBe(6)
  }finally{for(const c of contexts)await c.close()}
})
