# 简章 · 我的人生档案

一个真正的 Java 网站，围绕「人生阶段 → 经历 → 当时的感受 → 后来的感悟」展开。浅蓝相册与书页式阅读界面，适配手机与电脑。它不是某段关系的专用日记，也不会替你编写人生。

本仓库包含 Java 21 / Spring Boot 私人档案服务，以及 Vue 3 + TypeScript + Vite 的浅蓝色相册式界面。生产 Vue 位于 `/app/`，真实登录、读取和修改均调用同源 Java 服务。根路径和登录入口均跳转到 Vue 界面。源码和 JAR 不代表网站已经部署，仓库不预置账号、私人档案或密码。

跨端协作请看[分支与契约流程](docs/branches.md)、[公共 API](API.md)、[共享测试资源](contracts/)和 [iOS 工程](ios/README.md)。原生 iOS 和 Android 的独有提交分别保留在 `ios`、`android` 分支。移动端可参考[共享请求和响应示例](contracts/mobile-sync.json)。

## 构建与运行

- 在 `frontend/` 下执行 `npm ci && npm run build`，构建结果随 JAR 放在 `/app/`。浏览器需要启用 JavaScript。
- 运行 JAR 需要 Java 21 和私有 MySQL 8.4 LTS，不需要 Node、Python、Redis、邮件服务或外部 AI API。完整源码构建需要 Node.js 24+、JDK 21 与 Maven 3.9+。

生产前端包含登录、阶段与经历编辑、当时的感受、追加感悟、照片、筛选与分页、珍藏、回收站、年度回望和内容导出。保存遇到错误时保留当前页草稿；经历、片段和专题的文字草稿还会按当前账号暂存到服务器，最后一次保存后保留七天，恢复与丢弃都需明确操作。草稿不保存照片，也不写入浏览器持久存储。会话失效后需登录原账号才能继续草稿。感悟只能追加，照片移除需要确认。详细构建说明见 [前端 README](frontend/README.md)，验收记录见 [生产集成验证](docs/vue-integration-verification.md)。

## 能做什么

- 自己命名人生阶段，可记录大致起止年份，或标记仍在继续
- 每个阶段写经历，也可先记下尚未归入阶段的日常
- 分开保存事件正文与当时的感受；阶段或经历均能追加带日期的新感悟，旧感悟保留
- 工作、成长、旅行、人与关系、日常、重要转折六种经历类别；可补充地点、心情、标签与珍藏标记
- 日期可精确到日、月、年，也可以完全不确定；旧回忆无需编造具体日期
- 搜索正文、感受、标题、标签和地点；按年份、类别、阶段、珍藏筛选，完整列表每页 20 条
- 每段经历最多 6 张 JPEG/PNG/HEIC/HEIF 照片，每张 8 MiB、2000 万像素以内。服务器私有磁盘保留原始字节和 EXIF（可能含定位）；列表使用拍摄方向的浏览器预览，HEIF 使用最大边 1600px 的 JPEG 预览并单独下载原片，JPEG/PNG 保持原片阅读
- 书册、时间轴、经历与相册、年度回望四个入口。时间轴和相册返回时保留阅读位置。年度回望使用本人经历、感悟与照片，分类和数量收在页尾索引中。
- 经历回收站与恢复、往年今日和精确日期搜索。照片容量按本人照片关联统计，口径见 [API](API.md)。
- 私人 ZIP 内容导出与生成记录；可信管理员终端中的完整数据库备份、可选口令加密和空库恢复验证
- 整理设置中的会话列表、退出其他会话与固定类型的安全记录
- 经历、片段、专题的七天文字草稿恢复，独立草稿版本与最终记录冲突提示

阶段详情展示最早的 20 段经历，有完整列表入口，超过时会明确提示。人生阶段目前可编辑但不能删除/归档；已保存的感悟目前只能追加，不能编辑/删除。照片移除会隐藏关联并保留原片，移除前界面会确认；可在详情恢复，仍受每段 6 张有效照片限制。经历放入回收站会连同照片、感悟一起保留，恢复经历后可再查看。

## 技术与隐私边界

