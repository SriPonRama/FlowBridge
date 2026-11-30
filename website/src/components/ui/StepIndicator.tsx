interface StepIndicatorProps {
  number: string
  title: string
  description: string
  isLast?: boolean
}

export function StepIndicator({ number, title, description, isLast = false }: StepIndicatorProps) {
  return (
    <div className="flex gap-5">
      <div className="flex flex-col items-center">
        <div className="w-10 h-10 rounded-full bg-gold-500/20 border border-gold-500/40 flex items-center justify-center text-gold-400 font-display font-semibold text-sm shrink-0">
          {number}
        </div>
        {!isLast && <div className="w-px flex-1 bg-gradient-to-b from-gold-500/30 to-transparent mt-3" />}
      </div>
      <div className="pb-10">
        <h3 className="font-display text-lg text-ivory-100 mb-1">{title}</h3>
        <p className="text-sm text-ivory-200/65 leading-relaxed">{description}</p>
      </div>
    </div>
  )
}
