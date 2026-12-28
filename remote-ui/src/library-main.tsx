import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import './index.css'
import LibraryApp from './LibraryApp.tsx'
import { setClientName } from './api'

setClientName('library-manager')

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <LibraryApp />
  </StrictMode>,
)