Java 21、Spring Boot 4.1.1、Spring MVC、Spring Security、JDBC、Flyway 和 MySQL 8.4 LTS。文字、感悟和照片元数据保存在 MySQL 中；新照片原片与小缩略图保存在专用私有持久目录，旧 MEDIUMBLOB 仍兼容读取。使用 InnoDB、utf8mb4、UTC 微秒时间。应用仍按单实例个人站设计。H2 仅保留为明确的 legacy-h2 兼容/回退模式和测试，已有 H2 文件不会被自动迁移或删除。配置、旧数据迁移和恢复步骤见 [MySQL 运维说明](docs/mysql.md)。

没有公开注册、默认密码、第三方统计、远程字体、社交分享或公开媒体目录。正文按纯文本转义。每条记录、感悟、照片和导出均按登录账号校验归属；修改需要 POST 和 CSRF。密码使用 BCrypt；登录按账号与来源地址限速（8 次 / 15 分钟，成功登录清除相关计数；计数在进程内，重启会清空）。默认安全 Cookie、HttpOnly、SameSite=Lax、30 分钟会话、CSP，以及私人页面和照片 no-store。

这不是端到端加密系统，数据库也未做应用层静态加密。拥有服务器文件权限的人可能读取内容；请使用可信主机、严格目录权限、HTTPS、受控备份和主机磁盘加密。没有把「需登录」宣传为绝对保密。服务、内容导出与备份均不自动发送到第三方。

## 最快运行：JAR

构建需要 Node.js 24+、JDK 21 和 Maven 3.9+；运行需要 Java 21 与私有 MySQL 8.4 LTS。也可从此仓库 GitHub Actions 的 Java website verification 下载 personal-journal-java21 构建产物，里面是同名 JAR。

```sh
./scripts/build.sh
```

产物：target/personal-journal-2.0.0.jar。先按 [MySQL 运维说明](docs/mysql.md) 建立空数据库和仅可访问该库的账号，配置至少 64 MiB 的 max_allowed_packet。在可信终端设置数据库连接，再创建网站唯一账号。网站账号密码会隐藏输入，不要放在命令行、环境变量或聊天里：

```sh
umask 077
export JOURNAL_DB_URL='jdbc:mysql://127.0.0.1:3306/journal?sslMode=REQUIRED'
export JOURNAL_DB_USERNAME=journal
# 在本机终端输入已配置的数据库账号密码，不回显，也不写入命令历史：
read -r -s -p 'MySQL password: ' JOURNAL_DB_PASSWORD; printf '\n'
export JOURNAL_DB_PASSWORD
java -jar target/personal-journal-2.0.0.jar --journal.command=create-owner
```

账号名 3–80 位字母、数字、点、下划线或短横线；密码至少 14 个字符且最多 72 个 UTF-8 字节。无交互终端、已有账号或不符合要求时会拒绝创建。账号初始化与密码重置都必须在网站停止时运行。

本机体验：

```sh
java -Xms64m -Xmx512m -jar target/personal-journal-2.0.0.jar --spring.profiles.active=dev
```

浏览器打开 http://127.0.0.1:8080/app/ 。dev 仍使用 MySQL，仅允许绑定回环地址；它放宽 Cookie Secure 以便本机 HTTP 测试，不能用于公网。生产默认 Secure Cookie，若在非 dev 模式显式关闭会拒绝启动。**公网必须先配置 HTTPS。** 不要因为 HTTP 登录无法保持会话就关闭生产安全 Cookie。

主要配置：

