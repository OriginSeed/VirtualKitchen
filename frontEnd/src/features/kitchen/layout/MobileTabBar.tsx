import { useState } from 'react'
import { Link, useLocation } from 'react-router-dom'
import type { User } from '../../../types/User'
import BottomSheet from '../../../shared/components/BottomSheet'
import AccountItemButton from './AccountItemButton'
import { MOBILE_TABS, mobileTabOf } from './kitchenSections'
import { useAccountItems } from './useAccountItems'
import './MobileTabBar.css'

interface MobileTabBarProps {
  user: User
  onLogout: () => void
}

/** "Me": the account menu as a bottom sheet. */
function AccountSheet({ user, onClose, onLogout }: { user: User; onClose: () => void; onLogout: () => void }) {
  const items = useAccountItems({ user, feedbackSource: 'mobile_account_sheet', onClose, onLogout })

  return (
    <BottomSheet
      title="Account"
      onClose={onClose}
      header={(
        <div className="mobile-sheet-user">
          <strong>{user.name}</strong>
          <small>{user.email}</small>
        </div>
      )}
    >
      {items.map((item) => <AccountItemButton key={item.key} item={item} className="mobile-sheet-item" />)}
    </BottomSheet>
  )
}

/** Phone navigation (≤640px, CSS-gated): Home · Recipes · Create · Pantry · Me. */
export default function MobileTabBar({ user, onLogout }: MobileTabBarProps) {
  const { pathname } = useLocation()
  const [accountOpen, setAccountOpen] = useState(false)
  const active = accountOpen ? 'me' : mobileTabOf(pathname)

  return (
    <>
      <nav className="mobile-tab-bar" aria-label="Main">
        {MOBILE_TABS.map((item) => {
          const className = `mobile-tab mobile-tab-${item.tab}${active === item.tab ? ' active' : ''}`
          const content = (
            <>
              <span className="mobile-tab-icon" aria-hidden="true">{item.icon}</span>
              <span className="mobile-tab-label">{item.label}</span>
            </>
          )
          return item.to ? (
            <Link key={item.tab} to={item.to} className={className} aria-current={active === item.tab ? 'page' : undefined}>
              {content}
            </Link>
          ) : (
            <button
              key={item.tab}
              type="button"
              className={className}
              aria-haspopup="dialog"
              aria-expanded={accountOpen}
              onClick={() => setAccountOpen(true)}
            >
              {content}
            </button>
          )
        })}
      </nav>
      {accountOpen && <AccountSheet user={user} onClose={() => setAccountOpen(false)} onLogout={onLogout} />}
    </>
  )
}
