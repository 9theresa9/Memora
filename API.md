# 简章 API 与管理员 CLI 契约

[分支流程](docs/branches.md) · [Spring 路由清单](contracts/api-routes.json) · [跨端合成样例](contracts/photo-roundtrip.json)

## A. 适用范围

公共 HTTP 契约以此文件及 [路由清单](contracts/api-routes.json) 为准。核对基线为 develop `35808e3`。下列接入状态描述代码范围，部署以实际服务版本为准。

### A1. 给 Theresa 的三端同步清单

[可执行的合成请求与响应](contracts/mobile-sync.json) 包含以下六组示例。移动端使用与 Vue 相同的 HTTPS 服务。所有读取沿用同一账号的 Cookie 和 `Accept: application/json`，禁止在请求中指定其他账号，切换账号时清除原账号的内存结果、选择与阅读位置。

| 能力 | 开发版本及接入方式 | 旧服务与旧客户端 |
|---|---|---|
| 往年今日 | `35808e3` 已有。`GET /api/home` 的 `anniversaries: Shortcut[]` 按服务器日历匹配同月同日，仅往年、精确到日、未删除，最多三条。2 月 29 日只匹配闰日。 | 字段缺失时隐藏该区。不要根据精确到月的占位日推算。 |
| 日期与关键词 | `35808e3` 已有。`GET /api/suggestions?q=海边&day=2024-03-01` 返回至多五条 `Shortcut`，不是分页。q 去首尾空白，最长 200 个 UTF-16 单元，匹配标题、正文、感受、标签或地点，% 与 _ 按字面匹配。day 仅匹配精确日期。两项为交集，均空返回 []，按经历日期、创建时间倒序及 id 排序。 | 旧服务无此路由时保留原经历搜索。客户端按请求顺序和账号丢弃过期响应。 |
| 年度书页 | `35808e3` 已有。`GET /api/review?year=2024&include=folio` 返回原 Review 顶层字段及 `details: EntryDetail[]`，当年最近六段，再补最多三段未重复珍藏。按经历 id 合并，空年为 []。 | 无 details 时用原年度概要和 `GET /api/entries?year=2024&page=0`。完整年份仍需分页。 |
| 照片容量 | `35808e3` 已有。`GET /api/backups/status` 的 `photoBytes: long` 是本人经历和片段按照片关联累计的字节数，包含原图、已记录的缩略图、回收及已移除关联，旧内联照片按原字节大小计。共享原件可能按多条关联计入。 | 缺失显示未知，0 表示已统计且为零。该值不表示磁盘余量、去重占用或备份成功。 |
| 摘要卡片 | 本轮新增。`GET /api/home?view=cards` 仅缩减 recentEntries，`GET /api/entries?view=cards` 缩减经历与关联，详见 F1。 | 默认仍返回完整数据。只用于只读列表，保留详情、时间轴和编辑的完整读取。旧服务忽略此参数仍可展示。 |
| 单独珍藏 | 本轮新增。`POST /api/entries/{id}/highlight`。请求体 `{version:long>=0,highlight:boolean}`，均必填。成功 200 返回 `{id:string,version:long,highlight:boolean}`，版本加一。 | 现有完整编辑接口仍可用。新客户端须在服务支持后启用。不得把卡片摘要回写正文。 |

`Shortcut.date` 是 ISO 日期或 null，未知日期的关键词命中可为 null。原始时间精度以详情为准。客户端应忽略未知响应字段，允许旧服务缺少新增字段。原生 iOS `02d38d4`、Android `295a197` 的网络层仍使用原 home、分页、review 与 backup 读取方式，未发现对上述扩展的直接消费。需要在各自分支接入并验收。

写入前以 `/api/session` 确认当前账号，用 `GET /api/csrf` 返回的头名与 token，另带 `X-Archive-Account`、`Content-Type: application/json`。以下错误处理沿用 B 节。

