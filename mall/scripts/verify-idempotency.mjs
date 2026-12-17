/**
 * verify-idempotency.mjs —— 验证 OP-8 幂等双层防护（Redis + DB 唯一约束兜底）
 *
 * 用同一用户及请求键重试，先确认 Redis 确实删除了一条缓存。
 * 设置 SPRING_DATA_REDIS_DATABASE 与目标服务一致。
 */
import { createHash } from 'node:crypto';
import net from 'net';

const BASE = process.env.SMOKE_BASE || 'http://localhost:8080';
const KEY = 'verify_dup_' + Date.now();
function cacheKey(userId) {
  if (!/^\d+$/.test(userId)) throw Error('登录结果缺少用户 ID');
  const bytes = createHash('md5').update(userId + ':n:' + KEY).digest();
  bytes[6] = (bytes[6] & 15) | 48;
  bytes[8] = (bytes[8] & 63) | 128;
  return 'idempotent:' + bytes.toString('hex').replace(/(.{8})(.{4})(.{4})(.{4})(.{12})/, '$1-$2-$3-$4-$5');
}

let pass = 0, fail = 0;
const fails = [];
function ok(cond, label) {
  if (cond) { pass++; console.log('  [PASS] ' + label); }
  else { fail++; fails.push(label); console.log('  [FAIL] ' + label); }
}

async function req(method, path, { token, body, expectOk = true } = {}) {
  const headers = { 'Content-Type': 'application/json' };
  if (token) headers['Authorization'] = `Bearer ${token}`;
  const res = await fetch(BASE + path, { method, headers, body: body ? JSON.stringify(body) : undefined });
  let json = null;
  try { json = JSON.parse((await res.text()).replace(/("userId"\s*:\s*)(\d+)/g, '$1"$2"')); } catch {}
  const good = res.ok && (json == null || json.code === undefined || json.code === 0 || json.code === 200);
  if (expectOk && !good) console.log(`    ! ${method} ${path} -> ${res.status} ${json ? JSON.stringify(json).slice(0,160) : ''}`);
  return { status: res.status, json, ok: good };
}

async function login(role) {
  const ACC = { user: { username: 'user1', password: 'user123' } };
  const { json } = await req('POST', '/api/user/login', { body: ACC[role], expectOk: true });
  return json?.data || {};
}

async function clearRedisIdempotent(key) {
  const db = process.env.SPRING_DATA_REDIS_DATABASE || '0';
  if (!/^\d+$/.test(db)) throw Error('Redis DB 无效');
  const password = process.env.MALL_REDIS_PASS ?? 'redispass';
  const commands = [...(password ? [['AUTH', password]] : []), ['SELECT', db], ['DEL', key]];
  const sock = net.connect(Number(process.env.MALL_REDIS_PORT || 6379), process.env.MALL_REDIS_HOST || '127.0.0.1');
  sock.setTimeout(3000, () => sock.destroy(Error('Redis timeout')));
  sock.setEncoding('utf8');
  try {
    let buf = '';
    for (const args of commands) {
      sock.write('*' + args.length + '\r\n' + args.map(v => '$' + Buffer.byteLength(v) + '\r\n' + v + '\r\n').join(''));
      const reply = await new Promise((resolve, reject) => {
        function read(chunk) {
          buf += chunk;
          if (!buf.includes('\r\n')) return;
          cleanup();
          resolve(buf.trim());
          buf = '';
        }
        function closed() { cleanup(); reject(Error('Redis connection closed')); }
        function cleanup() { sock.off('data', read).off('error', closed).off('close', closed); }
        sock.on('data', read).once('error', closed).once('close', closed);
      });
      if (reply !== (args[0] === 'DEL' ? ':1' : '+OK')) throw Error('Redis ' + args[0] + ' 未成功，请检查 DB 与缓存键');
    }
  } finally { sock.destroy(); }
}

async function main() {
  console.log('=== OP-8 幂等兜底验证 (idempotentKey=' + KEY + ') ===');

  const { token, userId } = await login('user');
  const IDEM = cacheKey(userId);
  ok(!!token, 'user1 登录获取 token');

  const shops = (await req('GET', '/api/shop/list', { token })).json?.data || [];
  const shopId = shops[0]?.id;
  const dishes = (await req('GET', `/api/shop/${shopId}/dishes`, { token })).json?.data || [];
  const dishId = dishes[0]?.id;
  const addrList = (await req('GET', '/api/user/address', { token })).json?.data || [];
  const addrId = (addrList.find(a => a.isDefault) || addrList[0])?.id;
  ok(shopId && dishId && addrId, `取得 shopId=${shopId} dishId=${dishId} addrId=${addrId}`);

  const body = { shopId, addressId: addrId, items: [{ dishId, num: 1 }], idempotentKey: KEY };

  // 第 1 次创建
  const r1 = await req('POST', '/api/order', { token, body });
  const orderNoA = r1.json?.data?.orderNo;
  ok(!!orderNoA, `第1次创建订单成功 orderNo=${orderNoA}`);

  // 模拟 Redis 过期：删除幂等 key
  await clearRedisIdempotent(IDEM);

  // 第 2 次用【同一 key】重试
  const r2 = await req('POST', '/api/order', { token, body });
  const orderNoB = r2.json?.data?.orderNo;
  ok(!!orderNoB, `第2次同key重试返回 orderNo=${orderNoB}`);
  ok(orderNoB === orderNoA, `同key重试返回【同一订单】(A=${orderNoA} B=${orderNoB})`);

  console.log(`[KEY] ${IDEM}`);
  console.log(`[ORDER] ${orderNoA}`);

  console.log(`\n结果：PASS=${pass} FAIL=${fail}`);
  if (fails.length) { console.log('失败项：\n - ' + fails.join('\n - ')); process.exit(1); }
}

main().catch(e => { console.error('脚本异常:', e); process.exit(2); });
