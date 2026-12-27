import http from 'node:http';
import {randomBytes} from 'node:crypto';
import {readFileSync,writeFileSync} from 'node:fs';
import {spawn} from 'node:child_process';

const key=()=>randomBytes(24).toString('hex');
const page=readFileSync(new URL('../app/src/main/assets/connect.html',import.meta.url));
const glossary=readFileSync(new URL('../app/src/main/assets/local-words.txt',import.meta.url),'utf8');
const appOrigin='https://appassets.androidplatform.net';
export function serve(secret, now=Date.now){
  const rooms=new Map();
  const creations=new Map();
  return http.createServer(async(req,res)=>{
    res.setHeader('Cache-Control','no-store');
    res.setHeader('Referrer-Policy','no-referrer');
    res.setHeader('X-Frame-Options','DENY');
    res.setHeader('X-Content-Type-Options','nosniff');
    res.setHeader('Access-Control-Allow-Origin',appOrigin);
    res.setHeader('Access-Control-Allow-Headers','content-type');
    res.setHeader('Access-Control-Allow-Methods','POST, OPTIONS');
    const reply=(status,data={})=>{res.writeHead(status,{'Content-Type':'application/json'});res.end(JSON.stringify(data))};
    if(req.method==='GET' && req.url==='/'){
      res.writeHead(200,{'Content-Type':'text/html; charset=utf-8',
        'Content-Security-Policy':"default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; connect-src 'self'; media-src blob:; frame-ancestors 'none'"});
      return res.end(page.toString().replace("/*LOCAL*/''",()=>JSON.stringify(glossary)));
    }
    if(req.method==='OPTIONS')return reply(204);
    if(req.url!=='/signal'||req.method!=='POST')return reply(404);
    try {
      let body='';
      for await(const part of req){body+=part;if(body.length>65536)return reply(413)}
      const {op,id,token,sdp,requestId,pairing,contact}=JSON.parse(body);
      for(const [k,v] of rooms)if(v.end<=now())rooms.delete(k);
      for(const [k,v] of creations)if(!rooms.has(v.id))creations.delete(k);
      const validKey=x=>typeof x==='string'&&/^[a-f0-9]{48}$/.test(x);
      if(op==='inbox'){
        if(!validKey(token))return reply(403);
        for(const [id,r] of rooms){
          if(r.contact===token&&!r.offer&&!r.declined)return reply(200,{id,guest:r.guest});
        }
        return reply(200);
      }
      if(op==='create'){
        if(token!==secret)return reply(403);
        if(contact!==undefined&&(!validKey(contact)||pairing))return reply(400);
        if(requestId!==undefined && (typeof requestId!=='string'||!/^[a-f0-9]{32}$/.test(requestId)))return reply(400);
        if(requestId&&creations.has(requestId))return reply(200,creations.get(requestId));
        if(contact)for(const [k,r] of rooms)if(r.contact===contact&&!r.offer)rooms.delete(k);
        if(rooms.size>=8)return reply(429);
        const id=key(),owner=key(),guest=key();
        rooms.set(id,{owner,guest,pairing:pairing===true,contact,end:now()+(contact?120000:600000)});
        const created={id,owner,guest};
        if(requestId)creations.set(requestId,created);
        return reply(200,created);
      }
      const room=rooms.get(id);
      if(!room)return reply(410);
      const host=token===room.owner;
      if(!host&&token!==room.guest)return reply(403);
      if(op==='close'&&host){rooms.delete(id);return reply(200)}
      if(room.pairing){
        if(op==='claim'&&!host&&!room.mailbox){
          room.mailbox=key();
          return reply(200,{mailbox:room.mailbox});
        }
        if(op==='pairStatus'&&host)return reply(200,{mailbox:room.mailbox});
        return reply(409);
      }
      if(op==='decline'&&!host&&room.contact&&!room.offer){
        room.declined=true;
        return reply(200);
      }
      if(room.declined)return host?reply(200,{declined:true}):reply(410);
      if(op==='poll')return reply(200,{sdp:(host?room.offer:room.answer)||null});
      const type=host?'answer':'offer';
      if(op!=='send'||typeof sdp!=='string'||!sdp.startsWith('v=0'))return reply(400);
      if(room[type]||(host&&!room.offer))return reply(409);
      room[type]=sdp;
      if(room.contact)room.end=now()+120000;
      return reply(200);
    }catch{return reply(400)}
  });
}
if(process.argv.includes('--render')){
  const secret=process.env.DENGAR_SETUP_KEY||'';
  if(!/^[a-f0-9]{48}$/.test(secret))throw Error('DENGAR_SETUP_KEY must be 48 lowercase hexadecimal characters');
  const port=Number(process.env.PORT||10000);
  if(!Number.isInteger(port)||port<1||port>65535)throw Error('Invalid PORT');
  serve(secret).listen(port,'0.0.0.0',()=>console.log('Dengar Connect is listening'));
}
if(process.argv.includes('--start')){
  const secret=key(),server=serve(secret);
  server.listen(47831,'127.0.0.1',()=>{
    const tunnel=spawn('.build/cloudflared.exe',['tunnel','--no-autoupdate','--protocol','http2','--url','http://127.0.0.1:47831'],{windowsHide:true});
    let ready=false,log='';
    tunnel.stderr.on('data',chunk=>{
      log=(log+chunk).slice(-10000);
      const url=log.match(/https:\/\/[a-z0-9-]+\.trycloudflare\.com/);
      if(url&&!ready){
        ready=true;
        writeFileSync('.build/connect-host.txt',url[0]+'#'+secret);
        console.log('Host setup saved in .build/connect-host.txt');
      }
    });
    tunnel.on('exit',()=>{server.close();process.exit(1)});
    process.on('exit',()=>tunnel.kill());
    setTimeout(()=>{tunnel.kill();server.close();},4*3600000);
  });
}
