import { Add } from '@carbon/icons-react'
import { Button, Column, Form, Grid, Loading, TableCell, type DataTableHeader } from '@carbon/react'
import { useEffect, useMemo, useRef, useState, type FormEvent } from 'react'
import ClearButton from '@/components/common/ClearButton/ClearButton'
import ConfirmationModal from '@/components/common/ConfirmationModal/ConfirmationModal'
import DetailSidePanel from '@/components/common/DetailSidePanel/DetailSidePanel'
import Dropdown from '@/components/common/Dropdown/Dropdown'
import ExportMenu from '@/components/common/ExportMenu/ExportMenu'
import MultiSelectWithTags from '@/components/common/MultiSelectWithTags/MultiSelectWithTags'
import PageNotifications, {
  type PageNotification,
} from '@/components/common/PageNotifications/PageNotifications'
import RefusalMessage from '@/components/common/RefusalMessage/RefusalMessage'
import ReusableDataTable, {
  type CellType,
  type DataTableCell,
  type TypedDataTableRow,
} from '@/components/common/ReusableDataTable/ReusableDataTable'
import SearchButton from '@/components/common/SearchButton/SearchButton'
import TableRowActions from '@/components/common/TableRowActions/TableRowActions'
import TableResultsToolbar from '@/components/common/TableResultsToolbar/TableResultsToolbar'
import { useAuth } from '@/context/auth/useAuth'
import { useDiscardChangesPrompt } from '@/hooks/useDiscardChangesPrompt'
import { useNewlyAddedRowPin } from '@/hooks/useNewlyAddedRowPin'
import { useScrollToTopOnError } from '@/hooks/useScrollToTopOnError'
import type { MillModel, MillUpdate } from '@/interfaces/Mill'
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

/** A mill as the table shows it: its dates without a time. */
const withDatesOnly = (mill: MillModel): MillModel => ({
  ...mill,
  effectiveDate: toDateOnly(mill.effectiveDate),
  expiryDate: toDateOnly(mill.expiryDate),
  updateTimestamp: toDateOnly(mill.updateTimestamp),
})

const loadMills = async (): Promise<MillModel[]> => (await getMills()).map(withDatesOnly)

type MillFilters = {
  millNumbers: string[]
  millNames: string[]
  zoneCodes: string[]
  active: string
}

const millsMatching = (
  mills: MillModel[],
  { millNumbers, millNames, zoneCodes, active }: MillFilters,
): MillModel[] => {
  const today = toIsoLocalDate(new Date())
  const isActive = (mill: MillModel) =>
    !!mill.effectiveDate &&
    mill.effectiveDate <= today &&
    (!mill.expiryDate || mill.expiryDate >= today)
  return mills.filter(
    (mill) =>
      (millNumbers.length === 0 || millNumbers.includes(String(mill.millNumber))) &&
      (millNames.length === 0 || millNames.includes(mill.millName)) &&
      (zoneCodes.length === 0 || zoneCodes.includes(mill.ispSellPriceZoneCode || '')) &&
      (active !== 'active' || isActive(mill)) &&
      (active !== 'inactive' || !isActive(mill)),
  )
}

