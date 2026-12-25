import { useEffect, useId, useState } from 'react'
import DraftRestoredNote from '../../../shared/drafts/DraftRestoredNote'
import { useRecipeEditorUnsupported } from '../../../shared/hooks/useViewport'
import { RunModelSelects } from '../../recipe-tool/workflow/components/RunModelPicker'
import { useRunModelChoices } from '../../recipe-tool/workflow/model/runModels'
import { runModelCapabilities } from '../../recipe-tool/workflow/model/workflowSelection'
import {
  createRecipeProblems, type CreateRecipeDraft, type CreateRecipeExtras, type CreateRecipeField, type CreateRecipeMode,
} from './createRecipeDraft'

/** The recipe file chosen for an import: its name and what it holds, or why it can't be used. */
export type ChosenRecipeFile =
  | { fileName: string; error: string }
  | { fileName: string; error?: undefined; steps: number; processes: number; images: number; audio: number }

const plural = (count: number, noun: string, many = `${noun}s`) => `${count} ${count === 1 ? noun : many}`

type CreateRecipeModalProps = {
  open: boolean
  draft: CreateRecipeDraft
  loading: boolean
  /** Why creating it failed (the dialog itself reports missing fields). */
  error: string | null
  onChange: (update: Partial<CreateRecipeDraft>) => void
  onCreate: () => void
  onClose: () => void
  /** The fields were refilled from an unfinished earlier attempt; `onClearDraft` starts over. */
  draftRestored: boolean
  onClearDraft: () => void
  /** "Import from file": the file picked so far, and picking one. */
  chosenFile: ChosenRecipeFile | null
  onChooseFile: (file: File) => void
  /** "Ask AI to plan it": opens the AI kitchen assistant to create the recipe by chatting. */
  onOpenAssistant?: () => void
}

const MODES: Array<{ value: CreateRecipeMode; icon: string; title: string; text: string }> = [
  { value: 'ai', icon: '✨', title: 'Describe it for AI', text: 'AI writes the steps right away; you review them and can change them afterwards.' },
  { value: 'import', icon: '📥', title: 'Import from file', text: 'Create it from a recipe file someone exported.' },
]

const EXTRAS: Array<{ key: keyof CreateRecipeExtras; title: string; text: string }> = [
  { key: 'NARRATION', title: 'Step narration', text: 'Each step read aloud' },
  { key: 'VISUALS', title: 'Pictures', text: 'A picture for each step' },
]

/** Mounted per opening, so what a past attempt was missing never greets the next one. */
export default function CreateRecipeModal({ open, ...props }: CreateRecipeModalProps) {
  return open ? <CreateRecipeDialog {...props} /> : null
}

