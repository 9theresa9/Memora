# 简章 API、HTML 表单与管理员 CLI 契约

2026-10-19 backend overview separation: seven read queries now use archive.port.ArchiveOverviewQueries and JDBC adapter; existing44API contracts/behavior unchanged. H2 bounded38/38, post-fixture H2/date4/4, actual MySQL overview/list/expected-account17/17 pass. Broader MySQL92run remains67pass6fail10error9skip before correcting two test-only FK fixtures; Windows photo/POSIX failures remain explicit. The earlier9restore skips were subsequently executed with fresh isolated restore schemas:9total3fail6error0skip, all blocked by existing POSIX requirements; restore-schema setup is now resolved. Independent review0openfindings. See docs/migration/2026-10-19-archive-overview-verification.md.

版本基线：`9theresa9/personal-journal` / `62c1b800cc337848cf93fe9ac136a749ca9c7ebf`。核对日期：2026-10-17 UTC。本文从当前 Java 21 / Spring Boot 实现与测试提取；不是新后端的已完成声明。

## A. 实施与 review 状态

- 当前后端已经是 Java；整体设计和实施计划已于 2026-10-19 获批。以下接口均为**基线已实现、模块化迁移分批进行**。
- Vue 生产界面位于 `/app/`；Thymeleaf 旧界面位于 `/`，仍是有效回退入口；演示构建独立且不访问私有 API。
- 前端和后端使用英文分支 `frontend` 与 `backend` 独立 review，接口源码基线为 `62c1b80`。首批将原 `Models` 原样迁入 `archive.domain.ArchiveModels`；44 个显式 API method/path 的实际 Spring 注册表、HTTP JSON/日期投影、owner/CSRF/账号头围栏已有契约测试。领域依赖由 JDK `jdeps` 检查；本批不改变下述 HTTP/HTML/CLI 契约，archive SQL、媒体、草稿和恢复拆分尚未完成。
- 前端首批已将无状态请求选项构造提取为 `httpTransport.requestResponse`，保留 ApiClient 的 CSRF/账号代次、错误映射和未知结果处理；同源、no-store、redirect:error 及 multipart 契约不变。新增真实 loopback HTTP 重定向拒绝测试；216 项前端测试及 prod/demo 构建通过，真实浏览器组合联调尚未完成。
- 后端结构性提交必须原样兼容以下 path/method、字段、认证围栏和错误状态；前端提取状态机也不能更改未知结果恢复语义。若必须改契约，先增量兼容，再独立前端提交，最后组合验证；不把前后端未配对状态叫可上线。
- 本文没有承诺新增注册、阶段删除、感悟编辑、永久清理、云同步或自动备份接口。

2026-10-19 media boundary: PhotoStorage and PhotoUpload now live in media.port; Spring multipart adaptation is confined to media.adapter.web. HTTP/HTML/CLI contracts and private disk publication rules are unchanged. Targeted Java tests: 19/19; full regression: 352 total, 147 pass, 16 failures, 103 errors, 86 MySQL skipped. POSIX disk, real MySQL and combined browser validation remain pending. See docs/migration/2026-10-19-media-port-verification.md.

Architecture review follow-up: archive.domain now rejects java.sql and javax.sql, with permanent compiled JDBC regression fixtures; targeted contract/architecture tests 6/6 pass. No API behavior changes. See docs/migration/2026-10-19-architecture-review-fix.md.

2026-10-19 archive read boundary: the original stage/entry SQL and row mapping now live in archive.adapter.jdbc.JdbcArchiveReadRepository behind archive.port.ArchiveReadRepository. ArchiveService retains validation, missing-item errors and all existing writes/transactions. Real H2/application/API/architecture/list-query regressions pass25/25, including the unchanged44 API operations and query bounds. This does not complete archive mutations, associations/reflections/review queries, memory, drafts or recovery modularization; real MySQL/POSIX/combined-browser gates remain pending. See docs/migration/2026-10-19-archive-read-verification.md.

## B. 通用 HTTP 契约

### B1. Origin、认证与头

- 所有业务请求同源，浏览器 `credentials: same-origin`；生产 transport 使用 `cache: no-store`、`redirect: error`。没有 Bearer token 或 CORS 跨站调用协议。
- 服务器会话默认 Cookie 名 `JSESSIONID`，HttpOnly、Secure、SameSite=Lax、30 分钟超时。仅明确 loopback dev profile 可关闭 Secure。后续两个项目如共 host/path，必须统一变更 Cookie 配置、logout 删除逻辑和测试，不能只改单处。
- `/api/csrf`、登录页、健康检查和 app 静态 shell 可匿名；读取 shell 不代表已经授权私人数据。
- 私有资源身份来自认证 Principal；请求中的 `owner` 不能选择账号。阶段/经历/感悟/片段/专题/草稿/图片/导出都按账号隔离；外账号 ID 通常返回 404。
- 所有变更请求需 Spring CSRF。先 GET `/api/csrf` 取得 `token` 和 `headerName`，把返回头名与 token 加到 POST；登录成功、退出后应重新取 token。旧 HTML 表单使用 CSRF hidden input。
- 所有 `/api/**` POST 和请求 JSON 的 `/logout` 另需 `X-Archive-Account: <已确认的username>`。这是账号切换前置条件，不替代认证/owner 校验。`/login` 不需要该头。
- API 返回 `Content-Type: application/json`；图片是实际 JPEG/PNG；导出是 ZIP。`/login`、`/logout` 设置 `Accept: application/json` 才使用 JSON/204 语义，否则走 HTML 重定向。
- 私有响应和媒体有 `Cache-Control: no-store`；媒体另有 `X-Content-Type-Options: nosniff`。
- 时间：业务 `occurredOn` 是 ISO `YYYY-MM-DD` 或 null。草稿/片段/专题/会话/安全事件时间为 UTC ISO instant；**Reflection.createdAt 与 ReflectionPreview.createdAt 当前仅为 UTC 日期字符串 `YYYY-MM-DD`**，不可擅改成完整 instant。
- 字符串长度约束按 Java 字符串/Bean Validation 口径；密码另有 UTF-8 字节限制。文档中的“最大字符数”不保证按用户可见 grapheme 计算。