/** Banner heading for each key the page's errors can hold. */
const ERROR_TITLES: Record<string, string> = {
  load: 'Unable to load mills',
  export: 'Unable to export',
  save: 'Unable to save mill',
  delete: 'Unable to delete mill',
}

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
  const [mills, setMills] = useState<MillModel[]>([])
  const [zones, setZones] = useState<Zone[]>([])

  const [selectedMillNumbers, setSelectedMillNumbers] = useState<string[]>([])
  const [selectedMillNames, setSelectedMillNames] = useState<string[]>([])
  const [selectedZones, setSelectedZones] = useState<string[]>([])
  const [activeFilter, setActiveFilter] = useState<string>('all')

  // The results follow the mills, so a search made while they load shows its matches once they have.
  const [loadStatus, setLoadStatus] = useState<'loading' | 'loaded' | 'failed'>('loading')
  const [searchedFilters, setSearchedFilters] = useState<MillFilters | null>(null)
  const hasSearched = searchedFilters !== null
  const filtered = useMemo(
    () => (searchedFilters ? millsMatching(mills, searchedFilters) : []),
    [mills, searchedFilters],
  )

  const [editor, setEditor] = useState<MillEditor | null>(null)
  const [deletion, setDeletion] = useState<MillDeletion | null>(null)
  const { pinnedId: justAddedId, pinFromRows, clearPinned } = useNewlyAddedRowPin()

  const [loadError, setLoadError] = useState<string | null>(null)
  const [actionErrors, setActionErrors] = useState<Record<string, string | null>>({})
  const [outcomes, setOutcomes] = useState<PageNotification[]>([])
  const notificationsRef = useRef<HTMLDivElement>(null)
  // Only a failure of something the user did moves the page and the focus to its message. A failed
  // load is shown without moving anyone who has just arrived.
  useScrollToTopOnError(actionErrors, notificationsRef, 'element')

  // An outcome scrolls into view and leaves the focus alone: it goes back to the row's button.
  useEffect(() => {
    // Optional because jsdom, which runs the component tests, does not implement it.
    if (outcomes.length > 0) notificationsRef.current?.scrollIntoView?.({ block: 'nearest' })
  }, [outcomes])

  /** Says what an action did, above anything the same action reported earlier. */
  const reportOutcome = (kind: 'success' | 'warning' | 'info', title: string, subtitle?: string) =>
    setOutcomes((previous) => [{ id: title, kind, title, subtitle }, ...previous])

  useEffect(() => {
    let mounted = true
    Promise.all([loadMills(), getIspSellPriceZoneCodes()])
      .then(([millsData, zonesData]) => {
        if (!mounted) return
        setMills(millsData)
        setLoadStatus('loaded')
        setZones(
          zonesData
            .map((z) => ({ code: z.ispSellPriceZoneCode, description: z.description }))
            .sort((a, b) => (a.description || a.code).localeCompare(b.description || b.code)),
        )
      })
      .catch(() => {
        if (!mounted) return
        setLoadStatus('failed')
        setLoadError('The mills could not be loaded. Refresh the page to try again.')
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

  const handleSearch = (e: FormEvent) => {
    e.preventDefault()
    setSearchedFilters({
      millNumbers: selectedMillNumbers,
      millNames: selectedMillNames,
      zoneCodes: selectedZones,
      active: activeFilter,
    })
    clearPinned()
  }

  const handleClearFilters = () => {
    setSelectedMillNumbers([])
    setSelectedMillNames([])
    setSelectedZones([])
    setActiveFilter('all')
    setSearchedFilters(null)
    clearPinned()
  }

  const dismissNotification = (id: string) => {
    if (id === 'load') setLoadError(null)
    else if (id in actionErrors) setActionErrors({})
    else setOutcomes((previous) => previous.filter((outcome) => outcome.id !== id))
  }

  /** What the last action did no longer applies once another one starts. */
  const clearLastOutcome = () => {
    setActionErrors({})
    setOutcomes([])
  }

  const refreshMills = async (): Promise<MillModel[]> => {
    const reloaded = await loadMills()
    setMills(reloaded)
    setLoadStatus('loaded')
    return reloaded
  }

  /**
   * Reloads the mills after the API has answered a change. A failed reload is reported on its own:
   * shown as a failed change, it would invite the user to make the same change twice.
   */
  const reloadMillsOrWarn = async (): Promise<MillModel[] | undefined> => {
    try {
      return await refreshMills()
    } catch {
      reportOutcome(
        'warning',
        'Mill list not reloaded',
        'Reload the page to see the current mills.',
      )
      return undefined
    }
  }

  const openEditor = (editedMill?: MillModel) => {
    const initialValues = editedMill ? millFormValuesFrom(editedMill) : EMPTY_MILL_FORM
    clearLastOutcome()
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

  const addMill = async ({ values, isNewVersionOfExistingNumber }: MillEditor) => {
    const added = await (isNewVersionOfExistingNumber ? addMillVersion : createMill)(
      toNewMill(values),
    )
    const reloaded = await reloadMillsOrWarn()
    if (reloaded) {
      pinFromRows(
        reloaded.map((mill) => ({ ...mill, id: millRowId(mill) })),
        (mill) => mill.millId === added.millId,
      )
    }
    reportOutcome(
      'success',
      isNewVersionOfExistingNumber
        ? `New version of mill ${added.millNumber} added`
        : `Mill ${added.millNumber} added`,
    )
  }

  const editMill = async (millId: number, update: MillUpdate) => {
    const saved = withDatesOnly(await updateMill(millId, update))
    // Show the saved row at its new revision now, so the next edit starts from it even if the
    // reload fails.
    setMills((rows) => rows.map((mill) => (mill.millId === millId ? saved : mill)))
    await reloadMillsOrWarn()
    reportOutcome('success', `Mill ${saved.millNumber} saved`)
  }

  const saveMill = async (filledEditor: MillEditor) => {
    const { editedMill, values } = filledEditor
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
    try {
      if (editedMill?.millId === undefined) await addMill(attempt)
      else await editMill(editedMill.millId, toMillUpdate(values, editedMill))
      setEditor(null)
    } catch (error) {
      const refusal = failureMessageFor(error)
      const isStale = editedMill && error instanceof ApiError && error.status === 409
      const currentMills = isStale ? await reloadMillsOrWarn() : undefined
      const changedMill = currentMills?.find((mill) => mill.millId === editedMill?.millId)
      if (currentMills && !changedMill) {
        // The mill was deleted meanwhile, so there is nothing left to edit.
        setEditor(null)
        setActionErrors({ save: refusal })
        return
      }
      setEditor({ ...attempt, refusal, changedMill })
    }
  }

  const confirmDelete = async ({ mill }: MillDeletion) => {
    if (mill.millId === undefined) return
    const dropDeletedMill = async () => {
      setMills((rows) => rows.filter((row) => row.millId !== mill.millId))
      await reloadMillsOrWarn()
      setDeletion(null)
    }

    setDeletion({ mill, isPending: true })
    try {
      await deleteMill(mill.millId, mill.revisionCount)
    } catch (error) {
      const status = error instanceof ApiError ? error.status : undefined
      if (status === 404) {
        // Someone else deleted it first. It is gone, as the user asked, so drop the row rather than
        // report a failure that every retry would repeat.
        await dropDeletedMill()
        reportOutcome(
          'info',
          `Mill ${mill.millNumber} already deleted`,
          'Someone else deleted this mill version first.',
        )
      } else if (status === 409) {
        // Someone else changed the mill, so the dialog no longer describes it. The table shows its
        // current values for the user to review.
        await reloadMillsOrWarn()
        setDeletion(null)
        setActionErrors({ delete: failureMessageFor(error) })
      } else {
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
      return
    }
    await dropDeletedMill()
    reportOutcome('success', `Mill ${mill.millNumber} deleted`)
  }

  const handleExport = (format: 'csv' | 'pdf') => {
    clearLastOutcome()
    exportMills(format)
      .then(() => reportOutcome('success', `Mill table exported to ${format.toUpperCase()}`))
      .catch(() =>
        setActionErrors({
          export: `Failed to export the mill table as ${format.toUpperCase()}.`,
        }),
      )
  }

  const rowsToDisplay = useMemo(
    () =>
      filtered
        .slice()
        .sort((a, b) => a.millName.localeCompare(b.millName))
        .map((r) => ({ ...r, id: millRowId(r) })),
    [filtered],
  )

  const isLoadingResults = hasSearched && loadStatus === 'loading'
  const tableState = !hasSearched ? 'initial' : loadStatus === 'failed' ? 'error' : 'no-results'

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
              clearLastOutcome()
              setDeletion({ mill, isPending: false })
            }}
          />
        )}
      </TableCell>
    )
  }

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
          <PageNotifications
            ref={notificationsRef}
            errors={{ load: loadError, ...actionErrors }}
            titleFor={(key) => ERROR_TITLES[key]}
            notifications={outcomes}
            onDismiss={dismissNotification}
          />
          <TableResultsToolbar
            totalItems={hasSearched && loadStatus === 'loaded' ? filtered.length : undefined}
            isLoading={isLoadingResults}
          >
            {filtered.length > 0 && <ExportMenu onExport={handleExport} />}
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
              isLoading={isLoadingResults}
              tableState={tableState}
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
            <RefusalMessage
              title={editor.changedMill ? 'This mill has changed' : 'Mill not saved'}
              reason={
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
