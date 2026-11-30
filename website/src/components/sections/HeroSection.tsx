import { motion } from 'framer-motion'
import { Mic, Sparkles, ChevronDown } from 'lucide-react'
import { Button } from '../ui/Button'
import { Badge } from '../ui/Badge'
import { AndroidMockup, WearOSMockup } from '../ui/DeviceMockup'
import { Reveal } from '../animations/Reveal'

export function HeroSection() {
  return (
    <section
      id="hero"
      className="relative min-h-screen flex items-center overflow-hidden pt-16"
    >
      {/* Background */}
      <div className="absolute inset-0 bg-gradient-to-br from-forest-950 via-forest-900 to-forest-800" />
      <div className="absolute inset-0 bg-gradient-radial from-gold-500/5 via-transparent to-transparent" />

      {/* Decorative grid lines */}
      <div
        className="absolute inset-0 opacity-[0.04]"
        style={{
          backgroundImage:
            'linear-gradient(#C6A15B 1px, transparent 1px), linear-gradient(90deg, #C6A15B 1px, transparent 1px)',
          backgroundSize: '60px 60px',
        }}
      />

      <div className="relative z-10 max-w-7xl mx-auto section-padding w-full py-20">
        <div className="grid grid-cols-1 lg:grid-cols-2 gap-16 items-center">
          {/* Left — text */}
          <div>
            <Reveal delay={0}>
              <Badge className="mb-6">
                <Sparkles size={11} />
                AI-Powered Voice Notes
              </Badge>
            </Reveal>

            <Reveal delay={0.1}>
              <h1 className="font-display text-5xl md:text-6xl xl:text-7xl leading-[1.08] text-ivory-100 mb-6 text-balance">
                Your voice.{' '}
                <span className="gradient-gold">On your wrist.</span>{' '}
                Everywhere.
              </h1>
            </Reveal>

            <Reveal delay={0.2}>
              <p className="text-lg md:text-xl text-ivory-200/65 leading-relaxed mb-8 max-w-lg text-balance">
                FlowBridge captures hands-free voice notes on your Wear OS watch, transcribes them with Gemini AI, and delivers them to your Android companion — ready to review, share, or act on. Your recordings stay on your device.
              </p>
            </Reveal>

            <Reveal delay={0.3}>
              <div className="flex flex-wrap gap-3 mb-10">
                <Button href="#downloads" variant="primary" size="lg">
                  <Mic size={18} />
                  Get FlowBridge
                </Button>
                <Button href="#how-it-works" variant="ghost" size="lg">
                  See How It Works
                </Button>
              </div>
            </Reveal>

            {/* Compatibility badges */}
            <Reveal delay={0.4}>
              <div className="flex flex-wrap gap-2">
                {['Wear OS 3.0+', 'Android 10+', 'No subscription', 'Privacy-first'].map((tag) => (
                  <span
                    key={tag}
                    className="text-xs text-ivory-200/50 bg-forest-700/40 border border-forest-600/40 rounded-full px-3 py-1"
                  >
                    {tag}
                  </span>
                ))}
              </div>
            </Reveal>
          </div>

          {/* Right — device mockups */}
          <Reveal delay={0.3} direction="left">
            <div className="relative flex items-end justify-center gap-6 pb-10">
              {/* Background photo */}
              <div className="absolute inset-0 rounded-3xl overflow-hidden opacity-20">
                <img
                  src="/images/smartwatch-wrist-closeup.jpg"
                  alt="Smartwatch on wrist"
                  className="w-full h-full object-cover object-center"
                />
              </div>

              <motion.div
                animate={{ y: [0, -10, 0] }}
                transition={{ duration: 5, repeat: Infinity, ease: 'easeInOut' }}
                className="relative z-10"
              >
                <WearOSMockup />
              </motion.div>

              <motion.div
                animate={{ y: [0, -6, 0] }}
                transition={{ duration: 5, delay: 1, repeat: Infinity, ease: 'easeInOut' }}
                className="relative z-10"
              >
                <AndroidMockup />
              </motion.div>

              {/* Connection arc */}
              <svg
                className="absolute top-1/2 left-1/2 -translate-x-1/2 -translate-y-1/2 opacity-30 pointer-events-none"
                width="80"
                height="40"
                viewBox="0 0 80 40"
                fill="none"
              >
                <path
                  d="M5 35 Q40 5 75 35"
                  stroke="#C6A15B"
                  strokeWidth="1.5"
                  strokeDasharray="4 3"
                  fill="none"
                />
              </svg>
            </div>
          </Reveal>
        </div>

        {/* Scroll cue */}
        <motion.div
          className="absolute bottom-8 left-1/2 -translate-x-1/2 flex flex-col items-center gap-1 text-ivory-200/30"
          animate={{ y: [0, 8, 0] }}
          transition={{ duration: 2, repeat: Infinity }}
        >
          <span className="text-xs tracking-widest uppercase">Scroll</span>
          <ChevronDown size={16} />
        </motion.div>
      </div>
    </section>
  )
}
