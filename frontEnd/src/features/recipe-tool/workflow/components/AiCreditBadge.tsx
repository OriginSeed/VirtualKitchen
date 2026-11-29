import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { AiApi, LOW_CREDIT_THRESHOLD, type UserAiCredit } from '../../../../api'

type AiCreditBadgeProps = {
  /** Bump this (e.g. a counter) after an AI generation completes to force a refetch. */
  refreshSignal?: number
}

export type AiCreditSummary = {
  credit: UserAiCredit
  /** At or below LOW_CREDIT_THRESHOLD — AI then starts dropping to a lower quality level. */
  isLow: boolean
  /** Tooltip text describing the balance. */
  description: string
}

/**
 * The current user's AI credit balance, fetched on mount and whenever `refreshSignal` changes.
 * Null until loaded, and also if the request fails (e.g. unauthenticated) — callers then simply
 * show nothing rather than a broken/error state.
 */
// eslint-disable-next-line react-refresh/only-export-components -- the badge and its data hook belong together
export function useAiCredit(refreshSignal?: number): AiCreditSummary | null {
  const [credit, setCredit] = useState<UserAiCredit | null>(null)
  const [failed, setFailed] = useState(false)

  useEffect(() => {
    let cancelled = false

    AiApi.getMyCredits()
      .then((data) => {
        if (!cancelled) {
          setCredit(data)
          setFailed(false)
        }
      })
      .catch(() => {
        if (!cancelled) setFailed(true)
      })

    return () => {
      cancelled = true
    }
  }, [refreshSignal])

  if (failed || !credit) return null
  const isLow = credit.availableBalance <= LOW_CREDIT_THRESHOLD
  return {
    credit,
    isLow,
    description: `${credit.availableBalance} AI credits left${isLow ? ' — running low, AI features will automatically drop to a lower quality level. Click to buy more.' : '. Click to buy more.'}`,
  }
}

/** Self-contained "⚡ credits" badge (see useAiCredit); opens the Buy credits page. */
export default function AiCreditBadge({ refreshSignal }: AiCreditBadgeProps) {
  const summary = useAiCredit(refreshSignal)
  if (!summary) return null
  const { credit, isLow, description } = summary

  return (
    <Link
      to="/kitchen/credits"
      style={{
        display: 'flex',
        alignItems: 'center',
        gap: 6,
        padding: '7px 10px',
        borderRadius: 8,
        border: `1px solid ${isLow ? 'var(--flow-warning-border)' : 'var(--flow-border)'}`,
        background: isLow ? 'var(--flow-warning-soft)' : 'var(--flow-surface)',
        color: isLow ? 'var(--flow-warning)' : 'var(--flow-text-muted)',
        fontSize: 11,
        fontWeight: 700,
        whiteSpace: 'nowrap',
        textDecoration: 'none',
      }}
      title={description}
      aria-label={description}
    >
      ⚡ {credit.availableBalance}{isLow && <span aria-hidden="true">· Buy</span>}
    </Link>
  )
}
