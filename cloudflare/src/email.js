// Shared owner-managed email templates, rendered identically in previews and delivery.
// Provider credentials remain exclusively in Worker runtime secrets.
const defaults={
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
 const title=k=>({verify:"Email verification",reset:"Password reset",welcome:"Welcome",payment:"Payment confirmation",refund:"Refund update",expiry:"Membership expiry",test:"Test email"})[k];
 const get=async(env,key)=>(await db(env,"SELECT value FROM settings WHERE key=?",key).first())?.value;
 const safeName=v=>typeof v==="string"&&/^[\p{L}\p{N} .&_-]{1,60}$/u.test(v);
 const mailbox=env=>{const f=String(env.MAIL_FROM||"").trim(),m=f.match(/<([^<>]+)>$/);const address=m?m[1]:f;return /^[^\s@<>,]+@[^\s@<>,]+\.[^\s@<>,]+$/.test(address)&&address.length<=254?address:"";};
 const ready=env=>!!env.RESEND_API_KEY&&!!mailbox(env);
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
  const text=replace(t.body,vars),button=replace(t.button,vars);
  const safeLink=typeof link==="string"&&link.startsWith("https://japz-vision-pro.japztechnology.workers.dev/")?link:"";
  const action=preview?'<span style="display:inline-block;background:#e8c36a;color:#111;padding:12px 24px;border-radius:8px;font-weight:bold">'+E(button)+'</span>':safeLink?'<a href="'+E(safeLink)+'" style="display:inline-block;background:#e8c36a;color:#111;padding:12px 24px;border-radius:8px;text-decoration:none;font-weight:bold">'+E(button)+'</a>':"";
  const html='<div style="background:#111217;color:#f5f5f5;font-family:Arial,sans-serif;padding:24px;max-width:620px;margin:auto;border-radius:14px;border:1px solid #79633d"><div style="font-size:29px;color:#e8c36a;font-weight:bold;letter-spacing:3px">JAPZ</div><div style="font-size:13px;letter-spacing:3px;color:#eee">VISION PRO</div><hr style="border:0;border-top:1px solid #79633d;margin:20px 0"><h2 style="color:#e8c36a;font-size:21px">'+E(subject)+'</h2><div style="font-size:15px;line-height:1.6;white-space:pre-wrap;overflow-wrap:anywhere">'+E(text)+'</div><p style="margin:24px 0">'+action+'</p><p style="font-size:12px;color:#bbb">If you did not request this message, you may ignore it. Never share your password or verification link.</p><hr style="border:0;border-top:1px solid #555"><small style="color:#bbb">'+E(support)+' · JAPZ Vision Pro</small></div>';
  return {subject,html,text:text+(safeLink?"\n\n"+button+": "+safeLink:"")+"\n\nIf you did not request this message, ignore it.\n"+support};
 }
 async function send(env,k,u,link){
  if(!ready(env))return false;
  const message=await render(env,k,u,link),stored=await get(env,"mail_sender_name"),sender=safeName(stored)?stored:"JAPZ Vision Pro";
  let ok=false;
  try{const r=await fetch("https://api.resend.com/emails",{method:"POST",headers:{Authorization:"Bearer "+env.RESEND_API_KEY,"Content-Type":"application/json"},body:JSON.stringify({from:sender+" <"+mailbox(env)+">",to:[u.email],...message})});ok=r.ok;}catch{}
  await db(env,"INSERT INTO mail_log(recipient,kind,success,created_at) VALUES(?,?,?,?)",u.email,k,ok?1:0,now()).run();
  return ok;
 }
 const back=msg=>new Response(null,{status:303,headers:{Location:base+"&notice="+encodeURIComponent(msg),"Cache-Control":"no-store"}});
 async function view(env,s,url){
  const token=await csrf(s.token),k=has(url.searchParams.get("template"))?url.searchParams.get("template"):"verify",t=await template(env,k),name=await get(env,"mail_sender_name")||"JAPZ Vision Pro";
  const form=(action,inside,label)=>'<form method="post" action="/index.php?page=master"><input type="hidden" name="csrf" value="'+token+'"><input type="hidden" name="action" value="'+action+'"><input type="hidden" name="template" value="'+E(k)+'">'+inside+'<button>'+E(label)+'</button></form>';
  const field=(label,key,value,limit)=>'<label>'+label+'</label><input name="'+key+'" value="'+E(value)+'" required maxlength="'+limit+'">';
  const sample=await render(env,k,{name:"Example Customer",email:"customer@example.invalid"},"",true);
  const notice=String(url.searchParams.get("notice")||"").slice(0,160);
  const b='<p><a href="/index.php?page=master">← Master overview</a> · <a href="/index.php?page=master&amp;tab=mail">Delivery history</a></p>'+(notice?'<p class="notice">'+E(notice)+'</p>':"")+'<section><h2>Email settings</h2><p>Provider: Resend HTTPS API</p><p>Status: '+(ready(env)?"Credentials configured (test delivery to verify)":"Not configured")+'</p><p>Sender address: '+E(mailbox(env)||"Not configured")+'</p><p class="muted">Set RESEND_API_KEY and MAIL_FROM in Cloudflare Worker runtime secrets. No API key is stored or displayed here.</p>'+form("mail_sender",field("Sender display name","sender",name,60),"Save sender name")+form("mail_test",'<p>Send a real test email to your Primary Master email: '+E(s.u.email)+'</p>',"Send test email")+'</section><section><h2>Email templates</h2><nav class="menu">'+keys.map(x=>'<a class="'+(x===k?'selected':'')+'" href="/index.php?page=master&amp;tab=email&amp;template='+x+'">'+E(title(x))+'</a>').join("")+'</nav><p class="muted">Verification and reset templates are used by the live customer email flow. Welcome, payment, refund and expiry are saved templates only; automated triggers are not enabled. Variables: {{name}}, {{email}}, {{app}}, {{support}}.</p>'+form("mail_save",field("Subject","subject",t.subject,150)+'<label>Message</label><textarea name="body" required maxlength="3500" rows="8" style="width:100%;background:#111217;color:#eee;border:1px solid #63543c;border-radius:8px;padding:12px;font:inherit">'+E(t.body)+'</textarea>'+field("Button label","button",t.button,60),"Save template")+form("mail_restore","", "Restore default template")+'</section><section><h2>Preview — '+E(title(k))+'</h2><p>Subject: '+E(sample.subject)+'</p>'+sample.html+'<p class="muted">Sample data. Preview buttons are inactive; no email is sent.</p></section>';
  return page("Email settings",b);
 }
 async function mutate(env,s,f,req){
  const a=f.get("action");if(!["mail_sender","mail_save","mail_restore","mail_test"].includes(a))return null;
  if(a==="mail_test"){
   if(!ready(env))return back("Configure the provider credentials first.");
   if(!await rate(env,req,"master-email-test",3))return back("Test email limit reached. Try again later.");
   const ok=await send(env,"test",{name:s.u.name,email:s.u.email},"https://japz-vision-pro.japztechnology.workers.dev/");
   await db(env,"INSERT INTO audit(user_id,event,detail,created_at) VALUES(?,'Test email',?,?)",s.u.id,ok?"Provider accepted":"Delivery request failed",now()).run();
   return back(ok?"Test accepted by provider. Check your inbox.":"Test failed. Check provider configuration and delivery history.");
  }
  let key,value,detail;
  if(a==="mail_sender"){value=String(f.get("sender")||"").trim();if(!safeName(value))return back("Use a valid sender name.");key="mail_sender_name";detail="Sender name";}
  else{const k=f.get("template");if(!has(k))return back("Invalid template.");key="mail_template_"+k;detail=k;if(a==="mail_save"){const subject=String(f.get("subject")||"").trim(),body=String(f.get("body")||"").trim(),button=String(f.get("button")||"").trim();if(!valid(subject,body,button))return back("Check subject, message and button text.");value=JSON.stringify({subject,body,button});}}
  const q=a==="mail_restore"?db(env,"DELETE FROM settings WHERE key=?",key):db(env,"INSERT INTO settings(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value",key,value);
  await env.DB.batch([q,db(env,"INSERT INTO audit(user_id,event,detail,created_at) VALUES(?,'Email settings updated',?,?)",s.u.id,detail,now())]);
  const k=f.get("template");return new Response(null,{status:303,headers:{Location:base+(has(k)?"&template="+k:"")+"&notice=Changes%20saved","Cache-Control":"no-store"}});
 }
 return {ready,send,view,mutate,render};
}
