// Makes the helpers that ship with the app. Phones make newer ones themselves (Helpers.kt), so this is only for a fresh start.
//   git clone --depth 1 --branch 1.78.2 https://github.com/gorhill/uBlock.git tools/ublock
//   node scripts/resources.mjs 1.78.2
import fs from 'node:fs'
const root = new URL('..', import.meta.url), U = new URL('tools/ublock/src/', root), A = new URL('app/src/main/assets/shields/', root)
const version = process.argv[2]
if (!version) throw new Error('which uBlock version?')
const { build } = await import(new URL('helpers.mjs', A))
const { builtinScriptlets } = await import(new URL('js/resources/scriptlets.js', U))
const redirects = (await import(new URL('js/redirect-resources.js', U))).default
const out = await build(builtinScriptlets, redirects, name => fs.readFileSync(new URL('web_accessible_resources/' + name, U)), JSON.parse(fs.readFileSync(new URL('resources.dat', A), 'utf8')))
fs.writeFileSync(new URL('resources.dat', A), out)
fs.writeFileSync(new URL('helpers.version', A), version)
console.log(`${JSON.parse(out).length} helpers, ${out.length >> 10} KB`)
