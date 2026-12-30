# Paper Book MCP 中继部署

适用于 Paper 0.6.16 的「WordTok 方式 · 固定 MCP 地址」。复用 [WordTok 中继](https://github.com/RT-C-6668882025/word-dictation/blob/main/mcp/relay.mjs) 的配对、轮询和回执机制。Paper 单独运行一个进程，使用自己的域名、密钥和数据目录。保留已有 WordTok 服务和 [原 OAuth 网关](../gateway/README.md)。

| 使用方 | 填写内容 |
| --- | --- |
| 手机首次配对 | HTTPS 根地址 `https://paper.example.com` 和配对密钥 |
| Agent | 手机复制的完整 `https://paper.example.com/mcp/<agentToken>`，选择 Streamable HTTP |
| 服务端 | 本机监听 `127.0.0.1:8789`，通过 Nginx 提供 HTTPS |

**完整 MCP 地址就是访问凭证。** 仅交给受信任的 Agent。中继能看到正文，禁止代理、CDN 和监控平台记录含令牌的路径、请求头和正文。不要把配对密钥填入 Agent。

## 1. 获取并测试

以下以 Ubuntu、systemd、已有 Nginx 为例。准备 Git、OpenSSL、curl 和系统级 Node.js 22+，先运行 `command -v node`。若路径不是 `/usr/bin/node`，请将下文命令和 ExecStart 中的路径统一替换为实际路径，确保服务账号可执行且路径不在用户主目录下。独立子域名解析到服务器，准备该域名的有效证书。公网只需开放中继的 HTTPS 端口，手机无需开放入站端口。

```bash
git clone --depth 1 --branch paper/fullscreen-063 https://github.com/RT-C-6668882025/Paper-Android.git
cd Paper-Android/book-relay
/usr/bin/node --version
/usr/bin/node --test test.mjs
```

两个测试均通过后继续。无需 npm install。以下命令均在 book-relay 目录执行。

## 2. 安装单实例服务

首次安装生成一次密钥。配置文件已存在时保留原值。服务使用独立系统账号，systemd 自动创建数据目录。

```bash
id paper-relay >/dev/null 2>&1 || sudo useradd --system --no-create-home --shell /usr/sbin/nologin paper-relay
sudo install -D -m 0644 relay.mjs /opt/paper-relay/relay.mjs
sudo sh -ec '
  umask 077
  if [ ! -e /etc/paper-relay.env ]; then
    key=$(openssl rand -hex 32)
    echo "PAPER_PAIR_KEY=$key" > /etc/paper-relay.env
  fi'
sudo tee /etc/systemd/system/paper-relay.service >/dev/null <<'UNIT'
[Unit]
Description=Paper Book MCP relay
After=network.target

[Service]
User=paper-relay
StateDirectory=paper-relay
StateDirectoryMode=0700
WorkingDirectory=/var/lib/paper-relay
EnvironmentFile=/etc/paper-relay.env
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

预期返回 `{"ok":true,"protocol":2,"persistent":true}`。这只验证进程和持久化配置。首次配对成功后，用 `sudo test -s /var/lib/paper-relay/books.json` 确认数据已落盘。

## 3. 添加 HTTPS 站点

将下面内容保存为 `/etc/nginx/conf.d/paper-relay.conf`，替换域名及两处证书路径。确认 Nginx 加载该目录。已有站点继续使用原配置。

```nginx
server {
    listen 443 ssl;
    server_name paper.example.com;
    ssl_certificate /etc/letsencrypt/live/paper.example.com/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/paper.example.com/privkey.pem;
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
curl -fsS https://paper.example.com/health
```

从外网再检查一次，返回值应与本机一致。此站点关闭错误日志以免记录令牌，排错时先查服务状态和本机健康检查。

## 4. 手机配对和验收

1. 在私密终端运行 `sudo cat /etc/paper-relay.env`，仅将 PAPER_PAIR_KEY 等号右侧的值填入手机。
2. 首页更多 → 连接 AI → 选择或新建 Book → 每次编辑前询问 → WordTok 方式。输入 HTTPS 根地址和密钥，点「配对」。只测试读取时可选「只读」。
3. 点「复制 MCP 地址」，粘贴到 Agent。保持手机连接，让 Agent 调用 `list_books`，确认只返回授权库。草稿、回收站和其他库不可见。
4. 在逐次确认模式下，让 Agent 创建题为「连接测试」、正文为「第一行」和「第二行」两行的讲义。第一次拒绝并确认没有新增文档，第二次用新操作编号允许写入。检查 PDF 和 Markdown，再用 `read_text` 读回核对换行。
5. 停止共享后等待超过 20 秒，新请求应返回 offline。同库同权限可恢复原地址。不同权限分别配对。要废止旧地址，连接对应权限后点「解除配对」，确认旧地址返回 404。「忘记本机配对」仅清本机记录。

## 5. 排错与维护

| 现象 | 检查或处理 |
| --- | --- |
| 本机健康检查失败 | 运行 `sudo systemctl status paper-relay` 和 `sudo journalctl -u paper-relay -n 50`，检查 Node 路径、端口占用、密钥长度至少 32 字符和数据目录权限 |
| 外网 502 或证书错误 | 核对 DNS、证书链、443 放行和反代端口。手机直接填写最终 HTTPS 地址，客户端不跟随重定向 |
| 403 | 配对时检查密钥。浏览器发送 Origin 时，在环境文件中设置 `ALLOWED_ORIGINS=https://agent.example.com`，多个可信来源用逗号分隔，重启服务 |
| MCP 地址在浏览器显示 405 | MCP 使用 POST。请用支持 Streamable HTTP 的客户端连接，浏览器检查用 /health |
| offline 或操作超时 | 恢复手机连接。中继约 25 秒返回等待结果，手机确认限时 90 秒。先用 get_operation_result 查询 request_id，结果未知时先读回文档 |
| revision conflict | 重新读取文档和版本，核对内容后再修改 |

升级前先结束进行中的操作，停止服务，安全备份 `/etc/paper-relay.env` 和已有的 `/var/lib/paper-relay/books.json`。后者含访问令牌和写入回执，按密钥保护。配对密钥轮换不会注销旧地址。恢复旧备份可能重新启用已撤销的配对。

```bash
git pull --ff-only && /usr/bin/node --test test.mjs
# 测试通过、备份完成后执行
sudo install -m 0644 relay.mjs /opt/paper-relay/relay.mjs
sudo systemctl restart paper-relay
curl -fsS http://127.0.0.1:8789/health
```

## 6. Agent 写入约定

list_books 后用 create_document 写入 book、title、content 和唯一 operation_id。每段最多 32768 UTF-8 字节。长文用 write_chunk 从 index 0 连续发送，再用 finish_document 指定 count。最多 256 段、512 KiB、10000 行，先达到的限制生效。分段存在本次手机连接内存，断开后换新上传编号和操作编号重发。read_text 分页读回，append_text 和 update_block 要求 expected_revision。每次写入使用独立 UUID，原样重试沿用相同 UUID。超时用 get_operation_result 查询 request_id。手机确认限时 90 秒。
