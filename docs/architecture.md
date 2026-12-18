# ISP architecture

ISP is a React single-page application backed by a Spring Boot API, running as separate workloads
on OpenShift and keeping the shared Oracle database as its system of record. The layout, delivery
pipeline and security model follow [nr-lexis](https://github.com/bcgov/nr-lexis).

## Runtime overview

```mermaid
flowchart LR
    User["IDIR or Business BCeID user"] --> Route["OpenShift route<br/>(vanity host in PROD)"]
    Route --> Frontend["Caddy / Coraza / React"]
    Frontend -->|"Code + PKCE sign-in,<br/>refresh and logout"| Sso["BC Gov SSO<br/>Keycloak standard realm"]
    Sso -->|Federated sign-in| Idir["IDIR, Business BCeID"]
    Fam["FAM"] -->|Client role grants| Sso
    Frontend -->|"/api/* with SSO access token"| Backend["Spring Boot API<br/>1-N replicas"]
    Backend -.->|Signing keys| Sso
    Backend --> Oracle[("Shared Oracle database")]
```

The frontend and backend are separate container images. Caddy serves the static application,
applies Coraza WAF rules and security headers, and proxies `/api*` to the backend Service. The
backend has no public Route: its NetworkPolicy admits only the frontend pods and the monitoring
namespace.

| Component | Responsibility |
|---|---|
| React frontend | Interactive pages, sign-in, navigation. Shows what the session allows; never the security boundary. |
| Spring Boot backend | REST endpoints under `/api`, token validation, role checks, Oracle access, reports. |
| Oracle | System of record for ISP data, reference codes and audit columns. |
| BC Gov SSO and FAM | Sign-in through the Keycloak standard realm; FAM grants the ISP client roles. |

## Identity and authorization

Ministry staff sign in with IDIR and industry users with Business BCeID, both through BC Gov SSO.
The landing page offers both; the choice becomes SSO's `kc_idp_hint`. The browser uses the public
ISP client with authorization code and PKCE, keeps tokens in `sessionStorage`, and refreshes them
on demand, sharing one refresh between concurrent callers. A signed-out link to an ISP page is
kept through sign-in when it is a path on the same origin.

A session ends when the user logs out, when SSO refuses the refresh token, or when the API still
answers 401 to a freshly refreshed token. Each of these clears the tab's `sessionStorage` and sends
the browser to the SiteMinder logoff for the SSO environment (`logon7` for the production realm,
`logontest7` otherwise), which returns it to Keycloak's logout and then to the ISP origin. Ending
only the Keycloak session would leave the SiteMinder session behind Business BCeID, and the next
person to choose that provider would be signed in as the previous user. The page reload that ends
the chain discards everything held in memory. Each sign-out also leaves a new value, not a secret,
in `localStorage`. Other open ISP tabs hear it change and forget their own copy of the session; a tab
that was on another site compares it on return with the value it signed in under, and forgets a
session from before the sign-out. A page kept for the browser's back button is hidden and reloads
when restored, so nothing of the previous user stays on screen. API responses are `no-store`.

The frontend shows pages by kind of user: staff (any staff role) get the staff pages, a submitter
(forest clients and no staff role) gets a home page listing its clients and the mill report upload
page, and anyone else gets the no-access page with a log-out button. Each kind of user has its own
side navigation, and a link to the other kind's page leads to the user's own home. The API stays the
boundary.

The backend accepts a token only when all of these hold:

- RS256 signature from the configured realm's signing keys, issuer and expiry are valid;
- `azp` is the ISP client ID and `typ` is `Bearer` (an access token, not an ID or refresh token);
- `identity_provider` is exactly `idir`, `azureidir` or `bceidbusiness`;
- the token carries that provider's username: `idir_username` for IDIR, `bceid_username` for
  Business BCeID.

FAM client roles arrive in `client_roles` (or Keycloak's `resource_access.<client>.roles`), are
trimmed and upper-cased, and grant authorities according to the provider (`security/IspRoles.java`):

| Provider | FAM role | Authorities |
|---|---|---|
| `idir`, `azureidir` | `ISP_ADMIN`, `ISP_APPROVER`, matched exactly | The same names |
| `bceidbusiness` | `ISP_SUBMITTER_FOREST_CLIENT-<client>`, where the client is exactly eight ASCII digits | `ISP_SUBMITTER` plus `FOREST_CLIENT-<client>` for each granted client, leading zeros kept |

Any other role grants nothing, including a staff role on a BCeID account, a submitter grant on an
IDIR account, a bare `ISP_SUBMITTER`, a malformed client number and FAM's `FAM:` bookkeeping roles.
`ClientScope` turns the authorities into the clients a user may see: every client for staff, the
granted clients for a submitter, and a 403 for anyone else.

`GET /api/session/me` returns the user's username, name, email, `identityProvider`, staff `roles`
and a submitter's `clientNumbers`, so the frontend can show the right pages. `roles` never contains
`ISP_SUBMITTER`, and the response carries no SSO user GUIDs.

| Request | Who |
|---|---|
| `GET /api/status`, `/actuator/health/**`, `/actuator/info`, `/actuator/prometheus` | Anyone |
| `GET /api/session/**` | Any signed-in user, including submitters and users without an ISP role |
| `POST /api/mill-report-submissions/preview` | Submitters with a forest-client grant |
| `/api/internal/**` | Administrator |
| Other `GET /api/**` | Administrator, Approver |
| `POST /api/R10`–`R13`, `PATCH /api/sales-summary/approval`, `PATCH /api/sales-summary/mill-report-approval` | Administrator, Approver |
| Other `POST`, `PUT`, `PATCH`, `DELETE` on `/api/**` | Administrator |
| Anything else | Nobody |

Submitters match none of the staff rules, so every staff resource (Mills, the zone list, exports,
`/api/internal/**`, R10–R13, both approval routes and every write) answers 403 to them, as it does
to users without a role. Each submitter endpoint needs its own rule ahead of the staff rules. Staff
cannot use the submitter endpoints.

A mill report names only a mill number, and one number can have several versions (`MILL` rows)
with different owners and periods. `SubmissionMillResolver` decides which version a report stands
for and whether the user may report for it:

- The version in effect on the last day of the report month owns the whole month. A version is in
  effect from its effective date to its expiry date, both included, comparing dates only. No
  version or several versions in effect are answers of their own; the lookup never picks one.
- A submitter may report for a version whose client is one of their granted clients. A grant
  covers every location of that client.
- The answer is one of: resolved, with the version's `MILL_ID`, client, location, zone and
  revision, whether staff have approved its report for the month, and whether another version of
  the number already has a report for that month; none in effect; several in effect; or not
  available to this account.
- A submitter gets "not available" for anything that cannot be tied to their own clients alone: an
  unknown number, no version in effect, another client's version in effect alongside or instead of
  theirs, or another client's version that already has a report for the month. The answer is the
  same in each case, so it reveals nothing about other clients' mills. Staff see every state.
- The final save resolves again inside its write transaction, after locking every version of the
  mill number as Mills changes do, with the user's current grants. It is refused with a 409 when the
  version, its client or its revision differs from the preview.
- A failed query is a server error, never "no mill" or "not approved".
- A stored submission keeps the client it was resolved to, and submission history is filtered by
  that recorded client, never by the mill's current client, so a mill's new owner does not see what
  the previous owner sent.

`POST /api/mill-report-submissions/preview` takes a mill report XML file as the multipart part
`file` and checks it against every submission rule without saving anything:

- The parser reads the file's original bytes: size limit, well-formedness, the ESF wrapper and the
  schema. A file it cannot read comes back with its errors and nothing else.
- The header rules resolve the mill number within the user's clients for the report month, as
  above. A mill the user may not report for gets only "not available to your account".
- Only for a resolved mill: its reports already filed for the month, and, when the month is not
  approved and no other version of the number already has a report for it, which of them a save
  would replace and the lumber and chip rules with that version's selling price zone. A save
  replaces the month's only report, or of several the only one that came in as a file (one whose
  submission has a `SUBMISSION_ID`); several with none or more than one such report is a blocking
  error. Lumber from a mill with no zone is a blocking error; chips from such a mill get no price
  check. Both rules are provisional, pending the business owner's decision.
- The answer is 200 whenever the file was looked at. It holds the mill and period, every line as
  submitted with its derived values, totals, blocking errors and review flags, the report a save
  would replace, and what a later save must find unchanged: the mill version's ID, client and
  revision, and the month's filed reports with their revisions. It never holds the mill's comments
  or audit users.
- A missing or empty file is a 400. The server stops reading an upload at
  `isp.mill-report-xml.max-file-size` (a 413 naming the limit); the proxy allows that plus 64 KiB
  for the multipart framing. Without a schema bundle or the database the preview answers 503.

The upload page (`/upload-mill-reports`) sends the chosen files to that endpoint one at a time, one
file per request, and shows each result as it returns. It refuses a file that is not `.xml`, is
empty or is over 1 MiB without sending it; keep its limit (`MAX_FILE_BYTES` in
`pages/UploadMillReports/uploads.ts`) equal to the backend's. Blocking errors and staff-review flags
are listed apart. Files and results are held in memory only: removing or replacing a file, leaving
the page or a change of account cancels the request and drops the result.

The month-end, date-only and location rules are provisional until the business owner confirms them.

These rules carry forward the CGI rebuild's `SecurityConfig`, with one correction: its
`/internal/**` admin rule never matched the `/api/internal/...` paths its controllers used, so a
future internal `GET` would have been open to Approvers. Here the rule matches `/api/internal/**`.

The API is stateless: no HTTP session, no cookies, and therefore no CSRF token. CORS is closed by
default because the SPA calls the API through the same-origin Caddy proxy.

## Data

Oracle remains the system of record. The `oracle` Spring profile enables a Hikari pool over TCPS;
an init container builds the truststore for `DATABASE_HOST` on every pod. Repositories use
`NamedParameterJdbcTemplate` with hand-written SQL, as the CGI rebuild does; there is no JPA. Audit
columns (`entry_userid`, `update_userid`) take the user's `AuditUserId` from
`IspUser.requiredAuditUserId()`: `IDIR\` or `BCEID\` and the upper-cased username, for example
`IDIR\JSMITH`. The columns hold 30 bytes, so an id that is longer, or whose username has anything but visible
ASCII other than a backslash, is refused with a 403 rather than truncated; a write without a
username is refused with a 401.
`AuditUserId.isSameUser` compares a recorded id with the current user ignoring case and reading a
bare username as IDIR, for checks that stop someone approving their own work.

Oracle `DATE` columns hold B.C. wall-clock time. The API returns timestamps with the JVM's offset
(`TZ=America/Vancouver`), for example `2024-03-04T10:00:00-08:00`, so they name the instant they
were written.

## Porting pattern

Mill names (`/mills`) is the first ported page and the pattern for the rest.

| Layer | Pattern |
|---|---|
| Controller | `@RestController` mapped without `/api`, keeping the CGI rebuild's paths. It takes an `ObjectProvider` for each service and calls `OracleServices.require`, so without the `oracle` profile the API still starts and the endpoint answers 503. Every write, deletes included, takes `IspUser.from(authentication).requiredAuditUserId()` and passes it to the service. |
| DTOs | Hand-written records in `dto`, with Jakarta validation matching the CGI rebuild's OpenAPI schemas and the column lengths. JSON field names and date formats are unchanged. |
| Service | `@Service @Profile("oracle")` holding the business rules, `@Transactional`. Rejected input throws `ValidationConstraintViolationException`. |
| Repository | `@Repository @Profile("oracle")`, `NamedParameterJdbcTemplate`, SQL and row mapping in one class that returns the DTO records; no entities or mappers. |
| Errors | `ApiExceptionHandler` returns validation failures, business rules and database constraint violations as a 400, and an edit refused because the record changed since it was read (`StaleRevisionException`) as a 409, each with a plain-text message the page shows as-is. Anything else keeps Spring Boot's JSON error body. |
| Tests | Repositories run their SQL against H2 in Oracle mode (`db/isp-schema.sql`); services use Mockito; controllers use MockMvc with a mocked service; `MillsEndToEndTest` runs the `oracle` wiring against H2. `SecurityConfigurationTest` owns the role rules. |
| Frontend | A page under `src/pages`, lazy-loaded from `PAGES` in `AppRoutes.tsx`; an API client in `src/service` built on `apiFetch`; and the CGI rebuild's shared components under `src/components/common`. |

The CGI rebuild generated Spring interfaces and DTOs from an OpenAPI spec. They are not carried
over: hand-written records are shorter than the generated models, need no build-time generation
step, and match nr-lexis. The CGI rebuild's spec (`backend/src/main/resources/openapi`) remains the
reference for each endpoint's contract when porting; publishing a spec from the code (springdoc)
can follow if a consumer needs one.

The frontend uses plain Carbon rather than the CGI rebuild's `@bcgov-nr/nr-theme`, as nr-lexis
does. That package only supplied design tokens and component colour overrides; ported styles use
Carbon tokens (`var(--cds-...)`) instead of fixed colours, so the white and g100 themes both work
without per-theme rules.

## Deployment and operations

GitHub Actions builds and scans both images and deploys them to the Gold cluster with OpenShift
templates (`backend/openshift.deploy.yml`, `frontend/openshift.deploy.yml` and the two frontend
Route templates).

- Every pull request push builds both images from the PR head, tagged with its commit SHA, and
  deploys exactly those as an isolated DEV preview. Its hostname uses a slot (`PR % 50`) so a fixed
  set of SSO redirect URIs covers every preview.
- A merge to `main` deploys the merged PR's images to TEST, pinned by digest, only if the PR head
  has the merged commit's tree, so TEST never runs images missing part of the commit it deploys.
  It then runs the smoke suite and records a release candidate with that tree.
- **Release PROD** deploys the exact tested digests for a tagged commit. It never rebuilds images.
- PROD uses `https://isp.nrs.gov.bc.ca` (`VANITY_HOST`) through the edge Route in
  `frontend/openshift.vanity-route.yml`; DEV and TEST use the generated Gold Route.

Deployment settings live only in the GitHub Environments, because GitHub otherwise falls back
silently to a repository- or organization-level value of the same name. A job with no environment
fails the deployment if any database, namespace, SSO, origin or PROD hostname setting exists at
those levels. Before backend rollout, the environment's own values must be present, its
`oc_namespace` must end in `-<environment>`, and its SSO issuer must be that environment's
`loginproxy` realm. Missing PROD hostname or TLS inputs also fail before backend rollout. After applying a Route, the workflow verifies
the expected hostname and frontend Service target and waits for router admission. This does not
establish public DNS, certificate validity or a successful SSO round trip. The [deployment setup
instructions](../README.md#deployments) list the required Environment settings
and release recovery steps.

Backend replicas scale on CPU with an HPA, roll one pod at a time, and drain gracefully before
shutdown. Readiness does not depend on the Oracle pool, so a slow database cannot take every replica
out of the Service at once; startup still fails fast without Oracle.

## Changes from the CGI rebuild

| Concern | CGI rebuild (`bcgov-c/nr-isp`) | This repository |
|---|---|---|
| Delivery | One WAR with the SPA inside, on Tomcat 10 at `/pub/isp` | Separate Caddy and Spring Boot images on OpenShift, served at `/` |
| Framework | Spring Framework 7 wired by hand (no Boot) | Spring Boot 3.5 on Undertow |
| Sign-in | AWS Amplify with FAM's Cognito user pool, ID token | BC Gov SSO (Keycloak) with FAM roles, access token, `oidc-client-ts` |
| Roles | `cognito:groups` starting with `ISP_ADMIN` / `ISP_APPROVER` | FAM client roles matching `ISP_ADMIN` / `ISP_APPROVER` exactly for IDIR, and forest-client `ISP_SUBMITTER` grants for Business BCeID |
| Audit user id | Bare username | `IDIR\USER` or `BCEID\USER`, upper case |
| Database connection | Tomcat JNDI datasources from Ansible templates | Hikari pool configured from OpenShift Secrets |
| Configuration | Ansible templates and Vault | OpenShift template parameters from GitHub Environments |
| Pipeline | Polaris workflows, Jenkins and Ansible | GitHub Actions and OpenShift templates |
| Local auth | Mock login with fake roles | Real SSO; no mock users in the backend |
| API models | Generated from OpenAPI, plus Lombok entities and MapStruct mappers | Hand-written records |
| PDF exports | iText 7 (AGPL) | OpenPDF (LGPL/MPL) |
| Theme | `@bcgov-nr/nr-theme` tokens and overrides | Carbon tokens |

## Porting status

Done:

- Spring Boot backend scaffold: `/api` prefix for every REST controller, so ported controllers keep
  their mappings; Oracle profile; SSO token validation; access rules; health and metrics.
- React frontend scaffold: IDIR and Business BCeID sign-in, session loading, refresh and expiry,
  sign-out through SiteMinder and SSO, no-access and error pages, a submitter home page, layout and
  the CGI rebuild's navigation for staff, with each staff page a placeholder until ported.
- Mill report upload page for submitters, which checks files through the preview endpoint.
- Images, OpenShift templates, PR preview, TEST and PROD workflows.
- Mill names (`/mills`): list, filter, add, edit, delete and CSV/PDF export, with
  `GET /api/isp-sell-price-zone-codes` for its zone choices. A mill number can have several
  versions, each a `MILL` row with its own `MILL_ID`, owner and effective period.
  `POST /api/mills` adds a new mill number, `POST /api/mills/{millNumber}/versions` adds a version
  of an existing one, `PUT /api/mills/{millId}` edits one version and `DELETE /api/mills/{millId}`
  deletes one. Edits and deletes carry the `revisionCount` they read; a stale one gets a 409 and the
  page reloads the current values. A new mill number must be from 0 to 9999, the numbers a report
  file can name; mills already recorded under other numbers can still get new versions.
  Versions of one number may not share a day, counting both the effective and the expiry date and
  comparing dates only; this rule is provisional until the business owner confirms it. New
  `MILL_ID`s are `MILL_SEQ.NEXTVAL * 50`, outside the blocks of 50 that other writers of the table
  allocate. A delete writes a `DELETE` row to `MILL_AUDIT` in the same transaction, because the
  `MILL_B_I_U` trigger audits only inserts and updates; a mill with sales summary reports cannot be
  deleted (`MREP_MILL_FK`). Mills SQL names the `THE` schema. Ported with it: `ReusableDataTable`,
  `MultiSelectWithTags`, `Dropdown`, `PageNotifications`, the toast region and their hooks and
  helpers. Changes from the CGI rebuild: CSV exports quote every text field (a comma in a mill
  name or comment no longer shifts the columns), exports send `Content-Disposition: attachment`
  rather than `form-data`, a failed initial load shows an error instead of an empty page, and new
  effective dates use the browser's local date rather than UTC.

Still to do:

- Port the business pages, controllers, services and repositories: inbox, search, sales summary,
  the other maintenance tables, the range checks and the R10–R13 reports. `GET
  /api/mill-report-status-codes` and `GET /api/mill-report-flag` were in the CGI rebuild's
  `MillsApiController` but serve the inbox and sales summary, so they move with those pages.
- Reports: R13 renders in-process from JRXML in the CGI rebuild; R10–R12 call the JCRS Jasper
  server. Embedded JasperReports for all four is in scope; add it with the first ported report.
- Mill submission ingestion from Oracle AQ (`MOF_QUEUES.ISP_Q`) and status messages to
  `MOF_QUEUES.ESF_STATUS_Q` ("ESF lift and shift"). This needs a second, raw Oracle connection and
  a decision on how one replica consumes the queue.
- Reference-data caching (Caffeine in the CGI rebuild), starting with the sell price zone codes.
- Optimistic locking on the other maintenance pages: Mills edits and deletes send the
  `REVISION_COUNT` they read and are refused with a 409 when it is stale; each page ported next needs
  the same.
- Session idle timeout, as nr-lexis has.
- FAM and CSS setup: the ISP client in each SSO environment with IDIR and Business BCeID, the
  staff roles and the forest-client `ISP_SUBMITTER` role in FAM, and redirect URIs for the preview
  slots, TEST and the PROD vanity host.
- Submitting a previewed mill report, and submission history.
- OpenShift namespace and the GitHub Environment settings listed in the [README](../README.md).
- Functional parity review against the original ISP application.
