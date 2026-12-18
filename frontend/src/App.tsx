import { createBrowserRouter, RouterProvider } from 'react-router-dom'
import AppRoutes from '@/routes/AppRoutes'

const router = createBrowserRouter([{ path: '*', element: <AppRoutes /> }])

const App = () => <RouterProvider router={router} />

export default App
