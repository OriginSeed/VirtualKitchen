import type { CreditPurchaseStatus, CreditTransactionType } from '../../api'

export const PURCHASE_STATUS_LABELS: Record<CreditPurchaseStatus, string> = {
  CREATED: 'Not paid',
  PAID: 'Adding credits…',
  CREDITED: 'Added',
  EXPIRED: 'Expired',
  PARTIALLY_REFUNDED: 'Partly refunded',
  REFUNDED: 'Refunded',
  DISPUTED: 'Disputed',
}

/** Why a balance changed. AI work is charged when it starts, and given back if it fails. */
export const CREDIT_CHANGE_LABELS: Record<CreditTransactionType, string> = {
  RESERVE: 'AI work',
  CONSUME: 'AI work finished',
  RELEASE: 'AI work given back',
  MONTHLY_GRANT: 'Monthly credits',
  ADMIN_ADJUSTMENT: 'Changed by an admin',
  SIGNUP_GRANT: 'Welcome credits',
  PURCHASE: 'Bought',
  PURCHASE_REVERSAL: 'Purchase refunded',
  DISPUTE_REINSTATE: 'Dispute settled',
}
