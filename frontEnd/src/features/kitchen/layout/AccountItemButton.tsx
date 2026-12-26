import type { AccountItem } from './useAccountItems'

/** One row of the account menu (PC) or sheet (phone). */
export default function AccountItemButton({ item, role, className = '' }: {
  item: AccountItem
  role?: 'menuitem'
  className?: string
}) {
  return (
    <button
      type="button"
      role={role}
      className={`profile-menu-item ${className}${item.danger ? ' profile-menu-logout' : ''}${item.highlight ? ' profile-menu-buy' : ''}`}
      onClick={item.onSelect}
    >
      <span className="profile-menu-item-icon" aria-hidden="true">{item.icon}</span>
      <span>
        <strong>{item.label}</strong>
        <small>{item.hint}</small>
      </span>
      {item.highlight && <span className="profile-menu-buy-cta" aria-hidden="true">Buy</span>}
    </button>
  )
}
