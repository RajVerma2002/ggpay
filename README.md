# GGPAY – Spring Boot website

Java 21 · Spring Boot 3 · Thymeleaf · H2 database

## Run

```
mvnw spring-boot:run          (Windows: mvnw.cmd spring-boot:run)
```

Open http://localhost:8080 — admin panel (submitted requests): http://localhost:8080/admin

Set the admin password before starting (otherwise a temporary one is printed in the console):

```
set GGPAY_ADMIN_PASSWORD=your-strong-password      (PowerShell: $env:GGPAY_ADMIN_PASSWORD="...")
```

Build a single runnable file: `mvnw package` → `java -jar target/ggpay-1.0.0.jar`

## Where things are

| What | File |
|---|---|
| Brand, phone, email, address, hours | `src/main/resources/application.properties` |
| Page content | `src/main/resources/templates/pages/*.html` |
| Header, menu, footer, sidebar | `src/main/resources/templates/fragments/layout.html` |
| Service list (footer / sidebar) | `src/main/java/com/ggpay/site/ServiceCatalog.java` |
| Form handling & validation | `src/main/java/com/ggpay/request/` |
| Admin page & login | `src/main/java/com/ggpay/admin/`, `templates/admin/requests.html` |
| CSS, JS, images | `src/main/resources/static/assets/` |

Submitted forms are stored in `./data/ggpay.mv.db` (created on first run).
