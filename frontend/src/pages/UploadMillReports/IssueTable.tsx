import { useId } from 'react'
import { formatXmlLocation, type UploadIssue } from './uploadIssues'

interface IssueTableProps {
  title: string
  explanation: string
  severity: 'error' | 'flag'
  issues: UploadIssue[]
}

/** One kind of issue: errors and staff-review flags each get their own table and explanation. */
const IssueTable = ({ title, explanation, severity, issues }: IssueTableProps) => {
  const titleId = useId()
  if (issues.length === 0) return null
  return (
    <section className={`isp-upload__card isp-upload__card--${severity}`}>
      <div className="isp-upload__card-header">
        <h3 id={titleId}>
          {title} ({issues.length})
        </h3>
        <p>{explanation}</p>
      </div>
      <table className="isp-upload__table" aria-labelledby={titleId}>
        <thead>
          <tr>
            <th scope="col">Applies to</th>
            <th scope="col">Location in XML file</th>
            <th scope="col">Detail</th>
          </tr>
        </thead>
        <tbody>
          {issues.map((issue, index) => (
            // The list never changes once the file is checked, and two issues can be identical.
            // eslint-disable-next-line @eslint-react/no-array-index-key
            <tr key={index}>
              <th scope="row">{issue.subject}</th>
              <td>{formatXmlLocation(issue)}</td>
              <td>{issue.message}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </section>
  )
}

export default IssueTable
