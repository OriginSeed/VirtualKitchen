import { useEffect } from 'react'
import { useLocation } from 'react-router-dom'
import AiCreditBadge from '../workflow/components/AiCreditBadge'
import AiJobIndicator from './AiJobIndicator'
import { useJobsFinishedSignal, useJobTracker } from './useJobTracker'

/** The navbar's AI corner: work running in the background, and the credit balance. */
export default function AiNavStatus({ userId }: { userId: number }) {
  const tracker = useJobTracker()
  const finished = useJobsFinishedSignal()
  const { pathname } = useLocation()

  // After a reload or a sign-in: pick up what AI was still doing for this user.
  useEffect(() => {
    void tracker.attach(userId)
  }, [tracker, userId])

  return (
    <>
      <AiJobIndicator />
      <AiCreditBadge refreshSignal={`${finished}|${pathname}`} />
    </>
  )
}
