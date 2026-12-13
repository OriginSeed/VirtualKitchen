import { useId } from 'react'

/** One outgoing link of a step or check: "Then go to" for a step, "If yes / If no, go to" for a check. */
export type NextStepLink = {
  /** The source handle the link leaves from (null for a step's single output). */
  handle: string | null
  label: string
  /** The connected step or check, or null when the link isn't connected yet. */
  targetId: string | null
}

export type NextStepLinks = {
  links: NextStepLink[]
  /** Every step and check this one can lead to (not itself). */
  options: { id: string; label: string }[]
  onChange: (handle: string | null, targetId: string | null) => void
}

/**
 * Connects steps without dragging (WCAG 2.5.7): a select per outgoing link. Picking a step replaces that link's
 * connection; "Not connected" removes it. Dragging between handles on the canvas still works the same.
 */
export default function NextStepPicker({ links, options, onChange }: NextStepLinks) {
  const baseId = useId()
  return (
    <>
      {links.map((link, index) => (
        <div className="flow-properties-field" key={link.handle ?? 'next'}>
          <label className="flow-properties-label" htmlFor={`${baseId}-${index}`}>{link.label}</label>
          <select
            id={`${baseId}-${index}`}
            className="flow-properties-input"
            value={link.targetId ?? ''}
            onChange={(event) => onChange(link.handle, event.target.value || null)}
          >
            <option value="">Not connected</option>
            {options.map((option) => <option key={option.id} value={option.id}>{option.label}</option>)}
          </select>
        </div>
      ))}
    </>
  )
}
