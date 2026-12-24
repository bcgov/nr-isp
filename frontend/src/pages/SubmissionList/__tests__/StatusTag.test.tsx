import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import StatusTag from '@/pages/SubmissionList/StatusTag'

describe('StatusTag', () => {
  it.each([
    ['INB', 'Inbox', 'blue'],
    ['COM', 'Complete', 'green'],
    ['REJ', 'Rejected', 'red'],
    ['UAP', 'Unapproved', 'red'],
  ])('shows %s as a "%s" tag in %s', (code, description, colour) => {
    const { container } = render(<StatusTag code={code} description={description} />)
    expect(screen.getByText(description)).toBeInTheDocument()
    expect(container.firstChild).toHaveClass(`cds--tag--${colour}`)
  })

  it('shows a code it does not know, in grey', () => {
    const { container } = render(<StatusTag code="NEW" />)
    expect(screen.getByText('NEW')).toBeInTheDocument()
    expect(container.firstChild).toHaveClass('cds--tag--gray')
  })
})
