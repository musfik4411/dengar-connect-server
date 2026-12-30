import {pacificDay} from './usage.mjs';

function untilPacificReset(now){
 // Find the next local date rather than assuming every day lasts 24 hours.
 let low=0,high=90000;
 const today=pacificDay(now);
 while(low+1<high){
  const seconds=Math.floor((low+high)/2);
  if(pacificDay(now+seconds*1000)===today)low=seconds;else high=seconds;
 }
 return high;
}

// Only a normalized category and relative time ever leave this module.
// Provider payloads can include a project ID and the submitted text.
export async function quotaHint(response,now,gemini){
 const raw=response.headers?.get('retry-after')?.trim();
 let seconds=Number(raw);
 if(!Number.isFinite(seconds))seconds=(Date.parse(raw)-now)/1000;
 seconds=Number.isFinite(seconds)?Math.max(0,Math.ceil(seconds)):0;
 if(response.status!==429)return {seconds,kind:''};
 let labels=[];
 try{
  const error=(await response.json())?.error;
  for(const d of (Array.isArray(error?.details)?error.details:[])){
   if(Array.isArray(d?.violations))for(const v of d.violations)labels.push(v?.quotaId,v?.quotaMetric);
   if(d?.metadata)labels.push(d.metadata.quota_limit,d.metadata.quota_metric,d.metadata.quota_unit);
   if(typeof d?.retryDelay==='string'&&/^\d+(\.\d+)?s$/.test(d.retryDelay))
    seconds=Math.max(seconds,Math.ceil(parseFloat(d.retryDelay)));
  }
  if(!labels.some(Boolean))labels=[error?.message];
 }catch{/* Blank and non-JSON 429s provide no reliable time window. */}
 const limits=labels.filter(s=>typeof s==='string').map(s=>s.slice(0,2000)).join(' ');
 if(/per[ _-]*day|\/d(?:ay)?\b|\bRPD\b|daily quota/i.test(limits))
  return {kind:'daily',seconds:gemini?Math.max(seconds,untilPacificReset(now)):seconds||60};
 if(/per[ _-]*min(?:ute)?|\/min\b|\b(?:RPM|TPM)\b/i.test(limits))
  return {kind:'minute',seconds:seconds||60};
 return {kind:'limit',seconds:seconds||60};
}
