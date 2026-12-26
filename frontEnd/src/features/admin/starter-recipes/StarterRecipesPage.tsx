import { useCallback, useMemo, useRef, useState, type FormEvent } from 'react'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { ErrorState, PageHeader } from '../../../shared/components/page'
import { creditsChanged } from '../../../shared/credits/creditSignal'
import { errorMessage } from '../../../shared/errors'
import { plural } from '../../../shared/format/number'
import { useApiData } from '../../../shared/hooks/useApiData'
import { StarterRecipesApi, type DishSearch, type FoundDish, type StarterRun, type StarterSettings } from './starterRecipesApi'
import { byRegion, costText, newDishes, parseRegions, searchProblem } from './starterRun'
import StarterRunCard from './StarterRunCard'
import '../layout/adminList.css'
import './StarterRecipesPage.css'

/** Admin → Starter recipes: AI picks the top dishes of a place, makes them all and publishes them. */
export default function StarterRecipesPage() {
  const settings = useApiData('starter-settings', StarterRecipesApi.settings)
  const runs = useApiData('starter-runs', StarterRecipesApi.runs)
  const [found, setFound] = useState<{ search: DishSearch; dishes: FoundDish[] } | null>(null)

  const { mutate: changeRuns } = runs
  const { reload: reloadSettings } = settings
  const takeRun = useCallback((run: StarterRun) => {
    changeRuns((list) => (list.some((known) => known.id === run.id) ? list.map((known) => (known.id === run.id ? run : known)) : [run, ...list]))
    // The balance here only matters once another run can start.
    if (!run.active) reloadSettings()
  }, [changeRuns, reloadSettings])

  const active = runs.data?.some((run) => run.active) ?? false
  return (
    <div className="vk-page admin-list-page">
      <PageHeader title="Starter recipes" subtitle="AI picks the top dishes of a place, makes the recipes and publishes them." />

      {settings.error && !settings.data && <ErrorState message={settings.error} onRetry={settings.reload} compact />}
      {settings.data?.problem && <p className="starter-problem" role="alert">{settings.data.problem}</p>}
      {/* One run at a time: the next one is planned when this one is done. */}
      {settings.data && runs.data && !active && (
        <>
          <DishSearchForm settings={settings.data} hidden={found !== null} onFound={(search, dishes) => {
            setFound({ search, dishes })
            creditsChanged()
            settings.reload()
          }} />
          {found && (
            <DishPicker {...found} settings={settings.data} onBack={() => setFound(null)} onStarted={(run) => {
              setFound(null)
              takeRun(run)
            }} />
          )}
        </>
      )}

      {runs.error && !runs.data && <ErrorState title="Couldn’t load the runs" message={runs.error} onRetry={runs.reload} compact />}
      {(settings.loading || runs.loading) && !runs.data && <p className="vk-loading-text" role="status">Loading…</p>}
      {runs.data?.map((run) => <StarterRunCard key={run.id} run={run} onRun={takeRun} />)}
    </div>
  )
}

/** Stays filled in while the dishes are looked at, so the search can be changed. */
function DishSearchForm({ settings, hidden, onFound }: {
  settings: StarterSettings
  hidden: boolean
  onFound: (search: DishSearch, dishes: FoundDish[]) => void
}) {
  const [country, setCountry] = useState('')
  const [regionText, setRegionText] = useState('')
  const [perRegion, setPerRegion] = useState('10')
  const [wishes, setWishes] = useState('')
  const [searching, setSearching] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const regions = parseRegions(regionText)
  const problem = searchProblem(country, regions, Number(perRegion), settings.maxPerRun)

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    if (searching) return
    if (problem) {
      setError(problem)
      return
    }
    setSearching(true)
    setError(null)
    const search: DishSearch = { country: country.trim(), regions, perRegion: Number(perRegion), wishes: wishes.trim() }
    try {
      onFound(search, await StarterRecipesApi.findDishes(search, crypto.randomUUID()))
    } catch (cause) {
      setError(errorMessage(cause, 'Couldn’t find dishes. Please try again.'))
    } finally {
      setSearching(false)
    }
  }

  return (
    <form className="starter-panel starter-form" hidden={hidden} onSubmit={submit} noValidate>
      <label>
        <span>Country</span>
        <input className="flow-editor-input" value={country} maxLength={60} placeholder="India" autoComplete="off"
          onChange={(event) => setCountry(event.target.value)} />
      </label>
      <label>
        <span>Regions <small>(optional)</small></span>
        <input className="flow-editor-input" value={regionText} placeholder="Punjab, Kerala" autoComplete="off"
          onChange={(event) => setRegionText(event.target.value)} />
      </label>
      <label>
        <span>{regions.length > 0 ? 'Recipes per region' : 'Recipes'}</span>
        <input type="number" className="flow-editor-input" value={perRegion} min={1} max={settings.maxPerRun} inputMode="numeric"
          onChange={(event) => setPerRegion(event.target.value)} />
      </label>
      <label className="starter-form-wide">
        <span>Anything else? <small>(optional)</small></span>
        <input className="flow-editor-input" value={wishes} maxLength={300} placeholder="Vegetarian only, no desserts" autoComplete="off"
          onChange={(event) => setWishes(event.target.value)} />
      </label>
      <div className="starter-form-end">
        {error && <p className="starter-error" role="alert">{error}</p>}
        <button type="submit" className="vk-btn vk-btn-primary" disabled={searching || settings.problem !== null}>
          {searching ? 'Finding dishes…' : `Find dishes · ⚡ ${settings.creditsPerSearch}`}
        </button>
      </div>
    </form>
  )
}