| 环境变量 | 默认值 | 用途 |
| --- | --- | --- |
| JOURNAL_DB_URL | jdbc:mysql://127.0.0.1:3306/journal?sslMode=REQUIRED | 私有 MySQL 8.4 连接；跨主机时使用可信 CA 和 VERIFY_IDENTITY |
| JOURNAL_DB_USERNAME | journal | 仅有当前数据库权限的账号 |
| JOURNAL_DB_PASSWORD | 无 | 数据库密码，使用受保护的本机环境文件 |
| JOURNAL_DATA_DIR | ./data | 仅 legacy-h2 模式使用的旧数据目录 |
| JOURNAL_PHOTO_DIR | ./data/photos | 私有持久照片目录，必须专用 0700，不可公开静态映射 |
| JOURNAL_PHOTO_QUOTA_BYTES | 10737418240 | 原片、缩略图和保留文件总额度，默认 10 GiB |
| JOURNAL_PHOTO_RESERVE_BYTES | 268435456 | 保存时保留的可用磁盘空间，默认 256 MiB |
| JOURNAL_BIND | 127.0.0.1 | JAR 默认只监听本机；Docker 内使用 0.0.0.0 |
| PORT | 8080 | HTTP 端口 |
| JOURNAL_SECURE | true | 生产保持 true |

照片容量需按实际服务器核验，独立备份目的地仍需管理员配置；同盘目录不能替代独立备份。迁移、字节回切与故障处理见 [私有照片运维说明](docs/private-photo-operations.md)。

首次连接空 MySQL 数据库时由 Flyway 创建表；旧 H2 的迁移历史保持独立。日志、数据库、ZIP 和 .env 已排除出 Git 与 Docker 构建上下文。不要提交真实数据或任何自定义凭据文件。

## 部署到已有 Linux / Debian 服务器

不需要购买指定云服务。已有主机需要 Java 21、私有 MySQL 8.4 LTS 和 HTTPS 反向代理。建议给 JVM 预留至少 1 GiB 总内存，另给 MySQL 预留独立内存，照片处理会增加峰值；小内存主机应先实测，不能仅凭空载启动认为足够。应用为个人低并发设计，尚未做大规模压力测试。

1. 从可信软件源安装 Java 21。建立专用系统账号 jianzhang，将 JAR 放在 /opt/jianzhang/app.jar，备份目录 /var/lib/jianzhang 仅该账号可读写，权限 0700。不要以 root 长期运行应用。
2. 按 [MySQL 运维说明](docs/mysql.md) 配置数据库和 mode-0600 的 /etc/jianzhang/database.env。停止服务，使用相同 JOURNAL_DB_* 配置在交互终端执行 create-owner。
3. 按实际路径审阅 deploy/jianzhang.service，再安装并启动 systemd 服务。模板默认仅监听 127.0.0.1:8080，重启自动恢复，数据不随 JAR 更新消失。
4. 为自己的真实域名配置 HTTPS，参考 deploy/nginx.conf.example。替换占位域名与证书路径；不要直接照搬占位地址。HTTP 跳转 HTTPS，上游仅回环访问，请求限制 50 MiB。Nginx 不直接映射任何数据库/照片目录。
5. 先验证本机 /healthz 返回 ok，再通过自己的 HTTPS 地址验证登录、创建阶段/经历/感悟、照片、导出、退出和重启持久性。/healthz 只返回无敏感内容的就绪标记。

域名、备案、证书、主机权限和备份存储要根据自己的服务器确定。已有业务同机部署时，先检查端口、资源和反向代理配置，不要覆盖其它网站。

## Docker（可选）

先建立未提交的 0600 私有 .env，设置不同的 JOURNAL_DB_PASSWORD 和 MYSQL_ROOT_PASSWORD。然后：

```sh
docker compose build
docker compose up -d mysql
# 等待 MySQL 健康检查通过，再在交互终端创建网站账号：
docker compose run --rm web --journal.command=create-owner
docker compose up -d web
```

create-owner 需要交互终端；不要加 -T。Compose 仅将端口发布在 127.0.0.1:8080，MySQL 数据在 mysql-data 命名卷里，备份卷为 journal-backups；MySQL 没有任何宿主机公开端口。Web 容器以 UID/GID 10001 运行。旧 journal-data H2 卷不会被挂载或删除。通过主机 HTTPS 反向代理访问。生产 Cookie 保持安全；直接访问 HTTP 不是上线验收。不要执行 docker compose down -v，除非明确要删除整个数据卷且已验证备份。

镜像为多阶段构建，构建时运行测试。Docker 构建是否已实际执行见 docs/verification.md，不能把文件存在视为已部署。

## 导出、备份与恢复

