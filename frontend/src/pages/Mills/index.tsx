import { Add } from '@carbon/icons-react'
import { Button, Column, Form, Grid, Loading, TableCell, type DataTableHeader } from '@carbon/react'
import { useEffect, useMemo, useState, type FormEvent } from 'react'
import AppNotification from '@/components/common/AppNotification/AppNotification'
import ClearButton from '@/components/common/ClearButton/ClearButton'
import ConfirmationModal from '@/components/common/ConfirmationModal/ConfirmationModal'
import DetailSidePanel from '@/components/common/DetailSidePanel/DetailSidePanel'
import Dropdown from '@/components/common/Dropdown/Dropdown'
import ExportMenu from '@/components/common/ExportMenu/ExportMenu'
import MultiSelectWithTags from '@/components/common/MultiSelectWithTags/MultiSelectWithTags'
import PageNotifications, {
  type PageNotification,
} from '@/components/common/PageNotifications/PageNotifications'
import ReusableDataTable, {
  type CellType,
  type DataTableCell,
  type TypedDataTableRow,
} from '@/components/common/ReusableDataTable/ReusableDataTable'
import SearchButton from '@/components/common/SearchButton/SearchButton'
import TableRowActions from '@/components/common/TableRowActions/TableRowActions'
import TableResultsToolbar from '@/components/common/TableResultsToolbar/TableResultsToolbar'
import { useAuth } from '@/context/auth/useAuth'
import { useNotifications } from '@/context/notification/useNotifications'
import { useDiscardChangesPrompt } from '@/hooks/useDiscardChangesPrompt'
import { useNewlyAddedRowPin } from '@/hooks/useNewlyAddedRowPin'
import type { MillModel } from '@/interfaces/Mill'
import {
  EMPTY_MILL_FORM,
  millFormValuesFrom,
  toMillUpdate,
  toNewMill,
  validateMillForm,
  type MillFormErrors,
  type MillFormValues,
} from '@/pages/Mills/millForm'
import MillFormFields, { type Zone } from '@/pages/Mills/MillFormFields'
import { ApiError } from '@/service/api-service'
import {
  addMillVersion,
  createMill,
  deleteMill,
  exportMills,
  getIspSellPriceZoneCodes,
  getMills,
  updateMill,
} from '@/service/mills-service'
import { formatDateMedium, toIsoLocalDate } from '@/utils/dateFormatter'
import { failureMessageFor } from '@/utils/notificationMessages'
import './Mills.scss'

const COLUMNS: (DataTableHeader & { isSortable?: boolean; cellType?: CellType })[] = [
  { key: 'millNumber', header: 'Mill Number', isSortable: true, cellType: 'text' },
  { key: 'millName', header: 'Mill Name', isSortable: true, cellType: 'text' },
  { key: 'ispSellPriceZoneCode', header: 'Zone', isSortable: true, cellType: 'text' },
  { key: 'clientNumber', header: 'Client No', isSortable: true, cellType: 'text' },
  { key: 'clientLocnCode', header: 'Client Loc', isSortable: true, cellType: 'text' },
  { key: 'comments', header: 'Comments', isSortable: true, cellType: 'text' },
  { key: 'effectiveDate', header: 'Effective Date', isSortable: true, cellType: 'dateDisplay' },
  { key: 'expiryDate', header: 'Expiry Date', isSortable: true, cellType: 'dateDisplay' },
  { key: 'updateTimestamp', header: 'Update Date', isSortable: true, cellType: 'dateDisplay' },
  { key: 'updateUserid', header: 'Update Id', isSortable: true, cellType: 'text' },
]

const ACTIONS_COLUMN = { key: 'actions', header: '', cellType: 'custom' as const }

const ACTIVE_OPTIONS = [
  { id: '', text: 'Select...' },
  { id: 'active', text: 'Active' },
  { id: 'inactive', text: 'Inactive' },
]

/** Why the API refuses to delete a mill that has sales summary reports: the foreign key it names. */
const MILL_HAS_REPORTS_CONSTRAINT = 'MREP_MILL_FK'

/** The panel that adds or edits a mill, while it is open. */
type MillEditor = {
  /** The mill as it was when the panel opened, or undefined when adding one. */
  editedMill?: MillModel
  initialValues: MillFormValues
  values: MillFormValues
  isNewVersionOfExistingNumber: boolean
  errors: MillFormErrors
  isSaving: boolean
  /** Why the API refused the last attempt to save. */
  refusal?: string
  /** The mill as it is now, when the edit was refused because someone else changed the mill. */
  changedMill?: MillModel
}