- 400 表示字段、日期、年份或版本不合法，缺账号头为 `EXPECTED_ACCOUNT_REQUIRED`。401 需重新验证会话，`SESSION_CHANGED` 时立即撤下旧内容。403 需核对权限和 CSRF，不跨账号重放。
- 404 表示经历不存在、属于他人或已回收，不能仅凭 404 判定服务版本。409 表示版本冲突，先读取最新详情后让用户确认。写入超时同样先核对最新状态，禁止自动反转珍藏标记。

- Java 21 接口服务、Vue、SwiftUI 与 Android Compose 客户端各自实现传输和本地模型。
- 共享 JSON 是语言无关的测试输入与预期，不包含生产账号、照片或凭据。遇到不兼容变更时，先明确兼容窗口和字段迁移，再分别验证消费者。
- 没有公开注册、阶段删除、感悟编辑或永久清理接口。管理员 CLI 不作为普通账户能力。

## B. 通用 HTTP 契约

### B1. Origin、认证与头

- 所有业务请求同源，浏览器 `credentials: same-origin`；生产 transport 使用 `cache: no-store`、`redirect: error`。没有 Bearer token 或 CORS 跨站调用协议。
- 服务器会话默认 Cookie 名 `JSESSIONID`，HttpOnly、Secure、SameSite=Lax、30 分钟超时。仅明确 loopback dev profile 可关闭 Secure。后续两个项目如共 host/path，必须统一变更 Cookie 配置、logout 删除逻辑和测试，不能只改单处。
- `/api/csrf`、登录页、健康检查和 app 静态 shell 可匿名；读取 shell 不代表已经授权私人数据。
- 私有资源身份来自认证 Principal；请求中的 `owner` 不能选择账号。阶段/经历/感悟/片段/专题/草稿/图片/导出都按账号隔离；外账号 ID 通常返回 404。
- 所有变更请求需 Spring CSRF。先 GET `/api/csrf` 取得 `token` 和 `headerName`，把返回头名与 token 加到 POST；登录成功、退出后应重新取 token。
- 所有 `/api/**` POST 和请求 JSON 的 `/logout` 另需 `X-Archive-Account: <已确认的username>`。这是账号切换前置条件，不替代认证/owner 校验。`/login` 不需要该头。
- API 返回 `Content-Type: application/json`；图片按 F4 返回实际媒体类型；导出是 ZIP。`/login`、`/logout` 设置 `Accept: application/json` 才使用 JSON/204 语义，否则走 HTML 重定向。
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
| 302/3xx | 浏览器登录或退出重定向；API JSON客户端不得把登录HTML当业务成功 |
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
Shortcut { id:string, title:string, date:date|null }
Home { stages:Stage[], recentEntries:Entry[], latestReflection:ReflectionPreview|null, anniversaries:Shortcut[] }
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
| POST `/login` | application/x-www-form-urlencoded：username、password；CSRF | Accept JSON：200 `{username}`；HTML：重定向 `/app/` | username trim，账号匹配区分大小写；错误401，限流429 |
| POST `/logout` | CSRF；Accept JSON时加X-Archive-Account | JSON 204；HTML重定向 `/login?logout` | session失效，删JSESSIONID；不能跨账号误登出 |
| GET `/api/session` | 无 | 200 `{username}` | authenticated |
| GET `/api/home` | 可选 view=cards | Home | 往年今日按服务器日期取最多 3 条精确到日的本人经历，排除回收站 |
| GET `/api/suggestions` | 可选 q（最多 200 字）、day（YYYY-MM-DD） | Shortcut[] | 两项均空时返回空数组，组合查询按日期降序最多 5 条，排除回收站和其他账号 |
| GET `/api/review` | 可选 year（1..9999）及 include=folio | Review，folio 额外返回 details:EntryDetail[]（最近 6 条及最多 3 条其他珍藏） | 缺year用服务器LocalDate.now年份；years降序，选年若无记录也加入 |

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

GET `/api/home` 和 GET `/api/entries` 可选 `view=cards`。此模式仅供列表渲染，经历正文最多取前 320 个字符，感受、心情、地点与标签返回空串，感悟和已移除照片列表返回空数组。搜索和分页仍按完整记录执行。回收站不返回照片。详情与编辑须另取完整经历。省略该参数保持原响应。