### 内容导出

登录后的「整理与备份」可以下载 ZIP：包含当前账号的阶段、经历、感悟、照片，以及回收站内容；JSON 保留结构化字段，Markdown 便于阅读。逐条流式写入 ZIP，照片通过数据库流读取，不先将整个档案装入内存。导出不包含密码哈希，不依赖客户端 JavaScript。

内容导出不是整站恢复包。目前没有自动导入功能。请将 ZIP 保存在私人位置，分享前检查其中的照片和文字。

### 完整应用数据备份（Linux / POSIX 文件系统）

先停止网站，保留应用版本，使用与网站相同的受保护 JOURNAL_DB_* 设置：

```sh
umask 077
mkdir -p /var/lib/jianzhang/backups
chmod 700 /var/lib/jianzhang/backups
java -jar /opt/jianzhang/app.jar --journal.command=backup \
  --journal.backup-path=/var/lib/jianzhang/backups/jianzhang-2026-10-08.zip
```

MySQL 备份是版本化逻辑 ZIP，包含所有账号哈希、阶段、经历、回收站、感悟、照片字节、版本、提交令牌和 UTC 时间。快照记录表行数与 SHA-256，完成验证后才发布；临时目录 0700、文件 0600，已有路径绝不覆盖。此 `backup` 命令的 ZIP 未加密；可改用下面的 `backup-encrypted`。两者都不包含 MySQL 服务器配置、用户授权、证书或二进制日志；请独立保护这些配置并保留对应 JAR。

Docker：先 docker compose stop web，再 docker compose run --rm web --journal.command=backup --journal.backup-path=/data/backups/唯一文件名.zip。请安全复制到不同设备并验证恢复；同盘副本不等于灾难恢复。

### 可选加密备份

可信交互终端可执行 `--journal.command=backup-encrypted --journal.backup-path=/private/唯一文件名.jzb`；程序隐藏输入并二次确认备份口令，不从参数、环境变量或网页接收它。使用 AES-256-GCM 和 PBKDF2-HMAC-SHA256（600,000 次），每份独立随机盐和 nonce；完整验证后才发布文件。忘记口令无法解密，请自行离线保管，网站不保存密钥或口令。

`verify-encrypted` 使用 `--journal.restore-path` 检查文件认证、校验和与结构，不写入内容，也不代表完成恢复演练。`restore-encrypted` 需交互输入口令并指向独立空库；默认仅验证，加 `--journal.restore-apply=true` 才导入。密文完整认证、内部校验和与结构检查完成前不会写入恢复数据。详细格式、空间需求和限制见 [加密备份](docs/encrypted-backups.md)。

### 在独立空 MySQL 数据库中恢复

由管理员新建隔离的空库，将 JOURNAL_DB_* 明确指向该恢复目标，并停止所有可能写入目标的进程。不要覆盖原库。

```sh
# 先完整校验备份与空目标；默认不写入应用内容
java -jar /opt/jianzhang/app.jar --journal.command=restore --journal.restore-path=/private/backup.zip
# 确认目标与校验结果后才实际导入
java -jar /opt/jianzhang/app.jar --journal.command=restore --journal.restore-path=/private/backup.zip --journal.restore-apply=true
```

Flyway 会先创建/校验空表结构。恢复在写入前校验格式、列、行数、类型、关系和校验和，拒绝任何已有应用数据的目标；导入失败会整体回滚。恢复后检查账号、文字、感悟、照片、回收站与重启持久性，再切换网站，保留原库用于回退。

旧 H2 物理 ZIP 不能用这个命令直接导入 MySQL。明确的 H2→MySQL 迁移使用旧数据库的只读副本生成 portable-backup，然后校验并导入独立空 MySQL。详细步骤、格式限制与回退说明见 [MySQL 运维说明](docs/mysql.md)。不会自动处理任何真实旧数据。

## 忘记密码

没有邮箱恢复链接和后门密码。拥有主机管理权限时，停止网站，在可信交互终端使用与网站相同的受保护 JOURNAL_DB_* 配置：

```sh
java -jar /opt/jianzhang/app.jar --journal.command=reset-password
```