/** The last moment before credits are spent: every new dish is ticked, and what doesn't belong can be left out. */
function DishPicker({ search, dishes, settings, onBack, onStarted }: {
  search: DishSearch
  dishes: FoundDish[]
  settings: StarterSettings
  onBack: () => void
  onStarted: (run: StarterRun) => void
}) {
  const { notifyError } = useNotifications()
  const [left, setLeft] = useState<ReadonlySet<FoundDish>>(new Set())
  const [starting, setStarting] = useState(false)
  /** The start that failed last: sent again with its id, it can't start a second run. */
  const lastTry = useRef<{ chosen: string; requestId: string } | null>(null)
  const chosen = useMemo(() => newDishes(dishes).filter((dish) => !left.has(dish)), [dishes, left])
  const wanted = Math.max(1, search.regions.length) * search.perRegion

  const toggle = (dish: FoundDish) => setLeft((current) => {
    const next = new Set(current)
    if (!next.delete(dish)) next.add(dish)
    return next
  })
  const start = async () => {
    setStarting(true)
    const names = JSON.stringify(chosen.map((dish) => dish.name))
    if (lastTry.current?.chosen !== names) lastTry.current = { chosen: names, requestId: crypto.randomUUID() }
    try {
      onStarted(await StarterRecipesApi.start(search, chosen, lastTry.current.requestId))
    } catch (error) {
      notifyError(errorMessage(error, 'Couldn’t start the run'))
      setStarting(false)
    }
  }

  return (
    <section className="starter-panel" aria-label="Dishes found">
      <header className="starter-run-head">
        <div>
          <h2>{plural(dishes.length, 'dish', 'dishes')} from {search.country}</h2>
          {dishes.length < wanted && <p className="admin-list-muted">AI found no more that fit. You asked for {wanted}.</p>}
        </div>
        <button type="button" className="vk-btn vk-btn-ghost vk-btn-sm" disabled={starting} onClick={onBack}>Change search</button>
      </header>
      {byRegion(dishes).map((group) => (
        <fieldset key={group.region ?? ''} className="starter-choice">
          <legend className={group.region ? undefined : 'vk-sr-only'}>{group.region ?? search.country}</legend>
          {group.dishes.map((dish) => (
            <label key={dish.name} className={dish.alreadyPublic ? 'is-public' : undefined}>
              <input type="checkbox" checked={!dish.alreadyPublic && !left.has(dish)} disabled={dish.alreadyPublic || starting}
                onChange={() => toggle(dish)} />
              <strong>{dish.name}</strong>
              <span className="admin-list-muted">{dish.alreadyPublic ? 'Already public' : dish.description}</span>
            </label>
          ))}
        </fieldset>
      ))}
      <div className="starter-form-end">
        <p>{chosen.length === 0 ? 'Choose at least one new dish.' : costText(chosen.length, settings)}</p>
        <button type="button" className="vk-btn vk-btn-primary" disabled={starting || chosen.length === 0} onClick={() => void start()}>
          {starting ? 'Starting…' : `Make and publish ${chosen.length}`}
        </button>
      </div>
    </section>
  )
}
