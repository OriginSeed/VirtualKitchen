import { formatMoney } from '../../../../shared/format/money'
import CatalogItemImage from '../../components/CatalogItemImage'
import type { ShopCatalogItem } from '../shopCatalog'
import { priceUnitLabel, type CartItem } from '../../../../shared/cart/cartStorage'

export default function ShopCard({
  item,
  inCart,
  onAdd,
  onDecrement,
}: {
  item: ShopCatalogItem
  inCart?: CartItem
  onAdd: () => void
  /** One fewer of this item; at zero the cart asks to remove the line. */
  onDecrement?: () => void
}) {
  return (
    <article className={`shop-card${inCart ? ' is-in-cart' : ''}`}>
      <div className="shop-card-icon">
        <CatalogItemImage
          src={item.imageUrl}
          alt={item.name}
          fallbackIcon={item.itemType === 'INGREDIENT' ? '🥘' : '⚙️'}
        />
      </div>

      <div className="shop-card-type">
        {item.itemType === 'INGREDIENT'
          ? 'Ingredient'
          : 'Equipment'}
      </div>

      <h3 className="shop-card-title" title={item.name}>{item.name}</h3>

      {/* Only a real description: a placeholder line on every card made the catalogue look unfinished. */}
      {item.description && <p className="shop-card-description">{item.description}</p>}

      <div className="shop-card-bottom">
        <div className="shop-card-price">
          {formatMoney(item.basePrice)}
          <span className="shop-card-price-unit"> {priceUnitLabel(item.itemType === 'EQUIPMENT' ? 'COUNT' : (item.defaultUnit ?? 'GRAM'))}</span>
        </div>

        {inCart && onDecrement ? (
          // In the cart: a − qty + stepper, like quick-commerce apps.
          <div className="shop-stepper" role="group" aria-label={`${item.name} quantity in cart`}>
            <button
              type="button"
              className="shop-stepper-btn"
              onClick={onDecrement}
              aria-label={`One fewer ${item.name}`}
            >
              −
            </button>
            <span className="shop-stepper-qty" aria-live="polite">
              {inCart.quantity}
              <span className="vk-sr-only"> {inCart.unit.toLowerCase()} in cart</span>
            </span>
            <button
              type="button"
              className="shop-stepper-btn"
              onClick={onAdd}
              aria-label={`One more ${item.name}`}
            >
              +
            </button>
          </div>
        ) : (
          <button
            type="button"
            className="shop-add-button"
            onClick={onAdd}
          >
            {inCart ? '+ Add one more' : <><span className="shop-add-full">+ Add to cart</span><span className="shop-add-short">Add</span></>}
          </button>
        )}

        {inCart && (
          <div className="shop-cart-chip">
            ✓ {inCart.quantity} in cart
          </div>
        )}
      </div>
    </article>
  )
}
