import assert from 'node:assert/strict'
import test from 'node:test'
import { chatHtml } from '../src/format.ts'

test('围栏代码块保留缩进和空行，并转义其中的 HTML', () => {
  const input = '```html\n<script>alert("x")</script>\n\n  const x = 1 < 2;\n```'
  const expected = '<pre><code>&lt;script&gt;alert(&quot;x&quot;)&lt;/script&gt;\n\n  const x = 1 &lt; 2;</code></pre>'
  assert.equal(chatHtml(input), expected)
})

test('Markdown 列表与引用保持各自结构，行内格式继续生效', () => {
  const input = '**本周复盘**\n1. 完成任务\n2. 复习笔记\n- 保留代码 `a < b`\n> 来源：学习记录'
  const expected = '<p><strong>本周复盘</strong></p><ol><li>完成任务</li><li>复习笔记</li></ol><ul><li>保留代码 <code>a &lt; b</code></li></ul><blockquote>来源：学习记录</blockquote>'
  assert.equal(chatHtml(input), expected)
})

test('未闭合的代码围栏仍保留已输入的代码', () => {
  assert.equal(chatHtml('```ts\nconst answer = 42;'), '<pre><code>const answer = 42;</code></pre>')
})

test('聊天标题去掉井号并安全转义，围栏内的井号保持原样', () => {
  const input = '# 周报\n## **任务** <x>\n```sh\n# 注释\n```'
  assert.equal(chatHtml(input), '<h3>周报</h3><h4><strong>任务</strong> &lt;x&gt;</h4><pre><code># 注释</code></pre>')
  assert.equal(chatHtml('正文\n## '), '<p>正文</p>')
})
