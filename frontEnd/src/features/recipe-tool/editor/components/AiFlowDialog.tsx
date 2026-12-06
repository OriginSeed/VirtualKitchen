import { useId, useRef, type KeyboardEvent } from 'react'
import { RecipeAiCreationContent } from '../../workflow/components/RecipeAiCreationModal'
import { ProcessEditContent, type ProcessEditContentProps } from './RecipeProcessGenerationModal'
import '../../styles/modals.css'

export type AiFlowTab = 'create' | 'edit'

type AiFlowDialogProps = {
  recipeId: number
  tab: AiFlowTab
  onTabChange: (tab: AiFlowTab) => void
  onClose: () => void
  /** True when creating a flow will replace the recipe's current MAIN content. */
  willReplaceMain: boolean
  /** Everything the "Edit current flow" tab needs (see ProcessEditContent), minus what this dialog supplies. */
  edit: Omit<ProcessEditContentProps, 'onClose' | 'onRequestCreate'>
}

const TABS: { id: AiFlowTab; label: string; hint: string }[] = [
  { id: 'create', label: 'Override with new flow', hint: 'Describe the recipe; AI builds a new flow that replaces the current one.' },
  { id: 'edit', label: 'Edit current flow', hint: 'Describe a change; AI suggests only those edits for you to review.' },
]

/**
 * "Create or edit flow with AI": one popup with two tabs — "Override with new flow" (AI Recipe Creation's process
 * step: estimate, approval, replaces MAIN) and "Edit current flow" (an AI edit of the open process, reviewed before
 * it's applied). Tabs lock while an edit is running or waiting for review, so its result can't get lost.
 */
export default function AiFlowDialog({ recipeId, tab, onTabChange, onClose, willReplaceMain, edit }: AiFlowDialogProps) {
  const titleId = useId()
  const panelId = useId()
  const tabRefs = useRef<Record<AiFlowTab, HTMLButtonElement | null>>({ create: null, edit: null })
  const locked = edit.pendingEdit != null || (edit.isGenerating && edit.runningMode === 'EDIT')
  const current = TABS.find((item) => item.id === tab) ?? TABS[0]

  const onTabKeyDown = (event: KeyboardEvent<HTMLDivElement>) => {
    if (locked || (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight')) return
    event.preventDefault()
    const next: AiFlowTab = tab === 'create' ? 'edit' : 'create'
    onTabChange(next)
    tabRefs.current[next]?.focus()
  }

  return (
    <div className="flow-canvas-export-modal-overlay" onClick={onClose}>
      <div
        className="flow-canvas-export-modal recipe-ai-flow-dialog"
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        onClick={(event) => event.stopPropagation()}
      >
        <div className="recipe-ai-flow-header">
          <div style={{ minWidth: 0 }}>
            <div id={titleId} style={{ fontWeight: 700, fontSize: 14, color: 'var(--flow-text)' }}>✨ Create or edit flow with AI</div>
            <div style={{ fontSize: 11, color: 'var(--flow-text-subtle)', marginTop: 2 }}>{current.hint}</div>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close"
            title={edit.isGenerating ? 'Close — the AI keeps working in the background' : 'Close'}
            style={{ flexShrink: 0, width: 30, height: 30, borderRadius: 7, border: '1px solid var(--flow-border)', background: 'var(--flow-surface)', color: 'var(--flow-text-subtle)', cursor: 'pointer', fontSize: 15 }}
          >
            ✕
          </button>
        </div>

        <div className="recipe-ai-flow-tabs-row">
          <div className="recipe-ai-mode-toggle recipe-ai-flow-tabs" role="tablist" aria-label="What should the AI do?" onKeyDown={onTabKeyDown}>
            {TABS.map((item) => (
              <button
                key={item.id}
                ref={(element) => { tabRefs.current[item.id] = element }}
                type="button"
                role="tab"
                id={`${panelId}-${item.id}`}
                aria-selected={tab === item.id}
                aria-controls={panelId}
                tabIndex={tab === item.id ? 0 : -1}
                disabled={locked && tab !== item.id}
                title={locked && tab !== item.id ? 'Finish reviewing the AI edit first' : undefined}
                className={`recipe-ai-mode-option${tab === item.id ? ' is-active' : ''}`}
                onClick={() => onTabChange(item.id)}
              >
                {item.id === 'create' ? '🧭 ' : '✏️ '}{item.label}
              </button>
            ))}
          </div>
        </div>

        <div
          id={panelId}
          role="tabpanel"
          aria-labelledby={`${panelId}-${tab}`}
          className="flow-modal-scroll-body"
          style={{ padding: '16px 18px', display: 'flex', flexDirection: 'column', gap: 12 }}
        >
          {tab === 'create' ? (
            <RecipeAiCreationContent recipeId={recipeId} onClose={onClose} willReplaceMain={willReplaceMain} initialTasks={['PROCESS']} />
          ) : (
            <ProcessEditContent {...edit} onClose={onClose} onRequestCreate={() => onTabChange('create')} />
          )}
        </div>
      </div>
    </div>
  )
}
