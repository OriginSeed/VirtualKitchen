import type { UnitType } from '../../../types/kitchen'
import { PANTRY_UNITS, startAmount, stepAmount, unitLabel, parseAmount } from './pantryModel'

interface AmountFieldsProps {
  /** What the amount is of, for screen readers. */
  itemName: string
  /** The number as typed; may not be a usable amount yet. */
  amount: string
  unit: UnitType
  /** Equipment is only counted, so its unit can't be changed. */
  counted: boolean
  onAmount: (amount: string) => void
  onUnit: (unit: UnitType) => void
}

/** − amount + and its unit, for picking how much of an item there is. */
export default function AmountFields({ itemName, amount, unit, counted, onAmount, onUnit }: AmountFieldsProps) {
  const value = parseAmount(amount)
  const step = (direction: 1 | -1) => {
    const next = value === null ? startAmount(unit) : stepAmount(value, unit, direction)
    if (next > 0) onAmount(String(next))
  }
  return (
    <div className="pantry-amount-fields">
      <button type="button" className="pantry-step" aria-label={`Less ${itemName}`}
        disabled={value === null || stepAmount(value, unit, -1) === 0} onClick={() => step(-1)}>−</button>
      <input className="flow-editor-input pantry-amount-input" inputMode="decimal" value={amount} maxLength={10}
        aria-label={`Amount of ${itemName}`} aria-invalid={value === null}
        onFocus={(event) => event.target.select()} onChange={(event) => onAmount(event.target.value)} />
      <button type="button" className="pantry-step" aria-label={`More ${itemName}`} onClick={() => step(1)}>+</button>
      {counted ? <span className="pantry-unit-fixed">{unitLabel('COUNT')}</span> : (
        <select className="flow-editor-input pantry-unit-select" value={unit} aria-label={`Unit for ${itemName}`}
          onChange={(event) => onUnit(event.target.value as UnitType)}>
          {PANTRY_UNITS.map((option) => <option key={option} value={option}>{unitLabel(option)}</option>)}
        </select>
      )}
    </div>
  )
}
