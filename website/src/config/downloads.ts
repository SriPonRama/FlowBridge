// Downloads configuration
// Set available: true and provide version/url/fileSize when releasing APKs

export interface DownloadConfig {
  available: boolean
  version: string | null
  fileSize: string | null
  url: string | null
  releaseDate: string | null
}

export interface DownloadsConfig {
  android: DownloadConfig
  wearos: DownloadConfig
  comingSoonMessage: string
}

export const downloads: DownloadsConfig = {
  android: {
    available: false,
    version: null,
    fileSize: null,
    url: null,
    releaseDate: null,
  },
  wearos: {
    available: false,
    version: null,
    fileSize: null,
    url: null,
    releaseDate: null,
  },
  comingSoonMessage:
    'FlowBridge is currently in private beta. Join the waitlist to be notified when downloads are available.',
}
