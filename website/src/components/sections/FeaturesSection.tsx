import { Mic, Shield, Zap, Globe, BatteryFull, Layers, Bell } from 'lucide-react'
import { motion } from 'framer-motion'
import { SectionContainer } from '../layout/SectionContainer'
import { useReducedMotion } from '../../hooks/useReducedMotion'
import { type ReactNode } from 'react'

// ── Feature data ───────────────────────────────────────────────────
const FEATURES: { icon: ReactNode; title: string; description: string }[] = [
  { icon: <Mic size={22} />,         title: 'High-Quality Recording',  description: 'Clear 16 kHz audio optimised for Gemini transcription.' },
  { icon: <Shield size={22} />,      title: 'Privacy by Design',       description: 'Audio never stored in the cloud. Deleted after transcription.' },
  { icon: <Zap size={22} />,         title: 'Fast AI Transcription',   description: 'Gemini returns accurate results in seconds.' },
  { icon: <Globe size={22} />,       title: 'Multilingual Support',    description: 'Dozens of languages detected automatically.' },
  { icon: <BatteryFull size={22} />, title: 'Battery Optimised',       description: 'Engineered for all-day Wear OS battery life.' },
  { icon: <Layers size={22} />,      title: 'Secure Authentication',   description: 'AES-256 encrypted credentials via Android Keystore.' },
  { icon: <Bell size={22} />,        title: 'Smart Notifications',     description: 'Your phone alerts you when new transcripts arrive.' },
]

// ── Layout constants ───────────────────────────────────────────────
const CW       = 900   // container width  (viewBox units)
const CH       = 860   // container height (viewBox units)
const OX       = CW / 2  // 450  origin x
const OY       = CH / 2  // 430  origin y
const R_RING   = 258   // orbit ring radius
const R_LABEL  = 345   // label centre radius — always outside the ring
const N        = FEATURES.length

// Pre-compute positions as percentages so the container scales responsively
const POSITIONS = FEATURES.map((_, i) => {
  const θ = -Math.PI / 2 + (i * 2 * Math.PI) / N
  return {
    θ,
    // icon circle centre
    cx: ((OX + R_RING  * Math.cos(θ)) / CW) * 100,
    cy: ((OY + R_RING  * Math.sin(θ)) / CH) * 100,
    // label centre — further outward in same radial direction
    lx: ((OX + R_LABEL * Math.cos(θ)) / CW) * 100,
    ly: ((OY + R_LABEL * Math.sin(θ)) / CH) * 100,
  }
})

// ── Feature circle node (icon only, no label) ──────────────────────
function CircleNode({
  feat,
  pos,
  index,
}: {
  feat: (typeof FEATURES)[0]
  pos: (typeof POSITIONS)[0]
  index: number
}) {
  const reduced = useReducedMotion()
  return (
    <motion.div
      initial={reduced ? false : { opacity: 0, scale: 0.5 }}
      whileInView={{ opacity: 1, scale: 1 }}
      viewport={{ once: true }}
      transition={{ duration: 0.45, delay: 0.05 + index * 0.08, ease: [0.22, 1, 0.36, 1] }}
      whileHover={reduced ? undefined : { scale: 1.15 }}
      className="absolute group"
      style={{
        left: `${pos.cx}%`,
        top:  `${pos.cy}%`,
        transform: 'translate(-50%, -50%)',
        width: 76,
        height: 76,
        zIndex: 2,
      }}
    >
      {/* Hover glow */}
      <div className="absolute inset-0 rounded-full bg-gold-500/20 blur-xl opacity-0 group-hover:opacity-100 transition-opacity duration-400 scale-150 pointer-events-none" />
      {/* Circle */}
      <div className="relative w-full h-full rounded-full bg-gradient-to-br from-forest-700 to-forest-800 border border-gold-500/25 group-hover:border-gold-400/60 transition-all duration-300 flex items-center justify-center shadow-lg shadow-black/40">
        <span className="text-gold-400 group-hover:text-gold-300 transition-colors duration-200">
          {feat.icon}
        </span>
      </div>
    </motion.div>
  )
}

// ── Label node (title + description) — placed separately at R_LABEL ─
function LabelNode({
  feat,
  pos,
  index,
}: {
  feat: (typeof FEATURES)[0]
  pos: (typeof POSITIONS)[0]
  index: number
}) {
  const reduced = useReducedMotion()
  return (
    <motion.div
      initial={reduced ? false : { opacity: 0 }}
      whileInView={{ opacity: 1 }}
      viewport={{ once: true }}
      transition={{ duration: 0.5, delay: 0.2 + index * 0.08 }}
      className="absolute pointer-events-none"
      style={{
        left: `${pos.lx}%`,
        top:  `${pos.ly}%`,
        transform: 'translate(-50%, -50%)',
        width: 118,
        textAlign: 'center',
        zIndex: 1,
      }}
    >
      <p className="text-xs font-semibold text-ivory-100 leading-snug mb-0.5">{feat.title}</p>
      <p className="text-[10px] text-ivory-200/50 leading-snug">{feat.description}</p>
    </motion.div>
  )
}

