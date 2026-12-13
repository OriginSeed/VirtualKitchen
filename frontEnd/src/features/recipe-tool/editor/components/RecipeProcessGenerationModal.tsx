import { useState } from 'react'
import type { ProcessGenerationMode } from '../../../../types/recipe'
import '../../styles/modals.css'
import { useDraft } from '../../../../shared/drafts/useDraft'
import DraftRestoredNote from '../../../../shared/drafts/DraftRestoredNote'
import { useConfirm } from '../../../../shared/components/confirm/confirmContext'
import { useConfirmDiscard } from '../../../../shared/components/confirm/useConfirmDiscard'
import { errorMessage as describeError } from '../../../../shared/errors'
import type { RunModelCapability } from '../../../../types/recipeAiWorkflow'
import { pickRunModels, useRunModelChoices } from '../../workflow/model/runModels'
import type { RunModels } from '../../workflow/model/workflowSelection'
import { RunModelSelects } from '../../workflow/components/RunModelPicker'
import { INPUT_LIMITS } from '../../../../shared/inputLimits'
import CharCounter from '../../../../shared/components/CharCounter'

/** A finished AI edit waiting for the user's review — either a list of changes or a question back. */
export type PendingProcessEdit = {
  summary: string
  /** One human-readable line per change (empty when the AI asked a question instead). */
  changes: string[]
  clarification: string | null
}

export type ProcessEditContentProps = {
  onClose: () => void
  /** Asks the AI to change `editTargetName`'s process; `modelKeys`: the text model picked here (none: the account setting). */
  onEdit: (instruction: string, modelKeys: RunModels) => Promise<void>
  isGenerating: boolean
  /** Which kind of AI generation is running for this recipe (an edit, or a new flow being created). */
  runningMode: ProcessGenerationMode | null
  progress: { percent: number; stageLabel: string } | null
  /** Why the most recent background generation failed, if it did. */
  jobError?: string | null
  /** Name of the open process an edit would change, or null when there is nothing to edit yet. */
  editTargetName: string | null
  /** Title of the selected step, if any, so the user knows "this step" will refer to it. */
  selectedStepLabel: string | null
  pendingEdit: PendingProcessEdit | null
  onApplyEdit: () => void
  onDiscardEdit: () => void
  /** "Generate a new flow instead": switches to the dialog's "Override with new flow" tab. */
  onRequestCreate: () => void
  /**
   * Where the typed instruction is kept as a draft, so closing the dialog or navigating away doesn't
   * lose it; the host clears it once the change was applied.
   */
  draftKey?: string | null
}

const EDIT_PLACEHOLDER = `Describe the change you want...

Examples:
• Add a step to season the pasta with salt before draining.
• Change the cooking time from 10 minutes to 8 minutes.
• Replace olive oil with butter.
• Remove the last step.`

/** Editing a process is one text-model call. */
const TEXT_MODEL: RunModelCapability[] = ['TEXT_TO_TEXT']

const primaryButton = (busy: boolean) => ({
  padding: '8px 16px', borderRadius: 8, border: '1px solid var(--flow-accent)', background: 'var(--flow-accent)',
  color: 'white', fontSize: 12.5, fontWeight: 700, cursor: busy ? 'wait' : 'pointer',
})
const secondaryButton = {
  padding: '8px 16px', borderRadius: 8, border: '1px solid var(--flow-border)', background: 'var(--flow-surface)',
  color: 'var(--flow-text-muted)', fontSize: 12.5, fontWeight: 700, cursor: 'pointer',
}
const subtleText = { fontSize: 11.5, color: 'var(--flow-text-subtle)' }

/**
 * "Edit current flow": changes the open process from a natural-language instruction. The AI returns only the
 * changes, which the user reviews before they're applied (Undo reverts them). Shown as a tab of the editor's
 * "Create or edit flow with AI" dialog (AiFlowDialog), next to "Override with new flow".
 */
