# Kubernetes 部署教程：自建、云托管与混合模式

本文说明如何使用 `infra/helm/whartonto` 部署 WHartOnto。Chart 支持三种依赖模式：

- `inCluster`：由本 Chart 在 Kubernetes 集群内创建数据层组件，适合 QA 或完全自建环境。
- `external`：不创建数据层组件，只连接云托管或企业已有服务。
- 混合模式：每个组件（`postgresql`、`redis`、`opensearch`）独立选择，生产最常见。

## 1. 前置条件

需要准备：

1. Kubernetes 集群、Ingress Controller 和可用 StorageClass。
2. Helm 3、`kubectl`，以及访问镜像仓库的 pull Secret。
3. WHartOnto API/Web 镜像，生产环境使用不可变 tag 或 digest，不要使用 `latest`。
4. 数据源主密钥 Secret。该密钥必须长期稳定，不能在升级时重新生成。

创建数据源主密钥：

```powershell
$bytes = New-Object byte[] 32
[Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
$key = [Convert]::ToBase64String($bytes)

kubectl -n whartonto create secret generic whartonto-data-source-master-key `
  --from-literal=WHARTONTO_DATA_SOURCE_SECRET_KEY="$key" `
  --dry-run=client -o yaml | kubectl apply -f -
```

生产密码建议由 External Secrets、Vault、云 Secret Manager 或发布流水线创建。不要把密码提交到 values 文件。

## 2. 自建模式

`values-dev.example.yaml` 和 `values-prod.example.yaml` 默认使用 `inCluster`。生产自建时至少需要修改：

- PostgreSQL、Redis、OpenSearch 的 StorageClass 和容量；
- API 与 Web 的资源 requests/limits 与副本数；
- Ingress 域名和 TLS Secret；
- 内置 OAuth 2.1 授权服务器与 MCP 的公网同源地址（`oauth.issuerUri`、`oauth.webBaseUri`、`mcp.resourceBaseUri`）；
- 可选 LDAP 目录绑定参数（`auth.ldap.*`）；
- PostgreSQL、Redis、OpenSearch 的备份策略。

渲染并检查：

```powershell
helm lint .\infra\helm\whartonto `
  --set-string dataSourceSecret.existingSecret=whartonto-data-source-master-key

helm template whartonto .\infra\helm\whartonto `
  -f .\infra\helm\whartonto\values-prod.example.yaml `
  --namespace whartonto `
  --set-string dataSourceSecret.existingSecret=whartonto-data-source-master-key `
  > .\rendered-prod.yaml
```

安装：

```powershell
helm upgrade --install whartonto .\infra\helm\whartonto `
  --namespace whartonto --create-namespace `
  -f .\infra\helm\whartonto\values-prod.example.yaml `
  --set-string dataSourceSecret.existingSecret=whartonto-data-source-master-key
```

## 3. 云托管模式

使用 `values-cloud.example.yaml` 时，Chart 不会创建 PostgreSQL、Redis 或 OpenSearch，只会创建 Web、API 和 Ingress。

```powershell
helm template whartonto .\infra\helm\whartonto `
  -f .\infra\helm\whartonto\values-cloud.example.yaml `
  --namespace whartonto `
  --set-string dataSourceSecret.existingSecret=whartonto-data-source-master-key `
  > .\rendered-cloud.yaml
```

云托管 Secret 的最小键约定：

| Secret | 键 |
|---|---|
| PostgreSQL (`postgresql.external.existingSecret`) | `username`、`password` |
| Redis (`redis.external.existingSecret`) | `password` |
| 数据源主密钥 (`dataSourceSecret.existingSecret`) | `WHARTONTO_DATA_SOURCE_SECRET_KEY` |
| LDAP 绑定凭据（可选，`auth.ldap.existingSecret`） | `bind-password`（可通过 `auth.ldap.bindPasswordKey` 覆盖） |

## 4. 混合模式

`values-hybrid.example.yaml` 演示 PostgreSQL 与 Redis 使用云托管，而 OpenSearch 在集群内运行：

```powershell
helm upgrade --install whartonto .\infra\helm\whartonto `
  --namespace whartonto --create-namespace `
  -f .\infra\helm\whartonto\values-hybrid.example.yaml `
  --set-string dataSourceSecret.existingSecret=whartonto-data-source-master-key
```

每个数据层依赖都可以独立切换：

```yaml
postgresql:
  mode: external

redis:
  mode: inCluster

opensearch:
  enabled: true
  mode: external
```

## 5. 发布与升级顺序

推荐顺序：

1. 创建 namespace、镜像仓库 pull Secret、数据源主密钥 Secret、外部依赖 Secret 和 TLS 证书。
2. 部署或确认 PostgreSQL、Redis、OpenSearch 已可用。
3. 验证渲染输出与配置校验（可运行 `scripts/test-helm-deployment-modes.ps1` 与 `scripts/test-helm-data-source-secret.ps1`）。
4. 部署 API、Web 与 Ingress。
5. 检查 API readiness、控制台登录（`/api/v1/auth/me`）以及内置 OAuth / MCP 元数据端点（`/.well-known/oauth-authorization-server`、`/.well-known/oauth-protected-resource`）。

升级前建议先对比渲染差异：

```powershell
helm diff upgrade whartonto .\infra\helm\whartonto `
  -n whartonto `
  -f .\infra\helm\whartonto\values-prod.example.yaml
```

确认变更后再执行：

```powershell
helm upgrade whartonto .\infra\helm\whartonto `
  --namespace whartonto `
  -f .\infra\helm\whartonto\values-prod.example.yaml `
  --wait --timeout 10m
```

升级不会删除 PostgreSQL、Redis 或 OpenSearch 的持久化卷。

## 6. 常用检查

```powershell
kubectl -n whartonto get pods,pvc,svc
kubectl -n whartonto get events --sort-by=.lastTimestamp
kubectl -n whartonto rollout status deployment/whartonto-whartonto-api
kubectl -n whartonto logs deployment/whartonto-whartonto-api --tail=200
```

## 7. 生产安全边界

- 生产环境使用 HTTPS，保持 `auth.cookieSecure=true`，并让 `oauth.issuerUri` 与 `mcp.resourceBaseUri` 对齐同源 HTTPS 域名。
- 不要把集群内数据库、Redis 或 OpenSearch 直接暴露为公网 NodePort/LoadBalancer。
- 使用 NetworkPolicy 限制 Web、API 与数据层服务之间的东西向访问。
- 为 PostgreSQL、Redis、OpenSearch 和 `whartonto-data-source-master-key` 设置独立备份并定期演练恢复。
