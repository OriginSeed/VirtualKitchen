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
import { useOnReturn } from '../../../shared/hooks/useOnReturn'
import { isTouchScreen } from '../../../shared/hooks/useViewport'
import { useConfirm } from '../../../shared/components/confirm/confirmContext'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import AiCreditBadge from '../../recipe-tool/workflow/components/AiCreditBadge'
import { creditsChanged } from '../../../shared/credits/creditSignal'
import { accountPath } from '../../../shared/navigation/accountPaths'
import {
  initialThreadState, isAwaitingReply, latestReply, newClientMessageId, threadReducer,
} from '../model/threadState'
import { createChatDraftKey, CREATE_CHAT_OPTIONS_KEY } from '../model/createChatDrafts'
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
  /** Another AI edit is already running, so applying waits. */
  applyBusy?: boolean
  /** Opens a recipe the assistant mentioned. */
  onOpenRecipe?: (recipeId: number) => void
  /** CREATE: "Use this recipe" on a draft. RECIPE: "Create as new recipe" on a different dish. */
  onStartCreate?: (draft: RecipeDraft) => void
  /** Text for the message box, ready to send or change. It never replaces what the user typed; a new token offers again. */
  prefill?: AssistantPrefill
  /** CREATE: the conversation about the recipe being written; each new recipe has its own. */
  conversationId?: string
  /** Sits beside the page's content on wide screens instead of over it. */
  docked?: boolean
  /** CREATE: the user's kitchen, so the chat can be given what is in its pantry. */
  kitchenId?: number
  /** What to do here, above the conversation (e.g. when the page opened the chat itself). */
  notice?: string | null
}

export type AssistantPrefill = {
  text: string
  /** The question offered before: still untouched in the box, it gives way to `text`. */
  previous?: string
  token: number
}

const REFINE_PLACEHOLDER = 'What should change? e.g. less spicy, no onion'

/**
 * The recipe assistant chat. In a recipe it answers questions about that recipe and proposes improvements the user
 * can pick and apply; on the Create page it writes a recipe for the form. The thread is saved on the server (latest 30 messages); "New chat" clears it.
 */
