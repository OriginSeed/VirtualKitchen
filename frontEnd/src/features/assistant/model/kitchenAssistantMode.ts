import type { KitchenAssistantMode } from '../components/AssistantDrawer'

/** Where the AI kitchen assistant remembers its last mode on this device. */
const MODE_KEY = 'vk.kitchenAssistant.mode'

/** The mode the drawer opens in: the last one used, else "Create a recipe". */
export const readKitchenAssistantMode = (): KitchenAssistantMode => {
  try {
    return window.localStorage.getItem(MODE_KEY) === 'GLOBAL' ? 'GLOBAL' : 'CREATE'
  } catch {
    return 'CREATE'
  }
}

/** Remembers `mode`, so the drawer opens in it next time it mounts (New Recipe's "Ask AI to plan it" opens the creator). */
export function openKitchenAssistantIn(mode: KitchenAssistantMode) {
  try {
    window.localStorage.setItem(MODE_KEY, mode)
  } catch {
    // Storage unavailable: the mode just isn't remembered (the drawer's default is CREATE).
  }
}
