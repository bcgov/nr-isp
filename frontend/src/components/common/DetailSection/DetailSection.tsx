import { Tile } from '@carbon/react'
import { useId, type ReactNode } from 'react'
import './DetailSection.scss'

type DetailSectionProps = {
  title: string
  details: { label: string; value: ReactNode }[]
}

/** A titled card of read-only details, each with its label above its value. */
const DetailSection = ({ title, details }: DetailSectionProps) => {
  const titleId = useId()
  return (
    <section aria-labelledby={titleId}>
      <Tile className="detail-section">
        <h2 id={titleId} className="detail-section__title">
          {title}
        </h2>
        <dl className="detail-section__details">
          {details.map(({ label, value }) => (
            <div key={label}>
              <dt className="detail-section__label">{label}</dt>
              <dd>{value}</dd>
            </div>
          ))}
        </dl>
      </Tile>
    </section>
  )
}

export default DetailSection
