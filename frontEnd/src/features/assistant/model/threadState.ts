import type { AssistantExchange, AssistantMessage, AssistantThread } from '../../../api/assistantApi'

/** A message the user sent that has no reply yet (shown right away), or that failed (shown with Retry). */
export interface OutgoingMessage {
  clientId: string
  text: string
  focus: string[]
  error: string | null
}

export interface ThreadState {
  status: 'loading' | 'ready' | 'error'
  loadError: string | null
  messages: AssistantMessage[]
  outgoing: OutgoingMessage | null
}

export type ThreadAction =
  | { type: 'loading' }
  | { type: 'loaded'; thread: AssistantThread }
  | { type: 'refreshed'; thread: AssistantThread }
  | { type: 'loadFailed'; error: string }
  | { type: 'sending'; message: Omit<OutgoingMessage, 'error'> }
  | { type: 'replied'; exchange: AssistantExchange }
  | { type: 'sendFailed'; error: string }
  | { type: 'dismissFailed' }
  | { type: 'cleared' }
  | { type: 'updated'; message: AssistantMessage }

export const initialThreadState: ThreadState = { status: 'loading', loadError: null, messages: [], outgoing: null }

/** Mirrors the backend's cap (AssistantThread.MAX_MESSAGES). */
export const MAX_THREAD_MESSAGES = 30

export function threadReducer(state: ThreadState, action: ThreadAction): ThreadState {
  switch (action.type) {
    case 'loading':
      return { ...state, status: 'loading', loadError: null }
    case 'loaded':
      return { status: 'ready', loadError: null, messages: action.thread.messages ?? [], outgoing: null }
    case 'refreshed':
      // Asked for before the user sent something: what they see is newer.
      return state.status === 'ready' && !state.outgoing && (action.thread.messages ?? []).length >= state.messages.length
        ? { ...state, messages: action.thread.messages ?? [] }
        : state
    case 'loadFailed':
      return { ...state, status: 'error', loadError: action.error }
    case 'sending':
      return { ...state, outgoing: { ...action.message, error: null } }
    case 'replied': {
      const messages = [...state.messages, action.exchange.userMessage, action.exchange.reply]
      return { ...state, messages: messages.slice(-MAX_THREAD_MESSAGES), outgoing: null }
    }
    case 'sendFailed':
      return state.outgoing ? { ...state, outgoing: { ...state.outgoing, error: action.error } } : state
    case 'dismissFailed':
      return { ...state, outgoing: null }
    case 'cleared':
      return { ...state, status: 'ready', messages: [], outgoing: null }
    case 'updated':
      return { ...state, messages: state.messages.map((m) => (m.id === action.message.id ? action.message : m)) }
    default:
      return state
  }
}

/** True while a message is waiting for its reply (the composer is then locked). */
export const isAwaitingReply = (state: ThreadState) => state.outgoing != null && state.outgoing.error == null

/** The newest assistant message, whose follow-up chips are offered under the thread. */
export const latestReply = (state: ThreadState): AssistantMessage | null => {
  for (let i = state.messages.length - 1; i >= 0; i -= 1) {
    if (state.messages[i].role === 'ASSISTANT') return state.messages[i]
  }
  return null
}

/** A fresh id for one message, also the AI request's idempotency key. */
export const newClientMessageId = () =>
  (typeof crypto !== 'undefined' && 'randomUUID' in crypto ? crypto.randomUUID() : `m-${Date.now()}-${Math.random().toString(36).slice(2)}`)
