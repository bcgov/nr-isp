import { TableCell } from '@carbon/react'
import { useId } from 'react'
import ReusableDataTable, {
  type DataTableCell,
  type TypedDataTableRow,
} from '@/components/common/ReusableDataTable/ReusableDataTable'
import type {
  ChipLine,
  DetailType,
  LumberLine,
  MillReportFinding,
  MillReportPreview,
} from '@/interfaces/MillReportPreview'
import { formatDecimal } from '@/utils/numberFormatter'
import { IssueCounts } from './UploadStatus'

type ReportLine = LumberLine | ChipLine

type LineColumn<Line extends ReportLine> = {
  key: string
  header: string
  valueOf: (line: Line) => string | number | null
  /** Set for an amount or a volume: it is right-aligned and shows at least this many decimals. */
  minimumDecimals?: number
}

const RESULT_COLUMN_KEY = 'result'
const MOST_LINES_WITHOUT_PAGES = 10

const volumeColumn: LineColumn<ReportLine> = {
  key: 'volume',
  header: 'Volume',
  valueOf: ({ submitted }) => submitted.volume,
  minimumDecimals: 3,
}

const priceColumns: LineColumn<ReportLine>[] = [
  {
    key: 'amount',
    header: 'Amount ($)',
    valueOf: ({ submitted }) => submitted.amount,
    minimumDecimals: 2,
  },
  {
    key: 'convertedVolume',
    header: 'Converted volume',
    valueOf: ({ derived }) => derived?.convertedVolume ?? null,
    minimumDecimals: 3,
  },
  {
    key: 'averageUnitPrice',
    header: 'Average price ($)',
    valueOf: ({ derived }) => derived?.averageUnitPrice ?? null,
    minimumDecimals: 2,
  },
  { key: 'invoiceNumber', header: 'Invoice', valueOf: ({ submitted }) => submitted.invoiceNumber },
]

const LUMBER_GROUP_LABELS = { CLS: 'CLS', NON_CLS: 'Non-CLS' }

/** A line gives either a size, such as 2x4, or a thickness and a width. */
const lumberSize = ({ submitted }: LumberLine): string | null => {
  const { size, thickness, width, thicknessAndWidthUnitOfMeasure } = submitted
  const dimensions =
    size ?? (thickness === null && width === null ? null : `${thickness ?? '—'}x${width ?? '—'}`)
  return dimensions && [dimensions, thicknessAndWidthUnitOfMeasure].filter(Boolean).join(' ')
}

const lumberColumns: LineColumn<LumberLine>[] = [
  {
    key: 'lumberGroup',
    header: 'Group',
    valueOf: ({ derived }) =>
      derived?.lumberGroup ? LUMBER_GROUP_LABELS[derived.lumberGroup] : null,
  },
  { key: 'species', header: 'Species', valueOf: ({ submitted }) => submitted.species },
  { key: 'lumberGrade', header: 'Grade', valueOf: ({ submitted }) => submitted.lumberGrade },
  { key: 'size', header: 'Size', valueOf: lumberSize },
  { key: 'finishType', header: 'Finish', valueOf: ({ submitted }) => submitted.finishType },
  volumeColumn,
  { key: 'unit', header: 'Unit', valueOf: ({ submitted }) => submitted.volumeUnitOfMeasure },
  ...priceColumns,
]

const chipColumns: LineColumn<ChipLine>[] = [
  { key: 'species', header: 'Species', valueOf: ({ submitted }) => submitted.species },
  {
    key: 'rollupSpecies',
    header: 'Rollup species',
    valueOf: ({ submitted, derived }) => derived?.chipRollupCode ?? submitted.rollupSpecies,
  },
  { key: 'wholeLog', header: 'Whole log', valueOf: ({ submitted }) => submitted.wholeLogIndicator },
  {
    key: 'destination',
    header: 'Destination',
    valueOf: ({ submitted }) =>
      [submitted.destinationCode, submitted.destinationDescription].filter(Boolean).join(' '),
  },
  volumeColumn,
  { key: 'unit', header: 'Unit', valueOf: ({ submitted }) => submitted.unitOfMeasure },
  ...priceColumns,
]

