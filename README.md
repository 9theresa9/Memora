# 简章 · 我的人生档案

一个真正的 Java 网站，围绕「人生阶段 → 经历 → 当时的感受 → 后来的感悟」展开。纸张与深蓝的安静界面，适配手机与电脑。它不是某段关系的专用日记，也不会替你编写人生。

本仓库包含 Java 21 / Spring Boot 私人档案基线，以及 `frontend/` 中独立运行的 Vue 3 + TypeScript + Vite 前端演示。Java 网站运行不需要 Python、Node、Redis、邮件服务或外部 AI API；Vue 演示的开发与构建需要 Node.js 24+。源码和可运行 JAR 不等于已经上线；仓库没有预置真实账号、日记或照片。

## 当前进度：Java 基线与 Vue 演示

- `src/`：现有 Spring MVC / Thymeleaf 网站，具备登录、私人持久化、照片、导出与备份能力。下面的 JAR、Docker、部署与安全说明均针对这一基线，运行方式没有改变。
- `frontend/`：已完成的浅蓝色相册式 Vue 界面演示，包括首页、章节、经历阅读与编辑、追加感悟、搜索、年度回望和人生时间轴。时间轴保留日、月、年和未知日期精度。运行、构建、测试与限制见 [前端 README](frontend/README.md)。
- Vue 目前仅使用明确标注的虚构示例和浏览器内存；刷新会丢弃临时修改。它没有接入 Java API、登录、持久化、私人照片、回收站或导出/备份，不能用来保存真实档案。
- Vue → Spring REST 生产适配器仍待实施与验收；[迁移设计](docs/superpowers/specs/2026-10-08-vue-spring-migration-design.md)处于审阅阶段。此次源码整合没有修改 Java 业务、认证、数据库，也没有把 Vue 打包进 JAR 或切换网站入口。

这两部分目前分开构建与运行。仓库的 Java CI 验证现有网站；Vue CI 仅验证前端单元测试、类型检查与静态构建，不代表真实前后端已经联调或部署。

## 能做什么

- 自己命名人生阶段，可记录大致起止年份，或标记仍在继续
- 每个阶段写经历，也可先记下尚未归入阶段的日常
- 分开保存事件正文与当时的感受；阶段或经历均能追加带日期的新感悟，旧感悟保留
- 工作、成长、旅行、人与关系、日常、重要转折六种经历类别；可补充地点、心情、标签与珍藏标记
- 日期可精确到日、月、年，也可以完全不确定；旧回忆无需编造具体日期
- 搜索正文、感受、标题、标签和地点；按年份、类别、阶段、珍藏筛选，完整列表每页 20 条
- 每段经历最多 6 张 JPEG/PNG 照片，每张 8 MiB、2000 万像素以内。自动应用拍摄方向（含镜像），重新编码并去掉定位等元数据
- 经历回收站与恢复；年度回望仅展示中性数量，不推断情绪或心理状态
- 私人 ZIP 内容导出；本地完整数据库备份和恢复

阶段详情展示最早的 20 段经历，有完整列表入口，超过时会明确提示。人生阶段目前可编辑但不能删除/归档；已保存的感悟目前只能追加，不能编辑/删除。照片移除会直接删除该照片，移除前界面会确认。经历放入回收站会连同照片、感悟一起保留，恢复经历后可再查看。

## 技术与隐私边界

Java 21、Spring Boot 4.1.1、Spring MVC、Thymeleaf、Spring Security、JDBC、Flyway 和 H2 文件数据库。照片保存在数据库中，避免文本与上传文件在备份时不一致。只运行一个实例，不要让两个进程或多个副本同时打开同一数据库，也不要把 H2 文件放到网络文件系统。

没有公开注册、默认密码、第三方统计、远程字体、社交分享或公开媒体目录。正文按纯文本转义。每条记录、感悟、照片和导出均按登录账号校验归属；修改需要 POST 和 CSRF。密码使用 BCrypt；登录按账号与来源地址限速（8 次 / 15 分钟，成功登录清除相关计数；计数在进程内，重启会清空）。默认安全 Cookie、HttpOnly、SameSite=Lax、30 分钟会话、CSP，以及私人页面和照片 no-store。

这不是端到端加密系统，数据库也未做应用层静态加密。拥有服务器文件权限的人可能读取内容；请使用可信主机、严格目录权限、HTTPS、受控备份和主机磁盘加密。没有把「需登录」宣传为绝对保密。服务、内容导出与备份均不自动发送到第三方。

## 最快运行：JAR

构建需要 JDK 21 和 Maven 3.9+；运行仅需要 Java 21。也可从此仓库 GitHub Actions 的 Java website verification 下载 personal-journal-java21 构建产物，里面是同名 JAR。

```sh
mvn -B -ntp verify
```

产物：target/personal-journal-2.0.0.jar。先在自己的可信终端创建唯一账号，密码会隐藏输入，不要放在命令行参数、环境变量或聊天里：

