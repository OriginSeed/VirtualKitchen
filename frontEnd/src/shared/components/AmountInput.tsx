import { useState, type InputHTMLAttributes, type Ref } from 'react'
import { parseAmount } from '@vk/core/format/parseAmount'

type AmountInputProps = Omit<InputHTMLAttributes<HTMLInputElement>, 'value' | 'onChange' | 'type' | 'inputMode'> & {
  value: number | null | undefined
  /** Called while typing; null when the field is empty or doesn't hold an amount yet. */
  onChange: (value: number | null) => void
  inputRef?: Ref<HTMLInputElement>
}

const shown = (value: number | null | undefined) => (value == null ? '' : String(value))

/**
 * A field for an amount. What is typed stays as typed until the field is left: shown as the stored number instead,
 * "0." would turn into "0" and "0.5" could never be entered.
 */
export default function AmountInput({ value, onChange, inputRef, onBlur, ...input }: AmountInputProps) {
  const [text, setText] = useState(() => shown(value))
  const [known, setKnown] = useState(value)
  if (value !== known) {
    setKnown(value)
    // Changed by something other than typing here, e.g. Undo.
    if (parseAmount(text) !== (value ?? null)) setText(shown(value))
  }
  return (
    <input
      {...input}
      ref={inputRef}
      inputMode="decimal"
      value={text}
      onChange={(event) => {
        setText(event.target.value)
        onChange(parseAmount(event.target.value))
      }}
      onBlur={(event) => {
        setText(shown(value))
        onBlur?.(event)
      }}
    />
  )
}
