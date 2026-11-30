import { motion, useScroll, useTransform } from 'framer-motion'
import { useRef, type ReactNode } from 'react'
import { useReducedMotion } from '../../hooks/useReducedMotion'

interface ParallaxImageProps {
  children: ReactNode
  className?: string
  speed?: number // 0 = no parallax, 1 = full speed
}

export function ParallaxImage({ children, className, speed = 0.3 }: ParallaxImageProps) {
  const ref = useRef<HTMLDivElement>(null)
  const reduced = useReducedMotion()
  const { scrollYProgress } = useScroll({ target: ref, offset: ['start end', 'end start'] })
  const y = useTransform(scrollYProgress, [0, 1], [`${speed * -60}px`, `${speed * 60}px`])

  if (reduced) return <div className={className}>{children}</div>

  return (
    <div ref={ref} className={`${className ?? ''} overflow-hidden`}>
      <motion.div style={{ y }} className="h-full w-full">
        {children}
      </motion.div>
    </div>
  )
}
