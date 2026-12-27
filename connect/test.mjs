import {serve} from './server.mjs';
import test from 'node:test';
import assert from 'node:assert/strict';
import {once} from 'node:events';
import {Script} from 'node:vm';

test('one-time pairing isolates the mailbox, rejects reuse, supports decline, repeat calls and expiry',async t=>{
 let time=0;
 const app=serve('test-owner',()=>time).listen(0,'127.0.0.1');
 t.after(()=>app.close());await once(app,'listening');
 const base='http://127.0.0.1:'+app.address().port;
 const post=async(op,token,id,extra={},code=200)=>{
  const response=await fetch(base+'/signal',{method:'POST',body:JSON.stringify({op,token,id,...extra})});
  assert.equal(response.status,code,op);
  return response.json();
 };
 const p=await post('create','test-owner',null,{pairing:true});
 await post('claim','invalid',p.id,{},403);
 await post('pairStatus',p.guest,p.id,{},409);
 assert.deepEqual(await post('pairStatus',p.owner,p.id),{});
 const {mailbox}=await post('claim',p.guest,p.id);
 assert.match(mailbox,/^[a-f0-9]{48}$/);
 await post('claim',p.guest,p.id,{},409);
 await post('send',p.guest,p.id,{sdp:'v=0 test'},409);
 assert.deepEqual(await post('pairStatus',p.owner,p.id),{mailbox});
 await post('close',p.owner,p.id);
 const call=()=>post('create','test-owner',null,{contact:mailbox});
 const first=await call();
 const inbox=()=>post('inbox',mailbox);
 assert.deepEqual(await post('inbox',p.guest),{});
 assert.deepEqual(await inbox(),{id:first.id,guest:first.guest});
 await post('decline',first.guest,first.id);
 assert.deepEqual(await inbox(),{});
 assert.deepEqual(await post('poll',first.owner,first.id),{declined:true});
 const second=await call();
 assert.notEqual(first.guest,second.guest);
 await post('send',second.guest,second.id,{sdp:'v=0 hello'});
 assert.deepEqual(await inbox(),{});
 assert.deepEqual(await post('poll',second.owner,second.id),{sdp:'v=0 hello'});
 await post('close',second.owner,second.id);
 await call();time=120001;assert.deepEqual(await inbox(),{});
 const stale=await post('create','test-owner',null,{pairing:true});
 time+=600001;await post('claim',stale.guest,stale.id,{},410);
});

test('guest page and invite exchange',async t=>{
 let time=0;
 const app=serve('testing',()=>time).listen(0,'127.0.0.1');
 t.after(()=>app.close());
 await once(app,'listening');
 const base='http://127.0.0.1:'+app.address().port;
 const page=await (await fetch(base)).text();
 const js=page.split('<script>')[1].split('</script>')[0];
 new Script(js);
 const ctx={document:{createElement:tag=>({tag})}};
 new Script(js.slice(js.indexOf('const dictionary='),js.indexOf('function put('))).runInNewContext(ctx);
 const marks=[];
 ctx.highlight({append:x=>{if(x.tag==='mark')marks.push(x.textContent)}},'Paratha, पराठा, bika ambon Binjai parathasomething');
 assert.deepEqual(marks,['Paratha','पराठा','bika ambon','Binjai']);
 assert.equal((await fetch(base+'/server.mjs')).status,404);
 const post=(op,token,id,sdp)=>fetch(base+'/signal',{method:'POST',body:JSON.stringify({op,token,id,sdp})});
 assert.equal((await post('create','wrong')).status,403);
 const createId='a'.repeat(32);
 const createOnce=()=>fetch(base+'/signal',{method:'POST',body:JSON.stringify({op:'create',token:'testing',requestId:createId})}).then(r=>r.json());
 const first=await createOnce(),again=await createOnce();
 assert.deepEqual(again,first);
 assert.equal((await fetch(base+'/signal',{method:'POST',body:JSON.stringify({op:'create',token:'testing',requestId:'invalid'})})).status,400);
 const {id,owner,guest}=await (await post('create','testing')).json();
 assert.notEqual(guest,owner);
 assert.equal((await post('poll','wrong',id)).status,403);
 assert.equal((await post('send',guest,id,'v=0 offer')).status,200);
 assert.equal((await post('send',guest,id,'v=0 duplicate')).status,409);
 assert.equal((await (await post('poll',owner,id)).json()).sdp,'v=0 offer');
 assert.equal((await post('send',owner,id,'v=0 answer')).status,200);
 assert.equal((await (await post('poll',guest,id)).json()).sdp,'v=0 answer');
 assert.notEqual((await post('close',guest,id)).status,200);
 time=600001;
 assert.equal((await post('poll',owner,id)).status,410);
});

