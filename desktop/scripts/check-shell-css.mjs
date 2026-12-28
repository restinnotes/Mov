// Cheap packaging guard for the layout of the main window. The rendered
// regression test also exercises navigation, narrow windows and overlays.
import { readFileSync, readdirSync } from 'node:fs'
import assert from 'node:assert/strict'

const assets = new URL('../dist/assets/', import.meta.url)
const css = readdirSync(assets).filter(name => name.endsWith('.css'))
  .map(name => readFileSync(new URL(name, assets), 'utf8')).join('\n')

function checkRule(id, properties) {
  const blocks = Array.from(css.matchAll(new RegExp('#' + id + '(?:\\[[^\\]]+\\])?\\s*\\{([^}]*)\\}', 'g')),
    match => match[1].replace(/\s+/g, '').split(';'))
  assert.ok(blocks.some(block => properties.every(property =>
    block.some(declaration => declaration === property ||
      (property.endsWith(':') && declaration.startsWith(property))))),
  'Missing release layout for #' + id + ' (' + properties.join(', ') + ')')
}
checkRule('mov-shell', ['display:grid', 'grid-template-columns:', 'grid-template-rows:'])
checkRule('mov-rail', ['grid-column:1', 'grid-row:1/3'])
checkRule('mov-top', ['grid-row:1', 'grid-column:2/-1'])
checkRule('mov-content', ['grid-row:2', 'grid-column:2'])
checkRule('mov-footer', ['grid-row:3', 'grid-column:1/-1'])
console.log('Mov. window grid present in production CSS')
