import type { ReactNode } from 'react'
import PhoneBackLink from './PhoneBackLink'
import './page.css'

/**
 * The eyebrow / title / subtitle block at the top of a page, with the page's main actions on the right. `back` adds
 * a phone-only "← label" link one step toward home (see PhoneBackLink).
 */
export default function PageHeader({ eyebrow, title, subtitle, actions, back }: {
  eyebrow?: ReactNode
  title: ReactNode
  subtitle?: ReactNode
  actions?: ReactNode
  back?: { to: string; label: string }
}) {
  return (
    <header className="vk-page-header">
      <div className="vk-page-header-text">
        {back && <PhoneBackLink to={back.to} label={back.label} />}
        {eyebrow && <div className="vk-page-eyebrow">{eyebrow}</div>}
        <h1 className="vk-page-title">{title}</h1>
        {subtitle && <p className="vk-page-subtitle">{subtitle}</p>}
      </div>
      {actions && <div className="vk-page-actions">{actions}</div>}
    </header>
  )
}
