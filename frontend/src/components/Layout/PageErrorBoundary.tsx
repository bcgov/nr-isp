import { Component, type ReactNode } from 'react'
import PageError from '@/components/Layout/PageError'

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
    return this.state.hasFailed ? <PageError /> : this.props.children
  }
}

export default PageErrorBoundary
