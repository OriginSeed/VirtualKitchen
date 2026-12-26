import { Suspense, type ReactNode } from 'react'
import { Outlet, useLocation } from 'react-router-dom'
import type { User } from '../../../types/User'
import AppFooter from '../../../shared/components/AppFooter'
import ErrorBoundary from '../../../shared/components/ErrorBoundary'
import PageLoading from '../../../shared/components/page/PageLoading'
import KitchenNavbar from './KitchenNavbar'
import MobileTabBar from './MobileTabBar'
import { isFullScreenFlow } from './kitchenSections'
import './KitchenLayout.css'

interface KitchenPageProps {
  user: User
  onLogout: () => void
  /** Status the app adds to the navbar (e.g. background AI work), without kitchen importing other features. */
  navbarExtras?: ReactNode
}

/** Every signed-in page: the navbar above a scrolling body (with the footer at its end). */
export default function KitchenLayout({ user, onLogout, navbarExtras }: KitchenPageProps) {
  const { pathname } = useLocation()

  return (
    <div className="kitchen-page">
      <KitchenNavbar user={user} onLogout={onLogout} extras={navbarExtras} />

      <div className="kitchen-body">
        <main className="kitchen-content">
          {/* A page that crashes leaves the navbar, so the user can go on elsewhere. */}
          <ErrorBoundary resetKey={pathname}>
            <Suspense fallback={<PageLoading />}>
              <Outlet />
            </Suspense>
          </ErrorBoundary>
        </main>
        <AppFooter />
      </div>

      {/* Phones only (CSS); full-screen flows have their own header and back button. */}
      {!isFullScreenFlow(pathname) && <MobileTabBar user={user} onLogout={onLogout} />}
    </div>
  )
}
