import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { reloadWhenPageIsMissing } from '@/utils/missingPageReload'

const reload = vi.fn()
const failToLoadPage = () => window.dispatchEvent(new Event('vite:preloadError'))

describe('reloadWhenPageIsMissing', () => {
  let stopWatching: () => void

  beforeEach(() => {
    vi.useFakeTimers()
    vi.stubGlobal('location', { ...window.location, reload })
    stopWatching = reloadWhenPageIsMissing()
  })

  afterEach(() => {
    stopWatching()
    vi.useRealTimers()
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
    reload.mockClear()
  })

  it('reloads when a page file is missing', () => {
    failToLoadPage()

    expect(reload).toHaveBeenCalledOnce()
  })

  it('reloads at most once a minute', () => {
    failToLoadPage()
    vi.advanceTimersByTime(59_999)
    failToLoadPage()
    expect(reload).toHaveBeenCalledOnce()

    vi.advanceTimersByTime(1)
    failToLoadPage()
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
