import { Link } from 'react-router-dom'

type EditorNotSupportedNoticeProps = {
  /** The Recipe Process (reading view) of this recipe. */
  processPath: string
  /** Opens the name & description dialog, which works on phones. */
  onEditDetails?: () => void
  /** Opens the phone step list (add, edit, reorder and delete steps); owners only. */
  onEditSteps?: () => void
}

/**
 * The Recipe Editor tab on a phone: the canvas, its panels and the step editor need a tablet or computer screen,
 * so the editor isn't offered here. Reading, cook mode, ordering and the recipe's name & description stay
 * available.
 */
export default function EditorNotSupportedNotice({ processPath, onEditDetails, onEditSteps }: EditorNotSupportedNoticeProps) {
  return (
    <div className="rt-editor-unsupported" role="note">
      <div className="rt-editor-unsupported-icon" aria-hidden>🖥️</div>
      <h2>The flow editor isn’t available on phones</h2>
      <p>
        The flow editor needs a tablet or computer screen. On this phone you can still edit the steps as a list,
        read the recipe, cook along, order it and edit its name and description.
      </p>
      <div className="rt-editor-unsupported-actions">
        {onEditSteps && (
          <button type="button" className="vk-btn vk-btn-primary" onClick={onEditSteps}>
            📝 Edit steps
          </button>
        )}
        <Link className={`vk-btn ${onEditSteps ? 'vk-btn-secondary' : 'vk-btn-primary'}`} to={processPath} replace>
          📖 Open the Recipe Process
        </Link>
        {onEditDetails && (
          <button type="button" className="vk-btn vk-btn-secondary" onClick={onEditDetails}>
            ✏️ Edit name &amp; description
          </button>
        )}
      </div>
    </div>
  )
}
