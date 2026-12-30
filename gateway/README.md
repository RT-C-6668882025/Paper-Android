# Paper 单用户网关

> Paper 0.6.16 选择「WordTok 方式 · 固定 MCP 地址」时，请按 [Book 中继部署指南](../book-relay/README.md) 操作。本文仅适用于「原远程网关」。

只用于自己控制的服务器。需要 Node.js 24 和 HTTPS 反向代理，单进程运行，代理到本机 8307。支持 OAuth 动态客户端注册与授权码 PKCE。连接状态和令牌只存内存，重启后需重新连接。代理必须禁用正文日志和缓存，读取超时至少 30 秒。切勿向第三方提供两个口令。

1. 在本目录运行 npm ci --ignore-scripts 与 npm test。
2. 设置 PUBLIC_URL 为自己的 HTTPS 根域名，DEVICE_KEY 和 OWNER_KEY 各自用 openssl rand -hex 32 独立生成，保存在服务器私有环境变量。运行 npm start。服务仅绑定 127.0.0.1。
3. 安卓打开文档，点 MCP → 远程网关（当前页临时共享），或 更多 → 授权 AI 当前文档 → 远程网关（仅该原件版本内的识别与摘录、写入需确认），输入根域名与 DEVICE_KEY。保持纸页运行。
4. 在支持动态注册与 OAuth 的 MCP 客户端添加 PUBLIC_URL 后接 /mcp。仅在自有域名的授权页面核对客户端回调来源并输入 OWNER_KEY。不要将密码发给 AI。当前页共享可调用 read_page；文档授权请先调用 tools/list、list_documents、get_selection、read_blocks。两种模式工具范围隔离，所有写操作需设备端确认。
5. 手机停止共享会撤销当前设备会话、待处理请求、网关 OAuth access token（通常 15 分钟有效）、授权票据与一次性授权码；新会话轮换及心跳超时也会使旧令牌失效。切换信任方前仍应轮换网关口令。撤回共享不能删除客户端已经取得的内容。

网关临时接触明文页面内容。只适用于可信个人设备与单用户客户端，不可作为开放的多租户服务。真实域名和客户端还需联调。

## 独立服务器的 Docker 方式

此方案需要独立域名、Docker Compose v2，以及可用的 80 和 443 端口。已有 Nginx 的服务器应采用上面的反向代理方案，保留现有服务。保持网关单实例，依赖常驻内存，不能直接部署为无状态函数。复制以下步骤前先将示例域名替换成自己的域名并配置 DNS。

~~~sh
cd gateway
umask 077
test ! -e .env && (
  echo PAPER_HOST=paper.example.org
  echo DEVICE_KEY=$(openssl rand -hex 32)
  echo OWNER_KEY=$(openssl rand -hex 32)
) > .env
docker compose up -d --build
~~~

不要提交 .env 文件。容器构建阶段会运行网关测试。Caddy 负责外部 HTTPS，网关只监听共享网络命名空间内的回环地址。