export function ProcessEditContent({
  onClose, onEdit, isGenerating, runningMode, progress, jobError,
  editTargetName, selectedStepLabel, pendingEdit, onApplyEdit, onDiscardEdit, onRequestCreate, draftKey = null,
}: ProcessEditContentProps) {
  const { value: text, setValue: setText, clear: clearText, restored } = useDraft(draftKey, '')
  const [errorMessage, setErrorMessage] = useState<string | null>(null)
  const confirmDiscard = useConfirmDiscard()
  // The text model for this run, picked before anything is sent ('' = the account setting).
  const modelChoices = useRunModelChoices()
  const [runModels, setRunModels] = useState<RunModels>({})
  // A new flow being generated for this recipe blocks edits until it lands.
  const creatingElsewhere = isGenerating && runningMode !== 'EDIT'
  const editRunning = isGenerating && runningMode === 'EDIT'

  const handleSubmit = async () => {
    const trimmed = text.trim()
    if (!trimmed) {
      setErrorMessage('Describe the change before sending it.')
      return
    }
    setErrorMessage(null)
    try {
      await onEdit(trimmed, pickRunModels(runModels, TEXT_MODEL))
    } catch (error) {
      setErrorMessage(describeError(error, 'Unable to reach the AI right now.'))
    }
  }

  if (pendingEdit) {
    return (
      <PendingEditReview
        pendingEdit={pendingEdit}
        onApply={onApplyEdit}
        onDiscard={onDiscardEdit}
        onSwitchToCreate={() => {
          onDiscardEdit()
          onRequestCreate()
        }}
      />
    )
  }

  if (!editTargetName) {
    return (
      <div className="recipe-ai-edit-review" role="note">
        This process has no steps to edit yet. Use <strong>Override with new flow</strong> to create one from a description.
      </div>
    )
  }

  return (
    <>
      <div style={subtleText}>
        Changes only what you ask for in “{editTargetName}”. You review the changes before they're applied, and Undo reverts them.
      </div>

      {selectedStepLabel && (
        <div style={subtleText}>
          Selected: <strong>{selectedStepLabel}</strong> — “this step” refers to it.
        </div>
      )}

      {restored && text.trim() && !isGenerating && <DraftRestoredNote onDiscard={() => void confirmDiscard('change description', clearText)} />}
      <textarea
        value={text}
        onChange={(event) => setText(event.target.value)}
        className="recipe-builder-textarea"
        placeholder={EDIT_PLACEHOLDER}
        rows={5}
        disabled={isGenerating}
        maxLength={INPUT_LIMITS.recipeText}
        style={{ minHeight: 110 }}
      />
      <CharCounter length={text.length} max={INPUT_LIMITS.recipeText} />

      <RunModelSelects
        choices={modelChoices.data}
        capabilities={TEXT_MODEL}
        value={runModels}
        onChange={setRunModels}
        disabled={isGenerating}
      />

      {(errorMessage || (!isGenerating && jobError)) && (
        <div className="recipe-builder-status recipe-builder-status-error" role="alert">{errorMessage || jobError}</div>
      )}

      {creatingElsewhere && (
        <div style={subtleText}>A new flow is being generated for this recipe. You can edit it once it's ready.</div>
      )}
      {editRunning && (
        <div style={subtleText}>
          The AI is working on your change in the background — you can close this and keep editing. You'll review the changes here before anything is applied.
        </div>
      )}

      {isGenerating && progress && (
        <div className="recipe-builder-progress" role="progressbar" aria-valuenow={progress.percent} aria-valuemin={0} aria-valuemax={100} title={progress.stageLabel}>
          <div className="recipe-builder-progress-track">
            <div className="recipe-builder-progress-fill" style={{ width: `${progress.percent}%` }} />
          </div>
          <span className="recipe-builder-progress-label">{progress.percent}%</span>
        </div>
      )}

      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
        <button type="button" onClick={() => void handleSubmit()} disabled={isGenerating} style={primaryButton(isGenerating)}>
          {editRunning ? (progress?.stageLabel ?? 'Working…') : 'Suggest changes'}
        </button>
        <button type="button" onClick={onClose} style={secondaryButton}>
          {isGenerating ? 'Run in background' : 'Cancel'}
        </button>
      </div>
    </>
  )
}

function PendingEditReview({ pendingEdit, onApply, onDiscard, onSwitchToCreate }: {
  pendingEdit: PendingProcessEdit
  onApply: () => void
  onDiscard: () => void
  onSwitchToCreate: () => void
}) {
  const confirm = useConfirm()
  // Discarding the reviewed changes throws away the AI's work (nothing was applied yet); a question
  // back from the AI ("Rephrase") has nothing to lose, so only this asks first.
  const handleDiscard = async () => {
    const count = pendingEdit.changes.length
    if (await confirm({
      eyebrow: 'Discard AI changes',
      title: 'Discard the suggested changes?',
      message: `The ${count > 0 ? `${count} ` : ''}change${count === 1 ? '' : 's'} the AI suggested will be thrown away without being applied. Your flow stays as it is; to get them back you'd have to ask the AI again.`,
      confirmLabel: 'Discard',
    })) onDiscard()
  }

  if (pendingEdit.clarification) {
    return (
      <>
        <div className="recipe-ai-edit-review" role="status">
          <div style={{ fontWeight: 700, marginBottom: 4 }}>The AI needs a bit more detail</div>
          <div>{pendingEdit.clarification}</div>
        </div>
        <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
          <button type="button" onClick={onDiscard} style={primaryButton(false)}>Rephrase</button>
          <button type="button" onClick={onSwitchToCreate} style={secondaryButton}>Generate a new flow instead</button>
        </div>
      </>
    )
  }

  return (
    <>
      <div className="recipe-ai-edit-review">
        <div style={{ fontWeight: 700, marginBottom: 6 }}>{pendingEdit.summary}</div>
        <ul style={{ margin: 0, paddingLeft: 18, display: 'flex', flexDirection: 'column', gap: 3 }}>
          {pendingEdit.changes.map((change, index) => <li key={index}>{change}</li>)}
        </ul>
      </div>
      <div style={subtleText}>
        Only these changes are made; the rest of the steps stay as they are. Undo reverts them in one step.
      </div>
      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
        <button type="button" onClick={onApply} style={primaryButton(false)}>Apply changes</button>
        <button type="button" onClick={() => void handleDiscard()} style={secondaryButton}>Discard</button>
      </div>
    </>
  )
}
