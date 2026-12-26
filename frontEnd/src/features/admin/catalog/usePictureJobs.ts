import { useCallback, useEffect, useRef, useState } from 'react'
import { creditsChanged } from '../../../shared/credits/creditSignal'
import { AdminCatalogApi, type CatalogKind, type PictureState } from './adminCatalogApi'
import { NO_PICTURE_JOBS, withPictures } from './pictureJobs'

const LOOK_EVERY_MS = 4000
/** The server makes them in order, so looking at the oldest few is enough. */
const LOOK_AT = 10

/**
 * Asks for pictures and follows them until they are there; `onReady` gets each one. Leaving the page doesn't stop
 * them: they are in the list next time, and asking again joins one that is still being made.
 */
export function usePictureJobs(kind: CatalogKind, onReady: (id: number, imageUrl: string) => void) {
  const [jobs, setJobs] = useState(NO_PICTURE_JOBS)
  const onReadyRef = useRef(onReady)
  useEffect(() => { onReadyRef.current = onReady })

  const take = useCallback((pictures: PictureState[]) => {
    for (const picture of pictures) if (picture.imageUrl) onReadyRef.current(picture.resourceId, picture.imageUrl)
    setJobs((current) => withPictures(current, pictures))
  }, [])

  useEffect(() => {
    if (jobs.making.length === 0) return undefined
    let active = true
    const timer = setTimeout(async () => {
      // Nobody is looking at a tab in the background; the next look is planned all the same.
      if (document.visibilityState === 'hidden') {
        setJobs((current) => ({ ...current }))
        return
      }
      const looks = await Promise.allSettled(jobs.making.slice(0, LOOK_AT).map((id) => AdminCatalogApi.picture(kind, id)))
      if (!active) return
      const pictures = looks.flatMap((look) => (look.status === 'fulfilled' ? [look.value] : []))
      // Always a new state, so the next look is planned even when nothing changed or the server didn't answer.
      take(pictures)
      if (pictures.some((picture) => picture.imageUrl)) creditsChanged()
    }, LOOK_EVERY_MS)
    return () => {
      active = false
      clearTimeout(timer)
    }
  }, [jobs, kind, take])

  const make = useCallback(async (id: number) => take([await AdminCatalogApi.makePicture(kind, id)]), [kind, take])
  /** Returns how many are being made now. */
  const makeMissing = useCallback(async () => {
    const { items } = await AdminCatalogApi.makeMissingPictures(kind)
    take(items)
    return withPictures(NO_PICTURE_JOBS, items).making.length
  }, [kind, take])

  return { making: jobs.making, failed: jobs.failed, make, makeMissing }
}
