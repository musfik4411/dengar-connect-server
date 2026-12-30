// Numeric, call-only usage. Measure HTTP submissions, including a fallback,
// without recording a request body, audio, credentials, or a conversation ID.
import {AsyncLocalStorage} from 'node:async_hooks';

const fields=['geminiChars','azureChars','puckChars','azureVoiceChars','achirdChars',
 'cloudAchirdChars','cloudAchirdOkChars','puckOkChars','achirdMs','achirdPromoMs',
 'arjunChars','aartiChars','ardiChars','gadisChars','azureVoiceOkChars',
 'phoneChars','inputMs','outputMs','turns','translations','voices'];
const azureCounters=new Map([['Arjun','arjunChars'],['Aarti','aartiChars'],['Ardi','ardiChars'],['Gadis','gadisChars']]);
function chirpRequest(body){
 // Use only the fixed voice ID chosen by the server, never a substring of
 // the spoken text (which could itself contain a voice name).
 if(body)try{
  if(JSON.parse(body).voice?.name?.endsWith('-Chirp3-HD-Achird'))return 'cloudAchirdChars';
 }catch{}
 return 'puckChars';
}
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
     url.startsWith('https://texttospeech.googleapis.com/')?chirpRequest(options?.body):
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
   const n=Array.from(b.source).length;
   const value=await context.run({counts,n,tts},fn);
   // Separate attempts from validated audio. A rejected primary must not
   // consume an estimated character allowance when its alternate succeeds.
   if(tts&&typeof value.audio==='string'&&value.audio.length){
    if(value.provider==='Achird')counts.achirdMs=Math.round(Buffer.byteLength(value.audio,'base64')/48);
    else if(value.provider==='Cloud Achird')counts.cloudAchirdOkChars=n;
    else if(value.provider==='Puck')counts.puckOkChars=n;
    else if(azureCounters.has(value.provider)){
     counts.azureVoiceOkChars=n;
     counts[azureCounters.get(value.provider)]=n;
    }
   }
   return {...value,requestUsage:counts};
  }
 };
}

// Each authenticated member can only advance their own high-water mark.
// Repeated polls and out-of-order snapshots don't bill or double-count.
// Render can lose memory. Phones keep the durable copies and resync on entry.
function merge(members,me,values){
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
}

// Use the same Pacific calendar as the phones. A stale December phone
// cannot reset everyone else's January totals, even after a cold start.
const calendar=new Intl.DateTimeFormat('en-US',{timeZone:'America/Los_Angeles',year:'numeric',month:'2-digit',day:'2-digit'});
export function pacificDay(ms){
 const [m,d,y]=calendar.format(new Date(ms)).split('/');
 return y+'-'+m+'-'+d;
}
export function familyUsage(now=Date.now){
 const members=new Map(),monthly=new Map();
 let period='';
 return (me,values,month)=>{
  const totals=merge(members,me,values);
  if(!totals||!month)return totals;
  const active=pacificDay(now()).slice(0,7);
  if(period!==active){monthly.clear();period=active}
  const current=merge(monthly,me,month.period===period?month.own:{});
  if(current)totals.month={period,...current};
  return totals;
 };
}
