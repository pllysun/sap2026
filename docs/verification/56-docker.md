# Docker 双端访问验收

对应 [#56](https://github.com/pllysun/sap2026/issues/56) 和父工单 [#49](https://github.com/pllysun/sap2026/issues/49)。在仓库根目录用 Bash 执行。需要本机 Linux x86_64 Docker Engine 和 BuildKit、OpenSSL、Python 3、Node.js 22 及 npm。构建时会下载基础镜像、固定摘要的判题 SDK 和软件依赖。无需生产配置、已有数据库、宿主机编译产物或判题节点。

## 从已提交的源码复验

```bash
set -euo pipefail
work=$(mktemp -d)
rev=$(git rev-parse HEAD)
tag=sap56:$(git rev-parse --short HEAD)
mkdir "$work/src"
git archive "$rev" | tar -x -C "$work/src"
docker build --no-cache --progress=plain -t "$tag" -f "$work/src/docker/Dockerfile" "$work/src"

python3 -m venv "$work/venv"
"$work/venv/bin/python" -m pip install bcrypt
npm install --prefix "$work/browser" --no-audit --no-fund playwright-core@1.66.0
export PLAYWRIGHT_BROWSERS_PATH="$work/browsers"
"$work/browser/node_modules/.bin/playwright-core" install chromium
PATH="$work/venv/bin:$PATH" NODE_PATH="$work/browser/node_modules" \
  bash "$work/src/ops/docker-study/run.sh" "$tag"
```

需要系统浏览器依赖。已安装 Chrome 时可跳过 Chromium 下载，运行前设置 `export PLAYWRIGHT_CHANNEL=chrome`。测试脚本与浏览器应能访问同一台 Docker 主机的回环端口。脚本使用 `--pull=never`，只启动指定本地镜像。

## 检查内容与清理

- [启动脚本](../../ops/docker-study/run.sh) 将容器 80 端口映射到 `127.0.0.1` 的随机端口。使用一次性密钥与密码、新匿名卷和 Docker 默认的 H2 文件库。Hibernate 建表后用 Spring SQL 初始化测试成员、活动和一份公开练习题单。管理员由应用引导创建。
- [浏览器脚本](../../ops/docker-study/check.cjs) 在两个独立会话中填写登录表单，禁止站外请求。管理员搜索并发布第 1 周作业，刷新后核对成员进度和排期。学生从首页进入学习小组，检查已通过 0 / 1 题，点击“进入题单”并核对题目名称。检查页面刷新、静态资源、接口状态与业务响应。题单只含展示用条目，未配置题目执行快照，不运行代码、不提交判题。
- 脚本在成功或报错退出时执行 `docker rm -fv`，删除该容器和匿名卷，并清除临时 SQL 文件。若被强制终止，用 `docker ps -a --filter "ancestor=$tag"` 确认测试容器 ID 后执行 `docker rm -fv <测试容器ID>`。
- 完成后在原 Shell 中执行 `docker image rm "$tag"` 和 `rm -rf -- "${work:?}"` 删除本次镜像和临时目录。BuildKit 的通用构建缓存按本机策略管理，无需全局清理。

## 本次构建记录

2026-12-11 从 `preview` 的 `4617ad3` 开始。Windows 的 `core.autocrlf=true` 会令入口脚本的解释器路径多出回车，`84751af` 固定了 Linux 脚本换行符。登录后浏览器访问缺失的默认头像返回 404，`b0fe36b` 改用姓名首字。`7397cde` 修复了 `/admin` 跳转丢失宿主机映射端口，以及同一账号刷新资料引发首页 OJ 请求取消重发的问题。验收脚本从 `6df10b5` 起可用。

在 WSL2 Ubuntu 上用 Docker Engine 29.1.3 和 Buildx 0.30.1 执行。临时 Docker 引擎关闭了 IP 转发，构建命令额外使用 `--network host` 下载依赖，应用运行时使用独立容器网络。镜像从 `7397cde` 的全新 Git 归档执行 `docker build --no-cache --network host --progress=plain -f docker/Dockerfile -t sap56:local .`。相同输入的并发构建步骤由 BuildKit 共享。源码中没有 `dist`、`node_modules` 或 `target`。

主后端另在 Linux 的独立源码目录用 JDK 21、Maven 3.9.9 和离线依赖缓存执行 `mvn clean verify`，1,372 个用例全部通过。JaCoCo 行覆盖率 96.4263%，指令覆盖率 95.4118%。镜像的前端构建阶段使用 Node.js 22.24.0，执行 [CI 中的 Node 测试](../../.github/workflows/verify.yml)，105 个用例全部通过。管理端的 5 个入口资源通过构建检查，Vite 仍提示有分块超过 500 kB。

## 双端验收结果

本地 Linux amd64 镜像 ID 为 `sha256:5361e6ea97b051ce1c0380c6f7b4dfab90da73584370f7f927bb2a4df93f9751`。Docker 内的 Maven 编译 336 个 Java 源文件，Spring Boot 重打包后镜像内的 `/app/app.jar` 为 129,142,329 字节。两个 Vite 生产构建均成功，用户端和管理端入口分别位于 `/app/static/user/` 与 `/app/static/admin/`。

执行两次 `PLAYWRIGHT_CHANNEL=chrome bash ops/docker-study/run.sh sap56:local`，使用 Playwright Core 1.66.0 和 Chrome 158.0.8127.109。两次均通过，分别访问 `127.0.0.1:32773` 和 `127.0.0.1:32774`。每轮都新建 H2 数据库、凭据和浏览器会话。

| 检查 | 实际结果 |
| --- | --- |
| 容器与代理 | Docker 报告 `healthy`。应用连接 `jdbc:h2:file:/app/data/sap`，初始化 5 个角色、8 个身份及管理员。`/api/ping` 返回 HTTP 200 和 `pong`。访问 `/admin` 返回 301，跳到同端口的 `/admin/`。 |
| 管理员 | 在 `/admin/study` 登录，搜索“加法”，选择“加法练习”并提交“第一周作业”。刷新后显示测试成员 0 / 1，排期返回第 1 周已发布、题单 ID 56。登录、题单搜索、作业保存、活动列表与排期接口均返回 HTTP 200 和业务码 200。 |
| 学生 | 在用户端登录，从首页点击“学习小组”。`/study` 和刷新后的 `/api/study/my-status` 均确认关联题单 56，显示已通过 0 / 1 题。点击“进入题单”到达 `/oj/sets/56`，刷新仍可见“两个整数求和”。登录、个人状态和题单详情均返回 HTTP 200 和业务码 200。 |
| 资源与隔离 | 每轮读取 103 个不同的静态资源路径，覆盖两端 JS 和 CSS。没有同源请求失败、HTTP 错误、静态资源返回 HTML 或页面未捕获异常。站外请求被阻止。测试结束后该临时 Docker 引擎的容器和卷数量均为 0。 |

另在禁用网络的容器内使用临时自签名证书测试生成的 HTTPS 配置。两份配置均通过 `nginx -t`，HTTPS 的 `/admin` 返回 `301 /admin/`。未申请公网证书、连接生产服务、发布应用或推送镜像。

## 交付前复验

测试期间 [#57](https://github.com/pllysun/sap2026/issues/57) 更新了两个 Web 端的锁文件。合入 `preview` 的 `6499252` 后，从 [a92cddf](https://github.com/pllysun/sap2026/commit/a92cddfb7d8b9b7abc29d238b324b9ffb458aaed) 再次导出干净源码。用 `docker build --no-cache-filter frontend-build --network host --progress=plain -f docker/Dockerfile -t sap56:integrated .` 重新安装两端依赖并构建，复用输入未变的后端与运行环境层。生成的运行镜像 ID 与上面一致。105 个 Node 用例再次通过。第三次运行 `bash ops/docker-study/run.sh sap56:integrated` 使用新数据库和 `127.0.0.1:32775`，两端登录、作业发布、进度、题单跳转、页面刷新与 103 个静态资源检查均通过，退出后无残留容器和卷。
