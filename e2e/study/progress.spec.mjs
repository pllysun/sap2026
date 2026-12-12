import { expect } from '@playwright/test'
import { readResult, test } from './fixtures.mjs'
import { adminUrl, backendUrl, studentUrl } from '../playwright.config.mjs'

const activityId = 501
const week = 5
const nextWeek = 6
const activeWeekPath = '/activity/' + activityId + '/active-week'
const studentId = 506
const studentName = '回归进度学生'
const peerName = '回归同组成员'
const unassignedName = '回归未分配学生'
const setName = '回归入门 · 公开练习'
const comment = '解题思路清晰，请继续补充边界情况的分析。'
const failures = { CE: '1', WA: '1' }

async function studyApi(page, path, options = {}) {
  const origin = new URL(page.url()).origin
  const token = await page.evaluate(key => localStorage.getItem(key), origin === adminUrl ? 'sap-token' : 'sap_token')
  expect(token).toBeTruthy()
  return page.request.fetch(origin + '/api/study' + path, { ...options, headers: { 'sap-token': token } })
}

async function groupRequest(page, selectedWeek = week, extra = {}) {
  return studyApi(page, '/homework/oj-progress', { params: { activityId, week: selectedWeek, ...extra } })
}

function summary(solved, submissions, errors = {}) {
  return { solved, submissions: String(submissions), errors }
}

function setProgress(setId, setName, total) {
  return { available: true, setId: String(setId), setName, total }
}

function member(userId, userName, progress) {
  return { userId: String(userId), userName, ...progress }
}

function leaderProgress(page) {
  return page.getByRole('region', { name: '成员 OJ 练习进度' })
}

async function expectMember(region, name, { solved, total, submissions, errorText = '—' }) {
  const row = region.getByRole('row').filter({ hasText: name })
  await expect(row.getByRole('cell')).toHaveText([name, solved + ' / ' + total, String(submissions), errorText])
}

async function selectAdminWeek(admin, targetWeek) {
  await admin.locator('.cycle-tabs-left').getByRole('button').filter({
    has: admin.locator('.cycle-num').filter({ hasText: new RegExp('^' + targetWeek + '$') }),
  }).click()
}

test.afterEach(async ({ admin }) => {
  for (const targetWeek of [week, nextWeek]) {
    await readResult(await studyApi(admin, '/homework', {
      method: 'DELETE',
      params: { activityId, week: targetWeek },
    }))
  }
  // Restore the seed week required by the attachment regression.
  await readResult(await studyApi(admin, activeWeekPath, { method: 'PUT', data: { week: 1 } }))
})

