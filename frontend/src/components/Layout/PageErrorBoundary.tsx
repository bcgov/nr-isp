import { Button } from '@carbon/react'
import { Component, type ReactNode } from 'react'
import TitledPage from '@/routes/TitledPage'

type PageErrorBoundaryProps = {
  /** A change of page clears the error. */
  pathname: string
  children: ReactNode
}

/** Keeps the header and navigation in place when a page cannot be loaded or shown. */
class PageErrorBoundary extends Component<PageErrorBoundaryProps, { hasFailed: boolean }> {
  state = { hasFailed: false }

  static getDerivedStateFromError() {
    return { hasFailed: true }
  }

  componentDidUpdate(previousProps: PageErrorBoundaryProps) {
    if (this.state.hasFailed && previousProps.pathname !== this.props.pathname) {
      this.setState({ hasFailed: false })
    }
  }

  render() {
    if (!this.state.hasFailed) return this.props.children
    return (
      <TitledPage title="Page unavailable">
        <section className="isp-page" role="alert">
          <h1>This page could not be shown</h1>
          <p className="isp-page__lead">
            Reload to try again. If that does not help, contact the system administrator.
          </p>
          <Button kind="primary" onClick={() => window.location.reload()}>
            Reload
          </Button>
        </section>
      </TitledPage>
    )
  }
}

export default PageErrorBoundary
