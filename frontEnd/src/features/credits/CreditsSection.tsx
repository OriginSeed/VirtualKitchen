import { useEffect, useState } from 'react'
import {
  AiApi,
  BillingApi,
  formatRupees,
  type CreditPackOption,
  type CreditPurchase,
} from '../../api'
import { useNotifications } from '../../shared/components/notifications/notificationContext'
import { ErrorState } from '../../shared/components/page'
import { PURCHASE_STATUS_LABELS } from '../../shared/credits/creditLabels'
import { creditsChanged } from '../../shared/credits/creditSignal'
import { errorMessage } from '../../shared/errors'
import { useApiData } from '../../shared/hooks/useApiData'
import { loadRazorpayCheckout, openRazorpayCheckout } from './razorpayCheckout'
import './CreditsSection.css'

/** How long to keep checking a paid purchase whose verification didn't finish (the webhook will). */
const POLL_ATTEMPTS = 10
const POLL_INTERVAL_MS = 3000

const sleep = (ms: number) => new Promise(resolve => setTimeout(resolve, ms))

/**
 * Account → AI credits: the balance, the packs on sale, and past purchases. Paying happens in Razorpay's own Checkout
 * window; the server verifies the payment with Razorpay before adding anything, and its webhook adds the credits
 * even if this page is closed mid-payment.
 */
export default function CreditsSection() {
  const packs = useApiData('credit-packs', () => BillingApi.getPacks())
  const credits = useApiData('ai-credits', () => AiApi.getMyCredits())
  const purchases = useApiData('credit-purchases', () => BillingApi.getPurchases())
  const [buying, setBuying] = useState<string | null>(null)
  const [pending, setPending] = useState<string | null>(null)
  const { notifySuccess, notifyError, notifyInfo } = useNotifications()

  // Warm the Checkout script while the user is choosing, so the window opens without a pause.
  useEffect(() => {
    if (packs.data?.enabled) loadRazorpayCheckout().catch(() => undefined)
  }, [packs.data?.enabled])

  const refresh = () => {
    credits.reload()
    creditsChanged()
    purchases.reload()
  }

  /** Waits for the webhook to finish a purchase whose in-page verification didn't. */
  const waitForCredit = async (purchaseId: string) => {
    setPending(purchaseId)
    try {
      for (let attempt = 0; attempt < POLL_ATTEMPTS; attempt++) {
        await sleep(POLL_INTERVAL_MS)
        const purchase = await BillingApi.getPurchase(purchaseId).catch(() => null)
        if (purchase?.status === 'CREDITED') {
          notifySuccess(`${purchase.credits} credits added`)
          return
        }
      }
      notifyInfo('Your payment is being confirmed. The credits will appear here within a few minutes.')
    } finally {
      setPending(null)
      refresh()
    }
  }

  const buy = async (pack: CreditPackOption) => {
    setBuying(pack.id)
    let paidPurchaseId: string | null = null
    try {
      const order = await BillingApi.createOrder(pack.id)
      const result = await openRazorpayCheckout(order)
      if (result.kind === 'dismissed') {
        purchases.reload()
        return
      }
      paidPurchaseId = order.purchaseId
      const verified = await BillingApi.verify(order.purchaseId, result.success)
      if (verified.purchase.status === 'CREDITED') {
        notifySuccess(`${verified.purchase.credits} credits added`)
        refresh()
      } else {
        await waitForCredit(order.purchaseId)
      }
    } catch (error) {
      if (paidPurchaseId) {
        // Paid but not verified here: the server will still credit a captured payment by itself.
        notifyError(errorMessage(error, 'We could not confirm the payment yet'))
        void waitForCredit(paidPurchaseId)
      } else {
        notifyError(errorMessage(error, 'Could not start the payment. Nothing was charged.'))
      }
    } finally {
      setBuying(null)
    }
  }

  const balance = credits.data?.availableBalance
  return (
    <section className="account-settings-card buy-credits" id="credits" aria-labelledby="credits-title">
      <h2 id="credits-title">AI credits</h2>
      <div className="buy-credits-balance">
        {credits.data
          ? (
            <strong className={balance !== undefined && balance < 0 ? 'is-negative' : undefined}>⚡ {balance}</strong>
          )
          : credits.error ? (
            <>
              <span className="buy-credits-muted">{credits.error}</span>
              <button type="button" className="vk-btn vk-btn-secondary vk-btn-sm" onClick={credits.reload}>Try again</button>
            </>
          ) : <span className="buy-credits-muted">Loading…</span>}
        {credits.data && credits.data.reservedBalance > 0 && (
          <span className="buy-credits-muted">{credits.data.reservedBalance} held by running requests</span>
        )}
        {balance !== undefined && balance < 0 && (
          <p className="buy-credits-note">
            A refunded or disputed purchase took back credits that were already used. AI features resume once the
            balance is back above zero.
          </p>
        )}
        <p className="buy-credits-muted">Credits pay for what AI makes: steps, pictures, voice and answers. They never expire.</p>
      </div>

      <h3>Buy credits</h3>
      {packs.error && <ErrorState compact title="Couldn’t load the credit packs" message={packs.error} onRetry={packs.reload} />}
      {!packs.data && !packs.error && <p className="buy-credits-muted">Loading…</p>}
      {packs.data && !packs.data.enabled && (
        <p className="buy-credits-muted">Buying credits isn't available right now.</p>
      )}
      {packs.data?.enabled && (
        <>
          <div className="buy-credits-packs">
            {packs.data.packs.map(pack => (
              <article key={pack.id} className="buy-credits-pack">
                <span className="buy-credits-pack-label">{pack.label}</span>
                <strong className="buy-credits-pack-credits">⚡ {pack.credits.toLocaleString('en-IN')}</strong>
                <span className="buy-credits-pack-price">{formatRupees(pack.pricePaise)}</span>
                <button
                  type="button"
                  className="buy-credits-buy"
                  disabled={buying !== null || pending !== null}
                  onClick={() => void buy(pack)}
                >
                  {buying === pack.id ? 'Opening…' : 'Buy'}
                </button>
              </article>
            ))}
          </div>
          <p className="buy-credits-fine">
            Prices include GST. Payments are processed securely by Razorpay; we never see your card or UPI details.
          </p>
        </>
      )}
      {pending && <p className="buy-credits-muted" role="status">Confirming your payment…</p>}

      <PurchaseList purchases={purchases.data} error={purchases.error} onRetry={purchases.reload} />
    </section>
  )
}

function PurchaseList({ purchases, error, onRetry }: { purchases: CreditPurchase[] | null; error: string | null; onRetry: () => void }) {
  if (error) return <ErrorState compact title="Couldn’t load your purchases" message={error} onRetry={onRetry} />
  if (!purchases) return null
  const shown = purchases.filter(p => p.status !== 'EXPIRED' || p.creditedAt)
  if (shown.length === 0) return null
  return (
    <details className="buy-credits-purchases">
      <summary>Your purchases ({shown.length})</summary>
      <ul className="buy-credits-history">
        {shown.map(p => (
          <li key={p.id}>
            <span>
              <strong>{p.packLabel}</strong> · ⚡ {p.credits}
              <span className="buy-credits-muted"> · {new Date(p.createdAt).toLocaleDateString()}</span>
            </span>
            <span>{formatRupees(p.amountPaise)}</span>
            <span className={`buy-credits-status is-${p.status.toLowerCase()}`}>{PURCHASE_STATUS_LABELS[p.status]}</span>
          </li>
        ))}
      </ul>
    </details>
  )
}
