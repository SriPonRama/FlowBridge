// Custom HTML/CSS device mockups — Android phone and Wear OS watch

export function AndroidMockup({ children }: { children?: React.ReactNode }) {
  return (
    <div className="relative w-[220px] h-[440px] mx-auto select-none">
      {/* Phone body */}
      <div className="absolute inset-0 rounded-[36px] bg-gradient-to-b from-charcoal to-forest-950 border-2 border-forest-600/60 shadow-2xl shadow-black/60">
        {/* Top notch */}
        <div className="absolute top-4 left-1/2 -translate-x-1/2 w-20 h-5 rounded-full bg-forest-950/90 border border-forest-700/50" />
        {/* Volume buttons */}
        <div className="absolute -left-[3px] top-20 w-[3px] h-8 rounded-l bg-forest-600" />
        <div className="absolute -left-[3px] top-32 w-[3px] h-8 rounded-l bg-forest-600" />
        {/* Power button */}
        <div className="absolute -right-[3px] top-24 w-[3px] h-10 rounded-r bg-forest-600" />
        {/* Screen area */}
        <div className="absolute top-10 left-2 right-2 bottom-8 rounded-[28px] bg-forest-950 overflow-hidden">
          <div className="absolute inset-0 bg-gradient-to-b from-forest-900/80 to-forest-950">
            {children ?? <DefaultAndroidScreen />}
          </div>
        </div>
        {/* Home indicator */}
        <div className="absolute bottom-3 left-1/2 -translate-x-1/2 w-12 h-1 rounded-full bg-forest-500/60" />
      </div>
    </div>
  )
}

function DefaultAndroidScreen() {
  return (
    <div className="p-4 h-full flex flex-col gap-3">
      {/* Status bar */}
      <div className="flex justify-between items-center text-[8px] text-ivory-200/50 mt-1 px-1">
        <span>9:41</span>
        <span>◼◼◼ WiFi ▮▮</span>
      </div>
      {/* App header */}
      <div className="flex items-center gap-2 mt-2">
        <div className="w-6 h-6 rounded-full bg-gold-500/20 border border-gold-500/30 flex items-center justify-center">
          <div className="w-2 h-2 rounded-full bg-gold-400" />
        </div>
        <span className="text-[9px] font-semibold text-ivory-100 tracking-wide">FlowBridge</span>
      </div>
      {/* Transcript cards */}
      <div className="flex flex-col gap-2 flex-1 overflow-hidden">
        {['Meeting notes from standup...', 'Remind me to call Dr. Chen...', 'Shopping list: oat milk, eggs...'].map((txt, i) => (
          <div
            key={i}
            className="glass-card-dark rounded-xl p-2.5 border border-forest-600/40"
          >
            <div className="flex items-center gap-1.5 mb-1">
              <div className="w-1.5 h-1.5 rounded-full bg-gold-400" />
              <span className="text-[7px] text-gold-400/80 tracking-widest uppercase">
                {i === 0 ? 'Just now' : i === 1 ? '2 min ago' : '5 min ago'}
              </span>
            </div>
            <p className="text-[8px] text-ivory-200/80 leading-tight">{txt}</p>
            <div className="flex gap-1 mt-1.5">
              <span className="text-[7px] bg-forest-600/60 text-ivory-200/60 rounded px-1.5 py-0.5">Review</span>
              <span className="text-[7px] bg-gold-500/15 text-gold-400 rounded px-1.5 py-0.5">Share</span>
            </div>
          </div>
        ))}
      </div>
      {/* Bottom bar */}
      <div className="flex justify-around items-center border-t border-forest-700/40 pt-2">
        {['⌂', '◷', '⚙'].map((icon, i) => (
          <span key={i} className={`text-sm ${i === 0 ? 'text-gold-400' : 'text-ivory-200/30'}`}>{icon}</span>
        ))}
      </div>
    </div>
  )
}

export function WearOSMockup() {
  return (
    <div className="relative w-[160px] h-[180px] mx-auto select-none">
      {/* Watch body */}
      <div className="absolute inset-0 rounded-[40%] bg-gradient-to-b from-charcoal to-forest-950 border-2 border-forest-600/60 shadow-xl shadow-black/50">
        {/* Crown */}
        <div className="absolute -right-1 top-1/2 -translate-y-1/2 w-2 h-8 rounded-r bg-forest-600 border border-forest-500/40" />
        {/* Screen */}
        <div className="absolute top-4 left-4 right-4 bottom-4 rounded-[35%] bg-forest-950 overflow-hidden flex items-center justify-center">
          <WatchScreen />
        </div>
      </div>
      {/* Watch band top */}
      <div className="absolute -top-10 left-1/2 -translate-x-1/2 w-10 h-12 rounded-t-lg bg-forest-700/60 border border-forest-600/40" />
      {/* Watch band bottom */}
      <div className="absolute -bottom-10 left-1/2 -translate-x-1/2 w-10 h-12 rounded-b-lg bg-forest-700/60 border border-forest-600/40" />
    </div>
  )
}

function WatchScreen() {
  return (
    <div className="flex flex-col items-center justify-center gap-2 w-full h-full px-3">
      {/* Recording indicator */}
      <div className="relative">
        <div className="w-10 h-10 rounded-full bg-gold-500/20 flex items-center justify-center recording-ring">
          <div className="w-4 h-4 rounded-full bg-gold-400" />
        </div>
        <div className="absolute -right-0.5 -top-0.5 w-3 h-3 rounded-full bg-red-500 border-2 border-forest-950" />
      </div>
      <span className="text-[9px] text-gold-300 font-medium tracking-wide">RECORDING</span>
      <div className="flex gap-0.5 items-end h-5">
        {[3,5,8,6,4,7,5,3,6,8,4,5].map((h, i) => (
          <div
            key={i}
            className="w-1 rounded-full bg-gold-400/70"
            style={{ height: `${h * 2}px`, animationDelay: `${i * 0.1}s` }}
          />
        ))}
      </div>
      <span className="text-[8px] text-ivory-200/50">0:12</span>
    </div>
  )
}
