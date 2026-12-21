/** Staff roles. The session never reports ISP_SUBMITTER; a submitter is known by its clients. */
export type IspRole = 'ISP_ADMIN' | 'ISP_APPROVER'

/** GET /api/session/me */
export type SessionUser = {
  username: string | null
  displayName: string | null
  email: string | null
  /** idir, azureidir or bceidbusiness */
  identityProvider: string | null
  /** Non-empty only for IDIR staff. */
  roles: IspRole[]
  /** Eight-digit forest client numbers a Business BCeID submitter acts for; empty for anyone else. */
  clientNumbers: string[]
}
