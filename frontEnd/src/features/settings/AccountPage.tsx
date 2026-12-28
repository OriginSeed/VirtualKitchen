import { useRef } from 'react'
import { Link } from 'react-router-dom'
import CreditsSection from '../credits/CreditsSection'
import { PageHeader } from '../../shared/components/page'
import { useScrollToSection } from '../../shared/hooks/useScrollToSection'
import { accountPath, type AccountSectionId } from '../../shared/navigation/accountPaths'
import { ANALYTICS_ENABLED } from '../../shared/privacy/privacyConfig'
import AiQualitySection from './AiQualitySection'
import HealthProfileSection from './HealthProfileSection'
import HelpFeedbackSection from './HelpFeedbackSection'
import PrivacySection from './PrivacySection'
import './AccountPage.css'

const SECTIONS: { id: AccountSectionId; label: string }[] = [
  { id: 'credits', label: '⚡ Credits' },
  { id: 'diet-health', label: '🥗 Diet & allergies' },
  { id: 'ai-quality', label: '✨ AI quality' },
  ...(ANALYTICS_ENABLED ? [{ id: 'privacy' as const, label: '🔒 Privacy' }] : []),
  { id: 'help', label: '💬 Help' },
]

/** Everything about the user's account on one page; other pages link to a section of it (see accountPath). */
export default function AccountPage({ account }: { account: { name: string; email: string } }) {
  const pageRef = useRef<HTMLDivElement>(null)
  useScrollToSection(pageRef)

  return (
    <div className="vk-page account-settings" ref={pageRef}>
      <PageHeader title="Account" back={{ to: '/kitchen', label: 'Home' }} />

      <section className="account-settings-card account-settings-profile" id="profile" aria-label="Your profile">
        <span className="account-settings-avatar" aria-hidden="true">{account.name.trim().charAt(0).toUpperCase() || 'U'}</span>
        <span>
          <strong>{account.name}</strong>
          <span className="account-settings-muted">{account.email}</span>
        </span>
      </section>

      <nav className="account-settings-nav" aria-label="On this page">
        {SECTIONS.map((section) => <Link key={section.id} to={accountPath(section.id)}>{section.label}</Link>)}
      </nav>

      <div className="account-settings-columns">
        <div className="account-settings-column">
          <CreditsSection />
          <HealthProfileSection />
        </div>
        <div className="account-settings-column">
          <AiQualitySection />
          {ANALYTICS_ENABLED && <PrivacySection />}
          <HelpFeedbackSection />
        </div>
      </div>
    </div>
  )
}
