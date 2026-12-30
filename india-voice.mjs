// Edition-specific synthesis. Separate credentials, never the Gemini, Translator or FCM keys.
import {createPrivateKey, sign} from 'node:crypto';
import {readFileSync} from 'node:fs';

export const voiceCatalog={
 IN:{lang:'hi-IN',names:new Map([['puck','Puck'],['arjun','Arjun'],['aarti','Aarti'],['cloudachird','Cloud Achird']])},
 ID:{lang:'id-ID',names:new Map([['puck','Puck'],['ardi','Ardi'],['gadis','Gadis'],['cloudachird','Cloud Achird']])}
};
const oauth='https://oauth2.googleapis.com/token';
const scope='https://www.googleapis.com/auth/cloud-platform';
const encode=value=>Buffer.from(JSON.stringify(value)).toString('base64url');

// Use a dedicated Cloud TTS service account. Never follow a URL from the credentials.
function googleAccess(env,now,request) {
 let email,key;
 try{
  const raw=env.GOOGLE_TTS_SERVICE_ACCOUNT || (env===process.env ?
   readFileSync('/etc/secrets/google-tts.json','utf8') : '');
  if(!raw)return null;
  const account=JSON.parse(raw.replace(/^\uFEFF/,''));
  email=account.client_email;
  if(account.type!=='service_account'||typeof email!=='string'||!email.endsWith('.gserviceaccount.com'))return null;
  key=createPrivateKey(account.private_key.replace(/\\n/g,'\n'));
  if(key.asymmetricKeyType!=='rsa')return null;
 }catch{return null}
 let cached,refresh;
 async function access(check){
  if(cached?.until>now())return cached.token;
  if(refresh)return refresh;
  refresh=(async()=>{
   const iat=Math.floor(now()/1000);
   const data=encode({alg:'RS256',typ:'JWT'})+'.'+encode({iss:email,scope,aud:oauth,iat,exp:iat+1800});
   const assertion=data+'.'+sign('RSA-SHA256',Buffer.from(data),key).toString('base64url');
   const r=await request(oauth,{method:'POST',redirect:'error',signal:AbortSignal.timeout(3500),
    body:new URLSearchParams({grant_type:'urn:ietf:params:oauth:grant-type:jwt-bearer',assertion})});
   await check(r);
   const {access_token:token,expires_in:ttl}=await r.json();
   if(typeof token!=='string'||!token||!Number.isFinite(ttl)||ttl<=0)throw Error('unavailable');
   cached={token,until:now()+Math.max(0,Math.min(ttl,3600)-90)*1000};
   return token;
  })().finally(()=>{refresh=null});
  return refresh;
 }
 return {access,expire(token){if(cached?.token===token)cached=null}};
}

function escapeText(text){
 // The caller controls plain text only, never SSML or the voice name.
 return text.replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\uFFFE\uFFFF]/g,' ')
  .replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;');
}

export function createNamedVoices(env,now,request){
 const google=googleAccess(env,now,request);
 const key=env.AZURE_SPEECH_KEY?.trim();
 const region=env.AZURE_SPEECH_REGION?.trim().toLowerCase();
 const azure=!!key&&/^[a-z][a-z0-9]{1,39}$/.test(region||'');
 const enabled=side=>[...voiceCatalog[side].names.keys()].filter(id=>id==='puck'||id==='cloudachird'?!!google:azure);
 async function speak(name,lang,text,allowed,check){
  const catalog=Object.values(voiceCatalog).find(x=>x.lang===lang);
  if(!catalog||![...catalog.names.values()].includes(name))throw Error('invalid voice');
  const opts={method:'POST',redirect:'error',signal:AbortSignal.timeout(7200)};
  if(name==='Puck'||name==='Cloud Achird'){
   if(!google)throw Error('unavailable');
   const preset=name==='Puck'?'Puck':'Achird';
   const token=await google.access(check);
   if(!allowed())throw Error('expired');
   const r=await request('https://texttospeech.googleapis.com/v1/text:synthesize',{
    ...opts,headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},
    body:JSON.stringify({input:{text},voice:{languageCode:lang,name:lang+'-Chirp3-HD-'+preset},
     audioConfig:{audioEncoding:'LINEAR16',sampleRateHertz:24000}})});
   if(r.status===401)google.expire(token);
   await check(r);
   return {mime_type:'audio/wav',data:(await r.json()).audioContent};
  }
  if(azure){
   const r=await request('https://'+region+'.tts.speech.microsoft.com/cognitiveservices/v1',{
    ...opts,headers:{'Ocp-Apim-Subscription-Key':key,'Content-Type':'application/ssml+xml',
     'User-Agent':'DengarConnect','X-Microsoft-OutputFormat':'riff-24khz-16bit-mono-pcm'},
    body:'<speak version="1.0" xmlns="http://www.w3.org/2001/10/synthesis" xml:lang="'+lang+'">'+
     '<voice name="'+lang+'-'+name+'Neural">'+escapeText(text)+'</voice></speak>'});
   await check(r);
   if(Number(r.headers?.get('content-length'))>1500000)throw Error('invalid audio');
   return {mime_type:'audio/wav',data:Buffer.from(await r.arrayBuffer()).toString('base64')};
  }
  throw Error('unavailable');
 }
 return {enabled,speak};
}
