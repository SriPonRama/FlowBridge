import { Shield, Lock, Eye, Server, Mic } from 'lucide-react'
import { SectionContainer } from '../layout/SectionContainer'
import { SectionHeading } from '../layout/SectionHeading'
import { StaggerContainer, StaggerItem } from '../animations/StaggerContainer'
import { Reveal } from '../animations/Reveal'
import { ParallaxImage } from '../animations/ParallaxImage'

const PILLARS = [
  {
    icon: <Mic />,
    title: 'Audio never stored',
    description:
      'Raw audio is transmitted to the FlowBridge backend over HTTPS, used exclusively for transcription, and immediately discarded. No audio archive exists.',
  },
  {
    icon: <Lock />,
    title: 'End-to-end encryption',
    description:
      'All communication uses TLS 1.3. Local session tokens are stored in Android Keystore with AES-256-GCM. No plaintext credentials anywhere.',
  },
  {
    icon: <Eye />,
    title: 'No behavioural tracking',
    description:
      'FlowBridge does not use analytics SDKs, ad networks, or fingerprinting. The app does not track what you say or what you do with your notes.',
  },
  {
    icon: <Server />,
    title: 'Minimal data footprint',
    description:
      'The backend stores only your account credentials and session tokens. Transcripts are delivered to your device and purged from the server immediately.',
  },
]

export function PrivacySection() {
  return (
    <SectionContainer id="privacy" className="bg-forest-950 overflow-hidden">
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-16 items-center">
        {/* Text */}
        <div>
          <SectionHeading
            badge="Privacy"
            title={<>Built for <span className="gradient-gold">your eyes only</span></>}
            subtitle="We designed FlowBridge so that nothing sensitive ever needs to leave your device permanently."
            centered={false}
          />
          <StaggerContainer className="flex flex-col gap-5" staggerDelay={0.09}>
            {PILLARS.map((p) => (
              <StaggerItem key={p.title}>
                <div className="flex gap-4 items-start group">
                  <div className="w-9 h-9 rounded-xl bg-gold-500/15 flex items-center justify-center text-gold-400 shrink-0 group-hover:bg-gold-500/25 transition-colors duration-200 mt-0.5">
                    <span className="[&>*]:w-4 [&>*]:h-4">{p.icon}</span>
                  </div>
                  <div>
                    <h4 className="text-sm font-semibold text-ivory-100 mb-1">{p.title}</h4>
                    <p className="text-xs text-ivory-200/60 leading-relaxed">{p.description}</p>
                  </div>
                </div>
              </StaggerItem>
            ))}
          </StaggerContainer>
        </div>

        {/* Image */}
        <Reveal direction="left" delay={0.2}>
          <ParallaxImage className="rounded-3xl overflow-hidden h-[460px]" speed={0.15}>
            <img
              src="/images/smartwatch-smartphone-outdoors.jpg"
              alt="Person checking smartwatch and phone outdoors"
              className="w-full h-full object-cover object-center scale-110"
            />
            <div className="absolute inset-0 bg-gradient-to-t from-forest-950/50 to-transparent" />
            {/* Badge overlay */}
            <div className="absolute bottom-6 left-6 glass-card-dark rounded-2xl p-4 flex items-center gap-3">
              <Shield size={22} className="text-gold-400 shrink-0" />
              <div>
                <p className="text-sm font-semibold text-ivory-100">Privacy First</p>
                <p className="text-xs text-ivory-200/50">Your data stays yours</p>
              </div>
            </div>
          </ParallaxImage>
        </Reveal>
      </div>
    </SectionContainer>
  )
}
