import { useState, type FormEvent } from 'react'
import type { InventoryItem } from '../../../api'
import BottomSheet from '../../../shared/components/BottomSheet'
import { formatNumber } from '../../../shared/format/number'
import type { UnitType } from '../../../types/kitchen'
import AmountFields from './AmountFields'
import { convertAmount, parseAmount, startAmount, toPantryUnit } from './pantryModel'

interface ChangeAmountProps {
  item: InventoryItem
  onSave: (quantity: number, unit: UnitType) => void
  onClose: () => void
}

/** Sets how much of an item there is, in any unit. */
export default function ChangeAmount({ item, onSave, onClose }: ChangeAmountProps) {
  const [unit, setUnit] = useState<UnitType>(() => toPantryUnit(item.unit))
  const [amount, setAmount] = useState(() => formatNumber(item.quantity, ''))
  const value = parseAmount(amount)
  const name = item.itemName || 'this item'

  const changeUnit = (next: UnitType) => {
    setAmount(String(convertAmount(value ?? 0, unit, next) || startAmount(next)))
    setUnit(next)
  }
  const submit = (event: FormEvent) => {
    event.preventDefault()
    if (value === null) return
    onSave(value, unit)
    onClose()
  }

  return (
    <BottomSheet
      title={`How much ${name}?`}
      onClose={onClose}
      footer={<button type="submit" form="pantry-amount" className="vk-btn vk-btn-primary pantry-add-submit" disabled={value === null}>Save</button>}
    >
      <form id="pantry-amount" className="pantry-change" onSubmit={submit}>
        <AmountFields itemName={name} amount={amount} unit={unit} counted={item.itemType === 'EQUIPMENT'} onAmount={setAmount} onUnit={changeUnit} />
      </form>
    </BottomSheet>
  )
}