证据：`SecurityConfiguration.java:28–65,90–137`，`ApiSupport.java:16–37`，`application.properties`，`frontend/src/services/api.ts:151–245,336–393`，`DatabaseTime.java:9–16`。

### B2. 统一错误与客户端错误区别

服务器业务 JSON 错误基本结构：

```json
{"message":"可展示的安全说明","fields":{"field":"字段问题"}}
```

`fields` 仅字段校验失败时出现。当前大多数错误没有稳定业务 `code`；只有以下预期账号护栏明确返回：

- HTTP 400：`{"message":"...","code":"EXPECTED_ACCOUNT_REQUIRED"}`。
- HTTP 401：`{"message":"...","code":"SESSION_CHANGED"}`。

| HTTP | 含义/注意 |
|---|---|
| 200 | 当前创建/更新/查询成功，创建并不返回201 |
| 204 | 指定无内容操作成功（见接口表） |
| 302/3xx | HTML 登录/退出/表单成功重定向；API JSON客户端不得把登录HTML当业务成功 |
| 400 | 参数、枚举、日期、UUID key、字段、缺version/expected account等无效 |
| 401 | 未登录、过期、用户名密码错误或账号切换 |
| 403 | CSRF无效或访问禁止；CSRF先于expected-account执行，不能保证此时返回账号错误code |
| 404 | 不存在或不属于当前账号；有效媒体的父记录/关联已回收/移除也不可直接读 |
| 409 | 陈旧version、草稿revision/身份/不可变attempt冲突、容量50份、转换/状态冲突 |
| 410 | 草稿过七天保留期 |
| 413 | multipart总体/单文件容器限制，或草稿 envelope >1200000 bytes |
| 429 | 登录/草稿保存频率；登录附 `Retry-After: 900`，草稿不保证该头 |
| 503 | 照片空间、权限、文件损坏或安全读写失败 |
| 500 | 其他服务端异常，返回通用消息，不暴露堆栈 |

Spring 对未知method/media type等可返回405/415等协议错误；`ErrorAdvice`保留 ErrorResponse 状态。网络传输失败在前端表示 ApiError.status=0；非JSON/损坏响应为前端502。这些不是已收到的后端HTTP承诺，也不证明写入未发生。

证据：`ErrorAdvice.java:17–55`；`ArchiveProblem.java`；`SecurityConfiguration.java:90–137`；`frontend/src/services/api.ts:135–149,364–393`。

### B3. 幂等、版本和不确定结果

- 新建阶段/经历/片段/专题需 `submissionKey`：最长36，规范小写UUID；同owner、同资源表key再次创建复用已有ID，不创建第二条。API一般返回当前详情；新建经历同key重试若原记录已进回收站，返回详情步骤会404，仍不会另建。片段保存返回详情允许包含回收对象。
- 这不是请求正文 hash 校验协议：服务器并不对所有重复key比较payload。客户端必须将同一个key绑定不可变的原尝试，不能拿同key重发后来改过的正文假定服务器接受了变化。
- 更新已存在对象必须显式提供当前 `version >=0`，成功后版本递增。API遗漏version不会默认为0更新；明确null也不合法。
- 追加感悟也需稳定submissionKey，append-only；没有编辑/删除感悟接口。
- 回收/恢复、照片移除/恢复需父对象version。回收对象已处于所请求状态时当前实现可直接返回；照片重复操作不保证同样幂等，可能404/409，先读取状态。
- 片段转换用source version+conversion submissionKey；source已经转换时返回原convertedEntryId对应结果，不重复创建。
- 超时/断网/5xx不能等同失败。保留原attempt并读取当前对象/草稿target。照片移除恢复、已有章节保存的未知结果或409，下一次动作应只读核对；只有用户明确选择新版本/内容后另一次写入。
- 保存含照片的未知结果在刷新后丢失File对象时，不得降格为纯文字重试；照片暂不进服务器草稿。
- version/revision是Java long；前端以JS number表示，极大值未设计新精度协议。不要自行转换成字符串作为“统一格式”。

证据：`ArchiveService.java:84–145`、`MemoryService.java:57–116,160–200`、`DraftService.java:47–85`、`frontend/src/production/state.ts:121–207`。

## C. 公共响应模型

以下 `[]` 表示数组，`?` 表示可null/可省略的说明，不是实际字段名；未特别说明的字段由当前record返回。

### C1. 核心模型

