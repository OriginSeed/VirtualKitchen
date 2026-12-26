import { useMemo, useRef, useState, type FormEvent } from 'react'
import { CatalogApi, type CatalogItem, type InventoryItem, type NewPantryItem } from '../../../api'
import BottomSheet from '../../../shared/components/BottomSheet'
import { ErrorState } from '../../../shared/components/page'
import { errorMessage } from '../../../shared/errors'
import { useFeedback } from '../../../shared/feedback/feedbackContext'
import { useApiData } from '../../../shared/hooks/useApiData'
import type { UnitType } from '../../../types/kitchen'
import CatalogItemImage from '../components/CatalogItemImage'
import AmountFields from './AmountFields'
import {
  amountText, convertAmount, ITEM_TYPE_OF, parseAmount, searchCatalog, startAmount, startUnit, type PantryKind,
} from './pantryModel'

interface AddPantryItemsProps {
  kind: PantryKind
  /** What is there already: shown next to a result, and its unit is offered first. */
  owned: InventoryItem[]
  onAdd: (items: NewPantryItem[], requestId: string) => Promise<void>
  onClose: () => void
}

type Picked = { item: CatalogItem; amount: string; unit: UnitType }

const NO_ITEMS: CatalogItem[] = []

const NOUN = { ingredients: { one: 'ingredient', many: 'ingredients' }, equipment: { one: 'item', many: 'items' } }

