import { motion } from 'framer-motion'
import { type ReactNode } from 'react'

type Variant = 'primary' | 'secondary' | 'ghost' | 'gold'
type Size = 'sm' | 'md' | 'lg'

interface ButtonProps {
  children: ReactNode
  variant?: Variant
  size?: Size
  href?: string
  onClick?: () => void
  disabled?: boolean
  className?: string
  external?: boolean
  download?: boolean | string
}

const variantStyles: Record<Variant, string> = {
  primary:
    'bg-gold-500 text-forest-900 hover:bg-gold-400 font-semibold shadow-lg shadow-gold-500/20',
  secondary:
    'bg-forest-600 text-ivory-100 hover:bg-forest-700 border border-forest-500/60',
  ghost:
    'bg-transparent text-ivory-200 hover:text-gold-400 hover:bg-forest-800/60 border border-ivory-200/20 hover:border-gold-500/40',
  gold:
    'bg-transparent text-gold-500 hover:text-gold-400 border border-gold-500/60 hover:border-gold-400 hover:bg-gold-500/10',
}

const sizeStyles: Record<Size, string> = {
  sm: 'px-4 py-2 text-sm rounded-lg',
  md: 'px-6 py-3 text-base rounded-xl',
  lg: 'px-8 py-4 text-lg rounded-xl',
}

export function Button({
  children,
  variant = 'primary',
  size = 'md',
  href,
  onClick,
  disabled,
  className = '',
  external = false,
  download,
}: ButtonProps) {
  const base = `inline-flex items-center justify-center gap-2 font-medium transition-all duration-200 cursor-pointer select-none focus:outline-none focus-visible:ring-2 focus-visible:ring-gold-500 focus-visible:ring-offset-2 focus-visible:ring-offset-forest-900 disabled:opacity-50 disabled:cursor-not-allowed ${variantStyles[variant]} ${sizeStyles[size]} ${className}`

  if (href) {
    return (
      <motion.a
        href={href}
        download={download}
        target={external ? '_blank' : undefined}
        rel={external ? 'noopener noreferrer' : undefined}
        className={base}
        whileHover={{ scale: disabled ? 1 : 1.03 }}
        whileTap={{ scale: disabled ? 1 : 0.97 }}
      >
        {children}
      </motion.a>
    )
  }

  return (
    <motion.button
      onClick={onClick}
      disabled={disabled}
      className={base}
      whileHover={{ scale: disabled ? 1 : 1.03 }}
      whileTap={{ scale: disabled ? 1 : 0.97 }}
    >
      {children}
    </motion.button>
  )
}
