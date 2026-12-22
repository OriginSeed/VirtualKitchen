import { useCallback, useEffect, useMemo, useReducer, useRef, useState, type KeyboardEvent } from 'react'
import { Link } from 'react-router-dom'
import {
  AssistantApi, HealthProfileApi,
  type AssistantMessage, type AssistantScope, type AssistantSuggestion, type HealthProfile, type RecipeDraft,
  type RecipeIdea,
} from '../../../api'
import { errorMessage } from '../../../shared/errors'
import { useDraft } from '../../../shared/drafts/useDraft'
import { INPUT_LIMITS, charCount, nearLimit } from '../../../shared/inputLimits'
import { useApiData } from '../../../shared/hooks/useApiData'
import { useKeyboardInset } from '../../../shared/hooks/useKeyboardInset'
import { useConfirm } from '../../../shared/components/confirm/confirmContext'
import AiCreditBadge from '../../recipe-tool/workflow/components/AiCreditBadge'
import { useRunModelChoices } from '../../recipe-tool/workflow/model/runModels'
import { runQualityOptions } from '../../../shared/format/modelOptions'
import {
  initialThreadState, isAwaitingReply, latestReply, newClientMessageId, threadReducer,
} from '../model/threadState'
import { FOCUS_OPTIONS, STARTER_PROMPTS, profileSummary } from '../model/prompts'
import { draftUse, showIdeaPrompt } from '../model/applyDraft'
import { EMPTY_CREATOR_OPTIONS, preferencesRequest, type CreatorOptionsState } from '../model/creatorOptions'
import ReplyText from './ReplyText'
import SuggestionPicker, { type ApplyTarget } from './SuggestionPicker'
import CreatorOptionsPanel from './CreatorOptionsPanel'
import RecipeIdeaCards from './RecipeIdeaCards'
import RecipeDraftCard from './RecipeDraftCard'
import { useDrawerResize } from './useDrawerResize'
import './assistant.css'

export type AssistantRecipe = {
  id: number
  name: string
  /** 'owner' can apply into a version; 'reader' (someone else's public recipe) can copy & apply. */
  access: 'owner' | 'reader'
}

type AssistantDrawerProps = {
  scope: AssistantScope
  /** The open recipe version (RECIPE scope). */
  recipe?: AssistantRecipe
  onClose: () => void
  /** Runs before each message, e.g. saving the editor so the AI reads the latest steps. */
  beforeSend?: () => Promise<void>
  /** Applies picked suggestions (RECIPE scope); resolves once handed to the editor. */
  onApply?: (args: {
    message: AssistantMessage; picked: AssistantSuggestion[]; note: string; target: ApplyTarget; profile: HealthProfile | null
  }) => Promise<void>
  /** Uses a recipe card (another way to make the recipe) as the recipe's steps (RECIPE scope). */
  onApplyDraft?: (args: { message: AssistantMessage; draft: RecipeDraft; target: ApplyTarget }) => Promise<void>
  /** Phones review applied suggestions on the recipe page. */
  editorUnsupported?: boolean
  /** Another AI edit is already running, so applying waits. */
  applyBusy?: boolean
  /** Opens a recipe the general assistant mentioned. */
  onOpenRecipe?: (recipeId: number) => void
  /** Switches between the kitchen assistant's modes (shown as tabs in the header). */
  tabs?: { active: KitchenAssistantMode; onChange: (mode: KitchenAssistantMode) => void }
  /** CREATE: "Create this recipe" on a draft. RECIPE: "Create as new recipe" on a different dish. */
  onStartCreate?: (draft: RecipeDraft) => void
}

/** The kitchen assistant's two modes: planning a new recipe, or asking about existing ones. */
export type KitchenAssistantMode = 'CREATE' | 'GLOBAL'

const MODE_LABELS: Record<KitchenAssistantMode, string> = { CREATE: '🍳 Create a recipe', GLOBAL: '📚 Ask about recipes' }

const REFINE_PLACEHOLDER = 'What should change? e.g. less spicy, no onion, make it for 6, use an air fryer'

/**
 * The recipe assistant chat. In a recipe it answers questions about that recipe and proposes improvements the user
 * can pick and apply; from the recipe lists it answers over every recipe the user can open and links the ones it
 * recommends. The thread is saved on the server (latest 30 messages); "New chat" clears it.
 */