```text
Stage {
  id:string, title:string, summary:string,
  startYear:int|null, endYear:int|null, ongoing:boolean,
  version:long, experienceCount:long, reflectionCount:long
}
Entry {
  id:string, stageId:string|null, stageTitle:string|null,
  title:string, body:string, feelings:string,
  occurredOn:date|null, precision:DatePrecision, category:Category,
  mood:string, place:string, tags:string, highlight:boolean,
  version:long, deleted:boolean, dateLabel:string, categoryLabel:string
}
Photo { id:string }
Reflection { id:string, body:string, createdAt:date }
ReflectionPreview { body:string, createdAt:date, targetTitle:string, targetPath:string }
Count { label:string, count:long }
EntryDetail { entry:Entry, photos:Photo[], reflections:Reflection[], removedPhotos:Photo[] }
StageDetail { stage:Stage, entries:Entry[], reflections:Reflection[] }
EntryPage { items:EntryDetail[], page:int, hasNext:boolean }
Home { stages:Stage[], recentEntries:Entry[], latestReflection:ReflectionPreview|null }
Review { year:int, years:int[], total:long, highlights:long, stageCount:long,
         categoryCounts:Count[], entries:Entry[] }
```

DatePrecision：`DAY|MONTH|YEAR|UNKNOWN`。Category：`WORK|GROWTH|TRAVEL|RELATIONSHIPS|DAILY|MILESTONE`。Photo只含关联ID，不含公开URL/asset path；由调用位置选择 `/media/{id}` 或 `/api/fragments/photos/{id}`。

StageDetail.entries是最早最多20条有效经历，不是全量集合。Home.recentEntries最多3条。Review.entries最多20条当年珍藏经历；total等是统计，不是该数组长度。EntryPage没有total count，也没有客户端可传pageSize。

### C2. 片段和专题

```text
Fragment { id:string, body:string, occurredOn:date|null, precision:DatePrecision,
  version:long, deleted:boolean, convertedEntryId:string|null,
  convertedEntryUnavailable:boolean, dateLabel:string,
  createdAt:instant, updatedAt:instant }
FragmentDetail { fragment:Fragment, photos:Photo[], removedPhotos:Photo[] }
Topic { id:string, title:string, description:string, version:long,
  entryCount:long, createdAt:instant, updatedAt:instant }
TopicEntry { entryId:string, unavailable:boolean, entry?:Entry }
TopicDetail { topic:Topic, entries:TopicEntry[] }
```

不可用专题引用的entry字段省略，不返回别人的内容。convertedEntryUnavailable表示已转换经历不再可用（如在回收站），不代表可重新转换。

### C3. 草稿

```text
DraftTarget { status:NEW|CURRENT|STALE|DELETED|CONVERTED|MISSING|SUBMITTED,
              currentVersion:long|null, currentId:string|null }
DraftSummary { id:string, kind:entry|fragment|topic, revision:long,
  targetId:string|null, targetVersion:long|null, submissionKey:string,
  createdAt:instant, updatedAt:instant, expiresAt:instant, target:DraftTarget }
DraftDetail { 同Summary全部字段，另有form:object, attempt:object|null }
```

target是查询时提示，最终写入API仍再次校验version与owner。章节和感悟不在服务器草稿kind枚举。

### C4. 安全与导出

```text
SecuritySession { handle:string, current:boolean, createdAt:instant, lastSeenAt:instant }
SecuritySessions { items:SecuritySession[], processLocal:true }
SessionRevocation { revoked:int, loggedOut:boolean }
SecurityEvent { type:LOGIN|LOGIN_THROTTLED|LOGOUT|SESSION_REVOKED|
  OTHER_SESSIONS_REVOKED|EXPORT_GENERATED, result:SUCCESS|FAILURE, occurredAt:instant }
SecurityEventPage { items:SecurityEvent[], page:int, hasNext:boolean,
                    retentionDays:90, maxEvents:1000 }
ExportGeneration { id:string, kind:OWNER_CONTENT_EXPORT,
                   result:GENERATED, generatedAt:instant, bytes:long }
ExportHistory { items:ExportGeneration[], page:int, hasNext:boolean }
```

出处：`Models.java`，`ApiController.java:23–30`，`MemoryModels.java:13–21`，`DraftModels.java:8–12`，`SecurityCenterSessions.java:18–20`，`SecurityEvents.java:14–18`，`BackupService.java:17–18`。

## D. 会话与只读聚合接口

| 方法/路径 | 请求 | 成功 | 权限/重要行为 |
|---|---|---|---|
| GET `/healthz` | 无 | 200 text `ok` | public，仅进程liveness，非DB readiness |
| GET `/api/csrf` | 无 | 200 `{token:string,headerName:string}` | public；当前默认headerName为X-CSRF-TOKEN，客户端应读返回值 |
| POST `/login` | application/x-www-form-urlencoded：username、password；CSRF | Accept JSON：200 `{username}`；HTML：重定向 `/` | username trim，账号匹配区分大小写；错误401，限流429 |
| POST `/logout` | CSRF；Accept JSON时加X-Archive-Account | JSON 204；HTML重定向 `/login?logout` | session失效，删JSESSIONID；不能跨账号误登出 |
| GET `/api/session` | 无 | 200 `{username}` | authenticated |
| GET `/api/home` | 无 | Home | 本人；不返回回收经历的最新感悟 |
| GET `/api/review` | 可选year，1..9999 | Review | 缺year用服务器LocalDate.now年份；years降序，选年若无记录也加入 |

登录账号创建规则不是login JSON schema：离线创建才要求账号3–80位 `[a-zA-Z0-9_.-]`、密码14字符至72UTF-8字节。登录只能验证已存在账户，没有注册API。

证据：`JournalController.java:22–23`，`ApiController.java:32–40,115–130`，`SecurityConfiguration.java:34–58,113–137`。

## E. 阶段接口

### E1. 读取

- GET `/api/stages` →200 Stage[]。全部本人阶段，按起始年份（未知最后）和创建时间排序，无分页。
- GET `/api/stages/{id}` →200 StageDetail；外账号/不存在404。