POST `/api/entries/{id}/highlight` 接受 JSON `{"version":0,"highlight":true}`。仅更新本人未删除经历的珍藏状态、版本及更新时间，成功返回 `{id, version, highlight}`。版本不一致返回 409，找不到记录返回 404。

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
| title | 可选空 | <=120；空白规范为“未命名的经历” |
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
| files | 可选重复part | 每个<=8MiB；真实 JPEG、PNG 或支持的静态 HEIC/HEIF（需服务端解码器）；<=20MP、边<=10000；加现有有效关联总数<=6 |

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
- GET `/media/{photoId}?thumbnail=false&download=false`。两个布尔参数均默认 false。原片按实际类型返回 JPEG、PNG、HEIC 或 HEIF 字节，旧 BLOB 返回历史存储字节。缩略图只供显示。JPEG/PNG 预览长边最多 480px，受支持 HEIC/HEIF 的预览为 JPEG，长边最多 1600px。无法使用配置的 HEIF 解码器时，相关上传可能返回 503。
- `download=true` 或响应本身是 HEIC/HEIF 时采用 attachment，其余为 inline。文件名为 photo 加响应类型对应的 .jpg、.png、.heic 或 .heif 扩展名。下载参数不切换原片与缩略图。
- GET按本人、有效父、有效关联校验；已移除Photo虽然出现在removedPhotos数组，仍不能直接下载；恢复后可读。数据缺失/长度或hash不符503。
- 原片保留EXIF（可能含位置），缩略图去元数据。不得将磁盘目录暴露静态URL或新增裸assetId下载绕过关联权限。

证据：`ApiController.java:45–62,72–80,88–113`；`ArchiveService.java:31–63,92–145`；`JournalController.java:62`；`PhotoAssets.java:19–23`；`DiskPhotoStorage.java:28–109`。

## G. 片段和专题接口

### G0. 拾忆增量契约（基线 develop d77b9df）

三端共用以下可选扩展，原 G1、G2 不变。需登录，仅读写 Principal 本人数据。沿用 Cookie、CSRF 和账号请求头，禁止共享缓存、记录摘要或向第三方发送正文。401 重新验证，403 检查 CSRF 和账号，400 检查参数，404 检查所属章节，409 核对已有记录。旧服务对新读取路由返回 404 时可用 G1 全量读取，并按 G1、G2 逐项收录。写入响应不明时保留原键重试，不能换键重建。

- GET `/api/fragments/page?trash=false&page=0` 返回 200 `{items:FragmentDetail[],page:int,hasNext:boolean}`，默认有效片段，第 0 页起，每页 30 条，与 G1 同序。只读当前页照片元数据。跨页发生增删时按 ID 去重或从首页刷新。
- GET `/api/fragments/index` 返回 200 `{hashes:string[],next:string|null}`，每次最多 128 个本人有效片段正文的 SHA-256 小写十六进制摘要，含已转换片段。按 id 升序，非空 next 作为下次 `?after=UUID`（开区间）。各页独立读取。比较用 UTF-8，先移除开头的方括号时间或裸时间（时分、可选秒及小数），保留说话人，NFC 后把 Unicode White_Space 连续段换成一个半角空格，再删首尾空格。只作为重复提示，不能自动删除。无照片原件、无预览上传。
- POST `/api/fragments/batch` 接受 JSON `{items:[{submissionKey,body,precision,occurredOn,conversion?}]}`。每批 1–20 条纯文字，body 非空最多 10000 个 UTF-16 单元，其余同 G1 新建。可选 conversion 同 G2，version 必须为 0，独立转换键。阶段必须属于本人。200 返回与请求顺序一致的 FragmentDetail 数组。整批事务，任意失败整批回滚，不影响上批。批内创建键不得重复。重放只复用同一原文、规范日期、精度和转换键的未修改记录，已回收或状态冲突返回 409，不用重放改写经历。照片仍走 G1，给已有经历加图用 F 节详情及原版本更新，仅在本人确认后追加，409 不自动重试。

