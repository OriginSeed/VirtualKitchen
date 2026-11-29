import { useEffect, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { FeedbackApi, type AdminFeedback, type FeedbackStatus, type FeedbackType } from '../../../api'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { EmptyState, ErrorState } from '../../../shared/components/page'
import { errorMessage } from '../../../shared/errors'
import { CONTEXT_LABELS } from '../../../shared/feedback/feedbackInfo'
import { FEEDBACK_STATUSES, FEEDBACK_TYPE_LABELS, FEEDBACK_TYPES } from '../../../shared/feedback/feedbackLabels'
import { formatDateTime } from '../../../shared/format/date'
import { useApiData } from '../../../shared/hooks/useApiData'
import { recipeToolPath } from '../../recipe-tool/recipeToolRoutes'
import './feedbackInbox.css'

/** Status names as admins triage them. */
const STATUS_LABELS: Record<FeedbackStatus, string> = {
  NEW: 'New',
  IN_REVIEW: 'In review',
  PLANNED: 'Planned',
  RESOLVED: 'Resolved',
  CLOSED: 'Closed',
}
const PAGE_SIZE = 25

/**
 * Admin → Feedback: every report users sent, newest first, filtered by type and status. Opening one shows its
 * details, context and screenshot; admins set its status and write the reply its author sees in Settings.
 * `?id=` opens a report directly (the notification email links there).
 */
export default function FeedbackInboxPage() {
  const [params, setParams] = useSearchParams()
  const selectedId = params.get('id')
  const [types, setTypes] = useState<FeedbackType[]>([])
  const [statuses, setStatuses] = useState<FeedbackStatus[]>(['NEW', 'IN_REVIEW'])
  const [page, setPage] = useState(0)
  const [version, setVersion] = useState(0)

  const key = `feedback-inbox:${types.join(',')}:${statuses.join(',')}:${page}:${version}`
  const inbox = useApiData(key, () => FeedbackApi.list({ types, statuses, page, size: PAGE_SIZE }))

  const toggle = <T,>(list: T[], value: T) => (list.includes(value) ? list.filter(item => item !== value) : [...list, value])
  const select = (id: string | null) => setParams(current => {
    const next = new URLSearchParams(current)
    if (id) next.set('id', id)
    else next.delete('id')
    return next
  })

  const pages = inbox.data ? Math.max(1, Math.ceil(inbox.data.total / PAGE_SIZE)) : 1

  return (
    <div className="vk-page feedback-inbox">
      <header className="feedback-inbox-header">
        <h1>Feedback</h1>
        <p className="feedback-inbox-muted">Bugs, ideas and complaints users sent from the app.</p>
      </header>

      <div className="feedback-inbox-filters" role="group" aria-label="Filters">
        <span className="feedback-inbox-filter-label">Status</span>
        {FEEDBACK_STATUSES.map(status => (
          <button
            key={status}
            type="button"
            className={`vk-chip feedback-inbox-chip${statuses.includes(status) ? ' is-on' : ''}`}
            aria-pressed={statuses.includes(status)}
            onClick={() => { setStatuses(current => toggle(current, status)); setPage(0) }}
          >
            {STATUS_LABELS[status]}
          </button>
        ))}
        <span className="feedback-inbox-filter-label">Type</span>
        {FEEDBACK_TYPES.map(type => (
          <button
            key={type}
            type="button"
            className={`vk-chip feedback-inbox-chip${types.includes(type) ? ' is-on' : ''}`}
            aria-pressed={types.includes(type)}
            onClick={() => { setTypes(current => toggle(current, type)); setPage(0) }}
          >
            {FEEDBACK_TYPE_LABELS[type]}
          </button>
        ))}
      </div>

      <div className={`feedback-inbox-layout${selectedId ? ' has-selection' : ''}`}>
        <section className="feedback-inbox-list" aria-label="Reports">
          {inbox.error && <ErrorState message={inbox.error} onRetry={inbox.reload} compact />}
          {inbox.loading && !inbox.data && <p className="feedback-inbox-muted">Loading…</p>}
          {inbox.data && inbox.data.items.length === 0 && (
            <EmptyState icon="📭" title="No reports" text="Nothing matches these filters." />
          )}
          {inbox.data && inbox.data.items.length > 0 && (
            <>
              <ul>
                {inbox.data.items.map(item => (
                  <li key={item.id}>
                    <button
                      type="button"
                      className={`feedback-inbox-row${item.id === selectedId ? ' is-selected' : ''}`}
                      onClick={() => select(item.id)}
                    >
                      <span className="feedback-inbox-row-type">{FEEDBACK_TYPE_LABELS[item.type]}</span>
                      <strong>{item.title}</strong>
                      <span className={`vk-chip feedback-inbox-status is-${item.status.toLowerCase()}`}>{STATUS_LABELS[item.status]}</span>
                      <span className="feedback-inbox-muted feedback-inbox-row-date">
                        {formatDateTime(item.createdAt)}{item.hasScreenshot ? ' · 📎' : ''}
                      </span>
                    </button>
                  </li>
                ))}
              </ul>
              <div className="feedback-inbox-pager">
                <button type="button" className="vk-btn vk-btn-secondary vk-btn-sm" disabled={page === 0} onClick={() => setPage(page - 1)}>
                  ← Newer
                </button>
                <span className="feedback-inbox-muted">Page {page + 1} of {pages} · {inbox.data.total} reports</span>
                <button type="button" className="vk-btn vk-btn-secondary vk-btn-sm" disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>
                  Older →
                </button>
              </div>
            </>
          )}
        </section>

        {selectedId && (
          <FeedbackDetail
            key={selectedId}
            id={selectedId}
            onClose={() => select(null)}
            onChanged={() => setVersion(count => count + 1)}
          />
        )}
      </div>
    </div>
  )
}

function FeedbackDetail({ id, onClose, onChanged }: { id: string; onClose: () => void; onChanged: () => void }) {
  const { notifySuccess, notifyError } = useNotifications()
  const report = useApiData(`feedback-report:${id}`, () => FeedbackApi.get(id))

  if (report.error) {
    return (
      <aside className="feedback-inbox-detail">
        <ErrorState title="Report couldn’t be opened" message={report.error} onRetry={report.reload} compact />
        <button type="button" className="vk-btn vk-btn-ghost vk-btn-sm" onClick={onClose}>Close</button>
      </aside>
    )
  }
  if (!report.data) {
    return <aside className="feedback-inbox-detail"><p className="feedback-inbox-muted">Loading…</p></aside>
  }
  return (
    <FeedbackDetailLoaded
      report={report.data}
      onClose={onClose}
      onSaved={(updated) => {
        report.mutate(() => updated)
        onChanged()
        notifySuccess('Report updated.')
      }}
      onError={(error) => notifyError(errorMessage(error, 'Couldn’t update the report'))}
    />
  )
}

function FeedbackDetailLoaded({ report, onClose, onSaved, onError }: {
  report: AdminFeedback
  onClose: () => void
  onSaved: (updated: AdminFeedback) => void
  onError: (error: unknown) => void
}) {
  const [status, setStatus] = useState<FeedbackStatus>(report.status)
  const [reply, setReply] = useState(report.adminReply ?? '')
  const [saving, setSaving] = useState(false)
  const screenshotUrl = useScreenshotUrl(report.hasScreenshot ? report.id : null)
  const dirty = status !== report.status || reply.trim() !== (report.adminReply ?? '')

  const save = async () => {
    setSaving(true)
    try {
      onSaved(await FeedbackApi.update(report.id, { status, adminReply: reply }))
    } catch (error) {
      onError(error)
    } finally {
      setSaving(false)
    }
  }

  return (
    <aside className="feedback-inbox-detail" aria-label="Report">
      <div className="feedback-inbox-detail-head">
        <span>{FEEDBACK_TYPE_LABELS[report.type]}</span>
        <button type="button" className="vk-btn vk-btn-ghost vk-btn-sm" onClick={onClose} aria-label="Close report">✕</button>
      </div>
      <h2>{report.title}</h2>
      <p className="feedback-inbox-muted">
        User #{report.userId} · {formatDateTime(report.createdAt)}
        {report.recipeId != null && <> · <Link to={recipeToolPath(report.recipeId, 'process')}>Recipe #{report.recipeId}</Link></>}
      </p>
      <p className="feedback-inbox-description">{report.description}</p>

      {screenshotUrl && (
        <a href={screenshotUrl} target="_blank" rel="noopener noreferrer" className="feedback-inbox-screenshot">
          <img src={screenshotUrl} alt="Screenshot attached to the report" />
        </a>
      )}

      {Object.keys(report.context ?? {}).length > 0 && (
        <dl className="feedback-inbox-context">
          {Object.entries(report.context).map(([key, value]) => (
            <div key={key}>
              <dt>{CONTEXT_LABELS[key] ?? key}</dt>
              <dd>{value}</dd>
            </div>
          ))}
        </dl>
      )}

      <div className="feedback-inbox-triage">
        <label>
          <span>Status</span>
          <select className="flow-editor-input" value={status} onChange={event => setStatus(event.target.value as FeedbackStatus)}>
            {FEEDBACK_STATUSES.map(value => <option key={value} value={value}>{STATUS_LABELS[value]}</option>)}
          </select>
        </label>
        <label>
          <span>Reply to the user <small>(shown in their Settings)</small></span>
          <textarea className="flow-editor-input" rows={4} maxLength={2000} value={reply} onChange={event => setReply(event.target.value)} />
        </label>
        <button type="button" className="vk-btn vk-btn-primary" disabled={!dirty || saving} onClick={() => void save()}>
          {saving ? 'Saving…' : 'Save'}
        </button>
      </div>
    </aside>
  )
}

/** An object URL for the report's screenshot (fetched with the admin's token), revoked when no longer shown. */
function useScreenshotUrl(id: string | null): string | null {
  const [loaded, setLoaded] = useState<{ id: string; url: string } | null>(null)
  useEffect(() => {
    if (!id) return
    let url: string | null = null
    let active = true
    FeedbackApi.screenshot(id)
      .then(blob => {
        if (!active) return
        url = URL.createObjectURL(blob)
        setLoaded({ id, url })
      })
      .catch(() => undefined)
    return () => {
      active = false
      if (url) URL.revokeObjectURL(url)
    }
  }, [id])
  return loaded && loaded.id === id ? loaded.url : null
}
