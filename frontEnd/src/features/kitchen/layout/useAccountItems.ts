import { useNavigate } from 'react-router-dom'
import type { User } from '../../../types/User'
import { useFeedback } from '../../../shared/feedback/feedbackContext'
import { ACCOUNT_PATH, accountPath } from '../../../shared/navigation/accountPaths'
import { ANALYTICS_ENABLED } from '../../../shared/privacy/privacyConfig'
import { useTheme } from '../../../shared/theme/themeContext'

export type AccountItem = {
  key: string
  icon: string
  label: string
  hint: string
  onSelect: () => void
  danger?: boolean
  /** Shown as an action ("Buy") rather than a plain row. */
  highlight?: boolean
}

/** What the account menu offers: the same list in the PC's menu and the phone's "Me" sheet. */
export function useAccountItems({ user, feedbackSource, onClose, onLogout }: {
  user: User
  feedbackSource: string
  onClose: () => void
  onLogout: () => void
}): AccountItem[] {
  const navigate = useNavigate()
  const { openFeedback } = useFeedback()
  const { theme, toggleTheme } = useTheme()
  const go = (to: string) => () => {
    onClose()
    navigate(to)
  }

  return [
    { key: 'credits', icon: '⚡', label: 'AI credits', hint: 'See your balance and top up', highlight: true, onSelect: go(accountPath('credits')) },
    { key: 'account', icon: '👤', label: 'Account', hint: ANALYTICS_ENABLED ? 'Diet and allergies, AI quality, privacy' : 'Diet and allergies, AI quality', onSelect: go(ACCOUNT_PATH) },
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
      hint: 'Report a problem or suggest an idea',
      onSelect: () => {
        onClose()
        openFeedback({ source: feedbackSource })
      },
    },
    ...(user.userType === 'ADMIN'
      ? [{ key: 'admin', icon: '🛠️', label: 'Admin', hint: 'Best on a computer', onSelect: go('/kitchen/admin') }]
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
}