// ── Main component ─────────────────────────────────────────────────
export function FeaturesSection() {
  const reduced = useReducedMotion()

  return (
    <SectionContainer id="features" className="bg-forest-900 overflow-hidden">
      {/* ── Heading (above the wheel) ── */}
      <div className="text-center mb-2">
        <span className="inline-flex items-center gap-1.5 px-3 py-1 rounded-full text-xs font-medium tracking-wide uppercase bg-gold-500/15 text-gold-400 border border-gold-500/30 mb-5">
          Features
        </span>
        <h2 className="font-display text-3xl md:text-4xl xl:text-5xl text-ivory-100 leading-tight">
          Everything you need,{' '}
          <span className="gradient-gold">nothing you don't</span>
        </h2>
      </div>

      {/* ── DESKTOP: orbital wheel ── */}
      <div className="relative hidden md:block">
        {/* Responsive aspect-ratio wrapper */}
        <div
          className="relative w-full max-w-4xl mx-auto"
          style={{ paddingTop: `${(CH / CW) * 100}%` }}
        >
          <div className="absolute inset-0">
            {/* SVG: orbit ring + spoke connectors */}
            <svg
              className="absolute inset-0 w-full h-full"
              viewBox={`0 0 ${CW} ${CH}`}
              fill="none"
              preserveAspectRatio="xMidYMid meet"
            >
              {/* Main orbit dashed ring */}
              <circle
                cx={OX} cy={OY} r={R_RING}
                stroke="rgba(198,161,91,0.14)"
                strokeWidth="1.5"
                strokeDasharray="5 4"
              />
              {/* Subtle glow band */}
              <circle
                cx={OX} cy={OY} r={R_RING}
                stroke="rgba(198,161,91,0.04)"
                strokeWidth="38"
              />
              {/* Thin spokes from circle edge outward to label zone */}
              {POSITIONS.map((pos, i) => {
                // spoke from circle edge (R_RING + 38px) to label edge (R_LABEL - 59px)
                const r1 = R_RING + 40
                const r2 = R_LABEL - 62
                const x1 = OX + r1 * Math.cos(pos.θ)
                const y1 = OY + r1 * Math.sin(pos.θ)
                const x2 = OX + r2 * Math.cos(pos.θ)
                const y2 = OY + r2 * Math.sin(pos.θ)
                return (
                  <line
                    key={i}
                    x1={x1} y1={y1} x2={x2} y2={y2}
                    stroke="rgba(198,161,91,0.10)"
                    strokeWidth="1"
                    strokeDasharray="3 3"
                  />
                )
              })}
            </svg>

            {/* Centre content */}
            <div
              className="absolute flex flex-col items-center justify-center text-center"
              style={{
                left: '50%', top: '50%',
                transform: 'translate(-50%, -50%)',
                width: '24%',   // ≈ 216 px within 900px viewBox
                zIndex: 3,
              }}
            >
              <motion.div
                className="w-2.5 h-2.5 rounded-full bg-gold-500 mb-4"
                animate={reduced ? undefined : { scale: [1, 1.6, 1], opacity: [0.9, 0.3, 0.9] }}
                transition={{ duration: 2.5, repeat: Infinity, ease: 'easeInOut' }}
              />
              <p className="text-xs md:text-sm text-ivory-200/60 leading-relaxed">
                Designed with intentional minimalism — powerful where it matters, invisible everywhere else.
              </p>
            </div>

            {/* Icon circles — at R_RING */}
            {FEATURES.map((feat, i) => (
              <CircleNode key={`circle-${i}`} feat={feat} pos={POSITIONS[i]} index={i} />
            ))}

            {/* Text labels — at R_LABEL (outside orbit ring) */}
            {FEATURES.map((feat, i) => (
              <LabelNode key={`label-${i}`} feat={feat} pos={POSITIONS[i]} index={i} />
            ))}
          </div>
        </div>
      </div>

      {/* ── MOBILE: 2-col circle grid ── */}
      <div className="md:hidden mt-6">
        <p className="text-sm text-ivory-200/55 text-center max-w-xs mx-auto mb-10 leading-relaxed">
          Designed with intentional minimalism — powerful where it matters, invisible everywhere else.
        </p>
        <div className="grid grid-cols-2 gap-x-6 gap-y-10 place-items-center">
          {FEATURES.map((feat, i) => (
            <motion.div
              key={feat.title}
              initial={reduced ? false : { opacity: 0, y: 16 }}
              whileInView={{ opacity: 1, y: 0 }}
              viewport={{ once: true }}
              transition={{ duration: 0.4, delay: i * 0.07 }}
              className="flex flex-col items-center text-center"
            >
              <div className="w-20 h-20 rounded-full bg-gradient-to-br from-forest-700 to-forest-800 border border-gold-500/25 flex items-center justify-center mb-3 text-gold-400 shadow-lg shadow-black/30">
                {feat.icon}
              </div>
              <p className="text-xs font-semibold text-ivory-100 leading-snug mb-1">{feat.title}</p>
              <p className="text-[10px] text-ivory-200/50 leading-relaxed max-w-[110px]">{feat.description}</p>
            </motion.div>
          ))}
        </div>
      </div>
    </SectionContainer>
  )
}
