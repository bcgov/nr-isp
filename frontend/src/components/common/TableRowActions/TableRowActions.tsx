import { Edit, TrashCan } from '@carbon/icons-react'
import { Button } from '@carbon/react'
import './TableRowActions.scss'

type TableRowActionsProps = {
  /** Names the row, so that "Edit" reads as, for example, "Edit mill 101" out of context. */
  rowLabel: string
  onEdit: () => void
  onDelete: () => void
  /** For example while an editor is open. */
  disabled?: boolean
}

/** Labelled Edit and Delete buttons for a table row. */
const TableRowActions = ({ rowLabel, onEdit, onDelete, disabled }: TableRowActionsProps) => (
  <div className="table-row-actions">
    <Button
      kind="ghost"
      size="md"
      renderIcon={Edit}
      disabled={disabled}
      aria-label={`Edit ${rowLabel}`}
      onClick={onEdit}
    >
      Edit
    </Button>
    <Button
      kind="danger--ghost"
      size="md"
      renderIcon={TrashCan}
      disabled={disabled}
      aria-label={`Delete ${rowLabel}`}
      onClick={onDelete}
    >
      Delete
    </Button>
  </div>
)

export default TableRowActions
