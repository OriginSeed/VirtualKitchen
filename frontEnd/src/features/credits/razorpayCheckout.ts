import type { CreditOrder, RazorpaySuccess } from '../../api'

/** Razorpay's hosted Checkout script; card / UPI details are entered in its own window, never in our page. */
const CHECKOUT_SRC = 'https://checkout.razorpay.com/v1/checkout.js'

interface RazorpayOptions {
  key: string
  order_id: string
  amount: number
  currency: string
  name: string
  description: string
  handler: (response: RazorpaySuccess) => void
  modal: { ondismiss: () => void; escape?: boolean; confirm_close?: boolean }
  theme?: { color?: string }
}

interface RazorpayInstance {
  open(): void
  on(event: 'payment.failed', handler: (response: { error?: { description?: string } }) => void): void
}

declare global {
  interface Window {
    Razorpay?: new (options: RazorpayOptions) => RazorpayInstance
  }
}

let loading: Promise<void> | null = null

/** Loads Checkout once per page load; later calls reuse the same script. */
export function loadRazorpayCheckout(): Promise<void> {
  if (window.Razorpay) return Promise.resolve()
  if (loading) return loading
  loading = new Promise<void>((resolve, reject) => {
    const script = document.createElement('script')
    script.src = CHECKOUT_SRC
    script.async = true
    script.onload = () => (window.Razorpay ? resolve() : reject(new Error('Razorpay Checkout did not load')))
    script.onerror = () => {
      loading = null
      script.remove()
      reject(new Error('Could not load the payment window. Check your connection and try again.'))
    }
    document.head.appendChild(script)
  })
  return loading
}

export type CheckoutResult =
  | { kind: 'paid'; success: RazorpaySuccess }
  | { kind: 'dismissed' }

/**
 * Opens Checkout for a server-created order and resolves when it closes: with the signed success values after a
 * payment, or `dismissed` if the user closed it. Failed attempts stay inside Checkout (the user can retry there).
 * Nothing is prefilled: no email or phone leaves our page.
 */
export async function openRazorpayCheckout(order: CreditOrder): Promise<CheckoutResult> {
  await loadRazorpayCheckout()
  const Razorpay = window.Razorpay
  if (!Razorpay) throw new Error('Razorpay Checkout is unavailable')
  return new Promise<CheckoutResult>((resolve) => {
    let settled = false
    const finish = (result: CheckoutResult) => {
      if (!settled) {
        settled = true
        resolve(result)
      }
    }
    const checkout = new Razorpay({
      key: order.keyId,
      order_id: order.orderId,
      amount: order.amountPaise,
      currency: order.currency,
      name: order.merchantName,
      description: `${order.packLabel}: ${order.credits} AI credits`,
      handler: (response) => finish({ kind: 'paid', success: response }),
      modal: { ondismiss: () => finish({ kind: 'dismissed' }), confirm_close: true },
    })
    checkout.open()
  })
}