const countByLine = (findings: MillReportFinding[], detailType: DetailType) => {
  const countByPosition = new Map<number, number>()
  for (const { submittedDetail } of findings) {
    if (submittedDetail?.detailType !== detailType) continue
    const { positionInFile } = submittedDetail
    countByPosition.set(positionInFile, (countByPosition.get(positionInFile) ?? 0) + 1)
  }
  return (line: ReportLine): number => countByPosition.get(line.positionInFile) ?? 0
}

interface LineTableProps<Line extends ReportLine> {
  title: string
  emptyMessage: string
  detailType: DetailType
  preview: MillReportPreview
  lines: Line[]
  columns: LineColumn<Line>[]
}

const LineTable = <Line extends ReportLine>({
  title,
  emptyMessage,
  detailType,
  preview,
  lines,
  columns,
}: LineTableProps<Line>) => {
  const titleId = useId()
  const errorCountOf = countByLine(preview.blockingErrors, detailType)
  const flagCountOf = countByLine(preview.reviewFlags, detailType)
  const allColumns: LineColumn<Line>[] = [
    { key: 'positionInFile', header: 'Line', valueOf: (line) => line.positionInFile },
    {
      key: RESULT_COLUMN_KEY,
      header: 'Check result',
      // A rank, so that sorting the column brings the lines with errors together, then the flags.
      valueOf: (line) => (errorCountOf(line) > 0 ? 2 : flagCountOf(line) > 0 ? 1 : 0),
    },
    {
      key: 'xmlLineNumber',
      header: 'XML line',
      valueOf: ({ submitted }) => submitted.xmlLineNumber,
    },
    ...columns,
  ]
  const columnByKey = new Map(allColumns.map((column) => [column.key, column]))
  const lineByRowId = new Map(lines.map((line) => [String(line.positionInFile), line]))

  const renderResult = (line: Line) =>
    errorCountOf(line) > 0 || flagCountOf(line) > 0 || line.derived ? (
      <IssueCounts errorCount={errorCountOf(line)} flagCount={flagCountOf(line)} />
    ) : (
      'Not checked'
    )

  const renderCell = (row: TypedDataTableRow, cell: DataTableCell) => {
    const column = columnByKey.get(cell.info.header)
    const line = lineByRowId.get(row.id)
    if (!column || !line) return null
    if (column.key === RESULT_COLUMN_KEY) {
      return <TableCell key={cell.id}>{renderResult(line)}</TableCell>
    }
    const value = column.valueOf(line)
    return column.minimumDecimals === undefined ? (
      <TableCell key={cell.id}>{value || '—'}</TableCell>
    ) : (
      <TableCell key={cell.id} className="isp-upload__number">
        {formatDecimal(value as number | null, column.minimumDecimals)}
      </TableCell>
    )
  }

  const rowClassName = (row: TypedDataTableRow): string => {
    const line = lineByRowId.get(row.id)
    if (line && errorCountOf(line) > 0) return 'isp-upload__line--error'
    if (line && flagCountOf(line) > 0) return 'isp-upload__line--flag'
    return ''
  }

  return (
    <section className="isp-upload__card" aria-labelledby={titleId}>
      <div className="isp-upload__card-header">
        <h3 id={titleId}>
          {title} ({lines.length})
        </h3>
        {lines.length === 0 && <p>{emptyMessage}</p>}
      </div>
      {lines.length > 0 && (
        <div className="isp-upload__lines">
          <ReusableDataTable
            headers={allColumns.map(({ key, header }) => ({ key, header, isSortable: true }))}
            rows={lines.map((line) => ({
              id: String(line.positionInFile),
              ...Object.fromEntries(allColumns.map(({ key, valueOf }) => [key, valueOf(line)])),
            }))}
            isSortable
            renderCell={renderCell}
            getRowClassName={rowClassName}
            showPagination={lines.length > MOST_LINES_WITHOUT_PAGES}
          />
        </div>
      )}
    </section>
  )
}

export const LumberLineTable = ({ preview }: { preview: MillReportPreview }) => (
  <LineTable
    title="Lumber lines"
    emptyMessage="This file has no lumber lines."
    detailType="LUMBER"
    preview={preview}
    lines={preview.lumberLines}
    columns={lumberColumns}
  />
)

export const ChipLineTable = ({ preview }: { preview: MillReportPreview }) => (
  <LineTable
    title="Chip lines"
    emptyMessage="This file has no chip lines."
    detailType="CHIP"
    preview={preview}
    lines={preview.chipLines}
    columns={chipColumns}
  />
)