输入已有账号和两次新密码；不会显示密码，也不会创建新账号。完成后重新启动网站。旧会话随原进程结束失效。Docker 使用 docker compose stop web 后执行 docker compose run --rm web --journal.command=reset-password。

## 开发、测试和已知边界

```sh
./scripts/build.sh
# 已构建 frontend/dist 后，可单独复查 Java：
mvn -B -ntp clean verify
```

兼容测试使用 H2，MySQL 测试使用真正的 8.4 LTS 和明确的合成账号；没有连接真实档案。MySQL 测试需要显式测试环境变量，未配置时会显示跳过，不能把 H2 通过当作 MySQL 验证。覆盖完整阶段—经历—感悟链路、跨账号隔离、CSRF、认证、限速、安全启动参数、HTML 转义、重复提交、并发重试、过期编辑草稿、筛选分页、照片校验/EXIF 方向/元数据移除、私人媒体、ZIP 和数据库备份恢复。MySQL 运行与测试方式见 [MySQL 运维说明](docs/mysql.md)，本次实测见 [MySQL 验收记录](docs/mysql-verification.md)；早期基线见 docs/verification.md。

Vue 界面使用系统字体，支持键盘操作并遵循系统「减少动态效果」偏好。额外的前端行为测试可用 Node 运行 `node --test src/test/js/*.test.cjs`，CI 已包含此步骤；网站运行无需 Node；Maven 打包前必须先构建生产 Vue（脚本与 CI 已包含此步）。

- 人生阶段不能删除/归档，感悟不能编辑/删除；需要修正时可追加说明
- 没有全文搜索引擎、网页内容 ZIP 自动导入、照片裁剪、视频、WebP/RAW、账号管理或多人协作
- 图片最大 2000 万像素，超大手机原图需要先缩小；重新编码会改变原文件并可能降低画质，原图应另行保存
- 标签是自由文本，不会自动理解人物、阶段或感情关系
- 搜索、列表与阶段按已保存信息展示，不自动回忆、不做情绪分析或催打卡
- 会话与登录限速状态在内存中；重启需重新登录，限速计数重置。反向代理默认不信任传入 X-Forwarded-For，多人同代理可能共享 IP 限额；个人站足够，扩容需重新设计
- 当前没有云同步或自动备份计划，备份应由服务器管理员另行安排并定期验证恢复

## 开源依赖

本项目 MIT（见 LICENSE）。Spring、Flyway 和 metadata-extractor 采用 Apache-2.0；MySQL Community Server 和 Connector/J 使用其上游 GPLv2/相关例外许可；H2 使用其 EPL/MPL 双许可证，具体以上游发行包许可证为准。运行时与容器镜像保留各自许可证。Spring Boot 管理依赖版本，metadata-extractor 固定 2.21.0。离线备份加密使用 Bouncy Castle bcprov-jdk18on 1.86，保留其上游发行包许可证。

Vue 的依赖由 `frontend/package-lock.json` 固定；前端依赖与装饰封面说明见 [前端 README](frontend/README.md)。

