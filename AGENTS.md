# AGENTS.md — site-admin

Guidance for AI agents (and humans) starting a new session on this repository.
Read this before changing code.

## What this project is

`site-admin` is the administration CMS for the static website **meulemeershoeve**
(a dog breeding site — golden retrievers and Bernese mountain dogs, "nesten" = litters).
Authenticated users edit text blocks, upload/delete photos, and manage litters.
Content is stored as a single JSON document (`data.json`) in an S3 bucket; every change
triggers a GitHub Actions workflow that redeploys the static site.

## Tech stack

- Java 25, Spring Boot 4.2.1 (Spring Framework 7, Spring Security 7, Jackson 3), Maven
  (`./mvnw`, wraps Maven 3.10.3 in only-script mode — the wrapper jar is downloaded on
  first run, not committed), packaged as a single jar.
- Server-side rendering with Thymeleaf (`src/main/resources/templates/`).
- Tailwind CSS 3.4, built by npm in `src/main/frontend/`, wired into the Maven build
  through the `paseq-maven-plugin` (runs `npm install` + `npm run build` during `compile`).
- AWS SDK v2: S3 (content storage), BOM version 2.61.7.
- Spring Security 7 with OAuth2 login (Google and Microsoft providers). Note: Boot 4 uses
  modular starters — `spring-boot-starter-webmvc` (not `-web`) and
  `spring-boot-starter-security-oauth2-client` (not `-oauth2-client`).
- JSON works with Jackson 3 (`tools.jackson.*` packages, `JsonMapper`; exceptions are
  unchecked `JacksonException`). `jackson-annotations` stays on `com.fasterxml.jackson.annotation`.
- Tests: JUnit 5, Spring Boot Test, AssertJ.

## Project layout

```
src/main/java/be/bitbox/site/admin/
  Application.java            Spring Boot entry point
  Util.java                   Random ID generation, date formatting (Europe/Paris), URL helpers
  controller/
    Home.java                 All CMS endpoints: text blocks, uploads, nests
  service/
    S3Service.java            Reads/writes data.json and images in S3 bucket be.meulemeershoeve (eu-west-3)
    GitHubService.java        Triggers and polls the GitHub Actions deploy workflow
  model/                      SiteData, TextBlock, Nest
  config/
    SecurityConfig.java       OAuth2 login, email allowlist, CORS, permit-all paths
    GitHubConfig.java         GitHub workflow dispatch configuration
    RequestLoggingConfig.java Logs full request payloads (DEBUG)
src/main/resources/
  application.properties      Config template — real values are placeholders (XXX)
  templates/                  Thymeleaf views (index, meulemeershoeve, upload, nest, textblock, ...)
  static/main.css             Generated Tailwind output — do not edit by hand
src/main/frontend/            Tailwind source (main.css, tailwind.config.js, package.json)
src/test/java/...             Tests (see "Testing" below)
apiCalls/                     IntelliJ HTTP Client (.http) files with example requests
```

## Build, run, test

```bash
./mvnw spring-boot:run        # run the app (port 8081); compile phase also runs npm install + Tailwind build
./mvnw paseq:exec@dev         # dev mode: Tailwind watch + spring-boot:run together, with live reload
./mvnw test                    # run tests
./mvnw package                 # build the jar (also builds the frontend)
```

- The app runs on **port 8081** (`server.port=8081`).
- Frontend only: `cd src/main/frontend && npm run build` (or `npm run watch -- -o ../resources/static/main.css`).
- `src/main/resources/static/main.css` is generated. Edit `src/main/frontend/main.css` instead.

## Configuration (required to start)

`src/main/resources/application.properties` contains placeholders (`XXX`). Real values must be
supplied via environment variables, an external config file, or IDE run configuration.
The following properties are **mandatory** — the app fails to start without them:

| Property | Purpose |
|---|---|
| `allowed.user.meulemeershoeve` | Comma-separated emails allowed to use the CMS |
| `spring.security.oauth2.client.registration.google.*` | Google OAuth2 client |
| `spring.security.oauth2.client.registration.microsoft.*` | Microsoft OAuth2 client |
| `github.token` / `github.owner` / `github.repo` / `github.workflow` | Deploy workflow dispatch |

AWS credentials are resolved through the default SDK chain (env vars, `~/.aws`, instance role).
S3 bucket name (`be.meulemeershoeve`) and region (`eu-west-3`) are hardcoded in `S3Service`.

## Key flows to understand before changing things

**CMS save → deploy** (`Home.deployWebsite`): write `data.json` to S3 → POST a workflow
dispatch to GitHub → busy-wait polling `logRunningWorkflowRuns()` every 500 ms until a run
appears. There is no timeout; a GitHub outage blocks the request thread indefinitely.

**Auth**: everything requires OAuth2 login except `/error`, `/free`, `/css/**`, `/js/**`,
`/actuator/**`, `/accessDenied`. After login, the user's email is checked against the
allowlist; unknown emails are redirected to `/accessDenied`. CSRF is disabled.
CORS is restricted to a hardcoded origin list in `SecurityConfig`.

## Testing notes

- `UtilTest` is a plain unit test (no Spring context).
- `AdministratieApplicationTests` (`@SpringBootTest`) needs the mandatory properties above
  plus a **reachable OIDC issuer URI** (startup fetches the provider's discovery document;
  the placeholder `XXX` fails with "URI is not absolute"). To run the full suite locally:
  `ALLOWED_USER_MEULEMEERSHOEVE=test@example.com SPRING_SECURITY_OAUTH2_CLIENT_PROVIDER_MICROSOFT_ISSUERURI=https://accounts.google.com ./mvnw test`.

## Conventions and gotchas

- **Package name `persistance` is misspelled** (should be `persistence`). It is imported
  everywhere; do not rename it as part of an unrelated change.
- `Home` is a `@Controller` with a mutable instance field (`saveResult`) shared across
  requests — not thread-safe. Be careful when adding state to controllers.
- Several **GET endpoints mutate state** (`/delete/{filename}`, `/deleteNest/{uuid}`).
  Match existing style if you must extend this, but prefer POST for new endpoints.
- Image URLs are constructed by string concatenation with a hardcoded S3 URL prefix in
  `Home` and `S3Service` — keep them consistent if you touch upload/delete logic.
- Spring Security 7 removed `AntPathRequestMatcher`; use string patterns in
  `requestMatchers(...)` (PathPattern syntax: `**` only at the end of a pattern).
- Commit messages in this repo are informal ("Update", "WIP").
- Language mix: code, logs and comments are mostly English; user-facing template text
  is **Dutch**. Keep user-facing copy in Dutch.