### E2. 新建/更新

- POST `/api/stages` →200 StageDetail。
- POST `/api/stages/{id}` →200 StageDetail。
- Content-Type：application/json。

| 字段 | 必选/默认 | 约束 |
|---|---|---|
| title | 必选 | 非空白，<=80 |
| summary | 可选，默认空 | <=10000；null最终规范为空 |
| startYear | 可选null | 1..9999 |
| endYear | 可选null | 1..9999；与start同有时不能早于start |
| ongoing | 可选false | true时保存endYear=null；当前先校验年份顺序再清endYear |
| version | 更新必选 | long>=0；创建不依赖它 |
| submissionKey | 创建必选 | 规范UUID，<=36；编辑无需用它做新建幂等 |

成功新建version=0，更新+1；不能删除/归档阶段。重复创建key返回同一阶段。遗漏更新version400，陈旧409。

### E3. 追加感悟

POST `/api/stages/{id}/reflections`，application/json：

- body：必选，非空白，<=50000。
- submissionKey：必选，规范UUID，<=36。

→200 StageDetail。阶段必须本人；append-only；重复key不再插入。不存在感悟更新/删除接口。

证据：`ApiController.java:42–43,64–70,82–87`；`ApiSupport.java:63–70`；`Forms.java:7–29`；`ArchiveService.java:84–90,115–120`。

## F. 经历与图片接口

### F1. 列表与详情

GET `/api/entries` →200 EntryPage。参数：

| 参数 | 默认 | 约束/语义 |
|---|---|---|
| q | 空 | 非空白时<=200；全空白视无搜索。对标题/正文/感受/标签/地点做不区分大小写包含匹配；%/_作为字面量转义 |
| year | 无 | 1..9999；按occurredOn年过滤，UNKNOWN不命中 |
| category | 空 | Category枚举或空 |
| stageId | 空 | 若提供必须本人阶段，否则404 |
| highlight | false | true仅珍藏 |
| trash | false | false只有效，true只回收；不是include-all |
| page | 0 | 输入绑定int；服务端夹到0..100000；固定20条 |

排序：已知发生日期倒序、创建时间倒序、id；未知日期最后。读取21条确定hasNext，但只展开前20条关联。普通有数据页当前3次SQL，空页1次，stageId权限检查另加1次；重构不得回退N+1。

GET `/api/entries/{id}?trash=false` →EntryDetail。此处trash=true表示允许读取回收或有效记录，与列表trash=true“只列回收”不同。不存在/外账号404。普通有效读取不含回收对象。

### F2. 新建/更新

POST `/api/entries`、POST `/api/entries/{id}`；multipart/form-data。每个文件part名称均为 `files`，由浏览器生成boundary。→200 EntryDetail。

| 字段 | 必选/默认 | 约束/语义 |
|---|---|---|
| stageId | 可选空 | <=36；空表示未归阶段；非空需本人阶段 |
| title | 可选空 | <=120；空白规范为“未命名的经历”；旧HTML UI会要求标题但API允许空 |
| body | 必选 | 非空白，<=100000 |
| feelings | 可选空 | <=30000 |
| occurredOn | 日期条件必选 | ISO完整日期；precision=UNKNOWN时存null；其他须1..9999有效日期 |
| precision | 默认DAY | DAY/MONTH/YEAR/UNKNOWN；MONTH归一月首、YEAR归一年首 |
| category | 默认DAILY | Category枚举 |
| mood | 可选空 | <=60 |
| place | 可选空 | <=160 |
| tags | 可选空 | <=300，自由文本，不是结构化数组 |
| highlight | 默认false | boolean |
| version | 更新必选 | long>=0 |
| submissionKey | 创建必选 | 规范UUID<=36 |
| files | 可选重复part | 每个<=8MiB；真实JPEG/PNG；<=20MP、边<=10000；加现有有效关联总数<=6 |

上传新增照片，不替换现有；移除使用单独接口。请求最大50MB、part数上限30。服务端图片检验可能返回400；容器超过multipart限额返回413。任何失败不得默默丢弃本页文字/照片选择；文件已发布而DB失败可能留私有孤立文件，不意味着业务记录保存成功。

### F3. 感悟、回收和恢复

- POST `/api/entries/{id}/reflections`：JSON `{body,submissionKey}`，约束同阶段感悟 →200 EntryDetail。
- POST `/api/entries/{id}/trash`：JSON `{version:long>=0}` →204。
- POST `/api/entries/{id}/restore`：同上 →204。
- 后两者保留正文/感悟/图片；没有永久删除API。应在之后GET确认当前version。相同目标状态可能返回204而不增加version，不能依赖每次请求一定+1。

### F4. 图片关联操作与下载

- POST `/api/entries/{id}/photos/{photoId}/remove`：JSON `{version}` →204。
- POST `/api/entries/{id}/photos/{photoId}/restore`：JSON `{version}` →204。
- version是父Entry版本，非Photo版本。父需有效，关联需属于父；恢复后最多6张。成功父version+1。remove只隐藏关联，原片留存并继续占配额。
- GET `/media/{photoId}?thumbnail=false` →200 JPEG/PNG bytes；thumbnail=true返回最大边480px预览，否则精确上传原片/旧BLOB。`Content-Disposition: inline; filename=photo.jpg|photo.png`。
- GET按本人、有效父、有效关联校验；已移除Photo虽然出现在removedPhotos数组，仍不能直接下载；恢复后可读。数据缺失/长度或hash不符503。
- 原片保留EXIF（可能含位置），缩略图去元数据。不得将磁盘目录暴露静态URL或新增裸assetId下载绕过关联权限。

