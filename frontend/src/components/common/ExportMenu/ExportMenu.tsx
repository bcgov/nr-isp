import { MenuButton, MenuItem } from '@carbon/react'
import { useState } from 'react'

interface ExportMenuProps {
  onExport: (format: 'csv' | 'pdf') => void
}

/** The "Export table" menu in a results toolbar. */
const ExportMenu = ({ onExport }: ExportMenuProps) => {
  // Carbon adds the open menu to the end of the page by default, outside the element that carries
  // the theme, where it would stay light in the dark theme.
  const [menuContainer, setMenuContainer] = useState<HTMLDivElement | null>(null)

  return (
    <div ref={setMenuContainer}>
      <MenuButton
        label="Export table"
        kind="ghost"
        size="md"
        menuTarget={menuContainer ?? undefined}
      >
        <MenuItem label="Export as CSV" onClick={() => onExport('csv')} />
        <MenuItem label="Export as PDF" onClick={() => onExport('pdf')} />
      </MenuButton>
    </div>
  )
}

export default ExportMenu