test('三种身份读取同一题单的有效进度，重判后保留人工评分', async ({ admin, openStudent, request }) => {
  const [student, leader, otherLeader, unassigned] = await Promise.all([
    openStudent('study-e2e-progress'),
    openStudent('study-e2e-leader-a'),
    openStudent('study-e2e-leader-b'),
    openStudent('study-e2e-unassigned'),
  ])
  const primarySet = setProgress(501, setName, 2)
  const nextSet = setProgress(506, '其它公开练习', 1)
  const currentSummary = summary(1, 4, failures)

  await test.step('管理员把两份公开题单布置到不同周期，负责人录入人工评分', async () => {
    for (const [targetWeek, ojSetId] of [[week, 501], [nextWeek, 506]]) {
      await readResult(await studyApi(admin, '/homework/upload', {
        method: 'POST',
        data: { activityId, week: targetWeek, ojSetId, title: '练习进度回归作业' },
      }))
    }
    await readResult(await studyApi(admin, activeWeekPath, { method: 'PUT', data: { week } }))
    await readResult(await studyApi(leader, '/score', {
      method: 'POST',
      data: { activityId, week, memberUserId: studentId, score: 8, comment },
    }))
  })

  await test.step('校验公开 API 的完整汇总字段、成员归属和越权拒绝', async () => {
    expect(await readResult(await groupRequest(leader))).toEqual({
      ...primarySet, members: [member(studentId, studentName, currentSummary)],
    })
    expect(await readResult(await groupRequest(otherLeader))).toEqual({
      ...primarySet, members: [member(503, peerName, summary(1, 1))],
    })
    expect(await readResult(await groupRequest(admin))).toEqual({
      ...primarySet,
      members: [
        member(503, peerName, summary(1, 1)),
        member(studentId, studentName, currentSummary),
        member(507, unassignedName, summary(0, 0)),
      ],
    })
    expect(await readResult(await groupRequest(leader, nextWeek))).toEqual({
      ...nextSet, members: [member(503, peerName, summary(0, 0))],
    })
    expect(await readResult(await groupRequest(admin, nextWeek))).toEqual({
      ...nextSet,
      members: [member(503, peerName, summary(0, 0)), member(studentId, studentName, summary(1, 1))],
    })
    const forbidden = await groupRequest(student, week, { userId: 503 })
    expect(await forbidden.json()).toMatchObject({ code: 403, data: null })
    const mine = await readResult(await studyApi(student, '/my-status?userId=503'))
    expect(mine.ojProgress).toEqual({ ...primarySet, ...currentSummary })
    const zero = await readResult(await studyApi(unassigned, '/my-status'))
    expect(zero.ojProgress).toEqual({ ...primarySet, ...summary(0, 0) })
  })

  const practice = student.getByRole('region', { name: 'OJ 练习题单' })
  const errorText = '编译错误 CE × 1、答案错误 WA × 1'
  const initialStudentRow = { solved: 1, total: 2, submissions: 4, errorText }
  await test.step('三种身份从页面核对进度，负责人和管理员切周后只看到该周结果', async () => {
    await Promise.all([student.goto(studentUrl + '/study'), leader.goto(studentUrl + '/study'), admin.reload()])
    await expect(leaderProgress(student)).toHaveCount(0)
    await expect(practice.getByText('已通过 1 / 2 题')).toBeVisible()
    await expect(practice.getByText('正式提交 4 次')).toBeVisible()
    await expect(practice.getByText(errorText)).toBeVisible()
    await expect(student.getByText('8 分', { exact: true })).toBeVisible()
    await expect(student.getByText(comment, { exact: true })).toBeVisible()

    const leaderRegion = leaderProgress(leader)
    await expectMember(leaderRegion, studentName, initialStudentRow)
    await expect(leaderRegion.getByText(peerName, { exact: true })).toHaveCount(0)
    await expect(leaderRegion.getByText(unassignedName, { exact: true })).toHaveCount(0)
    const selector = leaderRegion.getByLabel('查看周期')
    await selector.selectOption(String(nextWeek))
    await expect(leaderRegion.getByRole('heading', { name: nextSet.setName })).toBeVisible()
    await expectMember(leaderRegion, peerName, { solved: 0, total: 1, submissions: 0 })
    await expect(leaderRegion.getByText(studentName, { exact: true })).toHaveCount(0)
    await selector.selectOption(String(week))
    await expectMember(leaderRegion, studentName, initialStudentRow)
    await expect(leaderRegion.getByText(peerName, { exact: true })).toHaveCount(0)

    await selectAdminWeek(admin, week)
    const adminRegion = admin.locator('.oj-progress')
    await expect(adminRegion.getByRole('heading', { name: 'OJ 练习进度 · 第 5 周' })).toBeVisible()
    await expectMember(adminRegion, studentName, initialStudentRow)
    await expectMember(adminRegion, peerName, { solved: 1, total: 2, submissions: 1 })
    await expectMember(adminRegion, unassignedName, { solved: 0, total: 2, submissions: 0 })

    await selectAdminWeek(admin, nextWeek)
    await expect(adminRegion.getByRole('heading', { name: 'OJ 练习进度 · 第 6 周' })).toBeVisible()
    await expectMember(adminRegion, peerName, { solved: 0, total: 1, submissions: 0 })
    await expectMember(adminRegion, studentName, { solved: 1, total: 1, submissions: 1 })
    await expect(adminRegion.getByText(unassignedName, { exact: true })).toHaveCount(0)
    await selectAdminWeek(admin, week)
    await expectMember(adminRegion, studentName, initialStudentRow)

    await unassigned.goto(studentUrl + '/study')
    const zeroPractice = unassigned.getByRole('region', { name: 'OJ 练习题单' })
    await expect(zeroPractice.getByText('已通过 0 / 2 题')).toBeVisible()
    await expect(zeroPractice.getByText('正式提交 0 次')).toBeVisible()
  })

  await test.step('回放已完成的重判结果，并核对更新后的进度及原人工评分', async () => {
    const original = (await readResult(await studyApi(student, '/my-status'))).weekScore
    expect(original).toMatchObject({ score: 8, comment, leaderName: '回归负责人甲' })
    const replay = await request.post(backendUrl + '/__study-e2e/replay-rejudge')
    expect(replay.status()).toBe(204)

    await practice.getByRole('button', { name: '刷新进度' }).click()
    await expect(practice.getByText('已通过 2 / 2 题')).toBeVisible()
    await expect(practice.getByText('正式提交 4 次')).toBeVisible()
    await expect(practice.getByText('编译错误 CE × 1')).toBeVisible()
    await expect(practice.getByText(/WA ×/)).toHaveCount(0)
    await expect(student.getByText('8 分', { exact: true })).toBeVisible()
    await expect(student.getByText(comment, { exact: true })).toBeVisible()

    const updatedStudentRow = { solved: 2, total: 2, submissions: 4, errorText: '编译错误 CE × 1' }
    const leaderRegion = leaderProgress(leader)
    await leaderRegion.getByRole('button', { name: '刷新进度' }).click()
    await expectMember(leaderRegion, studentName, updatedStudentRow)
    const adminRegion = admin.locator('.oj-progress')
    await adminRegion.getByRole('button', { name: '刷新进度' }).click()
    await expectMember(adminRegion, studentName, updatedStudentRow)

    const after = await readResult(await studyApi(student, '/my-status'))
    expect(after.ojProgress).toEqual({ ...primarySet, ...summary(2, 4, { CE: '1' }) })
    expect(after.weekScore).toEqual(original)
  })
})
