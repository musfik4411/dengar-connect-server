// The app authenticates over HTTPS. A short-lived one-use ticket binds a
// WebSocket to one member of one approved call. Never put keys in the WebView.
import {randomBytes} from 'node:crypto';
import WS from './vendor/ws/index.js';
import {setup} from './india-live.mjs';

const google='wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent';
const token=n=>randomBytes(n).toString('hex');
const reject=(code,reason)=>{throw Object.assign(Error(reason),{code,reason})};
const frameBytes=6400;

// Use the same tested WebSocket library on both legs. Protocol ping/pong
// distinguishes a dead uplink from a silent interpreter without synthetic PCM.
export function createDuplex({server,env,now=Date.now,allowed,Socket=WS}){
 const enabled=!!env.GEMINI_API_KEY&&typeof Socket==='function';
 const tickets=new Map(),issued=new Map(),rooms=new Map(),clients=new Set();
 const wss=new WS.WebSocketServer({noServer:true,clientTracking:false,perMessageDeflate:false,maxPayload:frameBytes});
 function issue(me,b){
  if(!/^(IN|ID)[1-4]$/.test(me)||b?.side!==me.slice(0,2)||b.audioConsent!==true||
     typeof b.callId!=='string'||!/^[0-9a-f]{36}$/.test(b.callId)||!allowed(me,b.callId))reject(403,'no live consent');
  if(!enabled)reject(503,'live unavailable');
  const recent=(issued.get(me)||[]).filter(t=>t>now()-60000);
  if(recent.length>=20)reject(429,'member limit');
  recent.push(now());issued.set(me,recent);
  // At most one unused ticket per member. A reconnect supersedes its pending attempt.
  for(const [key,t] of tickets)if(t.me===me)tickets.delete(key);
  const ticket=token(32);
  tickets.set(ticket,{me,call:b.callId,expires:now()+30000});
  return {ticket};
 }
 function send(c,data){
  if(!clients.has(c)||c.ws.readyState!==1)return false;
  // Break a badly stalled link instead of playing seconds of obsolete speech.
  if(c.ws.bufferedAmount>96000){remove(c);return false}
  try{c.ws.send(Buffer.isBuffer(data)?data:JSON.stringify(data));return true}
  catch{remove(c);return false}
 }
 function state(c,value,reason){
  if(c.status===value)return;
  c.status=value;
  send(c,{type:'state',state:value,reason});
 }
 function remove(c){
  if(!clients.delete(c))return;
  c.ws.terminate();
  const room=rooms.get(c.call);
  if(room?.get(c.side)!==c)return;
  room.delete(c.side);
  c.lane?.stop();c.lane=null;
  if(!room.size)rooms.delete(c.call);
  for(const peer of room.values()){
   peer.lane?.stop();peer.lane=null;
   state(peer,'waiting');
  }
 }
 function join(c,key){
  const t=tickets.get(key);
  tickets.delete(key);
  if(!t||t.expires<=now()||!allowed(t.me,t.call))return remove(c);
  const side=t.me.slice(0,2);
  const previous=rooms.get(t.call)?.get(side);
  if(previous)remove(previous);
  const room=rooms.get(t.call)||new Map();
  c.me=t.me;c.side=side;c.call=t.call;
  rooms.set(c.call,room);room.set(side,c);
  const peer=room.get(side==='IN'?'ID':'IN');
  if(!peer)return state(c,'waiting');
  if(!allowed(peer.me,peer.call))return remove(peer);
  for(const [a,b] of [[c,peer],[peer,c]]){
   a.lane=direction({Socket,now,key:env.GEMINI_API_KEY,side:a.side,
    valid:()=>clients.has(a)&&clients.has(b)&&allowed(a.me,a.call)&&allowed(b.me,b.call),
    state:(value,reason)=>state(a,value,reason),usage:delta=>send(a,{type:'usage',...delta}),
    metric:(kind,ms=0)=>send(a,{type:'metric',kind,ms}),
    interrupted:()=>send(b,{type:'interrupted'}),
    caption:data=>{if(send(a,data))send(b,data)},play:data=>send(b,data)});
  }
  state(c,'ready');
  if(peer.lane)state(peer,'ready');
 }
 function read(c,data,binary){
  if(!clients.has(c))return;
  const t=now(),elapsed=Math.max(0,t-c.at);
  c.at=t;
  // Permit short microphone pre-roll and ordinary network jitter, never an
  // unlimited stream faster than real time. 16 kHz mono PCM16 = 32 kB/s.
  c.messages=Math.min(60,c.messages+elapsed*.03)-1;
  c.bytes=Math.min(64000,c.bytes+elapsed*33)-(binary?data.length:0);
  if(c.messages<0||c.bytes<0||(!binary&&data.length>256))return remove(c);
  if(binary){
   if(!c.me||!data.length||data.length%2||data.length>frameBytes)return remove(c);
   c.lane?.input(data);return;
  }
  const b=JSON.parse(data.toString());
  if(!c.me)return join(c,b?.ticket);
  if(b?.type==='ping')send(c,{type:'pong'});
  else if(b?.type==='flush')c.lane?.input(null);
  else remove(c);
 }
 server.on('upgrade',(req,socket,head)=>{
  if(!enabled||req.url!=='/live/duplex'||clients.size>=24)return socket.destroy();
  wss.handleUpgrade(req,socket,head,ws=>{
   const c={ws,at:now(),opened:now(),ping:now(),pong:now(),bytes:64000,messages:60};
   clients.add(c);
   ws.on('error',()=>remove(c));
   ws.on('close',()=>remove(c));
   ws.on('pong',()=>{c.pong=now()});
   ws.on('message',(data,binary)=>{try{read(c,data,binary)}catch{remove(c)}});
  });
 });
 const monitor=setInterval(()=>{
  const t=now();
  for(const [key,item] of tickets)if(item.expires<=t)tickets.delete(key);
  for(const c of clients){
   if(!c.me){if(t-c.opened>5000)remove(c);continue}
   if(!allowed(c.me,c.call)||t-c.pong>26000){remove(c);continue}
   if(t-c.ping>8000){c.ping=t;try{c.ws.ping()}catch{remove(c);continue}}
   c.lane?.tick(t);
  }
 },250);
 monitor.unref();
 server.on('close',()=>{clearInterval(monitor);for(const c of clients)remove(c);tickets.clear();wss.close()});
 return {enabled,issue};
}

