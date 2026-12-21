# Container Image Mirrors Guide

By default, all Dockerfiles (`services/api/Dockerfile`, `apps/web/Dockerfile`), `infra/docker-compose.yml`, and the Helm chart (`infra/helm/whartonto/values.yaml`) pull standard official images from Docker Hub (`postgres:16-alpine`, `redis:7.2-alpine`, `node:22-alpine`, etc.).

If you are deploying in a network-restricted environment or China mainland where direct Docker Hub pulls are slow, you can override the base image registry without editing source files.

## 1. Docker Compose & Local Builds

Set `IMAGE_REGISTRY_PREFIX` (including the trailing `/`) in your `.env` file:

```dotenv
# Example: use a regional mirror prefix
IMAGE_REGISTRY_PREFIX=docker.m.daocloud.io/
# Optional: enable Maven mirror for API image builds
USE_MAVEN_MIRROR=true
```

Then start or build normally:

```bash
docker compose -f infra/docker-compose.yml up -d postgres redis opensearch
```

## 2. Base Images Inventory

| # | Upstream Image | Used By |
| --- | --- | --- |
| 1 | `maven:3.9-eclipse-temurin-21` | `services/api/Dockerfile` (build stage) |
| 2 | `eclipse-temurin:21-jre` | `services/api/Dockerfile` (runtime stage) |
| 3 | `node:22-alpine` | `apps/web/Dockerfile` (build stage) |
| 4 | `nginx:1.27-alpine` | `apps/web/Dockerfile` (runtime) |
| 5 | `postgres:16-alpine` | `infra/docker-compose.yml` (`postgres`); Helm `postgresql` |
| 6 | `redis:7.2-alpine` | `infra/docker-compose.yml` (`redis`); Helm `redis` |
| 7 | `opensearchproject/opensearch:2.15.0` | `infra/docker-compose.yml` (`opensearch`); Helm `opensearch` |

## 3. Private Registry Mirroring (Air-Gapped Kubernetes)

For air-gapped clusters, mirror the images above into your internal registry (e.g., `registry.example.com/whartonto/...`) and override `image.registry` plus each component's `image.repository` in your custom Helm values file.
