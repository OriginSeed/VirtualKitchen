/**
 * A step's own written instruction with its amounts filled in, as the one sentence to cook by:
 *
 *   "Stir in the @[Baby spinach](ingredient:132), if using, and cook until wilted", 1 cup, 1 minute
 *   → "Stir in 1 cup baby spinach, if using, and cook until wilted (1 min)."
 *
 * Amounts, heat and time live in the step's fields, not in its text. Each amount goes where its ingredient is named,
 * and whatever the text leaves out follows in brackets. Catalog-free (names and amounts are passed in) and pure, so
 * it is unit-tested.
 */
import { nameInSentence, pluralOf, singularOf } from '../../format/words.ts'
import { CUSTOM_INGREDIENT_PREFIX, parseDescription, sameAnnotationTarget, type AnnotationKind } from '../model/stepAnnotations.ts'
import { contentWords, restatesText, stem } from './textOverlap.ts'

/** One run of the sentence: plain words, an amount, or an earlier result (`productId` is its annotation id). */
export type SentenceRun = { text: string; kind?: 'amount' | 'product'; productId?: string }

export type SentenceIngredient = {
  /** Its annotation id (see ingredientAnnotationId). */
  id: string
  /** "green peas". */
  name: string
  quantity: number | null
  /** "1 tbsp", "½"; '' when the step states none. */
  amount: string
  /** Every way its unit is written ("tbsp", "tablespoons"); empty for a plain count ("2 onions"). */
  unitWords: readonly string[]
  /** "to taste", "as needed" or ''. */
  suffix: string
  /** How it is prepared, as said before its name ("finely chopped") or after it ("(at room temperature)"). */
  before: string
  after: string
}

export type SentenceProduct = { kind: Exclude<AnnotationKind, 'ingredient'>; id: string; name: string }

export type WrittenInstructionInput = {
  description: string
  ingredients: readonly SentenceIngredient[]
  /** The earlier results and prepared parts the step works on. */
  products: readonly SentenceProduct[]
  /** What the step's fields state, each with the words said for it when the text doesn't mention it. */
  heat?: { level: string; text: string } | null
  temperature?: { value: number; unit: 'C' | 'F'; text: string } | null
  duration?: { seconds: number; text: string } | null
  interval?: { seconds: number; text: string } | null
}

export type WrittenInstruction = {
  runs: SentenceRun[]
  /** Whether the text names everything the step works on; what it doesn't is only listed in the brackets. */
  complete: boolean
}

/** Longer than this reads as a note, not as one instruction. */
const MAX_LENGTH = 260

// --- what the text says about heat, temperature and time ---

const LEVEL = String.raw`(very[ -]low|low|medium[ -]low|low[ -]medium|medium|moderate|medium[ -]high|high|very[ -]high|gentle)`
const HEAT = new RegExp(String.raw`\b${LEVEL}\s+(?:heat|flame)\b|\b(?:heat|flame)\s+(?:back\s+|down\s+|up\s+)?(?:to|on|at)\s+${LEVEL}\b`, 'gi')
const HEAT_OFF = /\b(?:turn|switch)(?:ed)?\s+off\b|\b(?:off|from)\s+the\s+(?:heat|flame)\b|\b(?:heat|flame)\s+off\b/i
const SAME_LEVEL: Record<string, string> = { 'low-medium': 'medium-low', moderate: 'medium', gentle: 'low' }

const heatLevelsIn = (text: string) => [...text.matchAll(HEAT)].map((match) => {
  const level = (match[1] ?? match[2]).toLowerCase().replace(' ', '-')
  return SAME_LEVEL[level] ?? level
})

const TIME = /(\bevery\s+)?(\d+(?:\.\d+)?)(?:\s*(?:–|-|to|or)\s*(\d+(?:\.\d+)?))?[\s-]*(sec|min|hour|hr)/gi
const UNIT_SECONDS: Record<string, number> = { sec: 1, min: 60, hour: 3600, hr: 3600 }

