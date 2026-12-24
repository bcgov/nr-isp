import { InlineNotification } from '@carbon/react'
import { useEffect, useRef } from 'react'

type RefusalMessageProps = {
  title: string
  reason: string
}

/**
 * Says inside a panel or dialog why what the user asked for there was refused. It is announced at
 * once, scrolls into view if the panel is scrolled past it, and stays until the next attempt.
 */
const RefusalMessage = ({ title, reason }: RefusalMessageProps) => {
  const containerRef = useRef<HTMLDivElement>(null)
  useEffect(() => {
    // Optional because jsdom, which runs the component tests, does not implement it.
    containerRef.current?.scrollIntoView?.({ block: 'nearest' })
  }, [])

  return (
    <div ref={containerRef}>
      <InlineNotification
        kind="error"
        lowContrast
        hideCloseButton
        role="alert"
        title={title}
        subtitle={reason}
      />
    </div>
  )
}

export default RefusalMessage
