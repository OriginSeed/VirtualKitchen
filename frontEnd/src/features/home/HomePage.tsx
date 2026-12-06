import { useEffect, useRef, useState, type CSSProperties, type ReactNode } from 'react'
import './HomePage.css'
import chefLogo from '../../assets/kitchen/blackShadowChef.png'
import AppFooter from '../../shared/components/AppFooter'
import { useTheme } from '../../shared/theme/themeContext'
import AiDemo from './AiDemo'
import HeroFlow from './HeroFlow'
import { useReveal } from './useReveal'

type Props = {
  /** Whether a session is active (a stored token alone may still fail to restore). */
  signedIn?: boolean
  onTryIt?: () => void
  onLogin?: () => void
}

const order = (i: number) => ({ '--i': i }) as CSSProperties

// Eight cards: four per row on wide screens, two per row on tablets and phones.
const FEATURES = [
  { icon: '✦', title: 'AI recipe creation', text: 'Describe a dish and AI drafts the whole flow. Prefer control? Build it by hand or import a recipe file.' },
  { icon: '💬', title: 'Kitchen Assistant', text: 'Chat to plan a recipe (“less spicy, for 6”) or ask questions across every recipe in your kitchen.' },
  { icon: '🧩', title: 'Visual editor', text: 'Preparation flows and a Main process, @ tagging, checks and branches, with autosave and undo. Phones get a simple step list.' },
  { icon: '✏️', title: 'Edit with AI', text: 'Refine, extend or rewrite the flow you already have. You review every change before it is applied.' },
  { icon: '👩‍🍳', title: 'Cook mode', text: 'A narrated, captioned walkthrough with an ingredient checklist scaled to your servings, step timers and the screen kept on.' },
  { icon: '🥕', title: 'Nutrition & health', text: 'Real ingredient catalog and recipe nutrition, plus a diet and allergy profile the AI takes into account.' },
  { icon: '⭐', title: 'Discover, share & rate', text: 'Publish to Discover, share a link, rate and comment on recipes, and add any of them to your kitchen.' },
  { icon: '🗂️', title: 'Versions & pantry', text: 'Keep versions of a recipe, export it as a file, and track the ingredients and equipment you have at home.' },
]

const STEPS = [
  { title: 'Describe or build', text: 'Tell AI the dish, chat it through with the assistant, or add steps yourself.' },
  { title: 'Refine', text: 'Edit with AI or by hand. Start a new version to keep the old one safe.' },
  { title: 'Check & visualize', text: 'The readiness check flags gaps; add a storyboard image and narration.' },
  { title: 'Cook, share or order', text: 'Cook along in cook mode, share it for others to rate, or try the ordering demo.' },
]

const ORDER_STAGES = ['Confirm', 'Ingredients', 'Payment', 'Receipt', 'Tracking']

