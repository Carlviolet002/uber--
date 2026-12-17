import assert from 'node:assert/strict'
import {setTimeout as wait} from 'node:timers/promises'
const base=process.env.SMOKE_BASE || 'http://127.0.0.1:8080'
if(!process.argv.includes('--approved-test-environment')||!/^http:\/\/(localhost|127\.0\.0\.1):\d+$/.test(base))throw Error('仅限本机已批准验收环境')
async function api(path,token,body){
  const r=await fetch(base+'/api/'+path,{method:body?'POST':'GET',headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{})},body:JSON.stringify(body)})
  const j=await r.json()
  assert.equal(j.code,200,j.msg)
  return j.data
}
const {token}=await api('user/login',null,{username:'user1',password:process.env.MALL_TEST_USER_PASS||'user123'})
const [session]=await api('chat/sessions?role=USER',token)
assert.ok(session?.sessionId,'先跑普通订单及派单用例')
const sessionId=session.sessionId, content='review-'+Date.now()
const ws=new WebSocket(base.replace(/^http/,'ws')+'/ws/chat?role=USER&token='+encodeURIComponent(token),['v12.stomp'])
try{
  await new Promise((resolve,reject)=>{
    const timer=setTimeout(()=>reject(Error('STOMP receive timeout')),10000)
    ws.onerror=()=>reject(Error('WebSocket connection failed'))
    ws.onopen=()=>ws.send('CONNECT\naccept-version:1.2\nhost:localhost\nheart-beat:0,0\n\n\0')
    ws.onmessage=async({data})=>{
      if(typeof data!=='string')data=await data.text()
      if(data.startsWith('CONNECTED')){
        ws.send('SUBSCRIBE\nid:review\ndestination:/topic/session/'+sessionId+'\n\n\0')
        await wait(300)
        ws.send('SEND\ndestination:/app/chat/send\ncontent-type:application/json\n\n'+JSON.stringify({sessionId,content,msgType:'TEXT'})+'\0')
      }else if(data.startsWith('MESSAGE')&&data.includes(content)){clearTimeout(timer);resolve()}
      else if(data.startsWith('ERROR'))reject(Error('STOMP error'))
    }
  })
}finally{ws.close()}
const messages=await api('chat/session/'+sessionId+'/messages?role=USER',token)
assert.ok(JSON.stringify(messages).includes(content),'聊天历史未查到刚发送的消息')
console.log('PASS STOMP send / receive / history')
