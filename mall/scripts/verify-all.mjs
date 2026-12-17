// Explicitly opt in: smoke tests create orders. No deployment or database migrations.
import { spawnSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'
const cwd = fileURLToPath(new URL('.', import.meta.url))
if (process.argv.includes('--single')) process.env.SPRING_DATA_REDIS_DATABASE ??= '14'
if (!process.argv.includes('--approved-test-environment')) {
  throw Error('仅在已确认的测试环境运行，先设置 dispatch.mode=manual')
}
const run = (exe, args) => {
  const result = spawnSync(exe, args, { cwd, stdio: 'inherit', shell: false })
  if (result.error) throw result.error
  if (result.status !== 0) throw Error(args[0] + ' failed')
}
for (const file of ['smoke-real.mjs','verify-3roles.mjs','verify-idempotency.mjs']) {
  run(process.execPath,[file])
}
run(process.env.MALL_PYTHON || 'python',['trade_migration.py','--verify',...(process.argv.includes('--single') ? ['--single'] : [])])
console.log('基础回归及物理分布检查结束；性能、故障恢复和 UI 测试另行验收。')
