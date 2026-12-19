import { test } from 'node:test'
import assert from 'node:assert/strict'
import { createStudyProgressLoader, formatOjFailures } from './studyOj.mjs'

test('负责人切换周次后，前一周延迟返回的成员进度不再显示', async () => {
  const pending = []
  const request = { get: (url, { params }) => {
    assert.equal(url, '/api/study/homework/oj-progress')
    assert.equal(params.activityId, 8)
    return new Promise(resolve => { pending[params.week] = resolve })
  } }
  let state
  const load = createStudyProgressLoader(request, value => { state = value })
  const first = load(8, 1)
  const second = load(8, 2)
  pending[2]({ data: { setName: '数组', members: [{ userId: 9, solved: 0 }] } })
  await second
  pending[1]({ data: { setName: '循环', members: [{ userId: 2, solved: 3 }] } })
  await first
  assert.equal(state.data.setName, '数组')
  assert.deepEqual(state.data.members, [{ userId: 9, solved: 0 }])
})

test('未发布、题单失效和查询失败显示不同状态，刷新时不保留旧成员', async () => {
  const responses = [{ data: { members: [{ userId: 8 }] } }, { data: null }, { data: { available: false } }]
  let state
  const load = createStudyProgressLoader({ get() {
    if (!responses.length) throw new Error('offline')
    return responses.shift()
  } }, value => { state = value })
  await load(8, 1)
  const refresh = load(8, 2)
  assert.deepEqual(state, { loading: true })
  await refresh
  assert.deepEqual(state, { data: null })
  await load(8, 3)
  assert.deepEqual(state, { data: { available: false } })
  await load(8, 4)
  assert.deepEqual(state, { error: true })
})

test('常见未通过类型按频次降序显示，零错误不生成误导性统计', () => {
  assert.equal(formatOjFailures({ WA: 2, CE: 3, TLE: 0 }), '编译错误 CE × 3、答案错误 WA × 2')
  assert.equal(formatOjFailures({}), '—')
})
