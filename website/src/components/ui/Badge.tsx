import { type ReactNode } from 'react'

interface BadgeProps {
  children: ReactNode
  variant?: 'gold' | 'green' | 'ivory'
  className?: string
}

const variants = {
  gold:  'bg-gold-500/15 text-gold-400 border border-gold-500/30',
  green: 'bg-forest-600/60 text-ivory-200 border border-forest-500/40',
  ivory: 'bg-ivory-100/10 text-ivory-200 border border-ivory-200/20',
}

export function Badge({ children, variant = 'gold', className = '' }: BadgeProps) {
  return (
    <span
      className={`inline-flex items-center gap-1.5 px-3 py-1 rounded-full text-xs font-medium tracking-wide uppercase ${variants[variant]} ${className}`}
    >
      {children}
    </span>
  )
}
