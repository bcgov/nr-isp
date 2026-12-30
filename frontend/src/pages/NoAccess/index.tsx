import { Logout } from '@carbon/icons-react'
import { Button } from '@carbon/react'
import PhotoPage from '@/components/common/PhotoPage/PhotoPage'
import { useAuth } from '@/context/auth/useAuth'

const NoAccess = () => {
  const { user, logout } = useAuth()
  const isBusinessBceid = user?.identityProvider === 'bceidbusiness'
  return (
    <PhotoPage layout="notice" title="No ISP access">
      <p className="photo-page__description">
        {isBusinessBceid
          ? 'Your Business BCeID account is not authorized to report for any forest client. Ask your ISP administrator to grant your account access for the forest clients you report for, then log in again.'
          : 'Your IDIR account does not have an ISP role. Ask your ISP administrator to grant you the Administrator or Approver role in FAM, then log in again.'}
      </p>
      {user?.username && (
        <p className="photo-page__description">
          You are logged in as {user.username}. Log out before logging in with another account.
        </p>
      )}
      <div className="photo-page__actions">
        <Button kind="secondary" size="md" renderIcon={Logout} onClick={() => void logout()}>
          Log out
        </Button>
      </div>
    </PhotoPage>
  )
}

export default NoAccess
