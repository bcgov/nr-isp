import { useEffect } from 'react'
import { createBrowserRouter, RouterProvider } from 'react-router-dom'
import AppRoutes from '@/routes/AppRoutes'
import { reloadWhenPageIsMissing } from '@/utils/missingPageReload'

const router = createBrowserRouter([{ path: '*', element: <AppRoutes /> }])

const App = () => {
  useEffect(reloadWhenPageIsMissing, [])

  return <RouterProvider router={router} />
}

export default App
