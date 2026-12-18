import { Button, Tag } from '@carbon/react'
import { Link } from 'react-router-dom'
import { useAuth } from '@/context/auth/useAuth'
import { UPLOAD_MILL_REPORTS_PATH } from '@/routes/navigation'

/** A Business BCeID submitter's home page: who they act for, and the way to the upload page. */
const SubmitterHome = () => {
  const { user } = useAuth()
  return (
    <section className="isp-page">
      <h1>Welcome{user?.displayName ? `, ${user.displayName}` : ''}</h1>
      <p className="isp-page__lead">
        You are logged in with Business BCeID. You can check your monthly mill report files here.
        Submitting them to the ministry through ISP is not available yet.
      </p>
      <div>
        <Button as={Link} to={UPLOAD_MILL_REPORTS_PATH}>
          Upload mill reports
        </Button>
      </div>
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
