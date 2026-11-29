import { useMemo } from 'react'
import { formatReply, type InlinePart } from '../model/formatReply'

const Inline = ({ parts }: { parts: InlinePart[] }) => (
  <>{parts.map((part, index) => (part.bold ? <strong key={index}>{part.text}</strong> : <span key={index}>{part.text}</span>))}</>
)

/** The assistant's text with its paragraphs, lists and bold parts, rendered as plain React text (never HTML). */
export default function ReplyText({ text }: { text: string }) {
  const blocks = useMemo(() => formatReply(text), [text])
  return (
    <>
      {blocks.map((block, index) => {
        if (block.kind === 'paragraph') return <p key={index}><Inline parts={block.parts} /></p>
        const items = block.items.map((item, itemIndex) => <li key={itemIndex}><Inline parts={item} /></li>)
        return block.ordered ? <ol key={index}>{items}</ol> : <ul key={index}>{items}</ul>
      })}
    </>
  )
}
