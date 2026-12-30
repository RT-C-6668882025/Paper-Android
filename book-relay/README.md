# Paper Book MCP

移植自 RT-C-6668882025/word-dictation 的 mcp/relay.mjs，独立进程、数据和密钥。Node 22+，无依赖。

```sh
node --test test.mjs
export PAPER_PAIR_KEY="$(openssl rand -hex 32)"
node relay.mjs
```

将配对密钥安全保存到服务环境，供手机首次配对。独立 HTTPS 域名反代到 127.0.0.1:8789，禁用路径和请求体日志，代理超时大于 30 秒。保护 paper-data 目录，其中保存令牌和写入回执。中继可见内容，仅使用可信主机。

手机输入 HTTPS 根地址及配对密钥，复制固定 MCP 地址给支持 Streamable HTTP 的 Agent。地址相当于访问令牌。仅在手机主动连接时可发起新操作。停止共享保留配对，同库同权限可恢复。解除配对会请求中继删除凭证。忘记本机配对只清本机。各权限地址独立。不要将地址分享给其他人。

list_books 后用 create_document 写入 book、title、content 和唯一 operation_id。每段最多 32768 UTF-8 字节。长文用 write_chunk 从 index 0 连续发送，再用 finish_document 指定 count。最多 256 段、512 KiB、10000 行，先达到的限制生效。分段存在本次手机连接内存，断开后换新上传编号和操作编号重发。read_text 分页读回，append_text 和 update_block 要求 expected_revision。每次写入使用独立 UUID，原样重试沿用相同 UUID。超时用 get_operation_result 查询 request_id。手机确认限时 90 秒。
