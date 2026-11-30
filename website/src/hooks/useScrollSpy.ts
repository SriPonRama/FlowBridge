import { useEffect, useRef, useState } from 'react'

export function useScrollSpy(sectionIds: string[], offset = 80): string {
  const [active, setActive] = useState('')
  const observer = useRef<IntersectionObserver | null>(null)

  useEffect(() => {
    observer.current?.disconnect()

    observer.current = new IntersectionObserver(
      (entries) => {
        entries.forEach((entry) => {
          if (entry.isIntersecting) {
            setActive(entry.target.id)
          }
        })
      },
      { rootMargin: `-${offset}px 0px -60% 0px`, threshold: 0 }
    )

    sectionIds.forEach((id) => {
      const el = document.getElementById(id)
      if (el) observer.current?.observe(el)
    })

    return () => observer.current?.disconnect()
  }, [sectionIds, offset])

  return active
}
