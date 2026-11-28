import { useEffect, useId, useState } from 'react'
import { errorMessage } from '../../../shared/errors'
import type { RecipeVersionSource } from '../../../types/recipe'
import '../../../styles/flow-ui.css'

const MAX_LABEL = 200

type NewRecipeVersionModalProps = {
  /** The version being viewed, and the newest version; equal when viewing the newest. */
  currentVersionNumber: number
  latestVersionNumber: number
  onCreate: (source: RecipeVersionSource, label: string) => Promise<void>
  onClose: () => void
}

/**
 * "New version": copy the newest version, copy the one being viewed, or start with an empty flow (keeping the name,
 * description and ingredients). `onCreate` does the request; while it runs the dialog can't be closed, and a failure
 * is shown in the dialog.
 */
export default function NewRecipeVersionModal({
  currentVersionNumber, latestVersionNumber, onCreate, onClose,
}: NewRecipeVersionModalProps) {
  const id = useId()
  const [source, setSource] = useState<RecipeVersionSource>('LATEST')
  const [label, setLabel] = useState('')
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const options: Array<{ value: RecipeVersionSource; icon: string; title: string; text: string }> = [
    { value: 'LATEST', icon: '⧉', title: `Copy the latest version (v${latestVersionNumber})`, text: 'Same steps, images, ingredients and notes, ready to change.' },
    ...(currentVersionNumber !== latestVersionNumber
      ? [{ value: 'THIS_VERSION' as const, icon: '↳', title: `Copy this version (v${currentVersionNumber})`, text: 'Branch off the version you are looking at.' }]
      : []),
    { value: 'EMPTY', icon: '🧩', title: 'Start empty', text: 'Keeps the name, description and ingredients; the steps start blank.' },
  ]

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !saving) onClose()
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [saving, onClose])

  const create = async () => {
    setSaving(true)
    setError(null)
    try {
      await onCreate(source, label.trim())
    } catch (err) {
      setError(errorMessage(err, 'Unable to create the new version'))
      setSaving(false)
    }
  }

  return (
    <div
      className="recipe-modal-backdrop"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget && !saving) onClose()
      }}
    >
      <div className="recipe-modal" role="dialog" aria-modal="true" aria-labelledby={`${id}-title`}>
        <div className="recipe-modal-header">
          <div>
            <div className="mb-1 text-[0.7rem] font-bold uppercase tracking-[0.14em] text-[var(--flow-accent)]">
              Recipe versions
            </div>
            <h2 id={`${id}-title`} className="text-xl font-bold text-[var(--flow-text)]">
              New version
            </h2>
          </div>
          <button onClick={onClose} disabled={saving} className="recipe-modal-close" aria-label="Close">
            ✕
          </button>
        </div>

        <div className="recipe-modal-body">
          <fieldset className="create-recipe-modes">
            <legend className="mb-1.5 text-xs font-bold text-[var(--flow-text)]">Start from</legend>
            {options.map((option) => (
              <label key={option.value} className={`create-recipe-mode${source === option.value ? ' is-selected' : ''}`}>
                <input
                  type="radio"
                  name={`${id}-source`}
                  value={option.value}
                  checked={source === option.value}
                  onChange={() => setSource(option.value)}
                />
                <span className="create-recipe-mode-icon" aria-hidden="true">{option.icon}</span>
                <span>
                  <strong>{option.title}</strong>
                  <small>{option.text}</small>
                </span>
              </label>
            ))}
          </fieldset>

          <label className="mt-4 block">
            <div className="mb-1.5 text-xs font-bold text-[var(--flow-text)]">
              Version name
              <span className="ml-1 font-normal text-[var(--flow-text-subtle)]">optional</span>
            </div>
            <input
              value={label}
              maxLength={MAX_LABEL}
              onChange={(event) => setLabel(event.target.value)}
              onKeyDown={(event) => {
                if (event.key === 'Enter') {
                  event.preventDefault()
                  void create()
                }
              }}
              placeholder="e.g. Less spicy"
              className="flow-editor-input"
            />
          </label>

          <p className="mt-3 text-xs text-[var(--flow-text-subtle)]">
            The new version stays private to you until you set it as the main version.
          </p>

          {error && <div className="recipe-form-error">{error}</div>}
        </div>

        <div className="recipe-modal-footer">
          <button onClick={onClose} disabled={saving} className="recipe-secondary-button">
            Cancel
          </button>
          <button onClick={() => void create()} disabled={saving} className="recipe-primary-button">
            {saving ? 'Creating…' : 'Create & open'}
          </button>
        </div>
      </div>
    </div>
  )
}

type RenameRecipeVersionModalProps = {
  versionNumber: number
  label: string
  onSave: (label: string) => Promise<void>
  onClose: () => void
}

/** Names (or un-names, when left blank) one version. */
export function RenameRecipeVersionModal({ versionNumber, label: initialLabel, onSave, onClose }: RenameRecipeVersionModalProps) {
  const id = useId()
  const [label, setLabel] = useState(initialLabel)
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !saving) onClose()
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [saving, onClose])

  const save = async () => {
    setSaving(true)
    setError(null)
    try {
      await onSave(label.trim())
    } catch (err) {
      setError(errorMessage(err, 'Unable to rename this version'))
      setSaving(false)
    }
  }

  return (
    <div
      className="recipe-modal-backdrop"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget && !saving) onClose()
      }}
    >
      <div className="recipe-modal" role="dialog" aria-modal="true" aria-labelledby={`${id}-title`}>
        <div className="recipe-modal-header">
          <div>
            <div className="mb-1 text-[0.7rem] font-bold uppercase tracking-[0.14em] text-[var(--flow-accent)]">
              Version {versionNumber}
            </div>
            <h2 id={`${id}-title`} className="text-xl font-bold text-[var(--flow-text)]">
              Rename version
            </h2>
          </div>
          <button onClick={onClose} disabled={saving} className="recipe-modal-close" aria-label="Close">
            ✕
          </button>
        </div>

        <div className="recipe-modal-body">
          <label className="block">
            <div className="mb-1.5 text-xs font-bold text-[var(--flow-text)]">Version name</div>
            <input
              autoFocus
              value={label}
              maxLength={MAX_LABEL}
              onChange={(event) => setLabel(event.target.value)}
              onKeyDown={(event) => {
                if (event.key === 'Enter') {
                  event.preventDefault()
                  void save()
                }
              }}
              placeholder="Leave blank for no name"
              className="flow-editor-input"
            />
          </label>
          {error && <div className="recipe-form-error">{error}</div>}
        </div>

        <div className="recipe-modal-footer">
          <button onClick={onClose} disabled={saving} className="recipe-secondary-button">
            Cancel
          </button>
          <button onClick={() => void save()} disabled={saving} className="recipe-primary-button">
            {saving ? 'Saving…' : 'Save'}
          </button>
        </div>
      </div>
    </div>
  )
}
