import {createReadStream} from 'node:fs';
import {stat} from 'node:fs/promises';
import {pipeline} from 'node:stream/promises';
import {readFileSync} from 'node:fs';

export const base="/family/90f4ed326c96a07f983d";
const assets={
 id231:{file:"Connect-V2-Indonesia-2.3.1.apk",sha:"9bb83f49f934e208f327a6dc7d827d045f2d88d9aa6de748d8846850ba2ac17d"},
 india:{file:"Connect-V2-India.apk",sha:"aac73f37cbbbd69a78864e2d77f223e946ec4c6e7b4d2897e34c48cb38519044"},
 indonesia:{file:"Connect-V2-Indonesia.apk",sha:"59f868e4a92ffd0ecb9e8369fb1689d57e7af63bc52a24d1cd7d3c189f3aa07b"}
};
const html=readFileSync(new URL('./family.html',import.meta.url),'utf8');
const trialHtml=readFileSync(new URL('./indonesia-2.3.1.html',import.meta.url),'utf8');
const headers={'X-Robots-Tag':'noindex, nofollow, noarchive','Referrer-Policy':'no-referrer','Cache-Control':'private, no-store','X-Content-Type-Options':'nosniff','X-Frame-Options':'DENY'};
export async function family(req,res){
 const path=req.url.split('?')[0];
 if(req.method!=='GET'&&req.method!=='HEAD'){res.writeHead(405,headers);res.end();return}
 const head=req.method==='HEAD';
 const segment=path.slice(base.length).replace(/^[/]/,'').replace(/[/]$/,'');
 const trial=segment==='indonesia-2.3.1';
 if(trial||path===base||path===base+'/'||segment==='india'||segment==='indonesia'){
  const id=trial||segment==='indonesia';
  const text=(trial?trialHtml:html).replaceAll('@@BASE@@',base).replaceAll('@@LANG@@',id?'id':'en').replaceAll('@@FIRST@@',id?'indonesia':'india')
    .replaceAll('@@INDIA_HASH@@',assets.india.sha).replaceAll('@@INDONESIA_HASH@@',trial?assets.id231.sha:assets.indonesia.sha);
  res.writeHead(200,{...headers,'Content-Type':'text/html; charset=utf-8','Content-Length':Buffer.byteLength(text),'Content-Security-Policy':"default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'"});
  res.end(head?undefined:text);return;
 }
 const item=Object.values(assets).find(entry=>entry.file===segment);
 if(!item){res.writeHead(404,headers);res.end();return}
 const url=new URL('./'+item.file,import.meta.url);
 try{
  const size=(await stat(url)).size;
  let start=0,end=size-1,status=200;
  const filename=item===assets.id231?item.file:item.file.replace('.apk','-2.5.3-23.apk');
  const hdr={...headers,'Content-Type':'application/vnd.android.package-archive','Content-Disposition':'attachment; filename="'+filename+'"','Accept-Ranges':'bytes','ETag':'"'+item.sha+'"'};
  if(req.headers.range&&(!req.headers['if-range']||req.headers['if-range']===hdr.ETag)){
   const m=/^bytes=([0-9]*)-([0-9]*)$/.exec(req.headers.range);
   if(m){start=m[1]?Number(m[1]):Math.max(0,size-Number(m[2]));if(m[1]&&m[2])end=Math.min(end,Number(m[2]))}
   if(!m||start>end||!Number.isSafeInteger(start)||!Number.isSafeInteger(end)){res.writeHead(416,{...headers,'Content-Range':'bytes */'+size});res.end();return}
   status=206;hdr['Content-Range']='bytes '+start+'-'+end+'/'+size;
  }
  res.writeHead(status,{...hdr,'Content-Length':end-start+1});
  if(head){res.end();return}
  await pipeline(createReadStream(url,{start,end}),res);
 }catch{if(!res.headersSent){res.writeHead(503,headers);res.end()}else res.destroy()}
}
