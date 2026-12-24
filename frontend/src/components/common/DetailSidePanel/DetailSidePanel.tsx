import { Close } from '@carbon/icons-react'
import { IconButton } from '@carbon/react'
import { useId, type KeyboardEvent, type ReactNode } from 'react'
import { useFocusReturn } from '@/hooks/useFocusReturn'
import './DetailSidePanel.scss'

type DetailSidePanelProps = {
  title: string
  /** The panel's buttons, in a row at its foot that stays in view while the body scrolls. */
  actions: ReactNode
  /** True while a save runs: the panel cannot be closed, so its result is always seen. */
  isBusy?: boolean
  onClose: () => void
  children: ReactNode
}

/** A menu or calendar is open in the panel, so Escape closes that rather than the panel. */
const hasOpenPopup = (panel: HTMLElement): boolean =>
  panel.querySelector('[aria-expanded="true"]') !== null ||
  document.querySelector('.flatpickr-calendar.open') !== null

/**
 * An editor beside the page it belongs to. The page stays visible and usable: there is no overlay
 * and focus is not trapped. Render it only while it is open, inside an element with the class
 * detail-side-panel-page, which makes room for it on wide screens. Narrower screens show it over the
 * page. Its content takes focus when it opens, and the control that opened it gets focus back.
 */
const DetailSidePanel = ({
  title,
  actions,
  isBusy = false,
  onClose,
  children,
}: DetailSidePanelProps) => {
  const titleId = useId()
  useFocusReturn()

  // Handled before the field sees the key: by the time it bubbles, the menu or calendar it closed no
  // longer shows as open.
  const closeOnEscape = (event: KeyboardEvent<HTMLElement>) => {
    if (event.key !== 'Escape' || isBusy || hasOpenPopup(event.currentTarget)) return
    event.stopPropagation()
    onClose()
  }

  return (
    <aside className="detail-side-panel" aria-labelledby={titleId} onKeyDownCapture={closeOnEscape}>
      <header className="detail-side-panel__header">
        <h2 id={titleId} className="detail-side-panel__title">
          {title}
        </h2>
        <IconButton label="Close" kind="ghost" align="left" disabled={isBusy} onClick={onClose}>
          <Close size={20} />
        </IconButton>
      </header>
      <div className="detail-side-panel__body">{children}</div>
      <footer className="detail-side-panel__actions">{actions}</footer>
    </aside>
  )
}

export default DetailSidePanel
