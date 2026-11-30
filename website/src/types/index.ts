// Shared TypeScript types

export interface NavLink {
  label: string
  href: string
}

export interface Feature {
  icon: string
  title: string
  description: string
}

export interface Step {
  number: string
  title: string
  description: string
  image?: string
}

export interface WorkflowStage {
  id: string
  label: string
  title: string
  description: string
  detail: string
  image?: string
}

export interface FAQItem {
  question: string
  answer: string
}

export interface CompatibilityItem {
  label: string
  value: string
  note?: string
}
