import type { FeedbackStatus, FeedbackType } from '../../api'

export const FEEDBACK_TYPES: FeedbackType[] = ['BUG', 'IMPROVEMENT', 'COMPLAINT', 'OTHER']
export const FEEDBACK_STATUSES: FeedbackStatus[] = ['NEW', 'IN_REVIEW', 'PLANNED', 'RESOLVED', 'CLOSED']

export const FEEDBACK_TYPE_LABELS: Record<FeedbackType, string> = {
  BUG: '🐞 Bug',
  IMPROVEMENT: '💡 Idea',
  COMPLAINT: '😞 Complaint',
  OTHER: '💬 Other',
}

/** Status names as the reporter sees them. */
export const FEEDBACK_STATUS_LABELS: Record<FeedbackStatus, string> = {
  NEW: 'Received',
  IN_REVIEW: 'In review',
  PLANNED: 'Planned',
  RESOLVED: 'Resolved',
  CLOSED: 'Closed',
}
