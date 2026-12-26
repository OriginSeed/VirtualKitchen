import { useState, type FormEvent } from 'react'
import type { CatalogItem } from '../../../api'
import BottomSheet from '../../../shared/components/BottomSheet'
import { ingredientCategoryOptions } from '../../../shared/catalog/ingredientCatalog'
import { errorMessage } from '../../../shared/errors'
import { INPUT_LIMITS } from '../../../shared/inputLimits'
import type { UnitType } from '../../../types/kitchen'
import CatalogItemImage from '../../kitchen/components/CatalogItemImage'
import type { CatalogItemValues, CatalogKind } from './adminCatalogApi'

const UNITS: { value: UnitType; label: string }[] = [
  { value: 'GRAM', label: 'Grams' },
  { value: 'KG', label: 'Kilograms' },
  { value: 'ML', label: 'Millilitres' },
  { value: 'LITER', label: 'Litres' },
  { value: 'COUNT', label: 'Pieces' },
]

interface CatalogItemSheetProps {
  kind: CatalogKind
  /** The item to change; null adds a new one. */
  item: CatalogItem | null
  making: boolean
  /** Why its picture couldn't be made, if it was tried. */
  pictureError?: string
  onSave: (values: CatalogItemValues, withPicture: boolean) => Promise<void>
  onMakePicture: () => Promise<void>
  onClose: () => void
}

/** Adds an ingredient or a piece of equipment to the catalog, or changes one. */
export default function CatalogItemSheet({ kind, item, making, pictureError, onSave, onMakePicture, onClose }: CatalogItemSheetProps) {
  const [name, setName] = useState(item?.name ?? '')
  const [description, setDescription] = useState(item?.description ?? '')
  const [unit, setUnit] = useState<UnitType>((item?.defaultUnit as UnitType | null | undefined) ?? 'GRAM')
  const [category, setCategory] = useState(item?.category ?? (item ? '' : 'other'))
  const [withPicture, setWithPicture] = useState(true)
  const [busy, setBusy] = useState<'saving' | 'asking' | null>(null)
  const [error, setError] = useState<string | null>(null)
  const noun = kind === 'ingredients' ? 'ingredient' : 'equipment'

  const run = async (what: 'saving' | 'asking', action: () => Promise<void>, failed: string) => {
    setBusy(what)
    setError(null)
    try {
      await action()
    } catch (cause) {
      setError(errorMessage(cause, failed))
    } finally {
      setBusy(null)
    }
  }

  const submit = (event: FormEvent) => {
    event.preventDefault()
    if (!name.trim() || busy) return
    const values: CatalogItemValues = { name: name.trim(), description: description.trim() }
    if (kind === 'ingredients') {
      values.defaultUnit = unit
      if (category) values.category = category
    }
    void run('saving', () => onSave(values, !item && withPicture), 'Couldn’t save this')
  }

  return (
    <BottomSheet
      title={item ? `Change ${item.name}` : `Add ${noun}`}
      onClose={onClose}
      footer={(
        <>
          {error && <p className="admin-catalog-error" role="alert">{error}</p>}
          <button type="submit" form="catalog-item" className="vk-btn vk-btn-primary admin-catalog-save" disabled={!name.trim() || busy !== null}>
            {busy === 'saving' ? 'Saving…' : item ? 'Save' : `Add ${noun}`}
          </button>
        </>
      )}
    >
      <form id="catalog-item" className="admin-catalog-form" onSubmit={submit}>
        {item && (
          <div className="admin-catalog-picture">
            <span className="admin-catalog-thumb is-large">
              <CatalogItemImage src={item.imageUrl} alt={item.name} fallbackIcon={item.icon || (kind === 'ingredients' ? '🥕' : '🍳')} />
            </span>
            {!item.imageUrl && (
              <div>
                {making ? <p role="status">Making the picture…</p> : (
                  <button type="button" className="vk-btn vk-btn-secondary" disabled={busy !== null}
                    onClick={() => void run('asking', onMakePicture, 'Couldn’t ask for the picture')}>
                    ✨ {pictureError ? 'Try again' : 'Make a picture'}
                  </button>
                )}
                {pictureError && !making && <p className="admin-catalog-error" role="alert">{pictureError}</p>}
                <p className="admin-list-muted">Uses your AI credits.</p>
              </div>
            )}
          </div>
        )}

        <label>
          <span>Name</span>
          <input className="flow-editor-input" value={name} required maxLength={INPUT_LIMITS.catalogName} autoComplete="off"
            placeholder={kind === 'ingredients' ? 'e.g. Curry leaves' : 'e.g. Pressure cooker'} onChange={(event) => setName(event.target.value)} />
        </label>
        {kind === 'ingredients' && (
          <div className="admin-catalog-pair">
            <label>
              <span>Category</span>
              <select className="flow-editor-input" value={category} onChange={(event) => setCategory(event.target.value)}>
                {!category && <option value="">Not chosen</option>}
                {ingredientCategoryOptions.map((option) => <option key={option.id} value={option.id}>{option.label}</option>)}
              </select>
            </label>
            <label>
              <span>Measured in</span>
              <select className="flow-editor-input" value={unit} onChange={(event) => setUnit(event.target.value as UnitType)}>
                {UNITS.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}
              </select>
            </label>
          </div>
        )}
        <label>
          <span>Description <small>(optional; the AI also uses it for the picture)</small></span>
          <textarea className="flow-editor-input" rows={3} value={description} maxLength={INPUT_LIMITS.catalogDescription}
            onChange={(event) => setDescription(event.target.value)} />
        </label>
        {!item && (
          <label className="admin-catalog-check">
            <input type="checkbox" checked={withPicture} onChange={(event) => setWithPicture(event.target.checked)} />
            <span>Make a picture too <small>(uses your AI credits)</small></span>
          </label>
        )}
      </form>
    </BottomSheet>
  )
}
