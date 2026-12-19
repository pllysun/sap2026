import { defineConfig, devices } from '@playwright/test'
import { fileURLToPath } from 'node:url'

export const adminUrl = 'http://127.0.0.1:13000'
export const studentUrl = 'http://127.0.0.1:13001'
export const backendUrl = 'http://127.0.0.1:18081'
const directory = (name) => fileURLToPath(new URL(`../${name}/`, import.meta.url))

const buildDir = 'node_modules/.cache/study-browser-dist'
const frontend = (name, url) => ({
  command: `npm exec --offline -- vite build --logLevel warn --outDir ${buildDir} && npm exec --offline -- vite preview --outDir ${buildDir} --host 127.0.0.1 --port ${new URL(url).port} --strictPort`,
  cwd: directory(name),
  url,
  env: { SAP_DEV_API_TARGET: backendUrl, VITE_BASE_URL: '/' },
  timeout: 120_000,
  stdout: 'pipe',
  stderr: 'pipe',
})

export default defineConfig({
  testDir: './study',
  timeout: 90_000,
  expect: { timeout: 10_000 },
  workers: 1,
  retries: 0,
  reporter: [['list'], ['html', { open: 'never' }]],
  use: {
    ...devices['Desktop Chrome'],
    actionTimeout: 15_000,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
    serviceWorkers: 'block',
  },
  webServer: [
    {
      command: 'mvn -B test-compile org.codehaus.mojo:exec-maven-plugin:3.7.0:java -Dexec.classpathScope=test -Dexec.mainClass=e2e.StudyBrowserBackend',
      cwd: directory('sap-backend'),
      url: `${backendUrl}/__study-e2e/ready`,
      timeout: 300_000,
      stdout: 'pipe',
      stderr: 'pipe',
    },
    frontend('sap-admin', adminUrl),
    frontend('sap-user', studentUrl),
  ],
})
