import type {
  GroupTotals,
  MillReportPreview,
  MillReportTotals,
} from '@/interfaces/MillReportPreview'
import { formatMonthYear } from '@/utils/dateFormatter'
import { formatDecimal } from '@/utils/numberFormatter'
import { ChipLineTable, LumberLineTable } from './ReportLineTables'
import ResultTable from './ResultTable'

const ReportSummary = ({ preview }: { preview: MillReportPreview }) => {
  const { mill, reportMonth, reportYear } = preview
  return (
    <section className="isp-upload__card">
      <div className="isp-upload__card-header">
        <h3>Report</h3>
        {!mill && <p>The mill is shown only when your account can report for it.</p>}
      </div>
      <dl className="isp-upload__fields">
        <div>
          <dt>Report month</dt>
          <dd>{formatMonthYear(reportMonth, reportYear)}</dd>
        </div>
        <div>
          <dt>Mill</dt>
          <dd>{mill ? `${mill.millNumber} ${mill.millName}` : '—'}</dd>
        </div>
        <div>
          <dt>Client number</dt>
          <dd>{mill?.clientNumber ?? '—'}</dd>
        </div>
        <div>
          <dt>Client location</dt>
          <dd>{mill?.clientLocnCode ?? '—'}</dd>
        </div>
      </dl>
    </section>
  )
}

const TOTALS_HEADERS = [
  { key: 'group', header: 'Group' },
  { key: 'lineCount', header: 'Lines', align: 'right' as const },
  { key: 'totalSales', header: 'Total sales ($)', align: 'right' as const },
  { key: 'totalConvertedVolume', header: 'Converted volume', align: 'right' as const },
]

const toTotalsRow = (group: string, totals: GroupTotals | null) => ({
  id: group,
  group,
  lineCount: totals?.lineCount ?? '—',
  totalSales: formatDecimal(totals?.totalSales ?? null, 2),
  totalConvertedVolume: formatDecimal(totals?.totalConvertedVolume ?? null, 3),
})

const ReportTotals = ({ totals }: { totals: MillReportTotals | null }) => (
  <ResultTable
    title="Totals"
    explanation={
      totals
        ? undefined
        : 'Totals are worked out once the errors about the whole report are corrected.'
    }
    itemName="groups"
    headers={TOTALS_HEADERS}
    rows={
      totals
        ? [
            toTotalsRow('CLS lumber', totals.clsLumber),
            toTotalsRow('Non-CLS lumber', totals.nonClsLumber),
            toTotalsRow('Chips', totals.chips),
          ]
        : []
    }
  />
)

/** The report as ISP read it: its mill and month, its totals, and every line. */
const MillReportDetails = ({ preview }: { preview: MillReportPreview }) => (
  <>
    <ReportSummary preview={preview} />
    <ReportTotals totals={preview.totals} />
    <LumberLineTable preview={preview} />
    <ChipLineTable preview={preview} />
  </>
)

export default MillReportDetails
