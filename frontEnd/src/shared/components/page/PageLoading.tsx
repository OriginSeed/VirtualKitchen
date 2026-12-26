import './page.css'

/** Shown while a page's own code is downloaded, the first time it is opened. */
export default function PageLoading() {
  return (
    <div className="vk-state" role="status" style={{ minHeight: '50vh', justifyContent: 'center' }}>
      <p className="vk-loading-text">Loading…</p>
    </div>
  )
}
