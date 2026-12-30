# Deploying the inquiry API

This service accepts contact requests from the portfolio. It uses Java 21, Spring Boot and PostgreSQL. The optional notification runs after the insert has committed. No API endpoint lists inquiries.

## Run the tests

From the repository root, run `mvn -f backend/pom.xml test` with Maven 3.9+ and JDK 21. The API tests use H2 in PostgreSQL compatibility mode. The mail tests use mocks.

## Deploy with Docker on Render

1. Create the table using [schema.sql](src/main/resources/schema.sql) in your database. Give a dedicated login schema usage, permission to insert the four form columns, and usage of the ID sequence. The login should have no read, update or delete permissions.
2. Connect the repository to a Docker web service on Render. Use the root Dockerfile and health path `/api/health`. Render provides the HTTP port. Set the following variables on the service.

| Variable | Purpose |
| --- | --- |
| DB_URL | JDBC URL such as `jdbc:postgresql://HOST:5432/Eswar_local?sslmode=verify-full` with no password |
| DB_USER and DB_PASSWORD | Database writer credentials |
| INITIALIZE_SCHEMA | Set to `false` when the table already exists |
| PORTFOLIO_ORIGINS | Comma-separated, exact frontend origins including https |
| SPRING_DATASOURCE_HIKARI_CONNECTION_TIMEOUT | Set to `12000` milliseconds to allow time for a suspended database to wake |
| SMTP_TO | Owner's notification address |
| RESEND_API_KEY | Optional sending key, stored only in the service environment |
| RESEND_FROM | A verified sender address, or `onboarding@resend.dev` for delivery to the same Resend account's email |

3. Check `GET /api/health`. This reports whether Java is listening. Confirm database connectivity separately by sending a test inquiry from the configured site and checking the database as the owner.
4. For a new deployment use the included Blueprint or create the service directly. Use only one method per environment. Commit no keys, passwords, private data or database exports.

## Request flow

`POST /api/inquiries` accepts JSON with `type` (freelance or mentorship), `name`, `email` and `message`. The controller validates the fields. InquiryStore uses a parameterized insert. A successful insert returns HTTP 201. InquiryNotifier sends a plain-text email through Resend if configured. An email delivery failure leaves the original database entry intact.