证据：`ApiController.java:45–62,72–80,88–113`；`ArchiveService.java:31–63,92–145`；`JournalController.java:62`；`PhotoAssets.java:19–23`；`DiskPhotoStorage.java:28–109`。

## G. 片段和专题接口

### G1. 片段读取/保存

- GET `/api/fragments?trash=false` →200 FragmentDetail[]，当前全量、无分页；trash=false只有效，true只回收；按createdAt倒序、id。
- GET `/api/fragments/{id}?trash=false` →FragmentDetail；trash=true是允许包括回收对象。
- POST `/api/fragments`、POST `/api/fragments/{id}`：multipart/form-data →200 FragmentDetail。

| 字段 | 必选/默认 | 约束 |
|---|---|---|
| body | 必选 | 非空白<=10000 |
| occurredOn | 可选null | 非UNKNOWN时需有效1..9999日期 |
| precision | 默认UNKNOWN | DatePrecision枚举 |
| version | 更新必选 | long>=0 |
| submissionKey | 创建必选 | 规范UUID<=36 |
| files | 可选 | 同经历照片边界，每片段最多6有效图 |

已回收或已转换片段不能编辑，陈旧version409。原片段即使已转换仍可读取其内容。

### G2. 转换为经历

POST `/api/fragments/{id}/convert`，application/json →200 **FragmentDetail**（不是EntryDetail；新经历ID在fragment.convertedEntryId）。

| 字段 | 必选 | 约束 |
|---|---|---|
| version | 是 | source version>=0 |
| submissionKey | 是 | 规范UUID<=36；转换key命名空间独立 |
| stageId | 是 | 非空<=36，本人阶段 |
| title | 否 | <=120；空转“未命名的经历” |
| feelings | 否 | <=30000 |

用原片段的body/date/precision创建经历，默认category=DAILY等；有效照片关联复制/共享原asset；移除照片不变有效。源片段保留，写converted_entry_id/conversion_key并version+1。原子事务失败则不留下半个经历。已转换source的重复转换返回既有结果（前提请求基本校验/阶段归属有效）；不会重写原转换结果。并发编辑/回收冲突409。

### G3. 片段回收与图片

- POST `/api/fragments/{id}/trash`、POST `/api/fragments/{id}/restore`：JSON `{version}` →204。
- POST `/api/fragments/{id}/photos/{photoId}/remove`、POST `/api/fragments/{id}/photos/{photoId}/restore`：JSON `{version}` →204。父需未回收且未转换；版本/6张约束同上。
- GET `/api/fragments/photos/{photoId}?thumbnail=false` →JPEG/PNG bytes。权限/哈希/no-store与经历媒体一致，但该接口未配置经历媒体的Content-Disposition固定文件名。

### G4. 专题

- GET `/api/topics` →200 Topic[]，当前全量，按updatedAt倒序、id。
- GET `/api/topics/{id}` →200 TopicDetail，entries严格按position_index原顺序；最多200。
- POST `/api/topics`、`/api/topics/{id}`：application/json →200 TopicDetail。

| 字段 | 必选/默认 | 约束 |
|---|---|---|
| title | 必选 | 非空白<=120，保存trim |
| description | 可选null/空 | <=10000，null规范空 |
| entryIds | 必选 | 数组0..200；每项非空<=36、本人经历、不得重复；顺序有意义 |
| version | 更新必选 | >=0 |
| submissionKey | 创建必选 | 规范UUID<=36 |

更新可保留既有回收经历引用，响应标unavailable；不能新增引用回收经历。foreign/missing404，陈旧version409；更新引用的顺序/删除/增加同事务。专题不能删除，无专题回收接口。

证据：`MemoryController.java:18–65`；`MemoryModels.java:23–53`；`MemoryService.java:35–196`。

## H. 服务器文字草稿接口

### H1. 读取、保存、恢复、丢弃

| 方法/路径 | 请求 | 成功/含义 |
|---|---|---|
| GET `/api/drafts` | 无 | 200 DraftSummary[]，最多50，未过期，updatedAt倒序、id |
| GET `/api/drafts/{uuid}` | 无 | 200 DraftDetail；过期410/外账号404 |
| POST `/api/drafts/{uuid}` | application/json，DraftWrite | 200 DraftDetail；创建revision从0到1，更新+1 |
| POST `/api/drafts/{uuid}/recover` | JSON `{revision:long>=0}` | 200 DraftDetail；只读取用于放回编辑器，不保存正式记录 |
| POST `/api/drafts/{uuid}/discard` | JSON `{revision:long>=0}` | 204；删文字并保留无内容tombstone防迟到重建 |

路径id必须规范UUID。全部POST依然CSRF+expected-account，recover虽不写正式对象也不例外。

### H2. DraftWrite严格schema

```text
{
 kind: "entry" | "fragment" | "topic",
 revision: nonnegative long,
 targetId: UUID | null,       // 可省略；新建目标为null
 targetVersion: long | null, // 与targetId成对存在，非null时>=0
 submissionKey: UUID,
 form: typed object,
 attempt: null | {
   submissionKey: UUID, targetId: UUID|null, targetVersion: long|null,
   form: typed object, uncertain: boolean, hadFiles: boolean
 }
}
```

