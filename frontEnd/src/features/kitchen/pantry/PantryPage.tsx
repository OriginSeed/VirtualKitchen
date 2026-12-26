import { useMemo, useState } from 'react'
import { NavLink } from 'react-router-dom'
import type { InventoryItem } from '../../../api'
import ActionMenu from '../../../shared/components/ActionMenu'
import { useConfirm } from '../../../shared/components/confirm/confirmContext'
import { EmptyState, ErrorState, PageHeader } from '../../../shared/components/page'
import type { UnitType } from '../../../types/kitchen'
import CatalogItemImage from '../components/CatalogItemImage'
import AddPantryItems from './AddPantryItems'
import ChangeAmount from './ChangeAmount'
import { amountText, pantryCounts, pantryItems, stepAmount, toPantryUnit, type PantryKind } from './pantryModel'
import { PANTRY_EQUIPMENT_PATH, PANTRY_PATH } from './pantryPaths'
import { usePantry } from './usePantry'
import './PantryPage.css'

const NO_ITEMS: InventoryItem[] = []

/** The search box only helps once there is something to scroll past. */
const SEARCH_FROM = 8

function PantryRow({ item, onAmount, onChange, onRemove }: {
  item: InventoryItem
  onAmount: (quantity: number, unit: UnitType) => void
  onChange: () => void
  onRemove: () => void
}) {
  const name = item.itemName || 'Unnamed item'
  const unit = toPantryUnit(item.unit)
  const quantity = item.quantity ?? 0
  const step = (direction: 1 | -1) => {
    const next = stepAmount(quantity, unit, direction)
    if (next === 0) onRemove()
    else onAmount(next, unit)
  }
  return (
    <li className="pantry-row">
      <span className="pantry-thumb">
        <CatalogItemImage src={item.imageUrl} alt="" fallbackIcon={item.icon || (item.itemType === 'EQUIPMENT' ? '🍳' : '🥕')} zoomable={false} />
      </span>
      <strong className="pantry-row-name">{name}</strong>
      <div className="pantry-stepper" role="group" aria-label={`Amount of ${name}`}>
        <button type="button" className="pantry-step" aria-label={`Less ${name}`} onClick={() => step(-1)}>−</button>
        <button type="button" className="pantry-amount" title="Change the amount" aria-label={`${amountText(quantity, unit)} ${name}, change`} onClick={onChange}>
          {amountText(quantity, unit)}
        </button>
        <button type="button" className="pantry-step" aria-label={`More ${name}`} onClick={() => step(1)}>+</button>
      </div>
      <ActionMenu
        label={`More actions for ${name}`}
        items={[{ label: 'Change amount', onSelect: onChange }, { label: 'Remove', onSelect: onRemove, danger: true }]}
      />
    </li>
  )
}

/** The Pantry: what is in the user's kitchen, kept by them. Ingredients and equipment are two tabs of one list. */
export default function PantryPage({ kitchenId, kind }: { kitchenId: number; kind: PantryKind }) {
  const pantry = usePantry(kitchenId)
  const confirm = useConfirm()
  const [search, setSearch] = useState('')
  const [adding, setAdding] = useState(false)
  const [changingId, setChangingId] = useState<number | null>(null)

  const items = pantry.data ?? NO_ITEMS
  const counts = useMemo(() => pantryCounts(items), [items])
  const shown = useMemo(() => pantryItems(items, kind, search), [items, kind, search])
  const owned = useMemo(() => pantryItems(items, kind), [items, kind])
  const changing = changingId === null ? null : items.find((item) => item.id === changingId) ?? null

  const remove = async (item: InventoryItem) => {
    const confirmed = await confirm({
      eyebrow: 'Pantry',
      title: `Remove ${item.itemName || 'this item'}?`,
      message: 'It leaves your pantry. You can add it again at any time.',
      confirmLabel: 'Remove',
    })
    if (confirmed) pantry.remove(item.id)
  }

  const tab = (to: string, label: string, count: number) => (
    <NavLink to={to} end className={({ isActive }) => `pantry-tab${isActive ? ' active' : ''}`} onClick={() => setSearch('')}>
      {label}{pantry.data && <span className="pantry-tab-count">{count}</span>}
    </NavLink>
  )
  const addButton = <button type="button" className="vk-btn vk-btn-primary" onClick={() => setAdding(true)}>+ Add</button>

  return (
    <div className="vk-page pantry-page">
      <PageHeader
        title="Pantry"
        subtitle="What you have at home. The AI can plan recipes around it."
        actions={owned.length > 0 ? addButton : undefined}
      />

      <nav className="pantry-tabs" aria-label="Pantry">
        {tab(PANTRY_PATH, 'Ingredients', counts.ingredients)}
        {tab(PANTRY_EQUIPMENT_PATH, 'Equipment', counts.equipment)}
      </nav>

      {owned.length >= SEARCH_FROM && (
        <input type="search" className="flow-editor-input pantry-search" value={search} placeholder={`Search your ${kind}`}
          aria-label={`Search your ${kind}`} onChange={(event) => setSearch(event.target.value)} />
      )}

      {pantry.loading && !pantry.data ? (
        <div className="pantry-list" role="status">
          <span className="vk-sr-only">Loading your pantry…</span>
          {Array.from({ length: 6 }, (_, index) => <div key={index} className="pantry-row pantry-row-loading" aria-hidden="true"><div className="vk-skeleton-line is-medium" /></div>)}
        </div>
      ) : pantry.error && !pantry.data ? (
        <ErrorState title="Unable to load your pantry" message={pantry.error} onRetry={pantry.reload} />
      ) : owned.length === 0 ? (
        <EmptyState
          icon={kind === 'ingredients' ? '🥕' : '🍳'}
          title={kind === 'ingredients' ? 'What do you have at home?' : 'What do you cook with?'}
          text={kind === 'ingredients'
            ? 'Add your ingredients once, and the AI can suggest recipes that use them.'
            : 'Add your pans, oven and tools to keep track of what is in your kitchen.'}
          actions={<button type="button" className="vk-btn vk-btn-primary" onClick={() => setAdding(true)}>+ Add {kind}</button>}
        />
      ) : shown.length === 0 ? (
        <EmptyState compact icon="🔍" title="Not in your pantry" text={`Nothing here matches “${search.trim()}”.`}
          actions={<button type="button" className="vk-btn vk-btn-secondary" onClick={() => setSearch('')}>Clear search</button>} />
      ) : (
        <ul className="pantry-list" aria-label={kind === 'ingredients' ? 'Your ingredients' : 'Your equipment'}>
          {shown.map((item) => (
            <PantryRow key={item.id} item={item}
              onAmount={(quantity, unit) => pantry.setAmount(item.id, quantity, unit)}
              onChange={() => setChangingId(item.id)}
              onRemove={() => void remove(item)} />
          ))}
        </ul>
      )}

      {adding && <AddPantryItems key={kind} kind={kind} owned={owned} onAdd={pantry.add} onClose={() => setAdding(false)} />}
      {changing && (
        <ChangeAmount key={changing.id} item={changing} onClose={() => setChangingId(null)}
          onSave={(quantity, unit) => pantry.setAmount(changing.id, quantity, unit)} />
      )}
    </div>
  )
}
