# 私有照片存储：部署、迁移和回切

这份说明供可信管理员离线操作。此分支没有部署到服务器，没有迁移真实照片，也没有配置独立备份目的地。

## 数据与容量

- 新 JPEG/PNG/HEIC/HEIF 原片保存在 `JOURNAL_PHOTO_DIR`，默认 `./data/photos`；MySQL 只新增元数据和照片关联。JPEG/PNG 列表仍使用最大边 480px 的去元数据缩略图；HEIC/HEIF 使用最大边 1600px 的去元数据 JPEG 预览作为同一个派生文件，详情可直接显示预览并下载原始 HEIC/HEIF。没有额外高清副本。
- 原片保留 EXIF，可能包含定位、设备、拍摄时间。媒体端点仍需登录并按账号鉴权，不能把照片目录配置为 Nginx/静态服务公开目录。分享或导出前请自行检查。
- 保持每张 8 MiB、2000 万像素、每段经历/片段最多 6 张有效照片；静态 HEIC/HEIF 需安装本机解码器，RAW、视频、HEIF/HEIC 序列、超过尺寸限制的照片仍不受支持。移除只隐藏关联，可恢复，不释放磁盘。已转为经历的原始片段保持只读；其中此前移除的照片仍在完整备份/导出保留，不能在转换后修改原片段。
- `JOURNAL_PHOTO_QUOTA_BYTES` 默认 10 GiB，必须为有限正整数；`JOURNAL_PHOTO_RESERVE_BYTES` 默认 256 MiB。额度包含保留/孤立/暂存文件。达到额度或剩余空间不足时拒绝新上传，原有记录保留。这是保守的单实例容量边界，不是服务器容量评估。
- root、originals、thumbnails、staging 目录必须专用且权限 0700，文件为 0600。应用拒绝符号链接和非私有目录。不要把 root 设置成已有的宽松权限共享目录。
- systemd 模板指定 `/var/lib/jianzhang/photos`，Docker 指定已持久挂载的 `/data/photos`。必须核验实际用户/卷权限和可用容量；模板不会替你完成服务器设置。

## 升级与保护

1. 停服，备份当前数据库并做独立副本；记录原版本。V1–V6 不改，V7 只添加资产元数据、软移除状态和可空 BLOB 支持。
2. 配置专用持久照片目录、有限容量与预留空间。启动测试环境验证旧照片读取、新原片 hash、重启、移除/恢复、内容导出和完整加密备份往返，再决定生产升级。
3. 文件和数据库没有共同事务。文件先发布，后提交数据库。DB 回滚、进程中断或未知提交结果可能留下私有孤立文件；应用不会自动删除它们，以免删掉已提交照片。已确认回滚的上传不会增加记录；未知提交结果需先核验数据库，孤立文件仍计入额度。
4. `photo-inventory` 只报告资产记录/原片/缩略图/无元数据文件/暂存文件数量，不删除、移动或公开任何字节。无元数据文件应保持私有隔离，待停服和数据库状态核验后由管理员另行决定，不能依赖“旧于几分钟”就删除。

## 旧 BLOB 迁移（默认只读）

这些操作只改变字节的保存位置，不把过去已重新编码的照片变回相机原片。原 BLOB 不会删除。使用与网站相同的 `JOURNAL_DB_*` 和 `JOURNAL_PHOTO_DIR` 配置；命令不要含密码。

```sh
java -jar app.jar --journal.command=photo-migrate --journal.photo-migration-mode=to-files
java -jar app.jar --journal.command=photo-inventory
```

dry-run 会读取并校验来源，不创建文件/元数据。实际执行必须先停服、确认可恢复完整备份，再显式提供：

```sh
java -jar app.jar --journal.command=photo-migrate --journal.photo-migration-mode=to-files --journal.photo-migration-apply=true --journal.offline-confirm=true
java -jar app.jar --journal.command=photo-migrate --journal.photo-migration-mode=verify
```

每张照片在独立数据库事务中完成；已经成功的照片不会因后续失败回滚，失败则非零退出，不报告全部成功。重复运行先验证现存文件再跳过已经关联的照片，保留 BLOB 作为核验来源。中断后先核验再重跑。孤立文件不会自动重用或删除。

## 字节回切到 BLOB