```sh
umask 077
export JOURNAL_DATA_DIR="$HOME/.local/share/jianzhang"
mkdir -p "$JOURNAL_DATA_DIR"
chmod 700 "$JOURNAL_DATA_DIR"
java -jar target/personal-journal-2.0.0.jar --journal.command=create-owner
```

账号名 3–80 位字母、数字、点、下划线或短横线；密码至少 14 个字符且最多 72 个 UTF-8 字节。无交互终端、已有账号或不符合要求时会拒绝创建。账号初始化与密码重置都必须在网站停止时运行。

本机体验：

```sh
java -Xms64m -Xmx512m -jar target/personal-journal-2.0.0.jar --spring.profiles.active=dev
```

浏览器打开 http://127.0.0.1:8080 。dev 仅允许绑定回环地址；它放宽 Cookie Secure 以便本机 HTTP 测试，不能用于公网。生产默认 Secure Cookie，若在非 dev 模式显式关闭会拒绝启动。**公网必须先配置 HTTPS。** 不要因为 HTTP 登录无法保持会话就关闭生产安全 Cookie。

主要配置：

| 环境变量 | 默认值 | 用途 |
| --- | --- | --- |
| JOURNAL_DATA_DIR | ./data | 持久数据目录；请用绝对路径 |
| JOURNAL_BIND | 127.0.0.1 | JAR 默认只监听本机；Docker 内使用 0.0.0.0 |
| PORT | 8080 | HTTP 端口 |
| JOURNAL_SECURE | true | 生产保持 true |

数据库首次启动自动迁移，文件名 journal.mv.db；日志、数据库、ZIP 和临时文件已排除出 Git 与 Docker 构建上下文。不要手工提交自定义目录里的真实数据。

## 部署到已有 Linux / Debian 服务器

不需要购买指定云服务。已有主机只要可以运行 Java 21 和 HTTPS 反向代理即可。建议给 JVM 预留至少 1 GiB 总内存，照片处理会增加峰值；小内存主机应先实测，不能仅凭空载启动认为足够。应用为个人低并发设计，尚未做大规模压力测试。

1. 从可信软件源安装 Java 21。建立专用系统账号 jianzhang，将 JAR 放在 /opt/jianzhang/app.jar，数据目录 /var/lib/jianzhang 仅该账号可读写，权限 0700。不要以 root 长期运行应用。
2. 停止服务，以该账号在交互终端执行 create-owner。为 JOURNAL_DATA_DIR 指定同一个目录。
3. 按实际路径审阅 deploy/jianzhang.service，再安装并启动 systemd 服务。模板默认仅监听 127.0.0.1:8080，重启自动恢复，数据不随 JAR 更新消失。
4. 为自己的真实域名配置 HTTPS，参考 deploy/nginx.conf.example。替换占位域名与证书路径；不要直接照搬占位地址。HTTP 跳转 HTTPS，上游仅回环访问，请求限制 50 MiB。Nginx 不直接映射任何数据库/照片目录。
5. 先验证本机 /healthz 返回 ok，再通过自己的 HTTPS 地址验证登录、创建阶段/经历/感悟、照片、导出、退出和重启持久性。/healthz 只返回无敏感内容的就绪标记。

域名、备案、证书、主机权限和备份存储要根据自己的服务器确定。已有业务同机部署时，先检查端口、资源和反向代理配置，不要覆盖其它网站。

## Docker（可选）

```sh
docker compose build
docker compose run --rm web --journal.command=create-owner
docker compose up -d
```

create-owner 需要交互终端；不要加 -T。Compose 仅将端口发布在 127.0.0.1:8080，数据在 journal-data 命名卷里，容器以 UID/GID 10001 运行。通过主机 HTTPS 反向代理访问。生产 Cookie 保持安全；直接访问 HTTP 不是上线验收。不要执行 docker compose down -v，除非明确要删除整个数据卷且已验证备份。

镜像为多阶段构建，构建时运行测试。Docker 构建是否已实际执行见 docs/verification.md，不能把文件存在视为已部署。

## 导出、备份与恢复

### 内容导出

登录后的「整理与备份」可以下载 ZIP：包含当前账号的阶段、经历、感悟、照片，以及回收站内容；JSON 保留结构化字段，Markdown 便于阅读。逐条流式写入 ZIP，照片通过数据库流读取，不先将整个档案装入内存。导出不包含密码哈希，不依赖客户端 JavaScript。

内容导出不是整站恢复包。目前没有自动导入功能。请将 ZIP 保存在私人位置，分享前检查其中的照片和文字。

### 完整数据库备份（Linux / POSIX 文件系统）

完整备份包含账号密码哈希、所有文字与照片。先停止网站，用同版本 JAR 在同一数据目录运行：

```sh
umask 077
export JOURNAL_DATA_DIR=/var/lib/jianzhang
java -jar /opt/jianzhang/app.jar --journal.command=backup \
  --journal.backup-path=/var/lib/jianzhang/backups/jianzhang-2026-10-08.zip
```

