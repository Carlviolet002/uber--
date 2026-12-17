import { readFileSync } from 'node:fs'
import assert from 'node:assert/strict'
const csv = readFileSync(process.argv[2] || 'sim-output/sim-runs.csv','utf8').trim().split(/\r?\n/)
const keys = csv.shift().split(',')
assert.equal(csv.length,1080)
const scenarios = new Map()
for (const line of csv) {
  const values=line.split(',')
  assert.equal(values.length,keys.length)
  const row=Object.fromEntries(keys.map((k,i)=>[k,i ? Number(values[i]):values[i]]))
  assert.ok(Object.values(row).slice(1).every(Number.isFinite))
  assert.ok(['A','B','C'].includes(row.strategy))
  assert.ok([5,10,20].includes(row.riderCount) && [2,4,6,8].includes(row.lambda))
  assert.ok(Number.isInteger(row.seed) && row.seed>=42 && row.seed<72)
  assert.equal(row.completed+row.dropCount+row.remaining,row.orderCount)
  assert.ok(row.timeoutRate>=0 && row.timeoutRate<=1 && row.completedAt120<=row.completed)
  const key=[row.riderCount,row.lambda,row.seed].join('/')
  const seen=scenarios.get(key) || new Map()
  assert.ok(!seen.has(row.strategy))
  seen.set(row.strategy,row.orderCount)
  scenarios.set(key,seen)
}
assert.equal(scenarios.size,360)
for (const values of scenarios.values()) {
  assert.equal(values.size,3)
  assert.equal(new Set(values.values()).size,1)
}
console.log('360 组配对输入与订单数量核对通过')
