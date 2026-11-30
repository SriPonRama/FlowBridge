import { Smartphone, Watch, Download, Clock } from 'lucide-react'
import { Button } from './Button'
import type { DownloadConfig } from '../../config/downloads'

interface DownloadCardProps {
  platform: 'android' | 'wearos'
  config: DownloadConfig
  comingSoonMessage: string
}

const platformMeta = {
  android: {
    label: 'Android App',
    sub: 'Companion & review interface',
    icon: Smartphone,
    req: 'Android 8.0+ (API 26)',
    color: 'from-forest-700 to-forest-800',
  },
  wearos: {
    label: 'Wear OS App',
    sub: 'Voice recording on your wrist',
    icon: Watch,
    req: 'Wear OS 3.0+ (API 30)',
    color: 'from-forest-800 to-forest-900',
  },
}

export function DownloadCard({ platform, config, comingSoonMessage }: DownloadCardProps) {
  const meta = platformMeta[platform]
  const Icon = meta.icon
  const isReady = config.available && Boolean(config.url)

  return (
    <div className={`glass-card rounded-3xl p-8 flex flex-col gap-6 hover:border-gold-500/25 transition-colors duration-300`}>
      <div className="flex items-start gap-4">
        <div className="w-14 h-14 rounded-2xl bg-gold-500/15 flex items-center justify-center text-gold-400 shrink-0">
          <Icon size={28} />
        </div>
        <div>
          <h3 className="font-display text-xl text-ivory-100">{meta.label}</h3>
          <p className="text-sm text-ivory-200/60 mt-0.5">{meta.sub}</p>
        </div>
      </div>

      <div className="flex items-center gap-2 text-xs text-ivory-200/50">
        <span className="w-1.5 h-1.5 rounded-full bg-forest-500 inline-block" />
        Requires {meta.req}
      </div>

      {isReady ? (
        <div className="flex flex-col gap-2">
          <Button
            href={config.url!}
            variant="primary"
            className="w-full"
            external={config.url!.startsWith('http')}
            download={!config.url!.startsWith('http')}
          >
            <Download size={16} />
            Download {config.version && `v${config.version}`}
            {config.fileSize && <span className="text-xs opacity-70 ml-1">({config.fileSize})</span>}
          </Button>
          {config.sha256 && (
            <p className="text-[11px] font-mono text-ivory-200/45 break-all">
              SHA-256: {config.sha256}
            </p>
          )}
        </div>
      ) : (
        <div className="flex flex-col gap-3">
          <div className="flex items-center gap-2 text-sm text-gold-400 bg-gold-500/10 border border-gold-500/20 rounded-xl px-4 py-3">
            <Clock size={15} className="shrink-0" />
            <span>Coming Soon</span>
          </div>
          <p className="text-xs text-ivory-200/50 leading-relaxed">{comingSoonMessage}</p>
        </div>
      )}
    </div>
  )
}
