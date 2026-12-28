// First: connects packages/core to the browser (API address, session token storage) before anything else runs.
import './platform/webPlatform'
import React from 'react'
import ReactDOM from 'react-dom/client'
import App from './app/App'
import { NotificationProvider } from './shared/components/notifications/NotificationProvider'
import { ConfirmProvider } from './shared/components/confirm/ConfirmProvider'
import { ShareProvider } from './shared/components/share/ShareProvider'
import { FeedbackProvider } from './shared/feedback/FeedbackProvider'
import { CookTimerAlerts, JobTrackerProvider } from './features/recipe-tool'
import { ThemeProvider } from './shared/theme/ThemeProvider'
import ErrorBoundary from './shared/components/ErrorBoundary'
import ConsentBanner from './shared/privacy/ConsentBanner'
import { ANALYTICS_ENABLED } from './shared/privacy/privacyConfig'

import './styles/global.css'

ReactDOM.createRoot(document.getElementById('root')!).render(
  <React.StrictMode>
    <ThemeProvider>
      <ErrorBoundary>
        <NotificationProvider>
          <ConfirmProvider>
            <ShareProvider>
              <FeedbackProvider>
                <JobTrackerProvider>
                  <App />
                  {ANALYTICS_ENABLED && <ConsentBanner />}
                  <CookTimerAlerts />
                </JobTrackerProvider>
              </FeedbackProvider>
            </ShareProvider>
          </ConfirmProvider>
        </NotificationProvider>
      </ErrorBoundary>
    </ThemeProvider>
  </React.StrictMode>,
)