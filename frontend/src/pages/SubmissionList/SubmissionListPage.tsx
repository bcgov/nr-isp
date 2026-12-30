import { Form, TableCell, TextInput } from '@carbon/react'
import {
  useEffect,
  useMemo,
  useRef,
  useState,
  type CSSProperties,
  type FormEvent,
  type ReactNode,
} from 'react'
import { Link } from 'react-router-dom'
import ClearButton from '@/components/common/ClearButton/ClearButton'
import Dropdown from '@/components/common/Dropdown/Dropdown'
import ExportMenu from '@/components/common/ExportMenu/ExportMenu'
import MultiSelectWithTags from '@/components/common/MultiSelectWithTags/MultiSelectWithTags'
import PageNotifications from '@/components/common/PageNotifications/PageNotifications'
import ReusableDataTable, {
  type DataTableCell,
  type TypedDataTableRow,
} from '@/components/common/ReusableDataTable/ReusableDataTable'
import SearchButton from '@/components/common/SearchButton/SearchButton'
import TableResultsToolbar from '@/components/common/TableResultsToolbar/TableResultsToolbar'
import { useScrollToTopOnError } from '@/hooks/useScrollToTopOnError'
import type { ResultPage, StatusCode, SubmissionSource } from '@/interfaces/SubmissionList'
import { getIspSellPriceZoneCodes, getMills } from '@/service/mills-service'
import {
  exportSubmissionList,
  getStatusCodes,
  getSubmissionListPage,
  type SubmissionListFilters,
  type SubmissionListKind,
  type SubmissionListSort,
} from '@/service/submission-list-service'
import { toIsoLocalDate } from '@/utils/dateFormatter'
import { filterIntegerInput } from '@/utils/validations'
import './SubmissionListPage.scss'

/** The fields both lists show. A detached rejection has no report, month or mill. */
export type SubmissionListRow = {
  millReportSubmissionId: number
  millReportId: number | null
  submissionId: number | null
  submissionSource: SubmissionSource
  reportMonth: string | null
  millNumber: number | null
  millName: string | null
  ispSellPriceZoneCode: string | null
  contactName: string | null
  contactPhoneNumber: string | null
}

export type SubmissionListColumn<Row> = {
  /** The API's sort field for a sortable column. */
  key: string
  header: string
  isSortable?: boolean
  /** An empty value is shown as a dash. */
  render: (row: Row, statusDescriptions: Map<string, string>) => ReactNode
}

/** The search that produced the rows on screen, kept so returning to the page restores it. */
type ListQuery = {
  filters: SubmissionListFilters
  sort: SubmissionListSort | null
  /** One-based, as Carbon's pagination counts. */
  page: number
  pageSize: number
}

type FormValues = {
  millIds: string[]
  sellPriceZoneCodes: string[]
  statusCode: string
  submissionId: string
  fromMonth: string
  fromYear: string
  toMonth: string
  toYear: string
}

type SelectOption = { id: string; name: string }

const DEFAULT_PAGE_SIZE = 100

const EXPORT_CONFIRMATION_ID = 'export-confirmation'

const EARLIEST_REPORT_YEAR = 1990

const NO_FILTERS: SubmissionListFilters = {
  millIds: [],
  sellPriceZoneCodes: [],
  statusCode: '',
  submissionId: '',
  fromReportMonth: '',
  toReportMonth: '',
}

const MONTH_NAMES = [
  'January',
  'February',
  'March',
  'April',
  'May',
  'June',
  'July',
  'August',
  'September',
  'October',
  'November',
  'December',
]

const MONTH_OPTIONS = [
  { value: '', label: 'No month' },
  ...MONTH_NAMES.map((name, index) => ({ value: String(index + 1).padStart(2, '0'), label: name })),
]

/** A report month such as 2024-03 as Mar 2024. */
export const formatReportMonth = (reportMonth: string | null): string => {
  if (!reportMonth) return ''
  const [year, month] = reportMonth.split('-')
  return `${MONTH_NAMES[Number(month) - 1].slice(0, 3)} ${year}`
}

