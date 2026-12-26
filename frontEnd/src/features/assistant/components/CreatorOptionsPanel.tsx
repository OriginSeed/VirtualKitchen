import { useState, type KeyboardEvent } from 'react'
import { PantryApi } from '../../../api'
import { errorMessage } from '../../../shared/errors'
import { pantryItems } from '../../kitchen/pantry/pantryModel'
import {
  DIET_OPTIONS, MEAL_OPTIONS, MOOD_OPTIONS, SKILL_OPTIONS, STYLE_OPTIONS, TIME_OPTIONS, PREFERENCE_TEXT_LIMIT,
  MAX_HAVE_INGREDIENTS, addHaveIngredients, mergeHaveIngredients, optionsSummary, type CreatorOptionsState,
} from '../model/creatorOptions'

type Props = {
  options: CreatorOptionsState
  onChange: (update: (options: CreatorOptionsState) => CreatorOptionsState) => void
  onClear: () => void
  disabled?: boolean
  /** Offers "Use my pantry" for this kitchen. */
  kitchenId?: number
}

/**
 * The recipe creator's options: meal, mood, style, time, servings, skill, diet and the ingredients the user has.
 * They stay set for the whole chat and go with every message. Collapsed, it shows what is picked as chips.
 */
export default function CreatorOptionsPanel({ options, onChange, onClear, disabled = false, kitchenId }: Props) {
  const summary = optionsSummary(options)
  const [open, setOpen] = useState(false)
  const [ingredientText, setIngredientText] = useState('')
  const [customStyle, setCustomStyle] = useState('')
  const [readingPantry, setReadingPantry] = useState(false)
  const [pantryNote, setPantryNote] = useState<string | null>(null)

  const set = (patch: Partial<CreatorOptionsState>) => onChange((current) => ({ ...current, ...patch }))
  const pick = (field: 'mealType' | 'mood' | 'style' | 'skill', value: string) =>
    set({ [field]: options[field] === value ? null : value })
  const toggleDiet = (value: string) =>
    set({ diet: options.diet.includes(value) ? options.diet.filter((d) => d !== value) : [...options.diet, value] })

  const addIngredients = () => {
    if (!ingredientText.trim()) return
    set({ haveIngredients: addHaveIngredients(options.haveIngredients, ingredientText) })
    setIngredientText('')
  }
  const onIngredientKey = (event: KeyboardEvent<HTMLInputElement>) => {
    if ((event.key === 'Enter' || event.key === ',') && !event.nativeEvent.isComposing) {
      event.preventDefault()
      addIngredients()
    }
  }
  const addPantry = async (id: number) => {
    setReadingPantry(true)
    setPantryNote(null)
    try {
      const names = pantryItems(await PantryApi.list(id), 'ingredients').map((item) => item.itemName ?? '')
      // Merged with what is there now: the user may have typed more while the pantry was read.
      onChange((current) => ({ ...current, haveIngredients: mergeHaveIngredients(current.haveIngredients, names) }))
      if (names.length === 0) setPantryNote('Your pantry has no ingredients yet.')
      else if (names.length > MAX_HAVE_INGREDIENTS) {
        setPantryNote(`Added the first ${MAX_HAVE_INGREDIENTS}. Tap one to leave it out.`)
      }
    } catch (cause) {
      setPantryNote(errorMessage(cause, 'Could not read your pantry.'))
    } finally {
      setReadingPantry(false)
    }
  }
  const addCustomStyle = () => {
    const style = customStyle.trim()
    if (!style) return
    set({ style })
    setCustomStyle('')
  }

  const chipGroup = (label: string, values: readonly string[], selected: (v: string) => boolean, onPick: (v: string) => void) => (
    <div className="creator-option-group" role="group" aria-label={label}>
      <div className="creator-option-label">{label}</div>
      <div className="creator-option-chips">
        {values.map((value) => {
          const on = selected(value)
          return (
            <button key={value} type="button" className={`assistant-chip${on ? ' is-on' : ''}`} aria-pressed={on}
              disabled={disabled} onClick={() => onPick(value)}>
              {value}
            </button>
          )
        })}
      </div>
    </div>
  )

  return (
    <div className={`creator-options${open ? ' is-open' : ''}`}>
      <div className="creator-options-bar">
        <button type="button" className="creator-options-toggle" aria-expanded={open} onClick={() => setOpen((o) => !o)}>
          <span aria-hidden>🎛️</span> {open ? 'Hide options' : 'Meal, mood, style & what you have'}
          <span aria-hidden className="creator-options-caret">{open ? '▴' : '▾'}</span>
        </button>
        {summary.length > 0 && (
          <button type="button" className="creator-options-clear" onClick={onClear} disabled={disabled}>Clear</button>
        )}
      </div>
      {!open && summary.length > 0 && (
        <div className="creator-options-summary" aria-label="Picked options">
          {summary.map((item) => <span key={item} className="creator-summary-chip">{item}</span>)}
        </div>
      )}
      {open && (
        <div className="creator-options-body">
          {chipGroup('Meal', MEAL_OPTIONS, (v) => options.mealType === v, (v) => pick('mealType', v))}
          {chipGroup('Mood / occasion', MOOD_OPTIONS, (v) => options.mood === v, (v) => pick('mood', v))}
          <div className="creator-option-group" role="group" aria-label="Style or cuisine">
            <div className="creator-option-label">Style / cuisine</div>
            <div className="creator-option-chips">
              {STYLE_OPTIONS.map((value) => {
                const on = options.style === value
                return (
                  <button key={value} type="button" className={`assistant-chip${on ? ' is-on' : ''}`} aria-pressed={on}
                    disabled={disabled} onClick={() => pick('style', value)}>{value}</button>
                )
              })}
              {options.style && !(STYLE_OPTIONS as readonly string[]).includes(options.style) && (
                <button type="button" className="assistant-chip is-on" aria-pressed onClick={() => set({ style: null })}>
                  {options.style} ✕
                </button>
              )}
            </div>
            <div className="creator-inline-input">
              <input value={customStyle} maxLength={PREFERENCE_TEXT_LIMIT} disabled={disabled}
                placeholder="Other style, e.g. Hyderabadi, Kerala, street food"
                aria-label="Other style or cuisine"
                onChange={(e) => setCustomStyle(e.target.value)}
                onKeyDown={(e) => { if (e.key === 'Enter') { e.preventDefault(); addCustomStyle() } }} />
              <button type="button" className="assistant-chip" onClick={addCustomStyle} disabled={disabled || !customStyle.trim()}>Set</button>
            </div>
          </div>
          <div className="creator-option-row">
            <div className="creator-option-group" role="group" aria-label="Time">
              <div className="creator-option-label">Time</div>
              <div className="creator-option-chips">
                {TIME_OPTIONS.map((option) => {
                  const on = option.minutes !== null && options.maxMinutes === option.minutes
                  return (
                    <button key={option.label} type="button" className={`assistant-chip${on ? ' is-on' : ''}`}
                      aria-pressed={on} disabled={disabled} onClick={() => set({ maxMinutes: option.minutes })}>
                      {option.label}
                    </button>
                  )
                })}
              </div>
            </div>
            <div className="creator-option-group">
              <div className="creator-option-label" id="creator-servings-label">Servings</div>
              <div className="creator-stepper" role="group" aria-labelledby="creator-servings-label">
                <button type="button" aria-label="Fewer servings" disabled={disabled || !options.servings}
                  onClick={() => set({ servings: options.servings && options.servings > 1 ? options.servings - 1 : null })}>−</button>
                <span aria-live="polite">{options.servings ?? 'Any'}</span>
                <button type="button" aria-label="More servings" disabled={disabled || (options.servings ?? 0) >= 50}
                  onClick={() => set({ servings: options.servings ? options.servings + 1 : 1 })}>+</button>
              </div>
            </div>
          </div>
          {chipGroup('Skill', SKILL_OPTIONS, (v) => options.skill === v, (v) => pick('skill', v))}
          {chipGroup('Diet & health', DIET_OPTIONS, (v) => options.diet.includes(v), toggleDiet)}
          <div className="creator-option-group">
            <div className="creator-option-label">Ingredients I have</div>
            {options.haveIngredients.length > 0 && (
              <div className="creator-option-chips">
                {options.haveIngredients.map((item) => (
                  <button key={item} type="button" className="assistant-chip is-on" disabled={disabled}
                    aria-label={`Remove ${item}`}
                    onClick={() => set({ haveIngredients: options.haveIngredients.filter((i) => i !== item) })}>
                    {item} ✕
                  </button>
                ))}
              </div>
            )}
            <div className="creator-inline-input">
              <input value={ingredientText} disabled={disabled} placeholder="e.g. rice, chicken, curd — press Enter"
                aria-label="Add ingredients you have" onChange={(e) => setIngredientText(e.target.value)}
                onKeyDown={onIngredientKey} onBlur={addIngredients} />
              <button type="button" className="assistant-chip" onClick={addIngredients} disabled={disabled || !ingredientText.trim()}>Add</button>
            </div>
            {kitchenId !== undefined && (
              <div className="creator-option-chips creator-pantry">
                <button type="button" className="assistant-chip" disabled={disabled || readingPantry} onClick={() => void addPantry(kitchenId)}>
                  {readingPantry ? 'Reading your pantry…' : '🥕 Use my pantry'}
                </button>
                {pantryNote && <span role="status">{pantryNote}</span>}
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  )
}
