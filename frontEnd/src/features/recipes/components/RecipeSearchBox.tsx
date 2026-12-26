import { useRef, useState, type FormEvent } from 'react'
import './RecipeSearchBox.css'

interface RecipeSearchBoxProps {
  value: string
  onChange: (value: string) => void
  /** ✨: ask the AI for recipes that fit the words. */
  onAskAi: (question: string) => void
  /** "Find" (and Enter), where the recipes are on another page. Without it the list below follows the typing. */
  onSearch?: (words: string) => void
  asking?: boolean
  placeholder: string
}

/** Longer than any real question, and well within what the server takes. */
const MAX_QUESTION = 1000

/** One box for both searches: typing finds words (free), ✨ asks the AI for recipes that fit. */
export default function RecipeSearchBox({ value, onChange, onAskAi, onSearch, asking = false, placeholder }: RecipeSearchBoxProps) {
  const inputRef = useRef<HTMLInputElement>(null)
  const [hint, setHint] = useState(false)
  const question = value.trim()

  const change = (next: string) => {
    setHint(false)
    onChange(next)
  }
  const submit = (event: FormEvent) => {
    event.preventDefault()
    // Puts a phone's keyboard away so the results are visible.
    inputRef.current?.blur()
    onSearch?.(question)
  }
  const askAi = () => {
    if (question) {
      onAskAi(question)
      return
    }
    setHint(true)
    inputRef.current?.focus()
  }

  return (
    <form className={`recipe-search${onSearch ? ' has-find' : ''}`} role="search" onSubmit={submit}>
      <div className="recipe-search-field">
        <span className="recipe-search-icon" aria-hidden="true">🔍</span>
        <input
          ref={inputRef}
          className="recipe-search-input"
          value={value}
          maxLength={MAX_QUESTION}
          placeholder={placeholder}
          aria-label="Search recipes, or describe what you want for the AI"
          enterKeyHint="search"
          onChange={(event) => change(event.target.value)}
        />
        {value && (
          <button type="button" className="recipe-search-clear" aria-label="Clear search"
            onClick={() => { change(''); inputRef.current?.focus() }}>✕</button>
        )}
      </div>
      {onSearch && <button type="submit" className="vk-btn vk-btn-primary recipe-search-find">Find</button>}
      <button
        type="button"
        className="vk-btn recipe-search-ai"
        title="Ask AI for recipes that fit your words, diet and allergies (uses AI credits)"
        aria-label="Ask AI to find recipes"
        disabled={asking}
        onClick={askAi}
      >
        <span aria-hidden="true">✨</span><span className="recipe-search-ai-label">{asking ? 'Looking…' : 'Ask AI'}</span>
      </button>
      <p className="recipe-search-hint" role="status">
        {hint ? 'Say what you feel like, for example “light dinner, high protein”, then press ✨.' : ''}
      </p>
    </form>
  )
}