示例日期只是文件名，请自己换成当前日期或唯一名称。备份拒绝覆盖已有文件；先在 0700 私有临时目录内预建 0600 文件，完成后通过同一文件系统硬链接原子发布。文件系统不支持 POSIX 权限或硬链接时会失败，不会降级生成公开可读的备份。断电留下的临时目录仍是私人目录；下次维护时可核查清理。H2 的 BACKUP TO 生成一致快照。不要直接复制正在写入的 journal.mv.db。

Docker 备份：先 docker compose stop web，再 docker compose run --rm web --journal.command=backup --journal.backup-path=/data/backups/唯一文件名.zip。文件在持久卷里，请另行安全复制到不同设备，不能把同一块磁盘上的副本当作灾难恢复。

### 恢复

1. 只使用自己可信、完整的备份；不解压陌生 ZIP。停止网站，记录当前应用版本、数据目录与运行账号。
2. 另存现有完整数据目录，保留一个可回退副本；不要覆盖唯一副本。建立新的私有目录（0700）。
3. H2 备份 ZIP 包含 journal.mv.db。将其恢复到新目录，并设为运行账号所有、0600。只把预期数据库文件放回去，别覆盖 JAR、系统配置或任意路径。
4. 使用备份对应版本的 JAR，令 JOURNAL_DATA_DIR 指向新目录后启动。确认登录、阶段数量、经历、感悟、照片和回收站均正确，再考虑清理旧副本。
5. 证书、服务配置与源代码不在数据库备份里，需要单独保存。升级前做完整备份；不要把较新 H2 文件直接交给较旧版本读取。

自动化测试验证了账号、阶段、感悟、照片的备份与还原，也验证了已有数据的 Flyway 迁移。

## 忘记密码

没有邮箱恢复链接和后门密码。拥有主机管理权限时，停止网站，在可信交互终端使用相同数据目录：

```sh
export JOURNAL_DATA_DIR=/var/lib/jianzhang
java -jar /opt/jianzhang/app.jar --journal.command=reset-password
```

输入已有账号和两次新密码；不会显示密码，也不会创建新账号。完成后重新启动网站。旧会话随原进程结束失效。Docker 使用 docker compose stop web 后执行 docker compose run --rm web --journal.command=reset-password。

## 开发、测试和已知边界

```sh
mvn -B -ntp verify
```

测试使用内存/临时文件数据库和明确的合成账号，不使用真实人生信息。覆盖完整阶段—经历—感悟链路、跨账号隔离、CSRF、认证、限速、安全启动参数、HTML 转义、重复提交、并发重试、过期编辑草稿、筛选分页、照片校验/EXIF 方向/元数据移除、私人媒体、ZIP 和数据库备份恢复。详细结果与未验证项见 docs/verification.md。

界面保留原生链接与表单，使用系统字体、可见键盘焦点和至少 44px 的主要操作目标。轻微按压反馈与页面淡入均遵循系统「减少动态效果」偏好，不需要动画库；关闭 JavaScript 后，主体内容和服务器表单仍可使用。动效与可读性说明见 [docs/motion-design.md](docs/motion-design.md)。额外的前端行为测试可用 Node 运行 `node --test src/test/js/*.test.cjs`，CI 已包含此步骤；网站运行和 Maven 构建无需 Node。

- 人生阶段不能删除/归档，感悟不能编辑/删除；需要修正时可追加说明
- 没有全文搜索引擎、自动导入、照片裁剪、视频、WebP/HEIC、账号管理或多人协作
- 图片最大 2000 万像素，超大手机原图需要先缩小；重新编码会改变原文件并可能降低画质，原图应另行保存
- 标签是自由文本，不会自动理解人物、阶段或感情关系
- 搜索、列表与阶段按已保存信息展示，不自动回忆、不做情绪分析或催打卡
- 会话与登录限速状态在内存中；重启需重新登录，限速计数重置。反向代理默认不信任传入 X-Forwarded-For，多人同代理可能共享 IP 限额；个人站足够，扩容需重新设计
- 当前没有云同步或自动备份计划，备份应由服务器管理员另行安排并定期验证恢复

## 开源依赖

本项目 MIT（见 LICENSE）。Spring、Thymeleaf、Flyway 和 metadata-extractor 采用 Apache-2.0；H2 使用其 EPL/MPL 双许可证，具体以上游发行包许可证为准。运行时与容器镜像保留各自许可证。Spring Boot 管理依赖版本，metadata-extractor 固定 2.21.0。

独立 Vue 演示的依赖由 `frontend/package-lock.json` 固定；前端依赖与装饰封面说明见 [前端 README](frontend/README.md)。

官方资料：[Spring Boot](https://docs.spring.io/spring-boot/)、[Spring Security](https://docs.spring.io/spring-security/reference/)、[H2](https://h2database.com/html/main.html)、[metadata-extractor](https://github.com/drewnoakes/metadata-extractor)。Java 版与先前 Python 版数据库不兼容，本版本没有自动迁移真实历史的步骤。
