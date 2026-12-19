# 学习小组浏览器回归

从仓库根目录执行。需要 JDK 21、Maven 3.9 和 Node.js 22.12+ 或 24。安装依赖时需要访问 npm、Maven 和 Playwright 的下载源。

```sh
npm --prefix sap-admin ci
npm --prefix sap-user ci
npm --prefix e2e ci
cd e2e
npx playwright install chromium
npm test
npm test
```

Linux 如果缺少 Chromium 系统库，可用 `npx playwright install --with-deps chromium` 安装。每次 `npm test` 都会为两端生成独立的 Vite 构建产物，并启动、关闭三个服务进程。管理端、用户端和主后端分别监听 `127.0.0.1:13000`、`127.0.0.1:13001`、`127.0.0.1:18081`，启动前请确保三个端口空闲。

每次启动主后端时，用 Hibernate 创建新的 H2 内存库并运行测试数据初始化。种子生成独立的回归管理员、学生和同组成员，以及一项有六个周期的学习活动、一份历史附件作业和一组可区分的题单。同组成员有一条预置的通过记录，学生账号从零进度开始。进程退出即丢弃数据库和附件字节。后续场景可复用 `study/fixtures.mjs` 的浏览器登录，以及后端的 `StudyBrowserBackend` 和 `study-browser.sql` 种子。

浏览器请求只允许访问两端本地页面。两端代理到真实 Spring MVC 和 MyBatis，包括登录、上传接口、排期保存与读取、学生作业和 OJ 题单接口。腾讯云 COS 的上传与读取使用进程内对象存储，邮件投递使用测试替身，判题关闭并使用 SQL 中的受控判题结果，教务访问地址指向本地未启用的端口。测试库没有任何生产配置或生产账号。

`homework.spec.mjs` 覆盖布置、附件和进入题单。`progress.spec.mjs` 使用第 5、6 周与不同负责人，核对学生、负责人和管理员看到的统计、跨周分配与直接请求的权限。重判由测试后端回放本地结果，更新一条已知提交的当前判决，再通过页面刷新验证进度与评分。

`schedule.spec.mjs` 创建独立活动，在发布时间前一秒和到期时触发真实调度逻辑，核对成员名单、空档、旧排期、补交与评分。浏览器测试后端推迟后台轮询，使用可控时钟，生产默认仍在启动 30 秒后首次轮询。评分请求的 `expectedSubmissionId` 取自负责人查看的提交记录，空值表示尚无提交。若记录变化，接口返回业务码 409，需要刷新后重新核对。并发顺序由后端 `StudyServiceDatabaseTest` 使用两个 H2 事务验证。

`lifecycle.spec.mjs` 使用第 6 周的同组成员和负责人甲，验证重复保存、换绑、解绑、拒绝空作业、附件预览和提交、恢复关联及删除。测试后端在 H2 中把第二份题单依次切到归档和白名单状态，结束时恢复公开。两种状态下作业均隐藏题单详情，白名单外的学生直接请求 OJ 详情也会被拒绝。每次保存和删除后比对全部 OJ 提交的逐行 SHA-256 摘要，不向浏览器返回源码或判题数据。

四条回归通过时终端显示 `4 passed`。在 `e2e` 下执行 `npm run report` 可查看最近一次运行的 HTML 报告。断言失败时报告含浏览器轨迹和截图，也可以在 `test-results/` 中找到轨迹文件，使用 `npx playwright show-trace <文件路径>` 打开。若启动阶段失败，检查终端的 `[WebServer]` 日志。后端日志也可以在 `sap-backend/target/study-browser-logs/` 查阅。调试时可用 `npm test -- --headed` 查看浏览器。
