// Each client supplies one already-delimited 16 kHz utterance. Each socket
// belongs to exactly one such turn. No session, audio or transcripts are reused.
const endpoint='wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent';
const maxInput=12*32000, maxOutput=30*48000;
const unavailable=reason=>({provider:'unavailable',reason:'Live '+reason});
function rejectRequest(code,reason){throw Object.assign(Error(reason),{code,reason})}

function decode(s,max){
 if(typeof s!=='string'||s.length===0||s.length>4*Math.ceil(max/3))return null;
 const data=Buffer.from(s,'base64');
 return data.length<=max&&data.length%2===0&&data.toString('base64')===s?data:null;
}

function setup(to){
 const text=to==='hi'
  ?'Translate Indonesian into conversational North Indian Hindi. Use familiar English loanwords such as ऑफिस for kantor and मीटिंग for rapat. Keep names, currency and numbers.'
  :'Translate Hindi and mixed Hindi-English into natural conversational Indonesian. Keep names, currency and numbers.';
 return {setup:{
  model:'models/gemini-4-live-translate',
  systemInstruction:{parts:[{text}]},
  inputAudioTranscription:{},outputAudioTranscription:{},
  generationConfig:{
   responseModalities:['AUDIO'],
   // Without a preset this model would mirror the speaker's voice.
   speechConfig:{voiceConfig:{prebuiltVoiceConfig:{voiceName:'Kore'}}},
   translationConfig:{targetLanguageCode:to,echoTargetLanguage:false}
  }
 }};
}

function translate(Socket,key,audio,to,allowed){
 return new Promise(resolve=>{
  let ws,done=false,sent=false,complete=false,grace,quiet;
  let source='',text='',bytes=0;
  let firstVoice=-1,lastVoice=0;
  const parts=[];
  const timer=setTimeout(()=>fail('timeout'),11000);
  const check=setInterval(()=>{if(!allowed())fail('expired')},100);
  function finish(value){
   if(done)return;
   done=true;
   clearTimeout(timer);clearTimeout(grace);clearTimeout(quiet);clearInterval(check);
   try{ws?.close(1000)}catch{/* already closed */}
   resolve(value);
  }
  function fail(label){finish(unavailable(label))}
  function append(data){
   // Live Translate can keep streaming silence even after audioStreamEnd.
   // Locate audible 20 ms windows independently of the provider's packet sizes.
   for(let start=0;start<data.length;start+=960){
    const end=Math.min(data.length,start+960);
    let power=0;
    for(let i=start;i<end;i+=2)power+=data.readInt16LE(i)**2;
    if(power>32**2*(end-start)/2){
     if(firstVoice<0)firstVoice=bytes+start;
     lastVoice=bytes+end;
    }
   }
   bytes+=data.length;
   parts.push(data);
  }
  function deliver(){
   if(!allowed())return fail('expired');
   if(!source.trim()||!text.trim()||lastVoice===0||bytes<4800)return fail('incomplete');
   // Leave >100 ms on each edge so quiet consonants survive the trim.
   const pcm=Buffer.concat(parts,bytes).subarray(Math.max(0,firstVoice-5760),lastVoice+7680);
   finish({provider:'Live',source:source.trim(),text:text.trim(),lang:to==='hi'?'hi-IN':'id-ID',
    voice:'Kore',audio:pcm.toString('base64')});
  }
  try{
   // Node's built-in WebSocket supports additional handshake headers. Keep
   // credentials out of URLs, errors, setup payloads and client responses.
   ws=new Socket(endpoint,{headers:{'x-goog-api-key':key}});
   ws.binaryType='arraybuffer';
   ws.onopen=()=>{
    if(done)return;
    if(!allowed())return fail('expired');
    try{ws.send(JSON.stringify(setup(to)))}catch{fail('unavailable')}
   };
   ws.onerror=()=>fail('unavailable');
   ws.onclose=()=>fail('incomplete');
   ws.onmessage=e=>{
    if(done)return;
    if(!allowed())return fail('expired');
    try{
     const frame=typeof e.data==='string'?e.data:Buffer.from(e.data);
     if(frame.length>2100000)return fail('invalid audio');
     const msg=JSON.parse(frame.toString());
     if(msg.error){
      if(msg.error.code===429||msg.error.status==='RESOURCE_EXHAUSTED')return fail('HTTP 429');
      if([401,403].includes(msg.error.code))return fail('HTTP 403');
      return fail('unavailable');
     }
     if(msg.setupComplete){
      if(sent)return fail('incomplete');
      sent=true;
      // 100 ms per chunk. The phone has already waited for the speaker to
      // finish, so do not replay the recording in wall-clock time.
      for(let i=0;i<audio.length;i+=3200){
       if(done||!allowed())return fail('expired');
       ws.send(JSON.stringify({realtimeInput:{audio:{
        mimeType:'audio/pcm;rate=16000',data:audio.subarray(i,i+3200).toString('base64')
       }}}));
      }
      if(!done)ws.send(JSON.stringify({realtimeInput:{audioStreamEnd:true}}));
      return;
     }
     const c=msg.serverContent;
     if(!c)return;
     if(!sent)return fail('incomplete');
     if(c.interrupted)return fail('interrupted');
     const input=c.inputTranscription?.text??'',output=c.outputTranscription?.text??'';
     if(typeof input!=='string'||typeof output!=='string'||source.length+input.length>1600||text.length+output.length>3200)
      return fail('incomplete');
     source+=input;text+=output;
     const before=lastVoice;
     for(const part of c.modelTurn?.parts??[]){
      const blob=part.inlineData;
      if(!blob)continue;
      const [mime,...params]=(blob.mimeType||'').toLowerCase().split(/\s*;\s*/);
      const data=decode(blob.data,maxOutput-bytes);
      if(!data||!['audio/pcm','audio/l16'].includes(mime)||!params.includes('rate=24000')||
         params.some(p=>!['rate=24000','channels=1','codec=pcm'].includes(p))||parts.length>=2048)
       return fail('invalid audio');
      append(data);
     }
     // generationComplete precedes playback delay. Input transcription can
     // independently arrive after the last generated audio packet.
     if(c.generationComplete||c.turnComplete)complete=true;
     if(!complete){
      // Continuous translation sessions need not emit a turn boundary.
      // Require both captions, voiced output and a sustained lull. Silent
      // keepalives must not reset this timer. Never deliver blank audio.
      if(source.trim()&&text.trim()&&lastVoice&&(before!==lastVoice||input.trim()||output.trim())){
       clearTimeout(quiet);
       quiet=setTimeout(deliver,1250);
      }
      return;
     }
     if(!text.trim()||bytes<4800)return fail('incomplete');
     if(!source.trim()){
      grace??=setTimeout(()=>fail('incomplete'),650);
      return;
     }
     deliver();
    }catch{fail('incomplete')}
   };
  }catch{fail('unavailable')}
 });
}

