import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import './styles.css'
import App from './App.jsx'
import ErrorBoundary from './components/ErrorBoundary.jsx'
import { initNative, isNative } from './native.js'
import { initRipple } from './ripple.js'

initNative()
initRipple()
// Opens the website without a connection. The Android app has its files inside it already.
if (import.meta.env.PROD && !isNative) navigator.serviceWorker?.register('./sw.js').catch((e) => console.warn('offline support is off', e))

createRoot(document.getElementById('root')).render(
  <StrictMode>
    <ErrorBoundary>
      <App />
    </ErrorBoundary>
  </StrictMode>,
)
