/**
 * Feedback API
 * Reports users send (bugs, ideas, complaints), their own report list, and the admin inbox.
 */

import { apiGet, apiGetBlob, apiPatch, apiPostForm } from './client'
import { LONG_TIMEOUT_MS } from './config'
import { API } from './endpoints'

export type FeedbackType = 'BUG' | 'IMPROVEMENT' | 'COMPLAINT' | 'OTHER'
export type FeedbackStatus = 'NEW' | 'IN_REVIEW' | 'PLANNED' | 'RESOLVED' | 'CLOSED'

export interface FeedbackReport {
  type: FeedbackType
  title: string
  description: string
  /** Display-only context (page, device...), short strings only. */
  context: Record<string, string>
  recipeId?: number
}

/** A report as its author sees it. */
export interface MyFeedback {
  id: string
  type: FeedbackType
  title: string
  description: string
  status: FeedbackStatus
  adminReply?: string | null
  hasScreenshot: boolean
  createdAt: string
  updatedAt?: string | null
}

/** A report in the admin inbox. */
export interface AdminFeedback extends MyFeedback {
  userId: number
  context: Record<string, string>
  recipeId?: number | null
}

export interface AdminFeedbackPage {
  items: AdminFeedback[]
  total: number
  page: number
  size: number
}

export interface AdminFeedbackQuery {
  types?: FeedbackType[]
  statuses?: FeedbackStatus[]
  page?: number
  size?: number
}

export const FeedbackApi = {
  /** Sends a report, with an optional screenshot (PNG, JPEG or WebP, at most 2 MB). */
  async submit(report: FeedbackReport, screenshot?: File | null): Promise<MyFeedback> {
    const form = new FormData()
    form.append('report', new Blob([JSON.stringify(report)], { type: 'application/json' }))
    if (screenshot) form.append('screenshot', screenshot, screenshot.name || 'screenshot.png')
    return apiPostForm<MyFeedback>(API.feedback.create, form, { uiAction: 'feedback.submit', timeout: LONG_TIMEOUT_MS })
  },

  /** The signed-in user's reports, newest first. */
  async mine(): Promise<MyFeedback[]> {
    return apiGet<MyFeedback[]>(API.feedback.mine)
  },

  /** Admins: one page of the inbox, newest first. */
  async list(query: AdminFeedbackQuery = {}): Promise<AdminFeedbackPage> {
    const params = new URLSearchParams()
    query.types?.forEach(type => params.append('type', type))
    query.statuses?.forEach(status => params.append('status', status))
    params.set('page', String(query.page ?? 0))
    params.set('size', String(query.size ?? 25))
    return apiGet<AdminFeedbackPage>(`${API.feedback.admin}?${params.toString()}`)
  },

  /** Admins: one report. */
  async get(id: string): Promise<AdminFeedback> {
    return apiGet<AdminFeedback>(API.feedback.adminById(id))
  },

  /** Admins: change a report's status and/or reply. */
  async update(id: string, change: { status?: FeedbackStatus; adminReply?: string }): Promise<AdminFeedback> {
    return apiPatch<AdminFeedback>(API.feedback.adminById(id), change)
  },

  /** Admins: the report's screenshot, as an image Blob (it needs the admin's token, so no plain <img src>). */
  async screenshot(id: string): Promise<Blob> {
    return apiGetBlob(API.feedback.adminScreenshot(id))
  },
}
