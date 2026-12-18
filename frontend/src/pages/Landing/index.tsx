import { Login } from '@carbon/icons-react'
import { Button } from '@carbon/react'
import { useEffect, useState } from 'react'
import AppNotification from '@/components/common/AppNotification/AppNotification'
import PhotoPage from '@/components/common/PhotoPage/PhotoPage'
import { clearLoginDestination, setLoginDestination } from '@/context/auth/login-destination'
import { forgetSessionEnded, wasSessionEnded } from '@/context/auth/session-events'
import type { LoginProvider } from '@/context/auth/types'
import { useAuth } from '@/context/auth/useAuth'

const Landing = ({ loginDestination }: { loginDestination?: string }) => {
  const { isConfigured, login } = useAuth()
  const [errorMessage, setErrorMessage] = useState('')
  const [isSessionEndedShown, setIsSessionEndedShown] = useState(wasSessionEnded)

  // Shown once: a later visit to this page is not the end of a session.
  useEffect(() => forgetSessionEnded(), [])

  const onLogin = async (provider: LoginProvider) => {
    setErrorMessage('')
    setLoginDestination(loginDestination)
    try {
      await login(provider)
    } catch (error) {
      clearLoginDestination()
      console.error(error)
      setErrorMessage('Unable to start the login flow.')
    }
  }

  return (
    <PhotoPage title="ISP" subtitle="Interior Selling Price">
      <p className="photo-page__description">
        Ministry staff log in with IDIR. Forest clients reporting mill sales log in with Business
        BCeID.
      </p>
      {isSessionEndedShown && (
        <AppNotification
          kind="warning"
          title="Your session has ended"
          subtitle="Log in again to continue."
          onClose={() => setIsSessionEndedShown(false)}
        />
      )}
      {!isConfigured && (
        <AppNotification
          kind="info"
          title="Login is unavailable"
          subtitle="ISP login is not configured for this environment. Contact the system administrator."
        />
      )}
      <div className="photo-page__actions">
        <Button
          size="lg"
          renderIcon={Login}
          onClick={() => void onLogin('idir')}
          disabled={!isConfigured}
        >
          Log in with IDIR
        </Button>
        <Button
          kind="tertiary"
          size="lg"
          renderIcon={Login}
          onClick={() => void onLogin('business-bceid')}
          disabled={!isConfigured}
        >
          Log in with Business BCeID
        </Button>
      </div>
      {errorMessage && (
        <AppNotification
          kind="error"
          role="alert"
          title="Login failed"
          subtitle={errorMessage}
          onClose={() => setErrorMessage('')}
        />
      )}
    </PhotoPage>
  )
}

export default Landing