export function createLive(env,now=Date.now,Socket=globalThis.WebSocket){
 const key=env.GEMINI_API_KEY;
 const recent=new Map(),queue=[];
 let active=0,blockedUntil=0;
 function start(){
  while(active<2&&queue.length){
   const item=queue.shift();
   clearTimeout(item.timer);
   if(!item.allowed()){item.resolve(unavailable('expired'));continue}
   if(now()<blockedUntil){item.resolve(unavailable('HTTP 429'));continue}
   active++;
   translate(Socket,key,item.audio,item.to,item.allowed).then(result=>{
    if(result.reason==='Live HTTP 429')blockedUntil=now()+60000;
    item.resolve(result);
   },()=>item.resolve(unavailable('unavailable'))).finally(()=>{active--;start()});
  }
 }
 async function live(me,b,allowed){
  if(typeof me!=='string'||!/^(IN|ID)[1-4]$/.test(me)||b?.side!==me.slice(0,2))rejectRequest(403,'wrong edition');
  if(b.audioConsent!==true||!allowed())rejectRequest(403,'no audio consent');
  if(typeof b.callId!=='string'||!((b.from==='hi'&&b.to==='id')||(b.from==='id'&&b.to==='hi')))
   rejectRequest(400,'bad live options');
  // Video calls only upload the local speaker's microphone. In-person mode
  // alternates speakers on one device and accepts either language.
  if(b.callId&&b.from!==(b.side==='IN'?'hi':'id'))rejectRequest(403,'wrong call direction');
  const audio=decode(b.audio,maxInput);
  if(!audio||audio.length<4000)rejectRequest(400,'bad audio');
  if(!live.enabled)return unavailable('off');
  if(now()<blockedUntil)return unavailable('HTTP 429');
  const times=(recent.get(me)||[]).filter(t=>t>now()-60000);
  if(times.length>=30)rejectRequest(429,'member limit');
  if(queue.length>=4)return unavailable('queue full');
  times.push(now());recent.set(me,times);
  return new Promise(resolve=>{
   const item={resolve,audio,to:b.to,allowed};
   item.timer=setTimeout(()=>{
    const i=queue.indexOf(item);
    if(i>=0){queue.splice(i,1);resolve(unavailable(item.allowed()?'queue timeout':'expired'))}
   },750);
   queue.push(item);start();
  });
 }
 live.enabled=!!key&&typeof Socket==='function';
 return live;
}
