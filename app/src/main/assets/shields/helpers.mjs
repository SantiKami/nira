// Joins uBlock Origin's helper scripts and stand-in files with Brave's, as Brave does for the same engine.
// Without them the lists' "+js(…)" rules, YouTube's among them, do nothing.
// Used on the PC by scripts/resources.mjs and on the phone by Helpers.kt. Throws when anything looks wrong; the old ones then stay.
const MIME = { css: 'text/css', gif: 'image/gif', html: 'text/html', js: 'application/javascript', json: 'application/json', mp3: 'audio/mp3', mp4: 'video/mp4', png: 'image/png', txt: 'text/plain', xml: 'text/xml' }
const b64 = bytes => { let s = ''; for (let i = 0; i < bytes.length; i += 8192) s += String.fromCharCode(...bytes.subarray(i, i + 8192)); return btoa(s) }
const text = s => b64(new TextEncoder().encode(s))

/** scripts: uBlock's builtinScriptlets; redirects: its Map of stand-ins; read(name): a stand-in's bytes; others: what there is already. */
export async function build(scripts, redirects, read, others) {
  const all = new Map(others.map(r => [r.name, r]))
  let files = 0
  for (const [name, p] of redirects) {
    if (p.params || name === 'google-ima-dai.js') continue
    const ext = name.split('.').pop(), raw = await read(name)
    const content = ['js', 'html', 'txt'].includes(ext) ? text(new TextDecoder().decode(raw).replaceAll('\r', '')) : b64(raw)
    all.set(name, { name, aliases: p.alias ? [p.alias].flat() : [], kind: { mime: MIME[ext] ?? 'application/octet-stream' }, content })
    files++
  }
  for (const s of scripts) {
    const code = s.fn.toString()
    new Function(code) // throws if the text alone is not valid
    all.set(s.name, {
      name: s.name, aliases: s.aliases ?? [], kind: { mime: s.name.endsWith('.fn') ? 'fn/javascript' : 'application/javascript' }, content: text(code), dependencies: s.dependencies ?? [],
      // The ones uBlock keeps for lists it trusts need a permission that no list has here: lists are fetched every few days, and these can do anything on a page.
      ...(s.requiresTrust ? { permission: 1 } : {}),
    })
  }
  for (const s of scripts) for (const d of s.dependencies ?? []) if (!all.has(d)) throw new Error(`${s.name} needs ${d}`)
  for (const must of ['set-constant.js', 'json-prune.js', 'json-prune-fetch-response.js']) if (!all.has(must)) throw new Error(`${must} is gone`)
  if (files < 20 || scripts.length < 80) throw new Error(`only ${files} files and ${scripts.length} scripts`)
  return JSON.stringify([...all.values()])
}
