import {smtpConfig,sendSMTP} from "./smtp.js";
import {BRAND_IMAGE} from "./brand.js";
// Shared owner-managed email templates, rendered identically in previews and delivery.
// Provider credentials remain exclusively in Worker runtime secrets.
const defaults={
 reset_otp:["Your JAPZ password reset code","Hello {{name}},\n\nUse the one-time security code below to reset your password. It expires in 10 minutes. Do not share it with anyone.","Security code"],
 verify:["Verify your JAPZ account","Hello {{name}},\n\nWelcome to JAPZ Vision Pro. Verify your email address to activate your account.\n\nThis link expires in 30 minutes.","Verify email"],
 reset:["Reset your JAPZ password","Hello {{name}},\n\nWe received a password reset request. Use the button below to choose a new password.\n\nThis link expires in 30 minutes.","Reset password"],
 welcome:["Welcome to JAPZ Vision Pro","Hello {{name}},\n\nWelcome to your secure camera workspace.","Open JAPZ Vision Pro"],
 payment:["JAPZ payment confirmation","Hello {{name}},\n\nYour payment has been recorded. Check your account for membership details.","View account"],
 refund:["JAPZ refund update","Hello {{name}},\n\nYour refund record has been updated. Contact support if you have questions.","View account"],
 expiry:["Your JAPZ membership","Hello {{name}},\n\nCheck your account for the latest membership expiry date.","View membership"],
 test:["JAPZ email delivery test","Hello {{name}},\n\nThis is a test of the JAPZ Vision Pro email service.","Open JAPZ Vision Pro"]
};
export function emailModule({db,esc,now,page,csrf,rate}){
 const base="/index.php?page=master&tab=email",E=esc;
 const keys=Object.keys(defaults),has=k=>Object.hasOwn(defaults,k);
 const title=k=>({verify:"Email verification",reset:"Password reset",reset_otp:"Password reset OTP",welcome:"Welcome",payment:"Payment confirmation",refund:"Refund update",expiry:"Membership expiry",test:"Test email"})[k];
 const get=async(env,key)=>(await db(env,"SELECT value FROM settings WHERE key=?",key).first())?.value;
 const safeName=v=>typeof v==="string"&&/^[\p{L}\p{N} .&_-]{1,60}$/u.test(v);
 const mailbox=env=>{const f=String(env.MAIL_FROM||"").trim(),m=f.match(/<([^<>]+)>$/);const address=m?m[1]:f;return /^[^\s@<>,]+@[^\s@<>,]+\.[^\s@<>,]+$/.test(address)&&address.length<=254?address:"";};
 async function profile(env){
  let p={};try{p=JSON.parse(await get(env,"mail_smtp_profile")||"{}")||{};}catch{}
  const mode=p.mode==="smtp"||p.mode==="resend"?p.mode:env.SMTP_PASSWORD?"smtp":"resend";
  const smtp=smtpConfig(env,p);
  return {mode,smtp,ready:mode==="smtp"?smtp.ready:!!env.RESEND_API_KEY&&!!mailbox(env)};
 }
 const ready=async env=>env.LOCAL_WORKSPACE!=="1"&&(await profile(env)).ready;
 const valid=(subject,body,button)=>subject.length>0&&subject.length<=150&&!/[\r\n]/.test(subject)&&body.length>0&&body.length<=3500&&button.length>0&&button.length<=60&&!/[\r\n]/.test(button);
 async function template(env,k){
  if(!has(k))k="test";const saved=await get(env,"mail_template_"+k);
  try{const v=JSON.parse(saved||"null");if(v&&typeof v.subject==="string"&&typeof v.body==="string"&&typeof v.button==="string"&&valid(v.subject,v.body,v.button))return v;}catch{}
  const [subject,body,button]=defaults[k];return {subject,body,button};
 }
 function replace(v,vars){return v.replace(/\{\{(name|email|app|support)\}\}/g,(_,k)=>String(vars[k]||""))}
 async function render(env,k,u,link,preview=false,override=null){
  const t=override||await template(env,k),support=await get(env,"support_email")||"Contact JAPZ support",vars={name:u.name||"Customer",email:u.email||"",app:"JAPZ Vision Pro",support};
  const subject=replace(t.subject,vars).replace(/[\r\n]+/g," ").slice(0,200);
  const text=replace(t.body,vars),button=replace(t.button,vars),otp=k==="reset_otp"?(preview?"123456":String(u.otp||"")):"";
  const safeLink=typeof link==="string"&&link.startsWith("https://japz-vision-pro.japztechnology.workers.dev/")?link:"";
  const theme=t.theme==="light"?"light":t.theme==="minimal"?"minimal":"luxury";
  const palettes={luxury:{outer:"#101114",card:"#202126",text:"#f7f4ed",muted:"#d1c6ae",gold:"#f0c86c",line:"#806637",head:"#191712"},light:{outer:"#f1ede4",card:"#ffffff",text:"#28241e",muted:"#625847",gold:"#a47829",line:"#d9c291",head:"#1b1915"},minimal:{outer:"#e9ebef",card:"#ffffff",text:"#20242b",muted:"#626975",gold:"#936a24",line:"#d4d7df",head:"#171a20"}};
  const c=palettes[theme],logo=preview?BRAND_IMAGE:"https://japz-vision-pro.japztechnology.workers.dev/brand/logo.webp";
  const action=k==="reset_otp"?'<div style="background:'+c.head+';color:#f0c86c;border:1px solid '+c.line+';border-radius:12px;padding:22px;font-size:36px;font-weight:bold;letter-spacing:8px">'+E(otp)+'</div><p style="color:'+c.muted+';font-size:12px">ONE-TIME CODE · EXPIRES IN 10 MINUTES</p>':preview?'<span style="display:inline-block;background:#e8c36a;color:#111;padding:12px 24px;border-radius:8px;font-weight:bold">'+E(button)+'</span>':safeLink?'<a href="'+E(safeLink)+'" style="display:inline-block;background:#e8c36a;color:#111;padding:12px 24px;border-radius:8px;text-decoration:none;font-weight:bold">'+E(button)+'</a>':"";
  const html='<div style="background:'+c.outer+';padding:20px 10px;font-family:Arial,Helvetica,sans-serif"><table role="presentation" width="100%" cellspacing="0" cellpadding="0" style="max-width:600px;margin:auto;border:1px solid '+c.line+';border-radius:18px;background:'+c.card+';overflow:hidden"><tr><td align="center" style="background:'+c.head+';padding:26px 18px;border-bottom:3px solid #c49b48"><img src="'+E(logo)+'" alt="JAPZ Vision Pro" width="96" height="96" style="display:block;margin:0 auto 10px;border:0;border-radius:50%;object-fit:contain"><div style="font-size:30px;font-weight:bold;letter-spacing:5px;color:#f0c86c">JAPZ</div><div style="font-size:12px;font-weight:bold;letter-spacing:4px;color:#ffffff;margin-top:4px">VISION PRO</div><div style="color:#d0bc96;font-size:10px;letter-spacing:2px;margin-top:12px">SECURE CAMERA WORKSPACE</div></td></tr><tr><td style="padding:30px 25px;color:'+c.text+'"><div style="font-size:11px;font-weight:bold;letter-spacing:2px;color:'+c.gold+';margin-bottom:12px">'+E(title(k).toUpperCase())+'</div><h2 style="color:'+c.gold+';font-size:24px;line-height:1.3;margin:0 0 20px">'+E(subject)+'</h2><div style="font-size:15px;line-height:1.75;white-space:pre-wrap;overflow-wrap:anywhere;color:'+c.text+'">'+E(text)+'</div><div style="text-align:center;margin:26px 0">'+action+'</div><div style="padding:14px;border:1px solid '+c.line+';border-radius:10px;color:'+c.muted+';font-size:12px;line-height:1.6">SECURITY NOTICE<br>If you did not request this message, you may ignore it. Never share your password, security code or verification link.</div></td></tr><tr><td align="center" style="padding:22px;border-top:1px solid '+c.line+';color:'+c.muted+';font-size:12px;line-height:1.7"><strong style="color:'+c.gold+'">JAPZ VISION PRO</strong><br>'+E(support)+'<br>Security · Privacy · Reliability</td></tr></table></div>';
  return {subject,html,text:text+(otp?"\n\nSecurity code: "+otp+"\nExpires in 10 minutes.":"")+(safeLink?"\n\n"+button+": "+safeLink:"")+"\n\nIf you did not request this message, ignore it.\n"+support};
 }
 async function send(env,k,u,link){
  if(env.LOCAL_WORKSPACE==="1")return false;
  const p=await profile(env);if(!p.ready)return false;
  const message=await render(env,k,u,link),stored=await get(env,"mail_sender_name"),sender=safeName(stored)?stored:"JAPZ Vision Pro";
  let ok=false;
  try{if(p.mode==="smtp"){ok=await sendSMTP(p.smtp,message,sender,u.email);}else{const r=await fetch("https://api.resend.com/emails",{method:"POST",headers:{Authorization:"Bearer "+env.RESEND_API_KEY,"Content-Type":"application/json"},body:JSON.stringify({from:sender+" <"+mailbox(env)+">",to:[u.email],...message})});ok=r.ok;}}catch{}
  await db(env,"INSERT INTO mail_log(recipient,kind,success,created_at) VALUES(?,?,?,?)",u.email,k,ok?1:0,now()).run();
  return ok;
 }
 const back=msg=>new Response(null,{status:303,headers:{Location:base+"&notice="+encodeURIComponent(msg),"Cache-Control":"no-store"}});
 async function view(env,s,url){
  const token=await csrf(s.token),k=has(url.searchParams.get("template"))?url.searchParams.get("template"):"verify",t=await template(env,k),name=await get(env,"mail_sender_name")||"JAPZ Vision Pro";
  const form=(action,inside,label)=>'<form method="post" action="/index.php?page=master"><input type="hidden" name="csrf" value="'+token+'"><input type="hidden" name="action" value="'+action+'"><input type="hidden" name="template" value="'+E(k)+'">'+inside+'<button>'+E(label)+'</button></form>';
  const field=(label,key,value,limit,required=true)=>'<label>'+label+'</label><input name="'+key+'" value="'+E(value)+'" '+(required?"required ":"")+'maxlength="'+limit+'">';
  const p=await profile(env);
  const sample=await render(env,k,{name:"Example Customer",email:"customer@example.invalid"},"",true);
  const notice=String(url.searchParams.get("notice")||"").slice(0,160);
  const opt=(key,label,values,selected)=>'<label>'+E(label)+'</label><select name="'+key+'">'+values.map(([id,v])=>'<option value="'+E(id)+'"'+(String(id)===String(selected)?' selected':'')+'>'+E(v)+'</option>').join("")+'</select>';
  const trusted=String(env.SMTP_HOST||"smtp.gmail.com").trim().toLowerCase();
  const b='<div class="mailhero"><div><small>COMMUNICATIONS / ADMINISTRATION</small><h2>Email management</h2><p>SMTP configuration, branded messages and delivery monitoring.</p></div><div><a href="/index.php?page=master">Master overview</a> · <a href="/index.php?page=master&amp;tab=mail">Delivery history</a></div></div>'+(notice?'<p class="notice">'+E(notice)+'</p>':"")+'<section><h2>SMTP &amp; email settings</h2><p>Status: '+(p.ready?"Credentials configured — send a test to verify":"Not configured")+'</p>'+form("mail_smtp",opt("mode","Delivery method",[["smtp","SMTP (TLS / STARTTLS)"],["resend","Resend HTTPS API"]],p.mode)+'<div class="form-grid">'+field("SMTP server / host","host",p.smtp.host,253)+opt("port","SMTP port / encryption",[["465","465 — SSL / TLS"],["587","587 — STARTTLS"]],p.smtp.port)+field("SMTP username","username",p.smtp.user,254,false)+field("From email","from",p.smtp.from,254,false)+'</div><label>SMTP password</label><input type="password" value="'+(env.SMTP_PASSWORD?"configured-secret":"")+'" placeholder="Set SMTP_PASSWORD in Cloudflare Secrets" readonly autocomplete="off"><p class="muted">The actual password is never displayed. Trusted host: '+E(trusted)+'. To change providers, update SMTP_HOST and SMTP_PASSWORD in Cloudflare Worker runtime secrets first. Port 25 and unencrypted SMTP are not supported. For Resend, set RESEND_API_KEY and MAIL_FROM instead.</p>',"Save mail configuration")+form("mail_sender",field("Sender display name","sender",name,60),"Save sender name")+form("mail_test",'<p>Send a real test message to the Primary Master email: '+E(s.u.email)+'</p>',"Send test email")+'</section><div class="mailworkspace"><section><h2>Email templates</h2><nav class="menu">'+keys.map(x=>'<a class="'+(x===k?'selected':'')+'" href="/index.php?page=master&amp;tab=email&amp;template='+x+'">'+E(title(x))+'</a>').join("")+'</nav><p class="muted">Variables: {{name}}, {{email}}, {{app}}, {{support}}. Verification, reset and OTP use these live templates when customer email is enabled. Other templates are saved designs; automatic triggers are not enabled.</p>'+form("mail_save",field("Subject","subject",t.subject,150)+opt("theme","Template design",[["luxury","Signature · Black & Gold"],["light","Executive · White & Gold"],["minimal","Studio · Clean & Modern"]],t.theme||"luxury")+'<label>Message</label><textarea name="body" required maxlength="3500" rows="8" style="width:100%;background:#111217;color:#eee;border:1px solid #63543c;border-radius:8px;padding:12px;font:inherit">'+E(t.body)+'</textarea>'+field("Button label","button",t.button,60),"Save template & refresh preview")+form("mail_restore","", "Restore default template")+'</section><section><h2>Preview — '+E(title(k))+'</h2><p>Subject: '+E(sample.subject)+'</p>'+sample.html+'<p class="muted">Sample data. Preview buttons are inactive. Nothing is sent.</p></section></div>';
  return page("Email settings",b);
 }
 async function mutate(env,s,f,req){
  const a=f.get("action");if(!["mail_sender","mail_save","mail_restore","mail_test","mail_smtp"].includes(a))return null;
  if(a==="mail_test"){
   if(!await ready(env))return back("Configure the provider credentials first.");
   if(!await rate(env,req,"master-email-test",3))return back("Test email limit reached. Try again later.");
   const ok=await send(env,"test",{name:s.u.name,email:s.u.email},"https://japz-vision-pro.japztechnology.workers.dev/");
   await db(env,"INSERT INTO audit(user_id,event,detail,created_at) VALUES(?,'Test email',?,?)",s.u.id,ok?"Provider accepted":"Delivery request failed",now()).run();
   return back(ok?"Test accepted by provider. Check your inbox.":"Test failed. Check provider configuration and delivery history.");
  }
  let key,value,detail;
  if(a==="mail_smtp"){const mode=f.get("mode"),host=String(f.get("host")||"").trim().toLowerCase(),port=Number(f.get("port")),username=String(f.get("username")||"").trim(),from=String(f.get("from")||"").trim();const settings={mode,host,port,username,from};if(!["smtp","resend"].includes(mode)||(mode==="smtp"&&!smtpConfig(env,settings).valid))return back("Invalid SMTP configuration. Check trusted host, port, username and sender email.");key="mail_smtp_profile";value=JSON.stringify(settings);detail="Mail transport settings";}
  else if(a==="mail_sender"){value=String(f.get("sender")||"").trim();if(!safeName(value))return back("Use a valid sender name.");key="mail_sender_name";detail="Sender name";}
  else{const k=f.get("template");if(!has(k))return back("Invalid template.");key="mail_template_"+k;detail=k;if(a==="mail_save"){const subject=String(f.get("subject")||"").trim(),body=String(f.get("body")||"").trim(),button=String(f.get("button")||"").trim();if(!valid(subject,body,button))return back("Check subject, message and button text.");const theme=["luxury","light","minimal"].includes(f.get("theme"))?f.get("theme"):"luxury";value=JSON.stringify({subject,body,button,theme});}}
  const q=a==="mail_restore"?db(env,"DELETE FROM settings WHERE key=?",key):db(env,"INSERT INTO settings(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value",key,value);
  await env.DB.batch([q,db(env,"INSERT INTO audit(user_id,event,detail,created_at) VALUES(?,'Email settings updated',?,?)",s.u.id,detail,now())]);
  const k=f.get("template");return new Response(null,{status:303,headers:{Location:base+(has(k)?"&template="+k:"")+"&notice=Changes%20saved","Cache-Control":"no-store"}});
 }
 return {ready,send,view,mutate,render};
}
