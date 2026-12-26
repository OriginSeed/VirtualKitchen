import { plural } from '../../../shared/format/number'

/** How many there are, with Newer / Older once the server hands them out in more than one page. */
export default function AdminPager({ page, pageSize, total, noun, onPage }: {
  page: number
  pageSize: number
  total: number
  /** What is listed, for one of them: "report". */
  noun: string
  onPage: (page: number) => void
}) {
  const pages = Math.max(1, Math.ceil(total / pageSize))
  if (pages === 1) return <p className="admin-list-muted admin-list-count">{plural(total, noun)}</p>
  return (
    <div className="admin-list-pager">
      <button type="button" className="vk-btn vk-btn-secondary vk-btn-sm" disabled={page === 0} onClick={() => onPage(page - 1)}>← Newer</button>
      <span className="admin-list-muted">Page {page + 1} of {pages} · {plural(total, noun)}</span>
      <button type="button" className="vk-btn vk-btn-secondary vk-btn-sm" disabled={page + 1 >= pages} onClick={() => onPage(page + 1)}>Older →</button>
    </div>
  )
}
