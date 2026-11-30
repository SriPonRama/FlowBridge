import { SectionContainer } from '../layout/SectionContainer'
import { SectionHeading } from '../layout/SectionHeading'
import { StaggerContainer, StaggerItem } from '../animations/StaggerContainer'

const COMPAT = [
  { category: 'Wear OS', items: [
    { label: 'Minimum version', value: 'Wear OS 3.0' },
    { label: 'Recommended', value: 'Wear OS 4.0+' },
    { label: 'Bluetooth', value: 'Required for sync' },
  ]},
  { category: 'Android', items: [
    { label: 'Minimum version', value: 'Android 10.0 (API 29)' },
    { label: 'Recommended', value: 'Android 13+' },
    { label: 'Google Play Services', value: 'Required' },
  ]},
  { category: 'Network', items: [
    { label: 'Transcription', value: 'Wi-Fi or mobile data' },
    { label: 'Watch→Phone sync', value: 'Bluetooth LE' },
    { label: 'Offline recording', value: 'Supported (sync when online)' },
  ]},
  { category: 'Privacy', items: [
    { label: 'Audio stored in cloud', value: 'Never' },
    { label: 'Transcripts stored in cloud', value: 'Never' },
    { label: 'Local storage', value: 'AES-256 encrypted' },
  ]},
]

export function CompatibilitySection() {
  return (
    <SectionContainer id="compatibility" className="bg-forest-900">
      <SectionHeading
        badge="Compatibility"
        title={<>Works with <span className="gradient-gold">your devices</span></>}
        subtitle="Built exclusively for the Google ecosystem — Wear OS and Android, done right."
      />

      <StaggerContainer className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-6" staggerDelay={0.08}>
        {COMPAT.map((group) => (
          <StaggerItem key={group.category}>
            <div className="glass-card rounded-2xl p-6 h-full">
              <h3 className="text-xs font-semibold uppercase tracking-widest text-gold-400/80 mb-5">{group.category}</h3>
              <ul className="flex flex-col gap-3.5">
                {group.items.map((item) => (
                  <li key={item.label} className="flex flex-col gap-0.5">
                    <span className="text-xs text-ivory-200/45">{item.label}</span>
                    <span className="text-sm text-ivory-100 font-medium">{item.value}</span>
                  </li>
                ))}
              </ul>
            </div>
          </StaggerItem>
        ))}
      </StaggerContainer>
    </SectionContainer>
  )
}
