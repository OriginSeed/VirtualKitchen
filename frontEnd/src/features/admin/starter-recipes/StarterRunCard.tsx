import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { useConfirm } from '../../../shared/components/confirm/confirmContext'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { ErrorState } from '../../../shared/components/page'
import { errorMessage } from '../../../shared/errors'
import { formatDateTime } from '../../../shared/format/date'
import { plural } from '../../../shared/format/number'
import { useApiData } from '../../../shared/hooks/useApiData'
import { formatBytes, formatCost } from '../ai-analytics/model/analyticsFormat'
import { StarterRecipesApi, type RunDish, type StarterRun } from './starterRecipesApi'
import { byRegion, countOf, dishText, formatSeconds, runActions, runPercent, runSummary, runTitle } from './starterRun'
import { useRunUpdates } from './useRunUpdates'

/** One run: how far it is, its dishes, and what can be done with it. An earlier run opens with a click. */
export default function StarterRunCard({ run, onRun }: { run: StarterRun; onRun: (run: StarterRun) => void }) {
  const { notifySuccess, notifyError } = useNotifications()
  const confirm = useConfirm()
  const [opened, setOpened] = useState(false)
  const [busy, setBusy] = useState(false)
  const open = opened || run.active
  useRunUpdates(run, onRun)

  // The list of runs comes without dishes.
  const details = useApiData(open && !run.dishes ? `starter-run:${run.id}` : null, () => StarterRecipesApi.run(run.id))
  useEffect(() => { if (details.data && !run.dishes) onRun(details.data) }, [details.data, onRun, run.dishes])

  const act = async (action: () => Promise<StarterRun>, failure: string, done?: string) => {
    setBusy(true)
    try {
      onRun(await action())
      if (done) notifySuccess(done)
    } catch (error) {
      notifyError(errorMessage(error, failure))
    } finally {
      setBusy(false)
    }
  }
  const published = countOf(run, 'PUBLISHED')
  const makePrivate = async () => {
    if (!(await confirm({
      title: published === 1 ? 'Make 1 recipe private?' : `Make ${published} recipes private?`,
      message: 'Nobody else can open them any more. The recipes stay in your account.',
      confirmLabel: 'Make private',
    }))) return
    await act(() => StarterRecipesApi.makePrivate(run.id), 'Couldn’t make the recipes private', 'The recipes are private again.')
  }
  const retry = (dishId?: string) => act(() => StarterRecipesApi.retry(run.id, dishId), 'Couldn’t try again')

  const actions = runActions(run)
  const percent = runPercent(run)
  const summary = runSummary(run)
  return (
    <article className="starter-run" aria-label={runTitle(run)}>
      <header className="starter-run-head">
        <div>
          <h2>{runTitle(run)}</h2>
          <p className="admin-list-muted">{formatDateTime(run.createdAt)}{run.wishes ? ` · ${run.wishes}` : ''}</p>
        </div>
        <strong className="starter-run-count">{published} of {run.total} public</strong>
      </header>

      {run.active && (
        <div className="starter-run-progress" role="progressbar" aria-label="Progress" aria-valuemin={0} aria-valuemax={100} aria-valuenow={percent}>
          <span style={{ width: `${percent}%` }} />
        </div>
      )}
      {summary && <p className="starter-run-summary" role="status">{summary}</p>}

      <div className="starter-run-actions">
        {!run.active && (
          <button type="button" className="vk-btn vk-btn-secondary vk-btn-sm" aria-expanded={open} onClick={() => setOpened(!opened)}>
            {open ? 'Hide recipes' : 'Show recipes'}
          </button>
        )}
        {actions.stop && (
          <button type="button" className="vk-btn vk-btn-secondary vk-btn-sm" disabled={busy}
            title="Recipes already being made are finished"
            onClick={() => void act(() => StarterRecipesApi.stop(run.id), 'Couldn’t stop the run', 'Stopped. Recipes already being made are finished.')}>Stop</button>
        )}
        {actions.resume && (
          <button type="button" className="vk-btn vk-btn-primary vk-btn-sm" disabled={busy}
            onClick={() => void act(() => StarterRecipesApi.resume(run.id), 'Couldn’t go on with the run')}>Go on with the rest</button>
        )}
        {actions.retry > 1 && (
          <button type="button" className="vk-btn vk-btn-secondary vk-btn-sm" disabled={busy} onClick={() => void retry()}>Try {actions.retry} again</button>
        )}
        {open && actions.makePrivate && (
          <button type="button" className="vk-btn vk-btn-ghost vk-btn-sm" disabled={busy} onClick={() => void makePrivate()}>Make all private</button>
        )}
      </div>

      {open && !run.dishes && (details.error
        ? <ErrorState title="Couldn’t load the recipes" message={details.error} onRetry={details.reload} compact />
        : <p className="admin-list-muted" role="status">Loading…</p>)}
      {open && run.dishes && (
        <>
          {byRegion(run.dishes).map((group) => (
            <section key={group.region ?? ''} className="starter-dishes" aria-label={group.region ?? run.country}>
              {group.region && <h3>{group.region}</h3>}
              <ul>
                {group.dishes.map((dish) => (
                  <DishRow key={dish.id} dish={dish} run={run} busy={busy} onRetry={() => void retry(dish.id)} />
                ))}
              </ul>
            </section>
          ))}
          {!run.active && <RunNumbers run={run} />}
        </>
      )}
    </article>
  )
}

