// One authenticated, consent-scoped 16 kHz utterance per socket. Streaming
// clients overlap setup, capture and inference. Never reuse a previous turn's
// context or leave a microphone session open after a disconnect.
const endpoint='wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent';
const maxInput=12*32000, maxOutput=30*48000;
const unavailable=reason=>({provider:'unavailable',reason:'Live '+reason});
function rejectRequest(code,reason){throw Object.assign(Error(reason),{code,reason})}

function decode(s,max){
 if(typeof s!=='string'||s.length===0||s.length>4*Math.ceil(max/3))return null;
 const data=Buffer.from(s,'base64');
 return data.length<=max&&data.length%2===0&&data.toString('base64')===s?data:null;
}

export function setup(to){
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

function translate(Socket,key,audio,to,allowed,stream){
 return new Promise(resolve=>{
  let ws,done=false,sent=false,complete=false,grace,quiet,flushed=false;
  let source='',text='',bytes=0;
  let firstVoice=-1,lastVoice=0;
  const parts=[];
  // Don't time out a long phrase simply because its audio is still arriving.
  // Silent keepalives never buy more time. Keep legacy replies inside the
  // original app's 15s HTTP budget, including the queue and network.
  let timer,hard;
  function progress(){
   if(!flushed||done)return;
   clearTimeout(timer);
   timer=setTimeout(()=>fail('timeout'),11000);
  }
  if(stream)hard=setTimeout(()=>fail('timeout'),31000);
  else timer=setTimeout(()=>fail('timeout'),11000);
  const check=setInterval(()=>{if(!allowed())fail('expired')},100);
  function finish(value){
   if(done)return;
   done=true;
   clearTimeout(timer);clearTimeout(hard);clearTimeout(grace);clearTimeout(quiet);clearInterval(check);
   if(stream)stream.notify=null;
   try{ws?.close(1000)}catch{/* already closed */}
   resolve(value);
  }
  function fail(label){finish(unavailable(label))}
  let offset=0;
  function sendInput(){
   if(done||flushed)return;
   if(!sent){
    if(stream?.ended&&!timer)timer=setTimeout(()=>fail('timeout'),11000);
    return;
   }
   const data=stream?stream.pcm:audio;
   const size=stream?stream.size:data.length;
   const eof=!stream||stream.ended;
   try{
    while(offset<size&&(eof||size-offset>=3200)){
     if(!allowed())return fail('expired');
     const end=Math.min(size,offset+3200);
     ws.send(JSON.stringify({realtimeInput:{audio:{
      mimeType:'audio/pcm;rate=16000',data:data.subarray(offset,end).toString('base64')
     }}}));
     offset=end;
     if(done)return;
    }
    if(!eof)return;
    if(!allowed())return fail('expired');
    flushed=true;
    clearTimeout(hard);
    hard=setTimeout(()=>fail('timeout'),stream?18000:13200);
    if(stream)progress();
    ws.send(JSON.stringify({realtimeInput:{audioStreamEnd:true}}));
    // A continuous model can start producing speech before the client
    // closes the request body. Never deliver a partial result during upload.
    if(!done&&!complete&&source.trim()&&text.trim()&&lastVoice&&!quiet)
     quiet=setTimeout(deliver,1250);
   }catch{fail('unavailable')}
  }
  if(stream){stream.notify=sendInput;sendInput()}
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
   if(done||!flushed)return;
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
      sendInput();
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
     const useful=before!==lastVoice||!!input.trim()||!!output.trim();
     if(!flushed)return;
     if(useful)progress();
     if(c.generationComplete||c.turnComplete)complete=true;
     if(!complete){
      // Continuous translation sessions need not emit a turn boundary.
      // Require both captions, voiced output and a sustained lull. Silent
      // keepalives must not reset this timer. Never deliver blank audio.
      if(source.trim()&&text.trim()&&lastVoice&&useful){
       clearTimeout(quiet);
       quiet=setTimeout(deliver,1250);
      }
      // Trailing PCM silence is evidence of a completed phrase. Give
      // delayed speech packets a minimum wall-clock grace even in a burst.
      if(stream&&source.trim()&&text.trim()&&lastVoice&&bytes-lastVoice>=48000&&!grace){
       grace=setTimeout(()=>{grace=null;if(bytes-lastVoice>=48000)deliver()},420);
      }else if(useful&&grace){
       clearTimeout(grace);grace=null;
      }
      return;
     }
     clearTimeout(quiet);
     if(!text.trim()||bytes<4800||!source.trim()||!lastVoice){
      if(!stream&&(!text.trim()||bytes<4800||!lastVoice))return fail('incomplete');
      if(useful){clearTimeout(grace);grace=null}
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
 const recent=new Map(),queue=[],uploads=new Map();
 let active=0,blockedUntil=0;
 function start(){
  while(active<2&&queue.length){
   const item=queue.shift();
   clearTimeout(item.timer);
   if(!item.allowed()){item.resolve(unavailable('expired'));continue}
   if(now()<blockedUntil){item.resolve(unavailable('HTTP 429'));continue}
   active++;
   translate(Socket,key,item.audio,item.to,item.allowed,item.stream).then(result=>{
    if(result.reason==='Live HTTP 429')blockedUntil=now()+60000;
    item.resolve(result);
   },()=>item.resolve(unavailable('unavailable'))).finally(()=>{active--;start()});
  }
 }
 async function live(me,b,allowed,stream=null){
  if(typeof me!=='string'||!/^(IN|ID)[1-4]$/.test(me)||b?.side!==me.slice(0,2))rejectRequest(403,'wrong edition');
  if(b.audioConsent!==true||!allowed())rejectRequest(403,'no audio consent');
  if(typeof b.callId!=='string'||!((b.from==='hi'&&b.to==='id')||(b.from==='id'&&b.to==='hi')))
   rejectRequest(400,'bad live options');
  // Video calls only upload the local speaker's microphone. In-person mode
  // alternates speakers on one device and accepts either language.
  if(b.callId&&b.from!==(b.side==='IN'?'hi':'id'))rejectRequest(403,'wrong call direction');
  const audio=stream?null:decode(b.audio,maxInput);
  if(!stream&&(!audio||audio.length<4000))rejectRequest(400,'bad audio');
  if(!live.enabled)return unavailable('off');
  if(now()<blockedUntil)return unavailable('HTTP 429');
  const times=(recent.get(me)||[]).filter(t=>t>now()-60000);
  if(times.length>=30)rejectRequest(429,'member limit');
  if(queue.length>=4)return unavailable('queue full');
  times.push(now());recent.set(me,times);
  return new Promise(resolve=>{
   const item={resolve,audio,to:b.to,allowed,stream};
   item.timer=setTimeout(()=>{
    const i=queue.indexOf(item);
    if(i>=0){queue.splice(i,1);resolve(unavailable(item.allowed()?'queue timeout':'expired'))}
   },750);
   queue.push(item);start();
  });
 }
 // A short JSON header on the first line followed by raw signed PCM. The
 // stream is private to this request, bounded even while queued or connecting.
 live.upload=async(me,req,permit)=>{
  // A single edition has one capture lane. Allow one extra slot for a
  // reconnect while its interrupted request is closing.
  if((uploads.get(me)||0)>=2)rejectRequest(429,'too many uploads');
  uploads.set(me,(uploads.get(me)||0)+1);
  let prefix=Buffer.alloc(0),b,pending,aborted=false;
  const stream={size:0,ended:false,pcm:null,notify:null};
  const allowed=()=>!aborted&&!!b&&permit(b.callId);
  const deadline=setTimeout(()=>{aborted=true;req.destroy()},16500);
  deadline.unref?.();
  try{
   for await(let data of req.iterator({destroyOnReturn:false})){
    if(!b){
     const newline=data.indexOf(10);
     if(prefix.length+(newline<0?data.length:newline)>512)rejectRequest(400,'bad stream header');
     prefix=Buffer.concat([prefix,newline<0?data:data.subarray(0,newline)]);
     if(newline<0)continue;
     try{b=JSON.parse(prefix.toString())}catch{rejectRequest(400,'bad stream header')}
     if(!b||typeof b.callId!=='string'||b.side!==me.slice(0,2)||b.audioConsent!==true||!allowed())
      rejectRequest(403,'no audio consent');
     data=data.subarray(newline+1);
    }
    if(!allowed())rejectRequest(403,'no cloud consent');
    if(stream.size+data.length>maxInput)rejectRequest(413,'too large');
    stream.pcm??=Buffer.alloc(maxInput);
    data.copy(stream.pcm,stream.size);stream.size+=data.length;
    if(stream.size>=4000&&!pending){
     pending=live(me,b,allowed,stream).then(result=>({result}),error=>({error}));
    }
    stream.notify?.();
   }
   clearTimeout(deadline);
   if(!pending||stream.size%2||!req.complete)rejectRequest(400,'bad audio');
   if(!allowed())rejectRequest(403,'no cloud consent');
   stream.ended=true;stream.notify?.();
   const {result,error}=await pending;
   if(error)throw error;
   if(!allowed())rejectRequest(403,'no cloud consent');
   return result;
  }finally{
   aborted=true;clearTimeout(deadline);
   stream.pcm?.fill(0);
   if(uploads.get(me)===1)uploads.delete(me);
   else uploads.set(me,uploads.get(me)-1);
  }
 };
 live.enabled=!!key&&typeof Socket==='function';
 return live;
}
