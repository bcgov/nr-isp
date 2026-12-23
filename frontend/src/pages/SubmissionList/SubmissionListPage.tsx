import { Column, Form, Grid, InlineLoading, TableCell, TextInput } from '@carbon/react'
import { useEffect, useMemo, useRef, useState, type FormEvent, type ReactNode } from 'react'
import { Link } from 'react-router-dom'
import ClearButton from '@/components/common/ClearButton/ClearButton'
import Dropdown from '@/components/common/Dropdown/Dropdown'
import ExportButtons from '@/components/common/ExportButtons/ExportButtons'
import MultiSelectWithTags from '@/components/common/MultiSelectWithTags/MultiSelectWithTags'
import PageNotifications from '@/components/common/PageNotifications/PageNotifications'
import ReusableDataTable, {
  type DataTableCell,
  type TypedDataTableRow,
} from '@/components/common/ReusableDataTable/ReusableDataTable'
import SearchButton from '@/components/common/SearchButton/SearchButton'
import { useNotifications } from '@/context/notification/useNotifications'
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
  render: (row: Row) => ReactNode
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
  { value: '', label: 'Select...' },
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
    render: (row) => (row.millNumber === null ? '' : `${row.millNumber} - ${row.millName}`),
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
    header: 'Contact Name',
    isSortable: true,
    render: (row) => row.contactName,
  },
  {
    key: 'contactPhoneNumber',
    header: 'Contact Phone',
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

/** The same rules the API applies, so most mistakes are caught before a request. */
const validate = (values: FormValues, kind: SubmissionListKind): Record<string, string> => {
  const errors: Record<string, string> = {}
  for (const { monthKey, yearKey } of MONTH_RANGE_ENDS) {
    const month = values[monthKey]
    const year = values[yearKey]
    if (month && !year) errors[yearKey] = 'Enter a year for the selected month.'
    if (year && !month) errors[monthKey] = 'Select a month for the entered year.'
    if (year && (year.length !== 4 || Number(year) < EARLIEST_REPORT_YEAR)) {
      errors[yearKey] = `Enter a four-digit year from ${EARLIEST_REPORT_YEAR}.`
    }
  }
  const filters = toFilters(values)
  if (
    filters.fromReportMonth &&
    filters.toReportMonth &&
    filters.fromReportMonth > filters.toReportMonth &&
    !errors.fromYear &&
    !errors.toYear
  ) {
    errors.toMonth = 'The To month cannot be before the From month.'
  }
  if (values.millIds.length > 0 && values.sellPriceZoneCodes.length > 0) {
    errors.millIds = 'Filter by mill or by zone, not both.'
  }
  const hasFilter =
    values.millIds.length > 0 ||
    values.sellPriceZoneCodes.length > 0 ||
    !!values.statusCode ||
    (kind === 'inbox' && !!values.submissionId) ||
    !!filters.fromReportMonth ||
    !!filters.toReportMonth
  if (!hasFilter && Object.keys(errors).length === 0) {
    errors.form =
      kind === 'inbox'
        ? 'Choose at least one filter: mill, zone, status, tracking number, or a From or To month.'
        : 'Choose at least one filter: mill, zone, status, or a From or To month.'
  }
  return errors
}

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
  const [values, setValues] = useState<FormValues>(() => toFormValues(query?.filters ?? NO_FILTERS))
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({})
  const [errors, setErrors] = useState<Record<string, string | null>>({})
  // The query whose response is on screen. The previous rows stay visible while the next loads.
  const [loaded, setLoaded] = useState<{ query: ListQuery; page: ResultPage<Row> | null } | null>(
    null,
  )
  const isLoading = query !== null && loaded?.query !== query
  const result = query ? (loaded?.page ?? null) : null

  const [millOptions, setMillOptions] = useState<SelectOption[]>([])
  const [zoneOptions, setZoneOptions] = useState<SelectOption[]>([])
  const [statusCodes, setStatusCodes] = useState<StatusCode[]>([])

  const { notifySuccess } = useNotifications()
  const notificationsRef = useRef<HTMLDivElement>(null)
  useScrollToTopOnError(errors, notificationsRef)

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
        setError('list', null)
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

  const setValue = <K extends keyof FormValues>(key: K, value: FormValues[K]) =>
    setValues((previous) => ({ ...previous, [key]: value }))

  const handleSearch = (event: FormEvent) => {
    event.preventDefault()
    const formErrors = validate(values, kind)
    setFieldErrors(formErrors)
    setError('form', formErrors.form ?? null)
    if (Object.keys(formErrors).length > 0) return
    setQuery({
      filters: toFilters(values),
      sort: query?.sort ?? null,
      page: 1,
      pageSize: query?.pageSize ?? DEFAULT_PAGE_SIZE,
    })
  }

  const handleClear = () => {
    sessionStorage.removeItem(storageKey)
    setValues(toFormValues(NO_FILTERS))
    setFieldErrors({})
    setErrors({})
    setQuery(null)
    setLoaded(null)
  }

  const handleSortChange = (key: string | null, direction: 'ASC' | 'DESC' | 'NONE') =>
    setQuery(
      (previous) =>
        previous && {
          ...previous,
          sort: key && direction !== 'NONE' ? { field: key, direction } : null,
          page: 1,
        },
    )

  const handlePaginationChange = (page: number, pageSize: number) =>
    setQuery(
      (previous) =>
        previous && {
          ...previous,
          page: pageSize === previous.pageSize ? page : 1,
          pageSize,
        },
    )

  const handleExport = (format: 'csv' | 'pdf') => {
    if (!query) return
    exportSubmissionList(kind, format, query.filters, query.sort)
      .then(() => {
        setError('export', null)
        notifySuccess(`${title} exported to ${format.toUpperCase()}`)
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
        header: 'Sales Summary',
        render: (row) => (
          <Link className="cds--link" to={`/sales-summary/${row.millReportSubmissionId}`}>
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

  const tableState = !query
    ? 'initial'
    : errors.list
      ? 'error'
      : result?.content.length === 0
        ? 'no-results'
        : undefined

  const rowsById = useMemo(
    () => new Map((result?.content ?? []).map((row) => [String(row.millReportSubmissionId), row])),
    [result],
  )

  const renderCell = (tableRow: TypedDataTableRow, cell: DataTableCell): ReactNode => {
    const row = rowsById.get(tableRow.id)
    const column = allColumns.find((c) => c.key === cell.info.header)
    return <TableCell key={cell.id}>{row && column ? column.render(row) : null}</TableCell>
  }

  const errorTitle = (key: string): string =>
    ({
      load: 'Unable to load the filters',
      form: 'Choose a filter',
      list: 'Unable to search',
      export: 'Unable to export',
    })[key] ?? 'Error'

  const statusOptions = [{ code: '', description: 'Select...' }, ...statusCodes]

  return (
    <section className="isp-page isp-page--wide">
      <Grid>
        <Column lg={16} md={8} sm={4}>
          <PageNotifications
            ref={notificationsRef}
            errors={errors}
            titleFor={errorTitle}
            onDismiss={(key) => setError(key, null)}
          />
        </Column>
        <Column lg={16} md={8} sm={4}>
          <h1>{title}</h1>
        </Column>

        <Column lg={16} md={8} sm={4}>
          <Form onSubmit={handleSearch} noValidate>
            <Grid>
              <Column md={8} lg={8}>
                <MultiSelectWithTags
                  id={`${kind}-mill-select`}
                  titleText="Mill"
                  items={millOptions}
                  selectedIds={values.millIds}
                  onChange={(ids) => setValue('millIds', ids)}
                  dropdownLabel="Filter by mill"
                  invalidText={fieldErrors.millIds}
                  showClearButton={true}
                />
              </Column>
              <Column md={4} lg={4}>
                <MultiSelectWithTags
                  id={`${kind}-zone-select`}
                  titleText="Zone"
                  items={zoneOptions}
                  selectedIds={values.sellPriceZoneCodes}
                  onChange={(ids) => setValue('sellPriceZoneCodes', ids)}
                  dropdownLabel="Filter by zone"
                  showClearButton={true}
                />
              </Column>
            </Grid>
            <Grid className="isp-submission-list__row">
              <Column md={4} lg={4}>
                <Dropdown
                  id={`${kind}-status-select`}
                  titleText={statusLabel}
                  label="Select..."
                  items={statusOptions}
                  itemToString={(item) =>
                    item
                      ? item.code
                        ? `${item.code} - ${item.description}`
                        : item.description
                      : ''
                  }
                  selectedItem={statusOptions.find((o) => o.code === values.statusCode) ?? null}
                  onChange={({ selectedItem }) => setValue('statusCode', selectedItem?.code ?? '')}
                />
              </Column>
              {kind === 'inbox' && (
                <Column md={4} lg={4}>
                  <TextInput
                    id="inbox-tracking-number"
                    labelText="Tracking No."
                    value={values.submissionId}
                    onChange={(event) =>
                      setValue('submissionId', filterIntegerInput(event.target.value))
                    }
                    maxLength={10}
                    inputMode="numeric"
                  />
                </Column>
              )}
            </Grid>
            <Grid className="isp-submission-list__row">
              {MONTH_RANGE_ENDS.map(({ end, legend, monthKey, yearKey }) => (
                <Column md={4} lg={4} key={end}>
                  <fieldset className="isp-submission-list__month">
                    <legend className="cds--label">{legend}</legend>
                    <Dropdown
                      id={`${kind}-${end}-month`}
                      titleText="Month"
                      label="Select..."
                      items={MONTH_OPTIONS}
                      itemToString={(item) => (item ? item.label : '')}
                      selectedItem={MONTH_OPTIONS.find((o) => o.value === values[monthKey]) ?? null}
                      onChange={({ selectedItem }) => setValue(monthKey, selectedItem?.value ?? '')}
                      invalid={!!fieldErrors[monthKey]}
                      invalidText={fieldErrors[monthKey]}
                    />
                    <TextInput
                      id={`${kind}-${end}-year`}
                      labelText="Year"
                      value={values[yearKey]}
                      onChange={(event) =>
                        setValue(yearKey, filterIntegerInput(event.target.value))
                      }
                      maxLength={4}
                      inputMode="numeric"
                      invalid={!!fieldErrors[yearKey]}
                      invalidText={fieldErrors[yearKey]}
                    />
                  </fieldset>
                </Column>
              ))}
            </Grid>
            <Grid>
              <Column md={8} lg={8} className="isp-submission-list__actions">
                <SearchButton isLoading={isLoading} />
                <ClearButton onClick={handleClear} kind="ghost" label="Clear filters" />
              </Column>
            </Grid>
          </Form>
        </Column>

        <Column lg={16} md={8} sm={4} className="isp-submission-list__results">
          {isLoading && <InlineLoading description="Loading results…" />}
          {!isLoading && result && result.content.length > 0 && (
            <div className="isp-submission-list__export">
              <ExportButtons onExport={handleExport} size="md" />
            </div>
          )}
          <ReusableDataTable
            headers={headers}
            rows={rows}
            isSortable
            renderCell={renderCell}
            paginationMode="server"
            serverPage={query?.page ?? 1}
            serverPageSize={query?.pageSize ?? DEFAULT_PAGE_SIZE}
            serverTotalItems={result?.totalElements ?? 0}
            onPaginationChange={handlePaginationChange}
            serverSortKey={query?.sort?.field ?? null}
            serverSortDirection={query?.sort?.direction ?? 'NONE'}
            onSortChange={handleSortChange}
            tableState={tableState}
          />
        </Column>
      </Grid>
    </section>
  )
}

export default SubmissionListPage
