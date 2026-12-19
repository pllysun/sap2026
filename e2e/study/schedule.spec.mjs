import { expect } from '@playwright/test'
import { readResult, studyApi, test } from './fixtures.mjs'
import { backendUrl, studentUrl } from '../playwright.config.mjs'

const activityId = 530
const attachment = { fileName: 'legacy.md', fileUrl: 'https://study-fixtures.invalid/uploads/legacy.md' }
const due = '2035-01-01T09:00:00'
const practice = { ojSetId: 501, title: '定时练习' }
const weekPath = `/activity/${activityId}/active-week`
const comment = '报告分析完整，边界处理正确。'

async function tick(request, advanced, reachDeadline = false) {
  const response = await request.post(backendUrl + '/__study-e2e/tick', { params: { due: reachDeadline } })
  expect(await response.json()).toBe(advanced)
}

async function status(page) {
  const loaded = page.waitForResponse(r => new URL(r.url()).pathname === '/api/study/my-status')
  await page.goto(studentUrl + '/study')
  const data = await readResult(await loaded)
  await expect(page.getByText('跨周回归活动')).toBeVisible()
  return data
}

async function reject(response, code, message = expect.any(String)) {
  expect(await response.json()).toMatchObject({ code, data: null, message })
}

test('定时发布、跨周保留名单、历史补交和负责人核对评分', async ({ admin, student, openStudent, request }) => {
  const start = await request.post(backendUrl + '/__study-e2e/start-schedule')
  expect(start.ok()).toBeTruthy()
  const past = await openStudent('study-e2e-unassigned')
  const peer = await openStudent('study-e2e-peer')
  const save = async (week, task) => readResult(await studyApi(admin, '/homework/upload', {
    method: 'POST', data: { activityId, week, ...task },
  }))
  const members = async week => readResult(await studyApi(admin, '/cycle/detail', { params: { activityId, week } }))
  const preview = (page, week) => studyApi(page, '/homework/preview', { params: { activityId, week } })
  const late = (page, week) => studyApi(page, '/homework/latesubmit', {
    method: 'POST', data: { activityId, week, ...attachment },
  })
  const region = student.getByRole('region', { name: 'OJ 练习题单' })

  await test.step('差一秒时当前周和未来周均不可见', async () => {
    await save(1, { ...attachment, publishTime: '2035-02-01T09:00:00' })
    await save(2, { ...practice, publishTime: due })
    await save(3, { ...practice, ...attachment, publishTime: due })
    await tick(request, 0)
    expect(await status(student)).toMatchObject({
      activity: { currentWeek: 2, activeWeek: 2 }, homework: null, ojProgress: null, lateSubmissionWeeks: [],
    })
    await expect(region).toHaveCount(0)
    await expect(student.getByText(practice.title)).toHaveCount(0)
    for (const week of [2, 3]) await reject(await preview(student, week), 403)
  })

  await test.step('到点自动推进，无负责人仍保留两人，曾参组但未参加本周的学生无法读取', async () => {
    await tick(request, 1, true)
    const roster = await members(3)
    expect(roster.map(m => m.userId).sort()).toEqual(['502', '503'])
    expect(roster.map(m => m.leaderId)).toEqual([null, null])
    expect(await status(student)).toMatchObject({
      activity: { currentWeek: 3, activeWeek: 3 }, homework: { title: practice.title }, ojProgress: { setId: '501' },
    })
    expect(await readResult(await preview(student, 3))).toMatchObject({ title: practice.title })
    await region.getByRole('link', { name: '进入题单' }).click()
    await expect(student).toHaveURL(studentUrl + '/oj/sets/501')
    await expect(student.getByRole('heading', { name: '回归题一' })).toBeVisible()
    expect(await status(peer)).toMatchObject({ ojProgress: { setId: '501' } })
    expect(await status(past)).toMatchObject({ joined: true, homework: null, ojProgress: null })
    await expect(past.getByRole('region', { name: 'OJ 练习题单' })).toHaveCount(0)
    await reject(await preview(past, 3), 403)
  })

  await test.step('空发布时间连续推进，缺第六周时停下', async () => {
    await readResult(await studyApi(admin, '/leader', {
      method: 'POST', data: { activityId, studentId: 'study-e2e-admin' },
    }))
    await save(4, { ...practice, publishTime: '' })
    await save(5, { ...attachment, publishTime: null })
    await save(8, practice)
    await tick(request, 2)
    await tick(request, 0)
    for (const week of [4, 5]) expect((await members(week)).map(m => m.userId).sort()).toEqual(['502', '503'])
    for (const week of [6, 7, 8]) expect(await members(week)).toEqual([])
  })

  await test.step('只可补交已发布且参与的附件周，提交后立即消失并拒绝重复请求', async () => {
    expect(await status(student)).toMatchObject({ activity: { currentWeek: 5 }, lateSubmissionWeeks: [3] })
    await reject(await late(student, 1), 500, '该周期尚未发布作业')
    for (const week of [2, 4]) await reject(await late(student, week), 500, '该周期请在 OJ 题单中作答')
    for (const week of [5, 8]) await reject(await late(student, week), 500, expect.stringContaining('只能补交历史周期'))
    await reject(await late(past, 3), 500, '该周期你尚未加入学习小组')
    const select = student.getByLabel('补交周期')
    await select.selectOption('3')
    await student.locator('.late-file-picker input').setInputFiles({
      name: 'late.md', mimeType: 'text/markdown', buffer: Buffer.from('# report'),
    })
    await student.getByRole('button', { name: '确认补交' }).click()
    await expect(student.getByText('第 3 周作业补交成功')).toBeVisible()
    await expect(select).toHaveCount(0)
    expect((await status(student)).lateSubmissionWeeks).toEqual([])
    await expect(select).toHaveCount(0)
    await reject(await late(student, 3), 500, expect.stringContaining('不能重复补交'))
  })

  await test.step('拒绝补交前的评分，负责人重新查看文件后打分，刷新学生页核对文件和评分', async () => {
    const data = { activityId, week: 3, memberUserId: 502, score: 8, comment, expectedSubmissionId: null }
    await reject(await studyApi(admin, '/score', { method: 'POST', data }), 409)
    await readResult(await studyApi(admin, weekPath, { method: 'PUT', data: { week: 3 } }))
    expect((await status(student)).weekScore).toBeFalsy()
    await expect(student.getByRole('button', { name: '删除' })).toBeVisible()
    await admin.reload()
    await admin.locator('.cycle-tabs-left').getByRole('button').filter({
      has: admin.locator('.cycle-num').filter({ hasText: /^3$/ }),
    }).click()
    const row = admin.locator('.members-left').getByRole('row').filter({ hasText: 'late.md' })
    await row.getByPlaceholder('1-10').fill('8')
    await row.getByPlaceholder('不少于10个字').fill(comment)
    const scored = admin.waitForResponse(r => new URL(r.url()).pathname === '/api/study/score')
    await row.getByRole('button', { name: '打分' }).click()
    await readResult(await scored)
    await expect(row.getByText('8分')).toBeVisible()
    await reject(await studyApi(student, '/homework/my', { method: 'DELETE', params: { activityId, week: 3 } }), 500, expect.stringContaining('已评分'))
    expect(await status(student)).toMatchObject({ submissions: [{ fileName: 'late.md' }], weekScore: { score: 8, comment } })
    await expect(student.getByText('late.md')).toBeVisible()
    await expect(student.getByText(comment)).toBeVisible()
    await expect(student.getByRole('button', { name: '删除' })).toHaveCount(0)
    await expect(student.getByText('替换', { exact: true })).toHaveCount(0)
  })

  await test.step('替换和删除后拒绝旧评分，评分后无法补交', async () => {
    const scorePeer = expectedSubmissionId => studyApi(admin, '/score', {
      method: 'POST', data: { activityId, week: 3, memberUserId: 503, score: 7, comment, expectedSubmissionId },
    })
    const submit = async fileName => readResult(await studyApi(peer, '/homework/submit', {
      method: 'POST', data: { activityId, week: 3, ...attachment, fileName },
    }))
    const reviewedId = async () => (await members(3)).find(m => m.userId === '503').materials[0].id
    await submit('first.md')
    const firstId = await reviewedId()
    await submit('second.md')
    await reject(await scorePeer(firstId), 409)
    expect((await status(peer)).weekScore).toBeFalsy()
    await expect(peer.getByText('second.md')).toBeVisible()
    await expect(peer.getByText('first.md')).toHaveCount(0)
    const secondId = await reviewedId()
    await readResult(await studyApi(peer, '/homework/my', { method: 'DELETE', params: { activityId, week: 3 } }))
    await reject(await scorePeer(secondId), 409)
    expect(await status(peer)).toMatchObject({ submissions: [], lateSubmissionWeeks: [3] })
    await expect(peer.getByText('second.md')).toHaveCount(0)
    await readResult(await scorePeer(null))
    await reject(await late(peer, 3), 500, expect.stringContaining('已评分'))
    expect(await status(peer)).toMatchObject({ submissions: [], weekScore: { score: 7 }, lateSubmissionWeeks: [] })
    await expect(peer.getByText('7 分', { exact: true })).toBeVisible()
    await expect(peer.getByLabel('补交周期')).toHaveCount(0)
  })

  await test.step('旧空时间排期不自动推进，重新保存后与下一周连续发布', async () => {
    await save(6, practice)
    await tick(request, 1)
    expect(await members(7)).toEqual([])
    await save(7, { ...attachment, title: '旧排期' })
    await tick(request, 2)
    expect((await status(student)).activity).toMatchObject({ currentWeek: 8, activeWeek: 8 })
    expect(await readResult(await preview(student, 7))).toMatchObject({ title: '旧排期' })
  })
})

test.afterEach(async ({ admin }) => {
  await readResult(await studyApi(admin, `/activity/${activityId}/close`, { method: 'PUT' }))
})
