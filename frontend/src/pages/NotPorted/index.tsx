import EmptyState from '@/components/common/EmptyState/EmptyState'

const NotPorted = ({ title }: { title: string }) => (
  <section className="isp-page">
    <h1>{title}</h1>
    <EmptyState title="Under construction" description="This page has not been ported yet." />
  </section>
)

export default NotPorted
