// Node 18+, no dependencies. One log per experiment. Also reads PowerShell UTF-16LE files.
const fs = require('node:fs')
function summarize(input) {
  const groups = new Map()
  for (const line of input.split(/\r?\n/)) {
    const m = /hz=([\d.]+) frames=(\d+) fps=([\d.]+) late=(\d+) p95Ms=([\d.]+) maxMs=([\d.]+) reportsLost=(\d+)/.exec(line)
    if (!m) continue
    const [hz, frames, fps, late, p95, max, lost] = m.slice(1).map(Number)
    if (!(hz>0 && fps>0 && frames>0 && frames>=late && max>=p95)) continue
    const key = Math.round(hz)
    if (!groups.has(key)) groups.set(key, {windows:0,frames:0,seconds:0,late:0,peakP95:0,max:0,lost:0})
    const g = groups.get(key)
    g.windows++
    g.frames += frames
    g.seconds += frames / fps
    g.late += late
    g.peakP95 = Math.max(g.peakP95,p95)
    g.max = Math.max(g.max,max)
    g.lost += lost
    for (const item of line.matchAll(/(layout|draw|gpu)P95Ms=([\d.]+)/g)) {
      const name = item[1] + 'WorstWindowP95Ms'
      g[name] = Math.max(g[name] ?? 0, Number(item[2]))
    }
  }
  const round = n => +n.toFixed(2)
  if (!groups.size) throw Error('没有有效帧记录。请在 Debug 版开启帧率监测后连续滚动，再采集 MuteSeeFrames 日志。')
  return Array.from(groups, ([hz,g]) => ({
    hz, windows:g.windows, frames:g.frames, windowFPS:round(g.frames/g.seconds),
    late:g.late, latePercent:round(g.late*100/g.frames),
    worstWindowP95Ms:round(g.peakP95), worstFrameMs:round(g.max), reportsLost:g.lost,
    ...Object.fromEntries(Object.entries(g).filter(([k])=>k.endsWith('WorstWindowP95Ms')).map(([k,v])=>[k,round(v)])),
  }))
}
if (require.main === module) {
  if (process.argv.length < 3) throw Error('node frames.cjs log1.txt [log2.txt ...]')
  for (const file of process.argv.slice(2)) {
    const data = fs.readFileSync(file)
    const input = data.toString(data[0]===255 && data[1]===254 ? 'utf16le' : 'utf8')
    console.log(file)
    console.table(summarize(input))
  }
}
module.exports = summarize
