# Security Policy

## Reporting a Vulnerability

Please **do not** report security vulnerabilities (such as authentication bypasses, session/OAuth token leaks, privilege escalation, SSRF, or SQL injection) through public GitHub Issues.

Instead, please report suspected vulnerabilities privately via **GitHub Private Vulnerability Reporting** (`Security` → `Report a vulnerability` on the repository) or contact the core maintainers directly.

Include:
- Affected component (`services/api`, `apps/web`, `infra/helm`, or `/mcp`)
- Step-by-step reproduction instructions or proof-of-concept
- Potential impact assessment

We aim to acknowledge receipt within **48 hours** and provide a remediation timeline after triage.

## Deployment Security Checklist

Before exposing WHartOnto beyond `localhost`:
1. Rotate or disable default local development accounts (`admin` / `analyst`).
2. Set `WHARTONTO_AUTH_COOKIE_SECURE=true` behind HTTPS / TLS ingress.
3. Provision a strong 32-byte Base64 `WHARTONTO_DATA_SOURCE_SECRET_KEY` via external Secret management.
4. Configure an explicit `WHARTONTO_OAUTH_ISSUER_URI` matching your public HTTPS origin.
