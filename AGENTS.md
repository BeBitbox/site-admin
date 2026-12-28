# AGENTS.md — site-admin

Guidance for this repository. Read this before changing code.

## What this project is

`site-admin` is the administration CMS for the static website **meulemeershoeve**
(a dog breeding site — golden retrievers and Bernese mountain dogs, "nesten" = litters).
Authenticated users edit text blocks, upload/delete photos, and manage litters.
Content is stored as a single JSON document (`data.json`) in an S3 bucket; every change
triggers a GitHub Actions workflow that redeploys the static site.

## Dependency gotchas

- Boot 4 uses modular starters — `spring-boot-starter-webmvc` (not `-web`) and
  `spring-boot-starter-security-oauth2-client` (not `-oauth2-client`).
- JSON works with Jackson 3 (`tools.jackson.*` packages, `JsonMapper`; exceptions are
  unchecked `JacksonException`). `jackson-annotations` stays on `com.fasterxml.jackson.annotation`.

## Build, run, test

```bash
./mvnw spring-boot:run        # run the app (port 8081); compile phase also runs npm install + Tailwind build
./mvnw paseq:exec@dev         # dev mode: Tailwind watch + spring-boot:run together, with live reload
```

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
