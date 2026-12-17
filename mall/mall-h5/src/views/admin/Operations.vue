<template>
  <section v-loading="busy">
    <el-card>
      <template #header><strong>交易运行监控</strong>　<el-button @click="refresh">刷新</el-button></template>
      <el-space wrap>
        <el-tag v-for="(state,name) in data.services" :key="name" :type="state==='UP'?'success':'warning'">{{name}} · {{state}}</el-tag>
      </el-space>
      <p>采样时间 {{ data.time }}　 Redis {{ data.redis }}　 秒杀队列待消费 {{ data.queue }}</p>
      <p>订单服务堆内存 {{data.heapMiB}} MiB　线程 {{data.threads}}</p>
      <el-table :data="Object.entries(data.runtime||{}).map(([name,stats])=>({name,...stats}))" size="small">
        <el-table-column prop="name" label="服务"/>
        <el-table-column prop="heapMiB" label="堆 MiB"/>
        <el-table-column prop="threads" label="线程"/>
        <el-table-column prop="gcCount" label="累计 GC"/>
        <el-table-column prop="connections" label="活跃数据库连接"/>
      </el-table>
      <el-row :gutter="18">
        <el-col v-for="(pool,key) in data.pools" :key="key" :span="8">
          <strong>{{key}}</strong>　活跃 {{pool.active}} / {{pool.max}}　等待 {{pool.waiting}}
          <el-progress :percentage="Math.round(pool.active * 100 / pool.max)" />
        </el-col>
      </el-row>
      <el-alert v-if="alerts.length" type="warning" :closable="false" :title="alerts.join(' · ')" />
      <el-table :data="data.rows" stripe>
        <el-table-column prop="source" label="数据源"/>
        <el-table-column label="业务"><template #default="{row}">{{ row.slot===4?'普通订单':'秒杀槽 '+row.slot }}</template></el-table-column>
        <el-table-column prop="orders" label="订单数"/>
        <el-table-column prop="pending" label="待确认事件"/>
        <el-table-column label="死信"><template #default="{row}">
          <el-button v-if="row.dead>0" link type="danger" @click="showDead(row.slot)">{{row.dead}} 条</el-button>
          <span v-else>{{row.dead??'—'}}</span>
        </template></el-table-column>
        <el-table-column prop="elapsed" label="采样耗时(ms)"/>
        <el-table-column prop="state" label="状态"/>
      </el-table>
    </el-card>
    <el-card style="margin-top:20px">
      <template #header>本次会话采样记录（最近 30 次，每 30 秒刷新）</template>
      <el-table :data="samples" max-height="210">
        <el-table-column prop="time" label="采样时间" min-width="175"/>
        <el-table-column prop="pending" label="待确认"/>
        <el-table-column prop="dead" label="死信"/>
        <el-table-column prop="queue" label="秒杀队列"/>
        <el-table-column prop="heapMiB" label="订单堆 MiB"/>
      </el-table>
    </el-card>
    <el-card style="margin-top:20px">
      <template #header>订单状态与消息追踪</template>
      <el-input v-model.trim="no" placeholder="输入完整订单号" @keyup.enter="lookup">
        <template #append><el-button @click="lookup">查询</el-button></template>
      </el-input>
      <template v-if="trace">
        <h4>交易槽 {{ trace.slot }} · 状态记录</h4>
        <el-table :data="trace.history">
          <el-table-column prop="time" label="发生时间"/><el-table-column prop="operator" label="操作方"/>
          <el-table-column prop="from" label="原状态"/><el-table-column prop="to" label="新状态"/>
        </el-table>
        <h4>最近 100 条事件</h4>
        <el-table :data="trace.events">
          <el-table-column prop="traceId" label="请求追踪 ID" min-width="230"/>
          <el-table-column prop="eventType" label="事件"/><el-table-column prop="createTime" label="登记时间"/>
          <el-table-column prop="sentTime" label="投递时间"/><el-table-column prop="retryCount" label="重试"/>
          <el-table-column label="状态"><template #default="{row}">{{ ['待发','已确认','死信','发送中','等待重试'][row.status] }}</template></el-table-column>
        </el-table>
      </template>
    </el-card>
    <el-dialog v-model="visible" title="投递失败事件（最近 100 条）" width="80%">
      <el-table :data="dead">
        <el-table-column prop="id" label="事件 ID" min-width="190"/>
        <el-table-column prop="eventType" label="事件类型" min-width="160"/>
        <el-table-column prop="retryCount" label="重试次数"/>
        <el-table-column label="处理"><template #default="{row}">
          <el-button v-if="['stock.refund','flash.grab.success'].includes(row.eventType)" :disabled="retrying" @click="retry(row)">重新投递</el-button>
          <span v-else>需人工核对</span>
        </template></el-table-column>
      </el-table>
    </el-dialog>
    <el-alert v-if="error" type="error" :title="error"/>
  </section>
</template>
<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import request from '../../api/request'
import { ElMessageBox, ElMessage } from 'element-plus'
const dead=ref([]), visible=ref(false), selectedSlot=ref(null), retrying=ref(false)
async function showDead(slot){
  if(busy.value) return
  selectedSlot.value=slot
  dead.value=[]
  await load(dead,'dead',{slot})
  visible.value=!error.value
}
async function retry(row){
  if(retrying.value) return
  const slot=selectedSlot.value
  retrying.value=true
  try {
    await ElMessageBox.confirm('请先核对订单和库存流水。确认重新投递事件 '+row.id+'？','重新投递')
    await request.post('/api/order/ops/dead/'+slot+'/'+row.id+'/retry')
    ElMessage.success('事件已重新排队')
    visible.value=false
    await refresh()
  } catch(e) {
    if(e instanceof Error) error.value=e.message
  } finally {retrying.value=false}
}
const data=ref({rows:[]}), no=ref(''), trace=ref(null), busy=ref(false), error=ref('')
async function load(target,path,params){
  if(busy.value) return
  busy.value=true
  error.value=''
  try { target.value=await request.get('/api/order/ops/'+path,{params}) }
  catch(e){ error.value=e.message }
  finally { busy.value=false }
}
const samples=ref([])
const alerts=computed(()=>{
  const d=data.value
  const issues=Object.entries(d.services||{}).filter(([,v])=>!['UP','MOCK'].includes(v)).map(([k,v])=>k+' '+v)
  for(const row of d.rows){
    if(row.dead>0 || row.state!=='正常') issues.push('槽 '+row.slot+' '+row.state+'，死信 '+(row.dead??'未知'))
  }
  if(d.redis==='不可用'||d.queue==='不可用') issues.push('中间件采样异常')
  return issues
})
async function refresh(){
  if(document.hidden||busy.value) return
  await load(data,'summary')
  const d=data.value
  if(error.value||!d.time||samples.value[0]?.time===d.time) return
  const sum=k=>d.rows.every(r=>Number.isFinite(r[k]))?d.rows.reduce((a,r)=>a+r[k],0):'不完整'
  samples.value=[{time:d.time,pending:sum('pending'),dead:sum('dead'),queue:d.queue,heapMiB:d.heapMiB},...samples.value.slice(0,29)]
}
function lookup(){
  if(!no.value || busy.value) return
  trace.value=null
  return load(trace,'trace',{orderNo:no.value})
}
let timer
onMounted(()=>{refresh(); timer=setInterval(refresh,30000)})
onUnmounted(()=>clearInterval(timer))
</script>
