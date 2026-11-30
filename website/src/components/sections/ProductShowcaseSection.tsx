import { SectionContainer } from '../layout/SectionContainer'
import { SectionHeading } from '../layout/SectionHeading'
import { AndroidMockup, WearOSMockup } from '../ui/DeviceMockup'
import { Reveal } from '../animations/Reveal'
import { motion } from 'framer-motion'

export function ProductShowcaseSection() {
  return (
    <SectionContainer id="showcase" className="bg-forest-800 noise-bg overflow-hidden">
      <SectionHeading
        badge="The Apps"
        title={<>Built for every <span className="gradient-gold">moment</span></>}
        subtitle="Two native apps, one seamless experience — from wrist to phone."
      />

      <div className="grid grid-cols-1 md:grid-cols-2 gap-10 items-end max-w-4xl mx-auto">
        {/* Android showcase */}
        <Reveal delay={0.1}>
          <div className="glass-card rounded-3xl p-8 flex flex-col items-center gap-6">
            <motion.div
              animate={{ y: [0, -8, 0] }}
              transition={{ duration: 5, repeat: Infinity, ease: 'easeInOut' }}
            >
              <AndroidMockup />
            </motion.div>
            <div className="text-center">
              <h3 className="font-display text-xl text-ivory-100 mb-2">Android Companion</h3>
              <p className="text-sm text-ivory-200/60 leading-relaxed">
                Review transcripts, manage your note history, and control your preferences from a clean, distraction-free interface.
              </p>
            </div>
          </div>
        </Reveal>

        {/* Wear OS showcase */}
        <Reveal delay={0.2}>
          <div className="glass-card rounded-3xl p-8 flex flex-col items-center gap-6">
            <div className="relative py-8">
              <motion.div
                animate={{ y: [0, -6, 0] }}
                transition={{ duration: 4, delay: 0.5, repeat: Infinity, ease: 'easeInOut' }}
              >
                <WearOSMockup />
              </motion.div>
              {/* Lifestyle photo behind */}
              <div className="absolute inset-0 rounded-2xl overflow-hidden opacity-15 pointer-events-none">
                <img
                  src="/images/smartwatch-cream-band.jpg"
                  alt="Smartwatch detail"
                  className="w-full h-full object-cover"
                />
              </div>
            </div>
            <div className="text-center">
              <h3 className="font-display text-xl text-ivory-100 mb-2">Wear OS App</h3>
              <p className="text-sm text-ivory-200/60 leading-relaxed">
                Tap once to record on your wrist — no phone needed. Sends the note to your Android companion automatically.
              </p>
            </div>
          </div>
        </Reveal>
      </div>
    </SectionContainer>
  )
}
