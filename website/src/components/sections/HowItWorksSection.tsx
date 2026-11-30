import { SectionContainer } from '../layout/SectionContainer'
import { SectionHeading } from '../layout/SectionHeading'
import { StepIndicator } from '../ui/StepIndicator'
import { ParallaxImage } from '../animations/ParallaxImage'
import { Reveal } from '../animations/Reveal'

const STEPS = [
  {
    number: '01',
    title: 'Record on your wrist',
    description:
      'Open FlowBridge on your Wear OS watch and tap to record. Speak naturally — the app captures clear 16 kHz audio even during light activity.',
  },
  {
    number: '02',
    title: 'AI transcribes instantly',
    description:
      'Your audio is transcribed by Gemini AI on-demand. No audio files are stored in the cloud — processing happens privately and the result is delivered to your phone.',
  },
  {
    number: '03',
    title: 'Review on your Android',
    description:
      'Open the FlowBridge companion app to read the transcript, check context, and choose what to do next — share a snippet, save it as a note, or dismiss it.',
  },
]

export function HowItWorksSection() {
  return (
    <SectionContainer id="how-it-works" className="bg-forest-900">
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-16 items-center">
        {/* Steps */}
        <div>
          <SectionHeading
            badge="How it Works"
            title={<>Simple. <span className="gradient-gold">Private.</span> Powerful.</>}
            subtitle="Three steps from idea to text, no account required, no data stored."
            centered={false}
          />
          <div className="mt-8">
            {STEPS.map((step, i) => (
              <Reveal key={step.number} delay={i * 0.12}>
                <StepIndicator
                  number={step.number}
                  title={step.title}
                  description={step.description}
                  isLast={i === STEPS.length - 1}
                />
              </Reveal>
            ))}
          </div>
        </div>

        {/* Lifestyle image */}
        <Reveal direction="left" delay={0.2}>
          <ParallaxImage className="rounded-3xl overflow-hidden h-[500px]" speed={0.2}>
            <img
              src="/images/smartwatch-green-sweater.jpg"
              alt="Person using smartwatch with green sweater"
              className="w-full h-full object-cover object-center scale-110"
            />
            <div className="absolute inset-0 bg-gradient-to-t from-forest-900/60 via-transparent to-transparent" />
          </ParallaxImage>
        </Reveal>
      </div>
    </SectionContainer>
  )
}
