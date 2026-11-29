import { createContext, useContext } from 'react'
import type { ShareContent } from './shareTargets'

/** Where a share started, for analytics (e.g. "recipe_tool", "recipe_card", "published", "public_page"). */
export type ShareSource = string

export interface ShareRecipeInput {
  id: number
  name: string
  imageUrl?: string | null
  source: ShareSource
  /** A line shown above the options, e.g. right after publishing. */
  intro?: string
}

export interface ShareLinkInput extends ShareContent {
  source: ShareSource
  recipeId?: number
  intro?: string
}

export interface ShareContextValue {
  /** Gets the public recipe's share link and opens the share options. */
  shareRecipe: (input: ShareRecipeInput) => Promise<void>
  /** Opens the share options for a link already known (e.g. on the public recipe page). */
  shareLink: (input: ShareLinkInput) => void
}

export const ShareContext = createContext<ShareContextValue | null>(null)

/** Sharing to social networks: `shareRecipe` for a recipe, `shareLink` for a known link. */
export function useShare(): ShareContextValue {
  const context = useContext(ShareContext)
  if (!context) {
    throw new Error('useShare must be used within a ShareProvider')
  }
  return context
}
