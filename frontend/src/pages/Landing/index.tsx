import { Login } from '@carbon/icons-react'
import { Button, InlineNotification } from '@carbon/react'
import { useEffect, useState } from 'react'
import PhotoPage from '@/components/common/PhotoPage/PhotoPage'
import { clearLoginDestination, setLoginDestination } from '@/context/auth/login-destination'
import { forgetSessionEnded, wasSessionEnded } from '@/context/auth/session-events'
import type { LoginProvider } from '@/context/auth/types'
import { useAuth } from '@/context/auth/useAuth'

const Landing = ({ loginDestination }: { loginDestination?: string }) => {
  const { isConfigured, login } = useAuth()
  const [errorMessage, setErrorMessage] = useState('')
  const [isSessionNoticeShown, setIsSessionNoticeShown] = useState(wasSessionEnded)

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
    <PhotoPage layout="landing" title="ISP" subtitle="Interior Selling Price">
      <p className="photo-page__description">
        Submit and review monthly mill sales summaries for lumber and wood chips.
      </p>
      {isSessionNoticeShown && (
        <InlineNotification
          kind="warning"
          lowContrast
          title="You've been logged out"
          subtitle="Your session expired for security reasons and any unsaved changes were lost. Log in again to continue."
          onCloseButtonClick={() => setIsSessionNoticeShown(false)}
        />
      )}
      {errorMessage && (
        <InlineNotification
          kind="error"
          lowContrast
          title="Login failed"
          subtitle={errorMessage}
          onCloseButtonClick={() => setErrorMessage('')}
        />
      )}
      <div className="photo-page__actions">
        <Button
          kind="primary"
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
      {!isConfigured && (
        <p className="photo-page__description">
          ISP login is not configured for this environment. Contact the system administrator.
        </p>
      )}
    </PhotoPage>
  )
}

export default Landing
