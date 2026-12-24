import { Close, Logout, UserAvatar } from '@carbon/icons-react'
import { Button, HeaderGlobalAction, HeaderPanel, IconButton, Toggle } from '@carbon/react'
import { useEffect, useRef, useState, type FocusEvent } from 'react'
import { useAuth } from '@/context/auth/useAuth'
import { useTheme } from '@/context/theme/useTheme'
import type { IspRole, SessionUser } from '@/interfaces/SessionUser'

const PANEL_ID = 'profile-panel'
const PANEL_TITLE_ID = 'profile-panel-title'

const STAFF_ROLE_LABELS: Record<IspRole, string> = {
  ISP_ADMIN: 'Administrator',
  ISP_APPROVER: 'Approver',
}

// Only staff and submitters reach the layout, and the session lists no role for a submitter.
const describeRole = ({ roles }: SessionUser) =>
  roles.length > 0 ? roles.map((role) => STAFF_ROLE_LABELS[role]).join(', ') : 'Submitter'

const describeSignIn = ({ identityProvider, username }: SessionUser) =>
  `Logged in with ${identityProvider === 'bceidbusiness' ? 'Business BCeID' : 'IDIR'} as ${username}`

const initialsOf = (name: string) =>
  name
    .split(/[\s,]+/)
    .slice(0, 2)
    .map((part) => part.charAt(0))
    .join('')

/** The header's profile button and the panel it opens. */
const HeaderProfile = () => {
  const { user, logout } = useAuth()
  const { theme, toggleTheme } = useTheme()
  const [isOpen, setIsOpen] = useState(false)
  const profileButtonRef = useRef<HTMLButtonElement>(null)

  const close = () => {
    setIsOpen(false)
    profileButtonRef.current?.focus()
  }

  // On the document, because after a click on the panel's text no element in the panel has the focus.
  // Capture, because an open tooltip keeps the Escape key to itself.
  useEffect(() => {
    if (!isOpen) return
    const closeOnEscape = (event: KeyboardEvent) => {
      if (event.key === 'Escape') close()
    }
    document.addEventListener('keydown', closeOnEscape, { capture: true })
    return () => document.removeEventListener('keydown', closeOnEscape, { capture: true })
  }, [isOpen])

  if (!user) return null

  const name = user.displayName ?? user.username ?? ''

  // The open panel dims the page, so the focus must not move on to the page behind it.
  const closeWhenFocusLeaves = (event: FocusEvent) => {
    if (event.relatedTarget && !event.currentTarget.contains(event.relatedTarget)) setIsOpen(false)
  }

  return (
    <div className="isp-profile" onBlur={closeWhenFocusLeaves}>
      <HeaderGlobalAction
        ref={profileButtonRef}
        aria-label="My profile"
        aria-expanded={isOpen}
        aria-controls={isOpen ? PANEL_ID : undefined}
        isActive={isOpen}
        tooltipAlignment="end"
        onClick={() => setIsOpen(!isOpen)}
      >
        <UserAvatar size={20} />
      </HeaderGlobalAction>
      {isOpen && (
        <>
          <div className="isp-profile__backdrop" aria-hidden="true" onClick={close} />
          <HeaderPanel expanded addFocusListeners={false} className="isp-profile__panel">
            <section id={PANEL_ID} aria-labelledby={PANEL_TITLE_ID}>
              <div className="isp-profile__title">
                <h2 id={PANEL_TITLE_ID}>My profile</h2>
                <IconButton kind="ghost" label="Close profile" align="left" onClick={close}>
                  <Close size={20} />
                </IconButton>
              </div>
              <div className="isp-profile__identity">
                <span className="isp-profile__initials" aria-hidden="true">
                  {initialsOf(name)}
                </span>
                <div className="isp-profile__details">
                  <p className="isp-profile__name">{name}</p>
                  <p>Role: {describeRole(user)}</p>
                  <p>{describeSignIn(user)}</p>
                  {user.email && <p>{user.email}</p>}
                </div>
              </div>
              <div className="isp-profile__theme">
                <Toggle
                  id="dark-theme"
                  size="sm"
                  labelText="Dark theme"
                  labelA="Off"
                  labelB="On"
                  toggled={theme === 'g100'}
                  onToggle={toggleTheme}
                />
              </div>
              <Button
                kind="ghost"
                className="isp-profile__log-out"
                renderIcon={Logout}
                onClick={() => void logout()}
              >
                Log out
              </Button>
            </section>
          </HeaderPanel>
        </>
      )}
    </div>
  )
}

export default HeaderProfile
