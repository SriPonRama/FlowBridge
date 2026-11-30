import { Reveal } from '../animations/Reveal'
import { Badge } from '../ui/Badge'
import { type ReactNode } from 'react'

interface SectionHeadingProps {
  badge?: string
  title: ReactNode
  subtitle?: string
  centered?: boolean
  className?: string
}

export function SectionHeading({ badge, title, subtitle, centered = true, className = '' }: SectionHeadingProps) {
  const align = centered ? 'text-center mx-auto' : ''
  return (
    <div className={`max-w-2xl mb-16 ${align} ${className}`}>
      {badge && (
        <Reveal delay={0}>
          <Badge className="mb-4">{badge}</Badge>
        </Reveal>
      )}
      <Reveal delay={0.1}>
        <h2 className="font-display text-3xl md:text-4xl xl:text-5xl text-ivory-100 leading-tight text-balance mb-4">
          {title}
        </h2>
      </Reveal>
      {subtitle && (
        <Reveal delay={0.2}>
          <p className="text-base md:text-lg text-ivory-200/65 leading-relaxed text-balance">{subtitle}</p>
        </Reveal>
      )}
    </div>
  )
}
