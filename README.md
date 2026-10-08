# 简章 · 私人日记

把日子，慢慢写下来。一个中文、手机优先、自托管的私人日记本，使用 Django、SQLite 和服务端模板，不需要付费 API、Node 构建、Redis 或第三方字体。

## 已有功能

- 登录后创建、阅读、修改日记；日期、标题、自定义心情、照片
- 按日期排列，全文关键词、月份、心情筛选与分页
- 回收站与恢复，不自动清理，不提供永久删除按钮
- 每篇最多 6 张照片，每张最大 8 MiB、2400 万像素；JPEG / PNG / WebP
- 图片验证实际内容，校正方向、删除 EXIF 等元数据，重新编码为 JPEG。透明区域变白，原图不会保留；不支持 HEIC、动图
- 账号隔离，图片经登录和归属检查后提供，无公开媒体目录
- 保存成功反馈、离开页面前的未保存提示、重复提交去重、多窗口编辑冲突保护
- ZIP 内容导出（Markdown、JSON、照片，包含回收站）及整站备份命令
- 无公开注册、默认账号、广告、追踪、连续打卡或情绪评分

当前版本支持追加照片，不支持删除单张照片；可把整篇日记移到回收站。浏览器不自动保存草稿，关闭浏览器、系统终止或网络故障可能丢失未保存文字。导出文件可阅读，但没有内容导入界面。

## 本机运行（Python 3.12）

以下命令只绑定本机，不应把开发服务器暴露到公网。

```sh
python3.12 -m venv .venv
. .venv/bin/activate
pip install -r requirements.txt
export DJANGO_DEBUG=1
export DJANGO_DATA_DIR="$HOME/.local/share/jianzhang"
umask 077
mkdir -p "$DJANGO_DATA_DIR"
python manage.py migrate
python manage.py createsuperuser
python manage.py runserver 127.0.0.1:8000
```

访问 http://127.0.0.1:8000 。通过交互式 `createsuperuser` 自己设置用户名和密码，不存在预置密码。密码至少 12 位并经过 Django 校验。应用不开放 Django 管理站点；superuser 只用于方便首次交互式创建账号，访问日记仍按当前用户隔离。

本机开发时 `DJANGO_DEBUG=1` 使用明确的开发密钥，仅适用于可信本机。生产环境必须 `DJANGO_DEBUG=0` 并提供自己的强随机密钥。测试环境只创建隔离的合成账号，不要把测试设置用于部署。

应用不自动加载 `.env`；非 Docker 部署请由服务管理器注入变量，或在可信 shell 中 `set -a; . ./.env; set +a`。不要把不可信文件当 shell 配置执行。

## Docker Compose

1. 复制 `.env.example` 为 `.env`，填写自己的域名、HTTPS 来源和随机 `DJANGO_SECRET_KEY`（至少 50 字符）。可在自己的终端使用 Python `secrets.token_urlsafe(64)` 生成；不要提交或发给别人。
2. `docker compose up -d --build`
3. `docker compose exec web python manage.py createsuperuser`，交互式创建自己的账号。
4. 在可信 HTTPS 反向代理后访问。容器端口只发布到 `127.0.0.1:8000`。

数据位于命名卷 `journal_data` 的 `/data`，镜像不包含日记、数据库或密钥。容器以 UID/GID 10001 非 root 运行。不要执行 `docker compose down -v`，它会删除数据卷。升级前做备份，再构建并启动；启动脚本自动迁移和收集静态文件。不要同时启动多个迁移实例。

如只在本机试运行 Docker，可临时把 `.env` 里的 `DJANGO_DEBUG=1`、`DJANGO_ALLOWED_HOSTS=localhost,127.0.0.1`、`DJANGO_CSRF_TRUSTED_ORIGINS=http://localhost:8000,http://127.0.0.1:8000`；保持端口仅绑定回环地址。公网必须恢复生产配置并启用 HTTPS。

## 生产与隐私

