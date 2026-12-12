import {recoveryCodes} from "./recovery.js";
import {BRAND_IMAGE} from "./brand.js";
// Cloud customer service. Deliberately separate from owner/admin sessions.
export function customers({db,esc,now,random,hash,page,json,rate,ownerEmail,email,configured}){
 const origin="https://japz-vision-pro.japztechnology.workers.dev",enc=new TextEncoder();
 const emailOf=x=>String(x??"").trim().toLowerCase();
 const validEmail=e=>e.length<=254&&/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(e);
 const validPassword=p=>typeof p==="string"&&p.length>=12&&p.length<=128&&!p.includes("\u0000");
 const compatiblePassword=p=>typeof p==="string"&&p.length>=8&&p.length<=128&&!p.includes("\u0000");
 const hex=b=>Array.from(new Uint8Array(b),x=>x.toString(16).padStart(2,"0")).join("");
 // No additional runtime variables are required once the owner is configured.
 // Preserve legacy peppered hashes. New accounts use a unique salt and PBKDF2
 // when the optional original pepper is absent. Never substitute a wrong key.
 const pepperReady=env=>typeof env.CUSTOMER_PEPPER==="string"&&/^[a-f0-9]{64}$/.test(env.CUSTOMER_PEPPER);
 const enabled=env=>configured(env)&&!!env.DB;
 const mailReady=async env=>enabled(env)&&await email.ready(env);
 const keyOf=async(env,p,salt,version)=>{
  let pre=enc.encode(p);
  if(version==="p1"){
   if(!pepperReady(env))throw new Error("Legacy customer key unavailable");
   const pepper=await crypto.subtle.importKey("raw",enc.encode(env.CUSTOMER_PEPPER),{name:"HMAC",hash:"SHA-256"},false,["sign"]);
   pre=await crypto.subtle.sign("HMAC",pepper,pre);
  }
  const key=await crypto.subtle.importKey("raw",pre,"PBKDF2",false,["deriveBits"]);
  return hex(await crypto.subtle.deriveBits({name:"PBKDF2",hash:"SHA-256",salt:enc.encode(salt),iterations:100000},key,256));
 };
 const passwordHash=async(env,p)=>{const salt=random(),version=pepperReady(env)?"p1":"p2";return version+":"+salt+":"+await keyOf(env,p,salt,version)};
 async function passwordOK(env,p,stored){
  const parts=String(stored||"").split(":");
  if(parts.length!==3||!["p1","p2"].includes(parts[0])||!/^[a-f0-9]{64}$/.test(parts[1]||"")||!/^[a-f0-9]{64}$/.test(parts[2]||"")||(parts[0]==="p1"&&!pepperReady(env)))return false;
  const actual=await keyOf(env,p,parts[1],parts[0]);let diff=0;
  for(let i=0;i<64;i++)diff|=actual.charCodeAt(i)^parts[2].charCodeAt(i);
  return diff===0;
 }
 const otp=recoveryCodes({db,now,rate});
 async function otpRequest(env,req,d){
  if(!await mailReady(env))return json({error:"Email service unavailable"},503);
  const address=emailOf(d.email);if(!validEmail(address))return json({error:"Invalid email"},400);
  if(!await otp.allowed(env,req,"customer","request",address,3))return json({error:"Too many requests"},429);
  const u=await db(env,"SELECT id,email,name,auth_epoch,password_hash FROM users WHERE email=? AND role='customer' AND enabled=1 AND verified=1 AND deleted_at IS NULL",address).first();
  if(u&&/^p[12]:/.test(u.password_hash)){const code=otp.code(),h=await otp.digest(env,"customer",address,code);await env.DB.batch([db(env,"DELETE FROM tokens WHERE user_id=? AND purpose='reset-otp'",u.id),db(env,"INSERT INTO tokens(hash,user_id,purpose,expires,epoch) VALUES(?,?,'reset-otp',?,?)",h,u.id,now()+600,u.auth_epoch)]);if(!await email.send(env,"reset_otp",{...u,otp:code},""))await db(env,"DELETE FROM tokens WHERE hash=? AND purpose='reset-otp'",h).run();}
  return json({message:"If eligible, a six-digit code has been sent. It expires in 10 minutes."});
 }
 async function otpReset(env,req,d){
  const address=emailOf(d.email);if(!validEmail(address)||!/^\d{6}$/.test(d.code||"")||!validPassword(d.password)||d.password!==d.password_confirm)return json({error:"Enter a valid code and matching passwords"},400);
  if(!await otp.allowed(env,req,"customer","confirm",address,5))return json({error:"Too many attempts"},429);
  const h=await otp.digest(env,"customer",address,d.code),t=now(),u=await db(env,"SELECT u.id,u.auth_epoch FROM users u JOIN tokens t ON t.user_id=u.id WHERE u.email=? AND u.role='customer' AND u.enabled=1 AND u.verified=1 AND u.deleted_at IS NULL AND t.hash=? AND t.purpose='reset-otp' AND t.expires>=? AND t.epoch=u.auth_epoch",address,h,t).first();
  if(!u)return json({error:"Invalid or expired code"},400);
  const ph=await passwordHash(env,d.password),r=await env.DB.batch([db(env,"UPDATE users SET password_hash=?,auth_epoch=auth_epoch+1 WHERE id=? AND auth_epoch=? AND role='customer' AND enabled=1 AND verified=1 AND deleted_at IS NULL AND EXISTS(SELECT 1 FROM tokens WHERE hash=? AND purpose='reset-otp' AND expires>=?)",ph,u.id,u.auth_epoch,h,now()),db(env,"DELETE FROM tokens WHERE hash=? AND purpose='reset-otp'",h)]);
  return r[0].meta.changes?json({message:"Password changed. Sign in again."}):json({error:"Invalid or expired code"},400);
 }
 const userFields="id,email,name,role,enabled,verified,created_at,last_login,platform,app_version,plan_id,expires_at";
 const publicUser=async(env,id)=>db(env,"SELECT "+userFields+" FROM users WHERE id=? AND role='customer' AND deleted_at IS NULL",id).first();
 async function token(env,u,purpose,ttl){
  const raw=random(),digest=await hash(raw);
  await db(env,"INSERT INTO tokens(hash,user_id,purpose,expires,epoch) VALUES(?,?,?,?,?)",digest,u.id,purpose,now()+ttl,u.auth_epoch).run();
  return raw;
 }
 async function mail(env,u,purpose){
  if(!await mailReady(env))return false;
  const raw=await token(env,u,purpose,1800),link=origin+"/index.php?page="+purpose+"&token="+raw;
  return email.send(env,purpose,u,link);
 }
 async function session(env,req){
  const raw=(req.headers.get("Authorization")||"").match(/^Bearer ([a-f0-9]{64})$/)?.[1];
  if(!raw)return null;
  const digest=await hash(raw);
  const u=await db(env,"SELECT u.id,u.email,u.name,u.role,u.enabled,u.verified,u.plan_id,u.expires_at FROM tokens t JOIN users u ON u.id=t.user_id WHERE t.hash=? AND t.purpose='api' AND t.expires>=? AND t.epoch=u.auth_epoch AND u.role='customer' AND u.enabled=1 AND u.verified=1 AND u.deleted_at IS NULL",digest,now()).first();
  return u?{u,digest}:null;
 }
 async function login(env,req,d){
  const email=emailOf(d.email),password=d.password;
  if(!await rate(env,req,"customer-login",12))return json({error:"Too many attempts"},429);
  if(!validEmail(email)||!compatiblePassword(password))return json({error:"Sign-in failed"},403);
  const u=await db(env,"SELECT * FROM users WHERE email=? AND role='customer' AND enabled=1 AND verified=1 AND deleted_at IS NULL",email).first();
  if(!u||!await passwordOK(env,password,u.password_hash))return json({error:"Sign-in failed"},403);
  const platform=["android","windows","web"].includes(d.platform)?d.platform:"other",version=/^[a-zA-Z0-9._-]{1,30}$/.test(d.version||"")?d.version:"";
  const raw=await token(env,u,"api",86400);
  await env.DB.batch([db(env,"UPDATE users SET last_login=?,platform=?,app_version=? WHERE id=?",now(),platform,version,u.id),db(env,"INSERT INTO audit(user_id,event,detail,created_at) VALUES(?,'Customer login',?,?)",u.id,platform+" "+version,now())]);
  return json({token:raw,expires_in:86400,user:await publicUser(env,u.id)});
 }
 async function register(env,req,d,legacy=false){
  if(!await mailReady(env))return json({error:"Public registration is unavailable"},503);
  if(!await rate(env,req,"customer-register",3))return json({error:"Too many attempts"},429);
  const email=emailOf(d.email),name=String(d.name||"").trim(),password=d.password;
  if(!validEmail(email)||email===ownerEmail(env)||!name||name.length>100||!(legacy?compatiblePassword(password):validPassword(password)))return json({error:legacy?"Enter a valid email, name and 8-character or longer password":"Enter a valid email, name and 12-character or longer password"},400);
  const ph=await passwordHash(env,password);
  const result=await db(env,"INSERT OR IGNORE INTO users(email,name,password_hash,role,enabled,verified,created_at) VALUES(?,?,?,'customer',1,0,?)",email,name,ph,now()).run();
  if(result.meta.changes){const u=await db(env,"SELECT * FROM users WHERE email=? AND role='customer'",email).first();if(u){if(legacy)await db(env,"INSERT INTO audit(user_id,event,detail,created_at) VALUES(?,'Customer activation requested',?,?)",u.id,"Existing credentials requested; email verification required",now()).run();await mail(env,u,"verify");}}
  return json({message:"If eligible, a verification email will be sent."},201);
 }
 async function requestLink(env,req,d,purpose){
  if(!await mailReady(env))return json({error:"Email service unavailable"},503);
  if(!await rate(env,req,"customer-"+purpose,4))return json({error:"Too many attempts"},429);
  const email=emailOf(d.email);
  if(validEmail(email)){const u=await db(env,"SELECT * FROM users WHERE email=? AND role='customer' AND enabled=1 AND deleted_at IS NULL AND verified=?",email,purpose==="verify"?0:1).first();if(u&&/^p[12]:/.test(String(u.password_hash)))await mail(env,u,purpose);}
  return json({message:"If eligible, an email will be sent."});
 }
 async function api(env,req,url){
  if(!enabled(env))return json({error:"Customer service not enabled"},503);
  if(req.method!=="POST")return json({error:"POST required"},405);
  if(!/^application\/json(?:;|$)/i.test(req.headers.get("Content-Type")||""))return json({error:"JSON required"},415);
  const raw=await req.text();if(raw.length>16384)return json({error:"Request too large"},413);
  let d;try{d=JSON.parse(raw)}catch{return json({error:"Invalid JSON"},400)}
  if(!d||typeof d!=="object"||Array.isArray(d))return json({error:"Invalid request"},400);
  const action=url.searchParams.get("action");
  if(action==="reset-otp-request")return otpRequest(env,req,d);
  if(action==="reset-otp-confirm")return otpReset(env,req,d);
  if(action==="login")return login(env,req,d);
  if(action==="register")return register(env,req,d);
  if(action==="activate-existing")return register(env,req,d,true);
  if(action==="verify-request"||action==="reset-request")return requestLink(env,req,d,action==="verify-request"?"verify":"reset");
  const s=await session(env,req);if(!s)return json({error:"Session expired or account unavailable"},401);
  if(action==="me")return json({user:s.u,membership_active:Number(s.u.expires_at)>now(),payments_enabled:false});
  if(action==="logout"){await db(env,"DELETE FROM tokens WHERE hash=? AND purpose='api'",s.digest).run();return json({ok:true});}
  if(action==="plans")return json({payments_enabled:false,plans:(await db(env,"SELECT id,name,currency,amount_minor,days,country FROM plans WHERE enabled=1 ORDER BY currency,amount_minor LIMIT 200").all()).results,checkout_url:"",bank_instructions:""});
  if(action==="payments")return json({payments:(await db(env,"SELECT p.id,p.amount_minor,p.currency,p.days,p.reference,p.status,p.created_at,p.reviewed_at,l.name AS plan FROM payment_requests p JOIN plans l ON p.plan_id=l.id WHERE p.user_id=? ORDER BY p.id DESC LIMIT 100",s.u.id).all()).results});
  if(action==="refund-request"){
   const id=Number(d.id);if(!Number.isSafeInteger(id)||id<1)return json({error:"Invalid payment"},400);
   const r=await db(env,"UPDATE payment_requests SET status='refund_requested' WHERE id=? AND user_id=? AND status='approved'",id,s.u.id).run();
   return r.meta.changes?json({ok:true}):json({error:"Refund not eligible"},409);
  }
  return json({error:"Operation unavailable"},400);
 }
 function form(p,fields,label){return '<form method="post" action="/index.php?page='+p+'">'+fields+'<button>'+label+'</button></form>'}
 const input=(label,name,type="text",value="")=>'<label for="customer-'+name+'">'+esc(label)+'</label><input id="customer-'+name+'" required name="'+name+'" type="'+type+'" value="'+esc(value)+'" autocomplete="'+(type==="password"?"new-password":type==="email"?"email":"name")+'" maxlength="'+(type==="password"?128:254)+'"'+(type==="password"?' minlength="12"':'')+'>';
 function authCard(title,caption,body){return '<div class="auth-shell"><img class="auth-logo" alt="JAPZ Vision Pro" src="'+BRAND_IMAGE+'"><div class="auth-mark">JAPZ · VISION PRO</div><section class="auth-card"><div class="auth-mark">CUSTOMER ACCOUNT</div><h2 class="auth-title">'+esc(title)+'</h2><p class="auth-copy">'+esc(caption)+'</p>'+body+'</section><p class="auth-footer">Open the JAPZ Vision Pro app to sign in after completing your request. Your account is activated only after email ownership and password verification.</p></div>'}
 async function web(env,req,url){
  if(!enabled(env))return page("Customer service",authCard("Online account unavailable","The customer account service is not enabled. Contact JAPZ support.",""),503);
  const p=url.searchParams.get("page");
  if(!["register","forgot","resend","verify","reset"].includes(p))return json({error:"Unknown operation"},404);
  if(!await mailReady(env))return page("Email unavailable",authCard("Email service unavailable","Email registration and recovery require a configured mail service. Contact JAPZ support.",""),503);
  const rawToken=url.searchParams.get("token")||"";
  if(req.method==="GET"){
   if(p==="register")return page("Customer registration",authCard("Create account","Create your secure online camera account.",form(p,input("Full name","name")+input("Email address","email","email")+input("Password (12 characters minimum)","password","password"),"Create account")));
   if(p==="forgot"||p==="resend")return page("Customer email",authCard(p==="forgot"?"Reset password":"Resend verification",p==="forgot"?"Request a secure password reset link.":"Request a new verification email.",form(p,input("Email address","email","email"),"Send email")));
   if(!/^[a-f0-9]{64}$/.test(rawToken))return page("Invalid link",authCard("Invalid or expired link","Request a new link from the JAPZ app.",""),400);
   return page("Confirm account action",authCard(p==="verify"?"Verify email":"Choose new password","Complete your account security request.",form(p,'<input type="hidden" name="token" value="'+rawToken+'">'+(p==="reset"?input("New password (12 characters minimum)","password","password"):'<label for="verify-password">Confirm your JAPZ password</label><input id="verify-password" name="password" type="password" required minlength="8" maxlength="128" autocomplete="current-password">'),"Confirm")));
  }
  if(req.method!=="POST")return json({error:"Method not allowed"},405);
  const o=req.headers.get("Origin");if((o&&o!=="null"&&o!==url.origin)||req.headers.get("Sec-Fetch-Site")==="cross-site")return json({error:"Origin rejected"},403);
  if(!/^application\/x-www-form-urlencoded(?:;|$)/i.test(req.headers.get("Content-Type")||""))return json({error:"Unsupported content type"},415);
  const raw=await req.text();if(raw.length>4096)return json({error:"Request too large"},413);
  const d=Object.fromEntries(new URLSearchParams(raw));
  if(p==="register"||p==="forgot"||p==="resend"){
   const r=p==="register"?await register(env,req,d):await requestLink(env,req,d,p==="forgot"?"reset":"verify");
   const result=await r.json();return page("JAPZ customer",'<section>'+esc(result.message||result.error)+'</section>',r.status);
  }
  if(!await rate(env,req,"customer-link-confirm",10))return page("Rate limit","<section>Too many attempts.</section>",429);
  if(!/^[a-f0-9]{64}$/.test(d.token||"")||(p==="reset"&&!validPassword(d.password))||(p==="verify"&&!compatiblePassword(d.password)))return page("Invalid request","<section>Invalid link or password.</section>",400);
  const digest=await hash(d.token),t=now(),u=await db(env,"SELECT u.id,u.auth_epoch,u.verified,u.password_hash FROM users u JOIN tokens t ON t.user_id=u.id WHERE t.hash=? AND t.purpose=? AND t.expires>=? AND t.epoch=u.auth_epoch AND u.role='customer' AND u.enabled=1 AND u.deleted_at IS NULL",digest,p,t).first();
  if(!u)return page("Invalid link","<section>Link expired or already used.</section>",400);
  if(p==="verify"&&(u.verified||!await passwordOK(env,d.password,u.password_hash)))return page("Verification unsuccessful",authCard("Verification unsuccessful","Enter the same password used to create your account. If this is not your account request, contact JAPZ support.",""),403);
  const pass=p==="reset"?await passwordHash(env,d.password):null;
  const update=p==="verify"?db(env,"UPDATE users SET verified=1,auth_epoch=auth_epoch+1 WHERE id=? AND auth_epoch=? AND verified=0 AND role='customer' AND enabled=1 AND deleted_at IS NULL AND EXISTS(SELECT 1 FROM tokens WHERE hash=? AND purpose='verify' AND expires>=?)",u.id,u.auth_epoch,digest,t):db(env,"UPDATE users SET password_hash=?,auth_epoch=auth_epoch+1 WHERE id=? AND auth_epoch=? AND role='customer' AND enabled=1 AND deleted_at IS NULL AND EXISTS(SELECT 1 FROM tokens WHERE hash=? AND purpose='reset' AND expires>=?)",pass,u.id,u.auth_epoch,digest,t);
  const results=await env.DB.batch([update,db(env,"DELETE FROM tokens WHERE hash=?",digest)]);
  return page("JAPZ account",'<section>'+(results[0].meta.changes?"Completed. Open JAPZ Vision Pro to sign in.":"Link expired or account changed.")+'</section>',results[0].meta.changes?200:400);
 }
 return {enabled,mailReady,api,web,passwordHash};
}
