import type { PictureState } from './adminCatalogApi'

/** The pictures being made, and why some could not be. */
export interface PictureJobs {
  /** Item ids, first asked first. */
  making: readonly number[]
  failed: ReadonlyMap<number, string>
}

export const NO_PICTURE_JOBS: PictureJobs = { making: [], failed: new Map() }

const FAILED_TEXT = 'The picture couldn’t be made.'

const isBeingMade = (picture: PictureState) => picture.status === 'QUEUED' || picture.status === 'GENERATING'

/** The server's reason without the name of the error in front of it. */
export const failureText = (reason: string | null): string => {
  const text = reason?.replace(/^\w+(Exception|Error)\b:?\s*/, '').trim()
  return text ? `${FAILED_TEXT} ${text}` : FAILED_TEXT
}

/** The jobs after the server said how these pictures stand (after asking for them, or when looking again). */
export const withPictures = (jobs: PictureJobs, pictures: readonly PictureState[]): PictureJobs => {
  const making = new Set(jobs.making)
  const failed = new Map(jobs.failed)
  for (const picture of pictures) {
    making.delete(picture.resourceId)
    failed.delete(picture.resourceId)
    if (picture.imageUrl) continue
    if (isBeingMade(picture)) making.add(picture.resourceId)
    else failed.set(picture.resourceId, failureText(picture.failureReason))
  }
  // One still being made keeps its place, so the oldest are always looked at first.
  const kept = jobs.making.filter((id) => making.has(id))
  return { making: [...kept, ...[...making].filter((id) => !kept.includes(id))], failed }
}
