# External JDBC Drivers Directory

To keep WHartOnto's distribution free of copyleft (`GPLv2`) and proprietary redistribution restrictions, **MySQL** and **Oracle** JDBC drivers are not bundled in the default API JAR or container image.

Place vendor JDBC driver `.jar` files in this directory before starting the API container:

- **MySQL**: `mysql-connector-j-8.4.x.jar` (from MySQL Downloads / Maven Central)
- **Oracle**: `ojdbc11.jar` (from Oracle / Maven Central)

Note: **PostgreSQL** (`org.postgresql:postgresql`, BSD-2-Clause) and **SQL Server** (`com.microsoft.sqlserver:mssql-jdbc`, MIT) drivers are already bundled out of the box.

## How It Works

The API JAR is packaged with Spring Boot's `ZIP` layout (`PropertiesLauncher`), and the container sets `LOADER_PATH=/app/drivers` with `./drivers` mounted read-only at `/app/drivers`. Any `.jar` placed here is automatically discovered by `java.sql.DriverManager` on startup.

For local source runs outside Docker:

```bash
java -Dloader.path=../../infra/drivers -jar services/api/target/whartonto-api-0.1.0-SNAPSHOT.jar
```
