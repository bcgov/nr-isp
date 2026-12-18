import { useEffect } from 'react'
import { createBrowserRouter, RouterProvider } from 'react-router-dom'
import PageError from '@/components/Layout/PageError'
import AppRoutes from '@/routes/AppRoutes'
import { reloadWhenPageIsMissing } from '@/utils/missingPageReload'

// The layout handles an error in its own pages. This covers the rest, in place of the router's own
// error page, which shows users a stack trace.
const errorOutsideLayout = (
  <main className="isp-content">
    <PageError />
  </main>
)

const router = createBrowserRouter([
  { path: '*', element: <AppRoutes />, errorElement: errorOutsideLayout },
])

const App = () => {
  useEffect(reloadWhenPageIsMissing, [])

  return <RouterProvider router={router} />
}

export default App
