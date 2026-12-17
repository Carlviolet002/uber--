import assert from 'node:assert/strict'
import {setTimeout as wait} from 'node:timers/promises'
const base = process.env.SMOKE_BASE || 'http://127.0.0.1:8080'
if(!process.argv.includes('--approved-test-environment') || !/^http:\/\/(localhost|127\.0\.0\.1):\d+$/.test(base)) throw Error('需要指定本机验收环境')
async function call(token,path,body,method=body?'POST':'GET'){
  const r=await fetch(base+'/api/'+path,{method,headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{})},body:JSON.stringify(body),signal:AbortSignal.timeout(12000)})
  const j=await r.json()
  if(!r.ok || ![0,200].includes(j.code)) throw Error(path+' '+r.status+' '+j.msg)
  return j.data
}
const login=async(username,password)=>(await call(null,'user/login',{username,password})).token
const admin=await login('admin',process.env.MALL_TEST_ADMIN_PASS||'admin123')
const shop=await login('shop1',process.env.MALL_TEST_SHOP_PASS||'shop123')
const local=offset=>new Date(Date.now()+offset-new Date().getTimezoneOffset()*60000).toISOString().slice(0,19)
const activity=await call(admin,'flash/admin/activity',{title:'功能复验 '+Date.now(),startTime:local(-60000),endTime:local(3600000)})
await call(admin,'flash/admin/activity/'+activity+'/publish',{})
const item=await call(shop,'flash/merchant/item',{shopId:1,activityId:activity,dishId:1,flashPrice:5,total:8,perLimit:1})
await call(admin,'flash/admin/item/'+item+'/audit?pass=true',{})
await call(admin,'flash/admin/activity/'+activity+'/open',{})
console.log({activity,item})
for(let slot=0;slot<4;slot++){
  const t=await login('review_'+(90000+slot),process.env.MALL_TEST_USER_PASS||'user123')
  const key='verify_'+activity+'_'+slot
  const grab={activityItemId:item,num:1,idempotentKey:key}
  assert.ok((await call(t,'flash/grab',grab)).accepted)
  let d
  for(let n=0;n<24;n++){
    await wait(500)
    d=await call(t,'flash/grab/result?idempotentKey='+key)
    if(d?.status==='success')break
  }
  assert.equal(d?.status,'success',JSON.stringify(d))
  assert.equal(d.orderNo.at(-1),String(slot))
  assert.ok((await call(t,'flash/grab',grab)).accepted)
  await assert.rejects(call(t,'flash/grab',{...grab,idempotentKey:key+'_2'}),/限购/)
  if(slot<2) await call(t,'order/'+d.orderNo+'/'+(slot?'cancel':'pay'),{},'PUT')
  if(slot===0 && process.argv.includes('--refund-before-accept')){
    await call(t,'order/'+d.orderNo+'/cancel',{},'PUT')
    await assert.rejects(call(t,'order/'+d.orderNo+'/cancel',{},'PUT'),/不可取消/)
  }
  const trace=await call(admin,'order/ops/trace?orderNo='+d.orderNo)
  assert.equal(trace.slot,slot)
  assert.ok(trace.history.length)
  if(slot===0 && process.argv.includes('--refund-before-accept')) assert.equal(Number(trace.history.at(-1).to),8)
  console.log(slot,d.orderNo,trace.history.at(-1).to)
}
await call(admin,'flash/admin/reconcile',{})
