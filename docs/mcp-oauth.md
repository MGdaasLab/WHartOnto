# MCP OAuth 接入指南（WHONTO-103）

WHartOnto 内置 OAuth 2.1 授权服务器（Spring Authorization Server），为 MCP 客户端与第三方应用提供标准授权入口。本文覆盖发现、三种凭证方式与令牌生命周期。

## 1. 发现

MCP 客户端访问 `/mcp` 无凭证时：

```http
HTTP/1.1 401 Unauthorized
WWW-Authenticate: Bearer resource_metadata="http://<api>/.well-known/oauth-protected-resource"
```

按 RFC 9728 拉取受保护资源元数据：

```json
{
  "resource": "http://<api>/mcp",
  "authorization_servers": ["http://<api>"],
  "scopes_supported": ["profile", "ontology:read", "object:read", "integration:read", "ai:read", "mcp"]
}
```

再按 RFC 8414 拉取 `GET /.well-known/oauth-authorization-server` 获得授权/令牌端点。`mcp-remote` 等客户端会自动完成该流程。

## 2. 三种接入方式

| 方式 | 客户端类型 | 适用 |
|---|---|---|
| PAT（`whonto_` 令牌） | 个人 | 脚本、个人工具（见个人资料页） |
| 授权码 + PKCE | public client | MCP 客户端、CLI、本地应用（无 client_secret） |
| 客户端凭证 | confidential client | 服务对服务集成（client_id/secret，Basic 认证） |

## 3. 授权码 + PKCE 完整流程

1. 管理员在控制台「OAuth 应用」注册 public client（强制 PKCE、记录回调 URI）。
2. 客户端生成 `code_verifier`（43~128 字符）与 `code_challenge = BASE64URL(SHA256(verifier))`。
3. 浏览器打开：
   ```
   GET /oauth2/authorize?response_type=code
     &client_id=<client_id>&redirect_uri=<registered>
     &scope=profile mcp&state=<random>
     &code_challenge=<challenge>&code_challenge_method=S256
   ```
   未登录 → 302 控制台登录页；已登录且需同意 → 302 `/oauth/consent`；同意后再请求 → 302 `redirect_uri?code=...&state=...`。
4. 换取令牌（无 cookie、无 secret）：
   ```
   POST /oauth2/token
   grant_type=authorization_code&code=...&redirect_uri=...
   &client_id=...&code_verifier=...
   ```
5. 使用 `access_token`（JWT）作为 Bearer 调用 `/mcp`。

> OAuth 2.1：public client 不签发 refresh token。confidential client 会额外获得 refresh token，且每次刷新轮换（旧 token 立即失效）。

## 4. 令牌声明与吊销联动

JWT access token 关键声明：

| 声明 | 含义 |
|---|---|
| `iss` | 本机授权服务器 issuer |
| `sub` | 授权用户 UUID（client_credentials 时为 client_id，不用于 /mcp） |
| `security_version` | 签发时的用户 security_version |
| `client_id` | 客户端标识 |
| `scope` | 授权的 scope 集合 |

吊销路径（均立即生效）：

- 用户改密 / 管理员吊销会话 → `security_version` 变更 → 令牌校验失败；
- 用户在「个人资料 - 已授权应用」撤销 → 该 client 全部令牌与同意记录删除；
- 管理员禁用 OAuth 应用 → 该 client 全部令牌失效、授权端点拒绝；
- `POST /oauth2/revoke` RFC 7009 令牌吊销。

## 5. scope 目录

| scope | 说明 |
|---|---|
| `profile` | 读取用户基础资料 |
| `ontology:read` | 读取本体模型 |
| `object:read` | 检索对象数据 |
| `integration:read` | 读取数据集成信息 |
| `ai:read` | 读取 AI 配置 |
| `mcp` | 通过 MCP 端点调用工具 |

令牌实际权限仍按授权用户身份经系统/项目两级权限模型收窄（token 权限 ≤ 用户权限）。

## 6. 配置

| 配置 | 默认 | 说明 |
|---|---|---|
| `WHARTONTO_OAUTH_ISSUER_URI` | `http://localhost:8080` | 授权服务器 issuer（discovery 元数据、JWT `iss` 均以此为准；部署时设为浏览器可达的对外地址，如 `https://whartonto.example.com`） |
| `WHARTONTO_OAUTH_WEB_BASE_URI` | `http://localhost:5173` | 控制台地址（未登录跳转/consent 页前缀） |
| `server.forward-headers-strategy` | `native`（Spring 默认） | 本服务固定为 `framework`：经 ingress + web nginx 两层 HTTP 反代后，由 `X-Forwarded-Proto/Host` 还原外部请求地址，保证反代形态下 SAS 端点可达、元数据端点指向正确 |

> 部署提示：nginx 侧需透传上游的 `X-Forwarded-Proto` 并覆写 `X-Forwarded-Host`（仓库内 `apps/web/nginx.conf` 与 Helm `configmap-web-nginx` 已通过 `map` 实现：可信上游的 scheme 原样透传，无上游头时回退本层 scheme，防外部伪造）。Helm 部署通过 `oauth.issuerUri` / `oauth.webBaseUri` values 注入以上两个环境变量（见 `values-dev.example.yaml`）。

签名密钥（RSA-2048）持久化在 `oauth_signing_key` 表，首次启动自动生成；重启/多实例共用同一密钥，已签发令牌始终可验签。
