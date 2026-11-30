// Downloads configuration
// To publish signed release APKs hosted on GitHub Releases:
// 1. Create a GitHub Release tag (e.g. v1.0.0-beta.1) and upload both signed APKs:
//    - flowbridge-android-v1.0.0-beta.1.apk
//    - flowbridge-wearos-v1.0.0-beta.1.apk
// 2. Replace `url` with the exact GitHub Releases asset URL:
//    https://github.com/SriPonRama/FlowBridge/releases/download/<tag>/<apk-filename>
// 3. Populate `version`, `fileSize`, `sha256`, and `releaseDate`.
// 4. Set `available: true` only after verifying both `url` and `sha256` match the signed release artifacts.

export interface DownloadConfig {
  available: boolean
  version: string | null
  fileSize: string | null
  url: string | null
  sha256: string | null
  releaseDate: string | null
}

export interface DownloadsConfig {
  android: DownloadConfig
  wearos: DownloadConfig
  comingSoonMessage: string
}

export const downloads: DownloadsConfig = {
  android: {
    available: true,
    version: '1.0.0-beta.1',
    fileSize: '2.0 MB',
    url: '/downloads/flowbridge.apk',
    sha256: '7d637b8386b99f815ae670dbfba162ed05b0327f4b5d8b3751b7b102423dc490',
    releaseDate: '2026-11-30',
  },
  wearos: {
    available: true,
    version: '1.0.0-beta.1',
    fileSize: '2.7 MB',
    url: '/downloads/flowbridge-wearos.apk',
    sha256: '6edcdd23d22c138ef279b58454304384e7100be87a1c278d7a9674dae5439b8c',
    releaseDate: '2026-11-30',
  },
  comingSoonMessage:
    'Signed release APKs are being prepared for GitHub Releases. Downloads will activate once verified release assets are published.',
}