/** The dialog that confirms a delete, while it is open. */
type MillDeletion = { mill: MillModel; isPending: boolean; refusal?: string }

// Matches the id ReusableDataTable rows are keyed by (see rowsToDisplay below), so a just-saved
// mill can be found in refetched data using the same identity the table itself uses.
const millRowId = (mill: MillModel): string => String(mill.millId || mill.millNumber)

/** The API sends ISO dates and date-times; the page works with YYYY-MM-DD. */
const toDateOnly = (value?: string): string | undefined => value?.split('T')[0]

const loadMills = async (): Promise<MillModel[]> =>
  (await getMills()).map((mill) => ({
    ...mill,
    effectiveDate: toDateOnly(mill.effectiveDate),
    expiryDate: toDateOnly(mill.expiryDate),
    updateTimestamp: toDateOnly(mill.updateTimestamp),
  }))

/** Names one version of a mill: several can share a number, but not the date they take effect. */
const describeMill = ({ millNumber, effectiveDate }: MillModel): string =>
  `mill ${millNumber}, in effect from ${formatDateMedium(effectiveDate ?? '')}`

const hasUnsavedChanges = (editor: MillEditor): boolean =>
  editor.isNewVersionOfExistingNumber ||
  Object.entries(editor.initialValues).some(
    ([field, initialValue]) => editor.values[field as keyof MillFormValues] !== initialValue,
  )

const editorActionLabel = ({ isSaving, changedMill }: MillEditor): string => {
  if (changedMill) return 'Reload mill'
  return isSaving ? 'Saving…' : 'Save mill'
}

const PendingIcon = () => <Loading small withOverlay={false} description="" />

/**
 * Mill names maintenance: search, add, edit, delete and export mills. A mill number can have several
 * versions, one row each; adding a version of an existing number is a separate, deliberate choice.
 */
