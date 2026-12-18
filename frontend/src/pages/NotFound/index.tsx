import { ArrowRight, Search } from '@carbon/icons-react'
import { Button } from '@carbon/react'
import { useNavigate } from 'react-router-dom'
import EmptyState from '@/components/common/EmptyState/EmptyState'
import PhotoPage from '@/components/common/PhotoPage/PhotoPage'

/** Inside the signed-in layout the page sits in Carbon's main Content, so it must not add another main. */
const NotFound = ({ inLayout = false }: { inLayout?: boolean }) => {
  const navigate = useNavigate()
  const backHome = (
    <Button size="lg" renderIcon={ArrowRight} onClick={() => navigate('/')}>
      Back home
    </Button>
  )

  if (inLayout) {
    return (
      <section className="isp-page">
        <h1>404</h1>
        <EmptyState
          Icon={Search}
          title="Page not found"
          description="The page you are looking for does not exist."
          action={backHome}
        />
      </section>
    )
  }
  return (
    <PhotoPage title="404" subtitle="Page not found">
      <p className="photo-page__description">The page you are looking for does not exist.</p>
      <div className="photo-page__actions">{backHome}</div>
    </PhotoPage>
  )
}

export default NotFound
