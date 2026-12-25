# 简章设计语言：浮光书册

本设计语言面向私人时间档案，是 Vue 生产端 `/app/` 与独立虚构演示的共同视觉层；不导入外部 UI 框架、字体、脚本或真实个人媒体。原有权限、表单、数据服务、分页、照片读写和路由不变。Spring 原生 /login 页面通过独立作用域复用相同的视觉语言。

## 参考资料与实际应用

| 官方参考 | 本项目采用的原则 |
| --- | --- |
| [Apple Human Interface Guidelines](https://developer.apple.com/design/human-interface-guidelines/) | 内容优先，透明材质限于导航层，原生语义、明确反馈与可降低动效。正文采用清晰的不透明纸面，不以透视或装饰影响阅读。 |
| [Material Design 3 — Canonical layouts](https://m3.material.io/foundations/layout/canonical-layouts) | 内容区域按可用宽度调整，宽屏利用并列的封面/列表或读写区域，窄屏自然堆叠，保留主导航和常用动作。 |
| [Fluent 2 — Layout](https://fluent2.microsoft.design/layout) | 以 4px 为基础的间距节奏（4、8、12、16、24、32、48px），对齐间距、控制内外边距、统一组件命中区。 |
| [IBM Carbon — Spacing](https://www.carbondesignsystem.com/building-blocks/foundations/spacing/overview) | 用间距表达内容组关系和层级，遵循统一的布局刻度，不以额外分隔物取代留白。 |
| [Atlassian Design System — Spacing](https://atlassian.design/foundations/spacing/) | 统一间距 token 和组件密度，在信息密集的筛选与整理页面保持可扫描性。 |
| [Ant Design — Layout](https://ant.design/docs/spec/layout/) | 在一致栅格节奏内进行列宽转换、响应断点与表单对齐；页面主次关系清楚。 |

参考的是设计原则，不声称采用其组件实现或完整符合任何一套设计系统。

## 视觉与交互约束

- 主色为暖白纸面 #fffdf8、暖灰画布 #f5f2eb、矿墨文字 #24363e、雾蓝操作色 #285f80；铜褐 #8a563b 仅用于书册编号和日期等非交互标记；通过已有的明确标记为 AI 生成的装饰图呈现封面。真实用户照片仍只由既有同源私密媒体服务提供，不把装饰图片当成经历素材。
- 主导航是单层悬浮毛玻璃；书册章节、影集、时间轴、读写纸页和安全整理使用稳定的边线、书脊和轻阴影。正文及章节唯一完整阅读页不截断。
- 基础 44px 控件命中区、可见键盘焦点；支持窄屏手机底部导航、安全区、平板以及桌面。颜色和页面空间按可读性处理。
- 路由进入、按下、悬停及支持时的滚动出现使用低干扰 CSS transform/opacity；不依赖新的 JS 动效库，不改变业务状态。对 `prefers-reduced-motion` 和 `prefers-reduced-transparency` / 高对比偏好降级。浏览器不支持背板滤镜或滚动联动时内容仍完整可见。
- 统一 tokens 与光学覆盖在 `frontend/src/album/editorial.css`，生产和演示 entrypoint 显式导入，沿用现有 Vue 构建。样式回归使用 `frontend/tests/editorialStyles.test.ts`，真实浏览器验证通过仅本地拦截的合成 HTTP 夹具，不接触私人数据库。

后续新增页面优先复用这些颜色、间距和交互约束；先保证内容可读，再加入光效。

## 2026-12-25 · 暖纸与逐页展开

- 登录为展开的精装书：左侧装饰封面、右侧可直接填写的纸页。宽屏双栏，手机端上下翻页；登录输入、密码管理器、键盘焦点、CSRF 与错误反馈保持原语义。无等待式启动页，不隐藏表单。
- 导航、封面、章节、相册、时间轴、阅读、编写、年度回顾、片段、专题、比较、设置、登录与恢复状态统一纸面、图标和操作色。内容照片本身不调色。交互反馈保留原状态与明确文字，避免用弹窗挡住操作。
- 进入阅读和整理页面时使用 360ms 以内的轻翻页进入动画，登录纸页 440ms，动画仅处理当前元素的 transform 与 opacity。通过 CSS 退化为静态页面，遵从系统降低动态效果；不复制离开的私人内容，不重建私密区域，不改历史和未保存草稿。
- [Apple Motion](https://developer.apple.com/design/human-interface-guidelines/motion) 和 [Materials](https://developer.apple.com/design/human-interface-guidelines/materials)：状态变化有衔接、导航玻璃与正文区分、动效不阻塞输入。[Material canonical layouts](https://m3.material.io/foundations/layout/canonical-layouts)：宽屏并列、窄屏顺序阅读。Fluent 2 / Carbon / Atlassian 的间距刻度用于标题、表单和书页；Ant Design 的栅格原则用于列宽与对齐。
- 用户提供的组件参考中，[Sonner](https://github.com/emilkowalski/sonner) 的反馈思路用于轻量状态提示，[cmdk](https://github.com/pacocoursey/cmdk) 的搜索思路用于保留清晰的查找入口，[Floating UI](https://floating-ui.com/docs/tooltip) 的提示设计用于后续浮层。数字动效、轮播、拖拽、日历、文件上传、表格只是相应业务出现时的参考；沿用 Vue 与现有原生控件，不无意义引入 React 库。
