# 相册装饰素材

2026-10-08 使用 OpenAI 图像生成工具生成，未提供用户照片、私人记录或人物参考。三幅均是合成场景，不代表真实生活事件。

| 文件 | 用途 | 画面 |
| --- | --- | --- |
| frontend/public/album-ocean.jpg | 登录、首页及章节的标注装饰封面 | 浅蓝海天、远帆、日光 |
| frontend/public/album-train.jpg | 年度回望的标注装饰封面 | 列车窗外田野和夏日天空 |
| frontend/public/album-desk.jpg | 合成界面测试中的模拟媒体 | 窗边书桌、笔记本、干枝 |

每幅生成一次，转换为 JPEG 以控制包体积。生产经历不按照记录 ID 分配这些素材，也不从摘要推断私人照片。真实照片仍只由既有同源媒体服务提供。AlbumIcon.vue 为本项目绘制的 SVG 图标，沿用仓库 MIT 许可。

交付 JPEG 的 SHA-256：

- album-ocean.jpg: d90e7197b4c2c9d0a240c35bbbe9ef94fa0eef7f05743504e440b7f2f5492534
- album-train.jpg: ea25c79c7c42070db5efb920007b71b7b819758adada60d6e221af2528c7b3ec
- album-desk.jpg: 9ea0cafacbcbcbacf85041e969caa48c6c117286786a5ac39422a000b1d0d7ce
