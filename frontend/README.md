# ISP Frontend

React single-page application for ISP, served in OpenShift by Caddy with the Coraza WAF.

| Technology | Purpose |
|---|---|
| React 19, TypeScript | UI |
| Vite | Dev server and build |
| Carbon Design System (`@carbon/react`) | Components and themes |
| React Router | Routing |
| `oidc-client-ts` | BC Gov SSO sign-in (authorization code with PKCE) |
| Vitest, Testing Library | Unit tests |
| Playwright | Browser tests and the weekly TEST regression |

## Scripts

| Command | What it does |
|---|---|
| `npm run dev` | Vite on `localhost:3000`, proxying `/api` to `VITE_DEV_BACKEND_TARGET` |
| `npm run build` | Production build into `dist/` |
| `npm run typecheck` / `lint` / `format:check` | Quality checks run in CI |
| `npm run test:unit` | Vitest in watch mode |
| `npm run test:cov` | Vitest once with coverage thresholds |
| `npm run e2e` | Browser tests against a production build it makes and serves, with SSO and the API mocked in the browser (`e2e/support/`) |
| `npm run e2e:regression` | The [weekly TEST regression](#weekly-test-regression) with a real IDIR |

## Browser tests

A pull request runs the browser tests in `e2e/` except `e2e/regression/` against a local build under the
Content-Security-Policy from the `Caddyfile`. Tests tagged `@smoke` also run against the deployed
preview, and against TEST after a merge. Tag only what a deployed site could break by itself, such
as its routing, security headers or SSO settings.

To run the smoke tests against a deployed site:

```bash
CI=true E2E_BASE_URL=https://<host> npm run e2e -- --grep @smoke
```

## Weekly TEST regression

`e2e/regression/` signs in to TEST as a real IDIR and checks the staff pages. The other browser tests
mock SSO and the API, so this is what shows that sign-in and TEST's own data keep working. It uses an
account shared with other applications' regressions, which holds only `ISP_APPROVER` in FAM TEST. It
is read-only: it opens pages, lists and searches, and never saves, approves or uploads. The checks
are:

- the account signs in and `ISP_APPROVER` is its only role;
- every page in the staff menu opens;
- mills are listed;
- the Inbox loads and an Inbox search runs;
- a Search for approved reports returns some, and no others.

Any API call that answers 401, 403 or 5xx, or fails to connect, fails the test it happens in, or the
next one if it comes between two tests. Writes (any API call other than GET) are blocked before they
leave the browser, and a blocked write fails the test in the same way. Service workers are off in the
suite's browser, so every API call passes that guard.

- The `Regression` workflow runs it on Tuesdays at 11:00 UTC, and by manual dispatch, on `main` only.
  It reads `E2E_IDIR_USER`, `E2E_IDIR_PASSWORD` and `E2E_IDIR_TOTP_SECRET` from the `test`
  environment's secrets. The other applications' regressions run on Wednesdays and Thursdays. Don't
  schedule two together, because Microsoft accepts each sign-in code only once.
- Sign-in goes from the welcome page's IDIR button, through BC Gov SSO, to Microsoft. The helper types
  the credentials and the authenticator code on `login.microsoftonline.com` only. The code comes from
  `E2E_IDIR_TOTP_SECRET`, following BC Gov SSO's
  [Automating MFA with TOTP](https://bcgov.github.io/sso-docs/advanced/automating-mfa-totp). Keep the
  secret only in a masked secret, because it is the second factor itself.
- The logs are public. `e2e/regression/safe-reporter.ts` prints only test names, counts, failure
  categories and source lines. Traces, screenshots, videos, page snapshots and artifacts are off,
  because a sign-in page snapshot would hold the typed password. Keep business data out of test names,
  and don't override the reporter in CI.
- All the tests share one browser session, so the account signs in once. A failed test ends that
  session, and the next test signs in again. The exception is a sign-in that sends the password and
  does not succeed. The run then never sends the password again, because Microsoft words its refusals
  in many ways, and every refused attempt counts towards locking the shared account. There are no
  retries.
- In CI, a run in which no test passed, for example because every test was skipped, fails.
- The menu check reads `src/routes/navigation.ts`, so a page added there is checked without a change
  here.
- The container image tag in `.github/workflows/regression.yml` must match the `@playwright/test`
  version in `package-lock.json`.
- `npm run e2e` skips this folder. The helpers' own tests run with the unit tests. With the other
  browser tests, `e2e/regression-api-guard.spec.ts` tests the write block, and
  `e2e/regression-idir-login.spec.ts` tests that the password is sent once.

To run it locally, export the three variables from an approved secure source and run:

```bash
npm run e2e:regression
```

## Runtime configuration

One image runs in every environment. At container start `docker-entrypoint.sh` writes
`/srv/config.js` from these variables; `index.html` loads it before the bundle and `src/env.ts`
prefers it over build-time `import.meta.env` values. Locally, put them in `.env`.

| Variable | Description |
|---|---|
| `VITE_OIDC_ISSUER_URI` | BC Gov SSO realm issuer (required) |
| `VITE_OIDC_CLIENT_ID` | ISP public browser client ID (required) |
| `VITE_OIDC_IDIR_HINT` | `kc_idp_hint` for IDIR; defaults to `azureidir` |

The container refuses to start without the issuer and client ID. The public SSO browser client uses
authorization code and PKCE without a client secret. It must offer IDIR and Business BCeID, and
allow `<origin>` as a web origin and post-logout URI and `<origin>/authCallback` as a redirect URI.
Business BCeID sign-in always uses the `bceidbusiness` hint, the only Business BCeID provider the
API accepts.

Sign-out first visits the SiteMinder logoff of the SSO environment the issuer belongs to:
`https://logon7.gov.bc.ca/clp-cgi/logoff.cgi` for `https://loginproxy.gov.bc.ca/...`, and
`https://logontest7.gov.bc.ca/clp-cgi/logoff.cgi` for any other issuer. SiteMinder returns the
browser to SSO's logout, which returns it to `<origin>`. No setting chooses the SiteMinder host,
because deployments already refuse an issuer from another environment.

## Code layout

| Path | Contents |
|---|---|
| `src/service/oidc-service.ts` | Sign-in, shared token refresh and sign-out |
| `src/service/api-service.ts` | `apiFetch` / `apiGetJson`: adds the bearer token and retries a 401 once after a forced refresh; `readErrorMessage` and `apiDownload` for rejected input and file exports |
| `src/service/*-service.ts` | One API client per page, e.g. `mills-service.ts` |
| `src/context/auth/` | `AuthProvider` loads `/api/session/me` and ends sessions; `useAuth()` exposes the user, `hasAnyRole` and `isAdmin` for staff, and `isSubmitter` |
| `src/pages/UploadMillReports/` | Submitters choose XML files with `FileDropZone` and review the preview for each file |
| `src/routes/navigation.ts` | Paths and labels for the staff and submitter navigation menus |
| `src/routes/AppRoutes.tsx` | Signed-out, no-access, error, submitter and staff route sets |
| `src/pages/` | One folder per page; `NotPorted` stands in for pages still to port |
| `src/components/Layout/` | Carbon header with the profile panel, side navigation and logout |
| `src/components/common/` | Components shared by the maintenance pages (`ReusableDataTable`, `MultiSelectWithTags`, `PageNotifications`...) |
| `src/hooks/`, `src/utils/` | Shared hooks and helpers |
| `src/scss/` | Global styles; `_brand.scss` holds the BC Government colours and corners, `_search-page.scss` the layout of pages with filters above a table, and `_forms.scss` the styles of the forms in side panels |

To port a page, add it under `src/pages/` and register it in `PAGES` in `src/routes/AppRoutes.tsx`
under its navigation path, imported with `lazy()` so it loads as its own chunk; it then replaces
the `NotPorted` placeholder. `src/pages/Mills` is the
worked example: its API client calls `apiFetch`, `useAuth().isAdmin` decides whether the write
actions show, and styles use Carbon tokens so both themes work. Add a shared component to
`src/components/common` with its tests when the first page needs it.

Maintenance pages share one way of adding, editing and deleting, which `src/pages/Mills` shows:

- `DetailSidePanel` holds the form, with `RequiredFieldsLegend` above its fields and `RequiredLabel`
  on each required one. A refused field shows its message and takes the focus.
- `ConfirmationModal` names the record before it is deleted.
- `RefusalMessage` says in the panel or dialog why the API refused, and `failureMessageFor` keeps
  technical text out of it. `PageNotifications` says what was done, and shows a failure that no open
  panel or dialog can show. Its messages stay until they are dismissed or another action starts.
- `useDiscardChangesPrompt` asks before unsaved changes are lost.
