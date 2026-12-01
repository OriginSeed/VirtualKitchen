/**
 * Credit pack purchases (Razorpay).
 * The browser only ever names a pack: the server prices it, opens the Razorpay order, and verifies the payment.
 */

import { apiGet, apiPost } from './client'
import { API } from './endpoints'

export interface CreditPackOption {
  id: string
  label: string
  credits: number
  /** Price in paise (1/100 rupee), GST included. */
  pricePaise: number
}

export interface CreditPacks {
  /** False when the server has no payment gateway configured: buying is hidden. */
  enabled: boolean
  currency: string
  packs: CreditPackOption[]
}

export interface CreditOrder {
  purchaseId: string
  orderId: string
  amountPaise: number
  currency: string
  /** Razorpay's public key id (never the secret). */
  keyId: string
  merchantName: string
  packLabel: string
  credits: number
}

export type CreditPurchaseStatus =
  | 'CREATED'
  | 'PAID'
  | 'CREDITED'
  | 'EXPIRED'
  | 'PARTIALLY_REFUNDED'
  | 'REFUNDED'
  | 'DISPUTED'

export interface CreditPurchase {
  id: string
  packId: string
  packLabel: string
  credits: number
  amountPaise: number
  currency: string
  status: CreditPurchaseStatus
  refundedPaise: number
  reversedCredits: number
  createdAt: string
  creditedAt?: string | null
}

/** What Razorpay Checkout hands its success handler. */
export interface RazorpaySuccess {
  razorpay_order_id: string
  razorpay_payment_id: string
  razorpay_signature: string
}

export const BillingApi = {
  getPacks(): Promise<CreditPacks> {
    return apiGet<CreditPacks>(API.billing.packs)
  },

  createOrder(packId: string): Promise<CreditOrder> {
    return apiPost<CreditOrder>(API.billing.orders, { packId })
  },

  verify(purchaseId: string, success: RazorpaySuccess): Promise<{ purchase: CreditPurchase; availableBalance: number }> {
    return apiPost(API.billing.verify(purchaseId), {
      razorpayOrderId: success.razorpay_order_id,
      razorpayPaymentId: success.razorpay_payment_id,
      razorpaySignature: success.razorpay_signature,
    })
  },

  getPurchases(limit = 20): Promise<CreditPurchase[]> {
    return apiGet<CreditPurchase[]>(API.billing.purchases, { params: { limit: String(limit) } })
  },

  getPurchase(purchaseId: string): Promise<CreditPurchase> {
    return apiGet<CreditPurchase>(API.billing.purchase(purchaseId))
  },
}

/** "₹449" / "₹1,299.50" from paise. */
export function formatRupees(paise: number): string {
  const rupees = paise / 100
  return new Intl.NumberFormat('en-IN', {
    style: 'currency',
    currency: 'INR',
    minimumFractionDigits: Number.isInteger(rupees) ? 0 : 2,
    maximumFractionDigits: 2,
  }).format(rupees)
}
