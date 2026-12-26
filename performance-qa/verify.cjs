// Node 18+. Run with --device against one connected test device with the debug APK installed,
// or pass a directory containing 01.tracks.tsv .. 05.tracks.tsv and optional two-digit IDs.
const fs = require('node:fs')
const path = require('node:path')
const {execFileSync} = require('node:child_process')
const cases = {}
let group
for (const row of fs.readFileSync(path.join(__dirname, 'expected.txt'), 'utf8').trim().split(/\r?\n/)) {
  if (row.startsWith('[')) group = cases[row.slice(1,3)] = []
  else group.push(row.split('|'))
}
const ids = process.argv.length > 3 ? process.argv.slice(3) : Object.keys(cases).sort()
if (!process.argv[2] || ids.some(id => !Object.hasOwn(cases,id))) throw Error('node verify.cjs --device | <TSV folder> [01 02 03 04 05]')
const pkg = 'com.mutesee'
const adb = (args, opts = {}) => execFileSync(process.env.ADB || 'adb', args, {encoding:'utf8', timeout:30000, ...opts})
const pause = () => Atomics.wait(new Int32Array(new SharedArrayBuffer(4)), 0, 0, 1000)
function collect() {
  const dir = fs.mkdtempSync(path.join(process.cwd(), 'tracks-'))
  const prefix = 'batch' + Date.now() + '_'
  const files = []
  adb(['shell','run-as',pkg,'mkdir','-p','files/ocrqa'])
  try {
    for (const id of ids) {
      const file = 'files/ocrqa/' + prefix + id + '.jpg'
      const data = fs.readFileSync(path.join(__dirname, id+'.jpg'))
      files.push(file)
      if (process.platform === 'win32') {
        // Windows adb can truncate binary stdin. Stage only this test's generated name.
        const tmp = '/data/local/tmp/mutesee_' + prefix + id + '.jpg'
        try {
          adb(['push',path.join(__dirname,id+'.jpg'),tmp])
          adb(['shell', 'cat ' + tmp + ' | run-as ' + pkg + ' sh -c "cat > ' + file + '"'])
        } finally {
          adb(['shell','rm','-f',tmp])
        }
      } else {
        adb(['shell','-T','run-as',pkg,'sh','-c',"'cat > "+file+"'"], {input:data})
      }
      const len = adb(['shell','run-as',pkg,'stat','-c','%s',file]).trim()
      if (Number(len) !== data.length) throw Error('image size mismatch: '+id)
    }
    adb(['shell','am','start','-W','-n',pkg+'/.debug.OcrProbeActivity'])
    const limit = Date.now()+300000
    for (const id of ids) {
      const stem = 'files/ocrprobe/' + prefix + id
      const file = stem+'.tracks.tsv'
      while (!adb(['shell','run-as',pkg,'sh','-c',"'if [ -f "+file+" ]; then echo ready; fi'"]).includes('ready')) {
        if (Date.now() > limit) throw Error('Timeout. Check adb logcat -s SongShotOcrProbe')
        pause()
      }
      pause()
      for (const suffix of ['.tsv','.tracks.tsv']) {
        const data = adb(['exec-out','run-as',pkg,'cat',stem+suffix], {maxBuffer: 16*1024*1024})
        fs.writeFileSync(path.join(dir,id+suffix),data)
        files.push(stem+suffix)
      }
    }
  } finally {
    // Only remove this run's uniquely named inputs and copied outputs.
    for (const file of files) adb(['shell','run-as',pkg,'rm','-f',file])
  }
  return dir
}
const dir = process.argv[2] === '--device' ? collect() : process.argv[2]
console.log('TSV',dir)
const norm = s => (s||'').normalize('NFKC').toLowerCase().replace(/沒有什麼不同/g,'没有什么不同').replace(/[^\p{L}\p{N}]/gu,'')
const match = (actual,ref) => ref.endsWith('*') ? norm(actual).startsWith(norm(ref)) : norm(actual)===norm(ref)
for (const id of ids) {
  const actual = fs.readFileSync(path.join(dir,id+'.tracks.tsv'),'utf8').split(/\r?\n/).filter(Boolean).map(row => row.split('\t'))
  const expected = cases[id]
  let titles=0, pairs=0
  for (const [title,artist] of expected) {
    const index = actual.findIndex(([a]) => match(a,title))
    if (index < 0) {console.log(id,'未命中',title,artist); continue}
    titles++
    const [row] = actual.splice(index,1)
    if (match(row[1],artist)) pairs++
    else console.log(id,'歌手不符',title,artist,'=>',row[1]||'空')
  }
  console.log(id, '期望',expected.length,'标题',titles,'配对',pairs,'未配对输出',actual.map(row => row.slice(0,2)))
  if (actual.length || pairs !== expected.length) process.exitCode=1
}