```sh
java -jar app.jar --journal.command=photo-migrate --journal.photo-migration-mode=to-blobs
# 停服、完整备份及核验后才追加 apply/offline-confirm：
java -jar app.jar --journal.command=photo-migrate --journal.photo-migration-mode=to-blobs --journal.photo-migration-apply=true --journal.offline-confirm=true
```

回切先核验原片和缩略图的长度/SHA-256，把原片写回 BLOB，然后清空该关联的 asset_id。已有 BLOB 与原片不一致时停止，绝不覆盖有分歧的来源。资产记录和文件仍保留，以避免未知提交结果丢数据。

这是当前 V7 应用内部的存储回切，不是直接降级到旧程序的许可：旧程序不理解软移除照片，直接连接 V7 数据库可能让已移除图片重新出现。回退整套应用需恢复升级前完整备份到新空库/目录并切换；升级后新内容应先另行保全，不能无声丢弃。

## 备份与恢复

数据库备份单独不足以保护新照片。当前完整 portable/encrypted 备份 v4 同时包含资产字节、元数据、所有保留关联与旧 BLOB；v1–v3 保持可读。参见 [照片备份格式](photo-backup-format.md)。恢复前完整验真，目标数据库和照片目录均需为空。失败目标中的文件不要直接删除，核验提交结果后改用新的空目标。

仍待确定：服务器实际磁盘/配额、独立备份目的地、频率和保留周期。没有设置自动/异地备份，也没有把同盘备份当成独立保护。

## HEIC / HEIF 解码器

容器构建使用同一 Ubuntu Noble 发行版的 libheif 及 HEVC libde265 插件，运行环境随系统包安全更新。部署独立 JAR 的 Linux x86_64 或 ARM64（需要支持 seccomp 的内核）主机，安装发行版维护的 `gcc libc6-dev libheif-dev pkg-config libheif1` 及 HEVC 解码插件（Ubuntu Noble 为 `libheif-plugin-libde265`），在项目目录编译：

```sh
cc -std=c11 -Wall -Wextra -O2 scripts/heif-decode.c $(pkg-config --cflags --libs libheif) -o jianzhang-heif-decode
sudo install -o root -g root -m 0755 jianzhang-heif-decode /usr/local/bin/jianzhang-heif-decode
```

也可以用 `JOURNAL_HEIF_DECODER` 指定绝对路径；不要将可执行文件放到上传目录或可由普通应用用户改写的目录。独立助手只接收受限大小的字节，加载系统解码器后限制 Linux 系统调用、进程地址空间、CPU、文件大小和时间，不继承应用凭据，也不接触网络或其它原片。没有安装、执行权限或系统隔离能力时，只有 HEIF 上传/HEIF 完整备份验证会明确失败，JPEG/PNG 不依赖助手。原始文件仍按 SHA-256 原样存放，预览不含 EXIF 和定位。旧版本应用无法读取含 HEIF 资产的新备份，回滚前需另行保留支持 HEIF 的应用及解码器。

Java 集成 CI 固定 Ubuntu 24.04 Noble，与容器基础发行版一致。Ubuntu 26.04 Resolute 的 libheif 1.21.2-3ubuntu0.8 / libde265 1.0.16-1build1 曾出现多线程解码时 glibc 默认分配 arena 的虚拟地址空间接近 768 MiB 上限、worker 等待直至 25s 超时。助手现在将 glibc arena 上限设为 2，不增加内存、CPU、并发权限或系统调用范围。独立提取的 amd64 Noble libheif 1.17.6-1ubuntu4.12 / libde265 1.0.15-1ubuntu0.2 与 amd64v3 Resolute 上述版本，使用同一 Linux/glibc 2.41 测试环境均对固定 iPhone 样图重复解码成功，像素结果各自一致，伪造文件拒绝；这不是整个 Resolute 运行环境或 ARM64 的完整部署验收。

CI 实际样图采用 [OpenImageIO-images 的公开 HEIC 样本](https://github.com/AcademySoftwareFoundation/OpenImageIO-images/tree/d13e98f92b4e75ae7cd949cc5aa1df219560fb93/heif)，原作者网站 [HEIC Digital](https://heic.digital/samples/) 声明可自由下载使用，仓库 [THIRD-PARTY.md](https://github.com/AcademySoftwareFoundation/OpenImageIO-images/blob/main/THIRD-PARTY.md) 记录来源。固定提交及 SHA-256 后下载测试，不复制用户照片。