function DishRow({ dish, run, busy, onRetry }: { dish: RunDish; run: StarterRun; busy: boolean; onRetry: () => void }) {
  return (
    <li className={`starter-dish is-${dish.status.toLowerCase().replace('_', '-')}`}>
      <strong>{dish.name}</strong>
      <span className="starter-dish-state">{dishText(dish, run)}</span>
      <span className="starter-dish-actions">
        {dish.retryable && <button type="button" className="vk-btn vk-btn-secondary vk-btn-sm" disabled={busy} onClick={onRetry}>Try again</button>}
        {dish.recipeId !== null && (
          <Link className="vk-btn vk-btn-ghost vk-btn-sm" to={`/kitchen/recipes/${dish.recipeId}/tool`} aria-label={`Open ${dish.name}`}>Open</Link>
        )}
      </span>
    </li>
  )
}

/** What the run measured. Loaded when asked for: only a load test needs it. */
function RunNumbers({ run }: { run: StarterRun }) {
  const [shown, setShown] = useState(false)
  const numbers = useApiData(shown ? `starter-numbers:${run.id}:${run.finishedAt}` : null, () => StarterRecipesApi.numbers(run.id))
  const data = numbers.data
  return (
    <details className="starter-numbers" onToggle={(event) => setShown(event.currentTarget.open)}>
      <summary>Numbers of this run</summary>
      {numbers.error && <ErrorState title="Couldn’t load the numbers" message={numbers.error} onRetry={numbers.reload} compact />}
      {numbers.loading && !data && <p className="admin-list-muted" role="status">Loading…</p>}
      {data && (
        <>
          <p>
            {formatSeconds(data.seconds)} in all, {data.recipesPerMinute.toFixed(1)} recipes per minute.
            {' '}⚡ {data.creditsSpent} credits, {formatCost(data.dollars)}, {plural(data.files, 'file')} with {formatBytes(data.storedBytes)}.
          </p>
          <p>
            {plural(data.aiRequests, 'AI request')}: {data.failedRequests} failed, {data.retries} sent again, {data.slowedDown} refused
            as too many at once, {data.secondModel} answered by a second model.
          </p>
          <div className="starter-numbers-table">
            <table>
              <thead>
                <tr><th scope="col">Stage</th><th scope="col">Done</th><th scope="col">Waited (slowest)</th><th scope="col">Worked (slowest)</th></tr>
              </thead>
              <tbody>
                {data.stages.map((stage) => (
                  <tr key={stage.name}>
                    <th scope="row">{stage.name}</th>
                    <td>{stage.count}</td>
                    <td>{formatSeconds(stage.typicalWait)} ({formatSeconds(stage.slowestWait)})</td>
                    <td>{formatSeconds(stage.typicalWork)} ({formatSeconds(stage.slowestWork)})</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
    </details>
  )
}
