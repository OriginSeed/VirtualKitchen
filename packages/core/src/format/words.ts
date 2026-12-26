/** English word forms for recipe text: one or many, and a catalog name inside a sentence. Pure, so it is unit-tested. */

/** The words of a name that keep their capital in a sentence: "Kashmiri chili powder", "Greek yogurt". */
const PROPER = new Set([
  'american', 'bengali', 'brussels', 'cajun', 'chinese', 'danish', 'dijon', 'english', 'french', 'german', 'goan', 'greek',
  'himalayan', 'hungarian', 'indian', 'irish', 'italian', 'japanese', 'kashmiri', 'korean', 'lebanese', 'mexican', 'moroccan',
  'persian', 'punjabi', 'scotch', 'sichuan', 'spanish', 'swiss', 'szechuan', 'thai', 'turkish', 'vietnamese', 'worcestershire',
])

export const capitalized = (text: string): string => text.charAt(0).toUpperCase() + text.slice(1)

/** A name written like a heading, inside a sentence: "Olive Oil" → "olive oil", "Kashmiri Chili Powder" → "Kashmiri chili powder". */
export const nameInSentence = (name: string): string =>
  name.trim().replace(/[\p{L}\p{N}]+/gu, (word) => {
    const lower = word.toLowerCase()
    if (PROPER.has(lower)) return capitalized(lower)
    return /^\p{Lu}{2,}$/u.test(word) ? word : lower
  })

/** More than one, by the last word: "onion" → "onions", "bay leaf" → "bay leaves". A plural stays as it is. */
export const pluralOf = (words: string): string => {
  if (/(?:s|zucchini)$/i.test(words)) return words
  if (/(?:lea|loa|hal)f$/i.test(words)) return `${words.slice(0, -1)}ves`
  if (/[^aeiou]y$/i.test(words)) return `${words.slice(0, -1)}ies`
  if (/(?:x|z|ch|sh|chili|potato|tomato|mango)$/i.test(words)) return `${words}es`
  return `${words}s`
}

/** Just one, by the last word: "onions" → "onion", "green chilies" → "green chili". */
export const singularOf = (words: string): string => {
  if (/(?:lea|loa|hal)ves$/i.test(words)) return `${words.slice(0, -3)}f`
  if (/(?:x|z|ch|sh|chili|potato|tomato|mango)es$/i.test(words)) return words.slice(0, -2)
  if (/[^aeiou]ies$/i.test(words)) return `${words.slice(0, -3)}y`
  return /[^siu]s$/i.test(words) ? words.slice(0, -1) : words
}
