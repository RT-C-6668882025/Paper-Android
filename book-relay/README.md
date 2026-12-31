# Paper Book MCP 中继部署

适用于 Paper 0.6.18 至 0.6.22。0.6.22 仅更新手机端，已部署本版中继的用户无需升级服务、清空数据或重新配对。网络切换后可在「连接 AI」点击「重新连接」。锁屏断连时检查「后台连接与电池优化」。系统强制停止后需重新打开应用。移植 WordTok 的前台连接服务。一个设备地址对应多个 Book，权限由手机独立管理。旧版中继要求配对密钥，必须同步升级。保留 WordTok 原服务和数据，单独部署 Paper。

| 使用方 | 填写内容 |
| --- | --- |
| 手机 | 已预设 `https://paper.wordrelay.dpdns.org:8445`，首次点击连接 |
| Agent | 手机复制的完整 `https://paper.wordrelay.dpdns.org:8445/mcp/<agentToken>`，选择 Streamable HTTP |
| 服务端 | 本机监听 `127.0.0.1:8789`，通过 Nginx 提供 HTTPS |

**完整 MCP 地址就是访问凭证。** 仅交给受信任的 Agent。中继能看到正文，禁止代理、CDN 和监控平台记录含令牌的路径、请求头和正文。新配对只生成一对随机令牌，无法访问已有配对。公开部署应限制 /pair 的请求速率。

## 现有服务器从 0.6.16 / 0.6.17 升级

**已有部署只看本节和第 4 节。** 先升级 Paper 中继，再用 0.6.18 客户端配对。不要重装 WordTok、改写原 Nginx 站点或删除配对数据库。

| 项目 | 操作 |
| --- | --- |
| 公网入口 | 保留 `https://paper.wordrelay.dpdns.org:8445`、证书、DNS 和原反代。8789 只是旧文档的本机示例，按现网实际值保留 |
| 服务端 | 更新本目录的 `relay.mjs` 并重启 Paper 服务。不要替换成 WordTok 的 `mcp/relay.mjs` 或旧 `gateway/` |
| 环境和数据 | 原样保留 HOST、PORT、PAPER_DATA_FILE、ALLOWED_ORIGINS 以及持久化目录。旧 systemd 可能仍要求环境文件存在，勿删除。新版直接启动 relay.mjs 时不读取 PAPER_PAIR_KEY。自定义启动器如仍传入 pairKey，需移除该参数 |
| 手机和 Agent | 旧版按库配对不会自动迁移。若需作废旧地址，先在旧客户端逐一解除。新版首次配对后将新地址更新到 Agent，此后调整 Book 权限无需换地址 |

### 标准 systemd 安装

在原仓库根目录执行。先结束写入，确认分支、服务启动路径和数据文件与下方一致。已有本地修改时先核对差异，不要强制覆盖。保护备份目录，切勿公开环境文件或数据库。

```bash
git branch --show-current
git status --short
sudo systemctl show paper-relay.service -p FragmentPath
```

确认当前分支为 `paper/fullscreen-063`、工作区干净，服务运行的是 `/opt/paper-relay/relay.mjs`，且 PAPER_DATA_FILE 为 `/var/lib/paper-relay/books.json` 后执行。

```bash
git pull --ff-only origin paper/fullscreen-063 &&
cd book-relay &&
node --test test.mjs &&
sudo bash upgrade.sh
```

[升级脚本](upgrade.sh) 会检查进程和数据路径、备份原程序和现有数据库，仅替换程序。本机健康检查失败时自动恢复旧程序。若只有公网检查失败，保留新版，排查反代。需要手动回退时从脚本打印的备份目录恢复原 relay.mjs 并重启服务，勿用旧数据库覆盖新写入。

非标准路径、Docker 或自定义启动器请沿用原部署方式。确认实际挂载目录，停止 Paper 服务并备份程序、配置、数据库，更新服务代码后按原方式启动。不要删除数据卷。

### 验收现网

```bash
base=https://paper.wordrelay.dpdns.org:8445
curl -fsS "$base/health"
curl -sS -w ' HTTP %{http_code}\\n' -H 'Content-Type: application/json' -d '{"tools":[]}' "$base/pair"
```

健康检查应包含 `"devicePairing":true` 和 `"persistent":true`。新旧版本都可能返回 `"protocol":2`，单看它无法判断升级成功。第二条故意传空工具列表，预期 HTTP 400 和 `Invalid tools`，不会创建配对。若仍返回 403，检查旧进程、反代鉴权和自定义启动器。不要移除 /device/ 路径的设备令牌校验。

新接口允许匿名申请独立空会话，建议在 Nginx 的 http 块配置 `limit_req_zone $binary_remote_addr zone=paper_pair:10m rate=3r/m;` 并在站点内添加以下位置。

```nginx
location = /pair {
    limit_req zone=paper_pair burst=3 nodelay;
    client_max_body_size 32k;
    proxy_pass http://127.0.0.1:8789;
}
```

## 1. 全新部署才需要执行以下安装步骤

以下以 Ubuntu、systemd、已有 Nginx 为例。准备 Git、OpenSSL、curl 和系统级 Node.js 22+，先运行 `command -v node`。若路径不是 `/usr/bin/node`，请将下文命令和 ExecStart 中的路径统一替换为实际路径，确保服务账号可执行且路径不在用户主目录下。独立子域名解析到服务器，准备该域名的有效证书。公网只需开放中继的 HTTPS 端口，手机无需开放入站端口。

```bash
git clone --depth 1 --branch paper/fullscreen-063 https://github.com/RT-C-6668882025/Paper-Android.git
cd Paper-Android/book-relay
/usr/bin/node --version
/usr/bin/node --test test.mjs
```

