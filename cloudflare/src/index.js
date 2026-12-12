import {emailModule} from "./email.js";
import {BRAND_IMAGE} from "./brand.js";
import {customers} from "./customer.js";
import {staffModule} from "./staff.js";
import {adminPages} from "./admin-pages.js";
import {adminActions} from "./admin-actions.js";
// Private owner console, compatible with the existing JavaScript-disabled Master APK.
const headers={"Cache-Control":"no-store","X-Content-Type-Options":"nosniff","Referrer-Policy":"no-referrer","X-Frame-Options":"DENY","Content-Security-Policy":"default-src 'none'; img-src data:; style-src 'unsafe-inline'; script-src 'sha256-G6/OvrIRsLM1T/XHGnKoZxIP4eYVD2JYv3s4l9XWC74='; form-action 'self'; frame-ancestors 'none'; base-uri 'none'"};
const json=(body,status=200)=>new Response(JSON.stringify(body),{status,headers:{...headers,"Content-Type":"application/json; charset=utf-8"}});
const enc=new TextEncoder(), now=()=>Math.floor(Date.now()/1000);
const hex=b=>Array.from(new Uint8Array(b),v=>v.toString(16).padStart(2,"0")).join("");
const random=()=>hex(crypto.getRandomValues(new Uint8Array(32)));
const hash=async s=>hex(await crypto.subtle.digest("SHA-256",enc.encode(s)));
const esc=s=>String(s??"").replace(/[&<>"']/g,c=>({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));
const db=(env,sql,...args)=>env.DB.prepare(sql).bind(...args);
const validPassword=p=>typeof p==="string"&&p.length>=12&&p.length<=128&&!p.includes(String.fromCharCode(0)) ;
const configured=env=>typeof env.MASTER_EMAIL==="string" && /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(env.MASTER_EMAIL.trim()) && env.MASTER_EMAIL.trim().length<=254 && validPassword(env.MASTER_PASSWORD);
const ownerEmail=env=>env.MASTER_EMAIL.trim().toLowerCase();
const sessionHash=async(env,token)=>{
 const key=await crypto.subtle.importKey("raw",enc.encode(env.MASTER_PASSWORD),{name:"HMAC",hash:"SHA-256"},false,["sign"]);
 return hex(await crypto.subtle.sign("HMAC",key,enc.encode("master-session-v2:"+token)));
};
const csrf=token=>hash("master-csrf:"+token);
const cookie=(token,age)=>"__Host-japz_master="+token+"; Path=/; Secure; HttpOnly; SameSite=Lax; Max-Age="+age;
function page(title,body,status=200,extra={}){
 return new Response('<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>'+esc(title)+'</title><style>*{box-sizing:border-box}body{margin:0;background:#101114;color:#eee;font:15px system-ui,sans-serif}main{max-width:1320px;margin:auto;padding:24px 16px}h1{color:#e8c36a;font-size:25px}h2{font-size:18px}section{background:#202227;padding:18px;border:1px solid #3c3d42;border-radius:14px;margin:12px 0}label{display:block;color:#e8c36a;margin:12px 0 4px}input,button{font:inherit;width:100%;padding:12px;border-radius:8px;border:1px solid #575757}input{background:#111;color:#eee}button{background:#e8c36a;color:#121212;font-weight:700;margin-top:10px}button.danger{background:#542b2b;color:#fff}a{color:#e8c36a}small,p{overflow-wrap:anywhere}small{color:#bbb}.stats{display:flex;gap:12px;flex-wrap:wrap}.stats section{flex:1;min-width:110px}form.inline{display:inline-block;min-width:100px;margin-right:8px}form.inline button{width:auto}.muted{color:#b0b0b0}body{background:radial-gradient(ellipse at top right,#332b1d 0%,#101114 40%)}main{padding:24px}h1{letter-spacing:1px}section{background:linear-gradient(145deg,#24262b,#1b1c20);box-shadow:0 8px 24px #0003;padding:20px}input,select{width:100%;background:#111217;color:#eee;border:1px solid #494a51;border-radius:8px;padding:12px;font:inherit}button{cursor:pointer}button.secondary{background:#25262d;color:#e8c36a;border-color:#756038}.ownerbar{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:16px 20px;border:1px solid #4c4538;background:#1b1b1e;border-radius:14px}.ownerbar strong,.ownerbar small{display:block;margin:3px 0}.quick{display:inline-block}.quick button{width:auto;margin:0}.menu{display:flex;flex-wrap:wrap;gap:6px;margin:16px 0;padding:8px;border:1px solid #34343a;border-radius:12px;background:#17181c}.menu a{padding:11px 14px;border-radius:7px;text-decoration:none;color:#ccc}.menu a.selected{color:#111;background:#e8c36a;font-weight:700}.hero{border:1px solid #78623b;border-radius:16px;padding:26px;background:linear-gradient(120deg,#211d16,#25262b);margin:18px 0}.hero h2{font-size:28px;margin:10px 0;color:#f5e5c0}.metric{font-size:30px;color:#f1d48c;font-weight:700;margin-top:10px}.tag{display:inline-block;border:1px solid #58565b;border-radius:6px;padding:4px 8px;font-size:12px;color:#ccc}.tag.good{border-color:#466f58;color:#a1dfb8}.form-grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(200px,1fr));gap:10px}.actions,.pager{display:flex;flex-wrap:wrap;gap:8px;margin:14px 0}.notice{padding:12px;border:1px solid #8b7748;border-radius:8px;background:#30291b}.table-scroll{overflow:auto}table{border-collapse:collapse;width:100%;font-size:13px}td,th{padding:11px;text-align:left;border-bottom:1px solid #404047;overflow-wrap:anywhere}th{color:#e8c36a}td{max-width:360px}.pager a{padding:10px;border:1px solid #555;border-radius:8px}form{margin:10px 0}@media(max-width:600px){main{padding:14px}.menu a{padding:10px;font-size:13px}.hero{padding:17px}.hero h2{font-size:22px}.ownerbar{padding:12px}.stats section{min-width:125px}.form-grid{grid-template-columns:1fr}}.brandhead{display:flex;align-items:center;gap:16px;margin:0 0 20px;padding:12px 0 16px;border-bottom:1px solid #63543c}.brandhead img{width:76px;height:76px;object-fit:contain;border-radius:50%;box-shadow:0 0 24px #dba64122}.brandhead h1{margin:0;font-size:25px;line-height:1.15;letter-spacing:3px}.brandhead .brand-sub{font-size:13px;letter-spacing:3px;color:#fff;font-weight:600;margin:5px 0}.brandhead small{font-size:11px;color:#bcb4a3;letter-spacing:1px}section{border-color:#4a4235}button:not(.secondary):not(.danger){background:linear-gradient(135deg,#ffdf92,#d9a34a,#f3cb76);border-color:#b9914b}.menu a.selected{background:linear-gradient(135deg,#ffe19a,#d9a34a)}.hero{background:linear-gradient(120deg,#33291c,#191a1e 65%,#252016)}@media(max-width:600px){.brandhead{gap:12px;margin-bottom:12px}.brandhead img{width:60px;height:60px}.brandhead h1{font-size:22px}.brandhead small{font-size:10px}}.mailhero{display:flex;justify-content:space-between;align-items:center;gap:18px;padding:24px;border:1px solid #826b3d;border-radius:18px;background:linear-gradient(125deg,#3b2e1a,#1c1d21 70%);margin-bottom:14px}.mailhero h2{font-size:28px;color:#f0c86c;margin:8px 0}.mailhero small{letter-spacing:2px;color:#d1bc94}.mailworkspace{display:grid;grid-template-columns:minmax(0,1fr) minmax(0,1fr);gap:16px;align-items:start}.mailworkspace section{min-width:0}.brandhead img{width:94px;height:94px;border-radius:0;box-shadow:none}.brandhead .brand-sub{font-size:16px;letter-spacing:2px;color:#f2d28b}@media(max-width:850px){.mailworkspace{grid-template-columns:1fr}.mailhero{display:block;padding:18px}.mailhero h2{font-size:23px}.brandhead img{width:72px;height:72px}.brandhead .brand-sub{font-size:13px}}.brandhead{background:linear-gradient(120deg,#2c2110,#101114 65%);border-radius:14px 14px 0 0;padding:12px 14px;border-bottom:2px solid #ad8038}.console-hero{display:flex;align-items:center;justify-content:space-between;gap:12px;background:linear-gradient(120deg,#33240e,#111215 65%)}.settings-link{font-size:24px;padding:9px 13px;border:1px solid #a47d40;border-radius:10px;text-decoration:none}.dashboard-metrics{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px}.metric-card{display:flex;align-items:center;gap:12px;min-width:0;padding:18px 12px;text-decoration:none;border:1px solid #9a763c;border-radius:16px;background:linear-gradient(125deg,#453017,#1b1c20 60%,#111215);color:#f8f5ef}.metric-card>div{flex:1;min-width:0}.metric-card .metric{font-size:23px;overflow-wrap:anywhere;margin-top:6px;color:#fff}.metric-icon,.activity-icon{font-size:24px;color:#efc86c}.dashboard-shortcuts{display:grid;grid-template-columns:repeat(6,minmax(0,1fr));gap:8px}.shortcut{display:flex;flex-direction:column;align-items:center;justify-content:center;text-align:center;min-height:96px;padding:10px 6px;background:linear-gradient(145deg,#3c2e1a,#1d1d20);border:1px solid #8d7043;border-radius:12px;text-decoration:none;gap:8px;color:#fff;font-size:13px}.shortcut span{font-size:27px;color:#e8c36a}.activity-row{display:flex;align-items:center;gap:10px;padding:13px 0;border-bottom:1px solid #3e392d}.activity-row>div{flex:1;min-width:0}.activity-row small{display:block;margin-top:4px;overflow-wrap:anywhere}.activity-row>small{max-width:120px;text-align:right}.activity-icon{padding:7px;background:#342a19;border-radius:8px}.ownerbar{background:linear-gradient(130deg,#2d2417,#17181b)}@media(max-width:650px){.dashboard-shortcuts{grid-template-columns:repeat(3,minmax(0,1fr))}.metric-card{padding:13px 9px;gap:8px}.metric-card .metric{font-size:18px}.metric-icon{font-size:22px}.console-hero h2{font-size:22px}.activity-row>small{max-width:80px;font-size:10px}.shortcut{min-height:84px;font-size:12px}.menu{gap:4px}.menu a{padding:8px 9px;font-size:12px}}.auth-shell{max-width:480px;margin:24px auto 36px}.auth-card{padding:28px;background:linear-gradient(145deg,#382b18,#17181b 48%,#121316);border:1px solid #a07c42;border-radius:22px;box-shadow:0 18px 55px #0005}.auth-mark{text-align:center;letter-spacing:3px;color:#e8c36a;font-size:11px;font-weight:700}.auth-title{text-align:center;font-size:28px;line-height:1.2;margin:14px 0 8px;color:#fff}.auth-copy{text-align:center;color:#bdb9b1;font-size:14px;line-height:1.6;margin:0 0 20px}.auth-card input{background:#101114;border:1px solid #645238;min-height:50px;border-radius:12px;padding:13px 15px;outline-offset:3px}.auth-card label{font-weight:600;margin-top:16px}.auth-card button{min-height:50px;border-radius:12px;margin-top:22px}.auth-card details{margin-top:18px;border-top:1px solid #4e412c;padding-top:14px;color:#c9c5bc;line-height:1.6;font-size:13px}.auth-card summary{cursor:pointer;color:#efc86c}.auth-error{padding:12px;border:1px solid #a07b46;border-radius:10px;color:#f6d494;background:#342719;font-size:13px}.auth-footer{text-align:center;font-size:12px;color:#aaa49b;line-height:1.6;margin-top:18px}.auth-logo{display:block;width:112px;height:112px;object-fit:contain;margin:0 auto 10px}.auth-page .brandhead{display:none}.auth-page{min-height:100vh;max-width:600px;padding-top:32px}.auth-page .auth-shell{margin-top:0}.auth-switch{text-align:center;padding-top:14px}.auth-switch a{font-size:14px;display:inline-block;padding:6px 0}@media(max-width:600px){.auth-card{padding:20px}.auth-page{padding:12px}.auth-title{font-size:25px}.auth-logo{width:96px;height:96px}}</style><main class="'+(title==="Master sign in"||["Customer registration","Customer email","Confirm account action","Invalid link","Customer service","Email unavailable"].includes(title)?"auth-page":"")+'"><header class="brandhead"><img alt="JAPZ Vision Pro" width="76" height="76" src="'+BRAND_IMAGE+'"><div><h1>JAPZ</h1><div class="brand-sub">MASTER CONSOLE</div><small>VISION PRO · PRIVATE ADMINISTRATION</small></div></header>'+body+'</main></html>',{status,headers:{...headers,"Content-Type":"text/html; charset=utf-8",...extra}});
}
const loginChallenge=req=>(req.headers.get("Cookie")||"").match(/(?:^|;\s*)__Host-japz_login=([a-f0-9]{64})(?:;|$)/)?.[1];
function login(message="",status=200,local=false,existing=null,step="",address=""){const challenge=existing||random();const eye=(id)=>'<button type="button" class="cc-eye" data-password-toggle="'+id+'" aria-label="Show password" aria-pressed="false" title="Show password"><span class="cc-eye-open" aria-hidden="true"><svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M2 12s3.6-6 10-6 10 6 10 6-3.6 6-10 6-10-6-10-6Z"/><circle cx="12" cy="12" r="3"/></svg></span><span class="cc-eye-closed" aria-hidden="true"><svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M2 12s3.6-6 10-6 10 6 10 6-3.6 6-10 6-10-6-10-6Z"/><path d="m3 3 18 18"/></svg></span></button>';
 const script='<script>'+"document.addEventListener(\"click\",function(e){const b=e.target.closest(\"button[data-password-toggle]\");if(!b)return;const p=document.getElementById(b.dataset.passwordToggle);if(!p)return;const show=p.type===\"password\";p.type=show?\"text\":\"password\";b.setAttribute(\"aria-pressed\",String(show));b.setAttribute(\"aria-label\",show?\"Hide password\":\"Show password\");b.title=show?\"Hide password\":\"Show password\";});document.addEventListener(\"submit\",function(e){e.target.querySelectorAll(\"button[data-password-toggle]\").forEach(function(b){const p=document.getElementById(b.dataset.passwordToggle);if(p)p.type=\"password\";});});"+'</script>';
 const pass=(id,name,label)=>'<label for="'+id+'">'+label+'</label><div class="master-pass"><input id="'+id+'" name="'+name+'" type="password" required minlength="12" maxlength="128" autocomplete="'+(step?"new-password":"current-password")+'" placeholder="'+label+'">'+eye(id)+'</div>';
 const emailField='<label for="owner-email">Email address</label><input id="owner-email" name="email" type="email" required maxlength="254" autocomplete="username" value="'+esc(address)+'" placeholder="Authorized email address">';
 const fields=step==="confirm"?emailField+'<label for="owner-code">6-digit security code</label><input id="owner-code" name="code" required inputmode="numeric" pattern="[0-9]{6}" maxlength="6" autocomplete="one-time-code" placeholder="000000">'+pass("new-password","password","New password")+pass("confirm-password","password_confirm","Confirm password"):step==="request"?emailField:emailField+pass("owner-password","password","Password");
 const css='<style>.auth-page:has(.master-auth){max-width:1120px;padding:24px;display:flex;align-items:center;justify-content:center;min-height:100vh}.master-auth{max-width:100%;width:100%;display:grid;grid-template-columns:minmax(0,1fr) minmax(0,1.03fr);gap:0;border:1px solid #665333;border-radius:26px;overflow:hidden;background:#14171c;box-shadow:0 22px 70px #0008;margin:0!important}.master-banner{position:relative;overflow:hidden;display:flex;flex-direction:column;justify-content:space-between;align-items:flex-start;gap:26px;padding:40px;background:radial-gradient(ellipse at 90% 10%,#53401d,transparent 55%),linear-gradient(150deg,#282015,#12151b 75%);min-height:540px}.master-banner:after{content:"";position:absolute;width:230px;height:230px;border:1px solid #d8ae5833;border-radius:50%;right:-90px;bottom:50px;box-shadow:0 0 0 32px #d8ae5810,0 0 0 64px #d8ae5809;pointer-events:none}.master-identity{display:flex;gap:14px;align-items:center;position:relative;z-index:1}.master-banner img{width:82px;height:82px;object-fit:contain}.master-banner small{letter-spacing:2px;font-size:10px;color:#d7bf8c}.master-banner strong{font-size:22px;color:#f3d18b;display:block;margin:4px 0}.master-hero{position:relative;z-index:1}.master-hero h2{color:#fff;font-size:40px;line-height:1.1;margin:14px 0;font-weight:650;letter-spacing:-1px}.master-hero p{color:#ccc3b4;line-height:1.65;margin-bottom:20px}.master-kicker{display:inline-block;border:1px solid #a17d42;padding:6px 10px;border-radius:5px;letter-spacing:2px;color:#f0c976;font-size:10px}.master-roleline{display:flex;flex-wrap:wrap;gap:7px;position:relative;z-index:1}.master-roleline span{font-size:11px;color:#e0c995;border:1px solid #655332;border-radius:6px;padding:7px 10px}.master-auth .auth-card{margin:0;padding:38px;border:0;border-radius:0;box-shadow:none;background:linear-gradient(145deg,#fffdf6,#eae5db);color:#28251f;animation:master-enter .45s ease-out both}.master-auth .auth-title,.master-auth .auth-copy,.master-auth .auth-mark{text-align:left}.master-auth .auth-title{font-size:29px;color:#1f252b;letter-spacing:-.7px}.master-auth .auth-mark{color:#8b651f}.master-auth .auth-copy{color:#686259}.master-auth label{color:#594820}.master-auth input{background:#fff;color:#171b20;border:1px solid #c2b9a8;min-height:52px}.master-auth input:focus{outline:2px solid #a47b30;outline-offset:2px}.master-auth .auth-switch a,.master-auth summary{color:#795518;font-weight:650}.master-auth .auth-card details{color:#5e584e;border-color:#c7bfaf}.master-auth .auth-error{background:#fff2d7;color:#65461d;border-color:#b49255}.master-pass{position:relative}.master-pass input{padding-right:54px}.master-pass button.cc-eye{position:absolute;right:6px;top:7px;width:38px;height:38px;min-height:0;margin:0;padding:7px;background:#f1ebdf;color:#795518;display:grid;place-items:center;border:0}.cc-eye span{display:flex}.cc-eye .cc-eye-closed,.cc-eye[aria-pressed="true"] .cc-eye-open{display:none}.cc-eye[aria-pressed="true"] .cc-eye-closed{display:flex}.master-secure{font-size:11px;color:#62594c;margin:18px 0 0;border-top:1px solid #c7bfaf;padding-top:14px;letter-spacing:.6px}.master-auth form>button{font-size:16px;min-height:54px}.master-banner{animation:master-brand .5s ease-out both}@keyframes master-enter{from{opacity:0;transform:translateX(10px)}to{opacity:1;transform:translateX(0)}}@keyframes master-brand{from{opacity:0}to{opacity:1}}@media(max-width:760px){.auth-page:has(.master-auth){padding:12px;min-height:100vh;display:block}.master-auth{grid-template-columns:1fr;border-radius:22px}.master-banner{min-height:0;padding:23px;gap:14px}.master-banner img{width:60px;height:60px}.master-hero h2{font-size:27px;margin:8px 0}.master-hero p{font-size:13px;margin:0}.master-roleline{display:none}.master-auth .auth-card{padding:25px}.master-auth .auth-title{font-size:26px}}@media(prefers-reduced-motion:reduce){.master-auth .auth-card,.master-banner{animation:none}}</style>';
 return page("Master sign in",css+'<div class="auth-shell master-auth"><aside class="master-banner"><div class="master-identity"><img alt="JAPZ" src="'+BRAND_IMAGE+'"><div><small>JAPZ TECHNOLOGY</small><strong>Master Console</strong><small>PRIVATE ADMINISTRATION</small></div></div><div class="master-hero"><span class="master-kicker">COMMAND CENTER</span><h2>Control with<br>confidence.</h2><p>Manage authorized users, permissions and your JAPZ Vision Pro administration workspace.</p></div><div class="master-roleline"><span>MASTER</span><span>ADMIN</span><span>STAFF</span></div></aside><section class="auth-card"><div class="auth-mark">'+(step?"ACCOUNT RECOVERY":"AUTHORIZED PERSONNEL")+'</div><h2 class="auth-title">'+(step==="request"?"Reset password":step==="confirm"?"Verify security code":"Secure owner sign in")+'</h2><p class="auth-copy">'+(step==="request"?"Send a six-digit code to your registered console email.":step==="confirm"?"Enter your code and choose a new password.":"Access your protected administration workspace.")+'</p>'+(message?'<p role="alert" class="auth-error">'+esc(message)+'</p>':'')+'<form method="post" action="/index.php?page=master"><input type="hidden" name="action" value="'+(step==="request"?"staff_otp_request":step==="confirm"?"staff_otp_confirm":"login")+'"><input type="hidden" name="login_csrf" value="'+challenge+'">'+fields+'<button>'+(step==="request"?"Send OTP":step==="confirm"?"Reset password":"Sign in securely")+'</button></form><div class="auth-switch">'+(step?'<a href="/index.php?page=master">Back to sign in</a> · <a href="/index.php?page=master&amp;recover=1">Request another code</a>':'<a href="/index.php?page=master&amp;recover=1">Forgot password?</a>')+'</div><details><summary>Primary Master recovery</summary><p>Primary Master: use the authorized hosting account to rotate MASTER_PASSWORD. Delegated console users may recover by email OTP. Customer recovery cannot grant admin access.</p></details><p class="master-secure">PRIVATE ACCESS · SECURE HTTPS CONNECTION</p></section></div>'+script,status,{"Set-Cookie":"__Host-japz_login="+challenge+"; Path=/; Secure; HttpOnly; SameSite=Lax; Max-Age=1800"});}
function redirect(token,age=3600){return new Response(null,{status:303,headers:{...headers,Location:"/index.php?page=master","Set-Cookie":cookie(token,age)}});}
async function rate(env,req,kind,max=8){
 const key=await hash(kind+":"+(req.headers.get("CF-Connecting-IP")||"unknown"));
 const t=now(),window=900;
 const row=await db(env,"INSERT INTO limits(key,window,hits) VALUES(?,?,1) ON CONFLICT(key) DO UPDATE SET hits=CASE WHEN limits.window+?<=excluded.window THEN 1 ELSE MIN(limits.hits+1,?) END,window=CASE WHEN limits.window+?<=excluded.window THEN excluded.window ELSE limits.window END RETURNING hits",key,t,window,max+1,window).first();
 return row&&row.hits<=max;
}
async function session(env,req){
 const token=(req.headers.get("Cookie")||"").match(/(?:^|;\s*)__Host-japz_master=([a-f0-9]{64})(?:;|$)/)?.[1];
 if(!token)return null;
 const digest=await sessionHash(env,token);
 const u=await db(env,"SELECT u.id,u.email,u.name FROM tokens t JOIN users u ON u.id=t.user_id WHERE t.hash=? AND t.purpose='master' AND t.expires>=? AND t.epoch=u.auth_epoch AND u.role='master' AND u.enabled=1 AND u.verified=1 AND u.email=?",digest,now(),ownerEmail(env)).first();
 return u?{u,token,digest}:await staff.session(env,token);
}
async function signIn(env,req,f){
 const email=String(f.get("email")||"").trim().toLowerCase(),password=String(f.get("password")||"");
 if(email!==ownerEmail(env))return staff.signIn(env,req,email,password);
 if(!await rate(env,req,"master-password-login"))return login("Too many attempts. Try again later.",429);
 if(!validPassword(password))return login("Sign-in failed.",403);
 // Compare the runtime-only owner password without logging or storing it in D1.
 // HMAC verification uses the native cryptographic primitive rather than a string comparison.
 const input=await crypto.subtle.importKey("raw",enc.encode(password),{name:"HMAC",hash:"SHA-256"},false,["verify"]);
 const secret=await crypto.subtle.importKey("raw",enc.encode(env.MASTER_PASSWORD),{name:"HMAC",hash:"SHA-256"},false,["sign"]);
 const data=enc.encode("JAPZ master password v2");
 const expected=await crypto.subtle.sign("HMAC",secret,data);
 if(!await crypto.subtle.verify("HMAC",input,expected,data)||email!==ownerEmail(env))return login("Sign-in failed.",403);
 await db(env,"INSERT OR IGNORE INTO users(email,name,password_hash,role,enabled,verified,created_at) VALUES(?,?,'EXTERNAL_OWNER_SECRET','master',1,1,?)",email,"Primary Master",now()).run();
 const u=await db(env,"SELECT id,auth_epoch FROM users WHERE role='master' AND enabled=1 AND verified=1 AND email=?",email).first();
 if(!u)return login("Owner configuration conflict. Contact the administrator.",503);
 const token=random(),digest=await sessionHash(env,token),t=now();
 await env.DB.batch([
 db(env,"DELETE FROM tokens WHERE purpose='master' AND user_id=? AND expires<?",u.id,t),
 db(env,"INSERT INTO tokens(hash,user_id,purpose,expires,epoch) VALUES(?,?,'master',?,?)",digest,u.id,t+3600,u.auth_epoch),
 db(env,"UPDATE users SET last_login=?,platform='web' WHERE id=?",t,u.id),
 db(env,"INSERT INTO audit(user_id,event,detail,created_at) VALUES(?,'Master login','Private console',?)",u.id,t)]);
 return redirect(token);
}
const email=emailModule({db,esc,now,page,csrf,rate});
const customer=customers({db,esc,now,random,hash,page,json,rate,ownerEmail,email,configured});
const staff=staffModule({db,esc,now,random,hash,page,csrf,redirect,login,rate,ownerEmail,email});
const dashboard=adminPages({db,esc,now,page,csrf,configured,emailReady:email.ready,customerReady:customer.enabled});
const mutate=adminActions({db,now,random});
async function master(env,req,url){
 if(!configured(env))return page("Owner setup required","<section><h2>Owner setup required</h2><p>Configure MASTER_EMAIL and MASTER_PASSWORD in Worker runtime secrets (12–128 characters). No default owner password exists.</p></section>",503);
 if(req.method==="GET"){const s=await session(env,req);return !s?login("",200,env.LOCAL_WORKSPACE==="1",loginChallenge(req),url.searchParams.get("recover")==="1"?"request":""):s.staff?staff.view(env,s,url):url.searchParams.get("tab")==="admins"?staff.ownerPage(env,s,url):url.searchParams.get("tab")==="email"?email.view(env,s,url):dashboard(env,s,url);}
 if(req.method!=="POST")return json({error:"Method not allowed"},405);
 // Same-origin form submissions may omit Origin or send "null" under no-referrer.
// Explicit foreign origins and cross-site fetch metadata still fail closed.
 const origin=req.headers.get("Origin");
 if((origin!==null&&origin!=="null"&&origin!==url.origin)||req.headers.get("Sec-Fetch-Site")==="cross-site")return json({error:"Origin rejected"},403);
 if(!/^application\/x-www-form-urlencoded(?:;|$)/i.test(req.headers.get("Content-Type")||""))return json({error:"Unsupported content type"},415);
 const raw=await req.text();if(raw.length>24576)return json({error:"Request too large"},413);
 const f=new URLSearchParams(raw),action=f.get("action");
 if(["login","staff_otp_request","staff_otp_confirm"].includes(action)){
 const challenge=loginChallenge(req);
 if(!challenge||f.get("login_csrf")!==challenge)return login("Session expired or cookies unavailable. Refresh the login page, enable cookies, and sign in again.",403,env.LOCAL_WORKSPACE==="1");
 return action==="login"?signIn(env,req,f):staff.recover(env,req,f);
 }
 const s=await session(env,req);if(!s||f.get("csrf")!==await csrf(s.token))return json({error:"Authentication required"},403);
 if(s.staff)return staff.mutate(env,s,f);
 if(action==="local_customer_create"){
  if(env.LOCAL_WORKSPACE!=="1"||url.hostname!=="localhost")return json({error:"Local workspace only"},403);
  const address=String(f.get("email")||"").trim().toLowerCase(),name=String(f.get("name")||"").trim(),password=String(f.get("password")||"");
  if(!customer.enabled(env)||address===ownerEmail(env)||address.length>254||!/^\S+@\S+\.\S+$/.test(address)||!name||name.length>100||password.length<8||password.length>128||password.includes(String.fromCharCode(0)))return page("Invalid local account","<section>Enter a valid email, name and password of 8–128 characters. <a href='/index.php?page=master&tab=customers'>Back</a></section>",400);
  const ph=await customer.passwordHash(env,password);
  const r=await db(env,"INSERT OR IGNORE INTO users(email,name,password_hash,role,enabled,verified,created_at) VALUES(?,?,?,'customer',1,1,?)",address,name,ph,now()).run();
  return new Response(null,{status:303,headers:{...headers,Location:"/index.php?page=master&tab=customers&notice="+encodeURIComponent(r.meta.changes?"Local test customer created.":"Account already exists. No changes made.")}});
 }
 if(action==="customer_create_direct"){
  const back=msg=>new Response(null,{status:303,headers:{...headers,Location:"/index.php?page=master&tab=customers&notice="+encodeURIComponent(msg)}});
  const bad=(msg,status=400)=>page("Customer account not saved","<section><h2>Customer account not saved</h2><p>"+esc(msg)+"</p><p><a href='/index.php?page=master&tab=customers'>Return to customer accounts</a></p></section>",status);
  if(env.LOCAL_WORKSPACE==="1"||!customer.enabled(env))return bad("Online customer service is unavailable. Check Master configuration and the database connection.",503);
  const address=String(f.get("email")||"").trim().toLowerCase(),name=String(f.get("name")||"").trim(),password=String(f.get("password")||"");
  if(!name||name.length>100)return bad("Enter a customer name of 1–100 characters.");
  if(address.length>254||! /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(address))return bad("Enter a valid Gmail or other email address.");
  if(address===ownerEmail(env))return bad("The Master email cannot be used for a customer account.");
  if(!validPassword(password))return bad("Choose a new password containing 12–128 characters.");
  if(password!==f.get("password_confirm"))return bad("The two passwords do not match.");
  if(f.get("confirm")!=="VERIFIED")return bad("Confirm that you have independently verified the customer identity and control of this email.");
  if(!await rate(env,req,"master-create-customer",30))return bad("Too many account creation attempts. Try again later.",429);
  try{
   const old=await db(env,"SELECT id,email,role,enabled,verified,password_hash,deleted_at FROM users WHERE email=?",address).first();
   const pendingId=Number(f.get("pending_id")||0);
   if(old&&!(Number.isSafeInteger(pendingId)&&pendingId===old.id&&old.role==="customer"&&old.deleted_at==null&&old.verified===0&&old.enabled===0&&old.password_hash==="PENDING_ONBOARDING"))return back("Email already exists. No account was overwritten. If it is a pending record, use its Complete pending account form.");
   if(!old&&pendingId)return bad("The pending record is no longer available. Refresh the customer list.",409);
   const ph=await customer.passwordHash(env,password),t=now();
   const q=old?db(env,"UPDATE users SET name=?,password_hash=?,enabled=1,verified=1,auth_epoch=auth_epoch+1 WHERE id=? AND email=? AND role='customer' AND deleted_at IS NULL AND enabled=0 AND verified=0 AND password_hash='PENDING_ONBOARDING'",name,ph,old.id,address):db(env,"INSERT OR IGNORE INTO users(email,name,password_hash,role,enabled,verified,created_at) VALUES(?,?,?,'customer',1,1,?)",address,name,ph,t);
   const r=await env.DB.batch([q,db(env,"INSERT INTO audit(user_id,event,detail,created_at) SELECT ?,'Master created verified customer',?,? WHERE changes()>0",s.u.id,address,t)]);
   return back(r[0].meta.changes?"Customer account saved and activated. Customer can now sign in using the chosen password.":"Account already exists or changed. No account was overwritten.");
  }catch(e){
   // Do not log passwords, request bodies, hashes or secret values.
   console.error("Master customer creation failed",e?.name||"Error");
   return bad("The server could not save the account. Check the Cloudflare Worker logs and D1 database binding, then retry. If the email is already listed, do not create a duplicate.",503);
  }
 }
 const emailHandled=await email.mutate(env,s,f,req);if(emailHandled)return emailHandled;
 const staffHandled=await staff.ownerAction(env,s,f);if(staffHandled)return staffHandled;
 if(action==="logout"){await db(env,"DELETE FROM tokens WHERE hash=?",s.digest).run();return redirect("",0);}
 if(action==="customer_provision"){
 if(!customer.enabled(env))return page("Customer service disabled","<section>Check the Master configuration and database connection.</section>",503);
 const id=Number(f.get("id"));
 if(!Number.isSafeInteger(id)||id<1||f.get("confirm")!=="VERIFIED")return json({error:"Confirm that the customer identity and email were independently verified."},400);
 const password=random().slice(0,40),ph=await customer.passwordHash(env,password);
 const results=await env.DB.batch([db(env,"UPDATE users SET password_hash=?,verified=1,enabled=1,auth_epoch=auth_epoch+1 WHERE id=? AND role='customer' AND deleted_at IS NULL AND password_hash='PENDING_ONBOARDING'",ph,id),db(env,"INSERT INTO audit(user_id,event,detail,created_at) SELECT ?,'Customer manually verified and provisioned',?,? WHERE changes()>0",s.u.id,"#"+id,now())]);
 if(!results[0].meta.changes)return page("Not changed","<section>Only new pending customer records can be provisioned. <a href='/index.php?page=master&tab=customers'>Back</a></section>",409);
 return page("Customer credentials","<section><h2>Save this generated password</h2><p>Share privately with the verified customer. It is displayed only once.</p><input readonly value='"+esc(password)+"'><p><a href='/index.php?page=master&tab=customers'>Back to customers</a></p></section>");
 }
 const handled=await mutate(env,s,f);if(handled)return handled;
 const id=Number(f.get("id"));if(!Number.isSafeInteger(id)||id<1)return json({error:"Invalid customer"},400);
 const t=now();let q;
 if(action==="edit"){const name=String(f.get("name")||"").trim();if(!name||name.length>100)return json({error:"Invalid name"},400);q=db(env,"UPDATE users SET name=? WHERE id=? AND role='customer' AND deleted_at IS NULL",name,id);}
 else if(action==="disable"||action==="enable")q=db(env,"UPDATE users SET enabled=?,auth_epoch=auth_epoch+1 WHERE id=? AND role='customer' AND deleted_at IS NULL",action==="enable"?1:0,id);
 else if(action==="delete"&&f.get("confirm")==="DELETE")q=db(env,"UPDATE users SET email=?,name='Deleted customer',password_hash='DELETED',enabled=0,verified=0,auth_epoch=auth_epoch+1,deleted_at=? WHERE id=? AND role='customer' AND deleted_at IS NULL AND NOT EXISTS(SELECT 1 FROM payment_requests WHERE user_id=users.id AND status IN ('pending','refund_requested'))","deleted-"+random()+"@example.invalid",t,id);
 else return json({error:"Invalid operation"},400);
 // D1 batch atomically applies the change and records it only when the update changed a row.
 const result=await env.DB.batch([q,db(env,"INSERT INTO audit(user_id,event,detail,created_at) SELECT ?,?,?,? WHERE changes()>0",s.u.id,"Customer "+action,"#"+id,t)]);
 if(!result[0].meta.changes)return page("Not changed",'<section>Customer not found, already deleted, or has an unresolved payment. <a href="/index.php?page=master">Back</a></section>',409);
 return new Response(null,{status:303,headers:{...headers,Location:"/index.php?page=master&tab=customers&notice=Changes%20saved"}});
}
export default {
 async fetch(request,env){
 const url=new URL(request.url);
 if(env.LOCAL_WORKSPACE==="1"&&url.hostname!=="localhost")return json({error:"Local workspace must run on localhost"},403);
 try {
 if(request.method==="GET"&&url.pathname==="/brand/logo.webp"){
 const raw=Uint8Array.from(atob(BRAND_IMAGE.split(",")[1]),c=>c.charCodeAt(0));
 return new Response(raw,{headers:{"Content-Type":"image/webp","Cache-Control":"public, max-age=86400","X-Content-Type-Options":"nosniff","Referrer-Policy":"no-referrer"}});
 }
 if(request.method==="GET"&&url.pathname==="/health"){
 const row=await env.DB.prepare("SELECT version FROM japz_schema WHERE version=1").first();
 if(!row||row.version!==1)return json({database:"migration_required",authentication:"pending",ready:false},503);
 return json({service:"JAPZ Vision Pro",backend_revision:"auth-otp-r5",database:"connected",schema_version:1,authentication:customer.enabled(env)?"customer_enabled":"pending",master_configured:configured(env),customer_email_configured:await customer.mailReady(env),ready:customer.enabled(env)});
 }
 if(url.pathname==="/index.php"&&url.searchParams.get("page")==="master")return await master(env,request,url);
 if(url.pathname==="/api.php")return await customer.api(env,request,url);
 if(url.pathname==="/index.php"&&["register","forgot","resend","verify","reset"].includes(url.searchParams.get("page")))return await customer.web(env,request,url);
 return json({error:"Service not ready"},503);
 }catch{return json({error:"Service unavailable"},503);}
 }
};
