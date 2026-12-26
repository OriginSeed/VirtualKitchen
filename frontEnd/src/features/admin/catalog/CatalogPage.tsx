import { useMemo, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import type { CatalogItem } from '../../../api'
import { getIngredientCategoryLabel, refreshIngredientCatalog } from '../../../shared/catalog/ingredientCatalog'
import { useConfirm } from '../../../shared/components/confirm/confirmContext'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { EmptyState, ErrorState, PageHeader } from '../../../shared/components/page'
import ListEnd from '../../../shared/components/ListEnd'
import { errorMessage } from '../../../shared/errors'
import { plural } from '../../../shared/format/number'
import { useApiData } from '../../../shared/hooks/useApiData'
import { useIncrementalReveal } from '../../../shared/hooks/useIncrementalReveal'
import CatalogItemImage from '../../kitchen/components/CatalogItemImage'
import { searchCatalog } from '../../kitchen/pantry/pantryModel'
import { ADMIN_BASE } from '../layout/adminSections'
import { AdminCatalogApi, type CatalogItemValues, type CatalogKind } from './adminCatalogApi'
import CatalogItemSheet from './CatalogItemSheet'
import { usePictureJobs } from './usePictureJobs'
import '../layout/adminList.css'
import './CatalogPage.css'

const PAGE_SIZE = 40
const KINDS: { kind: CatalogKind; label: string }[] = [
  { kind: 'ingredients', label: 'Ingredients' },
  { kind: 'equipment', label: 'Equipment' },
]
const NO_ITEMS: CatalogItem[] = []

/** Admin → Catalog: the ingredients and equipment every recipe and pantry picks from, and their pictures. `?show=equipment`. */
export default function CatalogPage() {
  const [params] = useSearchParams()
  const kind: CatalogKind = params.get('show') === 'equipment' ? 'equipment' : 'ingredients'
  return (
    <div className="vk-page admin-list-page">
      <PageHeader title="Catalog" subtitle="The ingredients and equipment everyone picks from. A change shows up for all users." />
      <nav className="admin-catalog-kinds" aria-label="Catalog">
        {KINDS.map((option) => (
          <Link key={option.kind} to={`${ADMIN_BASE}/catalog${option.kind === 'equipment' ? '?show=equipment' : ''}`}
            className={`vk-chip admin-list-chip${option.kind === kind ? ' is-on' : ''}`} aria-current={option.kind === kind ? 'page' : undefined}>
            {option.label}
          </Link>
        ))}
      </nav>
      <CatalogList key={kind} kind={kind} />
    </div>
  )
}

function CatalogList({ kind }: { kind: CatalogKind }) {
  const { notifySuccess, notifyError } = useNotifications()
  const confirm = useConfirm()
  const catalog = useApiData(`admin-catalog:${kind}`, () => AdminCatalogApi.list(kind))
  const [search, setSearch] = useState('')
  const [withoutPicture, setWithoutPicture] = useState(false)
  /** The item in the sheet; 'new' adds one. */
  const [open, setOpen] = useState<number | 'new' | null>(null)
  const [asking, setAsking] = useState(false)

  const items = useMemo(() => [...(catalog.data ?? NO_ITEMS)].sort((a, b) => a.name.localeCompare(b.name)), [catalog.data])
  const missing = useMemo(() => items.filter((item) => !item.imageUrl), [items])
  const shown = useMemo(
    () => searchCatalog(withoutPicture ? missing : items, search, items.length),
    [items, missing, search, withoutPicture],
  )
  const { visible, hasMore, total, sentinelRef, showMore } = useIncrementalReveal(shown, `${withoutPicture}:${search}`, PAGE_SIZE)

  // The step editor and the AI's forms read ingredients from a list loaded once; a failure there only means older names.
  const refreshElsewhere = () => { if (kind === 'ingredients') refreshIngredientCatalog().catch(() => undefined) }
  const pictures = usePictureJobs(kind, (id, imageUrl) => {
    catalog.mutate((list) => list.map((item) => (item.id === id ? { ...item, imageUrl } : item)))
    refreshElsewhere()
  })
  const making = useMemo(() => new Set(pictures.making), [pictures.making])
  const notStarted = missing.filter((item) => !making.has(item.id)).length

  const save = async (values: CatalogItemValues, withPicture: boolean) => {
    if (open === 'new') {
      const added = await AdminCatalogApi.add(kind, values)
      catalog.mutate((list) => [...list, added])
      notifySuccess(`Added ${added.name}.`)
      if (withPicture) pictures.make(added.id).catch((error) => notifyError(errorMessage(error, `Couldn’t ask for a picture of ${added.name}`)))
    } else if (open !== null) {
      const saved = await AdminCatalogApi.update(kind, open, values)
      catalog.mutate((list) => list.map((item) => (item.id === saved.id ? saved : item)))
      notifySuccess(`Saved ${saved.name}.`)
    }
    refreshElsewhere()
    setOpen(null)
  }

  const makeMissing = async () => {
    if (!(await confirm({
      title: notStarted === 1 ? 'Make 1 picture?' : `Make ${notStarted} pictures?`,
      message: 'Each picture uses your AI credits. They are made one after another, and you can leave this page meanwhile.',
      confirmLabel: 'Make pictures',
      tone: 'default',
    }))) return
    setAsking(true)
    try {
      const count = await pictures.makeMissing()
      notifySuccess(count === 1 ? 'Making 1 picture.' : `Making ${count} pictures.`)
    } catch (error) {
      notifyError(errorMessage(error, 'Couldn’t ask for the pictures'))
    } finally {
      setAsking(false)
    }
  }

  if (catalog.error && !catalog.data) return <ErrorState title={`Couldn’t load the ${kind}`} message={catalog.error} onRetry={catalog.reload} />
  if (!catalog.data) return <p className="vk-loading-text" role="status">Loading…</p>

  const openItem = typeof open === 'number' ? items.find((item) => item.id === open) ?? null : null
  const noun = kind === 'ingredients' ? 'ingredient' : 'item'
  const fallbackIcon = kind === 'ingredients' ? '🥕' : '🍳'
  return (
    <>
      <div className="admin-catalog-bar">
        {items.length > 0 && (
          <input type="search" className="flow-editor-input" value={search} placeholder={`Search ${plural(items.length, noun)}`}
            aria-label={`Search ${kind}`} onChange={(event) => setSearch(event.target.value)} />
        )}
        {(missing.length > 0 || withoutPicture) && (
          <button type="button" className={`vk-chip admin-list-chip${withoutPicture ? ' is-on' : ''}`} aria-pressed={withoutPicture}
            onClick={() => setWithoutPicture(!withoutPicture)}>No picture ({missing.length})</button>
        )}
        <span className="admin-catalog-actions">
          {notStarted > 0 && (
            <button type="button" className="vk-btn vk-btn-secondary" disabled={asking} onClick={() => void makeMissing()}>✨ Make missing pictures</button>
          )}
          <button type="button" className="vk-btn vk-btn-primary" onClick={() => setOpen('new')}>+ Add {kind === 'ingredients' ? 'ingredient' : 'equipment'}</button>
        </span>
      </div>
      {making.size > 0 && <p className="admin-list-muted" role="status">Making {making.size === 1 ? '1 picture' : `${making.size} pictures`}…</p>}

      {items.length === 0 ? (
        <EmptyState compact icon={fallbackIcon} title={`No ${kind} yet`} text="What you add here can be picked by everyone." />
      ) : shown.length === 0 ? (
        <EmptyState compact icon="🔍" title="Nothing found" text={search.trim() ? `Nothing matches “${search.trim()}”.` : 'Everything has a picture.'} />
      ) : (
        <section className="admin-list" aria-label={kind === 'ingredients' ? 'Ingredients' : 'Equipment'}>
          <ul>
            {visible.map((item) => (
              <li key={item.id}>
                <button type="button" className="admin-list-row admin-catalog-row" onClick={() => setOpen(item.id)}>
                  <span className="admin-catalog-thumb">
                    <CatalogItemImage src={item.imageUrl} alt="" fallbackIcon={item.icon || fallbackIcon} zoomable={false} />
                  </span>
                  <strong>{item.name}</strong>
                  <span className="admin-list-muted">
                    {item.imageUrl ? '' : making.has(item.id) ? 'Making picture…' : pictures.failed.has(item.id) ? 'Picture failed' : 'No picture'}
                  </span>
                  <span className="admin-list-muted admin-list-row-more">
                    {[item.category && getIngredientCategoryLabel(item.category), item.description].filter(Boolean).join(' · ') || ' '}
                  </span>
                </button>
              </li>
            ))}
          </ul>
          <ListEnd hasMore={hasMore} shown={visible.length} total={total} noun={noun} sentinelRef={sentinelRef} onShowMore={showMore} />
        </section>
      )}

      {(open === 'new' || openItem) && (
        <CatalogItemSheet key={open} kind={kind} item={openItem} making={openItem !== null && making.has(openItem.id)}
          pictureError={openItem ? pictures.failed.get(openItem.id) : undefined}
          onSave={save} onMakePicture={async () => { if (openItem) await pictures.make(openItem.id) }} onClose={() => setOpen(null)} />
      )}
    </>
  )
}
