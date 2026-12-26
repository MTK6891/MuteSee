const assert = require('node:assert/strict')
const read = require('./frames.cjs')
const sample = read([
  'I MuteSeeFrames: hz=119.99 frames=120 fps=120.0 late=4 p95Ms=7.6 maxMs=14.2 reportsLost=0',
  'I MuteSeeFrames: hz=120.0 frames=60 fps=60.0 late=5 p95Ms=12.3 maxMs=36.2 reportsLost=1',
  'I MuteSeeFrames: hz=60.0 frames=60 fps=60.0 late=0 p95Ms=9.5 maxMs=11.5 reportsLost=0',
  'other',
].join('\n'))
assert.equal(sample.length,2)
assert.deepEqual(sample[0],{hz:120,windows:2,frames:180,windowFPS:90,late:9,latePercent:5,
  worstWindowP95Ms:12.3,worstFrameMs:36.2,reportsLost:1})
assert.throws(() => read('IDLE'))
const stages = read('hz=120 frames=99 fps=99 late=4 p95Ms=8.2 maxMs=12 reportsLost=0 layoutP95Ms=0.1 drawP95Ms=1.888 gpuP95Ms=-1.0')
assert.equal(stages[0].drawWorstWindowP95Ms,1.89)
assert.equal(stages[0].layoutWorstWindowP95Ms,0.1)
assert.equal(stages[0].gpuWorstWindowP95Ms,undefined)
console.log('OK')
