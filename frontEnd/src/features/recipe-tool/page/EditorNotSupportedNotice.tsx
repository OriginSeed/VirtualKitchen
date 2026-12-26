import { Link } from 'react-router-dom'

/**
 * Edit steps was open on a wide window that is now as narrow as a phone. The canvas keeps the steps as they were, so
 * the way on is to widen the window again; reading the recipe works at any size.
 */
export default function EditorNotSupportedNotice({ processPath }: { processPath: string }) {
  return (
    <div className="rt-editor-unsupported" role="note">
      <div className="rt-editor-unsupported-icon" aria-hidden>↔️</div>
      <h2>Make the window wider to keep editing</h2>
      <p>Your changes are safe. The step editor needs a little more room.</p>
      <div className="rt-editor-unsupported-actions">
        <Link className="vk-btn vk-btn-primary" to={processPath} replace>Back to the recipe</Link>
      </div>
    </div>
  )
}
