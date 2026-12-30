import { useLayoutEffect, useState } from 'react'
import { MAIN_CONTENT_ID } from '@/components/Layout/elementIds'

/**
 * For a dialog or panel that is mounted only while it is open: when it closes, gives focus back to
 * the control that had it when it opened. If that control has gone, for example with the row it
 * deleted, focus goes to the page's content, so that the next Tab continues from the page.
 *
 * Focus is left alone when something else has already taken it, and the page does not scroll, so a
 * message the page has just scrolled to stays in view.
 */
export const useFocusReturn = (): void => {
  // Read while rendering: if opening the dialog also disables the control, the browser takes focus
  // from it before any effect runs.
  const [opener] = useState(() =>
    document.activeElement instanceof HTMLElement ? document.activeElement : null,
  )

  useLayoutEffect(
    () => () => {
      // Waits for the render that closed the dialog to enable or remove the control.
      queueMicrotask(() => {
        if (document.activeElement && document.activeElement !== document.body) return
        const target =
          opener?.isConnected && opener !== document.body
            ? opener
            : document.getElementById(MAIN_CONTENT_ID)
        target?.focus({ preventScroll: true })
      })
    },
    [opener],
  )
}