function CreateRecipeDialog({
  draft,
  loading,
  error,
  onChange,
  onCreate,
  onClose,
  draftRestored,
  onClearDraft,
  chosenFile,
  onChooseFile,
  onOpenAssistant,
}: Omit<CreateRecipeModalProps, 'open'>) {
  const id = useId()
  // Phones: the editor isn't available. AI still creates the steps (reviewed and approved as the Recipe Process list).
  const editorUnsupported = useRecipeEditorUnsupported()
  const qualityChoices = useRunModelChoices()
  // Escape closes the dialog wherever focus is (it may have left the dialog after a click).
  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !loading) onClose()
    }
    document.addEventListener('keydown', onKey)
    return () => document.removeEventListener('keydown', onKey)
  }, [loading, onClose])
  // How many times Create was pressed with something missing; 0 keeps the form free of errors until then.
  const [failedAttempts, setFailedAttempts] = useState(0)

  const { title, description, mode, recipeText, extras, quality } = draft
  const hasContent = Boolean(title.trim() || description.trim() || recipeText.trim())
  const qualityCapabilities = runModelCapabilities({ PROCESS: true, VISUALS: extras.VISUALS, NARRATION: extras.NARRATION })

  // Worked out on every render, so an error goes away as soon as its field is filled.
  const missing = createRecipeProblems(draft, chosenFile)
  const problems = failedAttempts > 0 ? missing : []
  const problemOf = (field: CreateRecipeField) => problems.find((problem) => problem.field === field)?.message
  const fieldId = (field: CreateRecipeField) => `${id}-${field}-field`
  const goToField = (field: CreateRecipeField) => {
    const element = document.getElementById(fieldId(field))
    element?.focus({ preventScroll: true })
    element?.scrollIntoView({ block: 'center' })
  }
  const submit = () => {
    if (loading) return
    if (missing.length > 0) {
      setFailedAttempts((count) => count + 1)
      goToField(missing[0].field)
      return
    }
    setFailedAttempts(0)
    onCreate()
  }

  return (
    <div
      className="recipe-modal-backdrop"
      onMouseDown={e => {
        if (e.target === e.currentTarget && !loading) {
          onClose()
        }
      }}
    >
      <div
        className="recipe-modal"
        role="dialog"
        aria-modal="true"
        aria-labelledby={`${id}-title`}
      >
        <div className="recipe-modal-header">
          <div className="min-w-0 flex-1">
            <div className="mb-1 text-[0.7rem] font-bold uppercase tracking-[0.14em] text-[var(--flow-accent)]">
              New recipe
            </div>

            <h2
              id={`${id}-title`}
              className="text-xl font-bold text-[var(--flow-text)]"
            >
              Create a recipe
            </h2>

            <p className="mt-1 text-sm text-[var(--flow-text-muted)]">
              Name it and describe it, and AI writes the steps for you.
            </p>

            {onOpenAssistant && (
              <button type="button" className="create-recipe-chat" onClick={onOpenAssistant} disabled={loading}>
                <span aria-hidden="true">💬</span>
                Ask AI to plan it
              </button>
            )}
          </div>

          <button
            type="button"
            onClick={onClose}
            disabled={loading}
            className="recipe-modal-close"
            aria-label="Close"
          >
            ✕
          </button>
        </div>

        {/* Outside the scrolling form, so it is seen wherever the form is scrolled to. The key replays its shake. */}
        {(problems.length > 0 || error) && (
          <div key={failedAttempts} className="create-recipe-alert" role="alert">
            <span className="create-recipe-alert-icon" aria-hidden="true">⚠️</span>
            {problems.length > 0 ? (
              <span className="create-recipe-alert-text">
                <strong>Add {problems.length === 1 ? 'this' : 'these'} to continue:</strong>
                {problems.map((problem) => (
                  <button key={problem.field} type="button" onClick={() => goToField(problem.field)}>{problem.label}</button>
                ))}
              </span>
            ) : <span className="create-recipe-alert-text">{error}</span>}
          </div>
        )}

        <form
          className="recipe-modal-body"
          onSubmit={e => {
            e.preventDefault()
            submit()
          }}
        >
          {draftRestored && hasContent && (
            <div className="mb-3"><DraftRestoredNote onDiscard={onClearDraft} /></div>
          )}
          <label className="block">
            <div className="mb-1.5 text-xs font-bold text-[var(--flow-text)]">
              Recipe name
            </div>

            <input
              autoFocus
              id={fieldId('title')}
              aria-invalid={problemOf('title') != null || undefined}
              aria-describedby={problemOf('title') ? `${id}-title-error` : undefined}
              value={title}
              onChange={e => onChange({ title: e.target.value })}
              placeholder="e.g. Spaghetti Aglio e Olio"
              className="flow-editor-input"
              maxLength={120}
            />
            {problemOf('title') && <span id={`${id}-title-error`} className="create-recipe-field-error">{problemOf('title')}</span>}
          </label>

          <label className="mt-4 block">
            <div className="mb-1.5 text-xs font-bold text-[var(--flow-text)]">
              Short description
              <span className="ml-1 font-normal text-[var(--flow-text-subtle)]">
                optional
              </span>
            </div>

            <input
              value={description}
              onChange={e => onChange({ description: e.target.value })}
              placeholder="A one-line summary shown on the recipe card"
              className="flow-editor-input"
              maxLength={1000}
            />
          </label>

          <fieldset className="create-recipe-modes mt-4">
            <legend className="mb-1.5 text-xs font-bold text-[var(--flow-text)]">How do you want to start?</legend>
            {MODES.map((option) => (
              <label key={option.value} className={`create-recipe-mode${mode === option.value ? ' is-selected' : ''}`}>
                <input
                  type="radio"
                  name={`${id}-mode`}
                  value={option.value}
                  checked={mode === option.value}
                  onChange={() => {
                    setFailedAttempts(0) // the other way to start asks for other things
                    onChange({ mode: option.value })
                  }}
                />
                <span className="create-recipe-mode-icon" aria-hidden="true">{option.icon}</span>
                <span>
                  <strong>{option.title}</strong>
                  <small>{option.text}</small>
                </span>
              </label>
            ))}
          </fieldset>

          {mode === 'ai' && (
            <>
              <label className="mt-4 block">
                <div className="mb-1.5 text-xs font-bold text-[var(--flow-text)]">
                  Describe the dish and how you cook it
                </div>

                <textarea
                  id={fieldId('recipeText')}
                  aria-invalid={problemOf('recipeText') != null || undefined}
                  aria-describedby={problemOf('recipeText') ? `${id}-recipeText-error` : undefined}
                  value={recipeText}
                  onChange={e => onChange({ recipeText: e.target.value })}
                  placeholder="e.g. Classic garlic pasta for 2: spaghetti, garlic, olive oil, chilli flakes, parsley. Toast the garlic gently, toss with the pasta and some pasta water."
                  rows={4}
                  className="flow-editor-input resize-none"
                />
                {problemOf('recipeText') && <span id={`${id}-recipeText-error`} className="create-recipe-field-error">{problemOf('recipeText')}</span>}
                <span className="mt-1 block text-[0.72rem] text-[var(--flow-text-muted)]">
                  Ingredients, amounts and steps all help. AI starts writing the steps as soon as you press Create.
                </span>
              </label>

              <fieldset className="create-recipe-extras">
                <legend className="mb-1.5 text-xs font-bold text-[var(--flow-text)]">What should AI create?</legend>
                <label className="create-recipe-extra is-checked is-fixed">
                  <input type="checkbox" checked disabled aria-describedby={`${id}-flow-note`} />
                  <span>
                    <strong>Recipe steps</strong>
                    <small id={`${id}-flow-note`}>Always created</small>
                  </span>
                </label>
                {EXTRAS.map((extra) => (
                  <label key={extra.key} className={`create-recipe-extra${extras[extra.key] ? ' is-checked' : ''}`}>
                    <input
                      type="checkbox"
                      checked={extras[extra.key]}
                      disabled={loading}
                      onChange={e => onChange({ extras: { ...extras, [extra.key]: e.target.checked } })}
                    />
                    <span>
                      <strong>{extra.title}</strong>
                      <small>{extra.text}</small>
                    </span>
                  </label>
                ))}
              </fieldset>
              <span className="mt-1 block text-[0.72rem] text-[var(--flow-text-muted)]">
                {extras.VISUALS || extras.NARRATION
                  ? 'You review the steps first. Pictures and narration are made after you approve them.'
                  : 'You can add pictures or narration later from the AI Generate menu.'}
              </span>

              {qualityChoices.data && (
                // Advanced: most people keep their account's quality setting, so it starts closed.
                <details className="create-recipe-quality">
                  <summary className="mb-1.5 cursor-pointer text-xs font-bold text-[var(--flow-text)]">Advanced: AI quality</summary>
                  <RunModelSelects
                    choices={qualityChoices.data}
                    capabilities={qualityCapabilities}
                    value={quality}
                    disabled={loading}
                    onChange={(next) => onChange({ quality: next })}
                    note="Higher quality costs more credits. Account setting is your default from Account Settings."
                  />
                </details>
              )}
            </>
          )}

          {mode === 'import' && (
            <div className="mt-4">
              <div className="mb-1.5 text-xs font-bold text-[var(--flow-text)]">Recipe file</div>
              <input
                type="file"
                id={fieldId('file')}
                aria-invalid={problemOf('file') != null || undefined}
                aria-describedby={problemOf('file') ? `${id}-file-error` : undefined}
                accept=".json,application/json"
                aria-label="Recipe file"
                className="flow-editor-input"
                disabled={loading}
                onChange={e => {
                  const file = e.target.files?.[0]
                  if (file) onChooseFile(file)
                }}
              />
              {problemOf('file') && <span id={`${id}-file-error`} className="create-recipe-field-error">{problemOf('file')}</span>}
              {chosenFile?.error && (
                <div className="recipe-form-error" role="alert">
                  This file can’t be imported: {chosenFile.error}
                </div>
              )}
              {chosenFile && 'steps' in chosenFile && (
                <span className="mt-1 block text-[0.72rem] text-[var(--flow-text-muted)]" role="status">
                  {chosenFile.fileName}: {plural(chosenFile.steps, 'step')} in {plural(chosenFile.processes, 'process', 'processes')}
                  , {plural(chosenFile.images, 'image')} and {plural(chosenFile.audio, 'narration')}.
                  The steps are created as they are, with no AI. Images and narration are copied into your own recipe.
                </span>
              )}
              {!chosenFile && (
                <span className="mt-1 block text-[0.72rem] text-[var(--flow-text-muted)]">
                  Choose a <code>.recipe.json</code> file exported from the recipe editor (Export, or ⋯ → Export recipe).
                </span>
              )}
            </div>
          )}

          {/* Lets Enter in a single-line field submit the form. */}
          <button type="submit" hidden aria-hidden="true" tabIndex={-1} />
        </form>

        <div className="recipe-modal-footer">
          <button
            type="button"
            onClick={onClose}
            disabled={loading}
            className="recipe-secondary-button"
          >
            Cancel
          </button>

          <button
            type="button"
            onClick={submit}
            disabled={loading}
            className="recipe-primary-button"
          >
            {loading
              ? (mode === 'import' ? 'Importing...' : 'Creating...')
              : mode === 'ai'
                ? 'Create with AI'
                : editorUnsupported ? 'Import recipe' : 'Import & open editor'}
            {!loading && <span aria-hidden="true">→</span>}
          </button>
        </div>
      </div>
    </div>
  )
}
