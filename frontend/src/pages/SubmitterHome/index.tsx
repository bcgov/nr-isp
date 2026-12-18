import { Tag } from '@carbon/react'
import { useAuth } from '@/context/auth/useAuth'

/** A Business BCeID submitter's home page until mill report upload exists. */
const SubmitterHome = () => {
  const { user } = useAuth()
  return (
    <section className="isp-page">
      <h1>Welcome{user?.displayName ? `, ${user.displayName}` : ''}</h1>
      <p className="isp-page__lead">
        You are logged in with Business BCeID. Uploading monthly mill reports is not available in
        ISP yet.
      </p>
      <dl className="isp-summary">
        <dt>Account</dt>
        <dd>{user?.username}</dd>
        <dt>Forest clients</dt>
        <dd>
          {user?.clientNumbers.map((clientNumber) => (
            <Tag key={clientNumber} type="blue">
              {clientNumber}
            </Tag>
          ))}
        </dd>
      </dl>
    </section>
  )
}

export default SubmitterHome
