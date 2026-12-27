/**
 * One short sentence in Hindi and one in Telugu, read by the voices planned for Cook mode, to hear them and to learn how
 * the Hindi model wants to be asked. See README.md. Without --go it only says what it would do.
 */
import { mkdirSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'

const HINDI = 'प्याज़ को तेल में डालकर सुनहरा होने तक भूनें, फिर टमाटर डालकर पाँच मिनट पकाएँ।'
const TELUGU = 'ఉల్లిపాయలను నూనెలో వేసి బంగారు రంగు వచ్చే వరకు వేయించండి, తర్వాత టమాటాలు వేసి ఐదు నిమిషాలు ఉడికించండి.'
const CHATTERBOX = 'ResembleAI/chatterbox-multilingual'
const GEMINI = 'gemini-3.8-flash-lite-tts'
const TIMEOUT_MS = 120_000

const deepInfra = (path, body) => ({
  url: `https://api.deepinfra.com${path}`,
  headers: { Authorization: `Bearer ${process.env.DEEPINFRA_API_KEY}` },
  body,
})
const speech = (extra) => deepInfra('/v1/audio/speech', { model: CHATTERBOX, input: HINDI, response_format: 'wav', ...extra })

/** The Hindi model's language field isn't documented, so each likely way is tried once. */
const CALLS = [
  { name: 'hindi-1-extra-body-language', key: 'DEEPINFRA_API_KEY', ...speech({ extra_body: { language: 'hi' } }) },
  { name: 'hindi-2-extra-body-language-id', key: 'DEEPINFRA_API_KEY', ...speech({ extra_body: { language_id: 'hi' } }) },
  { name: 'hindi-3-language', key: 'DEEPINFRA_API_KEY', ...speech({ language: 'hi' }) },
  { name: 'hindi-4-native', key: 'DEEPINFRA_API_KEY', ...deepInfra(`/v1/inference/${CHATTERBOX}`, { text: HINDI, language: 'hi', response_format: 'wav' }) },
  {
    name: 'telugu-gemini',
    key: 'GEMINI_API_KEY',
    url: `https://generativelanguage.googleapis.com/v1beta/models/${GEMINI}:generateContent`,
    headers: { 'x-goog-api-key': process.env.GEMINI_API_KEY },
    body: {
      contents: [{ parts: [{ text: TELUGU }] }],
      generationConfig: {
        responseModalities: ['AUDIO'],
        speechConfig: { voiceConfig: { prebuiltVoiceConfig: { voiceName: 'Kore' } }, languageCode: 'te-IN' },
      },
    },
  },
]

/** Bare 16-bit mono samples need a WAV header before a player accepts them. */
function asPlayable(data, type) {
  const start = data.subarray(0, 4).toString('latin1')
  if (start === 'RIFF') return { data, ending: 'wav' }
  if (start.startsWith('ID3') || (data[0] === 0xff && (data[1] & 0xe0) === 0xe0)) return { data, ending: 'mp3' }
  if (start === 'OggS') return { data, ending: 'ogg' }
  const rate = Number(/rate=(\d+)/.exec(type)?.[1] ?? 24_000)
  const header = Buffer.alloc(44)
  header.write('RIFF', 0)
  header.writeUInt32LE(36 + data.length, 4)
  header.write('WAVEfmt ', 8)
  header.writeUInt32LE(16, 16)
  header.writeUInt16LE(1, 20)
  header.writeUInt16LE(1, 22)
  header.writeUInt32LE(rate, 24)
  header.writeUInt32LE(rate * 2, 28)
  header.writeUInt16LE(2, 32)
  header.writeUInt16LE(16, 34)
  header.write('data', 36)
  header.writeUInt32LE(data.length, 40)
  return { data: Buffer.concat([header, data]), ending: 'wav' }
}

/** The sound in an answer: raw, or as text inside JSON. Also says how it was sent. */
function soundIn(bytes, type) {
  if (!type.includes('json') && bytes[0] !== 0x7b) return { sound: bytes, soundType: type, form: `raw (${type || 'no type'})` }
  const json = JSON.parse(bytes.toString('utf8'))
  const part = json.candidates?.[0]?.content?.parts?.find((each) => each.inlineData)?.inlineData
  const encoded = part?.data ?? json.audio
  if (typeof encoded !== 'string') throw new Error(`no sound; the answer has: ${Object.keys(json).join(', ')}`)
  const usage = json.usageMetadata ? `, tokens ${json.usageMetadata.promptTokenCount} in and ${json.usageMetadata.candidatesTokenCount} out` : ''
  return {
    sound: Buffer.from(encoded.replace(/^data:[^,]*,/, ''), 'base64'),
    soundType: part?.mimeType ?? '',
    form: `inside JSON (${part ? 'inlineData' : 'audio'}${usage})`,
  }
}

if (!process.argv.includes('--go')) {
  console.log(`Would send ${CALLS.length} short sentences: ${CALLS.map((call) => call.name).join(', ')}`)
  console.log('Nothing was sent. Add --go to start. It costs less than 1 rupee in all.')
  process.exit(0)
}

const folder = join(import.meta.dirname, 'out')
mkdirSync(folder, { recursive: true })
let failed = 0
for (const { name, key, url, headers, body } of CALLS) {
  if (!process.env[key]) {
    console.log(`${name}: skipped, ${key} is not set`)
    failed += 1
    continue
  }
  try {
    const response = await fetch(url, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', ...headers },
      body: JSON.stringify(body),
      signal: AbortSignal.timeout(TIMEOUT_MS),
    })
    const bytes = Buffer.from(await response.arrayBuffer())
    // A refused key may be repeated in the answer, so that answer is not printed.
    if (response.status === 401 || response.status === 403) throw new Error(`the key was not accepted (${response.status})`)
    if (!response.ok) throw new Error(`${response.status}: ${bytes.toString('utf8').slice(0, 400)}`)
    const { sound, soundType, form } = soundIn(bytes, response.headers.get('content-type') ?? '')
    const { data, ending } = asPlayable(sound, soundType)
    writeFileSync(join(folder, `${name}.${ending}`), data)
    console.log(`${name}: OK, ${form}, saved as ${name}.${ending} (${Math.round(data.length / 1024)} kB)`)
  } catch (error) {
    failed += 1
    console.log(`${name}: FAILED, ${error.message}`)
  }
}
console.log(`\nListen to the files in ${folder}`)
console.log('Some Hindi ways may fail: that is expected. Send back the lines above, and which files sound like good Hindi and Telugu.')
process.exitCode = failed === CALLS.length ? 1 : 0
