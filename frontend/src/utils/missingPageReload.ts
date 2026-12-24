const LAST_RELOADED_PATH_KEY = 'isp.missing-page-reloaded-path'

const reloadForNewRelease = () => {
  const { pathname } = window.location
  const hasAlreadyReloaded = window.sessionStorage.getItem(LAST_RELOADED_PATH_KEY) === pathname
  if (hasAlreadyReloaded || !window.navigator.onLine) return
  window.sessionStorage.setItem(LAST_RELOADED_PATH_KEY, pathname)
  window.location.reload()
}

/**
 * Each page is its own file, named after its content. After a deploy, a tab still on the previous
 * release asks for files that no longer exist, and reloading moves it to the new one. It reloads once
 * for a page, so a page that still cannot be loaded shows an error, however long it takes to fail,
 * instead of reloading forever. That error has a Reload button, which is enough if the same page goes
 * missing again in a later release. Offline it does not reload, because the browser would replace the
 * whole app with its own error page.
 *
 * Returns a function that stops watching.
 */
export const reloadWhenPageIsMissing = () => {
  window.addEventListener('vite:preloadError', reloadForNewRelease)
  return () => window.removeEventListener('vite:preloadError', reloadForNewRelease)
}