// Independent upstream directions allow overlapping speech. No completed
// utterance is buffered or retransmitted. The only queue is for socket setup.
function direction({Socket,now,key,side,valid,state,usage,caption,play,metric,interrupted}){
 let ws,ready=false,closed=false,blocked=0,failures=0,opened,lastInput,rotate=0;
 let heard=0,probe=null,unanswered=0;
 let pending=[],size=0,active=false,line=null,tail=0,lead=Buffer.alloc(0);
 let inputBytes=0,outputBytes=0,turns=0,lastReport=now();
 function report(){
  const inputMs=Math.floor(inputBytes/32),outputMs=Math.floor(outputBytes/48);
  if(!inputMs&&!outputMs&&!turns)return;
  const delta={inputMs,outputMs,turns};
  inputBytes-=inputMs*32;outputBytes-=outputMs*48;turns=0;lastReport=now();
  usage(delta);
 }
 function publish(final){
  if(!line||closed||!valid())return;
  const {id,src,text,ms}=line;
  if(final){
   line=null;
   if(!text.trim())return;
   turns++;
  }
  if(src.trim()||text.trim())caption({type:'caption',speaker:side,id,src:src.trim(),text:text.trim(),ms:ms??0,final});
  if(final)report();
 }
 function reset(){
  const old=ws;
  ws=null;ready=false;active=false;rotate=0;probe=null;unanswered=0;
  pending=[];size=0;tail=0;lead=Buffer.alloc(0);line=null;
  if(old)try{old.close(1000)}catch{}
  report();
 }
 function fail(code,reason='retryProvider'){
  reset();
  if(closed||!valid())return;
  const quota=code===429,bad=code===401||code===403;
  blocked=now()+(quota?60000:bad?30000:1000*2**Math.min(4,failures++));
  state(quota?'quota':bad?'error':'retry',quota?undefined:reason);
 }
 function write(data,at=now()){
  if(!ready||closed||!valid())return;
  if(ws.bufferedAmount>96000)return fail(0,'retryBuffer');
  if(data){
   // A noise-only onset should not add the next long pause to measured latency.
   // Keep any partly translated line until its output or final marker arrives.
   if(!line||(!active&&at-lastInput>1800&&!line.src&&!line.text&&line.ms==null))line=newLine(at);
   ws.send(JSON.stringify({realtimeInput:{audio:{mimeType:'audio/pcm;rate=16000',data:data.toString('base64')}}}));
   inputBytes+=data.length;
   active=true;lastInput=now();unanswered+=data.length;
   // Long unbroken noise or speech can keep the microphone gate open. Ask
   // Gemini to finish the phrase once, without disconnecting or replaying it.
   if(unanswered>=7*32000){write(null);metric('duplexFlush')}
  }else if(active){
   // This flushes only the current utterance. Keep reading and keep the
   // socket open for the next phrase, even while the last output is playing.
   ws.send(JSON.stringify({realtimeInput:{audioStreamEnd:true}}));
   active=false;unanswered=0;
   report();
  }
 }
 function newLine(start=now()){
  return {id:token(8),start,last:now(),src:'',text:''};
 }
 function render(blob){
  const [mime,...params]=(blob.mimeType||'').toLowerCase().split(/\s*;\s*/);
  if(!['audio/pcm','audio/l16'].includes(mime)||!params.includes('rate=24000')||
     params.some(p=>!['rate=24000','channels=1','codec=pcm'].includes(p))||
     typeof blob.data!=='string'||blob.data.length>640000)throw Error();
  const pcm=Buffer.from(blob.data,'base64');
  if(!pcm.length||pcm.length%2||pcm.toString('base64')!==blob.data)throw Error();
  // Gemini can send a continuing bed of silence. Preserve quiet consonants
  // either side of speech while preventing an ever-growing playback delay.
  const chunks=[];
  let audible=false;
  for(let i=0;i<pcm.length;i+=960){
   const frame=pcm.subarray(i,i+960);
   let power=0;
   for(let j=0;j<frame.length;j+=2)power+=frame.readInt16LE(j)**2;
   if(power>24**2*frame.length/2){
    audible=true;
    if(lead.length){chunks.push(lead);lead=Buffer.alloc(0)}
    tail=9600;
   }
   if(tail>0){chunks.push(frame);tail-=frame.length}
   else lead=Buffer.concat([lead,frame]).subarray(-3840);
  }
  if(chunks.length){
   const audio=Buffer.concat(chunks);
   for(let i=0;i<audio.length;i+=4800){
    const part=audio.subarray(i,i+4800);
    if(closed||!valid()||!play(part))break;
    outputBytes+=part.length;
   }
  }
  return audible;
 }
 function receive(data){
  if(!valid())return reset();
  heard=now();probe=null;
  const frame=typeof data==='string'?data:Buffer.from(data);
  if(frame.length>2100000)return fail();
  const msg=JSON.parse(frame.toString());
  if(msg.error)return fail(msg.error.status==='RESOURCE_EXHAUSTED'?429:Number(msg.error.code));
  if(msg.setupComplete){
   if(ready)return fail();
   ready=true;state('streaming');metric('duplexSetup',Math.max(0,now()-opened));
   const buffered=pending;
   pending=[];size=0;
   for(const {data,at} of buffered)write(data,at);
   return;
  }
  if(msg.goAway){
   const seconds=parseFloat(msg.goAway.timeLeft);
   rotate=now()+Math.max(0,Number.isFinite(seconds)?1000*seconds-2000:0);
  }
  const c=msg.serverContent;
  if(!c)return;
  if(!ready)return fail();
  if(c.interrupted){
   // An interrupted generation ends this output, not the Live connection.
   // Only the listening peer has pending samples for this direction.
   lead=Buffer.alloc(0);tail=0;unanswered=0;
   interrupted();metric('duplexInterrupt');publish(true);
   return;
  }
  const a=c.inputTranscription?.text??'',b=c.outputTranscription?.text??'';
  if(typeof a!=='string'||typeof b!=='string'||a.length>1600||b.length>3200)return fail();
  let sound=false;
  for(const p of c.modelTurn?.parts??[])if(p.inlineData)sound=render(p.inlineData)||sound;
  if(closed||!valid())return;
  if(sound||a||b){
   failures=0;
   if(sound||b.trim())unanswered=0;
   if(line&&(line.src.length+a.length>1600||line.text.length+b.length>3200))publish(true);
   line??=newLine();
   if(sound||b.trim())line.ms??=Math.max(0,now()-line.start);
   line.last=now();line.src+=a;line.text+=b;
   if(a||b)publish(false);
  }
  if(line&&(c.turnComplete||c.generationComplete))line.complete=true;
 }
 function open(){
  opened=now();state('connecting');
  const socket=ws=new Socket(google,{headers:{'x-goog-api-key':key},perMessageDeflate:false,
   maxPayload:2100000,followRedirects:false,handshakeTimeout:8000});
  socket.binaryType='arraybuffer';
  socket.on?.('pong',()=>{if(socket===ws){heard=now();probe=null}});
  socket.on?.('unexpected-response',(req,response)=>{
   response.resume();
   if(socket===ws)fail(response.statusCode);
  });
  socket.onopen=()=>{
   if(socket!==ws)return;
   if(!valid())return reset();
   try{socket.send(JSON.stringify(setup(side==='IN'?'id':'hi')))}catch{fail()}
  };
  socket.onmessage=e=>{if(socket===ws)try{receive(e.data)}catch{fail()}};
  socket.onerror=()=>{if(socket===ws)fail()};
  socket.onclose=e=>{if(socket===ws)fail(/(?:429|RESOURCE_EXHAUSTED|quota)/i.test(e?.reason||'')?429:0)};
 }
 return {
  input(data){
   if(closed||blocked||!valid())return;
   try{
    if(ready)return write(data);
    if(!data&&!pending.at(-1)?.data)return;
    size+=data?.length??0;
    if(size>160000||pending.length>=128)return fail(0,'retryBuffer');
    pending.push({data,at:now()});
    if(!ws)open();
   }catch{fail()}
  },
  tick(t){
   if(closed||!valid())return;
   if(t-lastReport>=500)report();
   if(blocked&&t>=blocked){blocked=0;state('ready')}
   if(!ws)return;
   if(!ready){if(t-opened>=8000)fail(0,'retryTimeout');return}
   if(line&&t-line.last>=(line.complete?250:line.text.trim()?1250:15000))publish(true);
   // Translation may end before the final quiet frames. No further speech
   // response is owed for these frames. Check actual transport liveness.
   if(probe!=null&&t-probe>=10000)return fail(0,'retryTimeout');
   if(probe==null&&t-heard>=10000&&typeof ws.ping==='function'){
    probe=t;
    try{ws.ping()}catch{return fail(0,'retryProvider')}
   }
   // The provider closes idle sockets after 120s. A new voice frame reopens
   // the appropriate direction without billing fake audio during long pauses.
   if(t-lastInput>90000||(rotate&&(t>=rotate||(!line&&!active)))){
    if(line?.text.trim())publish(true);
    reset();state('ready');
   }
  },
  stop(){closed=true;reset()}
 };
}
