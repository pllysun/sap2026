const assert = require('node:assert/strict')
const { chromium } = require('playwright-core')

const address = process.argv[2]
assert.match(address, /^127\.0\.0\.1:\d+$/)
const origin = 'http://' + address
const errors = []
const assets = new Set()

async function session(browser) {
  const page = await browser.newPage({ baseURL: origin, serviceWorkers: 'block' })
  page.setDefaultTimeout(15000)
  await page.route('**/*', route => {
    const url = new URL(route.request().url())
    if (url.origin === origin) return route.continue()
    console.log('已阻止站外请求', url.hostname)
    return route.abort()
  })
  page.on('pageerror', error => errors.push(error.message))
  page.on('requestfailed', req => {
    const url = new URL(req.url())
    if (url.origin === origin) errors.push(req.failure().errorText + ' ' + url.pathname)
  })
  page.on('response', res => {
    const path = new URL(res.url()).pathname
    if (res.status() >= 400) return errors.push(res.status() + ' ' + path)
    const type = res.request().resourceType()
    if (!['script', 'stylesheet', 'image', 'font'].includes(type)) return
    if (res.ok() && !res.headers()['content-type']?.includes('text/html')) assets.add(path)
    else errors.push('静态资源异常 ' + path)
  })
  return page
}

// 同时检查 HTTP 和业务状态。等待监听先于点击或刷新，禁止用缓存的旧响应通过断言。
async function request(page, path, action, keyword) {
  const [response] = await Promise.all([
    page.waitForResponse(res => {
      const url = new URL(res.url())
      return url.origin === origin && url.pathname === path &&
        (keyword === undefined || url.searchParams.get('keyword') === keyword)
    }),
    action(),
  ])
  assert.equal(response.status(), 200, path)
  const result = await response.json()
  assert.equal(result.code, 200, path + ' ' + result.message)
  console.log('OK', response.request().method(), path)
  return result.data
}

async function assignHomework(browser) {
  const page = await session(browser)
  const ping = await page.request.get('/api/ping', { maxRedirects: 0 })
  assert.equal(ping.status(), 200)
  assert.equal((await ping.json()).data, 'pong')
  console.log('OK GET /api/ping')
  const redirect = await page.request.get('/admin', { maxRedirects: 0 })
  assert.equal(redirect.status(), 301)
  assert.equal(new URL(redirect.headers().location, origin).href, origin + '/admin/')
  assert.equal((await page.request.get('/admin/', { maxRedirects: 0 })).status(), 200)
  console.log('OK /admin → /admin/ 保留映射端口')
  await page.goto('/admin/study')
  await page.getByPlaceholder('学号').fill('2026000001')
  await page.getByPlaceholder('密码').fill(process.env.SAP_BOOTSTRAP_ADMIN_PASSWORD)
  await request(page, '/api/auth/admin/login', () => page.getByRole('button', { name: /登\s*录/ }).click())
  await page.getByRole('heading', { name: 'Docker 验收小组' }).waitFor()
  await request(page, '/api/study/homework/schedule', () => page.getByRole('button', { name: '布置作业' }).click())
  const picker = page.getByRole('combobox', { name: /OJ 题单/ })
  await page.getByText('搜索公开练习题单', { exact: true }).click()
  await request(page, '/api/study/homework/oj-sets', () => picker.fill('加法'), '加法')
  await page.getByRole('option', { name: /加法练习/ }).click()
  await page.getByPlaceholder('选填').fill('第一周作业')
  await request(page, '/api/study/homework/upload', () => page.getByRole('button', { name: '提交排期' }).click())
  await page.getByRole('dialog').getByText('加法练习', { exact: true }).first().waitFor()
  const progress = page.getByRole('row').filter({ hasText: '测试成员' }).filter({ hasText: '0 / 1' })
  await progress.waitFor()
  await request(page, '/api/study/activity/list', () => page.reload())
  await page.getByText(/第一周作业/).first().waitFor()
  await progress.waitFor()
  const rows = await request(page, '/api/study/homework/schedule',
    () => page.getByRole('button', { name: /作业排期/ }).click())
  assert.ok(rows.some(row => row.week === 1 && row.ojSetId === '56' && row.ojSetName === '加法练习' && row.published))
  await page.getByRole('dialog').getByText('加法练习', { exact: true }).first().waitFor()
  await page.waitForLoadState('networkidle')
}

async function openAssignment(browser) {
  const page = await session(browser)
  await page.goto('/')
  await page.getByPlaceholder('请输入学号').fill('2026000056')
  await page.getByPlaceholder('请输入密码').fill(process.env.STUDENT_PASSWORD)
  await request(page, '/api/auth/login', () => page.getByRole('button', { name: '立即登录' }).click())
  const link = page.getByRole('link', { name: '学习小组', exact: true })
  await link.waitFor()
  // 首页题库进入视口才加载。等它读完再切页，避免组件卸载时主动取消请求。
  await page.getByRole('heading', { name: '算法题库', exact: true }).scrollIntoViewIfNeeded()
  await page.getByText('加法练习', { exact: true }).waitFor()
  await page.getByRole('button', { name: '刷新首页算法题库', disabled: false }).waitFor()
  for (const visit of [() => link.click(), () => page.reload()]) {
    const { ojProgress } = await request(page, '/api/study/my-status', visit)
    assert.equal(ojProgress.setId, '56')
    await page.getByText('加法练习', { exact: true }).waitFor()
    await page.getByText('已通过 0 / 1 题').waitFor()
    await page.waitForLoadState('networkidle')
  }
  const enter = page.getByRole('link', { name: '进入题单' })
  for (const visit of [() => enter.click(), () => page.reload()]) {
    const set = await request(page, '/api/oj/sets/56', visit)
    assert.equal(page.url(), origin + '/oj/sets/56')
    assert.equal(set.name, '加法练习')
    await page.getByRole('heading', { name: /两个整数求和/ }).waitFor()
    await page.waitForLoadState('networkidle')
  }
}

async function main() {
  const browser = await chromium.launch({ channel: process.env.PLAYWRIGHT_CHANNEL })
  try {
    console.log('Chromium', browser.version())
    await assignHomework(browser)
    await openAssignment(browser)
    for (const prefix of ['/assets/', '/admin/assets/']) {
      for (const ext of ['.js', '.css']) {
        assert.ok([...assets].some(path => path.startsWith(prefix) && path.endsWith(ext)), prefix + '*' + ext)
      }
    }
    assert.deepEqual(errors, [])
    console.log('双端页面与深链接刷新通过，静态资源', assets.size)
  } finally {
    if (errors.length) console.error(errors)
    await browser.close()
  }
}

main().catch(error => {
  console.error(error)
  process.exitCode = 1
})
