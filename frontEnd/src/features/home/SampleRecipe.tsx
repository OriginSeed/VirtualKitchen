import { useState } from 'react'
import './SampleRecipe.css'

const INGREDIENTS = [
  { name: 'Cooked rice', perServing: 150, unit: 'g' },
  { name: 'Eggs', perServing: 1, unit: '' },
  { name: 'Onion', perServing: 0.5, unit: '' },
  { name: 'Soy sauce', perServing: 1, unit: 'tbsp' },
  { name: 'Chilli sauce', perServing: 1, unit: 'tsp' },
  { name: 'Oil', perServing: 0.5, unit: 'tbsp' },
]

const STEPS = [
  { icon: '🔪', title: 'Chop the onion', text: 'Cut it into small, even pieces so it cooks fast.', minutes: 2 },
  { icon: '🔥', title: 'Fry the onion', text: 'Heat the oil in a wide pan and fry the onion until it turns golden.', minutes: 4 },
  { icon: '🥚', title: 'Scramble the eggs', text: 'Push the onion aside, pour in the eggs and stir until they are just set.', minutes: 2 },
  { icon: '🍚', title: 'Add the rice and sauces', text: 'Turn up the heat, add the rice and both sauces, and toss until everything is hot.', minutes: 3 },
]

const MIN_SERVINGS = 1
const MAX_SERVINGS = 8

const amount = (perServing: number, unit: string, servings: number) =>
  `${(perServing * servings).toLocaleString(undefined, { maximumFractionDigits: 1 })}${unit ? ` ${unit}` : ''}`

/** A small recipe visitors can try before signing up: change the servings and walk through the steps. */
export default function SampleRecipe() {
  const [servings, setServings] = useState(2)
  const [index, setIndex] = useState(0)
  const step = STEPS[index]

  return (
    <article className="sample-recipe" aria-label="Sample recipe: spicy egg fried rice">
      <div className="sample-recipe-ingredients">
        <h3>Spicy egg fried rice</h3>
        <div className="sample-recipe-servings">
          <button type="button" aria-label="Fewer servings" disabled={servings === MIN_SERVINGS} onClick={() => setServings(servings - 1)}>−</button>
          <span role="status">{servings} {servings === 1 ? 'serving' : 'servings'}</span>
          <button type="button" aria-label="More servings" disabled={servings === MAX_SERVINGS} onClick={() => setServings(servings + 1)}>+</button>
        </div>
        <ul>
          {INGREDIENTS.map((item) => (
            <li key={item.name}><span>{item.name}</span><b>{amount(item.perServing, item.unit, servings)}</b></li>
          ))}
        </ul>
      </div>

      <div className="sample-recipe-step">
        <div aria-live="polite">
          <span className="sample-recipe-count">Step {index + 1} of {STEPS.length} · {step.minutes} min</span>
          <span className="sample-recipe-picture" aria-hidden="true">{step.icon}</span>
          <h4>{step.title}</h4>
          <p>{step.text}</p>
        </div>
        <div className="sample-recipe-controls">
          <button type="button" className="home-btn home-btn-secondary" disabled={index === 0} onClick={() => setIndex(index - 1)}>Back</button>
          <button type="button" className="home-btn home-btn-primary" onClick={() => setIndex((index + 1) % STEPS.length)}>
            {index === STEPS.length - 1 ? 'Start again' : 'Next step'}
          </button>
        </div>
      </div>
    </article>
  )
}