import {readFileSync} from 'node:fs';
const script=readFileSync('app/src/main/assets/connect.html','utf8').split('<script>')[1].split('</script>')[0];
test('history bounds, timestamps, punctuation and safe rendering',()=>{
 const entries=[];
 const box={scrollTop:0,scrollHeight:20,clientHeight:20,append(x){entries.push(x)},get childElementCount(){return entries.length},get firstElementChild(){return {remove(){entries.shift()}}}};
 const ctx={$:()=>box,document:{createElement(){return {children:[],append(...items){this.children.push(...items)}}}}};
 new Script(script.slice(script.indexOf('const dictionary='),script.indexOf('function emit('))).runInNewContext(ctx);
 for(let i=0;i<105;i++)ctx.put('chat','<b>'+i,'You');
 assert.equal(entries.length,100);
 assert.match(entries[0].children[1].textContent,/\d.*You/);
 assert.equal(entries[0].children[0].textContent,'<b>5');
 assert.equal(entries[0].className,'bubble in');
 ctx.put('chat','reply','You','',true);
 assert.equal(entries.at(-1).className,'bubble out');
 assert.equal(ctx.sentence('नमस्ते'),'नमस्ते।');
 assert.equal(ctx.sentence('Apa kabar?'),'Apa kabar?');
 assert.equal(ctx.sentence('Sudah'),'Sudah.');
});
test('flip request alone never changes camera',()=>{
 let flips=0;const control={};
 const ctx={disconnectedVoice(){},show:()=>{},$:()=>control,host:false,local:(a,b)=>b,lastRequest:0,replaceCamera:()=>flips++};
 new Script(script.slice(script.indexOf('function data('),script.indexOf("$('send').onsubmit"))).runInNewContext(ctx);
 const c={};ctx.data(c);c.onmessage({data:'{"type":"flip"}'});
 assert.equal(flips,0);
});
import {createContext} from 'node:vm';
function callSide(isHost,options={}){
 const elements=new Map(),spoken=[],changes=[],sent=[],microphone={enabled:true,kind:'audio'};
 function element(){
  const classes=new Set();
  return {textContent:'',checked:false,value:'',dataset:{},classList:{toggle(name,on){if(on)classes.add(name);else classes.delete(name)},contains(name){return classes.has(name)}},setAttribute(k,v){this[k]=v},
    children:[],append(...items){this.children.push(...items)},scrollTop:0,scrollHeight:10,clientHeight:10,
    get childElementCount(){return this.children.length},get firstElementChild(){return this.children[0]},
    hidden:false,style:{setProperty(k,v){this[k]=v}},focus(){this.focused=true},blur(){this.focused=false},
    before(){},replaceWith(){},setPointerCapture(){},getBoundingClientRect(){return {width:360,height:740,top:0,left:0}},
    remove(){},click(){this.onclick({stopPropagation(){}})}};
 }
 const get=id=>{if(!elements.has(id))elements.set(id,element());return elements.get(id)};
 get('language').value=isHost?'HINDI':'INDONESIAN';
 get('voicePanel').hidden=get('sheet').hidden=true;
 const ctx=createContext({document:{getElementById:get,body:element(),documentElement:element(),createElement:element,addEventListener(){}},
  location:{origin:'https://test.invalid',hash:'#'+'a'.repeat(48)+'.'+'b'.repeat(48)},
  setTimeout:()=>1,clearTimeout(){},addEventListener(){},
  SpeechSynthesisUtterance:class {constructor(text){this.text=text}},
  speechSynthesis:{getVoices:()=>[{lang:'id-ID',name:'Indonesian voice',voiceURI:'id-voice',localService:true}],speak:u=>spoken.push(u),cancel(){},resume(){}},
  media:{getAudioTracks:()=>[microphone],getTracks:()=>[microphone]},
  ac:{createMediaStreamSource:()=>({connect(){},disconnect(){}}),createScriptProcessor:()=>({connect(){},disconnect(){}})},
  wire:{readyState:'open',send:s=>sent.push(JSON.parse(s))}});
 ctx.window=ctx;
 Object.assign(ctx,options);
 if(isHost)ctx.DengarCall={mode(){},hush(){},expand:x=>changes.push(x),say:(id,lang,text,rate,voice)=>spoken.push({id,lang,text,rate,voice})};
 get('remote').srcObject=ctx.media;
 new Script(script).runInContext(ctx);
 if(options.lobby)return {ctx,get};
 new Script('stream=media; audio=ac; data(wire); wire.onopen()').runInContext(ctx);
 return {ctx,get,spoken,changes,sent,microphone,send:m=>ctx.wire.onmessage({data:JSON.stringify(m)})};
}
test('paired guest accepts once, reopens the bookmark, sees the next call and can decline without capture',async()=>{
 const key='d'.repeat(48),profile=new Map(),ops=[];
 let ringing=false;
 const options={lobby:true,location:{origin:'https://test.invalid',hash:'#pair.'+'a'.repeat(48)+'.'+'b'.repeat(48)},
  history:{replaceState(a,b,path){assert.equal(path,'/');options.location.hash=''}},
  localStorage:{getItem:k=>profile.get(k),setItem:(k,v)=>profile.set(k,v)},
  AbortSignal:{timeout:()=>null},fetch:async(url,request)=>{
   const obj=JSON.parse(request.body);ops.push(obj);
   const result=obj.op==='claim'?{mailbox:key}:obj.op==='inbox'&&ringing?{id:'e'.repeat(48),guest:'f'.repeat(48)}:{};
   return {ok:true,headers:{get:()=> 'application/json'},json:async()=>result};
  }};
 const first=callSide(false,options);
 assert.equal(first.get('answer').textContent,'Pasangkan');
 await first.get('answer').onclick();
 assert.equal(first.get('person').textContent,'DDDDDD');
 assert.equal(profile.get('dengar-contact'),key);
 ringing=true;
 const second=callSide(false,options);
 await new Promise(resolve=>setImmediate(resolve));
 assert.equal(ops.at(-1).token,key);
 assert.equal(second.get('decline').hidden,false);
 assert.equal(second.get('preview').hidden,true);
 await second.get('decline').onclick();
 assert.equal(ops.at(-1).op,'decline');
 assert.equal(ops.at(-1).token,'f'.repeat(48));
});
function pair(){
 const host=callSide(true),guest=callSide(false);
 function flush(){
  let count=0;
  while(host.sent.length||guest.sent.length){
   if(++count>30)throw Error('message loop');
   if(host.sent.length)guest.send(host.sent.shift());
   if(guest.sent.length)host.send(guest.sent.shift());
  }
 }
 flush();
 const approve=side=>{side.get('voiceButton').click();flush()};
 return {host,guest,approve,flush};
}
test('voice and more open inside full screen and preserve consent on both sides',()=>{
 const {host,guest,flush}=pair();
 for(const side of [host,guest]){
  side.ctx.fullView(true);
  side.get('wideVoice').click();
  assert.equal(side.get('sheet').hidden,false);
  assert.equal(side.get('voiceButton')['aria-pressed'],'false');
  side.get('voiceButton').click();flush();
  side.ctx.dismissWide();
  side.get('more').click();
  assert.ok(side.get('sheetContent').children.includes(side.get('translationSettings')));
  side.get('sheetClose').click();
  assert.equal(side.get('sheet').hidden,true);
  assert.ok(side.ctx.document.body.classList.contains('wide'));
 }
 for(const side of [host,guest])assert.ok(side.get('wideVoice').classList.contains('live'));
});
test('full-screen chat shares history, tracks unread messages and keeps captions active',()=>{
 const {host,guest,flush}=pair();
 for(const side of [host,guest])side.ctx.fullView(true);
 for(const [a,b] of [[host,guest],[guest,host]]){
  a.get('wideChat').click();
  assert.ok(a.get('message').focused);
  a.get('message').value='Halo';
  a.get('send').onsubmit({preventDefault(){}});flush();
  assert.equal(b.get('chat').children.at(-1).children[0].textContent,'Halo');
  assert.match(b.get('wideChat').textContent,/1/);
  a.ctx.subtitle('Hello','','Final',true);
  a.get('closeChat').click();
  assert.equal(a.get('messages').hidden,true);
  assert.equal(a.get('subtitles').childElementCount,1);
  assert.ok(a.ctx.document.body.classList.contains('wide'));
 }
 assert.equal(host.get('chat').childElementCount,2);
});
test('caption toggle, local size and safe reaction bursts on both devices',()=>{
 const {host,guest,flush}=pair();
 for(const side of [host,guest]){
  side.ctx.fullView(true);
  const tap=()=>side.get('stage').onclick({target:side.get('remote')});
  tap();assert.equal(side.get('captionLayer').hidden,true);
  side.ctx.subtitle('Halo','','Final',true);tap();
  assert.equal(side.get('captionLayer').hidden,false);
  assert.equal(side.get('subtitles').childElementCount,1);
  assert.equal(side.get('reactions').hidden,false);
  side.get('reactions').children[0].click();flush();
  assert.equal(side.get('reactions').hidden,false);
 }
 host.get('captionSize').value='19';host.get('captionSize').oninput();
 assert.equal(host.get('subtitles').style['--caption-size'],'19px');
 assert.equal(guest.get('subtitles').style['--caption-size'],undefined);
 for(const side of [host,guest]){
  side.send({type:'reaction',emoji:'<img>'});
  side.send({type:'reaction',emoji:'😂'});
  assert.equal(side.get('bursts').childElementCount,10);
  assert.equal(side.get('bursts').children[0].textContent,'❤️');
  assert.equal(side.spoken.length,0);
 }
});
test('tile swaps locally and dragging snaps to every corner without changing video source',()=>{
 const {host}=pair();host.ctx.fullView(true);
 host.get('self').click();
 const mini=host.get('remote'),stage=host.get('stage');
 for(const x of [12,330])for(const y of [16,710]){
  const p={pointerId:1,clientX:x,clientY:y};
  mini.onpointerdown({pointerId:1,clientX:180,clientY:300});
  mini.onpointermove(p);mini.onpointerup(p);mini.click();
  assert.equal(stage.classList.contains('left'),x<180);
  assert.equal(stage.classList.contains('low'),y>370);
  assert.ok(mini.classList.contains('tile'));
  assert.equal(mini.srcObject,host.ctx.media);
 }
 host.ctx.fullView(false);assert.ok(!mini.classList.contains('tile'));
});
test('both choose voice, only settled captions play in sequence and exit requires agreement',()=>{
 const {host,guest,approve,flush}=pair();
 host.ctx.caption(false,'Live','before','','1');
 assert.equal(host.spoken.length,0);
 approve(host);
 host.ctx.caption(false,'Live','waiting','','2');
 assert.equal(host.spoken.length,0);
 assert.equal(guest.get('remote').muted,false);
 approve(guest);
 for(const side of [host,guest])assert.equal(side.get('remote').muted,true);
 host.ctx.caption(false,'Live','draft','','');
 host.ctx.caption(true,'Live','draf','','');flush();
 for(const side of [host,guest])assert.equal(side.spoken.length,0);
 host.ctx.caption(false,'Live','नमस्ते','namaste','3');
 host.ctx.caption(false,'Live','कैसे हो','kaise ho','4');
 host.ctx.caption(true,'Live','Selamat pagi','','5');flush();
 assert.equal(host.spoken.length,1);assert.equal(host.spoken[0].lang,'hi-IN');
 assert.equal(guest.spoken.length,1);assert.equal(guest.spoken[0].lang,'id-ID');
 assert.equal(guest.spoken[0].text,'Selamat pagi.');
 assert.equal(guest.microphone.enabled,false);
 host.ctx.voiceDone(host.spoken[0].id,true);
 assert.equal(host.spoken[1].text,'कैसे हो।');
 approve(guest);
 assert.equal(host.get('remote').muted,true);
 assert.equal(guest.get('remote').muted,true);
 approve(host);
 for(const side of [host,guest])assert.equal(side.get('remote').muted,false);
});
test('guest initiates, synthesis fails and no original playback is restored',()=>{
 const {host,guest,approve,flush}=pair();
 approve(guest);approve(host);
 host.ctx.caption(true,'Live','Tes','','1');flush();
 guest.spoken[0].onerror();flush();
 assert.match(guest.get('voiceProblem').textContent,/Suara/);
 host.ctx.voicePacket({type:'voice',on:true});
 host.ctx.caption(false,'Live','[Translation unavailable]','','?2');
 assert.equal(host.spoken.length,0);
 for(const side of [host,guest]){
  side.ctx.wire.onclose();assert.equal(side.get('remote').muted,true);
 }
});
test('failed playback can be retried in order without discarding queued captions',()=>{
 const {host,guest,approve,flush}=pair();
 approve(guest);approve(host);
 host.ctx.caption(false,'Live','पहला वाक्य','pehla vakya','first');
 host.ctx.caption(false,'Live','दूसरा वाक्य','doosra vakya','second');
 assert.equal(host.spoken.length,1);
 const first=host.spoken[0];
 host.ctx.voiceDone(first.id,false);flush();
 assert.equal(host.get('retryVoice').hidden,false);
 assert.equal(guest.get('retryVoice').hidden,true);
 host.get('retryVoice').click();flush();
 assert.equal(host.spoken.length,2);
 assert.equal(host.spoken[1].text,first.text);
 host.ctx.voiceDone(host.spoken[1].id,true);
 assert.equal(host.spoken.length,3);
 assert.match(host.spoken[2].text,/दूसरा/);
});
test('partner voice request highlights both normal and full-screen controls until accepted',()=>{
 const {host,guest,flush}=pair();
 guest.get('voiceButton').click();flush();
 assert.equal(host.get('voiceButton').classList.contains('request-pending'),true);
 assert.equal(host.get('wideVoice').classList.contains('request-pending'),true);
 assert.equal(host.get('voiceButton')['aria-pressed'],'false');
 assert.match(host.get('wideVoice')['aria-label'],/Tap to review/);
 host.get('voiceButton').click();flush();
 assert.equal(host.get('voiceButton').classList.contains('request-pending'),false);
 assert.equal(host.get('wideVoice').classList.contains('request-pending'),false);
 assert.equal(host.get('voiceButton')['aria-pressed'],'true');
});
test('full screen keeps captions and does not change voice consent',()=>{
 const side=callSide(true);
 side.get('expand').click();
 assert.equal(side.changes.at(-1),true);
 side.ctx.caption(false,'Live','नमस्ते','namaste','1');
 assert.equal(side.get('subtitles').childElementCount,1);
 assert.equal(side.get('voiceButton')['aria-pressed'],'false');
 side.get('expand').click();
 assert.equal(side.changes.at(-1),false);
});
test('auto echo guard respects manual microphone mute after playback',()=>{
 const {host,guest,approve}=pair();
 approve(host);approve(guest);
 host.get('mic').click();
 host.ctx.caption(false,'Live','पहला','','1');
 host.ctx.voiceDone(host.spoken[0].id,false);
 assert.equal(host.microphone.enabled,false);
 assert.equal(host.get('remote').muted,true);
});
test('each participant can check their own speech without replaying review captions',()=>{
 const {host,guest,approve,flush}=pair();
 approve(host);approve(guest);
 host.ctx.caption(true,'Live','Aku mau air','mujhe paani chahiye','1');
 flush();
 const mine=host.get('history').children.at(-1);
 assert.equal(mine.className,'bubble out');
 assert.notEqual(mine.children[0].className,'guestSpeech');
 assert.notEqual(guest.get('history').children.at(-1).children[0].className,'guestSpeech');
 assert.equal(mine.children[0].textContent,'mujhe paani chahiye.');
 assert.equal(mine.children[1].textContent,'Aku mau air.');
 assert.equal(guest.spoken.length,1);
 host.ctx.reviewOwn('Saya mau air','mujhe paani chahiye',true);
 flush();
 const hers=guest.get('history').children.at(-1);
 assert.equal(hers.className,'bubble out');
 assert.equal(hers.children[0].className,'guestSpeech');
 assert.equal(hers.children[0].textContent,'Saya mau air');
 assert.equal(hers.children[1].textContent,'mujhe paani chahiye');
 assert.match(hers.children[2].textContent,/Periksa/);
 assert.equal(guest.get('subtitles').children.at(-1).children[2].textContent,'mujhe paani chahiye');
 assert.equal(guest.spoken.length,1);
 assert.equal(host.spoken.length,0);
 approve(host);approve(guest);
 guest.get('language').value='OFF';guest.get('language').onchange();flush();
 host.ctx.reviewOwn('Tes','test',false);flush();
 assert.equal(guest.get('history').children.at(-1),hers);
 host.ctx.caption(false,'Live','पानी','paani','2');
 assert.equal(host.get('history').children.at(-1).children[0].className,'guestSpeech');
});
test('guest gets Indonesian first and English under the matching caption, without extra voice',()=>{
 const {host,guest,approve,flush}=pair();
 approve(host);approve(guest);
 host.ctx.caption(true,'Live','Aku ingin minum air','mujhe paani pina hai','a');
 host.ctx.caption(true,'Live','Terima kasih','dhanyavaad','b');
 flush();
 host.ctx.secondary('b','Thank you');host.ctx.secondary('a','I want to drink water');flush();
 const [first,second]=guest.get('history').children;
 assert.equal(first.children[0].textContent,'Aku ingin minum air.');
 assert.equal(first.secondary.textContent,'I want to drink water.');
 assert.equal(second.secondary.textContent,'Thank you.');
 assert.equal(guest.get('subtitles').children[0].secondary.textContent,first.secondary.textContent);
 assert.deepEqual(guest.spoken.map(u=>u.text),['Aku ingin minum air.']);
 guest.spoken[0].onend();
 assert.equal(guest.spoken[1].text,'Terima kasih.');
});
test('reading older translations, jumping back, and tab notifications',()=>{
 const {guest}=pair(),box=guest.get('history'),jump=guest.get('historyJump');
 Object.assign(box,{scrollHeight:500,clientHeight:100,scrollTop:50});
 box.onscroll();
 const receive=id=>guest.send({type:'caption',text:'Halo',id,final:true});
 guest.send({type:'caption',text:'Ha',final:false});
 receive('one');
 guest.send({type:'english',id:'one',text:'Hello'});
 receive('two');
 assert.equal(box.scrollTop,50);
 assert.match(jump.textContent,/2 terjemahan baru/);
 jump.click();
 assert.equal(box.scrollTop,500);
 assert.equal(jump.hidden,true);
 box.scrollHeight=600;
 receive('three');
 assert.equal(box.scrollTop,600);
 guest.ctx.panel(true);
 receive('four');
 assert.equal(guest.get('cc').dataset.new,'1');
 guest.ctx.panel(false);
 assert.equal(guest.get('cc').dataset.new,undefined);
 assert.equal(jump.hidden,true);
});
test('full screen counts completed captions only and clears on manual scroll',()=>{
 const {host}=pair(),box=host.get('subtitles'),jump=host.get('subtitlesJump');
 host.ctx.fullView(true);
 Object.assign(box,{scrollHeight:500,clientHeight:100,scrollTop:60});
 host.ctx.subtitle('draft','','Draft',false);
 assert.match(jump.textContent,/Latest/);
 host.ctx.subtitle('Hello','','Final',true);
 assert.match(jump.textContent,/1 new translation$/);
 assert.equal(box.scrollTop,60);
 box.scrollTop=400;box.onscroll();
 assert.equal(jump.hidden,true);
});
test('each person starts their own single speaking turn',()=>{
 const {host,guest,flush}=pair();
 const modes=[];
 host.ctx.DengarCall.mode=(send,mode)=>modes.push([send,mode]);
 host.get('reply').checked=true;
 host.get('reply').onchange();
 host.get('speakButton').click();
 assert.deepEqual(modes.at(-1),[true,'INDONESIAN']);
 assert.equal(host.get('speakButton').disabled,true);
 host.ctx.speakState(true,'Ready');
 assert.equal(host.get('speakButton').disabled,false);
 guest.get('speakButton').click();
 flush();
 assert.deepEqual(modes.at(-1),[false,'HINDI']);
 assert.equal(guest.get('speakButton').disabled,true);
 host.ctx.speakState(false,'Ready');
 flush();
 assert.equal(guest.get('speakButton').disabled,false);
});
test('guest changes interface language without changing messages or call state',()=>{
 const {guest}=pair();
 const history=guest.get('history');
 guest.send({type:'review',text:'Saya mau air',roman:'mujhe paani chahiye',uncertain:false});
 const original=history.children[0].children[0].textContent;
 const before=guest.sent.length;
 guest.get('uiLanguage').click();
 assert.equal(guest.get('cc').textContent,'Captions');
 assert.equal(guest.get('speakButton').textContent,'🎙 Speak');
 assert.equal(guest.get('message').placeholder,'Type a message');
 assert.equal(guest.ctx.document.documentElement.lang,'en');
 assert.equal(history.children[0].children[0].textContent,original);
 assert.equal(guest.sent.length,before);
 guest.get('uiLanguage').click();
 assert.equal(guest.get('cc').textContent,'Terjemahan');
 assert.equal(guest.get('speakButton').textContent,'🎙 Bicara');
 assert.equal(guest.ctx.document.documentElement.lang,'id');
 assert.equal(history.children[0].children[0].textContent,original);
});
test('waking server retries invitation with the same request identifier',async()=>{
 const bodies=[];
 const ctx={
  crypto:{getRandomValues:a=>{a.fill(7);return a}},
  Uint8Array,Array,JSON,AbortSignal:{timeout:()=>null},
  base:'https://example.onrender.com',room:undefined,token:'private',
  local:(en)=>en,
  fetch:async(url,request)=>{
   bodies.push(JSON.parse(request.body));
   if(bodies.length===1)return {ok:false,status:503};
   return {ok:true,headers:{get:()=> 'application/json'},json:async()=>({id:'ready'})};
  }
 };
 new Script(script.slice(script.indexOf('async function signal('),script.indexOf("$('create').onclick"))).runInNewContext(ctx);
 assert.equal((await ctx.signal('create')).id,'ready');
 assert.equal(bodies.length,2);
 assert.equal(bodies[0].requestId,bodies[1].requestId);
 assert.match(bodies[0].requestId,/^[a-f0-9]{32}$/);
});
test('Render startup accepts environment key and binds the assigned port',async t=>{
 const {spawn}=await import('node:child_process');
 const {createServer}=await import('node:net');
 const probe=createServer().listen(0,'127.0.0.1');
 await once(probe,'listening');
 const port=probe.address().port;
 await new Promise(resolve=>probe.close(resolve));
 const child=spawn(process.execPath,['connect/server.mjs','--render'],{env:{...process.env,PORT:String(port),DENGAR_SETUP_KEY:'a'.repeat(48)},stdio:['ignore','pipe','pipe']});
 t.after(()=>child.kill());
 await Promise.race([once(child.stdout,'data'),new Promise((_,reject)=>setTimeout(()=>reject(Error('Server did not start')),5000))]);
 const base='http://127.0.0.1:'+port;
 const page=await fetch(base);
 assert.equal(page.status,200);
 const response=await fetch(base+'/signal',{method:'POST',body:JSON.stringify({op:'create',token:'a'.repeat(48)})});
 assert.equal(response.status,200);
});
test('voice panels set independent playback rates and explicit voices',()=>{
 const {host,guest,approve,flush}=pair();
 host.ctx.DengarCall.voices=code=>host.ctx.receiveVoices(code,[{id:'hi-one',name:'Hindi voice',network:false}]);
 host.get('voiceSettings').click();
 host.get('voiceSpeed').value='0.75';host.get('voiceSpeed').oninput();
 host.get('voiceChoice').value='hi-one';host.get('voiceChoice').onchange();
 guest.get('voiceSettings').click();
 guest.get('voiceSpeed').value='1.25';guest.get('voiceSpeed').oninput();
 guest.get('voiceChoice').value='id-voice';guest.get('voiceChoice').onchange();
 approve(host);approve(guest);
 host.ctx.caption(false,'Live','नमस्ते','namaste','new-1');
 host.ctx.caption(true,'Live','Terima kasih','shukriya','new-2');flush();
 assert.equal(host.spoken[0].rate,0.75);
 assert.equal(host.spoken[0].voice,'hi-one');
 assert.equal(guest.spoken[0].rate,1.25);
 assert.equal(guest.spoken[0].voice.name,'Indonesian voice');
 assert.equal(host.get('voicePanel').hidden,false);
 host.get('voicePanelClose').click();
 assert.equal(host.get('voicePanel').hidden,true);
});
test('each side can replay an individual translated message without live voice',()=>{
 const {host,guest,flush}=pair();
 host.get('reply').checked=true;host.get('reply').onchange();flush();
 host.ctx.caption(true,'Live','Saya ingin air','mujhe paani chahiye','host-1');flush();
 const hostSent=host.get('history').children.at(-1);
 const guestReceived=guest.get('history').children.at(-1);
 hostSent.children.find(x=>x.className==='replay').click();
 assert.equal(host.spoken.at(-1).lang,'id-ID');
 assert.equal(host.spoken.at(-1).text,'Saya ingin air.');
 guestReceived.children.find(x=>x.className==='replay').click();
 assert.equal(guest.spoken.at(-1).lang,'id-ID');
 assert.equal(guest.spoken.at(-1).text,'Saya ingin air.');
 host.ctx.voiceDone(host.spoken.at(-1).id,true);
 guest.spoken.at(-1).onend();
 host.ctx.caption(false,'Live','मुझे पानी चाहिए','mujhe paani chahiye','guest-1');
 host.ctx.reviewOwn('Saya ingin air','mujhe paani chahiye',false,'मुझे पानी चाहिए');flush();
 host.get('history').children.at(-1).children.find(x=>x.className==='replay').click();
 guest.get('history').children.at(-1).children.find(x=>x.className==='replay').click();
 assert.equal(host.spoken.at(-1).lang,'hi-IN');
 assert.equal(guest.spoken.at(-1).lang,'hi-IN');
 assert.equal(guest.spoken.at(-1).text,'मुझे पानी चाहिए।');
});
test('Urdu captions receive Hinglish for the matching finalized row',()=>{
 const {host}=pair();
 host.get('language').value='URDU';
 host.ctx.caption(false,'Live','مجھے پانی چاہیے','','u1');
 host.ctx.caption(false,'Live','شکریہ','','u2');
 host.ctx.reviewHinglish('u2','dhanyavaad');
 host.ctx.reviewHinglish('u1','mujhe paani chahiye');
 const [first,second]=host.get('history').children;
 assert.equal(first.reviewLine.textContent,'mujhe paani chahiye.');
 assert.equal(second.reviewLine.textContent,'dhanyavaad.');
 assert.equal(host.get('subtitles').children[0].reviewLine.textContent,'mujhe paani chahiye.');
});
