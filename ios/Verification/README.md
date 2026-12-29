# 简章客户端复查

仅使用合成数据。所有测试源都在应用目标目录之外，交付的 Xcode ZIP 仅包含应用和工程。

## 桌面浏览器内的官方手机预览

在有 Chromium、Python Playwright 的环境，指向同机官方 SwiftUI 预览端口。脚本每次打开一个新上下文，不读取或注入用户 Cookie。只用于模拟账号。请依次运行，避免同时冷启动多个 WebAssembly 实例。

```sh
for scene in life frag topic note draft fields timeline search accounts safety motion small origins refs topicdraft morefrag
do
    python3 flows.py 3916 "$scene" || exit 1
done
```

脚本使用模拟器默认英文设备菜单和中文应用界面。如变更端口，对应更改参数。用可见文字定位，滚动到按钮，实际点击、滑动和输入，失败时截图仅用于排错。查看器若停止响应应单独记录，不能用重新载入抹去失败记录。

## 合成数据契约

在独立的临时目录放入下列四份源文件，用官方 SwiftUI 预览编译该目录。不要把第二个 App 入口加入主工程。

- Verification/Contract.swift
- Jianzhang/Wire.swift
- Jianzhang/Mapping.swift
- Jianzhang/Pages.swift

核对屏幕输出中的检查个数与失败下标。合成的几个字节只用于验证文件体封装，不是 HEIC 图像或真实照片。该测试不会建立网络连接。

## 补充验收

在应用预览中执行 `python3 flows.py 3916 retain`，检查原片段仍在回收站时，生成经历和照片是否独立可读，随后恢复来源再次检查。

使用 `python3 prepare_recovery.py /tmp/JianzhangRecovery` 生成仅供测试的独立源码副本，目的目录需不存在。该副本在样本初始化时加入一条经历和一条片段，分别经 Packet.draft 编码与 draftModel 解码，模拟服务器恢复带图未确认的提交。将此副本交给官方 SwiftUI 生成器，假设临时端口为 3918，执行 `python3 flows.py 3918 recovery`。验证编辑器中无保存、纯文字重试或覆盖入口。该测试不包含上传中断、登录、真实服务器写入或系统选图。
