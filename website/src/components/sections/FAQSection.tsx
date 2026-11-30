import { SectionContainer } from '../layout/SectionContainer'
import { SectionHeading } from '../layout/SectionHeading'
import { FAQItem } from '../ui/FAQItem'

const FAQS = [
  {
    question: 'Does FlowBridge work without an internet connection?',
    answer:
      'Recording on the watch works fully offline. However, AI transcription requires a brief internet connection to reach the FlowBridge backend. Recordings made offline are queued and transcribed automatically once your watch or phone has connectivity.',
  },
  {
    question: 'Is my audio stored anywhere in the cloud?',
    answer:
      'No. Audio is transmitted over HTTPS to the backend for transcription only and is immediately discarded after the transcript is generated. Your audio recordings are never retained on our servers.',
  },
  {
    question: 'Which Wear OS watches are supported?',
    answer:
      'FlowBridge supports any watch running Wear OS 3.0 or later. For the best experience, Wear OS 4.0+ with a built-in microphone is recommended. Galaxy Watch 4/5/6/7 and Pixel Watch 1/2/3 are well-tested.',
  },
  {
    question: 'Which Android devices are supported?',
    answer:
      'The companion app requires Android 10.0 (API level 29) or higher with Google Play Services. It has been tested on Pixel and Samsung Galaxy devices running Android 13 and 14.',
  },
  {
    question: 'What languages does transcription support?',
    answer:
      'FlowBridge uses Google Gemini for transcription, which supports dozens of spoken languages. Language detection is automatic — no manual selection is needed.',
  },
  {
    question: 'Is FlowBridge available on the Play Store?',
    answer:
      'FlowBridge is currently in private beta. Play Store availability has not been announced yet. You can join the waitlist to be notified when public access opens.',
  },
  {
    question: 'How is my account secured?',
    answer:
      'Accounts use JWT-based authentication with short-lived access tokens and rotating refresh tokens. Session credentials are stored in Android Keystore with AES-256-GCM encryption. Passwords are never stored in plaintext anywhere.',
  },
  {
    question: 'Does FlowBridge automatically send my notes anywhere?',
    answer:
      'No. FlowBridge only transcribes your voice and delivers the text to your Android companion app. It does not automatically send notes to contacts, messaging apps, or any other service. Any sharing requires your explicit action.',
  },
]

export function FAQSection() {
  return (
    <SectionContainer id="faq" className="bg-forest-900">
      <SectionHeading
        badge="FAQ"
        title={<>Common <span className="gradient-gold">questions</span></>}
        subtitle="Everything you need to know before you start."
      />

      <div className="max-w-2xl mx-auto glass-card rounded-3xl p-6 md:p-8">
        {FAQS.map((faq, i) => (
          <FAQItem key={faq.question} question={faq.question} answer={faq.answer} index={i} />
        ))}
      </div>
    </SectionContainer>
  )
}
