import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { CONTENT_BUILD, CONTENT_FIELDS, parseContentSnapshot, type ContentCard } from '../src/content-sync-model';
import { GenericContentReceiver, genericCard, presentationFromQuery } from '../src/generic-card';

const cases = readFileSync(new URL('./fixtures/universal-cases.tsv', import.meta.url), 'utf8').trim().split(/\r?\n/).map(l => l.split('\t'));
function fixture(source: string, title: string, text: string, context: string, level: number, sequence = 1) {
  const fields = Object.fromEntries(CONTENT_FIELDS.filter(f => level === 4 || level >= 2 && ['TITLE', 'BIG_TITLE'].includes(f) || level === 3 && f === 'TEXT')
    .map(f => [f, { access: ['TITLE','TEXT'].includes(f) ? 'ACCESSIBLE' : 'ABSENT', values: f === 'TITLE' ? [title] : f === 'TEXT' ? [text] : [], truncated: false }]));
  return JSON.stringify({ build: CONTENT_BUILD, session: 'a'.repeat(32), sequence, cards: [{
    app:'app-1', source, id:'n-001', version:sequence, kind:sequence === 1 ? 'created' : 'updated', receivedMs:1000, level, fields,
    ...(level > 1 ? { context, state:'UNKNOWN', confidence:'NONE', reason:'UNKNOWN', structured:{} } : {}),
    ...(level === 4 ? { technical:{ category:null, channel:null, importance:null, ongoing:null, chronometer:null, countdown:null, referenceOffsetMs:null, remainingAtReceiptMs:null, timeoutMs:null, flags:null, postedAgeMs:null, actions:[], actionsTruncated:false }} : {})
  }] });
}
for (const [source,title,text,context] of cases) for (const level of [1,2,3,4]) {
  test(`${source} L${level}: one generic renderer respects fields independently of category`, async () => {
    const r = new GenericContentReceiver({density:'expanded',notices:false});
    await r.receive(fixture(source,title,text,context,level), async content => {
      assert.match(content,/GLANCENATIVE/); assert.ok(content.includes(source));
      assert.equal(content.includes(title), level >= 2); assert.equal(content.includes(text), level >= 3);
      assert.ok(content.split('\n').length <= 8); assert.match(content,/1 aviso activo/);
    });
    assert.equal(r.cardCount,1);
  });
}
test('disabled is rejected before display; malformed higher-level fields cannot leak via notice/title renderer', async () => {
  const [source,title,text,context] = cases[0];
  const raw = JSON.parse(fixture(source,title,text,context,3)); raw.cards[0].level = 0;
  assert.throws(()=>parseContentSnapshot(JSON.stringify(raw)));
  const c = JSON.parse(fixture(source,title,'BODY-CANARY',context,3)).cards[0] as ContentCard;
  c.level = 1; assert.doesNotMatch(genericCard(c,1,{density:'expanded',notices:true}),/BODY-CANARY|Mensaje de prueba/);
  c.level = 2; assert.doesNotMatch(genericCard(c,1,{density:'expanded',notices:true}),/BODY-CANARY/);
});
test('unknown and absent fields retain source/fallback without inventing title or time', async () => {
  const raw = JSON.parse(fixture('org.example.any','','','UNKNOWN',4));
  for(const f of Object.values(raw.cards[0].fields) as {access:string;values:string[]}[]) { f.access='NULL_VALUE'; f.values=[]; }
  const r=new GenericContentReceiver(); await r.receive(JSON.stringify(raw),async()=>{});
  assert.match(r.content(),/sin texto disponible/); assert.doesNotMatch(r.content(),/Publicado:|Remaining|Ejercicio:/);
});
test('notice expiry is monotonic, duplicates do not restart it, updates retain identity and removal clears', async () => {
  let now=0; const r=new GenericContentReceiver({density:'compact',notices:true},()=>now);
  const [s,t,b,c]=cases[0]; const raw=fixture(s,t,b,c,3);
  await r.receive(raw,async()=>{}); assert.match(r.content(),/Nuevo aviso/);
  now=4000; await r.receive(raw,async()=>{}); assert.equal(r.noticePending,false); assert.doesNotMatch(r.content(),/Nuevo aviso/);
  await r.receive(fixture(s,t,b,c,3,2),async()=>{}); assert.equal(r.cardCount,1); assert.match(r.content(),/Aviso actualizado/);
  await r.receive(JSON.stringify({build:CONTENT_BUILD,session:'a'.repeat(32),sequence:3,cards:[]}),async()=>{});
  assert.equal(r.cardCount,0); assert.match(r.content(),/Todo al dia/); assert.doesNotMatch(r.content(),/Mensaje de prueba/);
});
test('disconnect/revoke clears text and ACK; reconnect uses authoritative snapshot, diagnostics remain separate', async () => {
  const r=new GenericContentReceiver(); const raw=fixture(...cases[0] as [string,string,string,string],3);
  await r.receive(raw,async()=>{}); r.unavailable(); assert.equal(r.ack,undefined); assert.doesNotMatch(r.content(),/Mensaje de prueba/);
  await r.receive(raw,async()=>{}); assert.equal(r.cardCount,1);
  r.diagnostic=true; assert.match(r.content(),/EI-F8B-UNIVERSAL-01/); r.clear(); assert.equal(r.cardCount,0);
});
test('switching back from diagnostics cannot restart an old temporary notice', async () => {
  let now=0; const r=new GenericContentReceiver({density:'compact',notices:true},()=>now);
  r.diagnostic=true; await r.receive(fixture(...cases[0] as [string,string,string,string],3),async()=>{});
  now=5000; r.diagnostic=false; assert.doesNotMatch(r.content(),/Nuevo aviso/); assert.equal(r.noticePending,false);
});
test('layout bounds and controls remove embedded lines and bidi; compact/expanded are presentation only', () => {
  const c=JSON.parse(fixture('org.example.long','A'.repeat(128),'\u202e'+ 'word '.repeat(50),'GENERIC',3)).cards[0] as ContentCard;
  for(const density of ['compact','expanded'] as const) {
    const out=genericCard(c,1,{density,notices:false}); assert.ok(out.split('\n').length<=8);
    assert.ok(out.split('\n').every(l=>Array.from(l).length<=40)); assert.doesNotMatch(out,/\u202e/);
  }
  assert.deepEqual(presentationFromQuery('?density=expanded&notices=0'),{density:'expanded',notices:false});
});
