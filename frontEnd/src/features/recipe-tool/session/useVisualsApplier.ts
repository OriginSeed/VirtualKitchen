import { useEffect, useRef } from 'react'
import { isTrackedJobActive, type JobTracker, type TrackedJob } from '../jobs/jobTracker'
import { withRecipeStepVisualization } from '../model/recipeStepData'
import { storyboardStepChanges } from '../model/storyboardView'
import type { SessionStore } from './persistence/sessionStore'

/**
 * Applies step images made in the background (Generate Visuals results, and the panel images a storyboard put on
 * the steps) to the session as they arrive, whether or not that process's
 * canvas is open — so leaving a process mid-job (or coming back after a reload) still shows every image
 * generated so far, and a later save can't send nodes missing them. Not an edit: no history entry and no
 * autosave of its own (the job already stored these images on the backend). Calls `onApplied` after changing the
 * session, and `onFinished` once a job that was running has ended, to read the pictures as they are stored (a job
 * can start and end between two looks at it). Idle while `enabled` is false (still loading).
 */
export function useVisualsApplier({ enabled, recipeId, jobTracker, store, onApplied, onFinished }: {
  enabled: boolean
  recipeId: number
  jobTracker: JobTracker
  store: SessionStore
  onApplied: () => void
  onFinished: () => void
}) {
  const appliedStepsRef = useRef(new Set<string>())
  useEffect(() => {
    if (!enabled) return undefined
    const pictureJobs = () => jobTracker.all().filter((tracked) => tracked.recipeId === recipeId && tracked.kind !== 'generation')
    // Pictures of a job that had ended before the recipe was loaded are in what was loaded, or have been replaced
    // since (a picture fixed from feedback): they are not put on the steps again.
    for (const tracked of pictureJobs()) {
      if (!isTrackedJobActive(tracked)) appliedKeysOf(tracked).forEach((key) => appliedStepsRef.current.add(key))
    }
    let running = new Set(pictureJobs().filter(isTrackedJobActive).map(jobIdOf))
    const applyVisuals = () => {
      const jobs = pictureJobs()
      if (jobs.some((tracked) => running.has(jobIdOf(tracked)) && !isTrackedJobActive(tracked))) onFinished()
      running = new Set(jobs.filter(isTrackedJobActive).map(jobIdOf))
      let changed = false
      for (const tracked of jobTracker.all()) {
        if (tracked.kind !== 'visuals' || tracked.recipeId !== recipeId) continue
        const fresh = tracked.job.steps.filter((step) =>
          step.success && step.visualizationAssetId != null && !appliedStepsRef.current.has(`${tracked.job.jobId}:${step.stepId}`))
        if (fresh.length === 0) continue

        const freshByStepId = new Map(fresh.map((step) => [step.stepId, step]))
        store.setProcesses(store.processes.map((process) => {
          if (process.id !== tracked.processId) return process
          return {
            ...process,
            nodes: process.nodes.map((node) => {
              const step = freshByStepId.get(node.id)
              if (!step || node.kind !== 'STEP') return node
              return {
                ...node,
                data: withRecipeStepVisualization(node.data, {
                  assetId: step.visualizationAssetId,
                  imageUrl: step.imageUrl ?? undefined,
                  status: 'generated',
                }) as unknown as Record<string, unknown>,
              }
            }),
          }
        }))
        fresh.forEach((step) => appliedStepsRef.current.add(`${tracked.job.jobId}:${step.stepId}`))
        changed = true
      }
      // A storyboard puts each panel's image on one step, in either process: same rule, one step list for the recipe.
      for (const tracked of jobTracker.all()) {
        if (tracked.kind !== 'storyboard' || tracked.recipeId !== recipeId) continue
        const fresh = storyboardStepChanges(tracked.job).filter((step) =>
          !appliedStepsRef.current.has(`${tracked.job.jobId}:${step.stepId}`))
        if (fresh.length === 0) continue

        const freshByStepId = new Map(fresh.map((step) => [step.stepId, step]))
        store.setProcesses(store.processes.map((process) => ({
          ...process,
          nodes: process.nodes.map((node) => {
            const step = freshByStepId.get(node.id)
            if (!step || node.kind !== 'STEP' || step.processId !== process.id) return node
            return {
              ...node,
              // A step an earlier storyboard had illustrated, and this one did not, has its image removed.
              data: withRecipeStepVisualization(node.data, step.cleared ? { status: 'not_generated' } : {
                assetId: step.visualizationAssetId ?? undefined,
                imagePrompt: step.imagePrompt ?? undefined,
                imageUrl: step.imageUrl ?? undefined,
                status: 'generated',
              }) as unknown as Record<string, unknown>,
            }
          }),
        })))
        fresh.forEach((step) => appliedStepsRef.current.add(`${tracked.job.jobId}:${step.stepId}`))
        changed = true
      }
      // A step image fixed from feedback: the new image and prompt, on that one step, once it finished.
      for (const tracked of jobTracker.all()) {
        if (tracked.kind !== 'stepfix' || tracked.recipeId !== recipeId) continue
        const { job } = tracked
        const appliedKey = `${job.fixId}:${job.reverted ? 'reverted' : 'fixed'}`
        if (job.status !== 'COMPLETED' || !job.imageUrl || appliedStepsRef.current.has(appliedKey)) continue
        store.setProcesses(store.processes.map((process) => (process.id !== job.processId ? process : {
          ...process,
          nodes: process.nodes.map((node) => (node.id !== job.stepId || node.kind !== 'STEP' ? node : {
            ...node,
            data: withRecipeStepVisualization(node.data, job.reverted
              ? (job.previousImageUrl ? { imageUrl: job.previousImageUrl, imagePrompt: job.previousPrompt ?? undefined, status: 'generated' } : { status: 'not_generated' })
              : {
                assetId: job.visualizationAssetId ?? undefined,
                imagePrompt: job.imagePrompt ?? undefined,
                imageUrl: job.imageUrl ?? undefined,
                status: 'generated',
              }) as unknown as Record<string, unknown>,
          })),
        })))
        appliedStepsRef.current.add(appliedKey)
        changed = true
      }
      if (changed) onApplied()
    }
    applyVisuals()
    return jobTracker.subscribe(applyVisuals)
  }, [enabled, recipeId, jobTracker, store, onApplied, onFinished])
}

const jobIdOf = (tracked: TrackedJob) => (tracked.kind === 'workflow' ? tracked.job.workflowId
  : tracked.kind === 'stepfix' ? tracked.job.fixId : tracked.job.jobId)

/** The keys under which everything a job has drawn so far counts as applied. */
const appliedKeysOf = (tracked: TrackedJob): string[] => {
  switch (tracked.kind) {
    case 'visuals': return tracked.job.steps.map((step) => `${tracked.job.jobId}:${step.stepId}`)
    case 'storyboard': return storyboardStepChanges(tracked.job).map((step) => `${tracked.job.jobId}:${step.stepId}`)
    case 'stepfix': return [`${tracked.job.fixId}:${tracked.job.reverted ? 'reverted' : 'fixed'}`]
    default: return []
  }
}
