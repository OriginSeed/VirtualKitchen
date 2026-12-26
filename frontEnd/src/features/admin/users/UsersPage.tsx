import { useRef, useState, type FormEvent } from 'react'
import { useSearchParams } from 'react-router-dom'
import { formatRupees } from '../../../api'
import { useConfirm } from '../../../shared/components/confirm/confirmContext'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { EmptyState, ErrorState, PageHeader } from '../../../shared/components/page'
import { CREDIT_CHANGE_LABELS, PURCHASE_STATUS_LABELS } from '../../../shared/credits/creditLabels'
import { creditsChanged } from '../../../shared/credits/creditSignal'
import { errorMessage } from '../../../shared/errors'
import { formatDate, formatDateTime } from '../../../shared/format/date'
import { useApiData } from '../../../shared/hooks/useApiData'
import AdminPager from '../layout/AdminPager'
import { AdminUsersApi, type AdminUser, type AdminUserDetails } from './adminUsersApi'
import { MAX_CREDIT_CHANGE, parseCreditAmount } from './creditAmount'
import '../layout/adminList.css'
import './UsersPage.css'

const PAGE_SIZE = 25

/**
 * Admin → Users: find someone by name, email or id, then see and change their credits and look at their purchases.
 * `?user=` opens one directly. What is searched for stays out of the address: it is often an email.
 */
export default function UsersPage() {
  const [params, setParams] = useSearchParams()
  const selectedId = Number(params.get('user')) || null
  const [text, setText] = useState('')
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(0)
  const users = useApiData(`admin-users:${page}:${search}`, () => AdminUsersApi.search(search, page, PAGE_SIZE))

  const find = (wanted: string) => {
    setSearch(wanted.trim())
    setPage(0)
  }
  const submit = (event: FormEvent) => {
    event.preventDefault()
    find(text)
  }
  const select = (id: number | null) => setParams(id === null ? {} : { user: String(id) })

  return (
    <div className="vk-page admin-list-page">
      <PageHeader title="Users" subtitle="Find someone to see their credits and purchases, or to give them credits." />

      <form className="admin-users-search" role="search" onSubmit={submit}>
        <input type="search" className="flow-editor-input" value={text} maxLength={200} placeholder="Name, email or user number"
          aria-label="Find a user by name, email or user number"
          onChange={(event) => {
            setText(event.target.value)
            if (!event.target.value) find('')
          }} />
        <button type="submit" className="vk-btn vk-btn-primary">Find</button>
      </form>

      <div className={`admin-list-layout${selectedId ? ' has-selection' : ''}`}>
        <section className="admin-list" aria-label="Users">
          {users.error && <ErrorState message={users.error} onRetry={users.reload} compact />}
          {users.loading && !users.data && <p className="admin-list-muted" role="status">Loading…</p>}
          {users.data?.items.length === 0 && <EmptyState icon="🔍" title="Nobody found" text="Try part of a name or an email." compact />}
          {users.data && users.data.items.length > 0 && (
            <>
              <ul>
                {users.data.items.map((user) => (
                  <li key={user.id}>
                    <button type="button" className={`admin-list-row${user.id === selectedId ? ' is-selected' : ''}`}
                      aria-pressed={user.id === selectedId} onClick={() => select(user.id)}>
                      <span className="admin-list-muted">#{user.id}</span>
                      <strong>{user.name || user.email}</strong>
                      {user.userType === 'ADMIN' ? <span className="vk-chip">Admin</span> : <span />}
                      <span className="admin-list-muted admin-list-row-more">{user.email}</span>
                    </button>
                  </li>
                ))}
              </ul>
              <AdminPager page={page} pageSize={PAGE_SIZE} total={users.data.total} noun="user" onPage={setPage} />
            </>
          )}
        </section>

        {selectedId && <UserDetails key={selectedId} id={selectedId} onClose={() => select(null)} />}
      </div>
    </div>
  )
}

function UserDetails({ id, onClose }: { id: number; onClose: () => void }) {
  const details = useApiData(`admin-user:${id}`, () => AdminUsersApi.get(id))
  const changed = () => {
    details.reload()
    // It may be the admin's own balance, which the top bar shows.
    creditsChanged()
  }

  return (
    <aside className="admin-list-detail" aria-label="User">
      <div className="admin-list-detail-head">
        <span>User #{id}</span>
        <button type="button" className="vk-btn vk-btn-ghost vk-btn-sm" onClick={onClose} aria-label="Close user">✕</button>
      </div>
      {details.error && <ErrorState title="Couldn’t open this user" message={details.error} onRetry={details.reload} compact />}
      {details.loading && !details.data && <p className="admin-list-muted" role="status">Loading…</p>}
      {details.data && (
        <>
          <UserProfile user={details.data.user} />
          <UserCredits details={details.data} onChanged={changed} />
          <Purchases purchases={details.data.purchases} />
          <CreditChanges changes={details.data.creditChanges} />
        </>
      )}
    </aside>
  )
}

