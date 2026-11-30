import { type ReactNode } from 'react'

interface SectionContainerProps {
  id?: string
  children: ReactNode
  className?: string
  fullWidth?: boolean
}

export function SectionContainer({ id, children, className = '', fullWidth = false }: SectionContainerProps) {
  return (
    <section id={id} className={`relative py-20 md:py-28 ${className}`}>
      <div className={fullWidth ? '' : 'max-w-7xl mx-auto section-padding'}>
        {children}
      </div>
    </section>
  )
}