- 根kind/revision/submissionKey/form必须可解析；attempt可省略/null。target id/version必须同为null或同有值。
- attempt的key/target/version必须与草稿身份相同；unknown字段、重复JSON key、尾部JSON值、错类型拒绝400。整个HTTP body和规范存储payload均不得超过1200000 bytes。
- form允许不完整值以便保存尚未通过业务验证的草稿；但只允许以下类型与字段。表内字符串字段可缺省；不可随意增加owner、password、token或files。

| kind | form字段 | 类型/上限 |
|---|---|---|
| entry | stageId | string<=36或null，非空需规范UUID |
| entry | title/body/feelings | string<=120/100000/30000 |
| entry | occurredOn/date/precision | occurredOn string<=10或null；date/precision string<=10 |
| entry | category/mood/place/tags | string<=20/60/160/300 |
| entry | highlight | boolean |
| fragment | body | string<=10000 |
| fragment | occurredOn/date/precision | 与entry同类型上限 |
| topic | title/description | string<=120/10000 |
| topic | entryIds | <=200个唯一规范UUID数组 |

form日期/枚举在草稿保存阶段不要求等同正式记录合法性；正式保存仍完整校验。新加入的阶段/经历引用必须属于当前owner，旧草稿已存在引用可以保留以解释后来变动。

### H3. revision/限流/未知提交语义

- 创建草稿request.revision=0；保存返回revision=1。更新需当前revision；完全相同的上次更新重试（request revision=current-1且form/attempt相同）返回当前内容，不二次递增。
- 草稿kind/targetId/targetVersion/submissionKey在同draft ID中不可换；否则409。需要新身份时明确discard后使用新draft ID。
- uncertain attempt一旦保存，不能变更原form/hadFiles或把uncertain改回false，不能直接移除；必须先确认结果或明确丢弃。uncertain=false的attempt也不允许在原attempt仍存在时改写form/hadFiles，但允许清除；新attempt必须遵守同一草稿身份约束。
- 最多50份草稿；每账号每60秒最多60次成功写额度；新保存将expiresAt延长为7天。过期更新/恢复410。
- discard和过期清理生成7天tombstone，阻止迟到初始POST复活文字；当前没有后台定时物理清理。
- NEW：新目标尚未找到submissionKey；SUBMITTED：该新建key已有正式记录。CURRENT/STALE按targetVersion比较。DELETED/CONVERTED/MISSING用于显式提示，不能直接恢复后覆盖。
- 服务器草稿不保存照片字节，hadFiles只是恢复安全提示。章节/感悟草稿不在本API范围。

证据：`DraftController.java:16–41`；`DraftPayload.java:13–105`；`DraftService.java:16–17,27–89,100–155`；`DraftModels.java`。

## I. 安全中心与导出管理

### I1. 会话和固定事件

- GET `/api/security/sessions` →200 SecuritySessions。只列当前进程本人真实活动会话；handle是24随机bytes的URL-safe base64，不是sessionId/设备ID。
- POST `/api/security/sessions/{handle}/revoke` →200 SessionRevocation。无业务body要求，前端发送JSON `{}`；CSRF/account仍必需。外账号/不存在handle404。撤销当前会话loggedOut=true，安全context清空。
- POST `/api/security/sessions/revoke-others` →200 SessionRevocation。当前会话保留，revoked是实际撤销数。
- GET `/api/security/events?page=0` →SecurityEventPage。固定20条，查询21条决定hasNext；输入page绑定int后夹到0..50（50通常空页），不是400拒绝。最近90天最多1000条，读取时可触发过期清理。
- 固定event枚举见C4。不含正文、照片、IP、浏览器指纹、密码、token。未知登录名不创建用户或可读安全历史。

### I2. 内容导出与状态

POST `/api/export`，无需业务body，CSRF/account；200 application/zip，`Content-Disposition: attachment; filename=jianzhang-archive.zip`。

- ZIP manifest格式`jianzhang-life-archive`，当前完整schema导出version=4。
- 内容：stages、entries、reflections、photos、fragments、fragment_photos、topics、topic_entries、当前本人未过期draft form；包括回收/移除内容及原片EXIF。
- 不含账户hash/活动会话/认证信息/草稿attempt或submissionKey。内容ZIP无自动导入接口，不能做整站恢复。
- 在一致读事务下生成；完成输出且关闭后记录生成。流中途中断不一定还能以JSON错误替代已经发出的ZIP，应视为未确认完整下载，不记为可靠备份。

GET `/api/backups/status` →200：

```json
{
  "systemBackup":{"status":"UNCONFIGURED","verification":"UNVERIFIED","scheduled":false,"offsite":false},
  "contentExport":{"kind":"OWNER_CONTENT_EXPORT","includesCredentials":false,"restorable":false}
}
```

这是代码当前明确边界，不是实时检查外部备份服务。GET `/api/backups/history?page=0` →ExportHistory；page必须0..49，超出400；20条/页、90天最多1000条；只证明服务器生成，不能证明浏览器保存、异地复制或恢复成功。当前没有HTTP整库备份/恢复/口令加密/账号hash下载接口。

证据：`SecurityCenterController.java:17–38`；`SecurityCenterSessions.java:22–109`；`SecurityEvents.java:38–62`；`BackupController.java:12–19`；`BackupService.java:19–45`；`ExportService.java:31–68`。

## J. Thymeleaf HTML 回退接口（与JSON API分开）

HTML入口由`JournalController`提供；认证失败通常重定向 `/login`。成功变更通常302 redirect，失败渲染原表单/错误页并设置对应status。除login/healthz外均认证。POST用CSRF，但不要求`X-Archive-Account`（除Accept JSON的logout特殊路径）。不要给这些路径强行套JSON协议。

