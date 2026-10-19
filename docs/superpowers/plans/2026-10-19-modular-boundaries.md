# 简章模块化首批 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 在不改变现有 HTTP、CLI、数据或磁盘语义的前提下，建立可执行迁移护栏并拆开纯类型模型与媒体输入端口。

**Architecture:** Java 21/Spring Boot 独立模块化单体；按 archive、memory、drafts、media、recovery、security 功能组织，模块内部区分 domain、application、adapter。本批只落实 archive.domain 和 media.port，不创建无实现占位模块。frontend/backend 分支分别承载前端/后端变化。

**Tech Stack:** Java 21、现有 Spring Boot 4.1.1、JDBC、Flyway、MySQL；Vue 3/TypeScript/Vite 保持现有版本。

**Spec:** `../specs/2026-10-19-approved-migration-constraints.md`、仓库 `API.md`。原 Library DESIGN.md 本轮未读取，以下不声称逐字复现其内容。

## Global Constraints

- 仅 personal-journal；不部署、不合并 main、不改生产库；保留旧分支、Thymeleaf 入口及 demo/prod 隔离。
- API.md 是基线契约；44 个 /api 操作之外的 HTML、媒体/导出及 10 个 CLI 同样保留。
- 保留 owner 隔离、CSRF、X-Archive-Account、submission key 幂等、版本冲突、草稿转换原子性、未知写入结果只读核对。
- 保留原图磁盘字节、0700/0600、软链接拒绝、硬链接发布、quota/reserve、异常后 orphan 保留策略；不更改密码、格式、GC 或业务规则。
- 保留 snapshot v1–v4、H2/MySQL 既有迁移与导出恢复；新提交只进入 backend，前端编排留至 frontend 后续批次。

## Review Focus

- NTFS 不支持 POSIX 权限：基线失败须原样记录；不能通过放宽私人媒体权限使 Windows 变绿。
- 上传声明大小与实际流长度不同：仍在实际读取达到 8 MiB + 1 时拒绝，不能信任声明长度。
- 图片文件已发布而 DB 回滚/结果不明：已发布字节不能删除，仍可只读核对关联。
- 非本账号/已回收父记录的图片：返回 404，不能先读 bytes 再做归属检查。
- Reflection.createdAt：仍为 UTC 日期字符串；类型重命名不能改字段或日期格式。

## 已核对实现及全量后续路线

基线 backend `edd6a57`，frontend `e9fe3e8`，功能基线 `62c1b80`。GitHub tree 无 AGENTS.md 或 .agents/skills。当前 `Models.java` 为纯 record/标签函数；`PhotoStorage` 直接依赖 MultipartFile，`ArchiveService`/`MemoryService`/`DraftService` 同时持有 SQL 与用例；`ProductionApp.vue`、`production/state.ts` 是前端后续拆分入口。

本计划覆盖首批三项可独立 review 的代码提交。Task 1 和 Task 3 可在当前 Windows 验证；Task 2 的磁盘行为仍须 POSIX 环境。后续按以下顺序各写一份针对当时 HEAD 的短计划并推进，不把此路线当作已实现：

1. archive：从 ArchiveService 抽出 owner 强制入参的 JDBC 查询/写入适配器，保留事务边界和批量关联查询。
2. memory：片段/专题查询、转换用例；覆盖 conversion CAS、同 key 并发、trashed targets 和 owner。
3. drafts：schema/预算/revision/目标解析与 SQL 分离；保留 null/optional/未知字段语义。
4. export/recovery：DatabaseSnapshot、EncryptedSnapshot、ExportService、BackupService、Maintenance 按格式与存储端口拆分；以 v1–v4/失败恢复 CLI 全量门禁验证。
5. frontend 分支：从 ProductionApp.vue 与 production/state.ts 逐个提取提交/恢复编排；保留身份代次、失效窗口、submission key 和只读恢复。与对应 backend 组合真实联调。
6. 两分支组合回归、独立 review、必要修复后 draft PR；明确 MySQL/浏览器/CLI 未执行项，仍不发布。

## Task 1: HTTP/类型契约和纯模型边界

