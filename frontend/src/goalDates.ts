import { localDateKey } from './format.ts'

export function goalDurationDays(title: string): number | undefined {
  const match = title.normalize('NFKC').match(/(?:^|[^\d.])([1-9]\d{0,2})\s*(?:天|日)(?![\d历期])\s*(?:内|之内)?\s*(?=学|掌握|复习|备考|完成|搞定|冲刺|计划|入门|打卡)/)
  return match ? Number(match[1]) : undefined
}

export function goalDeadline(start: string, days: number): string {
  if (!start) return ''
  const date = new Date(start + 'T12:00:00')
  if (!Number.isFinite(date.getTime())) return ''
  date.setDate(date.getDate() + days - 1)
  return localDateKey(date)
}
