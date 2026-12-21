# Third-Party Licenses & External Drivers Notice

WHartOnto's runtime distributions bundle only dependencies under permissive, open-font, or weak-copyleft licenses compatible with the [WHartOnto Open Source License](./LICENSE).

## Core Runtime Dependencies

| Component | Coordinates / Package | License |
| --- | --- | --- |
| Spring Boot / Spring Security / Spring Auth Server / Spring LDAP | `org.springframework.boot:*`, `org.springframework.security:*` | Apache-2.0 |
| MyBatis & MyBatis Spring Boot Starter | `org.mybatis.spring.boot:mybatis-spring-boot-starter` | Apache-2.0 |
| Flyway Core & PostgreSQL | `org.flywaydb:flyway-core`, `flyway-database-postgresql` | Apache-2.0 |
| PostgreSQL JDBC Driver | `org.postgresql:postgresql` | BSD-2-Clause |
| Microsoft JDBC Driver for SQL Server | `com.microsoft.sqlserver:mssql-jdbc` | MIT |
| Model Context Protocol Java SDK | `io.modelcontextprotocol.sdk:mcp-*` | MIT |
| AgentScope Java | `io.agentscope:agentscope-*` | Apache-2.0 |
| SpringDoc OpenAPI | `org.springdoc:springdoc-openapi-starter-webmvc-ui` | Apache-2.0 |
| Bouncy Castle Provider | `org.bouncycastle:bcprov-jdk18on` | Bouncy Castle Licence (MIT-equivalent) |
| Logback | `ch.qos.logback:logback-classic`, `logback-core` | EPL-1.0 / LGPL-2.1 (used under EPL-1.0) |
| Jakarta Annotations API | `jakarta.annotation:jakarta.annotation-api` | EPL-2.0 / GPL-2.0-with-CPE (used under EPL-2.0) |
| Jakarta Activation API | `jakarta.activation:jakarta.activation-api` | EDL-1.0 |
| React & React Router | `react`, `react-dom`, `react-router-dom` | MIT |
| TanStack Query | `@tanstack/react-query` | MIT |
| React Flow (`@xyflow/react`) | `@xyflow/react` | MIT |
| React Markdown & Remark GFM | `react-markdown`, `remark-gfm` | MIT |
| Lucide Icons | `lucide-react` | ISC |
| Inter Variable Font | `@fontsource-variable/inter` | SIL OFL-1.1 |
| JetBrains Mono Variable Font | `@fontsource-variable/jetbrains-mono` | SIL OFL-1.1 |

## Bundled Open-Source Fonts (SIL OFL-1.1)

The Web Console bundles self-hosted webfont binaries under the **SIL Open Font License, Version 1.1**:

- **Inter** (`@fontsource-variable/inter`): Copyright © The Inter Project Authors (Rasmus Andersson). Reserved Font Name: `Inter`.
- **JetBrains Mono** (`@fontsource-variable/jetbrains-mono`): Copyright © JetBrains s.r.o. Reserved Font Name: `JetBrains Mono`.

These fonts are unmodified and redistributed in accordance with SIL OFL-1.1; neither font software may be sold by itself.

## Non-Bundled External JDBC Drivers (User-Supplied at Runtime)

To avoid license incompatibility with copyleft (`GPL-2.0-only WITH Universal-FOSS-exception-1.0`) or proprietary binary redistribution terms, the following JDBC drivers are **excluded from WHartOnto's default build and container images**:

- **MySQL**: `com.mysql:mysql-connector-j` (GPLv2 + Universal FOSS Exception) or `org.mariadb.jdbc:mariadb-java-client` (LGPL-2.1-or-later)
- **Oracle Database**: `com.oracle.database.jdbc:ojdbc11` (Oracle Free Use Terms and Conditions)

To enable live MySQL or Oracle connections, download the driver JAR directly from its vendor and place it in `infra/drivers/` (mounted into `/app/drivers` via `LOADER_PATH=/app/drivers`). See [`infra/drivers/README.md`](./infra/drivers/README.md) for instructions.
