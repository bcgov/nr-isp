import type { SessionUser } from '@/interfaces/SessionUser'

export type AuthStatus = 'loading' | 'signed-out' | 'signed-in' | 'signing-out' | 'error'

/** Ministry staff sign in with IDIR, forest clients with Business BCeID. */
export type LoginProvider = 'idir' | 'business-bceid'

/**
 * Which pages to show. The API decides what each user may actually read or change; these flags
 * only keep the screen from offering what the API would refuse.
 */
export type AuthContextType = {
  status: AuthStatus
  user: SessionUser | null
  isConfigured: boolean
  /** Holds a staff role (ISP_ADMIN or ISP_APPROVER). */
  hasAnyRole: boolean
  isAdmin: boolean
  /** Acts for at least one forest client and holds no staff role. */
  isSubmitter: boolean
  login: (provider: LoginProvider) => Promise<void>
  logout: () => Promise<void>
  /** Reloads the session after a failed load, for example when the API was briefly unavailable. */
  refresh: () => Promise<void>
}
