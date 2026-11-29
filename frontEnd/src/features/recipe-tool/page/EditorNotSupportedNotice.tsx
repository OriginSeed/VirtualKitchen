import { Link } from 'react-router-dom'

type EditorNotSupportedNoticeProps = {
  /** The Recipe Process (reading view) of this recipe. */
  processPath: string
  /** Opens the name & description dialog, which works on phones. */
  onEditDetails?: () => void
}

/**
 * The Recipe Editor tab on a phone: the canvas, its panels and the step editor need a tablet or computer screen,
 * so the editor isn't offered here. Reading, cook mode, ordering and the recipe's name & description stay
 * available.
 */
export default function EditorNotSupportedNotice({ processPath, onEditDetails }: EditorNotSupportedNoticeProps) {
  return (
    <div className="rt-editor-unsupported" role="note">
      <div className="rt-editor-unsupported-icon" aria-hidden>🖥️</div>
      <h2>Recipe editing isn’t available on phones</h2>
      <p>
        The recipe editor needs a tablet or computer screen. On this phone you can still read the recipe, cook
        along, order it and edit its name and description.
      </p>
      <div className="rt-editor-unsupported-actions">
        <Link className="vk-btn vk-btn-primary" to={processPath} replace>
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
