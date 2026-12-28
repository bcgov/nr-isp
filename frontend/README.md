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
| Playwright | Browser tests |

## Scripts

| Command | What it does |
|---|---|
| `npm run dev` | Vite on `localhost:3000`, proxying `/api` to `VITE_DEV_BACKEND_TARGET` |
| `npm run build` | Production build into `dist/` |
| `npm run typecheck` / `lint` / `format:check` | Quality checks run in CI |
| `npm run test:unit` | Vitest in watch mode |
| `npm run test:cov` | Vitest once with coverage thresholds |
| `npm run e2e` | Every Playwright test against a production build it makes and serves, with SSO and the API mocked in the browser (`e2e/support/`) |

## Browser tests

A pull request runs every test in `e2e/` against a build served inside the job, under the
Content-Security-Policy from the `Caddyfile`. Tests tagged `@smoke` also run against the deployed
preview, and against TEST after a merge. Tag only what a deployed site could break by itself, such
as its routing, security headers or SSO settings.

To run the smoke tests against a deployed site:

```bash
CI=true E2E_BASE_URL=https://<host> npm run e2e -- --grep @smoke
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
| `src/routes/navigation.ts` | Side-navigation entries: each page's path and label |
| `src/routes/AppRoutes.tsx` | Signed-out, no-access, error, submitter and staff route sets |
| `src/pages/` | One folder per page; `NotPorted` stands in for pages still to port |
| `src/components/Layout/` | Carbon header with the profile panel, side navigation and logout |
| `src/components/common/` | Components shared by the maintenance pages (`ReusableDataTable`, `MultiSelectWithTags`, `PageNotifications`...) |
| `src/hooks/`, `src/utils/` | Shared hooks and helpers |
| `src/scss/` | Global styles; `_forms.scss` holds the styles of the forms in side panels |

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
