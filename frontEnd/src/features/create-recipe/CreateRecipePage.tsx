import { useEffect, useId, useRef, useState } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import type { RecipeDraft } from '../../api'
import { RecipeAiWorkflowApi } from '../../api/recipeAiWorkflowApi'
import { loadIngredientCatalog } from '../../shared/catalog/ingredientCatalog'
import ActionMenu, { type ActionMenuItem } from '../../shared/components/ActionMenu'
import CharCounter from '../../shared/components/CharCounter'
import { useConfirm } from '../../shared/components/confirm/confirmContext'
import { useNotifications } from '../../shared/components/notifications/notificationContext'
import { useDraft } from '../../shared/drafts/useDraft'
import { errorMessage } from '../../shared/errors'
import { plural } from '../../shared/format/number'
import { useApiData } from '../../shared/hooks/useApiData'
import { INPUT_LIMITS } from '../../shared/inputLimits'
import { accountPath } from '../../shared/navigation/accountPaths'
import AssistantDrawer, { type AssistantPrefill } from '../assistant/components/AssistantDrawer'
import {
  formatCreditRange, parseRecipeFile, recipeToolPath, summarizeRecipeFile, useAiCredit, type RecipeFile,
} from '../recipe-tool'
import type { CreateRecipeLocationState } from './createRecipePath'
import CreatingCard from './CreatingCard'
import { createChatPrompt, promptToOffer } from './model/createChat'
import {
  COOKING_TEXT_LIMIT, createRecipeProblems, EMPTY_CREATE_RECIPE_DRAFT, hasRecipeContent, normalizeCreateRecipeDraft,
  type CreateRecipeDraft, type CreateRecipeField,
} from './model/createRecipeDraft'
import { draftFromAi } from './model/draftFromAi'
import { OWN_CREATE_DRAFT, useOwnCreateDraft } from './ownCreateDraft'
import { forgetCreateRecipeDrafts, useCreateRecipe } from './useCreateRecipe'
import '../../styles/flow-ui.css'
import './createRecipe.css'

/** The recipe file chosen for an import: what it holds, or why it can't be used. */
type ChosenFile =
  | { fileName: string; error: string; doc: null }
  /** `requestId`: tried again after a failure, the same file makes one recipe. */
  | { fileName: string; error?: undefined; doc: RecipeFile; requestId: string }

/** An open chat: its conversation and the question offered in it. */
type OpenChat = { id: string; prefill?: AssistantPrefill; notice: string | null }

const describeFile = (doc: RecipeFile) => {
  const { steps, images, audio } = summarizeRecipeFile(doc)
  return [plural(steps, 'step'), images > 0 && plural(images, 'picture'), audio > 0 && plural(audio, 'narration')]
    .filter(Boolean).join(', ')
}

const WRITE_FIRST_NOTICE = 'First the recipe needs its cooking steps. Send this question, then tap “Use this recipe”.'

/**
 * Create a recipe: a name, a description and how it is cooked, typed or filled in from the AI chat. "Create recipe"
 * waits here until the recipe is saved and the AI has started, then opens the recipe once.
 */
export default function CreateRecipePage({ kitchenId }: { kitchenId: number }) {
  return useOwnCreateDraft() ? <CreateRecipeForm kitchenId={kitchenId} /> : null
}

