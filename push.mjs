// FCM is a wake-up hint. Calling, identity, consent and media remain separate.
// Clients re-check their authenticated inbox before showing any incoming call.
import {createHmac,createPrivateKey,sign} from 'node:crypto';
import {readFileSync} from 'node:fs';

const oauth='https://oauth2.googleapis.com/token';
const scope='https://www.googleapis.com/auth/firebase.messaging';
const encode=value=>Buffer.from(JSON.stringify(value)).toString('base64url');
const invalid=(code,reason)=>{throw Object.assign(new Error(reason),{code,reason})};

function sender(env,now,request){
 let key,email,project,secret;
 try{
  const raw=env.FCM_SERVICE_ACCOUNT || (env===process.env ?
   readFileSync('/etc/secrets/firebase-sender.json','utf8') : '');
  if(!raw)return null;
  const account=JSON.parse(raw.replace(/^\uFEFF/,''));
  project=account.project_id;email=account.client_email;
  if(account.type!=='service_account'||typeof project!=='string'||!/^[a-z][a-z0-9-]{4,28}[a-z0-9]$/.test(project)||
   typeof email!=='string'||!email.endsWith('.gserviceaccount.com'))return null;
  key=createPrivateKey(account.private_key.replace(/\\n/g,'\n'));
  if(key.asymmetricKeyType!=='rsa')return null;
  // Stable while the same sender key is mounted. No device database needed.
  secret=createHmac('sha256',key.export({format:'der',type:'pkcs8'}))
   .update('dengar-call-wake-v1/'+project).digest();
 }catch{return null}
 // Never use URLs supplied in a service-account document or client request.
 const url='https://fcm.googleapis.com/v1/projects/'+project+'/messages:send';
 let cached,refresh;
 async function access(){
  if(cached?.until>now())return cached.token;
  if(refresh)return refresh;
  refresh=(async()=>{
   const iat=Math.floor(now()/1000);
   const data=encode({alg:'RS256',typ:'JWT'})+'.'+encode({iss:email,scope,aud:oauth,iat,exp:iat+1800});
   const assertion=data+'.'+sign('RSA-SHA256',Buffer.from(data),key).toString('base64url');
   const r=await request(oauth,{method:'POST',redirect:'error',signal:AbortSignal.timeout(5000),
    body:new URLSearchParams({grant_type:'urn:ietf:params:oauth:grant-type:jwt-bearer',assertion})});
   if(!r.ok)throw Error('push authorization unavailable');
   const {access_token:token,expires_in:ttl}=await r.json();
   if(!token||typeof token!=='string'||!Number.isFinite(ttl))throw Error('invalid push authorization');
   cached={token,until:now()+Math.max(0,Math.min(ttl,3600)-90)*1000};
   return token;
  })().finally(()=>{refresh=null});
  return refresh;
 }
 async function send(message,active){
  for(let attempt=0;attempt<2;attempt++){
   const bearer=await access();
   if(!active())return;
   const r=await request(url,{method:'POST',redirect:'error',signal:AbortSignal.timeout(5000),
    headers:{Authorization:'Bearer '+bearer,'Content-Type':'application/json'},
    body:JSON.stringify({message})});
   const body=await r.json().catch(()=>null);
   if(r.ok)return;
   if(r.status===401&&attempt===0){
    if(cached?.token===bearer)cached=null;
    continue;
   }
   if(r.status===404&&body?.error?.details?.some(d=>d.errorCode==='UNREGISTERED'))return 'expired';
   throw Error('push delivery unavailable');
  }
 }
 return {send,topic:hash=>'dengar_'+createHmac('sha256',secret).update(hash).digest('hex')};
}

export function createPush(env,hashes,now,request){
 const client=sender(env,now,request);
 const devices=new Map(),recent=new Map();
 function limit(key,max){
  const time=now(),list=(recent.get(key)||[]).filter(t=>t>time-60000);
  if(list.length>=max)invalid(429,'try again later');
  list.push(time);recent.set(key,list);
 }
 function register(me,{op,token,fid}){
  if(!client)return {enabled:false};
  if(typeof token!=='string'||!/^[A-Za-z0-9_.~%:-]{20,4096}$/.test(token)||
   (fid!==undefined&&typeof fid!=='boolean'))invalid(400,'invalid push registration');
  limit('register:'+me,30);
  if(op==='unpush'){
   if(devices.get(me)?.token===token)devices.delete(me);
   return {enabled:false};
  }
  for(const [member,device] of devices)if(device.token===token)devices.delete(member);
  devices.set(me,{token,fid:fid===true});
  return {enabled:true,topic:client.topic(hashes.get(me))};
 }
 async function deliver(to,kind,id,active){
  const device=devices.get(to);
  const android={priority:'HIGH',ttl:kind==='ring'?'30s':'15s',collapse_key:id,
   restricted_package_name:'app.dengar.voice.v2.'+(to.startsWith('IN')?'india':'indonesia')};
  const message={data:{kind,id},android};
  if(device){
   const result=await client.send({...message,[device.fid?'fid':'token']:device.token},active);
   if(result!=='expired')return;
   if(devices.get(to)===device)devices.delete(to);
  }
  // On a free Render cold start, FCM still knows the client's subscription.
  if(active())await client.send({...message,topic:client.topic(hashes.get(to))},active);
 }
 return {
  enabled:!!client,register,
  beforeCall(me){if(client)limit('call:'+me,10)},
  notify(to,kind,id,active=()=>true){
   if(!client)return;
   // Keep ringing optional even during an FCM outage. No sensitive error logs.
   void deliver(to,kind,id,active).catch(()=>{});
  }
 };
}