export default function AssistantDrawer({
  scope, recipe, onClose, beforeSend, onApply, onApplyDraft, applyBusy = false, onOpenRecipe,
  onStartCreate, prefill, conversationId, docked = false, notice = null,
  kitchenId,
}: AssistantDrawerProps) {
  const recipeId = scope === 'RECIPE' ? recipe?.id ?? null : null
  const creating = scope === 'CREATE'
  const [state, dispatch] = useReducer(threadReducer, initialThreadState)
  const draftKey = recipeId != null ? `recipe.${recipeId}.assistant` : createChatDraftKey(conversationId)
  const { value: text, setValue: setText, clear: clearText } = useDraft(draftKey, '')
  const [focus, setFocus] = useState<string[]>([])
  // The recipe creator's options stay set for the whole chat (and survive closing the drawer).
  const creatorOptions = useDraft<CreatorOptionsState>(creating ? CREATE_CHAT_OPTIONS_KEY : null, EMPTY_CREATOR_OPTIONS)
  const options = useMemo(() => ({ ...EMPTY_CREATOR_OPTIONS, ...creatorOptions.value }), [creatorOptions.value])
  const [refining, setRefining] = useState(false)
  const [applying, setApplying] = useState(false)
  const profile = useApiData('health-profile', () => HealthProfileApi.get())
  const confirm = useConfirm()
  const { notifyError } = useNotifications()
  const listRef = useRef<HTMLDivElement>(null)
  const inputRef = useRef<HTMLTextAreaElement>(null)
  const drawerRef = useRef<HTMLElement>(null)
  const awaiting = isAwaitingReply(state)

  // Offered once per token.
  const [offeredToken, setOfferedToken] = useState<number | null>(null)
  if (prefill && prefill.token !== offeredToken) {
    setOfferedToken(prefill.token)
    if (!text.trim() || text === prefill.previous) setText(prefill.text)
  }

  // `isCurrent` says whether this chat is still the one showing: a thread that arrives after it closed is ignored.
  const load = useCallback((isCurrent: () => boolean = () => true) => {
    dispatch({ type: 'loading' })
    AssistantApi.getThread({ scope, recipeId, conversationId })
      .then((thread) => {
        if (isCurrent()) dispatch({ type: 'loaded', thread })
      })
      .catch((error) => {
        if (isCurrent()) dispatch({ type: 'loadFailed', error: errorMessage(error, 'Unable to load the conversation') })
      })
  }, [scope, recipeId, conversationId])

  useEffect(() => {
    let current = true
    load(() => current)
    return () => { current = false }
  }, [load])

  // Coming back to an open chat shows what was asked in it on another device.
  useOnReturn(() => {
    AssistantApi.getThread({ scope, recipeId, conversationId })
      .then((thread) => dispatch({ type: 'refreshed', thread }))
      .catch(() => { /* the messages on screen stay */ })
  }, state.status === 'ready' && !state.outgoing)

  // The message box is disabled while a chat loads, so it takes focus once that chat is ready (on a touch screen the
  // panel does: the keyboard would cover the suggestions). A question offered in the box is sent as it is or added to,
  // so the cursor goes after it.
  const chatReady = state.status === 'ready'
  useEffect(() => {
    if (!chatReady) return
    if (isTouchScreen()) {
      drawerRef.current?.focus()
      return
    }
    const input = inputRef.current
    input?.focus()
    input?.setSelectionRange(input.value.length, input.value.length)
  }, [draftKey, chatReady])

  // The newest exchange shows from its question on, so a long answer starts at its first line.
  useEffect(() => {
    const list = listRef.current
    if (!list) return
    const question = [...list.querySelectorAll<HTMLElement>('.assistant-bubble.is-user')].at(-1)
    list.scrollTop = question ? question.offsetTop - list.offsetTop - 8 : list.scrollHeight
  }, [state.messages.length, state.outgoing])

  useEffect(() => {
    const onKey = (event: globalThis.KeyboardEvent) => { if (event.key === 'Escape') onClose() }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onClose])

  // Set at once, unlike `awaiting`: a double tap before the next render sends one message.
  const sendingRef = useRef(false)
  /** `clientId`: the failed message's own id when it is sent again; the server then answers it once at most. */
  const send = useCallback(async (messageText: string, messageFocus: string[], clientId = newClientMessageId()) => {
    const trimmed = messageText.trim()
    if (!trimmed || awaiting || sendingRef.current) return
    sendingRef.current = true
    dispatch({ type: 'sending', message: { clientId, text: trimmed, focus: messageFocus } })
    try {
      if (beforeSend) await beforeSend().catch(() => undefined)
      const exchange = await AssistantApi.send({
        scope, recipeId, conversationId, text: trimmed, focus: messageFocus, clientMessageId: clientId,
        preferences: creating ? preferencesRequest(options) : undefined,
      })
      dispatch({ type: 'replied', exchange })
      creditsChanged()
      setRefining(false)
    } catch (error) {
      dispatch({ type: 'sendFailed', error: errorMessage(error, 'The assistant could not answer right now') })
    } finally {
      sendingRef.current = false
    }
  }, [awaiting, beforeSend, scope, recipeId, conversationId, creating, options])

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
      await AssistantApi.clearThread({ scope, recipeId, conversationId })
      dispatch({ type: 'cleared' })
    } catch (error) {
      notifyError(errorMessage(error, 'Unable to clear the conversation'))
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
    if (scope !== 'RECIPE' || !recipe) return { onCreate: onStartCreate, createLabel: 'Use this recipe' }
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
  const title = creating ? 'Write a new recipe' : recipe?.name ?? 'This recipe'

  return (
    <aside
      ref={drawerRef}
      tabIndex={-1}
      className={`assistant-drawer${docked ? ' is-docked' : ''}${resize.dragging ? ' is-resizing' : ''}`}
      role="dialog"
      aria-modal="false"
      aria-label={creating ? 'Ask AI to write a recipe' : 'Ask AI about this recipe'}
      style={{
        ...(keyboardInset > 0 ? { bottom: keyboardInset } : {}),
        ...(resize.width != null ? { width: resize.width } : {}),
      }}
    >
      {resize.handleProps && <div className="assistant-resize-handle" {...resize.handleProps} />}
      <div className="assistant-header">
        <div style={{ minWidth: 0 }}>
          <div className="assistant-eyebrow">✨ Ask AI</div>
          <h2 className="assistant-title" title={title}>{title}</h2>
        </div>
        <div className="assistant-header-actions">
          <AiCreditBadge />
          <button type="button" className="assistant-icon-button" onClick={() => void newChat()}
            disabled={awaiting || state.status === 'loading'} title="Start a new chat">
            ＋ New
          </button>
          <button type="button" className="assistant-icon-button" onClick={onClose} aria-label="Close the assistant" title="Close (Esc)">
            ✕
          </button>
        </div>
      </div>

      <div className="assistant-profile">
        <span aria-hidden>🩺</span>
        <span className="assistant-profile-text" title={summary ?? undefined}>
          {summary ? `Using your profile: ${summary}` : profile.data?.useInAi === false
            ? 'Your diet and allergies are switched off for AI.'
            : 'Add diet & health details for answers that fit you.'}
        </span>
        <Link to={accountPath('diet-health')} onClick={onClose}>{summary ? 'Edit' : 'Set up'}</Link>
      </div>

      {notice && <div className="assistant-notice" role="status">{notice}</div>}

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
              {creating
                ? 'Tell me a dish, a mood, or what’s in your kitchen. I’ll write the full recipe, we change it until it’s right, and you put it in your form with one tap.'
                : 'Ask anything about this recipe, how to make it healthier for you, or other ways to cook it.'}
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
                  if (failed) void send(failed.text, failed.focus, failed.clientId)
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
          <CreatorOptionsPanel options={options} onChange={(update) => creatorOptions.setValue((current) => update({ ...EMPTY_CREATOR_OPTIONS, ...current }))} onClear={creatorOptions.clear} disabled={awaiting}
            kitchenId={kitchenId} />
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
              : creating ? 'e.g. Paneer butter masala, mild, for 4 people'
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
        </div>
      </div>
    </aside>
  )
}
