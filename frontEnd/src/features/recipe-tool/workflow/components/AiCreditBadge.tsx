import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { AiApi, LOW_CREDIT_THRESHOLD, type UserAiCredit } from '../../../../api'
import { useCreditChanges } from '../../../../shared/credits/creditSignal'
import { accountPath } from '../../../../shared/navigation/accountPaths'
import './AiCreditBadge.css'

type AiCreditBadgeProps = {
  /** Change this (e.g. a counter) after an AI generation completes to fetch the balance again. */
  refreshSignal?: number | string
}

export type AiCreditSummary = {
  credit: UserAiCredit
  /** At or below LOW_CREDIT_THRESHOLD — AI then starts dropping to a lower quality level. */
  isLow: boolean
  /** Tooltip text describing the balance. */
  description: string
}

/**
 * The current user's AI credit balance, fetched on mount, whenever `refreshSignal` changes and after credits were
 * spent or bought on this page (see creditSignal.ts).
 * Null until loaded: callers then show nothing rather than an error. When a later refresh fails, the last known
 * balance stays; the next page or AI job fetches it again.
 */
// eslint-disable-next-line react-refresh/only-export-components -- the badge and its data hook belong together
export function useAiCredit(refreshSignal?: number | string): AiCreditSummary | null {
  const changes = useCreditChanges()
  const [credit, setCredit] = useState<UserAiCredit | null>(null)

  useEffect(() => {
    let cancelled = false

    AiApi.getMyCredits()
      .then((data) => {
        if (!cancelled) setCredit(data)
      })
      .catch(() => undefined)

    return () => {
      cancelled = true
    }
  }, [refreshSignal, changes])

  if (!credit) return null
  const isLow = credit.availableBalance <= LOW_CREDIT_THRESHOLD
  return {
    credit,
    isLow,
    description: `${credit.availableBalance} AI credits left.${isLow ? ' AI may use a lower quality until you add more.' : ''} Open to buy more.`,
  }
}

/** Self-contained "⚡ credits" badge (see useAiCredit); opens the account's credits. */
export default function AiCreditBadge({ refreshSignal }: AiCreditBadgeProps) {
  const summary = useAiCredit(refreshSignal)
  if (!summary) return null
  const { credit, isLow, description } = summary

  return (
    <Link
      to={accountPath('credits')}
      className={`ai-credit-badge${isLow ? ' is-low' : ''}`}
      title={description}
      aria-label={description}
    >
      ⚡ {credit.availableBalance}{isLow && <span aria-hidden="true">· Buy</span>}
    </Link>
  )
}
