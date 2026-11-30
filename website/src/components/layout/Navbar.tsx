import { motion, useScroll, useMotionValueEvent } from 'framer-motion'
import { useState } from 'react'
import { Menu, X } from 'lucide-react'
import { useScrollSpy } from '../../hooks/useScrollSpy'
import { Button } from '../ui/Button'

const NAV_LINKS = [
  { label: 'How it Works', href: '#how-it-works' },
  { label: 'Features', href: '#features' },
  { label: 'Workflow', href: '#workflow' },
  { label: 'Downloads', href: '#downloads' },
  { label: 'FAQ', href: '#faq' },
]

const SECTION_IDS = ['hero', 'how-it-works', 'features', 'workflow', 'downloads', 'faq']

export function Navbar() {
  const [scrolled, setScrolled] = useState(false)
  const [mobileOpen, setMobileOpen] = useState(false)
  const activeSection = useScrollSpy(SECTION_IDS)
  const { scrollY } = useScroll()

  useMotionValueEvent(scrollY, 'change', (y) => {
    setScrolled(y > 40)
  })

  return (
    <motion.header
      className={`fixed top-0 inset-x-0 z-50 transition-all duration-300 ${
        scrolled
          ? 'bg-forest-900/90 backdrop-blur-md border-b border-forest-700/50 shadow-lg shadow-black/20'
          : 'bg-transparent'
      }`}
      initial={{ y: -80, opacity: 0 }}
      animate={{ y: 0, opacity: 1 }}
      transition={{ duration: 0.5, ease: [0.22, 1, 0.36, 1] }}
    >
      <div className="max-w-7xl mx-auto section-padding">
        <div className="flex items-center justify-between h-16">
          {/* Logo */}
          <a href="#hero" className="flex items-center gap-2.5 group focus:outline-none focus-visible:ring-2 focus-visible:ring-gold-500 rounded">
            <div className="w-8 h-8 rounded-lg bg-gold-500/15 border border-gold-500/30 flex items-center justify-center">
              <div className="w-3 h-3 rounded-full border-2 border-gold-400" />
            </div>
            <span className="font-display text-lg text-ivory-100 group-hover:text-gold-300 transition-colors duration-200">
              Flow<span className="text-gold-400">Bridge</span>
            </span>
          </a>

          {/* Desktop nav */}
          <nav className="hidden md:flex items-center gap-1" role="navigation" aria-label="Main navigation">
            {NAV_LINKS.map((link) => {
              const isActive = activeSection === link.href.slice(1)
              return (
                <a
                  key={link.href}
                  href={link.href}
                  className={`px-3 py-1.5 rounded-lg text-sm font-medium transition-colors duration-200 focus:outline-none focus-visible:ring-2 focus-visible:ring-gold-500 ${
                    isActive
                      ? 'text-gold-400 bg-gold-500/10'
                      : 'text-ivory-200/70 hover:text-ivory-100 hover:bg-forest-700/50'
                  }`}
                >
                  {link.label}
                </a>
              )
            })}
          </nav>

          {/* CTA + mobile toggle */}
          <div className="flex items-center gap-3">
            <Button href="#downloads" variant="gold" size="sm" className="hidden md:inline-flex">
              Get the App
            </Button>
            <button
              onClick={() => setMobileOpen(!mobileOpen)}
              className="md:hidden p-2 rounded-lg text-ivory-200/70 hover:text-ivory-100 hover:bg-forest-700/50 transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-gold-500"
              aria-label="Toggle mobile menu"
            >
              {mobileOpen ? <X size={20} /> : <Menu size={20} />}
            </button>
          </div>
        </div>
      </div>

      {/* Mobile menu */}
      <motion.div
        initial={false}
        animate={{ height: mobileOpen ? 'auto' : 0, opacity: mobileOpen ? 1 : 0 }}
        transition={{ duration: 0.25 }}
        className="md:hidden overflow-hidden bg-forest-900/95 backdrop-blur-md border-t border-forest-700/40"
      >
        <nav className="max-w-7xl mx-auto section-padding py-4 flex flex-col gap-1" aria-label="Mobile navigation">
          {NAV_LINKS.map((link) => (
            <a
              key={link.href}
              href={link.href}
              onClick={() => setMobileOpen(false)}
              className="px-4 py-2.5 rounded-lg text-sm text-ivory-200/80 hover:text-gold-300 hover:bg-forest-700/50 transition-colors"
            >
              {link.label}
            </a>
          ))}
          <div className="pt-2 border-t border-forest-700/40">
            <Button href="#downloads" variant="gold" size="sm" className="w-full justify-center">
              Get the App
            </Button>
          </div>
        </nav>
      </motion.div>
    </motion.header>
  )
}