**Files:** Create `src/test/java/com/jianzhang/journal/ArchitectureBoundaryTest.java`, `ApiContractTest.java`, `src/test/resources/contracts/api-routes.json`, `src/main/java/com/jianzhang/journal/archive/domain/ArchiveModels.java`; modify `pom.xml`, `Models.java` 的全部直接消费者（以编译引用为范围）、`API.md` 实施状态。

**Interfaces:** Consumes `Models.Option/Count/Stage/Entry/Reflection/ReflectionPreview/Photo` 的现有字段及 `categoryLabel(String)`, `dateLabel(LocalDate,String)`；produces 同签名的 `ArchiveModels` 嵌套 records、静态常量和函数。HTTP JSON 名字、值及 Java 21 日期语义不变。

- [ ] 添加实际 Spring route inventory 测试，记录所有显式 HTTP method/path（排除隐式 HEAD/OPTIONS）并与 API.md 核对；添加现有 JSON projection/date-only/owner/CSRF/account-header 契约用例。测试生产请求与响应，不只验证文档文字。
- [ ] 添加架构断言：要求 ArchiveModels 位于 archive.domain；其传递依赖只能是 JDK/本模块纯 domain，不得依赖 Spring、JDBC、Web、存储适配器。使用固定版本 ArchUnit JUnit5（候选 1.4.1，先确认 Maven 可解析）。
- [ ] Run `mvn -B -ntp -Dtest=ArchitectureBoundaryTest,ApiContractTest test`；预期新边界测试因缺少 ArchiveModels 失败，现有契约先通过。若基线环境失败，分别记录，不能当作预期 RED。
- [ ] 将纯 Models 原样搬入 ArchiveModels，更新编译引用并删除旧定义；不移动带 Web/Jackson 注解的 Forms/MemoryModels 请求类。修正 imports，不增加兼容代理层。
- [ ] Run 新测试及 `mvn -B -ntp test`，保留全量通过/失败/跳过计数；NTFS 媒体失败与 MySQL 未配置跳过单列。序列化 projection 必须全部通过。
- [ ] 审核 `git diff --check`，只暂存本任务文件，commit `refactor: isolate archive models behind contract tests`；记录真实 SHA 和结果。

## Task 2: 不依赖 Spring 的流式媒体输入端口

**Files:** Create `src/main/java/com/jianzhang/journal/media/port/PhotoUpload.java`, `media/adapter/web/MultipartPhotoUpload.java`, `src/test/java/com/jianzhang/journal/PhotoUploadBoundaryTest.java`; move `PhotoStorage.java` 至 `media/port/PhotoStorage.java`; modify `DiskPhotoStorage.java`, `PhotoSanitizer.java`, `PhotoAssets.java`、所有 PhotoStorage/上传调用点与对应现有测试，扩展 ArchitectureBoundaryTest。

**Interfaces:** `PhotoUpload { long size(); InputStream openStream() throws IOException; }`；`PhotoStorage.store(PhotoUpload): Asset`，其余 Asset/read/restore/isEmpty/root 签名保持。`MultipartPhotoUpload(MultipartFile)` 只转发 getSize/getInputStream，不缓存、不提前解码。sanitizer 的 byte[]/Path 内部输入使用同一端口。

- [ ] 先添加 failing tests：port 不引用 Spring；PhotoSanitizer 收到少报长度的实际流在 8 MiB + 1 被拒绝；打开流抛 IOException 的错误映射与旧版一致；multipart 适配器传递真实流与声明长度。流端口/sanitizer 可在 Windows 验证，磁盘发布测试另须 POSIX。现有 DiskPhotoStorageTest 保留 original bytes/hash、缩略图、restore、失败不删已发布对象断言。
- [ ] Run `mvn -B -ntp -Dtest=ArchitectureBoundaryTest,PhotoUploadBoundaryTest test`；预期 PhotoUpload/新签名缺失导致 RED；固定该结果后实现端口和适配器。
- [ ] 搬移存储 port 并更新引用，替换 sanitizer 的 MultipartFile 内部 shim；DiskPhotoStorage 的写盘/权限/容量/发布/清理算法逐行保持，不改媒体校验规则。
- [ ] Run targeted media tests、全量 Maven、`node --test src/test/js/*.test.cjs`；POSIX 媒体验证必须在已授权可用的 Linux 本地环境补跑，不能标成 Windows 已通过。没有 Linux 环境则媒体批次保持验证未完成。
- [ ] 核对 API.md 方法/path/字段无变化，仅更新迁移状态及验证证据；独立 reviewer 检查原图/DB 不确定结果与权限链路，修复重要问题后全量回归。
- [ ] commit `refactor: decouple media uploads from web types`；记录 SHA。保留本地分支，计划审阅/完成后的远端写入再按授权进行，PR 如需创建须 draft。

