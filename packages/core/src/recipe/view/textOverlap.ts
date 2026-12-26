/**
 * What one piece of recipe text adds to another, so the Recipe Process can say each thing once (see
 * buildRecipePresentation: a step's explanation and expected result are shown only when they add something to its
 * instruction). Pure, so it is unit-tested.
 */
import { capitalized } from '../../format/words.ts'

const FILLER_WORDS = new Set([
  'the', 'and', 'with', 'into', 'until', 'for', 'its', 'are', 'some', 'your', 'them', 'then',
  'from', 'over', 'all', 'this', 'that', 'out', 'well', 'little', 'bit',
])

/** A rough word stem, enough to match "chopped" with "chop" and "onions" with "onion". Lower-case words only. */
export const stem = (word: string) => {
  let result = word
  for (const suffix of ['ingly', 'ing', 'edly', 'ed', 'ly', 'es', 's']) {
    if (result.length > suffix.length + 2 && result.endsWith(suffix)) {
      result = result.slice(0, -suffix.length)
      break
    }
  }
  if (/([^aeiou])\1$/.test(result)) result = result.slice(0, -1)
  if (result.length > 3 && result.endsWith('e')) result = result.slice(0, -1)
  return result
}

/** Stems that mean the same: units written out ("10 minutes" restates "10 min") and irregular forms ("torn", "tear"). */
const SAME_AS: Record<string, string> = {
  minut: 'min', mins: 'min', hour: 'hr', hrs: 'hr', second: 'sec', secs: 'sec', tablespoon: 'tbsp', teaspoon: 'tsp',
  beaten: 'beat', dri: 'dry', fri: 'fry', frozen: 'freez', ground: 'grind', hot: 'heat', torn: 'tear',
}

/** The stems of a text's meaningful words. */
export const contentWords = (text: string) =>
  text.toLowerCase().split(/[^\p{L}\p{M}\p{N}]+/u).filter((word) => word.length > 2 && !FILLER_WORDS.has(word)).map((word) => {
    const stemmed = stem(word)
    return SAME_AS[stemmed] ?? stemmed
  })

/**
 * Whether `text` only restates what `against` already says: at least 80% of its meaningful words
 * appear there. "Finely chopped onion" restates "Chop the onion finely."; "Edges turn deep golden"
 * doesn't restate "Fry the onions in oil.". Deliberately conservative — when in doubt, show it.
 */
export const restatesText = (text: string, against: string[]) => {
  const words = contentWords(text)
  if (words.length === 0) return true
  const known = new Set(against.flatMap(contentWords))
  return words.filter((word) => known.has(word)).length / words.length >= 0.8
}

/** Words that say nothing about the food itself: "the onions you prepared earlier are now ready to add". */
const GLUE = /\b(?:add(?:ed|ing)?|been|before|but|earlier|ha[ds]|have|just|mixture|now|once|prepared|ready|should|their|they|these|when|while|will|you)\b/gi

/** How much of `text` is news: the share of its meaningful words that appear in none of `against`. */
export const shareOfNews = (text: string, against: readonly string[]): number => {
  const known = new Set(against.flatMap(contentWords))
  const words = contentWords(text.replace(GLUE, ' '))
  return words.length === 0 ? 0 : words.filter((word) => !known.has(word)).length / words.length
}

/** Points back at the step before: "Once the onions are golden, stir in …". */
const LEAD_IN = /^(?:once|when|after|now)\b[^,]*,\s*/i
/** Only announces what was made: "The chopped onions are ready for the masala base." */
const ANNOUNCEMENT = /^(?:your|the|it|they|these|you|keep)\b.*\bready(?!\s+(?:when|once)\b)/i

/**
 * The sentences of a step's explanation that tell the cook something new. The others walk through the step once more
 * ("Once the onions are golden, stir in the garlic you prepared earlier."), which a voice needs and a page doesn't.
 */
export const addedSentences = (explanation: string, against: readonly string[]): string =>
  (explanation.match(/(?:[^.!?;]|\.(?=\d))+[.!?;]*/g) ?? [])
    .map((sentence) => sentence.trim())
    .filter((sentence) => !ANNOUNCEMENT.test(sentence) && shareOfNews(sentence.replace(LEAD_IN, ''), against) > 0.5)
    .map((sentence) => capitalized(sentence.replace(/;$/, '.')))
    .join(' ')

/** Words that start a new phrase of an instruction: "Cut the chicken | into medium pieces | until …". A comma does too. */
const PHRASE_STARTS = new Set([
  'into', 'until', 'till', 'in', 'on', 'over', 'at', 'for', 'with', 'without', 'so', 'then', 'while', 'if',
  'before', 'after', 'and', 'to', 'as', 'under', 'through', 'onto', 'from',
])

const bareWord = (word: string) => word.toLowerCase().replace(/[^a-z]/g, '')

/**
 * What a written description adds to a step's built sentence, so the two can read as one:
 * "Cut the cleaned chicken." + "Cut the chicken into medium pieces." → tail "into medium pieces".
 *
 * Only when the description's first sentence *opens* by restating the built sentence ("Cut the
 * chicken"); its following phrases are kept unless the built sentence already says them ("on
 * medium heat", "for 10 minutes" are dropped next to "over medium heat for 10 min"). The tail
 * starts with the space or comma that joins it to the sentence. Any further sentences come back as
 * `rest`. Null when the description says something else from the start ("Mix well so every piece is
 * coated") — it then stays a separate line.
 */
export const descriptionTail = (description: string, sentence: string): { tail: string; rest: string } | null => {
  const text = description.trim()
  const end = text.search(/[.!?](\s|$)/)
  const first = (end >= 0 ? text.slice(0, end) : text).trim()
  const rest = end >= 0 ? text.slice(end + 1).trim() : ''

  const words = first.split(/\s+/).filter(Boolean)
  /** The comma a phrase follows, if it follows one. */
  const jointAt = (index: number) => /[,;:]$/.exec(words[index - 1] ?? '')?.[0] ?? ''
  const starts = words.flatMap((word, index) => (index > 0 && (jointAt(index) || PHRASE_STARTS.has(bareWord(word))) ? [index] : []))
  if (starts.length === 0 || !restatesText(words.slice(0, starts[0]).join(' '), [sentence])) return null

  const tail = starts
    .map((start, at) => ({ joint: jointAt(start), text: words.slice(start, starts[at + 1]).join(' ').replace(/[,;:]+$/, '') }))
    .filter(({ text }) => !restatesText(text, [sentence]))
    .map(({ joint, text }) => `${joint} ${text}`)
    .join('')
  return { tail, rest }
}