export default function AssistantDrawer({
  scope, recipe, onClose, beforeSend, onApply, onApplyDraft, editorUnsupported = false, applyBusy = false, onOpenRecipe, tabs,
  onStartCreate,
}: AssistantDrawerProps) {
  const recipeId = scope === 'RECIPE' ? recipe?.id ?? null : null
  const creating = scope === 'CREATE'
  const [state, dispatch] = useReducer(threadReducer, initialThreadState)
  const draftKey = recipeId != null ? `recipe.${recipeId}.assistant` : creating ? 'assistant.create' : 'assistant.global'
  const { value: text, setValue: setText, clear: clearText } = useDraft(draftKey, '')
  const [focus, setFocus] = useState<string[]>([])
  // The recipe creator's options stay set for the whole chat (and survive closing the drawer).
  const creatorOptions = useDraft<CreatorOptionsState>(creating ? 'assistant.create.options' : null, EMPTY_CREATOR_OPTIONS)
  const options = useMemo(() => ({ ...EMPTY_CREATOR_OPTIONS, ...creatorOptions.value }), [creatorOptions.value])
  const [refining, setRefining] = useState(false)
  const [quality, setQuality] = useState('')
  const [applying, setApplying] = useState(false)
  const profile = useApiData('health-profile', () => HealthProfileApi.get())
  const choices = useRunModelChoices().data
  const confirm = useConfirm()
  const listRef = useRef<HTMLDivElement>(null)
  const inputRef = useRef<HTMLTextAreaElement>(null)
  const awaiting = isAwaitingReply(state)

  // `isCurrent` says whether this chat is still the one showing: a thread that arrives after the user switched to
  // the other mode's chat is ignored.
  const load = useCallback((isCurrent: () => boolean = () => true) => {
    dispatch({ type: 'loading' })
    AssistantApi.getThread(scope, recipeId)
      .then((thread) => { if (isCurrent()) dispatch({ type: 'loaded', thread }) })
      .catch((error) => {
        if (isCurrent()) dispatch({ type: 'loadFailed', error: errorMessage(error, 'Unable to load the conversation') })
      })
  }, [scope, recipeId])

  useEffect(() => {
    let current = true
    load(() => current)
    return () => { current = false }
  }, [load])

  // Switching chat (the kitchen assistant's mode tabs) keeps the panel open; per-message choices start fresh.
  const [shownChat, setShownChat] = useState(draftKey)
  if (shownChat !== draftKey) {
    setShownChat(draftKey)
    setFocus([])
    setRefining(false)
  }
  // The message box is disabled while a chat loads, so it takes focus once that chat is ready.
  const chatReady = state.status === 'ready'
  useEffect(() => { if (chatReady) inputRef.current?.focus() }, [draftKey, chatReady])

  useEffect(() => {
    const list = listRef.current
    if (list) list.scrollTop = list.scrollHeight
  }, [state.messages.length, state.outgoing])

  useEffect(() => {
    const onKey = (event: globalThis.KeyboardEvent) => { if (event.key === 'Escape') onClose() }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onClose])

  const send = useCallback(async (messageText: string, messageFocus: string[]) => {
    const trimmed = messageText.trim()
    if (!trimmed || awaiting) return
    const clientId = newClientMessageId()
    dispatch({ type: 'sending', message: { clientId, text: trimmed, focus: messageFocus } })
    try {
      if (beforeSend) await beforeSend().catch(() => undefined)
      const exchange = await AssistantApi.send({
        scope, recipeId, text: trimmed, focus: messageFocus, clientMessageId: clientId,
        preferences: creating ? preferencesRequest(options) : undefined,
        modelKeys: quality ? { TEXT_TO_TEXT: quality } : undefined,
      })
      dispatch({ type: 'replied', exchange })
      setRefining(false)
    } catch (error) {
      dispatch({ type: 'sendFailed', error: errorMessage(error, 'The assistant could not answer right now') })
    }
  }, [awaiting, beforeSend, scope, recipeId, quality, creating, options])

  const develop = (idea: RecipeIdea, message: AssistantMessage) =>
    void send(showIdeaPrompt(idea.title, creating || Boolean(message.differentDish)), [])

  const refine = (draft: RecipeDraft) => {
    setRefining(true)
    // In a recipe's chat a bare "less spicy" would be about the open recipe, so the message names the card.
    if (!creating && !text.trim()) setText(`Change “${draft.title}”: `)
    inputRef.current?.focus()
  }

  const submit = () => {
    if (!text.trim() || awaiting) return
    const sending = text
    clearText()
    setFocus([])
    void send(sending, focus)
  }

  const onInputKey = (event: KeyboardEvent<HTMLTextAreaElement>) => {
    if (event.key === 'Enter' && !event.shiftKey && !event.nativeEvent.isComposing) {
      event.preventDefault()
      submit()
    }
  }

  const newChat = async () => {
    if (state.messages.length > 0) {
      const ok = await confirm({
        eyebrow: 'New chat',
        title: 'Start a new chat?',
        message: 'This conversation will be cleared. Recipe versions you created from it stay as they are.',
        confirmLabel: 'Clear and start over',
        tone: 'default',
      })
      if (!ok) return
    }
    try {
      await AssistantApi.clearThread(scope, recipeId)
      dispatch({ type: 'cleared' })
    } catch (error) {
      dispatch({ type: 'loadFailed', error: errorMessage(error, 'Unable to clear the conversation') })
    }
  }

  const apply = async (message: AssistantMessage, picked: AssistantSuggestion[], note: string, target: ApplyTarget) => {
    if (!onApply) return
    setApplying(true)
    try {
      await onApply({ message, picked, note, target, profile: profile.data })
    } finally {
      setApplying(false)
    }
  }

  const applyDraft = async (message: AssistantMessage, draft: RecipeDraft, target: ApplyTarget) => {
    if (!onApplyDraft) return
    setApplying(true)
    try {
      await onApplyDraft({ message, draft, target })
    } finally {
      setApplying(false)
    }
  }

  /** What the message's recipe card offers: in a recipe's chat apply it, or (another dish) create a new recipe. */
  const draftCardActions = (message: AssistantMessage) => {
    if (scope !== 'RECIPE' || !recipe) return { onCreate: onStartCreate }
    if (draftUse(message, recipe.access) === 'NEW_RECIPE') return { onCreate: onStartCreate, createLabel: 'Create as new recipe' }
    const { applied } = message
    return {
      apply: onApplyDraft
        ? { access: recipe.access, onApply: (draft: RecipeDraft, target: ApplyTarget) => void applyDraft(message, draft, target) }
        : undefined,
      appliedNote: applied ? `Applied${applied.versionNumber != null ? ` as version ${applied.versionNumber}` : ''}` : null,
    }
  }

  const summary = profileSummary(profile.data)
  const reply = latestReply(state)
  const latestDraftId = [...state.messages].reverse().find((m) => m.draft)?.id ?? null
  // Phones: lift the panel's bottom above the on-screen keyboard so the message box stays visible (iOS).
  const keyboardInset = useKeyboardInset()
  // Desktop: drag the left edge to widen the panel (never narrower than the default).
  const resize = useDrawerResize()
  const title = scope === 'RECIPE' ? recipe?.name ?? 'This recipe' : creating ? 'Plan a new recipe' : 'All recipes'
  const qualityOptions = choices
    ? runQualityOptions(choices.tiers, 'TEXT_TO_TEXT', choices.effectiveLevels.TEXT_TO_TEXT)
    : null

  return (
    <aside
      className={`assistant-drawer${resize.dragging ? ' is-resizing' : ''}`}
      role="dialog"
      aria-modal="false"
      aria-label={tabs ? 'AI assistant' : 'AI assistant for this recipe'}
      style={{
        ...(keyboardInset > 0 ? { bottom: keyboardInset } : {}),
        ...(resize.width != null ? { width: resize.width } : {}),
      }}
    >
      {resize.handleProps && <div className="assistant-resize-handle" {...resize.handleProps} />}
      <div className="assistant-header">
        <div style={{ minWidth: 0 }}>
          <div className="assistant-eyebrow">{tabs ? '✨ AI assistant' : '💬 AI assistant · this recipe'}</div>
          <h2 className="assistant-title" title={title}>{title}</h2>
        </div>
        <div className="assistant-header-actions">
          <AiCreditBadge refreshSignal={state.messages.length} />
          <button type="button" className="assistant-icon-button" onClick={() => void newChat()}
            disabled={awaiting || state.status === 'loading'} title="Start a new chat">
            ＋ New
          </button>
          <button type="button" className="assistant-icon-button" onClick={onClose} aria-label="Close the assistant" title="Close (Esc)">
            ✕
          </button>
        </div>
      </div>

      {tabs && (
        <div className="assistant-tabs" role="tablist" aria-label="Assistant mode">
          {(Object.keys(MODE_LABELS) as KitchenAssistantMode[]).map((mode) => (
            <button key={mode} type="button" role="tab" aria-selected={tabs.active === mode}
              className={`assistant-tab${tabs.active === mode ? ' is-active' : ''}`}
              disabled={awaiting} onClick={() => tabs.onChange(mode)}>
              {MODE_LABELS[mode]}
            </button>
          ))}
        </div>
      )}

      <div className="assistant-profile">
        <span aria-hidden>🩺</span>
        <span className="assistant-profile-text" title={summary ?? undefined}>
          {summary ? `Using your profile: ${summary}` : profile.data?.useInAi === false
            ? 'Your health profile is switched off for AI.'
            : 'Add diet & health details for answers that fit you.'}
        </span>
        <Link to="/kitchen/settings#diet-health" onClick={onClose}>{summary ? 'Edit' : 'Set up'}</Link>
      </div>

      <div className="assistant-messages" ref={listRef} aria-live="polite">
        {state.status === 'loading' && <div className="assistant-empty" role="status">Loading the conversation…</div>}
        {state.status === 'error' && (
          <div className="assistant-empty" role="alert">
            <div>{state.loadError}</div>
            <button type="button" className="vk-btn vk-btn-secondary" style={{ marginTop: 10 }} onClick={() => load()}>Try again</button>
          </div>
        )}
        {state.status === 'ready' && state.messages.length === 0 && !state.outgoing && (
          <div className="assistant-empty">
            <div className="assistant-empty-icon" aria-hidden>{creating ? '👩‍🍳' : '🥗'}</div>
            <div>
              {scope === 'RECIPE'
                ? 'Ask anything about this recipe, how to make it healthier for you, or other ways to cook it.'
                : creating
                  ? 'Tell me what you feel like cooking — a dish and a style, a mood, or what’s in your kitchen. I’ll suggest ideas or write the full process, and we can refine it together until it’s just right.'
                  : 'Ask about your recipes and the public ones: healthy picks, high-protein ideas, meal plans…'}
            </div>
            <div className="assistant-starters">
              {STARTER_PROMPTS[scope].map((prompt) => (
                <button key={prompt} type="button" className="assistant-chip" onClick={() => void send(prompt, [])}>{prompt}</button>
              ))}
            </div>
          </div>
        )}

        {state.messages.map((message) => (message.role === 'USER' ? (
          <div key={message.id} className="assistant-bubble is-user">
            {message.text}
            {message.context.length > 0 && (
              <div className="assistant-focus-tags">{message.context.map((f) => <span key={f} className="assistant-focus-tag">{f}</span>)}</div>
            )}
          </div>
        ) : (
          <div key={message.id} className={`assistant-bubble is-assistant${message.offTopic ? ' is-off-topic' : ''}`}>
            {message.offTopic && <div className="assistant-off-topic-label" aria-hidden>🍳 Recipes only</div>}
            {message.differentDish && (
              <div className="assistant-different-dish" role="note">
                <strong>⚠ A different dish.</strong> This isn’t {recipe ? `“${recipe.name}”` : 'the open recipe'}, so it can’t be
                applied here. You can create it as a new recipe.
              </div>
            )}
            <ReplyText text={message.text} />
            {message.ideas && message.ideas.length > 0 && (
              <RecipeIdeaCards ideas={message.ideas} onDevelop={(idea) => develop(idea, message)} onOpenRecipe={onOpenRecipe}
                developLabel={creating ? undefined : message.differentDish ? 'Show recipe' : 'Show this way'} disabled={awaiting} />
            )}
            {message.draft && (
              <RecipeDraftCard draft={message.draft} latest={message.id === latestDraftId} have={options.haveIngredients}
                onRefine={() => message.draft && refine(message.draft)} {...draftCardActions(message)}
                disabled={awaiting || applying || applyBusy} />
            )}
            {message.recipeRefs.length > 0 && (
              <div className="assistant-refs">
                {message.recipeRefs.map((ref) => (
                  <button key={ref.recipeId} type="button" className="assistant-ref" onClick={() => onOpenRecipe?.(ref.recipeId)}>
                    <span aria-hidden>🍽️</span>
                    <span style={{ minWidth: 0 }}>
                      <span className="assistant-ref-name" style={{ display: 'block' }}>{ref.name}</span>
                      {ref.reason && <span className="assistant-ref-reason">{ref.reason}</span>}
                    </span>
                    <span className="assistant-ref-owner">{ref.mine ? 'Mine' : 'Public'}</span>
                  </button>
                ))}
              </div>
            )}
            {message.suggestions.length > 0 && (
              <SuggestionPicker
                message={message}
                canApply={onApply && recipe ? recipe.access : null}
                busy={applying || applyBusy}
                editorUnsupported={editorUnsupported}
                onApply={(picked, note, target) => void apply(message, picked, note, target)}
              />
            )}
          </div>
        )))}

        {state.outgoing && (
          <>
            <div className={`assistant-bubble is-user${state.outgoing.error ? ' is-failed' : ''}`}>{state.outgoing.text}</div>
            {state.outgoing.error ? (
              <div className="assistant-error-row" role="alert">
                <span>{state.outgoing.error}</span>
                <button type="button" onClick={() => {
                  const failed = state.outgoing
                  if (failed) void send(failed.text, failed.focus)
                }}>Retry</button>
                <button type="button" onClick={() => {
                  if (state.outgoing) setText(state.outgoing.text)
                  dispatch({ type: 'dismissFailed' })
                }}>Edit</button>
              </div>
            ) : (
              <div className="assistant-typing" role="status" aria-label="The assistant is writing">
                <span /><span /><span />
              </div>
            )}
          </>
        )}

        {!awaiting && !state.outgoing && reply && reply.followUps.length > 0 && (
          <div className="assistant-followups">
            {reply.followUps.map((followUp) => (
              <button key={followUp} type="button" className="assistant-chip" onClick={() => void send(followUp, [])}>{followUp}</button>
            ))}
          </div>
        )}
      </div>

      <div className="assistant-composer">
        {creating ? (
          <CreatorOptionsPanel options={options} onChange={creatorOptions.setValue} onClear={creatorOptions.clear} disabled={awaiting} />
        ) : (
        <div className="assistant-focus-row" role="group" aria-label="Focus for this message">
          {FOCUS_OPTIONS.map((option) => {
            const on = focus.includes(option)
            return (
              <button key={option} type="button" className={`assistant-chip${on ? ' is-on' : ''}`} aria-pressed={on}
                onClick={() => setFocus((current) => (on ? current.filter((f) => f !== option) : [...current, option]))}>
                {option}
              </button>
            )
          })}
        </div>
        )}
        <div className="assistant-input-row">
          <textarea
            ref={inputRef}
            className="assistant-input"
            rows={2}
            value={text}
            maxLength={INPUT_LIMITS.chatMessage}
            onChange={(event) => setText(event.target.value)}
            onKeyDown={onInputKey}
            placeholder={refining ? REFINE_PLACEHOLDER : scope === 'RECIPE' ? 'e.g. I have high blood pressure, what should I change?'
              : creating ? 'e.g. Paneer butter masala, restaurant style, mild — I have paneer, tomatoes, cream'
                : 'e.g. Suggest a high-protein vegetarian dinner'}
            aria-label="Message to the recipe assistant"
            disabled={state.status !== 'ready'}
          />
          <button type="button" className="vk-btn vk-btn-primary" onClick={submit} disabled={!text.trim() || awaiting || state.status !== 'ready'}>
            Send
          </button>
        </div>
        <div className="assistant-footer">
          <span>AI suggestions aren’t medical advice.{nearLimit(text.length, INPUT_LIMITS.chatMessage) ? ` ${charCount(text.length, INPUT_LIMITS.chatMessage)}` : ''}</span>
          {qualityOptions && (
            <select value={quality} onChange={(event) => setQuality(event.target.value)} aria-label="AI quality for this chat"
              title="AI quality for this chat">
              {qualityOptions.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}
            </select>
          )}
        </div>
      </div>
    </aside>
  )
}