const FAQS = [
  { q: 'Do I need cooking or technical experience?', a: 'No. Describe a dish and let AI create the flow (you can edit it by hand afterwards), plan one by chatting with the AI Kitchen Assistant, or add a public recipe from Discover to your kitchen.' },
  { q: 'How do AI credits work?', a: 'Every account gets a monthly AI credit allowance, shown in the AI menus and the Kitchen Assistant. Each AI action shows its cost up front, bigger workflows wait for your approval before they run, and you can buy a credit pack whenever you need more.' },
  { q: 'Who can see my recipes?', a: 'You choose. Keep a recipe private in My Recipes, or publish it to Discover so others can view it and add it to their kitchen.' },
  { q: 'Can I order a recipe today?', a: 'Chef-prepared delivery is coming soon. Until then you can try a demo of the ordering flow: it checks your pantry, reserves what you already have and lets you shop for the rest, with simulated payment, preparation and delivery — nothing is cooked or charged.' },
  { q: 'What is Cook mode?', a: 'It walks you through the recipe one step at a time: first a checklist of ingredients scaled to your servings, then each step with its picture, captions that follow a spoken narration and timers where a step needs one. The screen stays on, so you can cook hands-free.' },
  { q: 'Does the AI respect my diet or allergies?', a: 'Yes, if you want it to. Add your diet, allergies, health goals and calorie target to your health profile in Settings and switch on “use in AI”; the assistant and recipe generation then take it into account.' },
  { q: 'Can I rate or comment on a recipe?', a: 'Yes. Open any public recipe and give it 1–5 stars with an optional comment; you can change or remove your review later. Owners can’t rate their own recipe, but they can add Chef’s notes with tips for everyone who cooks it.' },
  { q: 'Can I use it on my phone?', a: 'Yes. Browse, read, cook and chat with the assistant from your phone, edit steps in a simple list and manage your pantry. The full visual editor with branches works best on a tablet or computer.' },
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
          <span className="home-logo"><img src={chefLogo} alt="" /></span>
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
          <a href="#how-it-works">How it works</a>
          <a href="#ai">AI</a>
          <a href="#ordering">Ordering</a>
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
            <h1>Cook your way. <em>Create your rules.</em></h1>
            <p>
              From a simple family recipe to something entirely your own, create every
              step the way you want. AI helps you bring your recipe to life—you stay in
              control.
            </p>
            <div className="home-hero-actions">
              <button type="button" className="home-btn home-btn-primary home-btn-lg" onClick={onTryIt}>
                Create your first recipe <span aria-hidden="true">→</span>
              </button>
              <a className="home-btn home-btn-secondary home-btn-lg" href="#how-it-works">See how it works</a>
            </div>
            <ul className="home-ticks">
              <li>You stay in control</li>
              <li>AI drafts, you approve</li>
              <li>From flow to doorstep</li>
            </ul>
          </div>
          <HeroFlow />
        </section>

        <section className="home-section" id="features">
          <SectionHeading eyebrow="Features" title="Everything your recipe needs.">
            One kitchen to create a recipe with AI, cook it step by step, and share it for others to rate.
          </SectionHeading>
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

        <section className="home-section home-band" id="how-it-works">
          <SectionHeading eyebrow="How it works" title="From an idea to dinner.">
            Four steps, and AI never changes your recipe without your say-so.
          </SectionHeading>
          <ol className="home-steps" data-reveal>
            {STEPS.map((step, i) => (
              <li key={step.title} className="home-step" style={order(i)}>
                <span className="home-step-number">{String(i + 1).padStart(2, '0')}</span>
                <h3>{step.title}</h3>
                <p>{step.text}</p>
              </li>
            ))}
          </ol>
        </section>

        <section className="home-section home-ai" id="ai">
          <div className="home-split">
            <div className="home-split-copy" data-reveal>
              <span className="home-eyebrow">AI assistant</span>
              <h2>AI assists. You decide.</h2>
              <p>
                Ask for a whole recipe, a tweak or the next few steps. AI proposes a plan,
                and nothing changes in your recipe until you approve it.
              </p>
              <ul className="home-checklist">
                <li><b>Approval checkpoint</b> Review the plan before any flow is built.</li>
                <li><b>Create or edit</b> Start a new flow, or change the one you have and review every edit.</li>
                <li><b>Knows your kitchen</b> The assistant answers across your recipes and respects your health profile.</li>
                <li><b>Transparent credits</b> A monthly allowance you can always see, with top-ups when you need them.</li>
              </ul>
            </div>
            <div data-reveal style={order(1)}>
              <AiDemo />
            </div>
          </div>
        </section>

        <section className="home-section" id="ordering">
          <div className="home-split is-reversed">
            <div className="home-split-copy" data-reveal>
              <span className="home-eyebrow">Recipe ordering · Coming soon</span>
              <h2>From recipe to doorstep.</h2>
              <p>
                Soon our chefs will cook any recipe in your kitchen exactly as it is written and deliver
                it to your door — your recipe flow is their instructions.
              </p>
              <p className="home-roadmap">
                Try the demo today: pick your servings, see what your pantry already covers, shop for
                the rest and follow a simulated order to the door.
              </p>
            </div>
            <div className="home-order-card" data-reveal style={order(1)}>
              <ol className="home-order-track" aria-label="Recipe order stages">
                {ORDER_STAGES.map((stage, i) => (
                  <li key={stage} style={order(i)} className={i === 1 ? 'is-current' : i < 1 ? 'is-done' : ''}>
                    <span className="home-order-dot">{i < 1 ? '✓' : i + 1}</span>
                    {stage}
                  </li>
                ))}
              </ol>
              <div className="home-order-items">
                <OrderItem name="Basmati rice" detail="250 g" status="In pantry" tone="success" />
                <OrderItem name="Eggs" detail="2" status="Reserved" tone="info" />
                <OrderItem name="Spring onions" detail="1 bunch" status="Add to cart" tone="warning" />
              </div>
            </div>
          </div>
        </section>

        <section className="home-section home-band" id="faq">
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
            <h2>Start cooking your way.</h2>
            <p>Create your first recipe in minutes, with AI at your side.</p>
            <button type="button" className="home-btn home-btn-primary home-btn-lg" onClick={onTryIt}>
              Try Virtual Kitchen <span aria-hidden="true">→</span>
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

function OrderItem({ name, detail, status, tone }: {
  name: string
  detail: string
  status: string
  tone: 'success' | 'info' | 'warning'
}) {
  return (
    <div className="home-order-item">
      <div><b>{name}</b><small>{detail}</small></div>
      <span className={`home-pill is-${tone}`}>{status}</span>
    </div>
  )
}
