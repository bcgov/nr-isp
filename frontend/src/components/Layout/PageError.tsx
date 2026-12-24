import { Button } from '@carbon/react'
import TitledPage from '@/routes/TitledPage'

/** Stands in for a page that cannot be loaded or shown. */
const PageError = () => (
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

export default PageError
