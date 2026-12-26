import { useEffect, useRef, useState, type CSSProperties, type ReactNode } from 'react'
import './HomePage.css'
import { LOGO_URL } from '../../shared/brand'
import AppFooter from '../../shared/components/AppFooter'
import { useTheme } from '../../shared/theme/themeContext'
import HeroFlow from './HeroFlow'
import SampleRecipe from './SampleRecipe'
import { useReveal } from './useReveal'

type Props = {
  /** Whether a session is active (a stored token alone may still fail to restore). */
  signedIn?: boolean
  onTryIt?: () => void
  onLogin?: () => void
}

const order = (i: number) => ({ '--i': i }) as CSSProperties

const FEATURES = [
  { icon: '✨', title: 'Create', text: 'Tell AI a dish, or chat until the recipe is right. It writes the steps, you check them, and it adds a picture and a voice to each one.' },
  { icon: '👩‍🍳', title: 'Cook', text: 'One step at a time, read aloud, with timers and amounts for your number of servings. Your screen stays on.' },
  { icon: '🌍', title: 'Share', text: 'Send a link or publish your recipe for everyone. Add other cooks’ recipes to your own and change them as you like.' },
]

const FAQS = [
  { q: 'Do I need to know how to cook?', a: 'No. Tell AI what you want to eat and it writes every step in simple words. You can change any step before you cook.' },
  { q: 'What do AI credits pay for?', a: 'For what AI makes: steps, pictures, voice and answers. A new account gets free credits once, and you see the cost before a recipe is made. Credits never expire, and you can buy more when you need them.' },
  { q: 'Can AI change my recipe without asking?', a: 'No. You check the steps AI writes before it makes pictures and voice, and you see every change before it goes into your recipe.' },
  { q: 'Who can see my recipes?', a: 'Only you, until you make a recipe public or share its link. You can make it private again at any time.' },
  { q: 'Does AI know about my diet and allergies?', a: 'Yes, if you want it to. Add them to your account, and the AI chat and AI search take them into account. Always check the ingredients yourself if you have an allergy.' },
  { q: 'Can I use it on my phone?', a: 'Yes. Create, cook, search and edit steps on your phone. Recipes with yes/no branches are easier to edit on a computer.' },
]