const MillsPage = () => {
  const { isAdmin: canWrite } = useAuth()
  const { notifySuccess } = useNotifications()
  const [mills, setMills] = useState<MillModel[]>([])
  const [zones, setZones] = useState<Zone[]>([])

  const [selectedMillNumbers, setSelectedMillNumbers] = useState<string[]>([])
  const [selectedMillNames, setSelectedMillNames] = useState<string[]>([])
  const [selectedZones, setSelectedZones] = useState<string[]>([])
  const [activeFilter, setActiveFilter] = useState<string>('all')

  const [filtered, setFiltered] = useState<MillModel[]>([])
  const [hasSearched, setHasSearched] = useState(false)

  const [editor, setEditor] = useState<MillEditor | null>(null)
  const [deletion, setDeletion] = useState<MillDeletion | null>(null)
  const { pinnedId: justAddedId, pinFromRows, clearPinned } = useNewlyAddedRowPin()

  const [loadError, setLoadError] = useState<string | null>(null)
  // The outcome of the latest action. Starting another action clears it.
  const [actionResult, setActionResult] = useState<PageNotification | null>(null)

  const reportSuccess = (title: string) =>
    setActionResult({ id: 'action-result', kind: 'success', title })
  const reportFailure = (title: string, subtitle: string) =>
    setActionResult({ id: 'action-result', kind: 'error', title, subtitle })

  useEffect(() => {
    let mounted = true
    Promise.all([loadMills(), getIspSellPriceZoneCodes()])
      .then(([millsData, zonesData]) => {
        if (!mounted) return
        setMills(millsData)
        setZones(
          zonesData
            .map((z) => ({ code: z.ispSellPriceZoneCode, description: z.description }))
            .sort((a, b) => (a.description || a.code).localeCompare(b.description || b.code)),
        )
      })
      .catch(() => {
        if (mounted) setLoadError('The mills could not be loaded. Refresh the page to try again.')
      })
    return () => {
      mounted = false
    }
  }, [])

  const millNumberOptions = useMemo(
    () =>
      Array.from(new Map(mills.map((m) => [m.millNumber, m])).values())
        .sort((a, b) => a.millName.localeCompare(b.millName))
        .map((m) => ({ id: String(m.millNumber), name: String(m.millNumber) })),
    [mills],
  )

  const millNameOptions = useMemo(
    () =>
      Array.from(new Set(mills.map((m) => m.millName)))
        .sort((a, b) => a.localeCompare(b))
        .map((n) => ({ id: n, name: n })),
    [mills],
  )

  const zoneOptions = useMemo(
    () =>
      zones.map((z) => ({
        id: z.code,
        name: `${z.code}${z.description ? ' - ' + z.description : ''}`,
      })),
    [zones],
  )

  const applyFilters = (millsData: MillModel[]): MillModel[] => {
    let res = millsData.slice()
    if (selectedMillNumbers.length > 0) {
      res = res.filter((r) => selectedMillNumbers.includes(String(r.millNumber)))
    }
    if (selectedMillNames.length > 0)
      res = res.filter((r) => selectedMillNames.includes(r.millName))
    if (selectedZones.length > 0) {
      res = res.filter((r) => selectedZones.includes(r.ispSellPriceZoneCode || ''))
    }
    if (activeFilter === 'active' || activeFilter === 'inactive') {
      const today = toIsoLocalDate(new Date())
      const isActive = (r: MillModel) =>
        !!r.effectiveDate && r.effectiveDate <= today && (!r.expiryDate || r.expiryDate >= today)
      res = res.filter((r) => (activeFilter === 'active' ? isActive(r) : !isActive(r)))
    }
    return res
  }

  const handleSearch = (e: FormEvent) => {
    e.preventDefault()
    setFiltered(applyFilters(mills))
    setHasSearched(true)
    clearPinned()
  }

  const handleClearFilters = () => {
    setSelectedMillNumbers([])
    setSelectedMillNames([])
    setSelectedZones([])
    setActiveFilter('all')
    setFiltered([])
    setHasSearched(false)
    clearPinned()
  }

  /**
   * Reads the mills again after a change. If that fails the change itself still stands, so it is
   * reported on its own and the result is undefined.
   */
  const refreshMills = async (): Promise<MillModel[] | undefined> => {
    try {
      const reloaded = await loadMills()
      setMills(reloaded)
      if (hasSearched) setFiltered(applyFilters(reloaded))
      setLoadError(null)
      return reloaded
    } catch {
      setLoadError('The table may be out of date. Refresh the page to see the current mills.')
      return undefined
    }
  }

  const openEditor = (editedMill?: MillModel) => {
    const initialValues = editedMill ? millFormValuesFrom(editedMill) : EMPTY_MILL_FORM
    setActionResult(null)
    setEditor({
      editedMill,
      initialValues,
      values: initialValues,
      isNewVersionOfExistingNumber: false,
      errors: {},
      isSaving: false,
    })
  }

  const { requestClose: requestCloseEditor, discardPrompt } = useDiscardChangesPrompt({
    hasChanges: editor !== null && hasUnsavedChanges(editor),
    isSaving: editor?.isSaving ?? false,
    discard: () => setEditor(null),
  })

  const showAddedMill = (millsAfterAdding: MillModel[], added: MillModel) =>
    pinFromRows(
      millsAfterAdding.map((mill) => ({ ...mill, id: millRowId(mill) })),
      (mill) => mill.millId === added.millId,
    )

  const saveMill = async (filledEditor: MillEditor) => {
    const { editedMill, values, isNewVersionOfExistingNumber } = filledEditor
    const errors = validateMillForm(values, mills, editedMill)
    const attempt: MillEditor = {
      ...filledEditor,
      errors,
      refusal: undefined,
      changedMill: undefined,
    }
    if (Object.keys(errors).length > 0) {
      setEditor(attempt)
      return
    }

    setEditor({ ...attempt, isSaving: true })
    const millNumber = Number(values.millNumber)
    try {
      if (editedMill?.millId !== undefined) {
        await updateMill(editedMill.millId, toMillUpdate(values, editedMill))
        await refreshMills()
        reportSuccess(`Mill ${millNumber} saved.`)
      } else {
        const addMill = isNewVersionOfExistingNumber ? addMillVersion : createMill
        const added = await addMill(toNewMill(values))
        showAddedMill((await refreshMills()) ?? [], added)
        reportSuccess(
          isNewVersionOfExistingNumber
            ? `New version of mill ${millNumber} added.`
            : `Mill ${millNumber} added.`,
        )
      }
      setEditor(null)
    } catch (error) {
      const refusal = failureMessageFor(error)
      const isStale = editedMill && error instanceof ApiError && error.status === 409
      const currentMills = isStale ? await refreshMills() : undefined
      const changedMill = currentMills?.find((mill) => mill.millId === editedMill?.millId)
      if (currentMills && !changedMill) {
        // The mill was deleted meanwhile, so there is nothing left to edit.
        setEditor(null)
        reportFailure(`Unable to save mill ${millNumber}`, refusal)
        return
      }
      setEditor({ ...attempt, refusal, changedMill })
    }
  }

  const confirmDelete = async ({ mill }: MillDeletion) => {
    if (mill.millId === undefined) return
    setDeletion({ mill, isPending: true })
    try {
      await deleteMill(mill.millId, mill.revisionCount)
      await refreshMills()
      setDeletion(null)
      reportSuccess(`Mill ${mill.millNumber} deleted.`)
    } catch (error) {
      const status = error instanceof ApiError ? error.status : undefined
      if (status === 409 || status === 404) {
        // Someone else changed or deleted the mill, so the dialog no longer describes it. The table
        // shows the current values to review.
        await refreshMills()
        setDeletion(null)
        reportFailure(
          `Unable to delete mill ${mill.millNumber}`,
          status === 404 ? 'It no longer exists.' : failureMessageFor(error),
        )
        return
      }
      const hasReports =
        error instanceof Error && error.message.includes(MILL_HAS_REPORTS_CONSTRAINT)
      setDeletion({
        mill,
        isPending: false,
        refusal: hasReports
          ? 'This mill has sales summary reports, so it cannot be deleted.'
          : failureMessageFor(error),
      })
    }
  }

  const handleExport = (format: 'csv' | 'pdf') => {
    const formatName = format.toUpperCase()
    setActionResult(null)
    exportMills(format)
      .then(() => notifySuccess(`Mill table exported to ${formatName}`))
      .catch((error: unknown) =>
        reportFailure(`Unable to export the mills to ${formatName}`, failureMessageFor(error)),
      )
  }

  const rowsToDisplay = useMemo(
    () =>
      (hasSearched ? filtered : [])
        .slice()
        .sort((a, b) => a.millName.localeCompare(b.millName))
        .map((r) => ({ ...r, id: millRowId(r) })),
    [filtered, hasSearched],
  )

  const renderActions = (row: TypedDataTableRow, cell: DataTableCell) => {
    const mill = filtered.find((candidate) => millRowId(candidate) === row.id)
    return (
      <TableCell key={cell.id}>
        {mill && (
          <TableRowActions
            rowLabel={describeMill(mill)}
            disabled={editor !== null}
            onEdit={() => openEditor(mill)}
            onDelete={() => {
              setActionResult(null)
              setDeletion({ mill, isPending: false })
            }}
          />
        )}
      </TableCell>
    )
  }

  const notifications: PageNotification[] = [
    ...(loadError ? [{ id: 'load', title: 'Unable to load mills', subtitle: loadError }] : []),
    ...(actionResult ? [actionResult] : []),
  ]

  return (
    <section className="isp-page isp-page--wide isp-mills detail-side-panel-page">
      <Grid>
        <Column lg={16} md={8} sm={4} className="isp-mills__title">
          <h1>Mill Table</h1>
          <p className="isp-page__lead">
            The mills that report sales, who owns them, and the dates each version is in effect.
          </p>
        </Column>
        <Column lg={16} md={8} sm={4}>
          <PageNotifications
            notifications={notifications}
            onDismiss={(id) => (id === 'load' ? setLoadError(null) : setActionResult(null))}
          />
        </Column>

        <Column lg={16} md={8} sm={4}>
          <Form onSubmit={handleSearch}>
            <Grid className="isp-mills__filters">
              <Column sm={4} md={4} lg={3}>
                <MultiSelectWithTags
                  id="mill-number-select"
                  titleText="Mill Number"
                  items={millNumberOptions}
                  selectedIds={selectedMillNumbers}
                  onChange={setSelectedMillNumbers}
                  dropdownLabel="Filter by mill number"
                  showClearButton={false}
                  tagsLayout="inline"
                />
              </Column>
              <Column sm={4} md={4} lg={6}>
                <MultiSelectWithTags
                  id="mill-name-select"
                  titleText="Mill Name"
                  items={millNameOptions}
                  selectedIds={selectedMillNames}
                  onChange={setSelectedMillNames}
                  dropdownLabel="Filter by mill name"
                  showClearButton={false}
                  tagsLayout="inline"
                />
              </Column>
              <Column sm={4} md={4} lg={4}>
                <MultiSelectWithTags
                  id="zone-select"
                  titleText="Zone"
                  items={zoneOptions}
                  selectedIds={selectedZones}
                  onChange={setSelectedZones}
                  dropdownLabel="Filter by zone"
                  showClearButton={false}
                  tagsLayout="inline"
                />
              </Column>
              <Column sm={4} md={4} lg={3}>
                <Dropdown
                  id="active-filter-select"
                  titleText="Active?"
                  label="Select..."
                  items={ACTIVE_OPTIONS}
                  itemToString={(item) => (item ? item.text : '')}
                  selectedItem={ACTIVE_OPTIONS.find((o) => o.id === activeFilter) ?? null}
                  onChange={({ selectedItem }) => setActiveFilter(selectedItem?.id ?? '')}
                />
              </Column>
            </Grid>
            <div className="isp-mills__search-actions">
              <ClearButton onClick={handleClearFilters} kind="tertiary" label="Clear filters" />
              <SearchButton />
            </div>
          </Form>
        </Column>

        <Column lg={16} md={8} sm={4}>
          <TableResultsToolbar totalItems={hasSearched ? filtered.length : undefined}>
            {hasSearched && filtered.length > 0 && <ExportMenu onExport={handleExport} />}
            {canWrite && (
              <Button
                size="md"
                renderIcon={Add}
                disabled={editor !== null}
                onClick={() => openEditor()}
              >
                Add mill
              </Button>
            )}
          </TableResultsToolbar>
          <div className="isp-mills__table">
            <ReusableDataTable
              headers={canWrite ? [...COLUMNS, ACTIONS_COLUMN] : COLUMNS}
              rows={rowsToDisplay}
              isSortable
              size="md"
              paginationPlacement="bottom"
              paginationItemName="mills"
              renderCell={renderActions}
              pinnedRowId={justAddedId}
              onSortChange={() => clearPinned()}
              tableState={
                !hasSearched ? 'initial' : rowsToDisplay.length === 0 ? 'no-results' : undefined
              }
            />
          </div>
        </Column>
      </Grid>

      {editor && (
        <DetailSidePanel
          title={editor.editedMill ? `Edit mill ${editor.editedMill.millNumber}` : 'Add mill'}
          isBusy={editor.isSaving}
          onClose={requestCloseEditor}
          actions={
            <>
              <Button
                kind="tertiary"
                size="md"
                disabled={editor.isSaving}
                onClick={requestCloseEditor}
              >
                Cancel
              </Button>
              <Button
                size="md"
                // Not disabled during a save, which would drop keyboard focus out of the panel.
                aria-disabled={editor.isSaving}
                renderIcon={editor.isSaving ? PendingIcon : undefined}
                onClick={() => {
                  if (editor.changedMill) openEditor(editor.changedMill)
                  else if (!editor.isSaving) void saveMill(editor)
                }}
              >
                {editorActionLabel(editor)}
              </Button>
            </>
          }
        >
          <p className="detail-side-panel__description">
            {editor.editedMill
              ? 'Change the details of this version of the mill.'
              : 'Add a mill number, or a new version of one for another owner or period.'}
          </p>
          {editor.refusal && (
            <AppNotification
              kind="error"
              role="alert"
              title={editor.changedMill ? 'This mill has changed' : 'Mill not saved'}
              subtitle={
                editor.changedMill
                  ? `${editor.refusal} Reload the mill to do so. What you entered here will be cleared.`
                  : editor.refusal
              }
            />
          )}
          <MillFormFields
            // Opening another revision of the mill starts the form again with its values.
            key={editor.editedMill?.revisionCount ?? 'add'}
            editedMill={editor.editedMill}
            values={editor.values}
            errors={editor.errors}
            zones={zones}
            isNewVersionOfExistingNumber={editor.isNewVersionOfExistingNumber}
            isReadOnly={editor.isSaving || editor.changedMill !== undefined}
            onChange={(change) =>
              setEditor((open) => open && { ...open, values: { ...open.values, ...change } })
            }
            onNewVersionChange={(isNewVersionOfExistingNumber) =>
              setEditor((open) => open && { ...open, isNewVersionOfExistingNumber })
            }
          />
        </DetailSidePanel>
      )}

      {discardPrompt}

      {deletion && (
        <ConfirmationModal
          title="Are you sure you want to delete this mill?"
          description={
            <>
              <strong>
                Mill {deletion.mill.millNumber} ({deletion.mill.millName})
              </strong>
              , in effect from {formatDateMedium(deletion.mill.effectiveDate ?? '')}, will be
              deleted. This action cannot be undone.
            </>
          }
          confirmLabel="Delete"
          pendingLabel="Deleting…"
          isPending={deletion.isPending}
          errorTitle="Mill not deleted"
          errorMessage={deletion.refusal}
          onConfirm={() => void confirmDelete(deletion)}
          onClose={() => setDeletion(null)}
        />
      )}
    </section>
  )
}

export default MillsPage
