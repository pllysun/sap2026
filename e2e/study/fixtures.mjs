import { expect, test as base } from '@playwright/test'
import { adminUrl, studentUrl } from '../playwright.config.mjs'

const password = 'study-browser-only'

async function allowLocalTraffic(context) {
  await context.route('**/*', (route) => {
    const { origin } = new URL(route.request().url())
    return [adminUrl, studentUrl].includes(origin) ? route.continue() : route.abort()
  })
}

export async function readResult(response) {
  expect(response.ok(), `${response.status()} ${response.url()}`).toBe(true)
  const result = await response.json()
  expect(result.code, `${response.url()} · ${result.message ?? ''}`).toBe(200)
  return result.data
}

export const test = base.extend({
  admin: async ({ page }, use) => {
    await allowLocalTraffic(page.context())
    await page.goto(`${adminUrl}/study`)
    await page.getByPlaceholder('学号', { exact: true }).fill('study-e2e-admin')
    await page.getByPlaceholder('密码', { exact: true }).fill(password)
    const loggedIn = page.waitForResponse((response) => new URL(response.url()).pathname === '/api/auth/admin/login')
    await page.getByRole('button', { name: /登\s*录/ }).click()
    await readResult(await loggedIn)
    await expect(page).toHaveURL(`${adminUrl}/study`)
    await use(page)
  },

  openStudent: async ({ browser }, use) => {
    const contexts = []
    try {
      await use(async (account) => {
        const context = await browser.newContext()
        contexts.push(context)
        await allowLocalTraffic(context)
        const page = await context.newPage()
        await page.goto(`${studentUrl}/login`)
        await page.getByLabel('学号', { exact: true }).fill(account)
        await page.getByLabel('密码', { exact: true }).fill(password)
        const loggedIn = page.waitForResponse((response) => new URL(response.url()).pathname === '/api/auth/login')
        await page.getByRole('button', { name: '立即登录' }).click()
        await readResult(await loggedIn)
        await expect(page).not.toHaveURL(/\/login/)
        return page
      })
    } finally {
      await Promise.all(contexts.map(context => context.close()))
    }
  },

  student: async ({ openStudent }, use) => {
    await use(await openStudent('study-e2e-student'))
  },
})

export async function previewAttachment(student, body) {
  await student.getByRole('link', { name: '在线预览' }).click()
  await expect(student.getByRole('heading', { name: body })).toBeVisible()
  await student.getByRole('button', { name: '返回学习小组' }).click()
}

export async function submitReport(student, filename) {
  await student.getByLabel('点击选择', { exact: true }).setInputFiles({
    name: filename,
    mimeType: 'text/markdown',
    buffer: Buffer.from('# 本地测试报告\n'),
  })
  await student.getByRole('button', { name: '提交作业', exact: true }).click()
  await expect(student.getByText(filename, { exact: true })).toBeVisible()
  await expect(student.getByText('已提交', { exact: true })).toBeVisible()
}

export function studyApi(page, path, options = {}) {
  return api(page, '/study' + path, options)
}

export async function api(page, path, options = {}) {
  const origin = new URL(page.url()).origin
  const token = await page.evaluate(key => localStorage.getItem(key), origin === adminUrl ? 'sap-token' : 'sap_token')
  expect(token).toBeTruthy()
  return page.request.fetch(origin + '/api' + path, { ...options, headers: { 'sap-token': token } })
}
