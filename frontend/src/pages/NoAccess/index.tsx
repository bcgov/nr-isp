import { Button } from '@carbon/react'
import { useAuth } from '@/context/auth/useAuth'

const NoAccess = () => {
  const { user, logout } = useAuth()
  const isBusinessBceid = user?.identityProvider === 'bceidbusiness'
  return (
    <main className="isp-landing" id="main-content">
      <h1 className="isp-landing__title">No ISP access</h1>
      <p className="isp-landing__description">
        {isBusinessBceid
          ? 'Your Business BCeID account is not authorized to report for any forest client. Ask your ISP administrator to grant your account access for the forest clients you report for, then log in again.'
          : 'Your IDIR account does not have an ISP role. Ask your ISP administrator to grant you the Administrator or Approver role in FAM, then log in again.'}
      </p>
      {user?.username && (
        <p className="isp-landing__description">
          You are logged in as {user.username}. Log out before logging in with another account.
        </p>
      )}
      <Button kind="secondary" onClick={() => void logout()}>
        Log out
      </Button>
    </main>
  )
}

export default NoAccess