/** The two ends of the report month range and their form fields. */
const MONTH_RANGE_ENDS = [
  { end: 'from', legend: 'Report month from', monthKey: 'fromMonth', yearKey: 'fromYear' },
  { end: 'to', legend: 'Report month to', monthKey: 'toMonth', yearKey: 'toYear' },
] as const

const NO_VALUE = '—'

const SOURCE_LABEL: Record<SubmissionSource, string> = {
  ESF: 'ESF',
  DIRECT_UPLOAD: 'Direct upload',
  STAFF_ENTRY: 'Staff entry',
}

/** Submission, report and tracking numbers, source, zone and mill, in that order. */
export const leadingColumns = <Row extends SubmissionListRow>(): SubmissionListColumn<Row>[] => [
  {
    key: 'millReportSubmissionId',
    header: 'Submission No.',
    isSortable: true,
    render: (row) => row.millReportSubmissionId,
  },
  {
    key: 'millReportId',
    header: 'Report No.',
    isSortable: true,
    render: (row) => row.millReportId,
  },
  {
    key: 'submissionId',
    header: 'Tracking No.',
    isSortable: true,
    render: (row) => row.submissionId,
  },
  {
    key: 'submissionSource',
    header: 'Source',
    render: (row) => SOURCE_LABEL[row.submissionSource],
  },
  {
    key: 'ispSellPriceZoneCode',
    header: 'Zone',
    isSortable: true,
    render: (row) => row.ispSellPriceZoneCode,
  },
  {
    key: 'millNumber',
    header: 'Mill',
    isSortable: true,
    render: (row) => (row.millNumber === null ? null : `${row.millNumber} - ${row.millName}`),
  },
]

/** Report month and contact. */
export const trailingColumns = <Row extends SubmissionListRow>(): SubmissionListColumn<Row>[] => [
  {
    key: 'reportMonth',
    header: 'Month',
    isSortable: true,
    render: (row) => formatReportMonth(row.reportMonth),
  },
  {
    key: 'contactName',
    header: 'Contact name',
    isSortable: true,
    render: (row) => row.contactName,
  },
  {
    key: 'contactPhoneNumber',
    header: 'Contact phone',
    isSortable: true,
    render: (row) => row.contactPhoneNumber,
  },
]

const toReportMonth = (year: string, month: string): string =>
  year && month ? `${year}-${month}` : ''

const toFormValues = (filters: SubmissionListFilters): FormValues => {
  const [fromYear = '', fromMonth = ''] = filters.fromReportMonth.split('-')
  const [toYear = '', toMonth = ''] = filters.toReportMonth.split('-')
  return {
    millIds: filters.millIds,
    sellPriceZoneCodes: filters.sellPriceZoneCodes,
    statusCode: filters.statusCode,
    submissionId: filters.submissionId,
    fromMonth,
    fromYear,
    toMonth,
    toYear,
  }
}

const toFilters = (values: FormValues): SubmissionListFilters => ({
  millIds: values.millIds,
  sellPriceZoneCodes: values.sellPriceZoneCodes,
  statusCode: values.statusCode,
  submissionId: values.submissionId,
  fromReportMonth: toReportMonth(values.fromYear, values.fromMonth),
  toReportMonth: toReportMonth(values.toYear, values.toMonth),
})

/** The fields a search can refuse, and each one's element id after the list's own prefix. */
const CHECKED_FIELD_IDS = {
  millIds: 'mill-select',
  fromMonth: 'from-month',
  fromYear: 'from-year',
  toMonth: 'to-month',
  toYear: 'to-year',
}

type CheckedField = keyof typeof CHECKED_FIELD_IDS

/**
 * The same rules the API applies, so most mistakes are caught before a request. Messages are in the
 * order of their fields on the page.
 */
