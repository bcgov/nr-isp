import { useEffect } from 'react'
import { BrowserRouter } from 'react-router-dom'
import AppRoutes from '@/routes/AppRoutes'
import { reloadWhenPageIsMissing } from '@/utils/missingPageReload'

const App = () => {
  useEffect(reloadWhenPageIsMissing, [])

  return (
    <BrowserRouter>
      <AppRoutes />
    </BrowserRouter>
  )
}

export default App