### J1. GET 页面

| 路径 | 参数/用途 |
|---|---|
| `/login` | 公开登录页；error/logout query仅展示提示 |
| `/` | 本人阶段/最近经历/最新感悟首页 |
| `/stages/new` | 新阶段表单，生成submissionKey |
| `/stages/{id}/edit` | 现阶段表单，携version |
| `/stages/{id}` | 阶段详情、前20经历、感悟 |
| `/entries` | q/year/category/stageId/highlight/page，语义同API有效列表 |
| `/trash` | 相同筛选，语义为回收列表 |
| `/entries/new` | 可选stageId须本人；表单日期默认服务器今天 |
| `/entries/{id}/edit` | 有效经历编辑表单 |
| `/entries/{id}` | 有效经历、照片、感悟 |
| `/entries/{id}/trash` | 回收确认页面，GET本身不删除 |
| `/review` | 可选year，1..9999 |
| `/settings` | 整理与内容导出说明 |

### J2. POST 表单

| 路径 | 内容/字段 | 成功重定向 |
|---|---|---|
| `/stages`、`/stages/{id}` | URL form，Stage字段、version/key hidden、CSRF | `/stages/{savedId}` |
| `/entries`、`/entries/{id}` | multipart，Entry字段、files、version/key hidden、CSRF | `/entries/{savedId}` |
| `/stages/{id}/reflections` | body、submissionKey、CSRF | `/stages/{id}` |
| `/entries/{id}/reflections` | body、submissionKey、CSRF | `/entries/{id}` |
| `/entries/{id}/trash` | version、CSRF | `/entries` |
| `/entries/{id}/restore` | version、CSRF | `/entries/{id}` |
| `/entries/{id}/photos/{photoId}/remove` | version、CSRF | `/entries/{id}` |
| `/entries/{id}/photos/{photoId}/restore` | version、CSRF | `/entries/{id}` |
| `/export` | CSRF | 200 ZIP；非重定向 |
| `/logout` | CSRF | `/login?logout` |

表单验证长度/业务规则与对应服务相同，但旧`Forms`有自动生成key和默认version=0；HTTP API用显式provided标记避免遗漏值变成新请求。重构必须保留API更严格的条件，不能让web表单默认值渗透到JSON API。

旧HTML经历编辑保存失败可保留文本，已选照片需重新选择；它不等价于Vue所有服务器草稿/跨tab隐私体验。片段/专题/安全中心的主要生产交互通过Vue+API，不能虚构对应旧HTML表单接口。

图片仍用GET `/media/{id}`；该路径是媒体，不是HTML页面。完整入口证据：`JournalController.java:21–66`、templates。

## K. SPA与静态资源边界

- GET `/app` →redirect `/app/`。
- 以下GET返回同一生产app index shell：`/app/`、`/app/timeline`、`/app/entries`、`/app/write`、`/app/trash`、`/app/review`、`/app/settings`、`/app/fragments`、`/app/topics`、`/app/topics/{id}`、`/app/compare`、`/app/chapters/new`、`/app/chapters/{id}`、`/app/chapters/{id}/edit`、`/app/entries/{id}`。
- 上述路径id限定`[a-zA-Z0-9-]+`只是shell匹配，不是业务数据授权。前端同时支持`#/...`导航，hash不发到服务器。
- `/app/assets/**`等真实构建资源由静态资源机制提供；未知页面/缺失asset不能任意fallback为index。`/error`是框架错误处理，不是稳定业务JSON接口。
- `/journal.css`、`/journal.js`、`/home.css`及其内容hash版、`/sky-cover.jpg`、`/favicon.svg`等可匿名的通用样式/装饰资源不含私人用户内容。生产照片目录没有静态route。
- 没有Service Worker离线同步/浏览器持久化私人档案协议。演示dist-demo不可打包成生产fallback。

证据：`SpaController.java:8–14`；`SecurityConfiguration.java:33,59–61`；`frontend/src/production/state.ts:parseRoute`；`frontend/vite.config.ts`。

## L. 管理员CLI（不是HTTP API）

运行方式为Java JAR参数`--journal.command=<command>`，触发NON_WEB模式；数据库配置和照片目录来自部署环境。以下操作由可信服务器管理员在停止写入、明确目标和备份保护后执行。文档仅说明现有接口，不授权对生产运行。

| command | 参数/输入 | 默认行为/结果 | 边界 |
|---|---|---|---|
| `create-owner` | 交互username、password、confirmation | 空users表创建单owner，BCrypt12 | 必须真实交互终端；不接受明文密码CLI/env；账号3–80，密码>=14字符且<=72UTF8bytes |
| `reset-password` | 交互已有username和两次新密码 | 更新现有hash | 不创建新账户；先停网站，重启使旧内存会话失效 |
| `backup` | `--journal.backup-path=<新.zip>` | 当前v4/非H2走portable完整快照 | 目标不能存在；历史H2旧schema才可能物理H2 ZIP；含hash和私人照片 |
| `portable-backup` | 同上 | 版本化完整逻辑快照 | v1–v4固定格式；当前完整schema发v4；验证完成才发布 |
| `restore` | `--journal.restore-path=<可信.zip>`；可选`--journal.restore-apply=true` | 默认dry-run，只验证 | DB和照片目录必须空；apply才导入；拒绝覆盖；失败可能保留文件需新目标 |
| `backup-encrypted` | `--journal.backup-path=<新.jzb>`；交互口令两遍 | 生成并认证加密快照 | 口令14–1024字符；AES256GCM/PBKDF2；不写口令到HTTP/args/env |
| `verify-encrypted` | `--journal.restore-path=<.jzb>`；交互口令 | 完整认证+结构验证，无恢复数据写入 | 不代表恢复演练成功 |
| `restore-encrypted` | restore-path；可选restore-apply；交互口令 | 默认认证后dry-run | 完整GCM认证后才解析/恢复；空DB+空目录 |
| `photo-inventory` | 当前DB/PHOTO_DIR配置 | 输出assetRows/originalFiles/thumbnailFiles/unreferencedFiles/stagingFiles | 只读计数，不移动/删除；拒绝symlink |
| `photo-migrate` | `--journal.photo-migration-mode=verify|to-files|to-blobs`，默认verify；可选`--journal.photo-migration-apply=true` | 默认dry-run读取验证 | apply必须另有`--journal.offline-confirm=true`；每照片独立事务；保留原来源；不恢复旧图相机字节 |

