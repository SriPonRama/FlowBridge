import { Navbar } from './components/layout/Navbar'
import { Footer } from './components/layout/Footer'
import { HeroSection } from './components/sections/HeroSection'
import { HowItWorksSection } from './components/sections/HowItWorksSection'
import { ProductShowcaseSection } from './components/sections/ProductShowcaseSection'
import { FeaturesSection } from './components/sections/FeaturesSection'
import { WorkflowSection } from './components/sections/WorkflowSection'
import { DownloadsSection } from './components/sections/DownloadsSection'
import { CompatibilitySection } from './components/sections/CompatibilitySection'
import { PrivacySection } from './components/sections/PrivacySection'
import { FAQSection } from './components/sections/FAQSection'

export default function App() {
  return (
    <div className="relative">
      <Navbar />
      <main>
        <HeroSection />
        <HowItWorksSection />
        <ProductShowcaseSection />
        <FeaturesSection />
        <WorkflowSection />
        <DownloadsSection />
        <CompatibilitySection />
        <PrivacySection />
        <FAQSection />
      </main>
      <Footer />
    </div>
  )
}