function CreateRecipeForm({ kitchenId }: { kitchenId: number }) {
  const id = useId()
  const navigate = useNavigate()
  const location = useLocation()
  const confirm = useConfirm()
  const { notifyInfo, notifySuccess } = useNotifications()
  // What another page handed over (a recipe from its chat, or a question to ask). Read once, then dropped from the
  // history entry so a reload doesn't repeat it.
  const [handedOver] = useState(() => (location.state ?? {}) as CreateRecipeLocationState)

  const saved = useDraft<CreateRecipeDraft>(OWN_CREATE_DRAFT, EMPTY_CREATE_RECIPE_DRAFT)
  const draft = normalizeCreateRecipeDraft(saved.value)
  const [file, setFile] = useState<ChosenFile | null>(null)
  const [fileError, setFileError] = useState<string | null>(null)
  const fileInput = useRef<HTMLInputElement>(null)

  const [chat, setChat] = useState<OpenChat | null>(() => (handedOver.ask
    ? { id: crypto.randomUUID(), prefill: { text: handedOver.ask, token: 1 }, notice: null }
    : null))
  // Fields just filled in by AI light up briefly, and what they held before can be brought back until the next edit.
  const [filled, setFilled] = useState<{ count: number; before: CreateRecipeDraft } | null>(() => (handedOver.replacedDraft
    ? { count: 1, before: normalizeCreateRecipeDraft(handedOver.replacedDraft) }
    : null))
  // How many times Create was pressed with something missing; 0 keeps the form free of errors until then.
  const [failedAttempts, setFailedAttempts] = useState(0)

  const estimate = useApiData('new-recipe-estimate', () => RecipeAiWorkflowApi.estimateNewRecipe()).data
  const credits = useAiCredit()?.credit.availableBalance ?? null

  const { phase, error, clearError, createWithAi, createFromFile } = useCreateRecipe({
    // Only what the attempt learned: this page may have been opened, and typed in, since it began.
    onProgress: ({ requestId, recipeId, savedText }) =>
      saved.setValue((current) => ({ ...normalizeCreateRecipeDraft(current), requestId, recipeId, savedText })),
    onDone: (recipeId, note) => {
      if (file) {
        if (note) notifyInfo(`Recipe imported. ${note}`)
        else notifySuccess('Recipe imported.')
      }
      navigate(recipeToolPath(recipeId, 'process'), {
        replace: true,
        state: { recipeName: draft.title.trim(), recipeDescription: draft.description.trim() },
      })
    },
  })
  const creating = phase !== null

  useEffect(() => {
    if (window.history.state?.usr) navigate(location.pathname, { replace: true, state: null })
    // A question from another page starts a conversation of its own.
    if (chat) saved.setValue((current) => ({ ...normalizeCreateRecipeDraft(current), chat: { id: chat.id, prompt: '' } }))
    // The recipe page needs the ingredient catalog; loading it now makes opening the new recipe quicker.
    loadIngredientCatalog().catch(() => undefined)
    // eslint-disable-next-line react-hooks/exhaustive-deps -- once, when the page opens
  }, [])

  const change = (update: Partial<CreateRecipeDraft>) => {
    setFilled(null)
    clearError()
    saved.setValue((current) => ({ ...normalizeCreateRecipeDraft(current), ...update }))
  }

  // Worked out on every render, so an error goes away as soon as its field is filled.
  const missing = createRecipeProblems(draft, file)
  const problems = failedAttempts > 0 ? missing : []
  const problemOf = (field: CreateRecipeField) => problems.find((problem) => problem.field === field)?.message
  const fieldId = (field: CreateRecipeField) => `${id}-${field}`
  const goToField = (field: CreateRecipeField) => {
    const element = document.getElementById(fieldId(field))
    element?.focus({ preventScroll: true })
    element?.scrollIntoView({ block: 'center' })
  }

  const openChat = (notice: string | null = null) => {
    const offer = promptToOffer(draft)
    const chatId = draft.chat.id ?? crypto.randomUUID()
    setChat((current) => ({
      id: chatId,
      notice,
      prefill: offer === null ? undefined : {
        text: offer,
        previous: current?.prefill?.text ?? draft.chat.prompt,
        token: (current?.prefill?.token ?? 0) + 1,
      },
    }))
    if (offer !== null || !draft.chat.id) {
      saved.setValue((current) => {
        const now = normalizeCreateRecipeDraft(current)
        return { ...now, chat: { id: chatId, prompt: createChatPrompt(now) } }
      })
    }
  }

  const fillFromAi = (recipe: RecipeDraft) => {
    setChat(null)
    clearError()
    setFile(null)
    setFailedAttempts(0)
    setFilled((current) => ({ count: (current?.count ?? 0) + 1, before: draft }))
    saved.setValue((current) => draftFromAi(normalizeCreateRecipeDraft(current), recipe))
  }

  const undoFill = () => {
    if (!filled) return
    const { before } = filled
    // A conversation started since then is about this recipe, so it stays with the form.
    saved.setValue({ ...before, chat: draft.chat.id ? draft.chat : before.chat })
    setFilled(null)
  }

  const submit = () => {
    if (creating) return
    if (missing.length === 0) {
      setFailedAttempts(0)
      setChat(null)
      void (file?.doc ? createFromFile(file.doc, file.requestId, draft) : createWithAi(draft))
      return
    }
    // Only the cooking steps are missing: AI can write them, so offer that instead of an error.
    if (missing.length === 1 && missing[0].field === 'recipeText') {
      openChat(WRITE_FIRST_NOTICE)
      return
    }
    setFailedAttempts((count) => count + 1)
    goToField(missing[0].field)
  }

  const chooseFile = async (chosen: File) => {
    setFileError(null)
    clearError()
    setFailedAttempts(0)
    if (chosen.size > INPUT_LIMITS.importFileBytes) {
      setFileError(`That file is too large to import (the limit is ${INPUT_LIMITS.importFileBytes / (1024 * 1024)} MB).`)
      return
    }
    try {
      const doc = parseRecipeFile(await chosen.text(), chosen.name)
      setChat(null)
      setFile({ fileName: chosen.name, doc, requestId: crypto.randomUUID() })
      saved.setValue((current) => {
        const now = normalizeCreateRecipeDraft(current)
        return {
          ...now,
          title: now.title.trim() ? now.title : (doc.name ?? ''),
          description: now.description.trim() ? now.description : (doc.description ?? ''),
        }
      })
    } catch (caught) {
      // The parser's message starts with the file's name, which is already shown.
      setFile({ fileName: chosen.name, doc: null, error: errorMessage(caught, 'it could not be read').replace(`${chosen.name}: `, '') })
    }
  }

  const clearForm = async () => {
    const ok = await confirm({
      eyebrow: 'Create a recipe',
      title: 'Clear this form?',
      message: draft.recipeId != null
        ? 'What you typed here will be removed. The recipe that was already saved stays in your recipes.'
        : 'What you typed here will be removed.',
      confirmLabel: 'Clear',
      tone: 'default',
    })
    if (!ok) return
    setChat(null)
    setFile(null)
    setFileError(null)
    setFilled(null)
    setFailedAttempts(0)
    clearError()
    forgetCreateRecipeDrafts(draft.chat.id)
    saved.clear()
  }

  const goBack = () => {
    const index = (window.history.state as { idx?: number } | null)?.idx ?? 0
    if (index > 0) navigate(-1)
    else navigate('/kitchen/recipes')
  }

  const hasContent = hasRecipeContent(draft)
  const menu: ActionMenuItem[] = [
    { label: 'Import from a file', onSelect: () => fileInput.current?.click() },
    ...(hasContent || file ? [{ label: 'Clear the form', onSelect: () => void clearForm(), danger: true }] : []),
  ]
  const needed = !file && estimate ? formatCreditRange(estimate.minCredits, estimate.maxCredits) : null
  const short = !file && estimate != null && credits != null && credits < estimate.minCredits
  const createButton = (className: string) => (
    <button type="button" className={`vk-btn vk-btn-primary ${className}`} onClick={submit} disabled={creating}>
      {creating ? 'Creating…' : file ? 'Import recipe' : 'Create recipe'}
    </button>
  )
  const filledClass = filled ? ' is-filled' : ''
  const loadError = error ?? fileError

  return (
    <div className="create-page">
      <div className="create-main">
        <header className="create-header">
          <button type="button" className="create-back" onClick={goBack} aria-label="Back" title="Back">←</button>
          <div className="create-heading">
            <h1>Create a recipe</h1>
            <span className="create-saved" role="status">{hasContent && !creating ? 'Draft saved on this device' : ''}</span>
          </div>
          {needed && <span className="create-cost" title="AI writes the steps, then makes pictures and voice">⚡ {needed}</span>}
          {!creating && <ActionMenu items={menu} label="More options for this recipe" />}
          {createButton('create-header-button')}
        </header>

        {/* Outside the scrolling form, so it is seen wherever the form is scrolled to. The key replays its shake. */}
        {(problems.length > 0 || loadError) && (
          <div key={failedAttempts} className="create-recipe-alert" role="alert">
            <span className="create-recipe-alert-icon" aria-hidden="true">⚠️</span>
            {problems.length > 0 ? (
              <span className="create-recipe-alert-text">
                <strong>Add {problems.length === 1 ? 'this' : 'these'} to continue:</strong>
                {problems.map((problem) => (
                  <button key={problem.field} type="button" onClick={() => goToField(problem.field)}>{problem.label}</button>
                ))}
              </span>
            ) : (
              <span className="create-recipe-alert-text">
                {loadError}
                {error && draft.recipeId != null && ' Your recipe is saved; press Create recipe to try again.'}
              </span>
            )}
          </div>
        )}
        {filled && !creating && (
          <div className="create-filled" role="status">
            <span>✓ Filled in from your chat. Change anything, then create it.</span>
            {hasRecipeContent(filled.before) && <button type="button" onClick={undoFill}>Undo</button>}
          </div>
        )}

        <div className="create-scroll">
          {phase && <CreatingCard phase={phase} title={draft.title.trim()} />}
          <form className="create-form" hidden={creating} onSubmit={(event) => { event.preventDefault(); submit() }}>
            <div className="create-field">
              <label htmlFor={fieldId('title')}>Recipe name</label>
              <input
                key={`title-${filled?.count ?? 0}`}
                id={fieldId('title')}
                className={`flow-editor-input create-name${filledClass}`}
                value={draft.title}
                onChange={(event) => change({ title: event.target.value })}
                placeholder="e.g. Paneer butter masala"
                maxLength={120}
                aria-invalid={problemOf('title') != null || undefined}
                aria-describedby={problemOf('title') ? `${id}-title-error` : undefined}
              />
              {problemOf('title') && <span id={`${id}-title-error`} className="create-recipe-field-error">{problemOf('title')}</span>}
            </div>

            <div className="create-field">
              <label htmlFor={`${id}-description`}>Short description <small>optional</small></label>
              <input
                key={`description-${filled?.count ?? 0}`}
                id={`${id}-description`}
                className={`flow-editor-input${filledClass}`}
                value={draft.description}
                onChange={(event) => change({ description: event.target.value })}
                placeholder="e.g. Mild and creamy, for 4 people"
                maxLength={1000}
              />
            </div>

            {file ? (
              <div className="create-field">
                <span className="create-label">Recipe file</span>
                <div id={fieldId('file')} tabIndex={-1} className={`create-file${file.error ? ' is-bad' : ''}`}>
                  <div>
                    <strong>{file.fileName}</strong>
                    <span>
                      {file.doc
                        ? `${describeFile(file.doc)}. Added as they are, without AI or credits.`
                        : `This file can’t be imported: ${file.error}`}
                    </span>
                  </div>
                  <button type="button" className="vk-btn vk-btn-secondary vk-btn-sm" onClick={() => fileInput.current?.click()}>Change</button>
                  <button type="button" className="vk-btn vk-btn-ghost vk-btn-sm" onClick={() => setFile(null)}>Remove</button>
                </div>
              </div>
            ) : (
              <div className="create-field">
                <div className="create-label-row">
                  <label htmlFor={fieldId('recipeText')}>How you cook it</label>
                  <button type="button" className="create-ask" onClick={() => (chat ? setChat(null) : openChat())} aria-pressed={chat != null}>
                    ✨ Ask AI to write it
                  </button>
                </div>
                <textarea
                  key={`recipeText-${filled?.count ?? 0}`}
                  id={fieldId('recipeText')}
                  className={`flow-editor-input create-cooking${filledClass}`}
                  value={draft.recipeText}
                  onChange={(event) => change({ recipeText: event.target.value })}
                  placeholder={'Type or paste the ingredients and steps in your own words.\n\nNot sure? Ask AI to write it for you, then change anything you like.'}
                  maxLength={COOKING_TEXT_LIMIT}
                  aria-invalid={problemOf('recipeText') != null || undefined}
                  aria-describedby={problemOf('recipeText') ? `${id}-recipeText-error` : `${id}-next`}
                />
                <CharCounter length={draft.recipeText.length} max={COOKING_TEXT_LIMIT} />
                {problemOf('recipeText') && <span id={`${id}-recipeText-error`} className="create-recipe-field-error">{problemOf('recipeText')}</span>}
              </div>
            )}

            {!file && (
              <p id={`${id}-next`} className="create-next">
                Next, AI turns this into clear steps. You check them, then it adds a picture and voice to each one.
              </p>
            )}
            {short && (
              <p className="create-short">
                You have {plural(credits, 'credit')} and this needs {needed}. The pictures or voice may be simpler, or wait until you add credits.{' '}
                <button type="button" onClick={() => navigate(accountPath('credits'))}>Get credits</button>
              </p>
            )}
            {/* Lets Enter in a single-line field submit the form. */}
            <button type="submit" hidden aria-hidden="true" tabIndex={-1} />
          </form>
        </div>

        <div className="create-bottom-bar">
          {needed && <span className="create-cost">⚡ {needed}</span>}
          {createButton('create-bottom-button')}
        </div>
      </div>

      <input
        ref={fileInput}
        type="file"
        hidden
        accept=".json,application/json"
        aria-label="Recipe file"
        onChange={(event) => {
          const chosen = event.target.files?.[0]
          event.target.value = '' // so the same file can be picked again
          if (chosen) void chooseFile(chosen)
        }}
      />

      {chat && !creating && (
        <AssistantDrawer
          scope="CREATE"
          docked
          prefill={chat.prefill}
          conversationId={chat.id}
          notice={chat.notice}
          onStartCreate={fillFromAi}
          onOpenRecipe={(recipeId) => navigate(recipeToolPath(recipeId, 'process'))}
          kitchenId={kitchenId}
          onClose={() => setChat(null)}
        />
      )}
    </div>
  )
}
