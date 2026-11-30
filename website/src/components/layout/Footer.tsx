const FOOTER_LINKS = {
  Product: [
    { label: 'How it Works', href: '#how-it-works' },
    { label: 'Features', href: '#features' },
    { label: 'Downloads', href: '#downloads' },
    { label: 'Privacy', href: '#privacy' },
    { label: 'FAQ', href: '#faq' },
  ],
  Legal: [
    { label: 'Privacy Policy', href: '#privacy' },
    { label: 'Terms of Use', href: '#' },
    { label: 'Open Source', href: '#' },
  ],
}

export function Footer() {
  const year = new Date().getFullYear()

  return (
    <footer className="bg-forest-950 border-t border-forest-700/40">
      <div className="max-w-7xl mx-auto section-padding py-14">
        <div className="grid grid-cols-1 md:grid-cols-4 gap-10 mb-12">
          {/* Brand */}
          <div className="md:col-span-2">
            <a href="#hero" className="inline-flex items-center gap-2 mb-4">
              <div className="w-8 h-8 rounded-lg bg-gold-500/15 border border-gold-500/30 flex items-center justify-center">
                <div className="w-3 h-3 rounded-full border-2 border-gold-400" />
              </div>
              <span className="font-display text-lg text-ivory-100">
                Flow<span className="text-gold-400">Bridge</span>
              </span>
            </a>
            <p className="text-sm text-ivory-200/55 leading-relaxed max-w-sm">
              Voice notes from your wrist, transcribed with AI, reviewed on your phone. Private by design — your recordings stay on your device.
            </p>
            <p className="text-xs text-ivory-200/35 mt-4">
              Photos by talented photographers on{' '}
              <a
                href="https://unsplash.com"
                target="_blank"
                rel="noopener noreferrer"
                className="underline hover:text-ivory-200/60 transition-colors"
              >
                Unsplash
              </a>
            </p>
          </div>

          {/* Link columns */}
          {Object.entries(FOOTER_LINKS).map(([group, links]) => (
            <div key={group}>
              <h4 className="text-xs font-semibold uppercase tracking-widest text-gold-500/70 mb-4">{group}</h4>
              <ul className="flex flex-col gap-2.5">
                {links.map((link) => (
                  <li key={link.label}>
                    <a
                      href={link.href}
                      className="text-sm text-ivory-200/55 hover:text-gold-300 transition-colors duration-200"
                    >
                      {link.label}
                    </a>
                  </li>
                ))}
              </ul>
            </div>
          ))}
        </div>

        {/* Bottom bar */}
        <div className="border-t border-forest-700/40 pt-6 flex flex-col md:flex-row items-center justify-between gap-3">
          <p className="text-xs text-ivory-200/35">
            © {year} FlowBridge. Built with care for Wear OS and Android.
          </p>
          <p className="text-xs text-ivory-200/25">
            Private beta — not yet publicly available
          </p>
        </div>
      </div>
    </footer>
  )
}
