// Node 18+, one MuteSeeFrames log per continuous scrolling run.
// node scroll-check.cjs <directory or frames-*.log ...> [--gate]
const fs = require('node:fs')
const path = require('node:path')
const args = process.argv.slice(2)
if (args[0]==='--capture') {
  const {spawn,execFileSync} = require('node:child_process')
  const tag = args[1]||''
  if(!/^[a-zA-Z0-9_-]{1,48}$/.test(tag))throw Error('node scroll-check.cjs --capture settings-top')
  const win='D:/android-tools/platform-tools/adb.exe'
  const adb = process.env.ADB || (fs.existsSync(win)?win:'adb')
  const pid=execFileSync(adb,['shell','pidof','com.mutesee'],{encoding:'utf8',timeout:8000}).trim().split(/\s+/)[0]
  if(!/^\d+$/.test(pid))throw Error('先打开 MuteSee 和帧率监测')
  const file='frames-'+tag+'-'+Date.now()+'.log'
  const sub=spawn(adb,['logcat','-v','time','-T','1','--pid='+pid,'-s','MuteSeeFrames:I'],{windowsHide:true})
  const start=Date.now()
  let pending='', output='', finished=false
  console.log('请保持目标页，2 秒后开始。只采集主窗口帧率日志。')
  sub.stdout.setEncoding('utf8')
  sub.stdout.on('data',chunk=>{
    const lines=(pending+chunk).split(/\r?\n/)
    pending=lines.pop()
    for(const line of lines) if(Date.now()-start>=2000 && line.includes('hz=') && line.includes('reportsLost=')) output+=line+'\n'
  })
  sub.stderr.pipe(process.stderr)
  const go=setTimeout(()=>console.log('开始。连续上下滑动 15 秒，请保持在同一区段。'),2000)
  const end=setTimeout(()=>{
    finished=true
    sub.kill()
    console.log('停止滑动。')
  },17000)
  sub.once('close',()=>{
    clearTimeout(go);clearTimeout(end)
    if(!finished || !output) {
      console.error('没有完成采集。请检查 ADB、MIUI 日志记录器和帧率监测开关。')
      process.exitCode=2
      return
    }
    fs.writeFileSync(file,output,{flag:'wx'})
    console.log(file)
    execFileSync(process.execPath,[__filename,file],{stdio:'inherit'})
  })
} else {
const files = args.filter(a=>a !== '--gate').flatMap(p =>
  fs.statSync(p).isDirectory() ?
    fs.readdirSync(p).filter(f=>/^frames-.*\.log$/i.test(f)).map(f=>path.join(p,f)) : [p])
if (!files.length) throw Error('node scroll-check.cjs <directory or frames-*.log ...> [--gate]')
const pct = rows => 100*rows.reduce((s,r)=>s+r.late,0)/rows.reduce((s,r)=>s+r.frames,0)
const med = values => {
  const v=[...values].sort((a,b)=>a-b)
  return (v[Math.floor((v.length-1)/2)]+v[Math.floor(v.length/2)])/2
}
const table=[]
for (const file of files) {
  const b=fs.readFileSync(file)
  const groups = new Map()
  for(const line of b.toString(b[0]===255&&b[1]===254?'utf16le':'utf8').split(/\r?\n/)){
    if(!line.includes('hz=') || !line.includes('p95Ms=')) continue
    const r=Object.fromEntries([...line.matchAll(/(\w+)=([\d.]+)/g)].map(m=>[m[1],Number(m[2])]))
    if(!(r.frames>0 && r.hz>0 && r.fps>0 && r.late>=0 && r.late<=r.frames && r.p95Ms>=0 && r.reportsLost>=0))throw Error('Invalid sample in '+file)
    r.time=line.match(/\d\d:\d\d:\d\d/)?.[0]
    const hz=Math.round(r.hz)
    if(!groups.has(hz))groups.set(hz,[])
    groups.get(hz).push(r)
  }
  if(!groups.size)throw Error('No MuteSeeFrames samples in '+file)
  for(const [hz,rows] of groups) {
    const mid=rows.slice(2,-2)
    const valid=mid.length>=5 && !rows.some(r=>r.reportsLost)
    const rate=valid?pct(mid):NaN
    const verdict=!valid?'REPEAT':rate>=5?'FAIL':'PASS'
    if(args.includes('--gate') && verdict!=='PASS')process.exitCode=1
    table.push({scene:path.basename(file,'.log').replace('frames-',''),start:rows[0].time,hz,n:rows.length,
      'late%':+pct(rows).toFixed(2),'trimLate%':+rate.toFixed(2),
      medFPS:+med(mid.map(r=>r.fps)).toFixed(1),medP95ms:+med(mid.map(r=>r.p95Ms)).toFixed(1),
      allLate:mid.filter(r=>r.late===r.frames).length,trimN:mid.length,verdict})
  }
}
console.table(table)
}