移动端可用 [合成请求和响应](contracts/recall.json) 核对格式。时间轴按已有章节与年份筛选。人物、地点和章节提示仅供本地核对，不新增个人资料字段。预览不默认上传，原生界面及真机验收由各端独立完成。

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
- GET `/api/fragments/photos/{photoId}?thumbnail=false&download=false` 的参数、响应类型、Content-Disposition 文件名、归属校验和 no-store 规则同 F4。使用片段自己的照片关联 ID。

#### 合成照片往返验收

[共享样例](contracts/photo-roundtrip.json) 的 `originalsBase64` 是三张不含元数据的合成 PNG。客户端解码为二进制，按 `multipartField` 重复发文件部分，媒体类型取 `mime`，正文取 `fragmentBody`。这些样例键不属于 HTTP 表单。图片数量 `expectedCount` 仅对应此用例，业务上限仍为六张。

1. 直接新增经历和新增片段时分别上传这组三张原件。读取原片后逐字节对照，按多重集比较，不以列表顺序或照片关联 ID 相同为前提。
2. 片段整理为经历后，保留原片段与图片。回收来源期间，已生成经历的原文和三张原片仍可读。
3. 恢复来源后，`convertedEntryId` 仍指向同一经历，两组关联分别读出的原片均须匹配样例。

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
 kind: "entry" | "fragment" | "topic" | "recall",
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
  "photoBytes":0,
  "systemBackup":{"status":"UNCONFIGURED","verification":"UNVERIFIED","scheduled":false,"offsite":false},
  "contentExport":{"kind":"OWNER_CONTENT_EXPORT","includesCredentials":false,"restorable":false}
}
```

这是代码当前明确边界，不是实时检查外部备份服务。GET `/api/backups/history?page=0` →ExportHistory；page必须0..49，超出400；20条/页、90天最多1000条；只证明服务器生成，不能证明浏览器保存、异地复制或恢复成功。当前没有HTTP整库备份/恢复/口令加密/账号hash下载接口。

证据：`SecurityCenterController.java:17–38`；`SecurityCenterSessions.java:22–109`；`SecurityEvents.java:38–62`；`BackupController.java:12–19`；`BackupService.java:19–45`；`ExportService.java:31–68`。

## J. 浏览器入口

GET `/` 与 GET `/login` 均重定向到 `/app/`。登录失败或退出时只转发固定状态 `?login=error` 或 `?login=logout`。旧版服务端表单已移除。照片接口仍为 `/media/{id}`，需要登录并校验归属。

## K. SPA与静态资源边界

- GET `/app` →redirect `/app/`。
- 以下GET返回同一生产app index shell：`/app/`、`/app/timeline`、`/app/entries`、`/app/write`、`/app/trash`、`/app/review`、`/app/settings`、`/app/fragments`、`/app/topics`、`/app/topics/{id}`、`/app/compare`、`/app/chapters/new`、`/app/chapters/{id}`、`/app/chapters/{id}/edit`、`/app/entries/{id}`。
- 上述路径id限定`[a-zA-Z0-9-]+`只是shell匹配，不是业务数据授权。前端同时支持`#/...`导航，hash不发到服务器。
- `/app/assets/**`等真实构建资源由静态资源机制提供；未知页面/缺失asset不能任意fallback为index。`/error`是框架错误处理，不是稳定业务JSON接口。
- Vite 生成的 `/app/assets/` 文件可缓存。私有 API、照片和会话响应使用 `no-store`。照片目录不对外提供静态访问。
- 浏览器不持久化私人档案，也不提供离线同步。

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

以下为 2026 年 10 月的历史验收资料。当前提交的结果以对应 SHA 的持续集成日志为准。

