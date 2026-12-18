import type {
  GroupTotals,
  MillReportPreview,
  MillReportTotals,
} from '@/interfaces/MillReportPreview'
import { formatMonthYear } from '@/utils/dateFormatter'
import { formatDecimal } from '@/utils/numberFormatter'
import { ChipLineTable, LumberLineTable } from './ReportLineTables'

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

const TotalsRow = ({ group, totals }: { group: string; totals: GroupTotals | null }) => (
  <tr>
    <th scope="row">{group}</th>
    <td>{totals?.lineCount ?? '—'}</td>
    <td>{formatDecimal(totals?.totalSales ?? null, 2)}</td>
    <td>{formatDecimal(totals?.totalConvertedVolume ?? null, 3)}</td>
  </tr>
)

const ReportTotals = ({ totals }: { totals: MillReportTotals | null }) => (
  <section className="isp-upload__card">
    <div className="isp-upload__card-header">
      <h3 id="report-totals-title">Totals</h3>
      {!totals && (
        <p>Totals are worked out once the errors about the whole report are corrected.</p>
      )}
    </div>
    {totals && (
      <table
        className="isp-upload__table isp-upload__table--amounts"
        aria-labelledby="report-totals-title"
      >
        <thead>
          <tr>
            <th scope="col">Group</th>
            <th scope="col">Lines</th>
            <th scope="col">Total sales ($)</th>
            <th scope="col">Converted volume</th>
          </tr>
        </thead>
        <tbody>
          <TotalsRow group="CLS lumber" totals={totals.clsLumber} />
          <TotalsRow group="Non-CLS lumber" totals={totals.nonClsLumber} />
          <TotalsRow group="Chips" totals={totals.chips} />
        </tbody>
      </table>
    )}
  </section>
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
