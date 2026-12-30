import { useState, useSyncExternalStore } from 'react'

/** Below this width an open menu leaves too little of the page, so it opens only for one choice. */
const NARROW_SCREEN_QUERY = '(max-width: 41.98rem)'
/** Below this width there is no room beside an open menu at all, so it opens over the page. */
const PHONE_SCREEN_QUERY = '(max-width: 35.98rem)'
const CLOSED_ON_WIDE_SCREENS_KEY = 'isp.ui.navigation-closed'

const useMediaQuery = (query: string): boolean =>
  useSyncExternalStore(
    (onChange) => {
      const mediaQuery = window.matchMedia(query)
      mediaQuery.addEventListener('change', onChange)
      return () => mediaQuery.removeEventListener('change', onChange)
    },
    () => window.matchMedia(query).matches,
  )

const wasClosedOnWideScreens = (): boolean =>
  window.localStorage.getItem(CLOSED_ON_WIDE_SCREENS_KEY) === 'true'

/**
 * Whether the side navigation is open. Closed, it is a narrow rail of icons. A wide screen has room
 * for it, so it starts open and remembers being closed. A narrow screen starts with it closed on
 * every visit.
 */
export const useNavigationMenu = () => {
  const isNarrowScreen = useMediaQuery(NARROW_SCREEN_QUERY)
  const isPhoneScreen = useMediaQuery(PHONE_SCREEN_QUERY)
  const [isClosedOnWideScreens, setIsClosedOnWideScreens] = useState(wasClosedOnWideScreens)
  const [isOpenOnNarrowScreen, setIsOpenOnNarrowScreen] = useState(false)
  const isOpen = isNarrowScreen ? isOpenOnNarrowScreen : !isClosedOnWideScreens

  const setIsOpen = (shouldOpen: boolean) => {
    if (isNarrowScreen) {
      setIsOpenOnNarrowScreen(shouldOpen)
      return
    }
    setIsClosedOnWideScreens(!shouldOpen)
    window.localStorage.setItem(CLOSED_ON_WIDE_SCREENS_KEY, String(!shouldOpen))
  }

  return {
    isOpen,
    isNarrowScreen,
    isOverPage: isPhoneScreen && isOpen,
    toggle: () => setIsOpen(!isOpen),
    open: () => setIsOpen(true),
    closeOnNarrowScreen: () => setIsOpenOnNarrowScreen(false),
  }
}

export type NavigationMenu = ReturnType<typeof useNavigationMenu>
