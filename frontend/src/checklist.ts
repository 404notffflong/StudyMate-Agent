import type { Task } from './api'

export function completion(tasks: Task[]) {
  let done = 0
  let total = 0
  for (const task of tasks) {
    for (const step of task.checklist) {
      total++
      if (step.done) done++
    }
  }
  return { done, total, percent: total === 0 ? 0 : done === total ? 100 : Math.min(99, Math.round(100 * done / total)) }
}
