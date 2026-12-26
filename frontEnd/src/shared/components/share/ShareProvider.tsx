import { useCallback, useMemo, useRef, useState, type ReactNode } from 'react'
import { ShareApi, httpStatusOf } from '../../../api'
import { errorMessage } from '../../errors'
import { useNotifications } from '../notifications/notificationContext'
import { ShareContext, type ShareContextValue, type ShareLinkInput, type ShareRecipeInput } from './shareContext'
import ShareDialog from './ShareDialog'
import { recipeShareText } from './shareTargets'

/**
 * Hosts the app's single share dialog. Components call {@link useShare}; a recipe's share link is fetched (and
 * created on first use) before the dialog opens.
 */
export function ShareProvider({ children }: { children: ReactNode }) {
  const { notifyError } = useNotifications()
  const [open, setOpen] = useState<ShareLinkInput | null>(null)

  /** Counts what was asked to be shared: only the last one may open the dialog when its link arrives. */
  const asked = useRef(0)

  const shareLink = useCallback((input: ShareLinkInput) => {
    asked.current += 1
    setOpen(input)
  }, [])

  const shareRecipe = useCallback(async (input: ShareRecipeInput) => {
    const request = ++asked.current
    try {
      const link = await ShareApi.getShareLink(input.id)
      if (request !== asked.current) return
      setOpen({
        url: link.shareUrl,
        title: input.name,
        text: recipeShareText(input.name),
        imageUrl: input.imageUrl,
        source: input.source,
        recipeId: input.id,
        intro: input.intro,
      })
    } catch (error) {
      notifyError(httpStatusOf(error) === 409
        ? 'Make this recipe public before sharing it.'
        : errorMessage(error, 'Unable to share this recipe right now'))
    }
  }, [notifyError])

  const value = useMemo<ShareContextValue>(() => ({ shareRecipe, shareLink }), [shareRecipe, shareLink])

  return (
    <ShareContext.Provider value={value}>
      {children}
      {open && <ShareDialog share={open} onClose={() => setOpen(null)} />}
    </ShareContext.Provider>
  )
}
