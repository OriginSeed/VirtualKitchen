import { useEffect, useRef, useState, type KeyboardEvent as ReactKeyboardEvent, type ReactNode } from 'react'
import { Link, useLocation } from 'react-router-dom'
import type { User } from '../../../types/User'
import { LOGO_URL } from '../../../shared/brand'
import AccountItemButton from './AccountItemButton'
import { areaLinks, KITCHEN_BASE, kitchenAreaOf, NEW_RECIPE_PATH } from './kitchenSections'
import { useAccountItems } from './useAccountItems'
import './KitchenNavbar.css'

interface KitchenNavbarProps {
  user: User
  onLogout: () => void
  /** Extra status (the app puts the background AI work and the credit balance here). */
  extras?: ReactNode
}

function getInitials(name?: string) {
  if (!name?.trim()) return 'U'
  const parts = name.trim().split(/\s+/)
  if (parts.length === 1) return parts[0].charAt(0).toUpperCase()
  return (parts[0].charAt(0) + parts[parts.length - 1].charAt(0)).toUpperCase()
}

/** The menu's items, in order. */
const visibleMenuItems = (menu: HTMLElement | null) =>
  Array.from(menu?.querySelectorAll<HTMLElement>('[role="menuitem"]') ?? [])

function ProfileMenu({ user, onClose, onLogout }: { user: User; onClose: () => void; onLogout: () => void }) {
  const menuRef = useRef<HTMLDivElement>(null)
  // Admins have Admin in the bar itself.
  const items = useAccountItems({ user, feedbackSource: 'profile_menu', onClose, onLogout }).filter((item) => item.key !== 'admin')

  // Keyboard users land on the first item, and can move with the arrow keys.
  useEffect(() => {
    visibleMenuItems(menuRef.current)[0]?.focus()
  }, [])

  const moveFocus = (event: ReactKeyboardEvent) => {
    if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') return
    event.preventDefault()
    const items = visibleMenuItems(menuRef.current)
    const index = items.indexOf(document.activeElement as HTMLElement)
    const next = event.key === 'ArrowDown' ? index + 1 : index - 1
    items[(next + items.length) % items.length]?.focus()
  }

  return (
    <div className="profile-menu" role="menu" aria-label="Account" ref={menuRef} onKeyDown={moveFocus}>
      <div className="profile-menu-header">
        <div className="profile-menu-avatar" aria-hidden="true">{getInitials(user.name)}</div>
        <div className="profile-menu-user">
          <div className="profile-menu-name">{user.name}</div>
          <div className="profile-menu-email">{user.email}</div>
        </div>
      </div>

      <div className="profile-menu-divider" />

      <div className="profile-menu-section">
        {items.map((item) => <AccountItemButton key={item.key} item={item} role="menuitem" />)}
      </div>
    </div>
  )
}

/**
 * The signed-in top bar: brand, the app's places (Kitchen, Recipes, Pantry, and Admin for admins), then background AI
 * work, the credit balance, Create and the account menu. On phones the bottom tabs take over all but the status.
 */
export default function KitchenNavbar({ user, onLogout, extras }: KitchenNavbarProps) {
  const [profileOpen, setProfileOpen] = useState(false)
  const { pathname } = useLocation()
  const activeArea = kitchenAreaOf(pathname)
  const links = areaLinks(user.userType === 'ADMIN')

  const profileRef = useRef<HTMLDivElement>(null)
  const triggerRef = useRef<HTMLButtonElement>(null)

  useEffect(() => {
    if (!profileOpen) return
    // Pointer events: iOS sends no mouse events to document listeners for taps on non-clickable areas.
    const handleClickOutside = (event: PointerEvent) => {
      if (profileRef.current && !profileRef.current.contains(event.target as Node)) setProfileOpen(false)
    }
    const handleEscape = (event: KeyboardEvent) => {
      if (event.key !== 'Escape') return
      setProfileOpen(false)
      triggerRef.current?.focus()
    }
    document.addEventListener('pointerdown', handleClickOutside)
    document.addEventListener('keydown', handleEscape)
    return () => {
      document.removeEventListener('pointerdown', handleClickOutside)
      document.removeEventListener('keydown', handleEscape)
    }
  }, [profileOpen])

  return (
    <nav className="kitchen-navbar" aria-label="Main">
      <div className="navbar-brand">
        <Link to={KITCHEN_BASE} className="navbar-brand-link" aria-label="Virtual Kitchen, home">
          <span className="kitchen-logo">
            <img src={LOGO_URL} alt="" />
          </span>
          <span className="kitchen-brand-name">Virtual Kitchen</span>
        </Link>
      </div>

      <div className="navbar-navigation">
        {links.map((link) => (
          <Link
            key={link.area}
            to={link.to}
            className={`navbar-nav-item${activeArea === link.area ? ' active' : ''}`}
            aria-current={activeArea === link.area ? 'page' : undefined}
          >
            {link.label}
          </Link>
        ))}
      </div>

      <div className="navbar-profile" ref={profileRef}>
        {extras}

        <Link to={NEW_RECIPE_PATH} className="navbar-new-recipe" title="Create a recipe">
          <span aria-hidden="true">+</span>
          <span className="navbar-new-recipe-label">Create</span>
        </Link>

        <button
          ref={triggerRef}
          type="button"
          className={`profile-trigger ${profileOpen ? 'open' : ''}`}
          onClick={() => setProfileOpen((current) => !current)}
          aria-expanded={profileOpen}
          aria-haspopup="menu"
          aria-label="Open account menu"
        >
          <div className="profile-trigger-avatar" aria-hidden="true">{getInitials(user.name)}</div>
          <div className="profile-trigger-info">
            <span className="profile-trigger-name">{user.name}</span>
          </div>
          <span className={`profile-trigger-chevron ${profileOpen ? 'open' : ''}`} aria-hidden="true">▾</span>
        </button>

        {profileOpen && (
          <ProfileMenu
            user={user}
            onClose={() => setProfileOpen(false)}
            onLogout={onLogout}
          />
        )}
      </div>
    </nav>
  )
}
