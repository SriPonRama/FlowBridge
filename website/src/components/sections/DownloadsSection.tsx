import { SectionContainer } from '../layout/SectionContainer'
import { SectionHeading } from '../layout/SectionHeading'
import { DownloadCard } from '../ui/DownloadCard'
import { Reveal } from '../animations/Reveal'
import { downloads } from '../../config/downloads'

export function DownloadsSection() {
  return (
    <SectionContainer id="downloads" className="bg-forest-800">
      <SectionHeading
        badge="Downloads"
        title={<>Get <span className="gradient-gold">FlowBridge</span></>}
        subtitle="Install the Wear OS app to record and the Android companion to review. Both are required."
      />

      <div className="grid grid-cols-1 md:grid-cols-2 gap-8 max-w-3xl mx-auto">
        <Reveal delay={0.1}>
          <DownloadCard
            platform="android"
            config={downloads.android}
            comingSoonMessage={downloads.comingSoonMessage}
          />
        </Reveal>
        <Reveal delay={0.2}>
          <DownloadCard
            platform="wearos"
            config={downloads.wearos}
            comingSoonMessage={downloads.comingSoonMessage}
          />
        </Reveal>
      </div>

      <Reveal delay={0.3}>
        <p className="text-center text-xs text-ivory-200/35 mt-10 max-w-sm mx-auto">
          FlowBridge is currently in private beta. Public availability has not yet been announced. No timeline is confirmed.
        </p>
      </Reveal>
    </SectionContainer>
  )
}
