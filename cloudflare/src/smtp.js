// SMTP submission over verified TLS. No plaintext credential transmission, no port 25.
// The connect function is injectable for tests; only production calls import the Worker socket API.
const utf8=new TextEncoder();
const b64=s=>{let binary="";for(const b of utf8.encode(s))binary+=String.fromCharCode(b);return btoa(binary)};
const wrap=s=>b64(s).match(/.{1,76}/g)?.join("\r\n")||"";
export const addressOK=s=>typeof s==="string"&&s.length<=254&&/^[A-Za-z0-9.!#$%&'*+/=?^_{}|~-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$/.test(s);
const hostOK=h=>typeof h==="string"&&h.length<=253&&/^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z][a-z0-9-]{1,62}$/i.test(h);
export function smtpConfig(env,profile={}){
 const trusted=String(env.SMTP_HOST||"smtp.gmail.com").trim().toLowerCase();
 const host=String(profile.host||trusted).trim().toLowerCase(),port=Number(profile.port||env.SMTP_PORT||465);
 const user=String(profile.username||env.SMTP_USERNAME||"").trim(),from=String(profile.from||env.SMTP_FROM||user).trim();
 const password=env.SMTP_PASSWORD;
 const valid=hostOK(host)&&host===trusted&&(port===465||port===587)&&user.length>0&&user.length<=254&&!/[\r\n\0]/.test(user)&&addressOK(from);
 return {host,port,user,from,password,valid,ready:valid&&typeof password==="string"&&password.length>0&&password.length<=1024&&!/[\r\n\0]/.test(password)};
}
export function mime(message,from,name,to,stamp=new Date()){
 if(!addressOK(from)||!addressOK(to))throw new Error("Invalid mail address");
 const header=s=>"=?UTF-8?B?"+b64(String(s).replace(/[\r\n]/g," ").slice(0,200))+"?=";
 const boundary="japz_"+Array.from(crypto.getRandomValues(new Uint8Array(16)),x=>x.toString(16).padStart(2,"0")).join("");
 return ["From: "+header(name)+" <"+from+">","To: <"+to+">","Subject: "+header(message.subject),"Date: "+stamp.toUTCString(),"Message-ID: <"+boundary+"@"+from.split("@")[1]+">","MIME-Version: 1.0",'Content-Type: multipart/alternative; boundary="'+boundary+'"',"","--"+boundary,"Content-Type: text/plain; charset=UTF-8","Content-Transfer-Encoding: base64","",wrap(message.text),"--"+boundary,"Content-Type: text/html; charset=UTF-8","Content-Transfer-Encoding: base64","",wrap(message.html),"--"+boundary+"--",""].join("\r\n");
}
export async function sendSMTP(config,message,name,to,connector){
 if(!config.ready||!addressOK(to))throw new Error("SMTP configuration invalid");
 const connect=connector||(await import("cloudflare:sockets")).connect;
 let socket,reader,writer,buffer="",timedOut=false,timer;
 const close=()=>{try{socket?.close().catch(()=>{})}catch{}};
 const deadline=new Promise((_,reject)=>{timer=setTimeout(()=>{timedOut=true;close();reject(new Error("SMTP timeout"))},12000)});
 const race=p=>Promise.race([p,deadline]);
 function attach(){reader=socket.readable.getReader();writer=socket.writable.getWriter();buffer="";}
 async function reply(){
  let lines=[],size=0;
  while(true){
   let i=buffer.indexOf("\r\n");
   if(i<0){const r=await race(reader.read());if(r.done)throw new Error("SMTP connection closed");buffer+=new TextDecoder().decode(r.value);if(buffer.length>32768)throw new Error("SMTP reply too large");continue;}
   const line=buffer.slice(0,i);buffer=buffer.slice(i+2);size+=line.length;
   if(size>32768||!/^\d{3}[ -]/.test(line))throw new Error("Invalid SMTP reply");
   lines.push(line);
   if(line[3]===" ")return {code:Number(line.slice(0,3)),text:lines.join("\n")};
  }
 }
 const expect=(r,allowed)=>{if(!allowed.includes(r.code))throw new Error("SMTP rejected command ("+r.code+")");return r;};
 async function cmd(s,codes){await race(writer.write(utf8.encode(s+"\r\n")));return expect(await reply(),codes);}
 try{
  socket=connect({hostname:config.host,port:config.port},{secureTransport:config.port===465?"on":"starttls",allowHalfOpen:false});attach();
  expect(await reply(),[220]);let hello=await cmd("EHLO japz-vision-pro.workers.dev",[250]);
  if(config.port===587){
   if(!/^250[- ]STARTTLS\b/im.test(hello.text))throw new Error("SMTP server does not offer STARTTLS");
   await cmd("STARTTLS",[220]);if(buffer.length)throw new Error("Unexpected plaintext after STARTTLS");
   reader.releaseLock();writer.releaseLock();socket=socket.startTls();attach();hello=await cmd("EHLO japz-vision-pro.workers.dev",[250]);
  }
  const caps=hello.text.split("\n").filter(l=>/^250[- ]AUTH(?:[ =])/i.test(l)).join(" ");
  if(/\bPLAIN\b/i.test(caps)){await cmd("AUTH PLAIN "+b64("\0"+config.user+"\0"+config.password),[235]);}
  else if(/\bLOGIN\b/i.test(caps)){await cmd("AUTH LOGIN",[334]);await cmd(b64(config.user),[334]);await cmd(b64(config.password),[235]);}
  else throw new Error("SMTP server does not offer supported password authentication");
  await cmd("MAIL FROM:<"+config.from+">",[250]);await cmd("RCPT TO:<"+to+">",[250,251]);await cmd("DATA",[354]);
  const body=mime(message,config.from,name,to).replace(/(^|\r\n)\./g,"$1..");
  await race(writer.write(utf8.encode(body+"\r\n.\r\n")));expect(await reply(),[250]);
  // Once the message is accepted, a failed QUIT must not report delivery failure.
  try{await cmd("QUIT",[221])}catch{}
  return true;
 }finally{clearTimeout(timer);if(!timedOut){try{reader?.releaseLock()}catch{}try{writer?.releaseLock()}catch{}}close();}
}