/** Finds things in the catalog and adds them to the pantry: search, pick as many as needed, set amounts, add. */
export default function AddPantryItems({ kind, owned, onAdd, onClose }: AddPantryItemsProps) {
  const catalog = useApiData(`catalog-${kind}`, () => (kind === 'ingredients' ? CatalogApi.getIngredients() : CatalogApi.getEquipment()))
  const items = catalog.data ?? NO_ITEMS
  const [search, setSearch] = useState('')
  const resultsRef = useRef<HTMLUListElement>(null)
  const [picked, setPicked] = useState<Picked[]>([])
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)
  /** The last list sent and its id: the same list tried again after a failure isn't added twice. */
  const lastTry = useRef<{ list: string; requestId: string } | null>(null)
  const { openFeedback } = useFeedback()

  const pickedIds = useMemo(() => new Set(picked.map((entry) => entry.item.id)), [picked])
  const ownedById = useMemo(() => new Map(owned.map((item) => [item.itemId, item])), [owned])
  const results = useMemo(
    () => searchCatalog(items.filter((item) => !pickedIds.has(item.id)), search),
    [items, pickedIds, search],
  )
  const ready = picked.length > 0 && picked.every((entry) => parseAmount(entry.amount) !== null)
  const fallbackIcon = kind === 'ingredients' ? '🥕' : '🍳'
  const missing = items.length === 0 ? 'There is nothing to pick yet.' : results.length === 0 ? 'Nothing found.'
    : search.trim() ? 'Can’t find it?' : null

  const searchFor = (text: string) => {
    setSearch(text)
    // Other results: start at the best match again.
    if (text !== search) resultsRef.current?.scrollTo(0, 0)
  }
  const pick = (item: CatalogItem) => {
    const unit = kind === 'equipment' ? 'COUNT' : startUnit(item, ownedById.get(item.id))
    setPicked((current) => [...current, { item, unit, amount: String(startAmount(unit)) }])
    searchFor('')
    setError(null)
  }
  const change = (id: number, patch: Partial<Picked>) =>
    setPicked((current) => current.map((entry) => (entry.item.id === id ? { ...entry, ...patch } : entry)))
  const changeUnit = (entry: Picked, unit: UnitType) => {
    const converted = convertAmount(parseAmount(entry.amount) ?? 0, entry.unit, unit)
    change(entry.item.id, { unit, amount: String(converted || startAmount(unit)) })
  }

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    if (!ready || saving) return
    setSaving(true)
    setError(null)
    try {
      const adding = picked.map((entry) => ({
        itemType: ITEM_TYPE_OF[kind],
        itemId: entry.item.id,
        quantity: parseAmount(entry.amount) ?? 0,
        unit: entry.unit,
      }))
      const list = JSON.stringify(adding)
      if (lastTry.current?.list !== list) lastTry.current = { list, requestId: crypto.randomUUID() }
      await onAdd(adding, lastTry.current.requestId)
      onClose()
    } catch (cause) {
      setError(errorMessage(cause, 'Could not add these. Please try again.'))
      setSaving(false)
    }
  }

  return (
    <BottomSheet
      title={`Add ${kind}`}
      // Closed halfway, nobody would hear whether they were added.
      onClose={() => { if (!saving) onClose() }}
      footer={(
        <>
          {error && <p className="pantry-add-error" role="alert">{error}</p>}
          <button type="submit" form="pantry-add" className="vk-btn vk-btn-primary pantry-add-submit" disabled={!ready || saving}>
            {saving ? 'Adding…' : picked.length === 0 ? 'Pick something to add'
              : `Add ${picked.length} ${picked.length === 1 ? NOUN[kind].one : NOUN[kind].many}`}
          </button>
        </>
      )}
    >
      <form id="pantry-add" className="pantry-add" onSubmit={submit}>
        {picked.length > 0 && (
          <ul className="pantry-picked" aria-label="Picked">
            {picked.map((entry) => (
              <li key={entry.item.id}>
                <strong>{entry.item.name}</strong>
                <AmountFields itemName={entry.item.name} amount={entry.amount} unit={entry.unit} counted={kind === 'equipment'}
                  onAmount={(amount) => change(entry.item.id, { amount })} onUnit={(unit) => changeUnit(entry, unit)} />
                <button type="button" className="pantry-step pantry-unpick" aria-label={`Don’t add ${entry.item.name}`}
                  onClick={() => setPicked((current) => current.filter((other) => other !== entry))}>✕</button>
              </li>
            ))}
          </ul>
        )}

        <input
          type="search"
          className="flow-editor-input"
          value={search}
          placeholder={kind === 'ingredients' ? 'Search, e.g. rice, tomato, curd' : 'Search, e.g. pan, oven, blender'}
          aria-label={`Search ${kind} to add`}
          onChange={(event) => searchFor(event.target.value)}
          onKeyDown={(event) => {
            if (event.key !== 'Enter' || event.nativeEvent.isComposing || !search.trim()) return
            // Enter picks the best match instead of adding everything.
            event.preventDefault()
            if (results.length > 0) pick(results[0])
          }}
        />

        {catalog.error ? (
          <ErrorState compact title={`Couldn’t load the ${kind}`} message={catalog.error} onRetry={catalog.reload} />
        ) : catalog.loading && !catalog.data ? (
          <p className="vk-loading-text" role="status">Loading…</p>
        ) : (
          <>
            <p className="vk-sr-only" role="status">{results.length === 0 ? 'Nothing found' : `${results.length} to pick from`}</p>
            <ul className="pantry-results" ref={resultsRef}>
              {results.map((item) => {
                const have = ownedById.get(item.id)
                return (
                  <li key={item.id}>
                    <button type="button" className="pantry-result" onClick={() => pick(item)}>
                      <span className="pantry-thumb"><CatalogItemImage src={item.imageUrl} alt="" fallbackIcon={item.icon || fallbackIcon} zoomable={false} /></span>
                      <span className="pantry-result-name">{item.name}{have && <small>You have {amountText(have.quantity, have.unit)}</small>}</span>
                      <span className="pantry-result-add" aria-hidden="true">+</span>
                    </button>
                  </li>
                )
              })}
            </ul>
            {missing ? (
              <p className="pantry-missing">
                {missing}{' '}
                <button type="button" className="pantry-link" onClick={() => openFeedback({ source: 'pantry_add', type: 'IMPROVEMENT' })}>
                  Ask us to add it
                </button>
              </p>
            ) : results.length < items.length - picked.length && (
              <p className="pantry-missing">Type a name to see more.</p>
            )}
          </>
        )}
      </form>
    </BottomSheet>
  )
}