官方资料：[Spring Boot](https://docs.spring.io/spring-boot/)、[Spring Security](https://docs.spring.io/spring-security/reference/)、[H2](https://h2database.com/html/main.html)、[metadata-extractor](https://github.com/drewnoakes/metadata-extractor)。Java 版与先前 Python 版数据库不兼容，本版本提供明确的 H2→MySQL 只读副本迁移流程，但不会自动迁移任何真实历史。


## 片段与人生专题

正式 Vue 界面新增片段箱、跨章节人生专题和当时与现在对照。说明见 [功能与恢复流程](docs/memory-features.md)、[备份格式兼容性](docs/memory-backup-format.md) 和 [验证记录](docs/memory-feature-verification.md)。

## 安全设置、备份管理与文字草稿

生产界面的「整理」页集中放置安全和备份控制，不增加人生内容的顶层导航。会话列表只显示当前进程中的真实登录及活动时间，不把浏览器标识猜作某台设备；可确认退出所选会话或其他会话，服务端会真正使其失效。安全事件仅包含固定事件、结果和时间，不记录正文、照片、IP、浏览器标识、密码或 token。每账号最多显示最近 90 天、1,000 条，20 条一页；按使用时清理，没有后台清理任务。详见 [安全中心](docs/security-center.md)。

个人导出记录说明服务器完成了 ZIP 生成，不能证明浏览器已保存、异地备份成功或恢复演练通过。整站备份仍是可信管理员终端功能，普通用户 HTTP API 不提供全库快照或账号哈希；界面如实显示自动备份、异地副本和系统恢复验证尚未配置或验证。本次源码没有配置真实服务器、备份计划、云存储或密钥。

经历、片段、专题编辑器按账号提供文字草稿暂存、明确恢复和丢弃；照片、密码及认证字段不进入草稿。草稿到期后无法恢复，物理过期行在后续使用时清理，未启动周期清理任务。当前页未上传照片只在该页内存中，刷新会丢失照片选择。含照片的结果未确认提交无法在刷新后被当成纯文字重试；需核对原提交结果。旧版本、回收站、已转换片段会显示冲突，不静默覆盖正式记录。详见 [草稿协议与恢复边界](docs/server-drafts.md)。

完整逻辑快照升级为 v3，包含草稿的原始到期时间、最小安全事件和导出生成记录；不包含活动会话或任何 Cookie/CSRF token，恢复后需要重新登录。v1/v2 仍可恢复到当前空库，旧格式不会凭空生成新记录。详情见 [安全与恢复验证](docs/safety-recovery-verification.md)。

## 可选 S3 与 Nginx 基础设施

磁盘存储仍为默认；可选 S3 后端的配置、迁移边界、Nginx 加固和 Redis 接入条件，见 [基础设施说明](docs/infrastructure-s3.md)。不要在原库上直接切换存储后端。

## 性能优化

- 片段列表分两次读取片段和照片元数据，专题详情分两次读取专题和按顺序关联的经历。回收站中的经历仅保留不可用标记。
- 首页近期记录取三条。网页首页、时间轴目录、相册、回收站及经历候选列表使用 `view=cards` 读取最多 320 字符的正文摘要，搜索仍匹配全文。时间轴优先取当前页全文，再预读相邻页。编辑使用完整详情。珍藏单独提交版本和目标状态。
- 构建前端并安装 Playwright Chromium 后，运行 `node scripts/ui/album-smoke.cjs --long-timeline`。脚本只使用合成数据，在模拟详情延迟时检查目录能否先打开，再比较单次打开所读的未压缩 JSON 字节数和整页读取的字节数。此项不测实际网络时延。年度回望用一条 SQL 统计总数、珍藏数、阶段数和各类别数量。MySQL V8 迁移更新经历排序索引，增加最近感悟索引。对现有数据库升级前请先备份并预留索引构建空间。

- 已发布照片不可变；磁盘读取不再等待正在上传的文件，仍验证路径、长度与 SHA-256。上传和恢复仍串行校验磁盘容量，目录遍历改为流式，保留原配额和空间预留规则。
- 相册及片段列表使用低优先级缩略图；详情页首张提前读取，其余延迟加载，原图仍由用户主动打开。
- Redis 仅缓存年度统计项（年份列表、数量和分类统计），不保存照片、正文、会话或密码。数据库始终为权威数据源；TTL 两分钟；新增、修改、跨年、回收及恢复成功提交后使全部年度缓存失效。Redis 不可达时直接读取数据库。此缓存针对单应用实例，不支持多副本间失效同步。
- 默认无需 Redis。如需启用，私密 .env 文件中设置 JOURNAL_REDIS_ENABLED=true 和独立 JOURNAL_REDIS_PASSWORD，然后运行 `docker compose --profile cache up -d`；Redis 仅在内部数据库网络上可用，无持久化、无宿主端口。单实例开启即可，停用时设 JOURNAL_REDIS_ENABLED=false。
- Micrometer 记录 journal.review.cache（命中、未命中、读写失败）和 journal.photo.operation（上传、缩略图/原图读取耗时与结果）；Actuator 不对外开放。后续可通过受控的本地监控收集。
