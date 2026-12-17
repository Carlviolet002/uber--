import { test, expect } from 'vitest'
import { decision } from '../mall-h5/src/views/admin/decision.mjs'
test('候选骑手 ID 保留 19 位精度', () => {
  const result=decision({candidateDetails:'{"candidates":[{"riderId":1234567890123456789}]}'})
  expect(result.candidates[0].riderId).toBe('1234567890123456789')
})
test('兼容历史记录缺失或损坏',()=>{
  expect(decision({candidateDetails:'broken'})).toEqual({})
  expect(decision({})).toEqual({})
})
