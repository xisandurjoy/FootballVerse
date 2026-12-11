import { readFileSync, writeFileSync } from 'node:fs'
import { execFile } from 'node:child_process'
import { promisify } from 'node:util'

const run = promisify(execFile)
const read = name => JSON.parse(readFileSync(new URL('../' + name, import.meta.url), 'utf8'))
const archiveNames = ['WorldCup_1970-2026', 'UCL_EuropeanCup_1970-2026']
const sourceName = name => name.replaceAll('_', ' ').normalize('NFC')
const titles = [...new Set(archiveNames.flatMap(name => read('FootballVerse_' + name + '.json')
  .filter(row => row.profilePicture?.fileName && row.profilePicture.rightsPage?.startsWith('https://commons.wikimedia.org/wiki/File:'))
  .map(row => 'File:' + sourceName(row.profilePicture.fileName))))].sort()

const plain = value => (value ?? '').replace(/<[^>]*>/g, ' ').replace(/&amp;/g, '&')
  .replace(/&nbsp;/g, ' ').replace(/&quot;/g, '"').replace(/&#39;/g, "'").replace(/\s+/g, ' ').trim()
const licenses = /^https:\/\/creativecommons\.org\/(?:licenses\/by(?:-sa)?\/(?:[1-4]\.0|2\.5)|publicdomain\/(?:zero|mark)\/1\.0)(?:\/|$)/

async function review(batch) {
  const params = new URLSearchParams({
    action: 'query', format: 'json', formatversion: '2', redirects: '1',
    prop: 'imageinfo', iiprop: 'url|mime|extmetadata', iiurlwidth: '250',
    iiextmetadatafilter: 'LicenseShortName|LicenseUrl|Artist|Attribution|Credit|Restrictions|Copyrighted',
    titles: batch.join('|'),
  })
  const { stdout } = await run(process.platform === 'win32' ? 'curl.exe' : 'curl', [
    '-fsSL', '--retry', '2', '--max-time', '25',
    '-A', 'FootballVerse/1.0 (bulk historical portrait license verification)',
    'https://commons.wikimedia.org/w/api.php?' + params,
  ], { maxBuffer: 4 * 1024 * 1024 })
  const { query, error } = JSON.parse(stdout)
  if (!query?.pages || error) throw new Error(error?.info ?? 'Missing Commons response')

  const aliases = new Map([...(query.normalized ?? []), ...(query.redirects ?? [])].map(row => [row.from, row.to]))
  const pages = new Map(query.pages.map(page => [page.title, page]))
  return batch.flatMap(title => {
    let resolved = title
    for (let depth = 0; aliases.has(resolved) && depth < 8; depth++) resolved = aliases.get(resolved)
    const info = pages.get(resolved)?.imageinfo?.[0]
    if (!info?.thumburl || !['image/jpeg', 'image/png', 'image/webp'].includes(info.mime)) return []
    const meta = info.extmetadata ?? {}
    const licenseUrl = plain(meta.LicenseUrl?.value).replace(/^http:/, 'https:')
    const license = plain(meta.LicenseShortName?.value)
    const author = plain(meta.Attribution?.value) || plain(meta.Artist?.value)
    const publicDomain = license === 'Public domain' && meta.Copyrighted?.value === 'False'
    if (plain(meta.Restrictions?.value) ||
        !(publicDomain || (licenses.test(licenseUrl) && (author || licenseUrl.includes('/publicdomain/'))))) return []
    const url = new URL(info.thumburl)
    if (!['thumb.wikimedia.org', 'upload.wikimedia.org'].includes(url.hostname)) return []
    url.search = ''
    const credit = plain(meta.Credit?.value)
    return [[sourceName(title.slice(5)), { url: url.href, source: info.descriptionurl, author, credit, license, licenseUrl }]]
  })
}

const batches = Array.from({ length: Math.ceil(titles.length / 25) }, (_, index) => titles.slice(index * 25, index * 25 + 25))
const verified = []
for (let index = 0; index < batches.length; index += 3) {
  verified.push(...(await Promise.all(batches.slice(index, index + 3).map(review))).flat())
}
const assets = Object.fromEntries(verified.map(([file, photo]) => [file, photo.url]))
writeFileSync(new URL('../FootballVerse_PortraitLicenses.json', import.meta.url), JSON.stringify(assets, null, 2) + '\n')
const credits = verified.map(([file, photo]) => [
  file, photo.source, photo.author, photo.credit,
  [photo.license, photo.licenseUrl].filter(Boolean).join(' — '),
].filter(Boolean).join('\n'))
const localCredits = readFileSync(new URL('../../frontend/public/portraits/credits.txt', import.meta.url), 'utf8').trim()
writeFileSync(new URL('../../frontend/public/portraits/archive-credits.txt', import.meta.url),
  localCredits + '\n\nHistorical archive photographs from Wikimedia Commons. '
  + 'FootballVerse displays resized thumbnails in a square crop.\n\n' + credits.join('\n\n') + '\n')
console.log(`Commons licenses accepted for ${verified.length} / ${titles.length} distinct dataset files`)
