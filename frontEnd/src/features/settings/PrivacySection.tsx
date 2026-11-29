import { useEffect, useState } from 'react'
import { PrivacyApi } from '../../api'
import { useConfirm } from '../../shared/components/confirm/confirmContext'
import { useNotifications } from '../../shared/components/notifications/notificationContext'
import { errorMessage } from '../../shared/errors'
import { getConsent, setConsent, subscribeConsent, type ConsentChoice } from '../../shared/privacy/consent'
import { REPLAY_AVAILABLE } from '../../shared/privacy/privacyConfig'

const SOURCE_LABELS: Record<ConsentChoice['source'], string> = {
  banner: 'the privacy banner',
  settings: 'Settings',
  gpc: 'your browser’s Global Privacy Control signal',
}

/**
 * Account Settings → Privacy: change the analytics choice at any time, download what we hold about your usage, or
 * erase it.
 */
export default function PrivacySection() {
  const [choice, setChoice] = useState<ConsentChoice | null>(getConsent)
  const [busy, setBusy] = useState<'export' | 'delete' | null>(null)
  const confirm = useConfirm()
  const { notifySuccess, notifyError } = useNotifications()

  useEffect(() => subscribeConsent(setChoice), [])

  const analytics = choice?.analytics ?? false
  const replay = choice?.replay ?? false

  const update = (nextAnalytics: boolean, nextReplay: boolean) => {
    setConsent(nextAnalytics, nextReplay, 'settings')
    notifySuccess(nextAnalytics ? 'Usage analytics turned on. Thank you!' : 'Usage analytics turned off.')
  }

  const download = async () => {
    setBusy('export')
    try {
      const data = await PrivacyApi.exportMyData()
      const blob = new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' })
      const url = URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = url
      link.download = `virtual-kitchen-usage-data-${new Date().toISOString().slice(0, 10)}.json`
      link.click()
      URL.revokeObjectURL(url)
    } catch (error) {
      notifyError(errorMessage(error, 'Could not download your data'))
    } finally {
      setBusy(null)
    }
  }

  const erase = async () => {
    const ok = await confirm({
      eyebrow: 'Delete usage data',
      title: 'Delete your usage history?',
      message: 'This permanently deletes the record of how you used the app. Your recipes, orders and account are not affected. It cannot be undone.',
      confirmLabel: 'Delete',
    })
    if (!ok) return
    setBusy('delete')
    try {
      const { removed } = await PrivacyApi.deleteMyData()
      notifySuccess(removed > 0 ? `Deleted ${removed} usage records.` : 'There was no usage history to delete.')
    } catch (error) {
      notifyError(errorMessage(error, 'Could not delete your data'))
    } finally {
      setBusy(null)
    }
  }

  return (
    <section className="account-settings-card" id="privacy" aria-labelledby="privacy-title">
      <h2 id="privacy-title">Privacy</h2>
      <p className="account-settings-muted">
        With your permission we record which features you use (linked to your account id, never your name or email)
        to learn what to improve. We don’t sell your data or share it with advertisers.
      </p>

      <label className="health-toggle">
        <input type="checkbox" checked={analytics} onChange={(event) => update(event.target.checked, replay)} />
        <span>Usage analytics</span>
      </label>
      {REPLAY_AVAILABLE && (
        <label className="health-toggle">
          <input type="checkbox" checked={replay} disabled={!analytics}
            onChange={(event) => update(analytics, event.target.checked)} />
          <span>Session replay (everything you type is hidden)</span>
        </label>
      )}
      <p className="account-settings-muted" style={{ fontSize: '0.8rem' }}>
        {choice
          ? <>Chosen via {SOURCE_LABELS[choice.source]}{choice.decidedAt ? ` on ${new Date(choice.decidedAt).toLocaleDateString()}` : ''}.</>
          : 'You haven’t chosen yet, so nothing optional is recorded.'}
      </p>

      <div className="health-actions">
        <button type="button" className="vk-btn vk-btn-secondary" onClick={() => void download()} disabled={busy != null}>
          {busy === 'export' ? 'Preparing…' : 'Download my usage data'}
        </button>
        <button type="button" className="vk-btn vk-btn-secondary" onClick={() => void erase()} disabled={busy != null}>
          {busy === 'delete' ? 'Deleting…' : 'Delete my usage data'}
        </button>
      </div>
    </section>
  )
}