- **2026-10-17独立本地验证**：离线Maven从全新target重新编译35个主源码、49个测试源码；Java共344项，其中258项实际执行通过、86项MySQL条件用例跳过，0失败/错误。通过的258项包含真实随机端口HTTP+H2测试1项、MockMvc/服务+H2测试120项、本地H2/文件测试107项、其他单元/源码断言30项；这些不能全部称为真实HTTP测试。
- 前端211项、旧JS18项、Python辅助工具49项通过；前端类型检查、生产与演示构建及生产bundle隔离检查通过。另运行真实JAR+临时H2的HTTP/JVM重启smoke与真实交互加密CLI，后者12个检查通过。均使用合成账号/临时数据，没有访问生产或真实账号。
- **本地未完成项**：未配置MySQL测试库，环境无Docker/数据库服务端；真实MySQL未运行。Chromium在页面断言前受执行器权限阻断，批准升级路径也未能启动，浏览器标记blocked。离线clean插件缺缓存，已通过隔离旧target后全新编译排除旧class影响。
- **独立历史CI证据**：同源码SHA的2026-10-09 [Java CI运行38005186502](https://github.com/9theresa9/personal-journal/actions/runs/38005186502)，作者核对job `114072223610`日志记录347项Java测试，其中89项真实MySQL，0失败/错误/跳过，并记录真实MySQL/H2 HTTP重启、交互加密CLI与Chromium照片/章节恢复通过。这是历史CI证据，不代表本地浏览器/MySQL通过，不能套用到重构新SHA。
- 本地344/86与CI347/89差3项：`MySqlEntryListQueryTest`整类跳过时其参数化方法记1项；启用MySQL后展开4个输入，加上5个普通测试由6变9。该差异不是源码或旧class差异。

可复现命令、执行分类和日志索引见随附《两项目既有基线验证》（`java-refactor-baseline.md`）；重构后需在新SHA重新执行全部门禁。

2026 年 10 月的历史核对覆盖 88 个显式HTTP方法/路径组合：44个`/api`操作、16个SPA shell/redirect、26个`JournalController`非`/api`入口（含健康检查、媒体与导出）、2个Security登录/登出操作。10个管理员CLI命令另列；静态assets、框架错误页与自动HEAD/OPTIONS不计为业务API。已逐类比对文档，没有发现缺失方法/路径。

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


### 移动端增量说明 · 整理往事

新增两项可选能力，示例见 [recall-sync.json](contracts/recall-sync.json)。沿用同源 HTTPS、会话 Cookie、账号校验及 401/403 语义。只在当前账号内使用，切换账号时清空缓存。旧客户端无需升级即可使用原接口。

- GET `/api/fragments/changes` 首次不传参数，之后可传 `?since=<cursor>`。200 返回 `{cursor:UUID,reset:boolean,added:string[],removed:string[]}`。按 G0 的规范化规则取本人所有未删除片段的去重摘要集合。reset 为 true 时丢弃旧集合后加入 added，否则先删除 removed 再加入 added。最后一份相同正文删除时才移除摘要。游标只用于优化，过期、跨账号、重启或切换实例均返回全量，不透露他人信息。游标格式非法 400。超过 20000 条有效片段时 204，或旧服务返回 404 时，重新走 G0 分页。客户端不发送待查重文字或摘要。
- H 节增加可选的文字整理草稿。GET `/api/drafts` 只列原三类，GET `/api/drafts?kind=recall` 只列整理草稿，旧服务可能忽略参数，务必按 kind 过滤。其他非空筛选值 400。保存、读取、恢复和丢弃沿用 H 的 UUID 路径、CSRF、revision、7 天过期、总计 50 份限额和错误码（400 校验、404 不存在或非本人、409 冲突、410 过期）。旧服务拒绝新类型时保留本地预览。迁移后若已有新类型草稿，须使用支持该类型的版本导出或恢复。
- kind=recall 的 targetId、targetVersion、attempt 必须为 null 或省略，target 状态 NEW。form 必填 text、answer（字符串，各最多 1000000 个 UTF-16 单元）、question（整数 0 至 2147483647）、rows（最多 2000 项）。每项必填 body（10000）、original（20000）、speaker（48）、date（10）、title（120）、stageId（本人阶段 UUID 或 null）、selected（布尔），括号中的数字为字符串长度上限。仍遵守 H2 总大小限制，不收文件、坐标元数据或提交中的请求。只有用户主动暂存时才发送文字，包含原文和未提交的纯文字行。恢复后重新查重，绝不自动收录。人物、地点、年龄和阶段建议在客户端推断，无新增必填字段，出生年份仅在当前页面使用。
