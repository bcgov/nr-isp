import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { reloadWhenPageIsMissing } from '@/utils/missingPageReload'

const reload = vi.fn()
const failToLoadPage = (pathname = '/isp-inbox') => {
  vi.stubGlobal('location', { ...window.location, pathname, reload })
  window.dispatchEvent(new Event('vite:preloadError'))
}

describe('reloadWhenPageIsMissing', () => {
  let stopWatching: () => void

  beforeEach(() => {
    stopWatching = reloadWhenPageIsMissing()
  })

  afterEach(() => {
    stopWatching()
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
    reload.mockClear()
  })

  it('reloads once for a page whose file stays missing', () => {
    failToLoadPage()
    expect(reload).toHaveBeenCalledOnce()

    failToLoadPage()
    expect(reload).toHaveBeenCalledOnce()
  })

  it('reloads for another page', () => {
    failToLoadPage('/isp-inbox')
    failToLoadPage('/isp-search')

    expect(reload).toHaveBeenCalledTimes(2)
  })

  it('does not reload while offline', () => {
    vi.spyOn(window.navigator, 'onLine', 'get').mockReturnValue(false)
    failToLoadPage()

    expect(reload).not.toHaveBeenCalled()
  })

  it('stops watching', () => {
    stopWatching()
    failToLoadPage()

    expect(reload).not.toHaveBeenCalled()
  })
})
