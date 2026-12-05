import { useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import type { User } from '../../../types/User'
import { useFeedback } from '../../../shared/feedback/feedbackContext'
import { useTheme } from '../../../shared/theme/themeContext'
import BottomSheet from '../../../shared/components/BottomSheet'
import { MOBILE_TABS, mobileTabOf } from './kitchenSections'
import './MobileTabBar.css'

interface MobileTabBarProps {
  user: User
  onLogout: () => void
}

type SheetItem = {
  key: string; icon: string; label: string; hint: string; onSelect: () => void; danger?: boolean; highlight?: boolean
}

/** "Me": the account menu as a bottom sheet — settings, credits, theme, feedback, admin and log out. */
function AccountSheet({ user, onClose, onLogout }: { user: User; onClose: () => void; onLogout: () => void }) {
  const navigate = useNavigate()
  const { openFeedback } = useFeedback()
  const { theme, toggleTheme } = useTheme()

  const go = (to: string) => {
    onClose()
    navigate(to)
  }

  const items: SheetItem[] = [
    { key: 'credits', icon: '⚡', label: 'Buy AI credits', hint: 'See your balance and top up', highlight: true, onSelect: () => go('/kitchen/credits') },
    { key: 'settings', icon: '⚙️', label: 'Account settings', hint: 'AI quality, narration voice, diet and privacy', onSelect: () => go('/kitchen/settings') },
    {
      key: 'theme',
      icon: theme === 'dark' ? '☀️' : '🌙',
      label: theme === 'dark' ? 'Light mode' : 'Dark mode',
      hint: 'Switch the app theme',
      onSelect: toggleTheme,
    },
    {
      key: 'feedback',
      icon: '💬',
      label: 'Send feedback',
      hint: 'Report a bug or suggest an idea',
      onSelect: () => {
        onClose()
        openFeedback({ source: 'mobile_account_sheet' })
      },
    },
    ...(user.userType === 'ADMIN'
      ? [{ key: 'admin', icon: '🛠️', label: 'Admin', hint: 'Best on a computer', onSelect: () => go('/kitchen/admin') }]
      : []),
    {
      key: 'logout',
      icon: '🚪',
      label: 'Log out',
      hint: 'Sign out of Virtual Kitchen',
      danger: true,
      onSelect: () => {
        onClose()
        onLogout()
      },
    },
  ]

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
      {items.map((item) => (
        <button
          key={item.key}
          type="button"
          className={`profile-menu-item mobile-sheet-item${item.danger ? ' profile-menu-logout' : ''}${item.highlight ? ' profile-menu-buy' : ''}`}
          onClick={item.onSelect}
        >
          <span className="profile-menu-item-icon" aria-hidden="true">{item.icon}</span>
          <span>
            <strong>{item.label}</strong>
            <small>{item.hint}</small>
          </span>
          {item.highlight && <span className="profile-menu-buy-cta" aria-hidden="true">Buy</span>}
        </button>
      ))}
    </BottomSheet>
  )
}

/** Phone navigation (≤640px, CSS-gated): Home · Recipes · Create · Kitchen · Me. */
export default function MobileTabBar({ user, onLogout }: MobileTabBarProps) {
  const { pathname, search } = useLocation()
  const [accountOpen, setAccountOpen] = useState(false)
  const active = accountOpen ? 'me' : mobileTabOf(pathname, search)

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
