import { Logout, Renew } from '@carbon/icons-react'
import { Button } from '@carbon/react'
import PhotoPage from '@/components/common/PhotoPage/PhotoPage'
import { useAuth } from '@/context/auth/useAuth'

const SessionError = () => {
  const { refresh, logout } = useAuth()
  return (
    <PhotoPage layout="notice" title="ISP is unavailable">
      <p className="photo-page__description" role="alert">
        Your session could not be loaded. Try again in a moment.
      </p>
      <div className="photo-page__actions">
        <Button size="md" renderIcon={Renew} onClick={() => void refresh()}>
          Try again
        </Button>
        <Button kind="tertiary" size="md" renderIcon={Logout} onClick={() => void logout()}>
          Log out
        </Button>
      </div>
    </PhotoPage>
  )
}

export default SessionError
