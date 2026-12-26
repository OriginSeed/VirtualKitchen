import { apiGet, apiPost, type CreditPurchase, type CreditTransactionType } from '../../../api'

const BASE = '/api/v1/admin/users'

export interface AdminUser {
  id: number
  name: string | null
  email: string
  userType: 'USER' | 'ADMIN' | null
  status: string | null
  emailVerified: boolean
  createdAt: string | null
  lastLoginAt: string | null
}

export interface AdminUserDetails {
  user: AdminUser
  /** Null until the user first does something that needs credits. */
  credits: { available: number; reserved: number; purchased: number } | null
  creditChanges: { id: string; type: CreditTransactionType; amount: number; balanceAfter: number; createdAt: string }[]
  purchases: CreditPurchase[]
}

export const AdminUsersApi = {
  /** By part of a name or email, or by id; everyone, newest first, when `text` is empty. */
  search: (text: string, page: number, size: number) =>
    apiPost<{ items: AdminUser[]; total: number }>(`${BASE}/search`, { text, page, size }),
  get: (userId: number) => apiGet<AdminUserDetails>(`${BASE}/${userId}`),
  /**
   * Positive gives credits, negative takes them; the backend refuses to push a balance below zero. Sent again with the
   * same `requestId` (after an answer got lost), the change is made only once.
   */
  changeCredits: (userId: number, amount: number, requestId: string) =>
    apiPost<{ availableBalance: number }>(`${BASE}/${userId}/ai-credits/grant`, { amount, requestId }),
}