const timesIn = (text: string) =>
  [...text.replace(/(\d+)\s*h(?:ou)?rs?\s*(?:and\s*)?(\d+)\s*min/gi, (_, hours, minutes) => `${Number(hours) * 60 + Number(minutes)} min`)
    .matchAll(TIME)].map(([, every, from, to, unit]) => {
    const size = UNIT_SECONDS[unit.toLowerCase()]
    return { every: Boolean(every), from: Number(from) * size, to: Number(to ?? from) * size }
  })

const celsius = (value: number, unit: string) => (unit.toUpperCase() === 'F' ? ((value - 32) * 5) / 9 : value)

/** Whether the text already says a value: not at all, the same one, or only others. */
type Stated = 'no' | 'same' | 'other'
const stated = (matches: boolean[]): Stated => (matches.length === 0 ? 'no' : matches.includes(true) ? 'same' : 'other')

const statedParameters = (text: string, { heat, temperature, duration, interval }: WrittenInstructionInput) => {
  const levels = heatLevelsIn(text)
  const times = timesIn(text)
  const time = (seconds: number, every: boolean) =>
    stated(times.filter((entry) => entry.every === every).map((entry) => entry.from <= seconds && seconds <= entry.to))
  return [
    heat && {
      text: heat.text,
      stated: heat.level === 'off'
        ? stated(HEAT_OFF.test(text) ? [true] : [])
        : heat.level === 'custom' ? stated(restatesText(heat.text, [text]) ? [true] : []) : stated(levels.map((level) => level === heat.level)),
    },
    temperature && {
      text: temperature.text,
      stated: stated([...text.matchAll(/(\d{2,3})\s*(?:°|º|degrees?)?\s*([CF])\b/g)]
        .map(([, value, unit]) => Math.abs(celsius(Number(value), unit) - celsius(temperature.value, temperature.unit)) <= 6)),
    },
    duration && { text: duration.text, stated: time(duration.seconds, false) },
    interval && { text: interval.text, stated: time(interval.seconds, true) },
  ].filter((parameter) => parameter != null)
}

// --- finding an ingredient that is only mentioned in plain words ---

/** Words too common to recognise an ingredient by: "powder" could be any of them. */
const GENERIC = new Set(['powder', 'ground', 'fresh', 'dried', 'seeds', 'seed', 'leaves', 'leaf', 'cooking', 'plain', 'whole', 'raw', 'paste', 'sauce'])

/** How a text may name an ingredient, most exact first: "red chili powder", "red chili", "chili". */
const nameForms = (name: string) => {
  const words = name.toLowerCase().split(/\s+/).filter(Boolean)
  const telling = words.filter((word) => !GENERIC.has(word))
  return [words, telling, telling.slice(-1)].filter((form) => form.length > 0).map((form) => form.map(stem))
}

type Piece =
  | { type: 'text'; text: string }
  | { type: 'ingredient'; ingredient: SentenceIngredient | null; words: string }
  | { type: 'product'; id: string; words: string }

type Mention = { piece: number; start: number; end: number }

