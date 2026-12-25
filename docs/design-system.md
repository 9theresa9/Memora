# 简章设计语言：浮光书册

本设计语言面向私人时间档案，是 Vue 生产端 `/app/` 与独立虚构演示的共同视觉层；不导入外部 UI 框架、字体、脚本或真实个人媒体。原有权限、表单、数据服务、分页、照片读写和路由不变。Spring 原生 GET /login 统一转至 Vue 书册封面；POST /login 与认证机制保持独立不变。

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


## 时间之书 · 2026-12-25（二次产品调整）

**入口。** 访问时先显示全屏的天空与海、实体书封、书名和一句话。点击书封才会揭开纸页、显示表单；未打开前不渲染账号密码输入、无旧登录界面的入口。会话检查显示真实的翻书加载状态，不伪造进度或延迟；登录失败保留表单和明确反馈。普通 GET /login（包括 error/logout 参数）只重定向；无 JavaScript 时可通过 noscript 中的 /login?basic=1 使用原生兼容表单，不显示在新版主流程中。POST、CSRF、速率限制、账号隔离和会话安全不变。

**书册与时间轴。** 登录后主导航只有书册、时间轴和写一页；相册、年度回望、片段、专题、对照、整理、退出归入额外菜单，所有已有路由和内容保留。书册首页是一套目录与章节封面并合的展开书册，而不再堆叠入口卡。时间轴以真实日期为目录，选日期、上一页、下一页可翻阅本册中的记录。完整经历、感悟、照片与编辑仍通过详情页操作；跨册分页使用原 API，模糊时间保留原精度。当前翻页是视觉展示状态，不存历史私人快照，不重建受保护的编辑区。

**动效。** 封面远景缓慢移动，精装书轻盈浮动，点击登录后纸页以书脊为轴打开；页面切换只对原有加载状态和当前叶片做 transform/opacity 动画，键盘操作直接可用，系统降低动态效果时禁用全部非必要动效。样式不请求外部字体或图像，保留原 Vue/Java 架构和真实日期、素材。



## 开书仪式与海天光影

入口采用独立的远景相机位移、书册浮动、穿过封皮的自然反光和海天空气光。深海蓝、雾蓝、纸白沿用原配色，文字不跟随远景运动，也不引入视频、第三方资源或每帧脚本。登录表单仅在认证期间显示按钮反馈；认证成功后以实体书封、书脊、连续纸页构成短暂的开书过渡。实际请求与约 1.15 秒仪式同步，慢请求保持动效、快请求不把进度伪装成百分比。过渡期间主导航不可见、档案内容不可交互，原账号验证和隐私锁仍优先。系统降低动态效果或浏览器后台不增加仪式等待。


## 连续翻开的实体书

电影式镜头由近及远、标题逐行揭幕、封面有一次明显的空间入场；后续海天光影持续变化。登录不再切换到另一张图或重新渲染书对象：闭合时只有书封和纸边，点击后同一实体书移向屏幕中央，封皮沿原书脊翻开 180°，内衬和原本就在封皮后面的纸页连续露出，表单在纸页展开后显现；返回操作逆向合拢。窄屏纸页横向展宽，账号密码不会在封面闭合时渲染。保持原认证、后续加载过渡和降低动效兼容。

## 记忆汇聚与真正的双向翻页

