import { useRef, useState } from 'react'
import { motion, useScroll, useMotionValueEvent } from 'framer-motion'
import { SectionHeading } from '../layout/SectionHeading'
import { useReducedMotion } from '../../hooks/useReducedMotion'

const STAGES = [
  {
    id: 'tap',
    step: '01',
    title: 'Tap to Record',
    description:
      "Open the FlowBridge tile on your Wear OS watch face. A single tap starts recording. The watch face shows a live waveform so you know you're being heard.",
    image: '/images/smartwatch-wrist-closeup.jpg',
    imageAlt: 'Smartwatch recording indicator on wrist',
  },
  {
    id: 'speak',
    step: '02',
    title: 'Speak Naturally',
    description:
      'No need to pause, pace yourself, or repeat commands. FlowBridge captures your natural speech rhythm — meeting notes, reminders, quick ideas.',
    image: '/images/smartwatch-smartphone-outdoors.jpg',
    imageAlt: 'Person checking smartwatch and phone outdoors',
  },
  {
    id: 'transcribe',
    step: '03',
    title: 'AI Transcribes Privately',
    description:
      'Your audio is sent over an encrypted channel to the FlowBridge backend, transcribed by Gemini, and immediately discarded. Only the text is kept.',
    image: '/images/man-laptop-workspace.jpg',
    imageAlt: 'Developer at laptop in a modern workspace',
  },
  {
    id: 'review',
    step: '04',
    title: 'Review on Your Phone',
    description:
      'Open the companion app to see your transcript, clean it up if needed, and decide what to do next. Your history is stored locally on your device.',
    image: '/images/smartphone-laptop-wooden-desk.jpg',
    imageAlt: 'Smartphone and laptop on wooden desk',
  },
  {
    id: 'act',
    step: '05',
    title: 'Act on Your Notes',
    description:
      'Share a snippet, copy to clipboard, forward a summary — your note is ready when you are. No cloud sync. No subscriptions. No surprises.',
    image: '/images/smartphone-stylus-desk.jpg',
    imageAlt: 'Smartphone with stylus on desk',
  },
]

function StickyWorkflow() {
  const ref = useRef<HTMLDivElement>(null)
  const [activeIndex, setActiveIndex] = useState(0)
  const { scrollYProgress } = useScroll({ target: ref, offset: ['start start', 'end end'] })

  useMotionValueEvent(scrollYProgress, 'change', (v) => {
    const idx = Math.min(STAGES.length - 1, Math.floor(v * STAGES.length))
    setActiveIndex(idx)
  })

  return (
    <div ref={ref} style={{ height: `${STAGES.length * 100}vh` }} className="relative">
      <div className="sticky top-0 h-screen overflow-hidden">
        <div className="grid grid-cols-1 lg:grid-cols-2 h-full">
          {/* Left — image panel */}
          <div className="relative overflow-hidden">
            {STAGES.map((stage, i) => (
              <motion.div
                key={stage.id}
                className="absolute inset-0"
                animate={{ opacity: i === activeIndex ? 1 : 0 }}
                transition={{ duration: 0.5 }}
              >
                <img
                  src={stage.image}
                  alt={stage.imageAlt}
                  className="w-full h-full object-cover object-center"
                />
                <div className="absolute inset-0 bg-gradient-to-r from-transparent to-forest-950/50" />
              </motion.div>
            ))}

            {/* Stage progress dots */}
            <div className="absolute right-5 top-1/2 -translate-y-1/2 flex flex-col gap-2.5 z-10">
              {STAGES.map((_, i) => (
                <div
                  key={i}
                  className={`w-1.5 h-1.5 rounded-full transition-all duration-300 ${
                    i === activeIndex ? 'bg-gold-400 scale-125' : 'bg-ivory-200/25'
                  }`}
                />
              ))}
            </div>
          </div>

          {/* Right — text cards */}
          <div className="relative flex items-center px-8 md:px-14 bg-forest-950/70">
            {STAGES.map((stage, i) => (
              <motion.div
                key={stage.id}
                className="absolute inset-x-8 md:inset-x-14"
                animate={{
                  opacity: i === activeIndex ? 1 : 0,
                  y: i === activeIndex ? 0 : i < activeIndex ? -20 : 20,
                }}
                transition={{ duration: 0.4, ease: [0.22, 1, 0.36, 1] }}
              >
                <div className="glass-card rounded-3xl p-8 md:p-10">
                  <div className="flex items-center gap-3 mb-5">
                    <span className="text-xs font-mono text-gold-400 tracking-widest">{stage.step}</span>
                    <div className="h-px flex-1 bg-gold-500/20" />
                  </div>
                  <h3 className="font-display text-2xl md:text-3xl text-ivory-100 mb-3">{stage.title}</h3>
                  <p className="text-sm md:text-base text-ivory-200/65 leading-relaxed">{stage.description}</p>
                </div>
              </motion.div>
            ))}
          </div>
        </div>
      </div>
    </div>
  )
}

export function WorkflowSection() {
  const reduced = useReducedMotion()

  return (
    <section id="workflow" className="bg-forest-950">
      <div className="max-w-7xl mx-auto section-padding pt-24 pb-12">
        <SectionHeading
          badge="Workflow"
          title={<>Your <span className="gradient-gold">five-step</span> flow</>}
          subtitle="From wrist tap to actionable note — here is exactly what happens."
        />
      </div>

      {reduced ? (
        <div className="max-w-7xl mx-auto section-padding pb-24">
          <div className="flex flex-col gap-6">
            {STAGES.map((stage) => (
              <div key={stage.id} className="glass-card rounded-2xl p-6 flex gap-6 items-start">
                <img
                  src={stage.image}
                  alt={stage.imageAlt}
                  className="w-24 h-24 rounded-xl object-cover shrink-0"
                />
                <div>
                  <p className="text-xs text-gold-400 mb-1">{stage.step}</p>
                  <h3 className="font-display text-lg text-ivory-100 mb-1">{stage.title}</h3>
                  <p className="text-sm text-ivory-200/65 leading-relaxed">{stage.description}</p>
                </div>
              </div>
            ))}
          </div>
        </div>
      ) : (
        <StickyWorkflow />
      )}

      <div className="pb-24" />
    </section>
  )
}