function UserProfile({ user }: { user: AdminUser }) {
  const facts = [
    user.userType === 'ADMIN' && 'Admin',
    user.status && user.status !== 'ACTIVE' && user.status.toLowerCase(),
    !user.emailVerified && 'email not confirmed',
    user.createdAt && `joined ${formatDate(user.createdAt)}`,
    user.lastLoginAt && `last signed in ${formatDate(user.lastLoginAt)}`,
  ].filter(Boolean)
  return (
    <div>
      <h2>{user.name || user.email}</h2>
      <p className="admin-list-muted admin-users-email">{user.email}</p>
      <p className="admin-list-muted">{facts.join(' · ')}</p>
    </div>
  )
}

function UserCredits({ details: { user, credits }, onChanged }: { details: AdminUserDetails; onChanged: () => void }) {
  const [text, setText] = useState('')
  const [busy, setBusy] = useState(false)
  const { notifySuccess, notifyError } = useNotifications()
  const confirm = useConfirm()
  const amount = parseCreditAmount(text)
  /** The change that failed last. Trying it again must not give the credits twice if only the answer got lost. */
  const unanswered = useRef<{ signed: number; requestId: string } | null>(null)
  const name = user.name || user.email

  const change = async (signed: number) => {
    if (signed < 0 && !(await confirm({
      title: `Take ${-signed} credits from ${name}?`,
      message: 'They can’t use these credits any more. You can give them back later.',
      confirmLabel: 'Take credits',
    }))) return
    setBusy(true)
    const request = unanswered.current?.signed === signed ? unanswered.current : { signed, requestId: crypto.randomUUID() }
    unanswered.current = request
    try {
      const { availableBalance } = await AdminUsersApi.changeCredits(user.id, signed, request.requestId)
      unanswered.current = null
      notifySuccess(`${signed > 0 ? `Gave ${name} ${signed}` : `Took ${-signed}`} credits. New balance: ${availableBalance}.`)
      setText('')
      onChanged()
    } catch (error) {
      notifyError(errorMessage(error, 'Couldn’t change the credits'))
    } finally {
      setBusy(false)
    }
  }

  return (
    <section className="admin-users-credits" aria-label="Credits">
      <p className="admin-users-balance">
        <strong>⚡ {credits ? credits.available.toLocaleString('en-IN') : '–'}</strong>
        <span className="admin-list-muted">
          {credits
            ? [credits.reserved > 0 && `${credits.reserved} held by running AI work`, `${credits.purchased} bought in total`].filter(Boolean).join(' · ')
            : 'Nothing used yet. They get the welcome credits the first time they need some.'}
        </span>
      </p>
      <form onSubmit={(event) => { event.preventDefault(); if (amount) void change(amount) }}>
        <label htmlFor="credit-amount">Credits</label>
        <input id="credit-amount" className="flow-editor-input" inputMode="numeric" value={text} placeholder="50" autoComplete="off"
          aria-invalid={text.trim() !== '' && amount === null} aria-describedby="credit-amount-hint"
          onChange={(event) => setText(event.target.value)} />
        <button type="submit" className="vk-btn vk-btn-primary" disabled={!amount || busy}>Give</button>
        <button type="button" className="vk-btn vk-btn-secondary" disabled={!amount || busy || !credits}
          onClick={() => { if (amount) void change(-amount) }}>Take</button>
      </form>
      <p id="credit-amount-hint" className="admin-list-muted" role="status">
        {text.trim() !== '' && amount === null ? `Enter a whole number from 1 to ${MAX_CREDIT_CHANGE.toLocaleString('en-IN')}.` : ''}
      </p>
    </section>
  )
}

function Purchases({ purchases }: { purchases: AdminUserDetails['purchases'] }) {
  if (purchases.length === 0) return <p className="admin-list-muted">No purchases.</p>
  return (
    <section>
      <h3>Purchases</h3>
      <ul className="admin-users-lines">
        {purchases.map((purchase) => (
          <li key={purchase.id}>
            <span>{purchase.packLabel} · ⚡ {purchase.credits}<small>{formatDateTime(purchase.createdAt)}</small></span>
            <span>{formatRupees(purchase.amountPaise)}<small>{PURCHASE_STATUS_LABELS[purchase.status]}</small></span>
          </li>
        ))}
      </ul>
    </section>
  )
}

function CreditChanges({ changes }: { changes: AdminUserDetails['creditChanges'] }) {
  if (changes.length === 0) return null
  return (
    <details>
      <summary>Latest credit changes ({changes.length})</summary>
      <ul className="admin-users-lines">
        {changes.map((change) => (
          <li key={change.id}>
            <span>{CREDIT_CHANGE_LABELS[change.type] ?? change.type}<small>{formatDateTime(change.createdAt)}</small></span>
            <span>{change.amount > 0 ? '+' : '−'}{Math.abs(change.amount)}<small>{change.balanceAfter} left</small></span>
          </li>
        ))}
      </ul>
    </details>
  )
}
