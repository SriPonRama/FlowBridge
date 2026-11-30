import { motion } from 'framer-motion'
import { type ReactNode } from 'react'

interface FeatureCardProps {
  icon: ReactNode
  title: string
  description: string
  className?: string
}

export function FeatureCard({ icon, title, description, className = '' }: FeatureCardProps) {
  return (
    <motion.div
      whileHover={{ y: -4 }}
      transition={{ duration: 0.25 }}
      className={`glass-card rounded-2xl p-6 group hover:border-gold-500/30 transition-colors duration-300 ${className}`}
    >
      <div className="w-11 h-11 rounded-xl bg-gold-500/15 flex items-center justify-center text-gold-400 mb-4 group-hover:bg-gold-500/25 transition-colors duration-300">
        {icon}
      </div>
      <h3 className="font-display text-lg text-ivory-100 mb-2">{title}</h3>
      <p className="text-sm text-ivory-200/70 leading-relaxed">{description}</p>
    </motion.div>
  )
}
