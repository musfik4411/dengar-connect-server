// Numeric, call-only usage. Measure HTTP submissions, including a fallback,
// without recording a request body, audio, credentials, or a conversation ID.
import {AsyncLocalStorage} from 'node:async_hooks';

const fields=['geminiChars','azureChars','puckChars','azureVoiceChars','achirdChars',
 'phoneChars','inputMs','outputMs','turns','translations','voices'];
export function metering(request){
 const context=new AsyncLocalStorage();
 return {
  request(url,options){
   const m=context.getStore();
   if(m){
    const {counts,n,tts}=m;
    // OAuth token requests aren't synthesis. Count at dispatch so an expired
    // token, a queue timeout, or cooldown won't count unsubmitted text.
    const key=url.startsWith('https://generativelanguage.googleapis.com/')?(tts?'achirdChars':'geminiChars'):
     url.startsWith('https://texttospeech.googleapis.com/')?'puckChars':
     url.startsWith('https://api.cognitive.microsofttranslator.com/')?'azureChars':
     /^https:\/\/[a-z0-9-]+\.tts\.speech\.microsoft\.com\//.test(url)?'azureVoiceChars':null;
    if(key){
     const kind=tts?'voices':'translations';
     counts[key]=(counts[key]||0)+n;
     counts[kind]=(counts[kind]||0)+1;
    }
   }
   return request(url,options);
  },
  async route(b,tts,fn){
   if(!b.callId||typeof b.source!=='string')return fn();
   const counts={};
   const value=await context.run({counts,n:Array.from(b.source).length,tts},fn);
   return {...value,requestUsage:counts};
  }
 };
}

// Each authenticated member can only advance their own high-water mark.
// Repeated polls and out-of-order snapshots don't bill or double-count.
// Render can lose memory. Phones keep the durable copies and resync on entry.
export function familyUsage(){
 const members=new Map();
 return (me,values)=>{
  if(!values||typeof values!=='object'||Array.isArray(values))return;
  const own=members.get(me)||{};
  for(const f of fields){
   const x=values[f];
   if(Number.isSafeInteger(x)&&x>0&&x<=1e13)own[f]=Math.max(x,own[f]||0);
  }
  members.set(me,own);
  const family={};
  for(const row of members.values())for(const f of fields)family[f]=(family[f]||0)+(row[f]||0);
  return {own:{...own},family};
 };
}
