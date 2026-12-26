/**
 * Where a step's picture lives on a stored STEP node: as flat fields when the AI jobs on the server wrote it, or nested
 * under `visualization` once the editor normalised the node. A node can have both; the flat ones were then written
 * later, so they win, even when they are null (the picture was taken away again).
 */

type NodeData = Record<string, unknown>

const FLAT_KEYS = ['visualizationAssetId', 'imagePrompt', 'imageUrl'] as const

/** Every key a step's picture can be stored under. */
export const STEP_PICTURE_KEYS = ['visualization', ...FLAT_KEYS] as const

export type StepPicture = { assetId?: number; imageUrl?: string; imagePrompt?: string }

const text = (value: unknown) => (typeof value === 'string' && value ? value : undefined)

/** The step's current picture, or undefined when it has none. */
export const stepPictureOf = (data: NodeData | null | undefined): StepPicture | undefined => {
  if (!data) return undefined
  const nested = data.visualization && typeof data.visualization === 'object' ? (data.visualization as NodeData) : {}
  const [assetId, imageUrl, imagePrompt] = FLAT_KEYS.some((key) => key in data)
    ? [data.visualizationAssetId, data.imageUrl, data.imagePrompt]
    : [nested.assetId, nested.imageUrl, nested.imagePrompt]
  const picture: StepPicture = {
    assetId: typeof assetId === 'number' ? assetId : undefined,
    imageUrl: text(imageUrl),
    imagePrompt: text(imagePrompt),
  }
  return picture.assetId == null && !picture.imageUrl && !picture.imagePrompt ? undefined : picture
}

/** `data` without any picture; the same object when it has none. */
export const withoutStepPicture = <T extends NodeData>(data: T): T => {
  if (!STEP_PICTURE_KEYS.some((key) => key in data)) return data
  const rest = { ...data }
  for (const key of STEP_PICTURE_KEYS) delete rest[key]
  return rest
}

/** `data` with exactly the picture `source` has (or none); the same object when nothing changes. */
export const withStepPictureOf = <T extends NodeData>(data: T, source: NodeData): T => {
  if (JSON.stringify(stepPictureOf(data)) === JSON.stringify(stepPictureOf(source))) return data
  const result: NodeData = { ...withoutStepPicture(data) }
  for (const key of STEP_PICTURE_KEYS) if (key in source) result[key] = source[key]
  return result as T
}