生产默认关闭 debug，缺少密钥、密钥过短或缺少明确主机名会拒绝启动。会启用 HTTPS 重定向、Secure/HttpOnly 会话 Cookie、CSRF、HSTS、禁止嵌入、安全内容策略、私密响应 no-store 和 django-axes 登录限速。每个用户名和每个 IP 分别累计失败，5 次后锁定 30 分钟；共享网络可能一起受到限速。必要时部署者可在核实后运行 `python manage.py axes_reset` 解锁。

- `DJANGO_ALLOWED_HOSTS`：仅填写实际域名，逗号分隔，不支持 `*`
- `DJANGO_CSRF_TRUSTED_ORIGINS`：实际 HTTPS 来源，例如 `https://diary.example.com`
- `DJANGO_TIME_ZONE`：默认 `Asia/Shanghai`，可设置有效 IANA 时区
- `DJANGO_TRUST_PROXY=1`：只在可信代理覆盖 `X-Forwarded-Proto`，并且外部用户无法绕过代理直连应用时使用。否则保留 `0`
- 代理须设置请求体上限 52 MiB、合理超时、HTTPS 证书，并拒绝直接公开 `/data` 或照片目录
- HSTS 会影响浏览器后续访问；只在可持续提供 HTTPS 的域名启用生产部署。默认不启用长期浏览器 preload 注册，相应可选提示 security.W021 已有意静默
- 保护主机、数据目录和备份权限，使用磁盘加密并定期更新依赖。服务管理员能读取数据库和照片；本应用不是端到端加密，也不提供数据库静态加密
- 默认没有外部资源或追踪服务。代理/应用访问日志仍可能含路径、搜索词与 IP，需按自己的隐私要求限制访问、保留期限和日志字段

最小 Nginx 代理示意（证书路径按实际设置）：

```nginx
server {
    listen 443 ssl;
    server_name diary.example.com;
    ssl_certificate /your/cert/fullchain.pem;
    ssl_certificate_key /your/cert/privkey.pem;
    client_max_body_size 52m;
    location / {
        proxy_pass http://127.0.0.1:8000;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_read_timeout 150s;
    }
}
```

同时将 HTTP 80 跳转到 HTTPS。该代理示意没有改变 Axes 的 IP 解析：默认使用直连 IP，在代理后可能把访问者视为同一个 IP。这对个人部署是保守限速；不要盲目信任客户端提供的转发头。用户名仍单独限速。

非 Docker 生产启动，在设置环境并建立私有数据目录后：

```sh
python manage.py migrate
python manage.py collectstatic --noinput
python manage.py check --deploy --fail-level WARNING
gunicorn config.wsgi:application --bind 127.0.0.1:8000 --workers 2 --timeout 120
```

忘记密码时，部署者在服务器交互运行 `python manage.py changepassword 用户名`。没有邮件重置或公开注册流程。

## 内容导出与整站备份

登录后使用「导出」下载当前账号的内容 ZIP，包含回收站、JSON 元信息和处理后的照片，不包含账号密码。它是可阅读的数据副本，不能直接作为整站恢复包。

完整备份含所有账号（包括密码哈希）、全部记录、回收站及其照片；部署者应限制此命令的使用权限。备份和导出都未加密，不要传到公开仓库、公开链接或共享目录。

```sh
umask 077
mkdir -p "$HOME/private-journal-backups"
python manage.py backup_journal --output "$HOME/private-journal-backups/backup-$(date +%Y%m%d-%H%M%S).zip"
```

命令使用 SQLite 在线备份 API 创建一致性快照并检查完整性，然后从快照读取照片清单。应用照片文件不可变且不做自动物理清理，因此仍能复制快照引用的照片。备份期间不要由外部脚本删除、修改照片或数据库。缺少照片会使备份失败；已有目标文件不会被覆盖，输出权限为 0600。备份写入成功不等于已在另一台设备安全保存：请自行加密、离线留存并定期演练恢复。

Docker 备份示例：

