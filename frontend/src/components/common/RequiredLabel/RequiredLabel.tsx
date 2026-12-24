import type { ReactNode } from 'react'

/**
 * The label of a field that must be filled in. The asterisk is for sighted users; set aria-required
 * on the field itself so that assistive technology says so in its own words.
 */
const RequiredLabel = ({ children }: { children: ReactNode }) => (
  <>
    <span className="required-asterisk" aria-hidden="true">
      *
    </span>
    {children}
  </>
)

export default RequiredLabel