## Task 3: frontend 分支的无状态 HTTP transport 边界

**Files:** 在 `frontend` worktree Create `frontend/src/services/httpTransport.ts`, `frontend/tests/httpTransport.test.ts`, `.gitattributes`；modify `frontend/src/services/api.ts` 的底层 fetch 调用。前端代码不得提交至 backend。

**Interfaces:** `requestResponse(fetcher: typeof fetch, path: string, options: RequestInit): Promise<Response>`；克隆 headers，缺省 Accept=application/json，强制 credentials=same-origin/cache=no-store/redirect=error，再调用 fetcher 一次。只转发 Response/原始网络拒绝；ApiClient 保留原有 ApiError 映射、CSRF/account epochs、HTTP 403/401 失效顺序、JSON/ZIP 解码和业务接口。

- [ ] 先添加 failing transport tests：默认同源/缓存/重定向选项，保留显式 Accept，multipart 不新增 Content-Type，网络拒绝只调用一次，非 2xx Response 原样交回 ApiClient；再用既有 api/productionAuthWindows/productionWrites 用例固定身份变化和未知结果行为。
- [ ] Run `node --experimental-strip-types --test tests/httpTransport.test.ts`（cwd frontend），预期新模块缺失导致 RED；抽出原底层请求参数构造，不提取或重写账号状态机。
- [ ] 用 `.gitattributes` 仅对源码/测试文本声明 LF，保证依赖源码解析的测试使用 Git 原字节；不改测试断言。既有 tracked 文件 blob 必须保持，防止 272 个纯行尾伪修改进入提交。
- [ ] Run 新测试和 `npm run check`；预期全部前端测试、typecheck、prod/demo builds 通过。本任务不依赖 POSIX/数据库，不以 mock UI 截图代替联调；与现有 Java 本地 HTTP 的登录/只读请求联调列为后续验收，未跑就不宣称完成。
- [ ] 独立检查 transport 的错误处理位置未漂移，commit `refactor: isolate same-origin HTTP transport`，记录 frontend SHA；无 API 契约变化。

## 已完成的基线准备与自审

仅 untracked 计划/spec 文档有新增；全部 tracked 源码与原 Git blob 一致，无迁移代码或提交。便携 Node 24.10.0 已校验，Java 21/Maven 可运行。完整旧 Java 基线 344 项：139 pass、17 failures、102 errors、86 skipped；Windows POSIX 权限限制及首次未构建前端导致 ProductionBundleTest 失败已分别定位。构建后仅重跑 ProductionBundleTest 为 1/1；原始总数保持，不拼成“全量已通过”。原前端 107/125 通过，18 个失败与 CRLF 源码解析相关；从 Git blob 精确恢复 LF 后，仅复测六个受影响文件，92/92 通过。prod/demo builds 均通过，未重新跑无关全量基线。

自审结论：Task 1→Task 2 无共享类型冲突，Task 3 独立；覆盖授权首批不变量，完整 archive/memory/drafts/recovery 路线仍明确未实施。原 DESIGN.md 正式传输已尝试，但官方 helper 在 Windows 缺少 os.setxattr、未生成目标文件；本计划继续以授权摘要和 API.md 为依据，不绕过元数据保障或声称已读原文。

## Completion gate

三项均应有 RED→GREEN 证据、契约无漂移、有效环境回归和独立 review。MySQL 8.4/Docker/Linux 或真实浏览器未跑通时逐项写明；不能因为单测或 H2 通过就宣称可上线。简章本身不引入 Redis。推荐 inline 执行，以每项提交和测试为边界，整批结束后单独 reviewer；不再询问 Java/Vue/数据库方向。