通用限制：POSIX私有文件系统；新文件0600/临时目录0700；已存在目标绝不覆盖。snapshot最大20GiB，每表最多1000000行；v1/v2/v3不可变旧布局仍可恢复当前空目标；不含MySQL grants/服务器配置/证书/binlog，须另外保护。V7文件照片不能只用DB物理备份声称完整保护。

没有CLI自动计划/异地传输/永久清理命令。`scripts/stability`是测试工具，不是上述应用CLI、生产负载器或72小时认证器。

证据：`JournalApplication.java:9–14`；`Maintenance.java:20–96`；`DatabaseSnapshot.java:20–126`；`EncryptedSnapshot.java:20–138`；`PhotoMigration.java:17–60`。

## M. 契约验证与迁移门禁

以下均验证本页既有源码基线，并非结构重构后的验收：

- **2026-10-17独立本地验证**：离线Maven从全新target重新编译35个主源码、49个测试源码；Java共344项，其中258项实际执行通过、86项MySQL条件用例跳过，0失败/错误。通过的258项包含真实随机端口HTTP+H2测试1项、MockMvc/服务+H2测试120项、本地H2/文件测试107项、其他单元/源码断言30项；这些不能全部称为真实HTTP测试。
- 前端211项、旧JS18项、Python辅助工具49项通过；前端类型检查、生产与演示构建及生产bundle隔离检查通过。另运行真实JAR+临时H2的HTTP/JVM重启smoke与真实交互加密CLI，后者12个检查通过。均使用合成账号/临时数据，没有访问生产或真实账号。
- **本地未完成项**：未配置MySQL测试库，环境无Docker/数据库服务端；真实MySQL未运行。Chromium在页面断言前受执行器权限阻断，批准升级路径也未能启动，浏览器标记blocked。离线clean插件缺缓存，已通过隔离旧target后全新编译排除旧class影响。
- **独立历史CI证据**：同源码SHA的2026-10-09 [Java CI运行38005186502](https://github.com/9theresa9/personal-journal/actions/runs/38005186502)，作者核对job `114072223610`日志记录347项Java测试，其中89项真实MySQL，0失败/错误/跳过，并记录真实MySQL/H2 HTTP重启、交互加密CLI与Chromium照片/章节恢复通过。这是历史CI证据，不代表本地浏览器/MySQL通过，不能套用到重构新SHA。
- 本地344/86与CI347/89差3项：`MySqlEntryListQueryTest`整类跳过时其参数化方法记1项；启用MySQL后展开4个输入，加上5个普通测试由6变9。该差异不是源码或旧class差异。

可复现命令、执行分类和日志索引见随附《两项目既有基线验证》（`java-refactor-baseline.md`）；重构后需在新SHA重新执行全部门禁。

本次源码路由终核覆盖88个显式HTTP方法/路径组合：44个`/api`操作、16个SPA shell/redirect、26个`JournalController`非`/api`入口（含健康检查、媒体与导出）、2个Security登录/登出操作。10个管理员CLI命令另列；静态assets、框架错误页与自动HEAD/OPTIONS不计为业务API。已逐类比对文档，没有发现缺失方法/路径。

核心合同测试位置：

- `ApiIntegrationTest`、`ExpectedAccountTest`、`ApiUploadLimitTest`：auth、csrf、account、CRUD字段和状态。
- `MemoryApiTest`、`MemoryAtomicityTest`：片段转换/专题与事务。
- `DraftApiTest`：严格payload、revision、恢复、迟到与配额。
- `SecurityCenterTest`、`BackupManagementTest`：会话撤销/固定事件/导出声明。
- `PhotoRecoveryTest`、`PhotoBackupTest`、`DiskPhotoStorageTest`：原片/关联/备份。
- `EntryListQueryTest`：响应与查询预算；对应MySql套件覆盖真实方言。
- `scripts/http-smoke.py`：跨路由、登录、写入、导出、恢复、JVM重启。
- `scripts/encrypted-cli-smoke.py`：真实交互CLI。
- `scripts/ui/photo-real-smoke.cjs`：真实浏览器，包括已提交响应丢失后先读核对。
- `frontend/tests/api.test.ts`、`memoryApi.test.ts`、`safetyApi.test.ts`、`serverDrafts.test.ts`及生产状态/写入/章节恢复测试。

重构后每个接口必须保持本页语义，或在本文明确注明“旧/新版本、兼容窗口、前端消费提交、迁移状态”，不得以新增目录视为迁移完成。接口清单需与所有Controller路由/安全链/CLI switch再核对一次，新增字段必须同步备份/恢复schema和测试。
