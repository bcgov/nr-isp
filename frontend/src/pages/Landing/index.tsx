import { Login } from '@carbon/icons-react'
import { Button, InlineNotification } from '@carbon/react'
import { useEffect, useState } from 'react'
import { clearLoginDestination, setLoginDestination } from '@/context/auth/login-destination'
import { forgetSessionEnded, wasSessionEnded } from '@/context/auth/session-events'
import type { LoginProvider } from '@/context/auth/types'
import { useAuth } from '@/context/auth/useAuth'
import { useTheme } from '@/context/theme/useTheme'
import logo from '@/assets/BCID_H_rgb_pos.png'
import reverseLogo from '@/assets/gov-bc-logo-horiz.png'

const Landing = ({ loginDestination }: { loginDestination?: string }) => {
  const { isConfigured, login } = useAuth()
  const { theme } = useTheme()
  const [errorMessage, setErrorMessage] = useState('')
  const [sessionEnded] = useState(wasSessionEnded)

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
    <main className="isp-landing" id="main-content">
      <img
        className="isp-landing__logo"
        src={theme === 'g100' ? reverseLogo : logo}
        alt="Government of British Columbia"
      />
      <h1 className="isp-landing__title">ISP</h1>
      <h2 className="isp-landing__subtitle">Interior Selling Price</h2>
      <p className="isp-landing__description">
        Ministry staff log in with IDIR. Forest clients reporting mill sales log in with Business
        BCeID.
      </p>
      {sessionEnded && (
        <InlineNotification
          kind="warning"
          lowContrast
          title="Your session has ended"
          subtitle="Log in again to continue."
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
      <div className="isp-landing__actions">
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
        <p className="isp-landing__help">
          ISP login is not configured for this environment. Contact the system administrator.
        </p>
      )}
    </main>
  )
}

export default Landing
