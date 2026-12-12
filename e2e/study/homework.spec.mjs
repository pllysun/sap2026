import { expect } from '@playwright/test'
import { readResult, test } from './fixtures.mjs'
import { studentUrl } from '../playwright.config.mjs'

const activity = '浏览器回归学习活动'
const setId = '501'
const setName = '回归入门 · 公开练习'
const legacyHomework = { week: 1, title: '历史附件作业', file: 'legacy.md', body: '历史附件内容' }
const attachmentHomework = { week: 2, title: '新讲义作业', file: 'week2.md', body: '新附件内容' }
const practiceHomework = { week: 3, title: '题单作业', set: setName }
const mixedHomework = { week: 4, title: '混合作业', set: setName, file: 'week4.md', body: '混合作业附件内容' }

async function selectPractice(page, dialog) {
  await dialog.getByText('搜索公开练习题单', { exact: true }).click()
  const search = dialog.getByRole('combobox', { name: /OJ 题单/ })
  const options = page.getByRole('option')
  await expect.poll(async () => (await options.allTextContents()).map(text => text.trim()).sort()).toEqual([
    '其它公开练习 · 1 题',
    `${setName} · 2 题`,
  ])
  const [result] = await Promise.all([
    page.waitForResponse((response) => {
      const url = new URL(response.url())
      return url.pathname === '/api/study/homework/oj-sets' && url.searchParams.get('keyword') === '回归入门'
    }),
    search.fill('回归入门'),
  ])
  const candidates = await readResult(result)
  expect(candidates.map(({ id, name, total }) => ({ id: String(id), name, total }))).toEqual([
    { id: setId, name: setName, total: 2 },
  ])
  await expect(options).toHaveText([`${setName} · 2 题`])
  await page.getByRole('option', { name: `${setName} · 2 题`, exact: true }).click()
}

async function saveHomework(admin, dialog, task) {
  await dialog.getByRole('spinbutton').fill(String(task.week))
  await dialog.getByPlaceholder('选填', { exact: true }).fill(task.title)
  if (task.set) await selectPractice(admin, dialog)
  if (task.file) {
    await dialog.locator('input[type=file]').setInputFiles({
      name: task.file,
      mimeType: 'text/markdown',
      buffer: Buffer.from(`# ${task.body}\n`),
    })
    await expect(dialog.getByText(`📄 ${task.file}`, { exact: true })).toBeVisible()
  }
  const [saved] = await Promise.all([
    admin.waitForResponse((response) =>
      new URL(response.url()).pathname === '/api/study/homework/upload' && response.request().method() === 'POST'),
    dialog.getByRole('button', { name: '提交排期' }).click(),
  ])
  await readResult(saved)
  await expect(dialog.getByRole('row').filter({ hasText: task.title })).toBeVisible()
}

async function openWeek(admin, student, week) {
  await admin.locator('.active-week-trigger').click()
  await admin.getByRole('menuitem', { name: `周期 ${week}`, exact: true }).click()
  await expect(admin.locator('.active-week-trigger')).toHaveText(String(week))
  await student.goto(`${studentUrl}/study`)
  await expect(student.getByText(`第${week}周匹配周期`, { exact: false })).toBeVisible()
}

async function expectPractice(student) {
  const practice = student.getByRole('region', { name: 'OJ 练习题单' })
  await expect(practice.getByRole('heading', { name: setName })).toBeVisible()
  await expect(practice.getByText('已通过 0 / 2 题')).toBeVisible()
  await expect(practice.getByText('正式提交 0 次')).toBeVisible()
  return practice
}

async function previewAttachment(student, body) {
  await student.getByRole('link', { name: '在线预览' }).click()
  await expect(student.getByRole('heading', { name: body })).toBeVisible()
  await student.getByRole('button', { name: '返回学习小组' }).click()
}

