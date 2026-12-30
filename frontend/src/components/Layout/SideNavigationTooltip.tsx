import { Popover, PopoverContent } from '@carbon/react'
import { useId, useState, type ReactNode } from 'react'

type SideNavigationTooltipProps = {
  /** Only the closed menu needs tooltips: the open one shows its labels. */
  isEnabled: boolean
  label: string
  /** The described control. It gets the id of the tooltip while the tooltip shows. */
  children: (descriptionId: string | undefined) => ReactNode
}

/** Names an icon of the closed menu on hover and on keyboard focus. */
const SideNavigationTooltip = ({ isEnabled, label, children }: SideNavigationTooltipProps) => {
  const id = useId()
  const [isHovered, setIsHovered] = useState(false)
  const [isFocused, setIsFocused] = useState(false)
  const isOpen = isEnabled && (isHovered || isFocused)

  const close = () => {
    setIsHovered(false)
    setIsFocused(false)
  }

  return (
    <Popover
      as="div"
      className="cds--tooltip cds--icon-tooltip isp-side-navigation__tooltip"
      align="right"
      autoAlign
      highContrast
      // A shadow is drawn with a filter, which would clip the tooltip to the menu.
      dropShadow={false}
      open={isOpen}
      onMouseEnter={() => setIsHovered(true)}
      onMouseLeave={() => setIsHovered(false)}
      onFocus={() => setIsFocused(true)}
      onBlur={() => setIsFocused(false)}
      onClick={close}
      onRequestClose={close}
      onKeyDown={(event) => {
        if (event.key !== 'Escape' || !isOpen) return
        event.stopPropagation()
        close()
      }}
    >
      <div>{children(isOpen ? id : undefined)}</div>
      <PopoverContent id={id} role="tooltip" aria-hidden={!isOpen} className="cds--tooltip-content">
        {label}
      </PopoverContent>
    </Popover>
  )
}

export default SideNavigationTooltip
