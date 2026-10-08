# 简章 · Vue 前端

浅蓝色相册式 Vue 3 + TypeScript + Vite 界面，包含明确分开的生产与示例入口。需要 Node.js 24+，依赖由 package-lock.json 固定。

## 生产构建与本地开发

```sh
npm ci
npm test
npm run build          # 类型检查 + 生产输出 dist/
npm run dev            # 生产开发界面，访问 /app/
```

生产开发模式将 `/api`、`/login`、`/logout`、`/media` 代理到 http://127.0.0.1:8080。请先通过原有交互维护命令创建本机账号，再用 dev 配置运行 Java；不需要开放 CORS 或关闭 CSRF。

在仓库根目录运行 `./scripts/build.sh` 会依次构建两种前端、验证生产包不含示例数据、执行 Java 验证，并将生产 dist/ 包入 JAR。运行 JAR 后访问 http://127.0.0.1:8080/app/。生产服务仍须使用 HTTPS、安全 Cookie，不能把 dev 模式用于公网。

Maven 的资源配置读取 frontend/dist/；从干净检出直接运行 Maven 之前必须先执行 npm ci 和 npm run build。ProductionBundleTest 会拒绝缺少生产包或误用示例包的正常验证构建。运行 JAR 不需要 Node。

## 独立演示

```sh
npm run dev:demo       # 明确选择临时示例
npm run build:demo     # 独立输出 dist-demo/
npm run check         # 全部测试、类型检查、两种构建
```

演示入口 `src/demo.ts` 使用 `src/App.vue` 与 DemoArchiveService。示例仅存在于当前页面内存，刷新会重置；不得用于保存真实私人档案。公开 Sites 应只使用这一输出。生产入口 `src/main.ts` 使用 ProductionApp 和 ApiClient，不引入示例服务；API 失败不会切换模式。

## 生产功能与边界

- HttpOnly 会话登录、退出、CSRF 轮换、失效提示；账号密码只用于登录请求
- 有界首页、章节详情（最早 20 条经历与完整列表入口）、经历筛选与每页 20 条分页
- 阶段、经历、当时感受的真实保存，日期保留日/月/年/未知精度
- 人生时间轴与经历关联的追加感悟，原有感悟保留
- JPEG/PNG 上传、私人照片读取与确认后移除，沿用服务端 6 张/每张 8 MiB/2000 万像素限制
- 珍藏、回收站与恢复、年度回望、私人 ZIP 内容导出
- 显式版本冲突、稳定提交键重试、失败保留草稿、离开提醒与读取响应隔离

经历、片段与专题的文字草稿按当前账号暂存服务器七天，并提供明确恢复与丢弃；照片、章节草稿与新感悟仍只在当前页内存中，刷新或关闭会丢失。不会使用 localStorage、IndexedDB 或持久缓存。不同账号重新登录不会继承前账号草稿。照片移除不可由回收站恢复；经历移入回收站保留关联照片和感悟。阶段不能删除，感悟不能修改/删除。内容 ZIP 不是数据库恢复包；完整备份仍使用维护命令。

## 文件组织

- src/ProductionApp.vue、src/production/：生产界面、路由/草稿状态与样式
- src/services/api.ts：同源生产适配器、Java 对应类型、安全错误处理
- src/App.vue、src/views/、src/services/archive.ts：独立演示
- buildModes.ts、vite.config.ts：显式构建模式与同源开发代理
- tests/：Node 内置测试器的 TypeScript 单元与运输层回归测试

测试覆盖与实际 HTTP/浏览器证据见 [验证记录](../docs/vue-integration-verification.md)。单元测试、类型检查或静态构建不能代替浏览器交互与真实数据库联调。

装饰天空封面为 AI 生成图片，不是用户私人照片，不代表用户经历。无远程字体、统计脚本或外部 AI 调用；依赖及素材保留原有许可说明。

安全与个人导出记录在原「整理」页中展示；不会将会话时间当成设备身份，也不会把已生成的个人 ZIP 说成经过恢复演练的整站备份。备份加密仅在可信管理员终端使用；界面显示自动/异地备份未配置、系统恢复未验证。见 [安全中心](../docs/security-center.md) 与 [草稿协议](../docs/server-drafts.md)。

## 人生相册界面

生产界面采用浅蓝相册、整幅装饰封面、章节书签和中文书页阅读布局。经历列表可在「相册 / 列表」间切换，只浏览当前分页；专注阅读隐藏导航，并可随时通过同一个按钮退出。这些界面选择只保留在本页内存中，账号变化后清除，不新增浏览器持久存储。

首页与章节接口仅提供经历摘要，不包含照片，因此这些位置不假造用户照片。经历相册只加载当前账号已经返回的 `/media/` 照片；锁屏时新相册卸下图片节点，重新验证后才能显示。已经开始的网络请求不等于可撤回的数据传输；原服务的归属校验与 no-store 策略仍是权限边界。图片失败会重新确认会话，回收站不展示私人照片。

`album-ocean.jpg`、`album-train.jpg` 是明确标注的 AI 生成装饰封面；`album-desk.jpg` 供合成界面验收使用。它们不是用户的照片，不表示用户经历。图标为本项目的 SVG 线条图标，无远程字体或素材请求。素材说明见 [相册素材来源](../docs/life-album-artwork.md)，本次验收及未验证边界见 [相册界面验证](../docs/life-album-verification.md)。
