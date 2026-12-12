import { expect } from '@playwright/test'
import { test, api, readResult, studyApi, previewAttachment, submitReport } from './fixtures.mjs'
import { studentUrl, backendUrl } from '../playwright.config.mjs'

const activityId = 501
const week = 6
const title = '换绑回归作业'
const first = { id: 501, name: '回归入门 · 公开练习', count: '1 / 2', attempts: 1 }
const second = { id: 506, name: '其它公开练习', count: '0 / 1', attempts: 0 }

async function activate(admin, week) {
  await readResult(await studyApi(admin, '/activity/' + activityId + '/active-week', { method: 'PUT', data: { week } }))
}

async function changeSet(request, state) {
  const response = await request.post(backendUrl + '/__study-e2e/second-set/' + state)
  expect(response.status()).toBe(204)
}

async function history(request) {
  const result = await request.get(backendUrl + '/__study-e2e/submission-digests')
  expect(result.ok()).toBe(true)
  return result.json()
}

test.afterEach(async ({ admin, request }) => {
  await changeSet(request, 'PUBLIC')
  await readResult(await studyApi(admin, '/homework', { method: 'DELETE', params: { activityId, week } }))
  await activate(admin, 1)
})

test('混合作业换绑、解绑、题单失效和删除均保留历史提交', async ({ admin, openStudent, request }) => {
  const original = await history(request)
  expect(original).toHaveLength(12)
  const unchanged = async () => expect(await history(request)).toEqual(original)
  const student = await openStudent('study-e2e-peer')
  const leader = await openStudent('study-e2e-leader-a')
  const dialog = admin.getByRole('dialog', { name: '作业排期' })
  const row = dialog.getByRole('row').filter({ hasText: title })
  const practice = student.getByRole('region', { name: 'OJ 练习题单' })
  const group = leader.getByRole('region', { name: '成员 OJ 练习进度' })
  const openSchedule = () => admin.getByRole('button', { name: '作业排期' }).click()
  const edit = () => row.getByRole('button', { name: '编辑' }).click()

  async function reopen() {
    await Promise.all([student, leader].map(page => page.goto(studentUrl + '/study')))
    await expect(student.getByText('第6周匹配周期', { exact: false })).toBeVisible()
    await expect(group.getByLabel('查看周期')).toHaveValue(String(week))
  }

  async function checkProgress(set) {
    await reopen()
    await expect(practice.getByRole('heading', { name: set.name })).toBeVisible()
    await expect(practice.getByText('已通过 ' + set.count + ' 题')).toBeVisible()
    await expect(practice.getByText('正式提交 ' + set.attempts + ' 次')).toBeVisible()
    await expect(practice.getByRole('link', { name: '进入题单' })).toHaveAttribute('href', '/oj/sets/' + set.id)
    await expect(group.getByRole('heading', { name: set.name })).toBeVisible()
    await expect(group.getByRole('cell')).toHaveText(['回归同组成员', set.count, String(set.attempts), '—'])
  }

  async function save(set, creating = false) {
    if (set) {
      await dialog.getByRole('combobox', { name: /OJ 题单/ }).fill(set.name)
      await admin.getByRole('option').filter({ hasText: set.name }).click()
    }
    const saved = admin.waitForResponse('**/api/study/homework/upload')
    await dialog.getByRole('button', { name: creating ? '提交排期' : '保存覆盖' }).click()
    await readResult(await saved)
    await unchanged()
    await expect(row.getByRole('cell', { name: 'notes.md' })).toBeVisible()
  }

  await test.step('发布混合作业，重复保存后换绑并重新打开', async () => {
    await activate(admin, week)
    await openSchedule()
    await dialog.getByRole('spinbutton').fill(String(week))
    await dialog.getByPlaceholder('选填', { exact: true }).fill(title)
    await dialog.locator('input[type=file]').setInputFiles({
      name: 'notes.md', mimeType: 'text/markdown', buffer: Buffer.from('# 换绑讲义\n'),
    })
    await expect(dialog.getByText('📄 notes.md')).toBeVisible()
    await save(first, true)
    await checkProgress(first)
    await edit()
    await save()
    await edit()
    await save(second)
    await checkProgress(second)
    await practice.getByRole('link', { name: '进入题单' }).click()
    await expect(student).toHaveURL(studentUrl + '/oj/sets/' + second.id)
    await expect(student.getByRole('heading', { name: second.name })).toBeVisible()
    await checkProgress(second)
  })

  await test.step('解绑保留附件，拒绝清空唯一内容，刷新后仍能预览并提交', async () => {
    await edit()
    await dialog.getByRole('button', { name: '解绑题单' }).click()
    await save()
    await expect(row.getByRole('cell', { name: '—', exact: true })).toBeVisible()
    await edit()
    await dialog.locator('.el-tag').filter({ hasText: 'notes.md' }).locator('.el-tag__close').click()
    await dialog.getByRole('button', { name: '保存覆盖' }).click()
    await expect(admin.getByText('请上传附件或选择 OJ 题单')).toBeVisible()
    const rejected = await studyApi(admin, '/homework/upload', {
      method: 'POST', data: { activityId, week, ojSetId: null, fileUrl: '' },
    })
    const rejection = await rejected.json()
    expect(rejection.code).not.toBe(200)
    expect(rejection).toMatchObject({ message: '请上传附件或选择练习题单', data: null })
    await admin.reload()
    await openSchedule()
    await expect(row.getByRole('cell', { name: 'notes.md' })).toBeVisible()
    await reopen()
    await expect(group.getByText('本周暂无已发布的练习题单')).toBeVisible()
    await expect(practice).toHaveCount(0)
    await previewAttachment(student, '换绑讲义')
    await submitReport(student, 'peer-report.md')
  })

  await test.step('重新关联后归档或改为白名单，保留附件操作并隐藏练习详情', async () => {
    await edit()
    await save(second)
    await checkProgress(second)
    for (const state of ['ARCHIVED', 'WHITELIST']) {
      await changeSet(request, state)
      await reopen()
      await expect(practice.getByRole('status')).toHaveText('题单暂不可用，请联系负责人。')
      await expect(practice.getByRole('link')).toHaveCount(0)
      await expect(group.getByRole('status')).toHaveText('题单暂不可用，请联系管理员。')
      const mine = await readResult(await studyApi(student, '/my-status'))
      expect(mine.ojProgress).toEqual({ available: false })
      expect(mine.homework).not.toHaveProperty('ojSetId')
      expect(await readResult(await studyApi(leader, '/homework/oj-progress', {
        params: { activityId, week },
      }))).toEqual({ available: false })
      if (state === 'WHITELIST') {
        const denied = await api(student, '/oj/sets/' + second.id)
        expect(await denied.json()).toMatchObject({ code: 404, data: null })
      }
      await previewAttachment(student, '换绑讲义')
      const name = state + '.md'
      await student.getByLabel('替换').setInputFiles({
        name, mimeType: 'text/markdown', buffer: Buffer.from('# 替换报告'),
      })
      await expect(student.getByText(name, { exact: true })).toBeVisible()
    }
  })

  await test.step('换回可用题单恢复进度，删除后双方不再看到关联', async () => {
    await admin.reload()
    await openSchedule()
    await edit()
    await expect(dialog.getByText('原题单暂不可用，请更换或解绑。')).toBeVisible()
    await save(first)
    await checkProgress(first)
    await readResult(await studyApi(student, '/homework/my', { method: 'DELETE', params: { activityId, week } }))
    await row.getByRole('button', { name: '删除' }).click()
    await admin.getByRole('button', { name: '确定', exact: true }).click()
    await expect(admin.getByText('已删除', { exact: true })).toBeVisible()
    await expect(row).toHaveCount(0)
    await reopen()
    await expect(student.getByText('本周暂无学习任务')).toBeVisible()
    await expect(practice).toHaveCount(0)
    await expect(group.getByText('本周暂无已发布的练习题单')).toBeVisible()
    await unchanged()
  })
})
