import { useState, useSyncExternalStore } from 'react'

/** Below Carbon's large breakpoint an open menu takes too much of the page to start open. */
const NARROW_SCREEN_QUERY = '(max-width: 65.98rem)'
const CLOSED_ON_WIDE_SCREENS_KEY = 'isp.ui.navigation-closed'

const subscribeToScreenWidth = (onChange: () => void) => {
  const narrowScreen = window.matchMedia(NARROW_SCREEN_QUERY)
  narrowScreen.addEventListener('change', onChange)
  return () => narrowScreen.removeEventListener('change', onChange)
}

const matchesNarrowScreen = () => window.matchMedia(NARROW_SCREEN_QUERY).matches

const readClosedOnWideScreens = (): boolean => {
  try {
    return window.localStorage.getItem(CLOSED_ON_WIDE_SCREENS_KEY) === 'true'
  } catch {
    return false
  }
}

const writeClosedOnWideScreens = (isClosed: boolean) => {
  try {
    window.localStorage.setItem(CLOSED_ON_WIDE_SCREENS_KEY, String(isClosed))
  } catch {
    // The menu choice is optional when storage is unavailable.
  }
}

/**
 * Whether the side navigation is open. A wide screen has room for it, so it starts open and
 * remembers being closed. A narrow screen starts with it closed on every visit.
 */
export const useNavigationMenu = () => {
  const isNarrowScreen = useSyncExternalStore(subscribeToScreenWidth, matchesNarrowScreen)
  const [isClosedOnWideScreens, setIsClosedOnWideScreens] = useState(readClosedOnWideScreens)
  const [isOpenOnNarrowScreen, setIsOpenOnNarrowScreen] = useState(false)
  const isOpen = isNarrowScreen ? isOpenOnNarrowScreen : !isClosedOnWideScreens

  const toggle = () => {
    if (isNarrowScreen) {
      setIsOpenOnNarrowScreen(!isOpen)
      return
    }
    setIsClosedOnWideScreens(isOpen)
    writeClosedOnWideScreens(isOpen)
  }

  return {
    isOpen,
    isNarrowScreen,
    toggle,
    closeOnNarrowScreen: () => setIsOpenOnNarrowScreen(false),
  }
}

export type NavigationMenu = ReturnType<typeof useNavigationMenu>