const validate = (values: FormValues): Partial<Record<CheckedField, string>> => {
  const errors: Partial<Record<CheckedField, string>> = {}
  if (values.millIds.length > 0 && values.sellPriceZoneCodes.length > 0) {
    errors.millIds = 'Filter by mill or by zone, not both.'
  }
  for (const { monthKey, yearKey } of MONTH_RANGE_ENDS) {
    const month = values[monthKey]
    const year = values[yearKey]
    if (month && !year) errors[yearKey] = 'Enter a year for the selected month.'
    if (year && !month) errors[monthKey] = 'Select a month for the entered year.'
    if (year && (year.length !== 4 || Number(year) < EARLIEST_REPORT_YEAR)) {
      errors[yearKey] = `Enter a four-digit year from ${EARLIEST_REPORT_YEAR}.`
    }
  }
  const { fromReportMonth, toReportMonth } = toFilters(values)
  if (
    fromReportMonth &&
    toReportMonth &&
    fromReportMonth > toReportMonth &&
    !errors.fromYear &&
    !errors.toYear
  ) {
    errors.toMonth = 'The To month cannot be before the From month.'
  }
  return errors
}

const hasAnyFilter = (filters: SubmissionListFilters): boolean =>
  Object.values(filters).some((value) => value.length > 0)

const restoreQuery = (storageKey: string): ListQuery | null => {
  try {
    const saved = JSON.parse(sessionStorage.getItem(storageKey) ?? 'null') as ListQuery | null
    return saved?.filters && saved.page > 0 && saved.pageSize > 0
      ? { ...saved, filters: { ...NO_FILTERS, ...saved.filters } }
      : null
  } catch {
    return null
  }
}

type SubmissionListPageProps<Row extends SubmissionListRow> = {
  kind: SubmissionListKind
  title: string
  subtitle: string
  statusLabel: string
  columns: SubmissionListColumn<Row>[]
  /** Searched when the page opens with nothing to restore. Without it the page waits for Search. */
  openingFilters?: Partial<SubmissionListFilters>
}

/**
 * The staff Inbox and Search: filters, a server-sorted and paged table, exports and a link to each
 * submission's sales summary. The last search, sort and page are kept for the browser session, so
 * coming back from a sales summary shows the same rows.
 */
