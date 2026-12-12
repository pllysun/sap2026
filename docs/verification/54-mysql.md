# 学习小组在真实 MySQL 上的回归验收

[子工单 #54](https://github.com/pllysun/sap2026/issues/54) 属于 [周作业关联 OJ 题单 #49](https://github.com/pllysun/sap2026/issues/49)。2026-12-11 在 Windows 11 上使用 MySQL Community Server 9.7.0、JDK 21.0.2、Maven 3.9.16 验证。

## 从空目录复验

安装 MySQL Server，确保当前普通用户可运行 `mysqld`。在仓库根目录执行下列命令。无需启动系统 MySQL 服务、配置开发数据库或提供密码。

```sh
cd sap-backend
mvn -Dtest=StudyMySqlIT test
```

如果可执行文件不在 PATH 中，可在 Maven 命令中加 `"-Dmysqld=完整的 mysqld 可执行文件路径"`。这是独立的集成测试，默认的 `mvn clean verify` 仍能在没有 MySQL 的机器上运行。查看控制台的 `[SQL]` 行及其下方的查询计划，JUnit 结果位于 `target/surefire-reports/TEST-com.sap.service.mysql.StudyMySqlIT.xml`。

本次在 Windows 上，JaCoCo 代理从含中文的路径启动时报告 `processing of -javaagent failed`。复验使用指向同一工作区和本地 Maven 依赖缓存的纯英文短路径，Maven 通过 `-Dmaven.repo.local` 指定缓存。未更改 POM 或覆盖率门槛。

1. [LocalMySql](../../sap-backend/src/test/java/com/sap/service/mysql/LocalMySql.java) 在 JUnit 临时目录用 `--no-defaults --initialize-insecure` 离线初始化。独立服务只绑定 `127.0.0.1` 随机端口，关闭 X 协议。启动脚本设定随机密码并创建 `study_it`，连通后移除脚本。测试不接收数据库连接串。
2. [旧库样例](../../sap-backend/src/test/resources/study/legacy.sql) 取自 `d1081c5` 的 `sql/init.sql` 第 11 至 15 张表，保留旧非空约束和索引。先写入合成成员、负责人、题目附件、学生提交和人工评分。[StudyBackend](../../sap-backend/src/test/java/com/sap/service/mysql/StudyBackend.java) 加载主后端的实体及 `application.yml`，在同一个库上启动两次 Spring 上下文，使用 Hibernate 的 `ddl-auto=update`，DDL 出错即失败。
3. [StudyMySqlIT](../../sap-backend/src/test/java/com/sap/service/mysql/StudyMySqlIT.java) 通过 MockMvc 调用真实 StudyController、服务、MyBatis 和 JDBC。登录身份与角色由测试指定，邮件、对象存储和图片转存使用替身。测试不启动网络监听的 Web 服务、调度器或判题节点，不覆盖登录拦截器或浏览器流程。
4. 测试正常结束或断言失败时，关闭上下文，对本次实例发出 `SHUTDOWN`，等待进程退出，由 JUnit 删除临时目录。若强制终止 JVM，按输出的 `MySQL temp directory` 检查进程命令行，只停止 `--datadir` 指向该目录下 `data` 的测试进程，确认退出后删除该临时目录。不要停止系统数据库服务。

## 验收结果

独立 MySQL 测试 7 项通过。另行执行 `mvn clean verify`，主后端 1,372 项测试全部通过，无跳过。JaCoCo 行覆盖率为 96.4990%（11,935 / 12,368），指令覆盖率为 95.4695%（82,815 / 86,745），均取自这次全量构建的 XML 根节点。

2026-12-12 在包含 #51 的 `preview` 基线 `4bd8478` 上合并执行两组测试，1,379 项全部通过，无跳过，覆盖率与上次一致。对应的 `codex/duan` 基线 `4b863f7` 使用相同的主后端源码。合并复验命令如下。

```sh
mvn clean verify "-Dtest=Test*,*Test,*Tests,*TestCase,StudyMySqlIT"
```

- 升级前、首次启动、重启后，`information_schema.columns` 中 `study_material.oj_set_id` 分别有 0、1、1 列。旧作业关联为 NULL。学生端能读取旧作业地址、提交文件、4 分及历史评语。新活动成功保存纯题单，旧活动仍能读回原附件。
- [合成判题结果](../../sap-backend/src/test/resources/study/attempts.sql) 在发布前写入。学生 10 对同一道题通过两次，另有两次 WA 和一次 CE，接口返回通过 1/2、正式提交 5 次。试跑、作废、旧版本、签名或模式不符、未受理、其他题单和散题不计入。负责人 90 仅看到 10 和零提交的 12，负责人 91 仅看到 11 的一次 RE，管理员看到全部 3 人，普通成员访问组进度返回业务码 403。把一次 WA 重判成 AC 后，进度变为 2/2，人工 8 分和评语不变。
- 成员 10、11、12 分别得 4+6、10、8 分。个人成绩与每页一人的排行榜均为第 1、1、3 名，整页也按 10、11、12 排列。其他活动的分数未混入。
- 评分事务持有活动行锁时，另一条连接分别请求删除本周提交和补交历史作业。通过 `performance_schema.data_lock_waits` 和 `threads` 核对阻塞连接、等待连接和目标表后才提交评分。两次请求均因已评分被拒绝，原文件保留、历史周无新增提交，评分和评语均保留。另用超过 200 字的标题让替换文件的插入失败，确认前序删除一起回滚。

## SQL 次数及执行计划

只在被测调用期间开启临时实例的 `mysql.general_log`，统计服务端实际执行的业务查询和写入，排除连接初始化、事务控制、造数与断言。每次操作后关闭日志，再对捕获的查询运行 `EXPLAIN FORMAT=TREE`。查看[关键查询与执行计划摘录](54-mysql-plans.txt)，每个 `[SQL]` 标题中的数字为该次调用的 SQL 总数。优化器可能随版本、统计信息和数据规模改变计划。

| 被测操作 | SQL 条数 | 核对结果 |
| --- | ---: | --- |
| 新增 4 人，2 位负责人 | 4 | 各 2 人 |
| 新增 100 人，10 位负责人 | 4 | 各 10 人 |
| 新增 502 人，10 位负责人 | 5 | 2 位各 51 人，8 位各 50 人 |
| 1 场活动及当周人数 | 2 | 3 人 |
| 100 场活动及当周人数 | 2 | 逐场核对，排除旧周期和已删除成员，保留零人活动 |
| 负责人查看进度 | 5 | 资格、作业、名单、题单摘要、正式提交聚合各一次 |
| 个人成绩 | 5 | 每人一次请求，跨活动汇总排名 |
| 排行榜整页 | 1 | 同一查询返回记录和参与人数 |

- 批量入组先按主键锁活动，当前成员和负责人均通过 `idx_activity_id` 查找，再批量插入。跨过 500 人只多一次写入。重复提交相同名单新增 0 人。
- 100 场活动按年级和序号排序。人数查询扫描成员，按活动主键匹配当周，用临时表分组。数据库内部的嵌套循环没有增加应用发出的 SQL 条数。
- 作业使用 `idx_activity_week` 反向查找，题单条目使用 `uk_oj_set_problem`。这组 14 条提交样例的计划扫描提交表，与有效条目做哈希连接后用临时表聚合。
- 排行榜通过 `uk_activity_week_member` 按活动取分，临时表汇总后以窗口函数计算名次和参与人数，最后按总分降序、用户编号升序分页。以上计数与计划仅用于回归验证，未测量生产延迟。
