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
| Playwright | Smoke tests against a running frontend |

## Scripts

| Command | What it does |
|---|---|
| `npm run dev` | Vite on `localhost:3000`, proxying `/api` to `VITE_DEV_BACKEND_TARGET` |
| `npm run build` | Production build into `dist/` |
| `npm run typecheck` / `lint` / `format:check` | Quality checks run in CI |
| `npm run test:unit` | Vitest in watch mode |
| `npm run test:cov` | Vitest once with coverage thresholds |
| `npm run e2e` | Playwright smoke suite, plus sign-in and sign-out against mocked SSO (`e2e/support/mock-sso.ts`); starts Vite unless `CI` and `E2E_BASE_URL` are set |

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
| `src/routes/navigation.ts` | Side-navigation entries, using the CGI rebuild's paths and labels |
| `src/routes/AppRoutes.tsx` | Signed-out, no-access, error, submitter and staff route sets |
| `src/pages/` | One folder per page; `NotPorted` stands in for pages still to port |
| `src/components/Layout.tsx` | Carbon header, side navigation, theme toggle, logout and action toasts |
| `src/components/common/` | Components shared by the maintenance pages (`ReusableDataTable`, `MultiSelectWithTags`, `PageNotifications`...) |
| `src/context/notification/` | Toasts for actions that leave the page as it was, such as exports (`useNotifications().notifySuccess`) |
| `src/hooks/`, `src/utils/` | Shared hooks and helpers |
| `src/scss/` | Global styles; `_forms.scss` holds the styles of the forms in side panels |

To port a page, add it under `src/pages/` and register it in `PAGES` in `src/routes/AppRoutes.tsx`
under its navigation path, imported with `lazy()` so it loads as its own chunk; it then replaces
the `NotPorted` placeholder. `src/pages/Mills` is the
worked example: its API client calls `apiFetch`, `useAuth().isAdmin` replaces the CGI rebuild's
`canWrite`, and styles use Carbon tokens so both themes work. Port a shared component from the CGI
rebuild's `src/components/common` with its tests when the first page needs it.

Maintenance pages share one way of working, which `src/pages/Mills` shows:

- `DetailSidePanel` holds the form to add or edit a record, with `RequiredFieldsLegend` above its
  fields and `RequiredLabel` on each required one. A refused field shows its message and takes focus.
- `PageNotifications`, under the page title, says what was saved or deleted. A refused save is
  explained in the panel and a refused delete in its dialog, both with `AppNotification`.
  `failureMessageFor` keeps technical text out of these messages.
- `ConfirmationModal` names the record before it is deleted.
- `useDiscardChangesPrompt` asks before unsaved changes are lost.
