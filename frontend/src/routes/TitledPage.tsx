import { useEffect, type ReactNode } from 'react'

/** Names the browser tab after the page its route shows. */
const TitledPage = ({ title, children }: { title: string; children: ReactNode }) => {
  useEffect(() => {
    document.title = `${title} - ISP`
  }, [title])
  return children
}

export default TitledPage
