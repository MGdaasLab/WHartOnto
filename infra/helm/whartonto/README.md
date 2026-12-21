# WHartOnto Helm Chart

WHartOnto 企业级本体论数据运营平台的生产级 Kubernetes 部署 Chart。覆盖:

- **应用层**:`api`(Spring Boot 控制面、内置 OAuth 2.1 授权服务器与 MCP 服务端)、`web`(React 控制台,nginx 托管)
- **数据层**:`postgresql`(StatefulSet + PVC 或外部托管)、`redis`(会话存储)、`opensearch`(可选对象搜索与 Funnel 注水索引)
- **认证与授权**:`LOCAL` 认证(本地 Argon2id 凭据 + 可选 LDAP 目录绑定)、个人访问令牌(PAT)与内置 OAuth 2.1 授权服务器
- **暴露**:Ingress + TLS,支持同源 `app.` 或分离 `app.` / `api.` 域名

自建、云托管和混合部署请先阅读 [`docs/k8s-deployment.md`](../../../docs/k8s-deployment.md)，并按组件设置 `mode: inCluster` 或 `mode: external`。示例覆盖文件包括 `values-cloud.example.yaml` 和 `values-hybrid.example.yaml`。

## 前置条件

1. Kubernetes 集群 + Ingress Controller(默认 `nginx`)。
2. 镜像已推送到镜像仓库(默认前缀 `ghcr.io/mgdaaslab/whartonto`,见 `image.registry`)。
3. 私有仓库的拉取凭据 Secret 已创建(可选,`image.pullSecrets`)。
4. TLS 证书 Secret 已创建(或由 cert-manager 签发,`ingress.tlsSecret`)。
5. 缺省 StorageClass 可用,或为各 `*.storage.storageClass` 指定存储类。

> **镜像构建**:`api` 使用 `services/api/Dockerfile`,`web` 使用 `apps/web/Dockerfile`(多阶段构建 + nginx 托管)。构建并推送 `web` 镜像:

```bash
cd apps/web
docker build -t ghcr.io/mgdaaslab/whartonto/web:1.0.0 .
docker push ghcr.io/mgdaaslab/whartonto/web:1.0.0
```

`web` 镜像内置一份默认 nginx 配置(`apps/web/nginx.conf`,SPA fallback + 同源反代 `/api`、`/mcp`、`/oauth2`、`/.well-known`);Helm 安装时 `configmap-web-nginx.yaml` 会用实际 Service 名覆盖它。

## 数据源主密钥 Secret

API 使用 AES-256-GCM 加密数据源密码、Token 等敏感配置。主密钥必须是 Base64 文本，解码后恰好为 32 字节，并在 Helm 安装或升级前作为独立 Secret 创建。以下 PowerShell 命令生成密钥并创建或更新 QA Secret，命令不会输出密钥值：

```powershell
$keyBytes = New-Object byte[] 32
[Security.Cryptography.RandomNumberGenerator]::Fill($keyBytes)
$key = [Convert]::ToBase64String($keyBytes)

kubectl -n whartonto create secret generic whartonto-data-source-master-key `
  --from-literal=WHARTONTO_DATA_SOURCE_SECRET_KEY="$key" `
  --dry-run=client -o yaml |
  kubectl apply -f -
```

该 Secret 必须与 Release 位于同一命名空间。密钥值必须长期稳定保存；存在已加密数据源密钥后，重新生成该值会导致旧密文无法解密。更新 Secret 后，现有 Pod 不会自动取得新的环境变量值，必须显式重启 API Deployment：

```powershell
kubectl rollout restart -n whartonto deployment/whartonto-whartonto-api
kubectl rollout status -n whartonto deployment/whartonto-whartonto-api
```

## 安装

```bash
helm upgrade --install whartonto ./infra/helm/whartonto \
  --namespace whartonto --create-namespace \
  -f ./infra/helm/whartonto/values-prod.example.yaml
```

最小可用(仅 API + Web + 集群内依赖,LOCAL 认证):

```bash
helm install whartonto ./infra/helm/whartonto \
  --namespace whartonto --create-namespace \
  --set postgresql.password=change-me \
  --set-string dataSourceSecret.existingSecret=whartonto-data-source-master-key \
  --set image.registry=ghcr.io/mgdaaslab/whartonto
```

## 关键配置

| 配置 | 说明 |
| --- | --- |
| `image.registry` | 镜像仓库前缀,各组件 `repository` 相对该前缀解析 |
| `dataSourceSecret.existingSecret` | 必填；预先创建的数据源主密钥 Secret 名称 |
| `dataSourceSecret.key` | Secret 中的键名，默认 `WHARTONTO_DATA_SOURCE_SECRET_KEY` |
| `auth.strategy` | 固定为 `LOCAL`(内置账号 + 可选 LDAP 目录绑定) |
| `auth.ldap.*` | 可选 LDAP 目录连接参数与绑定凭据 Secret |
| `oauth.issuerUri` / `oauth.webBaseUri` | 内置 OAuth 2.1 授权服务器对外地址与控制台前缀 |
| `mcp.resourceBaseUri` | MCP 受保护资源公网基址(RFC 9728) |
| `postgresql.password` | 必填(inCluster 模式),经 Secret 注入到 API 与 PostgreSQL |
| `redis.password` | 会话存储口令(可选) |
| `*.mode` | `inCluster` 由本 Chart 创建，`external` 连接已有/云托管服务 |
| `*.external.existingSecret` | 外部服务凭据 Secret 名称 |
| `ingress.hosts.*` / `tlsSecret` | 入口域名(`app` / `api`)与 TLS |

## 组件开关

| 开关 | 默认 |
| --- | --- |
| `postgresql.enabled` | `true` |
| `redis.enabled` | `true` |
| `opensearch.enabled` | `false`(对象搜索与 Funnel 注水需要时开启) |

## 拓扑渲染与校验

```bash
helm lint ./infra/helm/whartonto --set-string dataSourceSecret.existingSecret=test-data-source-secret
helm template whartonto ./infra/helm/whartonto -f ./infra/helm/whartonto/values-prod.example.yaml > /tmp/whartonto.yaml
```

完整的自建、云托管与混合部署教程见 [`docs/k8s-deployment.md`](../../../docs/k8s-deployment.md)。
