import { Link } from 'react-router-dom'
import { InventoryApi } from '../../../api'
import { useCartCount } from '../../../shared/cart/useCartCount'
import { PageHeader } from '../../../shared/components/page'
import { useApiData } from '../../../shared/hooks/useApiData'
import { pantrySummary } from '../overview/overviewSummary'
import './KitchenHubPage.css'

interface KitchenHubPageProps {
  userId: number
  kitchenId: number
}

type HubRow = { to: string; icon: string; label: string; detail: string }

const plural = (count: number, word: string) => `${count} ${word}${count === 1 ? '' : 's'}`

/**
 * The phone "Kitchen" tab: everything about stocking the kitchen in one list — pantry, shop, cart and orders.
 * (On larger screens the same places are in My Kitchen's side navigation.)
 */
export default function KitchenHubPage({ userId, kitchenId }: KitchenHubPageProps) {
  const pantry = useApiData(`hub-pantry-${kitchenId}`, () => InventoryApi.getInventoryByKitchenId(kitchenId))
  const summary = pantry.data ? pantrySummary(pantry.data) : null
  const cartCount = useCartCount(userId)
  const pending = pantry.loading ? 'Loading…' : 'Open'

  const pantryRows: HubRow[] = [
    { to: '/kitchen/ingredients', icon: '🥕', label: 'Ingredients', detail: summary ? plural(summary.ingredients, 'item') : pending },
    { to: '/kitchen/equipment', icon: '🍳', label: 'Equipment', detail: summary ? plural(summary.equipment, 'item') : pending },
  ]
  const shoppingRows: HubRow[] = [
    { to: '/kitchen/shop', icon: '🛍️', label: 'Shop', detail: 'Ingredients and equipment' },
    { to: '/kitchen/shop?cart=open', icon: '🛒', label: 'Cart', detail: cartCount > 0 ? plural(cartCount, 'item') : 'Empty' },
    { to: '/kitchen/orders', icon: '🧾', label: 'Orders', detail: 'Shop and recipe orders' },
  ]

  const group = (title: string, rows: HubRow[]) => (
    <section className="kitchen-hub-group" aria-label={title}>
      <h2 className="kitchen-hub-heading">{title}</h2>
      <ul className="kitchen-hub-list">
        {rows.map((row) => (
          <li key={row.to}>
            <Link className="kitchen-hub-row" to={row.to}>
              <span className="kitchen-hub-icon" aria-hidden="true">{row.icon}</span>
              <span className="kitchen-hub-text">
                <strong>{row.label}</strong>
                <small>{row.detail}</small>
              </span>
              <span className="kitchen-hub-chevron" aria-hidden="true">›</span>
            </Link>
          </li>
        ))}
      </ul>
    </section>
  )

  return (
    <div className="vk-page kitchen-hub">
      <PageHeader eyebrow="My Kitchen" title="Kitchen" subtitle="Your pantry, shopping and orders." back={{ to: '/kitchen', label: 'Home' }} />
      {summary && summary.reserved > 0 && (
        <p className="kitchen-hub-note">
          {plural(summary.reserved, 'pantry item')} partly held for a recipe order.
        </p>
      )}
      {group('Pantry', pantryRows)}
      {group('Shopping', shoppingRows)}
    </div>
  )
}
