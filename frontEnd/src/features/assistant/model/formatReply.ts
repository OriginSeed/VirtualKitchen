/**
 * The assistant writes plain text with "- " bullets and **bold**. This turns it into a small block structure the
 * drawer renders as React elements, so model text is never interpreted as HTML.
 */

export type InlinePart = { text: string; bold: boolean }

export type ReplyBlock =
  | { kind: 'paragraph'; parts: InlinePart[] }
  | { kind: 'list'; ordered: boolean; items: InlinePart[][] }

const BULLET = /^\s*(?:[-*•])\s+(.*)$/
const NUMBERED = /^\s*\d+[.)]\s+(.*)$/

/** Splits one line on **bold** markers; an unmatched ** stays literal text. */
export function parseInline(line: string): InlinePart[] {
  const parts: InlinePart[] = []
  let rest = line
  while (rest.length > 0) {
    const open = rest.indexOf('**')
    const close = open < 0 ? -1 : rest.indexOf('**', open + 2)
    if (open < 0 || close < 0) {
      parts.push({ text: rest, bold: false })
      break
    }
    if (open > 0) parts.push({ text: rest.slice(0, open), bold: false })
    const inner = rest.slice(open + 2, close)
    if (inner) parts.push({ text: inner, bold: true })
    rest = rest.slice(close + 2)
  }
  return parts
}

export function formatReply(text: string): ReplyBlock[] {
  const blocks: ReplyBlock[] = []
  let paragraph: string[] = []
  let list: { ordered: boolean; items: InlinePart[][] } | null = null

  const flushParagraph = () => {
    if (paragraph.length > 0) blocks.push({ kind: 'paragraph', parts: parseInline(paragraph.join(' ')) })
    paragraph = []
  }
  const flushList = () => {
    if (list) blocks.push({ kind: 'list', ...list })
    list = null
  }

  for (const raw of text.replace(/\r\n?/g, '\n').split('\n')) {
    const line = raw.trim()
    const bullet = BULLET.exec(raw)
    const numbered = bullet ? null : NUMBERED.exec(raw)
    if (!line) {
      flushParagraph()
      flushList()
    } else if (bullet || numbered) {
      flushParagraph()
      const ordered = numbered != null
      if (list && list.ordered !== ordered) flushList()
      if (!list) list = { ordered, items: [] }
      list.items.push(parseInline(((bullet ?? numbered) as RegExpExecArray)[1].trim()))
    } else {
      flushList()
      paragraph.push(line)
    }
  }
  flushParagraph()
  flushList()
  return blocks
}
