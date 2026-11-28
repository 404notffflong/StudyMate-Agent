// 文本展示格式化工具：Markdown 轻量渲染 + 任务描述结构化分段

function escapeHtml(text: string): string {
  return text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;')
}

function inline(text: string): string {
  let value = escapeHtml(text)
  value = value.replace(/\*\*([^*\n]+)\*\*/g, '<strong>$1</strong>')
  value = value.replace(/`([^`\n]+)`/g, '<code>$1</code>')
  return value
}

// 把聊天内容安全地渲染为 HTML：加粗、行内代码、围栏代码块、列表与引用
export function chatHtml(text: string): string {
  const lines = String(text || '').split('\n')
  let html = ''
  let inList: 'ul' | 'ol' | null = null
  let inCode = false
  let codeLines: string[] = []
  const closeList = () => {
    if (inList) {
      html += `</${inList}>`
      inList = null
    }
  }
  const closeCode = () => {
    html += `<pre><code>${escapeHtml(codeLines.join('\n'))}</code></pre>`
    codeLines = []
    inCode = false
  }
  for (const raw of lines) {
    if (/^\s*```/.test(raw)) {
      closeList()
      if (inCode) closeCode()
      else inCode = true
      continue
    }
    if (inCode) {
      codeLines.push(raw)
      continue
    }
    const line = raw.trimEnd()
    const number = line.match(/^\s*(\d+)[.、]\s+/)
    const bullet = line.match(/^\s*[-*·]\s+/)
    const heading = line.match(/^ {0,3}(#{1,6})[ \t]+(.+?)\s*$/)
    const quote = line.match(/^\s*>\s?/)
    if (number) {
      if (inList !== 'ol') {
        closeList()
        html += '<ol>'
        inList = 'ol'
      }
      html += `<li>${inline(line.slice(number[0].length))}</li>`
    } else if (bullet) {
      if (inList !== 'ul') {
        closeList()
        html += '<ul>'
        inList = 'ul'
      }
      html += `<li>${inline(line.slice(bullet[0].length))}</li>`
    } else {
      closeList()
      if (heading) {
        const level = Math.min(6, heading[1].length + 2)
        html += '<h' + level + '>' + inline(heading[2].replace(/\s+#+$/, '')) + '</h' + level + '>'
      } else if (quote) html += `<blockquote>${inline(line.slice(quote[0].length))}</blockquote>`
      else if (line.trim() && !/^ {0,3}#{1,6}$/.test(line)) html += `<p>${inline(line)}</p>`
    }
  }
  closeList()
  if (inCode) closeCode()
  return html
}

export interface TaskText {
  label: string
  steps: string[]
  output: string
  plain: string
}

// 把任务描述拆成「引导语 + ①②③步骤 + 产出」，用于任务卡片分点展示
export function taskText(description: string): TaskText {
  const text = String(description || '').trim()
  if (!text) return { label: '', steps: [], output: '', plain: '' }
  const circled = '①②③④⑤⑥⑦⑧⑨⑩⑪⑫'
  const circledReg = new RegExp('([' + circled + '])')
  let head = text
  let output = ''
  const outputIndex = text.search(/产出[：:]/)
  if (outputIndex >= 0) {
    head = text.slice(0, outputIndex).trim().replace(/[。；\s]+$/, '')
    output = text.slice(outputIndex).replace(/^产出[：:]\s*/, '').replace(/[。\s]+$/, '')
  }
  const steps: string[] = []
  let label = ''
  if (circledReg.test(head)) {
    const parts = head.split(circledReg)
    label = parts.shift()?.replace(/[：:]\s*$/, '').trim() || ''
    for (let i = 0; i + 1 < parts.length; i += 2) {
      const step = (parts[i + 1] || '').replace(/[；;]\s*$/, '').trim()
      if (step) steps.push(step)
    }
  } else {
    const parts = head.split(/[；;\n]+/).map((item) => item.trim()).filter(Boolean)
    if (parts.length > 1) {
      steps.push(...parts)
    } else {
      label = head
    }
  }
  return { label, steps, output, plain: text }
}
export function localDateKey(value = new Date()) {
  const month = String(value.getMonth() + 1).padStart(2, '0')
  const day = String(value.getDate()).padStart(2, '0')
  return `${value.getFullYear()}-${month}-${day}`
}

