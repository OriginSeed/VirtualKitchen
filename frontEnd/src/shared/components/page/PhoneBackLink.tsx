import { Link } from 'react-router-dom'
import './page.css'

/**
 * Phones only (CSS): "← label" at the top of a page, one step back toward home. Phones have no side navigation or
 * navbar area links, so every page offers this way back; following them always ends at the home page.
 */
export default function PhoneBackLink({ to, label }: { to: string; label: string }) {
  return (
    <Link to={to} className="vk-phone-back" aria-label={`Back to ${label}`}>
      <span aria-hidden>←</span> {label}
    </Link>
  )
}