const mentionsOf = (pieces: readonly Piece[], form: readonly string[]): Mention[] =>
  pieces.flatMap((piece, index) => {
    if (piece.type !== 'text') return []
    const words = [...piece.text.matchAll(/[\p{L}\p{N}’'-]+/gu)]
    return words.flatMap((word, at) => {
      const last = words[at + form.length - 1]
      if (!last || !form.every((part, offset) => stem(words[at + offset][0].toLowerCase()) === part)) return []
      return [{ piece: index, start: word.index, end: last.index + last[0].length }]
    })
  })

/** "until the water is absorbed" is about the water, but not where it goes in. */
const isAside = (before: string) =>
  /\b(?:(?:until|till|once|when|if|so)\b|(?:before|after|while)\s+(?!\p{L}+ing\b))[^,;.:]*$/iu.test(before)

const wordsOf = (pieces: readonly Piece[]) => pieces.map((piece) => (piece.type === 'text' ? piece.text : piece.words)).join('')

/** Where the text names the ingredient in plain words; null when it doesn't, or not clearly enough to put its amount there. */
const findMention = (pieces: readonly Piece[], ingredient: SentenceIngredient, all: readonly SentenceIngredient[]): Mention | null => {
  const forms = nameForms(ingredient.name)
  for (const [index, form] of forms.entries()) {
    const sharesForm = index > 0 && all.some((other) => other !== ingredient && nameForms(other.name).some((it) => it.join() === form.join()))
    const mentions = sharesForm ? [] : mentionsOf(pieces, form)
    if (mentions.length === 0) continue
    const [mention] = mentions
    const lead = wordsOf(pieces.slice(0, mention.piece)) + wordsOf([pieces[mention.piece]]).slice(0, mention.start)
    const isClear = mentions.length === 1 && !isAside(lead)
    return isClear || !(ingredient.amount || ingredient.suffix) ? mention : null
  }
  return null
}

// --- placing an amount ---

const COUNT_WORDS: Record<string, number> = { a: 1, an: 1, one: 1, two: 2, three: 3, four: 4, five: 5, six: 6, half: 0.5, 'half a': 0.5, 'half an': 0.5, '½': 0.5, '¼': 0.25, '¾': 0.75, '⅓': 1 / 3, '⅔': 2 / 3 }
const COUNT = String.raw`(?:\d+(?:\.\d+)?|half an?|[½¼¾⅓⅔]|an?|one|two|three|four|five|six)`
const UNIT = String.raw`(?:tsp|teaspoons?|tbsp|tablespoons?|cups?|kg|g|grams?|ml|l|lit(?:er|re)s?|oz|ounces?|lbs?|pounds?|cloves?|pinch(?:es)?|dash(?:es)?|splash(?:es)?|drizzle|handfuls?|bunch(?:es)?|sprigs?|slices?|sticks?|stalks?|leaf|leaves|pieces?|cans?|tins?|jars?|packets?|knobs?|drops?|inch(?:es)?|cm)`
/** An amount the writer put before the name: "10–12 ", "a pinch of ", "2 tablespoons of ". */
const OWN_AMOUNT = new RegExp(String.raw`(^|[\s(])(${COUNT})(?:\s*(?:–|-|to|or)\s*(${COUNT}))?(?:\s*(${UNIT}))?(?:\s+of)?(?:\s+the)?\s+$`, 'iu')
/** One without a number: "some ", "a little ". */
const VAGUE_AMOUNT = /(^|[\s(])(?:some|enough|an?\s+(?:little|few|bit\s+of))\s+$/i
const ARTICLE = /(^|[\s(])(?:the|an?)\s+((?:[\p{L}\p{N}’'-]+\s+){0,2})$/iu

const countOf = (text: string) => COUNT_WORDS[text.toLowerCase()] ?? Number(text)

/** Part of something bigger, so the amount can't take the article's place: "the remaining butter (1 tbsp)". */
const SHARED = /\b(?:remaining|rest|remainder|half|other|same|reserved|leftover|last|first|second|extra|more|all|both|most|each)\b/i
const CONNECTING = /^(?:and|or|with|in|of|to|into|onto|on|over|plus|from|using|then|by|for|at|as|under|through)$/i
/** Names something made from the ingredient, not the ingredient itself: "the @onion mixture", "the @egg whites". */
const COMPOUND = /^\s+(?:mixture|mix|sauce|paste|purée|puree|batter|dough|base|layer|marinade|whites?|yolks?|skins?|pan|pot|bowl|slices?|pieces?|cubes?|strips?)\b/i

/** Where an amount goes, given the words that lead up to its ingredient. */
type Place =
  /** Before the name, in place of `from` characters of the lead-in, followed by the words kept from it. */
  | { at: 'before'; from: number; kept: string }
  | { at: 'after' }
  /** The text already says it, from this character on. */
  | { at: 'said'; from: number }

const placeFor = (lead: string, { quantity, unitWords }: SentenceIngredient): Place => {
  /** Where a match starts, without the space or bracket before it. */
  const startOf = (match: RegExpExecArray) => match.index + match[1].length
  const own = OWN_AMOUNT.exec(lead)
  // A bare "a"/"an" is an article, handled below.
  if (own && (own[4] || !/^an?$/i.test(own[2]))) {
    const from = countOf(own[2])
    const to = own[3] ? countOf(own[3]) : from
    const sameUnit = own[4] ? unitWords.includes(own[4].toLowerCase()) : unitWords.length === 0
    const agrees = sameUnit && quantity != null && quantity >= from - 0.01 && quantity <= to + 0.01
    return agrees ? { at: 'said', from: startOf(own) } : { at: 'before', from: startOf(own), kept: '' }
  }
  const vague = VAGUE_AMOUNT.exec(lead)
  if (vague) return { at: 'before', from: startOf(vague), kept: '' }

  const article = ARTICLE.exec(lead)
  const kept = article?.[2] ?? ''
  if (article && !kept.split(/\s+/).some((word) => CONNECTING.test(word))) {
    const shared = SHARED.test(kept) || /\b(?:all|half|most|some|rest|each|both)(?:\s+of)?$/i.test(lead.slice(0, article.index))
    return shared ? { at: 'after' } : { at: 'before', from: startOf(article), kept }
  }
  const word = /([\p{L}’'-]+)\s*$/u.exec(lead)?.[1]
  const follows = !word || /[,;:.(–—/]\s*$/.test(lead) || CONNECTING.test(word)
    // The verb that opens a clause: "Add", "and gently fold".
    || /(?:^|[,;:.]\s+|\b(?:and|or|then)\s+)(?:\p{L}+ly\s+)?[\p{L}-]+\s+$/iu.test(lead)
  return follows ? { at: 'before', from: lead.length, kept: '' } : { at: 'after' }
}

/** "2 onions", "1 green chili": a plain count's name takes its number; anything measured keeps the name as it is. */
const inNumber = (words: string, { quantity, unitWords }: SentenceIngredient) =>
  (quantity == null || unitWords.length > 0 ? words : quantity > 1 ? pluralOf(words) : singularOf(words))

// --- the sentence ---

/** Null when there is no usable text: none, one too long to be an instruction, or one that contradicts the step's fields. */
export const writtenInstruction = (input: WrittenInstructionInput): WrittenInstruction | null => {
  const { ingredients, products } = input
  const segments = parseDescription(input.description.replace(/\s+/g, ' ').trim().replace(/[.\s]+$/, ''))
  const plain = segments.map((segment) => (segment.type === 'text' ? segment.text : segment.label)).join('')
  if (!plain || plain.length > MAX_LENGTH) return null
  const parameters = statedParameters(plain, input)
  if (parameters.some((parameter) => parameter.stated === 'other')) return null

  let pieces = segments.map((segment): Piece => {
    if (segment.type === 'text') return { type: 'text', text: segment.text }
    if (segment.kind !== 'ingredient') return { type: 'product', id: segment.id, words: segment.label }
    return {
      type: 'ingredient',
      ingredient: ingredients.find((ingredient) => sameAnnotationTarget(segment, 'ingredient', ingredient.id)) ?? null,
      words: segment.id.startsWith(CUSTOM_INGREDIENT_PREFIX) ? segment.label : nameInSentence(segment.label),
    }
  })
  const missing: SentenceIngredient[] = []
  for (const ingredient of ingredients) {
    if (pieces.some((piece) => piece.type === 'ingredient' && piece.ingredient === ingredient)) continue
    const mention = findMention(pieces, ingredient, ingredients)
    if (!mention) {
      missing.push(ingredient)
      continue
    }
    const { text } = pieces[mention.piece] as { text: string }
    pieces = [
      ...pieces.slice(0, mention.piece),
      { type: 'text', text: text.slice(0, mention.start) },
      { type: 'ingredient', ingredient, words: text.slice(mention.start, mention.end) },
      { type: 'text', text: text.slice(mention.end) },
      ...pieces.slice(mention.piece + 1),
    ]
  }
  const complete = missing.length === 0 && products.every((product) => {
    const known = new Set(contentWords(plain))
    const words = contentWords(product.name)
    return pieces.some((piece) => piece.type === 'product' && piece.id === product.id)
      || (words.length > 0 && words.filter((word) => known.has(word)).length >= words.length / 2)
  })

  const runs: SentenceRun[] = []
  const say = (text: string, run: Omit<SentenceRun, 'text'> = {}) => {
    const last = runs.at(-1)
    if (!text) return
    if (last && !last.kind && !run.kind) last.text += text
    else runs.push({ text, ...run })
  }
  /** Takes back the end of what was just said, from this character of its last run on. */
  const unsay = (from: number) => {
    const last = runs.at(-1)
    if (last && !last.kind) last.text = last.text.slice(0, from)
  }
  const isNews = (words: string) => words !== '' && !restatesText(words, [plain])
  const said = new Set<SentenceIngredient>()
  const unplaced = [...missing]

  pieces.forEach((piece, index) => {
    if (piece.type === 'text') return say(piece.text)
    if (piece.type === 'product') return say(piece.words, { kind: 'product', productId: piece.id })
    const { ingredient } = piece
    if (!ingredient || said.has(ingredient)) return say(piece.words)
    const spoken = wordsOf(pieces.slice(0, index))
    said.add(ingredient)

    const next = pieces[index + 1]
    const following = next?.type === 'text' ? next.text : ''
    // "2 sliced green chilies", unless the writer describes it already ("ripe tomatoes") or slicing is the step itself:
    // then only how it is done can be missing ("Slice 1 onion thinly").
    const isPlainName = contentWords(piece.words).every((word) => contentWords(ingredient.name).includes(word))
    const [style, ...manner] = ingredient.before.split(' ').reverse()
    const before = isPlainName && isNews(style) ? `${ingredient.before} ` : ''
    const how = isPlainName && !before && isNews(manner.join(' ')) && /^(?:$|[,;:.]| and\b)/.test(following) ? ` ${manner.join(' ')}` : ''
    const last = runs.at(-1)
    const lead = last && !last.kind ? last.text : ''

    if (!ingredient.amount) {
      say(`${before}${piece.words}`)
    } else if (COMPOUND.test(following) || isAside(spoken)) {
      say(piece.words)
      unplaced.push(ingredient)
    } else {
      const place = placeFor(lead, ingredient)
      if (place.at === 'said') {
        const amount = lead.slice(place.from).replace(/(?:\s+of)?(?:\s+the)?\s+$/i, '')
        unsay(place.from)
        say(amount, { kind: 'amount' })
        say(`${lead.slice(place.from + amount.length)}${piece.words}`)
      } else if (place.at === 'after') {
        say(`${before}${piece.words} (`)
        say(ingredient.amount, { kind: 'amount' })
        say(')')
      } else {
        unsay(place.from)
        say(ingredient.amount, { kind: 'amount' })
        say(` ${place.kept}${before}${inNumber(piece.words, ingredient)}`)
      }
    }
    say(how)
    if (isNews(ingredient.suffix)) {
      // "salt and black pepper to taste": once, after the last of them.
      const after = pieces[index + 2]
      const shared = /^\s*(?:,|and|or|, and|, or)\s*$/.test(following) && after?.type === 'ingredient' && after.ingredient?.suffix === ingredient.suffix
      if (!shared) say(` ${ingredient.suffix}`)
    }
    if (isNews(ingredient.after)) say(` ${ingredient.after}`)
  })

  const extras: SentenceRun[][] = [
    ...unplaced.map((ingredient): SentenceRun[] => (ingredient.amount
      ? [{ text: ingredient.amount, kind: 'amount' }, { text: ` ${inNumber(ingredient.name, ingredient)}` }]
      : [{ text: [ingredient.name, ingredient.suffix].filter(Boolean).join(' ') }])),
    ...parameters.filter((parameter) => parameter.stated === 'no').map((parameter): SentenceRun[] => [{ text: parameter.text }]),
  ]
  extras.forEach((extra, index) => {
    say(index === 0 ? ' (' : ', ')
    extra.forEach(({ text, ...run }) => say(text, run))
  })
  if (extras.length > 0) say(')')
  if (!/[!?]$/.test(plain) || extras.length > 0) say('.')
  const [first] = runs
  first.text = first.text.charAt(0).toUpperCase() + first.text.slice(1)
  return { runs, complete }
}
