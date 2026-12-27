import { useEffect } from 'react'
import { useNotifications } from '../../../shared/components/notifications/notificationContext'
import { playTimerSound } from './cookTimerSound'
import { cookTimerStore } from './useCookTimers'

/** Rings Cook mode's step timers wherever the user is in the app: a beep, a vibration and a message. */
export default function CookTimerAlerts() {
  const { notifyInfo } = useNotifications()
  useEffect(() => cookTimerStore.onFinish((timer) => {
    playTimerSound()
    navigator.vibrate?.([300, 150, 300])
    notifyInfo(`⏰ ${timer.doneText ?? `${timer.label}: time's up`}`)
  }), [notifyInfo])
  return null
}
