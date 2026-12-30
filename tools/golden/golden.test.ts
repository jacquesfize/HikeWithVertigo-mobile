import { mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { gzipSync } from 'node:zlib'
import { Window } from 'happy-dom'
import { expect, it } from 'vitest'
import { PRESETS } from '@/core/config'
import { equipmentMarks, equipmentStretches } from '@/core/equipment'
import { parseGpx } from '@/core/gpx'
import { explainPoint, scoreTrek } from '@/core/score'
import type { PresetKey } from '@/core/types'
import { latticeCell, loadLattice, patchHeights, removeSteps, shrink, trimBorder, type PatchedGrid } from '@/services/elevation'
import { buildQuery, loadOsm, type OsmFacts } from '@/services/overpass'
import { runAnalysis } from '@/workers/pipeline'

/**
 * Records what the web app computes, for the Kotlin port to be compared with.
 * The answers of IGN and OpenStreetMap are saved too, so the comparison needs no network.
 */
const OUT = '/out'

/** JSON has no NaN or Infinity: they are written as strings. */
const json = (v: unknown) => JSON.stringify(v, (_, x: unknown) =>
  typeof x === 'number' && !Number.isFinite(x) ? String(x) : ArrayBuffer.isView(x) ? Array.from(x as Float32Array) : x)
const save = (name: string, v: unknown) => writeFileSync(`${OUT}/${name}.json.gz`, gzipSync(json(v), { level: 9 }))

it('records the example trail', async () => {
  globalThis.DOMParser = new Window().DOMParser as unknown as typeof DOMParser
  let osmAnswer: unknown = null
  const network = globalThis.fetch
  globalThis.fetch = async (input, init) => {
    if (init?.method !== 'POST') return network(input, init)
    // Overpass refuses vague client names
    const answer = await network(input, { ...init, headers: { 'User-Agent': 'hike-terrain-tests/1.0' } })
    if (answer.ok) osmAnswer = await answer.clone().json()
    return answer
  }

  mkdirSync(OUT, { recursive: true })
  const gpx = parseGpx(readFileSync('public/examples/dent-de-crolles.gpx', 'utf8'))
  const grids: PatchedGrid[] = []
  let facts: OsmFacts[] | null = null
  let query = ''
  const trek = await runAnalysis(gpx, {
    async grid(...args) {
      // Requests are made in the order of the chunks, answers may not come back so
      const index = grids.push(null!) - 1
      return (grids[index] = await loadLattice(...args))
    },
    async osm(samples, ...rest) {
      query = buildQuery(samples)
      return (facts = await loadOsm(samples, ...rest))
    },
  })
  expect(facts, 'Overpass did not answer: try again later').not.toBeNull()

  const keys = Object.keys(PRESETS) as PresetKey[]
  const scored = Object.fromEntries(keys.map((preset) => {
    const settings = { preset, weights: PRESETS[preset].weights }
    return [preset, { ...scoreTrek(trek, settings), points: trek.metrics.map((m) => explainPoint(m, settings)) }]
  }))
  const exposed = scored.sensitive!.sections.reduce((sum, s) => sum + s.length, 0)
  console.log(`${trek.samples.length} samples, ${grids.length} grids, ${Math.round(exposed)} m exposed of ${Math.round(trek.stats.length)}`)
  // Known result of the web app, see web/CLAUDE.md
  expect(Math.round(exposed)).toBe(601)

  const stretches = equipmentStretches(trek.samples, trek.metrics)
  save('gpx', gpx)
  save('osm', { query, answer: osmAnswer, facts })
  save('analysis', trek)
  save('scored', scored)
  save('equipment', { stretches, marks: equipmentMarks(stretches, trek.samples) })
  save('grids', grids.map(({ data, ...rest }) => ({ ...rest, bytes: data.byteLength })))
  // Little-endian floats, one grid after the other
  writeFileSync(`${OUT}/grids.f32.gz`, gzipSync(Buffer.concat(grids.map((g) => Buffer.from(g.data.buffer, g.data.byteOffset, g.data.byteLength))), { level: 9 }))
})

it('records the terrain algorithms on invented heights', () => {
  const width = 24, height = 16
  const make = (seed: number, holes: boolean) => Float32Array.from({ length: width * height }, (_, i) => {
    const x = i % width, y = Math.floor(i / width)
    if (holes && ((x > 5 && x < 9 && y > 3 && y < 8) || (x > 19 && y > 12))) return NaN
    return 1000 + seed + 7 * Math.sin(x / 3 + seed) + 11 * Math.cos(y / 4) + (x > 14 ? 40 : 0)
  })
  const ign = make(0, true), world = make(3, false)
  save('terrain', {
    width, height, ign, world,
    patched: patchHeights(ign, world, width, height),
    trimmed: trimBorder(ign, width, height),
    shrunk: shrink(ign, width / 2, height / 2, 2),
    unstepped: [1, 1.4, 2.5, 4, 6, 10].map((cell) => ({ cell, data: removeSteps(ign, width, height, cell) })),
    lattice: [0.5, 0.7, 1, 1.2, 1.4, 1.75, 2, 2.6, 3.4, 5, 7, 11, 30].map((wanted) => ({ wanted, cell: latticeCell(wanted) })),
  })
})
