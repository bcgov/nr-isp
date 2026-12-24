import { Tag } from '@carbon/react'

const TAG_COLOUR: Record<string, 'green' | 'blue' | 'cyan' | 'teal' | 'red'> = {
  // Submission statuses
  COM: 'green',
  INB: 'blue',
  LOB: 'cyan',
  // Report statuses
  APP: 'green',
  DFT: 'teal',
  PRO: 'blue',
  UAP: 'red',
  // Both
  REJ: 'red',
}

interface StatusTagProps {
  code: string
  /** The code is shown until its description has loaded, or if it has none. */
  description?: string
}

/** A submission or report status as a coloured tag. */
const StatusTag = ({ code, description }: StatusTagProps) => (
  <Tag type={TAG_COLOUR[code] ?? 'gray'} size="sm" className="isp-submission-list__status">
    {description ?? code}
  </Tag>
)

export default StatusTag