const SubmissionListPage = <Row extends SubmissionListRow>({
  kind,
  title,
  subtitle,
  statusLabel,
  columns,
  openingFilters,
}: SubmissionListPageProps<Row>) => {
  const storageKey = `isp-${kind}-list`
  const [query, setQuery] = useState<ListQuery | null>(
    () =>
      restoreQuery(storageKey) ??
      (openingFilters
        ? {
            filters: { ...NO_FILTERS, ...openingFilters },
            sort: null,
            page: 1,
            pageSize: DEFAULT_PAGE_SIZE,
          }
        : null),
  )
  const [hasUserRequestedRows, setHasUserRequestedRows] = useState(false)
  const [values, setValues] = useState<FormValues>(() => toFormValues(query?.filters ?? NO_FILTERS))
  // Set by a search the filters did not pass, so each message goes as soon as its field is corrected.
  const [isShowingFieldErrors, setIsShowingFieldErrors] = useState(false)
  const fieldErrors = isShowingFieldErrors ? validate(values) : {}
  const [errors, setErrors] = useState<Record<string, string | null>>({})
  // The query whose response is on screen. Its count stays in the toolbar while the next one loads.
  const [loaded, setLoaded] = useState<{ query: ListQuery; page: ResultPage<Row> | null } | null>(
    null,
  )
  const isLoading = query !== null && loaded?.query !== query
  const result = query ? (loaded?.page ?? null) : null
  const resultsRef = useRef<HTMLElement>(null)
  // Placeholder rows are narrower than most content. The table keeps this width while they show, so
  // one scrolled sideways stays where it is and the header just sorted stays in view.
  const [tableWidthBeforeLoading, setTableWidthBeforeLoading] = useState(0)

  const [millOptions, setMillOptions] = useState<SelectOption[]>([])
  const [zoneOptions, setZoneOptions] = useState<SelectOption[]>([])
  const [statusCodes, setStatusCodes] = useState<StatusCode[]>([])

  const [exportConfirmation, setExportConfirmation] = useState<string | null>(null)
  const notificationsRef = useRef<HTMLDivElement>(null)
  // Only a failure of something the user did moves the page and the focus to its message. What fails
  // as the page opens is shown without moving anyone who has just arrived.
  const errorsToReveal = useMemo(
    () => ({
      form: errors.form,
      export: errors.export,
      list: hasUserRequestedRows ? errors.list : null,
    }),
    [errors, hasUserRequestedRows],
  )
  useScrollToTopOnError(errorsToReveal, notificationsRef, 'element')

  const setError = (key: string, message: string | null) =>
    setErrors((previous) => ({ ...previous, [key]: message }))

  useEffect(() => {
    let mounted = true
    const today = toIsoLocalDate(new Date())
    Promise.all([getMills(), getIspSellPriceZoneCodes(), getStatusCodes(kind)])
      .then(([mills, zones, codes]) => {
        if (!mounted) return
        setMillOptions(
          mills
            .slice()
            .sort((a, b) => a.millName.localeCompare(b.millName) || a.millNumber - b.millNumber)
            .map((mill) => {
              const effective = mill.effectiveDate?.split('T')[0]
              const expiry = mill.expiryDate?.split('T')[0]
              let period = ''
              if (expiry && expiry < today) period = ` (expired ${expiry})`
              else if (effective && effective > today) period = ` (effective ${effective})`
              return {
                id: String(mill.millId),
                name: `${mill.millNumber} - ${mill.millName}${period}`,
              }
            }),
        )
        setZoneOptions(
          zones
            .slice()
            .sort((a, b) => a.ispSellPriceZoneCode.localeCompare(b.ispSellPriceZoneCode))
            .map((zone) => ({
              id: zone.ispSellPriceZoneCode,
              name: `${zone.ispSellPriceZoneCode} - ${zone.description}`,
            })),
        )
        setStatusCodes(codes)
      })
      .catch(() => {
        if (mounted) {
          setError('load', 'The filter choices could not be loaded. Refresh the page to try again.')
        }
      })
    return () => {
      mounted = false
    }
  }, [kind])

  useEffect(() => {
    if (!query) return
    sessionStorage.setItem(storageKey, JSON.stringify(query))
    let cancelled = false
    getSubmissionListPage<Row>(kind, query.filters, query.sort, query.page - 1, query.pageSize)
      .then((page) => {
        if (cancelled) return
        // Rows may have left the list since this page was saved; show its new last page.
        if (page.content.length === 0 && page.totalElements > 0 && query.page > 1) {
          setQuery({ ...query, page: page.totalPages })
          return
        }
        setLoaded({ query, page })
      })
      .catch((error: unknown) => {
        if (cancelled) return
        setLoaded({ query, page: null })
        setError('list', error instanceof Error ? error.message : 'The list could not be loaded.')
      })
    return () => {
      cancelled = true
    }
  }, [kind, query, storageKey])

  /** Runs a search, sort or page change. Whatever went wrong with the last one no longer applies. */
  const load = (nextQuery: ListQuery) => {
    const table = resultsRef.current?.querySelector('table')
    setTableWidthBeforeLoading(table?.getBoundingClientRect().width ?? 0)
    setErrors((previous) => ({ ...previous, form: null, list: null }))
    setHasUserRequestedRows(true)
    setQuery(nextQuery)
  }

  const setValue = <K extends keyof FormValues>(key: K, value: FormValues[K]) => {
    setValues((previous) => ({ ...previous, [key]: value }))
    if (errors.form) setError('form', null)
  }

  const handleSearch = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const [firstInvalidField] = Object.keys(validate(values)) as CheckedField[]
    setIsShowingFieldErrors(!!firstInvalidField)
    if (firstInvalidField) {
      setError('form', null)
      // Carbon puts a text field's id on its input, and a menu's on the element around its control.
      const fieldId = `${kind}-${CHECKED_FIELD_IDS[firstInvalidField]}`
      document
        .querySelector<HTMLElement>(`input#${fieldId}, #${fieldId} input, #${fieldId} button`)
        ?.focus()
      return
    }
    const filters = toFilters(values)
    if (!hasAnyFilter(filters)) {
      setError(
        'form',
        kind === 'inbox'
          ? 'Choose at least one filter: mill, zone, status, tracking number, or a From or To month.'
          : 'Choose at least one filter: mill, zone, status, or a From or To month.',
      )
      return
    }
    load({
      filters,
      sort: query?.sort ?? null,
      page: 1,
      pageSize: query?.pageSize ?? DEFAULT_PAGE_SIZE,
    })
  }

  const handleClear = () => {
    sessionStorage.removeItem(storageKey)
    setValues(toFormValues(NO_FILTERS))
    setIsShowingFieldErrors(false)
    setErrors({})
    setExportConfirmation(null)
    setQuery(null)
    setLoaded(null)
  }

  const handleSortChange = (key: string | null, direction: 'ASC' | 'DESC' | 'NONE') => {
    if (!query) return
    load({
      ...query,
      sort: key && direction !== 'NONE' ? { field: key, direction } : null,
      page: 1,
    })
  }

  const handlePaginationChange = (page: number, pageSize: number) => {
    if (!query) return
    load({ ...query, page: pageSize === query.pageSize ? page : 1, pageSize })
  }

  const handleExport = (format: 'csv' | 'pdf') => {
    if (!query) return
    setExportConfirmation(null)
    exportSubmissionList(kind, format, query.filters, query.sort)
      .then(() => {
        setError('export', null)
        setExportConfirmation(`${title} exported to ${format.toUpperCase()}`)
      })
      .catch(() =>
        setError(
          'export',
          format === 'pdf'
            ? 'The list could not be exported as PDF. Try exporting as CSV.'
            : 'The list could not be exported as CSV.',
        ),
      )
  }

  const allColumns: SubmissionListColumn<Row>[] = useMemo(
    () => [
      ...columns,
      {
        key: 'salesSummary',
        header: 'Sales summary',
        render: (row) => (
          <Link
            className="cds--link"
            to={`/sales-summary/${row.millReportSubmissionId}`}
            aria-label={`Details of submission ${row.millReportSubmissionId}`}
          >
            Details
          </Link>
        ),
      },
    ],
    [columns],
  )

  const headers = allColumns.map((column) => ({
    key: column.key,
    header: column.header,
    isSortable: !!column.isSortable,
  }))

  const rows = useMemo(
    () => (result?.content ?? []).map((row) => ({ id: String(row.millReportSubmissionId) })),
    [result],
  )

  const hasFailed = query !== null && !isLoading && result === null
  const tableState = !query ? 'initial' : hasFailed ? 'error' : 'no-results'

  const rowsById = useMemo(
    () => new Map((result?.content ?? []).map((row) => [String(row.millReportSubmissionId), row])),
    [result],
  )

  const statusDescriptions = useMemo(
    () => new Map(statusCodes.map(({ code, description }) => [code, description])),
    [statusCodes],
  )

  const renderCell = (tableRow: TypedDataTableRow, cell: DataTableCell): ReactNode => {
    const row = rowsById.get(tableRow.id)
    const column = allColumns.find((c) => c.key === cell.info.header)
    return (
      <TableCell key={cell.id} className={`isp-submission-list__cell--${cell.info.header}`}>
        {(row && column?.render(row, statusDescriptions)) || NO_VALUE}
      </TableCell>
    )
  }

  const errorTitle = (key: string): string =>
    ({
      load: 'Unable to load the filters',
      form: 'Choose a filter',
      list: 'Search failed',
      export: 'Unable to export',
    })[key] ?? 'Error'

  const statusOptions = [{ code: '', description: 'All' }, ...statusCodes]

  return (
    <div className="isp-page isp-page--wide search-page isp-submission-list">
      <header>
        <h1>{title}</h1>
        <p className="isp-page__lead">{subtitle}</p>
      </header>

      <Form
        role="search"
        aria-label={title}
        className="search-page__form"
        onSubmit={handleSearch}
        noValidate
      >
        <div className="search-page__filters">
          <div className="search-page__wide-filter">
            <MultiSelectWithTags
              id={`${kind}-mill-select`}
              titleText="Mill"
              items={millOptions}
              selectedIds={values.millIds}
              onChange={(ids) => setValue('millIds', ids)}
              dropdownLabel="Filter by mill"
              invalidText={fieldErrors.millIds}
              tagsLayout="inline"
              showClearButton={false}
            />
          </div>
          <MultiSelectWithTags
            id={`${kind}-zone-select`}
            titleText="Zone"
            items={zoneOptions}
            selectedIds={values.sellPriceZoneCodes}
            onChange={(ids) => setValue('sellPriceZoneCodes', ids)}
            dropdownLabel="Filter by zone"
            tagsLayout="inline"
            showClearButton={false}
          />
          <Dropdown
            id={`${kind}-status-select`}
            titleText={statusLabel}
            items={statusOptions}
            itemToString={(item) =>
              item ? (item.code ? `${item.code} - ${item.description}` : item.description) : ''
            }
            selectedItem={statusOptions.find((o) => o.code === values.statusCode) ?? null}
            onChange={({ selectedItem }) => setValue('statusCode', selectedItem?.code ?? '')}
          />
          {MONTH_RANGE_ENDS.map(({ end, legend, monthKey, yearKey }) => (
            <fieldset className="isp-submission-list__month" key={end}>
              <legend className="cds--label">{legend}</legend>
              <Dropdown
                id={`${kind}-${end}-month`}
                titleText="Month"
                hideLabel
                label="Month"
                items={MONTH_OPTIONS}
                itemToString={(item) => (item ? item.label : '')}
                selectedItem={MONTH_OPTIONS.find((o) => o.value && o.value === values[monthKey])}
                onChange={({ selectedItem }) => setValue(monthKey, selectedItem?.value ?? '')}
                invalidText={fieldErrors[monthKey]}
              />
              <TextInput
                id={`${kind}-${end}-year`}
                labelText="Year"
                hideLabel
                placeholder="Year"
                value={values[yearKey]}
                onChange={(event) => setValue(yearKey, filterIntegerInput(event.target.value))}
                maxLength={4}
                inputMode="numeric"
                invalid={!!fieldErrors[yearKey]}
                invalidText={fieldErrors[yearKey]}
              />
            </fieldset>
          ))}
          {kind === 'inbox' && (
            <TextInput
              id="inbox-tracking-number"
              labelText="Tracking No."
              placeholder="Tracking number"
              value={values.submissionId}
              onChange={(event) => setValue('submissionId', filterIntegerInput(event.target.value))}
              maxLength={10}
              inputMode="numeric"
            />
          )}
        </div>
        <div className="search-page__actions">
          <ClearButton onClick={handleClear} kind="tertiary" label="Clear filters" />
          <SearchButton />
        </div>
      </Form>

      <PageNotifications
        ref={notificationsRef}
        errors={errors}
        titleFor={errorTitle}
        notifications={
          exportConfirmation
            ? [{ id: EXPORT_CONFIRMATION_ID, kind: 'success', title: exportConfirmation }]
            : []
        }
        onDismiss={(key) =>
          key === EXPORT_CONFIRMATION_ID ? setExportConfirmation(null) : setError(key, null)
        }
      />

      <section
        ref={resultsRef}
        className="search-page__results"
        aria-label={`${title} results`}
        style={{ '--table-width-before-loading': `${tableWidthBeforeLoading}px` } as CSSProperties}
      >
        {query && !hasFailed && (
          <TableResultsToolbar totalItems={result?.totalElements} isLoading={isLoading}>
            {!isLoading && rows.length > 0 && <ExportMenu onExport={handleExport} />}
          </TableResultsToolbar>
        )}
        <ReusableDataTable
          headers={headers}
          rows={rows}
          isSortable
          isLoading={isLoading}
          size="md"
          renderCell={renderCell}
          paginationMode="server"
          paginationPlacement="bottom"
          paginationItemName="submissions"
          serverPage={query?.page ?? 1}
          serverPageSize={query?.pageSize ?? DEFAULT_PAGE_SIZE}
          serverTotalItems={result?.totalElements ?? 0}
          onPaginationChange={handlePaginationChange}
          serverSortKey={query?.sort?.field ?? null}
          serverSortDirection={query?.sort?.direction ?? 'NONE'}
          onSortChange={handleSortChange}
          tableState={tableState}
        />
      </section>
    </div>
  )
}

export default SubmissionListPage
