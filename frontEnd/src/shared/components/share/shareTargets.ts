/**
 * Share targets: plain share-intent URLs for each network, opened in a new tab. No SDKs or third-party scripts
 * are loaded, so nothing tracks the user until they choose a network and post.
 */

export type ShareChannel =
  | 'native'
  | 'copy'
  | 'whatsapp'
  | 'facebook'
  | 'x'
  | 'pinterest'
  | 'reddit'
  | 'telegram'
  | 'linkedin'
  | 'email'

export interface ShareContent {
  /** The link to share. */
  url: string
  /** A short title, such as the recipe's name. */
  title: string
  /** One line to post with the link. */
  text: string
  /** A picture for networks that pin one (Pinterest). */
  imageUrl?: string | null
}

export interface ShareTarget {
  channel: Exclude<ShareChannel, 'native' | 'copy'>
  label: string
  icon: string
  /** The URL that opens the network's share screen. */
  href: string
}

const q = encodeURIComponent

/** The networks offered for this content, in display order. Pinterest needs a picture, so it's left out without one. */
export function shareTargets(content: ShareContent): ShareTarget[] {
  const { url, title, text, imageUrl } = content
  const message = text ? `${text} ${url}` : url
  const targets: ShareTarget[] = [
    { channel: 'whatsapp', label: 'WhatsApp', icon: '💬', href: `https://wa.me/?text=${q(message)}` },
    { channel: 'facebook', label: 'Facebook', icon: '📘', href: `https://www.facebook.com/sharer/sharer.php?u=${q(url)}` },
    { channel: 'x', label: 'X', icon: '𝕏', href: `https://x.com/intent/post?text=${q(text)}&url=${q(url)}` },
    { channel: 'telegram', label: 'Telegram', icon: '✈️', href: `https://t.me/share/url?url=${q(url)}&text=${q(text)}` },
    { channel: 'reddit', label: 'Reddit', icon: '👽', href: `https://www.reddit.com/submit?url=${q(url)}&title=${q(title)}` },
    { channel: 'linkedin', label: 'LinkedIn', icon: '💼', href: `https://www.linkedin.com/sharing/share-offsite/?url=${q(url)}` },
  ]
  if (imageUrl) {
    targets.push({
      channel: 'pinterest',
      label: 'Pinterest',
      icon: '📌',
      href: `https://pinterest.com/pin/create/button/?url=${q(url)}&media=${q(imageUrl)}&description=${q(title)}`,
    })
  }
  targets.push({
    channel: 'email',
    label: 'Email',
    icon: '✉️',
    href: `mailto:?subject=${q(title)}&body=${q(message)}`,
  })
  return targets
}

/** The line posted with a recipe link. */
export function recipeShareText(recipeName: string): string {
  const name = recipeName.trim()
  return name ? `Try this recipe: ${name} 🍳` : 'Try this recipe 🍳'
}