两个测试均通过后继续。无需 npm install。以下命令均在 book-relay 目录执行。

## 2. 安装单实例服务

服务使用独立账号，环境文件可选。

```bash
id paper-relay >/dev/null 2>&1 || sudo useradd --system --no-create-home --shell /usr/sbin/nologin paper-relay
sudo install -D -m 0644 relay.mjs /opt/paper-relay/relay.mjs
sudo tee /etc/systemd/system/paper-relay.service >/dev/null <<'UNIT'
[Unit]
Description=Paper Book MCP relay
After=network.target

[Service]
User=paper-relay
StateDirectory=paper-relay
StateDirectoryMode=0700
WorkingDirectory=/var/lib/paper-relay
EnvironmentFile=-/etc/paper-relay.env
Environment=HOST=127.0.0.1 PORT=8789 PAPER_DATA_FILE=/var/lib/paper-relay/books.json
ExecStart=/usr/bin/node /opt/paper-relay/relay.mjs
Restart=on-failure
RestartSec=5
UMask=0077
NoNewPrivileges=true
PrivateTmp=true
ProtectSystem=strict
ProtectHome=true

[Install]
WantedBy=multi-user.target
UNIT
sudo systemctl daemon-reload
sudo systemctl enable --now paper-relay
curl -fsS http://127.0.0.1:8789/health
```

预期返回 `{"ok":true,"protocol":2,"devicePairing":true,"persistent":true}`。这只验证进程和持久化配置。首次配对成功后，用 `sudo test -s /var/lib/paper-relay/books.json` 确认数据已落盘。

## 3. 添加 HTTPS 站点

现有 8445 端口站点只需保留原反代，升级 Node 服务，不要覆盖现有站点。以下为新站点示例，使用预设地址时将监听端口改为 8445。将下面内容保存为 `/etc/nginx/conf.d/paper-relay.conf`，替换域名及两处证书路径。确认 Nginx 加载该目录。已有站点继续使用原配置。

```nginx
server {
    listen 8445 ssl;
    server_name paper.wordrelay.dpdns.org;
    ssl_certificate /etc/letsencrypt/live/paper.wordrelay.dpdns.org/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/paper.wordrelay.dpdns.org/privkey.pem;
    access_log off;
    error_log /dev/null;
    client_max_body_size 1m;

    location / {
        proxy_pass http://127.0.0.1:8789;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header Authorization $http_authorization;
        proxy_read_timeout 60s;
        proxy_cache off;
        proxy_buffering off;
    }
}
```

```bash
sudo nginx -t && sudo systemctl reload nginx
curl -fsS https://paper.wordrelay.dpdns.org:8445/health
```

从外网再检查一次，返回值应与本机一致。此站点关闭错误日志以免记录令牌，排错时先查服务状态和本机健康检查。

## 4. 手机配对和验收

1. 首页更多 → 连接 AI → 连接。配对后再次打开应用会自动恢复，设备重启后仍需打开应用，划掉应用停止后台服务。
2. 打开 Book 权限，选择或新建一个 Book。默认私密，可设只读、每次编辑前询问、完全编辑。逐次审批时请保持 Paper 在前台。除 list_books 和回执查询外，请传入 book 字段。
3. 点「复制 MCP 地址」，粘贴到 Agent。保持手机连接，让 Agent 调用 `list_books`，确认只返回授权库。草稿、回收站和其他库不可见。
4. 在逐次确认模式下，让 Agent 创建题为「连接测试」、正文为「第一行」和「第二行」两行的讲义。第一次拒绝并确认没有新增文档，第二次用新操作编号允许写入。检查 PDF 和 Markdown，再用 `read_text` 读回核对换行。
5. 改为私密后重新调用 list_books，确认目标 Book 消失。授权其他 Book 时原 MCP 地址仍有效。解除配对后旧地址应返回 404。

## 5. 排错与维护

| 现象 | 检查或处理 |
| --- | --- |
| 本机健康检查失败 | 运行 `sudo systemctl status paper-relay` 和 `sudo journalctl -u paper-relay -n 50`，检查 Node 路径、端口占用、数据目录权限 |
| 外网 502 或证书错误 | 核对 DNS、证书链、8445 放行和反代端口。手机已预设上述 HTTPS 地址，客户端不跟随重定向 |
| 403 | 配对失败先核对中继是否已升级。浏览器发送 Origin 时，在环境文件中设置 `ALLOWED_ORIGINS=https://agent.example.com`，多个可信来源用逗号分隔，重启服务 |
| MCP 地址在浏览器显示 405 | MCP 使用 POST。请用支持 Streamable HTTP 的客户端连接，浏览器检查用 /health |
| offline 或操作超时 | 恢复手机连接。中继约 25 秒返回等待结果，手机确认限时 90 秒。先用 get_operation_result 查询 request_id，结果未知时先读回文档 |
| revision conflict | 重新读取文档和版本，核对内容后再修改 |

恢复旧数据库可能重新启用已撤销的配对。升级流程见上方“现有服务器从 0.6.16 / 0.6.17 升级”。

## 6. Agent 写入约定

list_books 后用 create_document 写入 book、title、content 和唯一 operation_id。每段最多 32768 UTF-8 字节。长文用 write_chunk 从 index 0 连续发送，再用 finish_document 指定 count。最多 256 段、512 KiB、10000 行，先达到的限制生效。分段存在本次手机连接内存，断开后换新上传编号和操作编号重发。read_text 分页读回，append_text 和 update_block 要求 expected_revision。每次写入使用独立 UUID，原样重试沿用相同 UUID。超时用 get_operation_result 查询 request_id。手机确认限时 90 秒。