重新核对用户提供的设计参考：[Apple Motion](https://developer.apple.com/design/human-interface-guidelines/motion)、[Apple fluid transitions](https://developer.apple.com/documentation/uikit/enhancing-your-app-with-fluid-transitions)、[Material Transitions](https://m3.material.io/styles/motion/transitions)、[Fluent 2 Motion](https://fluent2.microsoft.design/motion)、[Fluent 2 Layout](https://fluent2.microsoft.design/layout)、[Carbon Motion](https://www.carbondesignsystem.com/building-blocks/foundations/motion/overview)、[Atlassian Spacing](https://atlassian.design/foundations/spacing/)、[Ant Design Layout](https://ant.design/docs/spec/layout/)。对照用户提供的组件索引中 Sonner 作者 [Good vs Great Animations](https://emilkowal.ski/ui/good-vs-great-animations) 及 [Floating UI transition origin](https://floating-ui.com/docs/usetransition)，重点不在某个框架，而在物体的连续性、对输入的即时响应、明确的变换原点和节奏。

- 首次打开的合成风景、列车与书桌装饰照片由不同景深汇入实体书，整段入场为一次协调的表达。静止后不让正文晃动；鼠标实时改变书面角度、光泽和海天视差，阻尼动画到达目标后停止排帧。点击真实书封沿原书脊打开；键盘、触屏和系统减少动效仍可正常进入。仅使用本地装饰图，无外部媒体或用户照片。
- 时间轴使用同一书脊上的双面纸张，较早日期翻出当前叶片露出下一页，较晚日期将目标叶片反向翻回来；直接选择日期使用相同机制。动画期间只引用当前列表中的记录 ID、不保存私人快照、不能操作过渡纸叶。
- 去掉显眼的手动验证登录全屏界面。可见的浏览器窗格失焦不再中断阅读，写入仍受失焦与账号状态保护；实际后台、账号变化、退出和焦点重验依旧立即隐藏私人数据直到核验通过。真实会话失效回登录，网络错误仅提供小型重新连接反馈。

### 书册 / 时间轴的连续切换
主导航按已确认方案：左侧仅 Logo；书册、时间轴、经历与相册、年度回望居中排列，最右侧为无文字三点更多入口，写一页等辅助操作收进更多。手机顶部 Logo 与更多，底部四个主目的地。以可移动的独立玻璃选中层表达当前目的地（Apple HIG Motion 的连续性），页面读完后按目的地方向进入，不为动效延迟网络或保留旧私人页面快照。减少动态效果偏好下直接切换。封面是唯一的登录入口，点击或键盘启动实际书脊开合。

### 四种目的地转场（用户要求取消通用效果）
删除四个主页面顶部重复标题及跨主页面快捷跳转；保留语义标题、书内目录操作、筛选和年份选择。登录提交按钮显示「翻开档案」。参考 Apple 的连续对象转场、Material 的容器切换、Fluent 对空间层次与反馈的原则。书册以封面和目录的整体景深归位；时间轴从书脊展开；相册以照片错落汇聚；年度回望拉开年度长卷。旧页在真实目标数据读取期间保持可见但不可操作，目标就绪后在同一受保护区域内旧页退出、新页进入。变更账号和隐藏会话仍受原有隔离，过期的请求不可提交；不保存私人页面图像快照、不强制等待网络、减少动效时关闭装饰转场。

### 年度故事与真实元素编舞（第二轮确认）
年度回望不再以装饰照片或通用统计报表开场。真实年份作为主视觉，年度数字、直接年份切换、真实来源的经历缩略图以及类别和珍藏时刻构成年度故事。只读取当前年份的有限经历和少量珍藏详情；无照片时使用实际文字，不以合成图代替用户照片。遮罩式整页转场改用主要对象的编舞：书册两页绕书脊展开，时间目录节点按序出现而纸页落定，照片卡片从不同角度汇聚成相册，年度数字从基线升起并带出记忆章节。公共交接层只用于维持旧新页连续、抑制重影，不作为可见的通用特效。减少动效时直接显示结果。

### 章节即书册
最新确认：主导航只保留书册、经历与相册、年度回望。时间轴归入书册；目录选择章节并更新封面，点击「翻开这一章」进入限定章节的时间轴，继续以日期翻阅。本章筛选、清除筛选和分页保留章节范围；章简介、感悟与编辑仍可从书内进入。封面硬板与内侧扉页围绕同一个书脊 3D 开合，减少动态效果时直接展示阅读页面。
