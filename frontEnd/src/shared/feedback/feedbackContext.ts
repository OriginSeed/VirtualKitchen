import { createContext, useContext } from 'react'
import type { FeedbackType } from '../../api'

export interface OpenFeedbackOptions {
  /** Where the dialog was opened from, for analytics (e.g. "profile_menu", "footer", "error_screen"). */
  source: string
  type?: FeedbackType
  recipeId?: number
  /** An error to attach, e.g. from an error screen. */
  error?: string
}

export interface FeedbackContextValue {
  /** Opens the feedback dialog; signed-out visitors are sent to sign in first. */
  openFeedback: (options: OpenFeedbackOptions) => void
  /** How many reports were sent in this tab, so lists of the user's reports can refresh. */
  sentCount: number
}

export const FeedbackContext = createContext<FeedbackContextValue | null>(null)

/** The app-wide feedback dialog (bugs, ideas, complaints). */
export function useFeedback(): FeedbackContextValue {
  const context = useContext(FeedbackContext)
  if (!context) {
    throw new Error('useFeedback must be used within a FeedbackProvider')
  }
  return context
}

/**
 * Where to send someone to report a problem when the app's providers aren't available (e.g. the crash screen):
 * Settings opens the dialog from `?feedback=`, picking up an error saved under {@link PENDING_ERROR_KEY}.
 */
export const FEEDBACK_SETTINGS_PATH = '/kitchen/settings'
export const FEEDBACK_PARAM = 'feedback'
export const PENDING_ERROR_KEY = 'virtual-kitchen.feedback.pending-error'
