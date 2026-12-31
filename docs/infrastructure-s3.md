# 简章基础设施（磁盘默认 / S3 可选）

本轮保留既有单体服务器架构和 MySQL 数据库，PhotoStorage 端口不再暴露本地路径。图片的访问仍由 Java 后端鉴权；原图和缩略图都按 UUID 私有保存。Nginx 示例为 HTTPS 入口，Java 8080 默认只对宿主机 loopback 开放；代理不会缓存登录后的私有内容，也不直接公开照片目录。Nginx 配置必须替换全部示例域名和证书路径，再经 nginx -t 及登录/照片访问验收。登录限流为第二层保护，不代替后端的账号限流。

## 默认运行
不设置 JOURNAL_PHOTO_BACKEND 或设置 disk 即继续原来的私有目录。原 MySQL、照片目录、备份格式、API 均不变。新增 SDK 依赖在默认模式下不创建 S3 客户端或发起访问。

## 安全启用对象存储
对象存储端点采用可维护的 S3 兼容服务，例如经兼容性验收的 SeaweedFS；不依赖归档的 MinIO 社区版。
- JOURNAL_PHOTO_BACKEND=s3
- JOURNAL_S3_ENDPOINT=https://<私有S3服务>
- JOURNAL_S3_REGION=us-east-1（按服务实际配置）
- JOURNAL_S3_BUCKET=<专用私有桶>，JOURNAL_S3_PREFIX=journal
- JOURNAL_S3_ACCESS_KEY / JOURNAL_S3_SECRET_KEY：仅通过私有部署环境提供权限最小化凭据，不入库、不放前端；桶不公开，S3端点不向用户暴露。
- JOURNAL_PHOTO_QUOTA_BYTES：仍为应用配置的存储上限，统计专用 prefix 中所有对象（含失败遗留）。JOURNAL_PHOTO_RESERVE_BYTES 是 **本地磁盘专属**，S3 底层物理空间告警及预留应由该服务本身配置。

要求单一写入实例。对象服务必须执行条件 PUT（If-None-Match: *），并正确实现 ListObjectsV2、HEAD、GET；不支持条件写入的服务不得用于生产。上传、恢复先校验数据并检查冲突；两次对象写入可能部分成功，未确认的对象保留，应用不自动删除。不将 ETag 等同于 SHA-256。所有读取核对长度和 SHA-256。HTTP 自定义端点仅允许本机 loopback 用于隔离验证；生产端点使用 HTTPS。

**不要在有照片的原数据库上直接切换 backend。** 停止写入，使用现有加密便携备份（包含实际原图及缩略图）；在新空数据库、新空专用桶/前缀中运行现有恢复命令的 dry-run，再明确 apply，运行 photo-migrate verify，验收登录、照片原图和缩略图、导出、备份恢复、重新启动后读取一致。保留现有数据库、磁盘和加密异地备份，核验后才可切换，失败回到完整原环境。不能仅切换 storage 而在旧数据库上双写。

## Redis
Redis 默认关闭。单实例可选用它缓存年度回望的统计数据，具体配置见 [开发说明](../DEVELOPMENT.md)。登录会话的绑定和撤销仍由应用进程管理。

应用最多跟踪最近使用的 1024 个账号的缓存版本，只保存账号摘要和版本号。写入成功后，该账号下一次读取使用新版本，避免跨年编辑后出现旧的年份列表。淘汰版本记录只会触发下次重新查询。Redis 中的旧统计在两分钟内自动过期。Redis 不可用时从 MySQL 读取。

## 验收
- python3 scripts/test-nginx-infra-config.py
- mvn test（S3 模型测试独立运行；真实 S3 集成测试在未提供专用本机端点时跳过）
- Linux amd64 / JDK21：bash scripts/s3-ci.sh 使用校验过 SHA-256 的 SeaweedFS 4.59 临时实例进行真实 S3 API 测试；仅生成合成图片、随机专用测试桶；临时数据退出后清理。禁止接入用户真实桶。
- MySQL、备份、旧版本兼容、浏览器端照片真实验收仍由原有 CI 进行。
