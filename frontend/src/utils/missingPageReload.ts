const LAST_RELOAD_KEY = 'isp.missing-page-reload-at'
const SHORTEST_TIME_BETWEEN_RELOADS_MS = 60_000

const reloadForNewRelease = () => {
  if (!window.navigator.onLine) return
  const lastReloadAt = Number(window.sessionStorage.getItem(LAST_RELOAD_KEY))
  if (Date.now() - lastReloadAt < SHORTEST_TIME_BETWEEN_RELOADS_MS) return
  window.sessionStorage.setItem(LAST_RELOAD_KEY, String(Date.now()))
  window.location.reload()
}

/**
 * Each page is its own file, named after its content. After a deploy, a tab still on the previous
 * release asks for files that no longer exist, and reloading moves it to the new one. It reloads at
 * most once a minute, so a page the new release cannot load either shows an error instead of
 * reloading forever. Offline it does not reload, because the browser would replace the whole app with
 * its own error page.
 *
 * Returns a function that stops watching.
 */
export const reloadWhenPageIsMissing = () => {
  window.addEventListener('vite:preloadError', reloadForNewRelease)
  return () => window.removeEventListener('vite:preloadError', reloadForNewRelease)
}