```sh
docker compose exec web python manage.py backup_journal --output /data/full-backup.zip
umask 077
docker compose cp web:/data/full-backup.zip ./full-backup.zip
# 核实本地副本后，按自己的保留策略处理容器内的备份；下一次使用不同文件名。
```

### 恢复整站（停止服务后，保留原数据）

1. 确认 ZIP 来自自己可信的 `backup_journal` 输出，不要解压不可信归档。先验证副本可以打开且含 `database.sqlite3`、`manifest.json`、`photos/`。
2. 停止 Web 服务，记录当前应用版本和数据路径。将现有整个数据目录另行备份，避免覆盖唯一副本；不要把运行中的 WAL 文件与新数据库混用。
3. 解压到一个新的私有目录（权限 0700），把 `database.sqlite3` 重命名为 `journal.sqlite3`，保留 `photos/` 相对结构。整个目录仅授权运行服务的系统账号访问。备份没有照片时可以没有 `photos/`，应用会在首次上传时创建。
4. 将 `DJANGO_DATA_DIR` 指向这个新目录。使用与备份匹配的应用版本先运行 `python manage.py check` 和 `python manage.py migrate`，然后启动，登录核实记录数量、照片、回收站和抽样导出。确认后再考虑清理旧副本。
5. Docker 可先 `docker compose stop web`，将恢复目录绑定到 `/data` 并给 UID/GID 10001 访问权，再启动。可用单独的 Compose override 指定该目录；不要直接向正在使用的数据卷覆盖文件。

备份不包含 `.env`、HTTPS 证书或源代码。需在安全位置另存这些部署信息。更换 `DJANGO_SECRET_KEY` 会使旧会话失效，账号密码仍可登录。内容导出不含密码哈希；整站备份含有，两者不要混淆。

## 开发与验证

```sh
DJANGO_SETTINGS_MODULE=config.test_settings python manage.py test -v 2
DJANGO_SETTINGS_MODULE=config.test_settings python manage.py makemigrations --check --dry-run
DJANGO_SETTINGS_MODULE=config.test_settings python manage.py check
DJANGO_SETTINGS_MODULE=config.test_settings python manage.py collectstatic --noinput
```

测试使用临时数据库和合成账号，覆盖认证、跨账号对象/照片/导出隔离、CSRF、XSS 转义、记录生命周期、筛选分页、照片格式/大小/像素/数量/EXIF、重复保存、编辑冲突、登录限速以及 ZIP 和 SQLite 备份可恢复性。生产参数检查也在 GitHub Actions 中执行。CI 文件已配置，远程执行结果以仓库 Actions 页面为准。

不要将真实数据用于测试。`.gitignore` 和 `.dockerignore` 排除 `.env`、数据库、照片、备份和临时测试产物；自定义路径仍需要自己检查。提交前运行 `git status --short`。

## 开源许可与依赖

应用代码采用 [MIT License](LICENSE)。使用已有框架的标准认证、CSRF、模板转义和成熟登录限速，没有自制密码系统。

| 依赖 | 版本 | 许可证 | 项目 |
| --- | --- | --- | --- |
| Django | 5.2.18 | BSD-3-Clause | https://www.djangoproject.com/ |
| Pillow | 12.3.0 | HPND | https://python-pillow.github.io/ |
| django-axes | 8.3.1 | MIT | https://github.com/jazzband/django-axes |
| WhiteNoise | 6.12.0 | MIT | https://github.com/evansd/whitenoise |
| Gunicorn | 26.2.0 | MIT | https://gunicorn.org/ |
| asgiref | 3.12.1 | BSD-3-Clause | https://github.com/django/asgiref |
| sqlparse | 0.6.0 | BSD-3-Clause | https://github.com/andialbrecht/sqlparse |

准确许可文本以各发行包的 LICENSE 为准，安装时保留上游版权声明。当前部署目标为个人或小规模使用；SQLite 单实例写入并发有限。ZIP 导出的文本元信息暂时汇总在内存中，超大日记库可能达到内存或请求超时限制，此时应使用整站备份。尚未做大规模负载或外部渗透测试。仓库源码可运行，不代表已经对公网部署。
