import '../../../shared/components/page/page.css'
import '../view/styles/recipe-view.css'
import './RecipeOutline.css'

/** Placeholder lines where a list will be: ingredients or steps that are loading, or that AI is still writing. */
export function OutlineLines({ count = 4 }: { count?: number }) {
  return (
    <div className="recipe-outline-lines" aria-hidden="true">
      {Array.from({ length: count }, (_, index) => (
        <div key={index} className={`vk-skeleton-line${index % 3 === 2 ? ' is-medium' : ''}`} />
      ))}
    </div>
  )
}

/** The recipe page while it loads: its name, when it is already known, over the shape of the page. */
export default function RecipeOutline({ name, description }: { name?: string; description?: string }) {
  return (
    <div className="rp-page">
      <div className="rp-container" role="status">
        <span className="vk-sr-only">Loading {name || 'the recipe'}…</span>
        <header className="rp-hero no-image">
          <div className="rp-hero-text">
            {name ? <h1 className="rp-hero-title">{name}</h1> : <div className="vk-skeleton-line recipe-outline-title" aria-hidden="true" />}
            {description ? <p className="rp-hero-description">{description}</p> : <OutlineLines count={2} />}
          </div>
        </header>
        <div className="rp-cook">
          <section className="rp-section rp-ingredients-section"><h2 className="rp-section-title">Ingredients</h2><OutlineLines /></section>
          <section className="rp-section rp-steps-section"><h2 className="rp-section-title">Steps</h2><OutlineLines count={6} /></section>
        </div>
      </div>
    </div>
  )
}
