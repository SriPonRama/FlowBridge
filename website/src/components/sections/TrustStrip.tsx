import { Reveal } from '../animations/Reveal'

const TRUST_ITEMS = [
  { icon: '🔒', label: 'Privacy First', note: 'No cloud storage' },
  { icon: '🎙️', label: 'Gemini AI', note: 'On-demand transcription' },
  { icon: '⌚', label: 'Wear OS Native', note: 'Built for your wrist' },
  { icon: '📱', label: 'Android Companion', note: 'Seamless sync' },
  { icon: '🔋', label: 'Battery Aware', note: 'Optimized for all-day wear' },
  { icon: '🌐', label: 'Multilingual', note: 'Transcribes any language' },
]

export function TrustStrip() {
  return (
    <div className="bg-forest-950/80 border-y border-forest-700/40 py-5">
      <Reveal direction="none">
        <div className="max-w-7xl mx-auto section-padding">
          <div className="flex flex-wrap justify-center md:justify-between gap-6 md:gap-4">
            {TRUST_ITEMS.map((item) => (
              <div key={item.label} className="flex items-center gap-2.5 group">
                <span className="text-xl">{item.icon}</span>
                <div>
                  <p className="text-sm font-medium text-ivory-100 leading-none">{item.label}</p>
                  <p className="text-xs text-ivory-200/45 mt-0.5">{item.note}</p>
                </div>
              </div>
            ))}
          </div>
        </div>
      </Reveal>
    </div>
  )
}
