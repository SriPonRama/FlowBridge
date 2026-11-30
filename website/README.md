# FlowBridge Website

Premium animated product landing website for FlowBridge — voice notes from your Wear OS watch, transcribed by AI, reviewed on Android.

## Tech Stack

- **React 18** + **TypeScript**
- **Vite 5** — build tool
- **Tailwind CSS 3** — utility-first styling with custom brand tokens
- **Framer Motion 11** — scroll-triggered reveals, sticky workflow, parallax
- **Lucide React** — icon system

## Brand Identity

| Token | Color | Usage |
|---|---|---|
| `forest-800` | `#123C2F` | Primary brand green |
| `forest-900` | `#0B2B22` | Deep background |
| `ivory-100` | `#F5F1E3` | Primary text |
| `gold-500` | `#C6A15B` | Accent / CTA |
| `gold-400` | `#DCC58D` | Hover states |

## Project Structure

```
website/
├── public/
│   ├── images/          # 7 locally stored Unsplash photos
│   └── favicon/         # SVG favicon
├── src/
│   ├── components/
│   │   ├── animations/  # Reveal, StaggerContainer, ParallaxImage
│   │   ├── layout/      # Navbar, Footer, SectionContainer, SectionHeading
│   │   ├── sections/    # 10 page sections
│   │   └── ui/          # Button, Badge, FeatureCard, DownloadCard, DeviceMockup, FAQItem
│   ├── config/
│   │   └── downloads.ts # Set available:true + url/version when releasing
│   ├── hooks/           # useScrollSpy, useReducedMotion
│   ├── styles/          # globals.css (Tailwind + brand CSS vars)
│   ├── types/           # Shared TypeScript interfaces
│   ├── App.tsx
│   └── main.tsx
├── index.html
├── package.json
├── tailwind.config.js
├── vite.config.ts
└── tsconfig.json
```

## Development

```bash
npm install
npm run dev        # → http://localhost:5173
npm run build      # Production build to dist/
npm run preview    # Preview production build
```

## Releasing Downloads

When APKs are ready, update `src/config/downloads.ts`:

```typescript
android: {
  available: true,
  version: '1.0.0',
  fileSize: '12.4 MB',
  url: 'https://your-cdn/flowbridge-android-1.0.0.apk',
  releaseDate: '2025-01-01',
},
```

## Image Credits

All photos sourced under the [Unsplash License](https://unsplash.com/license). Stored locally in `public/images/` — no runtime CDN dependency.

## Accessibility

- All interactive elements have focus-visible ring styles
- `prefers-reduced-motion` respected — all animations disabled when active
- Semantic HTML (`<section>`, `<nav>`, `<main>`, `<footer>`, `<h1>`–`<h3>`)
- Descriptive alt text on all images
