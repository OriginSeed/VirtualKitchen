import { fetchFile } from '../../../../shared/fetchFile'
import { SPEECH_SAMPLE_RATE, tidySpeech } from './speechAudio'

/** A recorded narration as plain samples at SPEECH_SAMPLE_RATE, without its dead air and filler (see tidySpeech). */
export async function loadSpeech(url: string, script: string, signal: AbortSignal) {
  const response = await fetchFile(url, signal)
  // Only decodes; nothing is played through it.
  const decoder = new OfflineAudioContext(1, 1, SPEECH_SAMPLE_RATE)
  const decoded = await decoder.decodeAudioData(await response.arrayBuffer())
  return tidySpeech(decoded.getChannelData(0), SPEECH_SAMPLE_RATE, script)
}