export default function HomePage({ signedIn = false, onTryIt, onLogin }: Props) {
  const hideLogin = signedIn
  const { theme, toggleTheme } = useTheme()
  const rootRef = useRef<HTMLDivElement>(null)
  useReveal(rootRef)
  // Narrow screens: the section links fold into a menu.
  const [menuOpen, setMenuOpen] = useState(false)
  const headerRef = useRef<HTMLElement>(null)

  // The open menu closes on Escape or a tap anywhere outside the header (like the kitchen's account menu).
  useEffect(() => {
    if (!menuOpen) return undefined
    const onPointerDown = (event: PointerEvent) => {
      if (!headerRef.current?.contains(event.target as Node)) setMenuOpen(false)
    }
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setMenuOpen(false)
    }
    document.addEventListener('pointerdown', onPointerDown)
    document.addEventListener('keydown', onKeyDown)
    return () => {
      document.removeEventListener('pointerdown', onPointerDown)
      document.removeEventListener('keydown', onKeyDown)
    }
  }, [menuOpen])

  return (
    <div className="home-page" ref={rootRef}>
      <header className="home-nav" ref={headerRef}>
        <a className="home-brand" href="#top">
          <span className="home-logo"><img src={LOGO_URL} alt="" /></span>
          Virtual Kitchen
        </a>
        <nav
          id="home-section-links"
          className={`home-nav-links${menuOpen ? ' is-open' : ''}`}
          aria-label="Home sections"
          onClick={(event) => {
            if ((event.target as HTMLElement).closest('a')) setMenuOpen(false)
          }}
        >
          <a href="#features">Features</a>
          <a href="#sample">Sample recipe</a>
          <a href="#faq">FAQ</a>
        </nav>
        <div className="home-nav-actions">
          <button
            type="button"
            className="home-menu-toggle"
            aria-expanded={menuOpen}
            aria-controls="home-section-links"
            aria-label={menuOpen ? 'Close menu' : 'Open menu'}
            onClick={() => setMenuOpen((open) => !open)}
          >
            {menuOpen ? '✕' : '☰'}
          </button>
          <button
            type="button"
            className="home-theme-toggle"
            onClick={toggleTheme}
            aria-label={theme === 'dark' ? 'Switch to light mode' : 'Switch to dark mode'}
            title={theme === 'dark' ? 'Switch to light mode' : 'Switch to dark mode'}
          >
            {theme === 'dark' ? '☀️' : '🌙'}
          </button>
          {!hideLogin && (
            <button type="button" className="home-btn home-btn-ghost" onClick={onLogin}>Log in</button>
          )}
          <button type="button" className="home-btn home-btn-primary" onClick={onTryIt}>
            {hideLogin ? 'Open Kitchen' : 'Get started'}
          </button>
        </div>
      </header>

      <main id="top">
        <section className="home-hero">
          <div className="home-hero-glow" aria-hidden="true" />
          <div className="home-hero-copy">
            <span className="home-eyebrow">You are the chef</span>
            <h1>Tell us a dish. <em>Cook it step by step.</em></h1>
            <p>
              AI writes the recipe with you, then adds a picture and a voice to every step.
              Change anything you like, cook along, and share it.
            </p>
            <div className="home-hero-actions">
              <button type="button" className="home-btn home-btn-primary home-btn-lg" onClick={onTryIt}>
                Create your first recipe <span aria-hidden="true">→</span>
              </button>
              <a className="home-btn home-btn-secondary home-btn-lg" href="#sample">Try a sample recipe</a>
            </div>
            <ul className="home-ticks">
              <li>Free credits to start</li>
              <li>AI drafts, you approve</li>
              <li>PC and phone</li>
            </ul>
          </div>
          <HeroFlow />
        </section>

        <section className="home-section" id="features">
          <SectionHeading eyebrow="Features" title="From an idea to dinner." />
          <div className="home-feature-grid">
            {FEATURES.map((feature, i) => (
              <article key={feature.title} className="home-card" data-reveal style={order(i)}>
                <span className="home-card-icon" aria-hidden="true">{feature.icon}</span>
                <h3>{feature.title}</h3>
                <p>{feature.text}</p>
              </article>
            ))}
          </div>
        </section>

        <section className="home-section home-band" id="sample">
          <SectionHeading eyebrow="Sample recipe" title="Try one now.">
            Change the servings and go through the steps. Your own recipes also get pictures and a voice.
          </SectionHeading>
          <div data-reveal>
            <SampleRecipe />
          </div>
        </section>

        <section className="home-section" id="faq">
          <SectionHeading eyebrow="FAQ" title="Good questions." />
          <div className="home-faq" data-reveal>
            {FAQS.map((item) => (
              <details key={item.q}>
                <summary>{item.q}</summary>
                <p>{item.a}</p>
              </details>
            ))}
          </div>
        </section>

        <section className="home-cta">
          <div className="home-cta-card" data-reveal>
            <span className="home-eyebrow">Ready?</span>
            <h2>What do you want to cook?</h2>
            <p>Create your first recipe in minutes, with AI at your side.</p>
            <button type="button" className="home-btn home-btn-primary home-btn-lg" onClick={onTryIt}>
              Create your first recipe <span aria-hidden="true">→</span>
            </button>
          </div>
        </section>
      </main>

      <AppFooter />
    </div>
  )
}

function SectionHeading({ eyebrow, title, children }: { eyebrow: string; title: string; children?: ReactNode }) {
  return (
    <div className="home-heading" data-reveal>
      <span className="home-eyebrow">{eyebrow}</span>
      <h2>{title}</h2>
      {children && <p>{children}</p>}
    </div>
  )
}
