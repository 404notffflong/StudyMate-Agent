import { ElMessageBox } from 'element-plus'
import { api, type Goal } from '@/api'

export async function permanentlyDeleteGoal(goal: Goal) {
  try {
    await ElMessageBox.confirm(
      '关联的计划、任务、学习记录和计划反馈将一起删除，无法恢复。',
      '永久删除「' + goal.title + '」？',
      { type: 'warning', confirmButtonText: '永久删除', cancelButtonText: '保留目标', autofocus: false },
    )
  } catch { return false }
  await api.delete('/goals/' + goal.id + '/permanent')
  return true
}