async function submitReport(student, filename) {
  await student.getByLabel('点击选择', { exact: true }).setInputFiles({
    name: filename,
    mimeType: 'text/markdown',
    buffer: Buffer.from('# 本地测试报告\n'),
  })
  await student.getByRole('button', { name: '提交作业', exact: true }).click()
  await expect(student.getByText(filename, { exact: true })).toBeVisible()
  await expect(student.getByText('已提交', { exact: true })).toBeVisible()
}

test('管理员保存三种周作业，学生预览附件并从学习小组进入题单', async ({ admin, student }) => {
  await expect(admin.getByRole('heading', { name: activity })).toBeVisible()

  await test.step('管理员布置纯附件、纯题单及混合作业，重新打开排期确认持久化', async () => {
    const openSchedule = admin.getByRole('button', { name: '作业排期' })
    const dialog = admin.getByRole('dialog', { name: '作业排期' })
    await openSchedule.click()
    const newHomework = [attachmentHomework, practiceHomework, mixedHomework]
    for (const task of newHomework) await saveHomework(admin, dialog, task)

    await admin.reload()
    const [schedule] = await Promise.all([
      admin.waitForResponse((response) => new URL(response.url()).pathname === '/api/study/homework/schedule'),
      openSchedule.click(),
    ])
    const tasks = [legacyHomework, ...newHomework]
    const rows = await readResult(schedule)
    expect(rows.map((row) => ({
      week: row.week,
      title: row.title,
      fileName: row.fileName,
      setId: String(row.ojSetId ?? ''),
      setName: row.ojSetName ?? '',
    }))).toEqual(tasks.map((task) => ({
      week: task.week,
      title: task.title,
      fileName: task.file || '',
      setId: task.set ? setId : '',
      setName: task.set || '',
    })))
    for (const task of tasks) {
      const row = dialog.getByRole('row').filter({ hasText: task.title })
      await expect(row.getByRole('cell', { name: task.file || '-', exact: true })).toBeVisible()
      await expect(row.getByRole('cell', { name: task.set || '—', exact: true })).toBeVisible()
    }
    await admin.keyboard.press('Escape')
    await expect(dialog).not.toBeVisible()
  })

  await test.step('学生可预览新旧纯附件作业，并提交历史作业报告', async () => {
    await student.goto(`${studentUrl}/study`)
    await expect(student.getByText(activity)).toBeVisible()
    await expect(student.getByRole('link', { name: '在线预览' })).toBeVisible()
    await expect(student.getByRole('region', { name: 'OJ 练习题单' })).toHaveCount(0)
    await previewAttachment(student, legacyHomework.body)
    await submitReport(student, 'legacy-report.md')

    await openWeek(admin, student, attachmentHomework.week)
    await previewAttachment(student, attachmentHomework.body)
  })

  await test.step('纯题单作业无需上传附件，显示零进度并打开正确题单', async () => {
    await openWeek(admin, student, practiceHomework.week)
    const practice = await expectPractice(student)
    await expect(student.getByText('本周无需上传附件', { exact: false })).toBeVisible()
    await expect(student.getByRole('button', { name: '提交作业', exact: true })).toHaveCount(0)
    await practice.getByRole('link', { name: '进入题单' }).click()
    await expect(student).toHaveURL(`${studentUrl}/oj/sets/${setId}`)
    await expect(student.getByRole('heading', { name: setName })).toBeVisible()
    await expect(student.getByRole('heading', { name: '回归题一' })).toBeVisible()
    await expect(student.getByRole('heading', { name: '回归题二' })).toBeVisible()
  })

  await test.step('混合作业上传报告后，附件状态更新且题单进度仍为零', async () => {
    await openWeek(admin, student, mixedHomework.week)
    await expectPractice(student)
    await expect(student.getByText('请另行提交作业附件，题单进度单独统计。', { exact: false })).toBeVisible()
    await expect(student.getByRole('button', { name: '提交作业', exact: true })).toBeDisabled()
    await expect(student.getByText('已提交', { exact: true })).toHaveCount(0)
    await previewAttachment(student, mixedHomework.body)
    await submitReport(student, 'mixed-report.md')
    await expectPractice(student)
  })
})
