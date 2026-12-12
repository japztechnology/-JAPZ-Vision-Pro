// Private owner console, compatible with the existing JavaScript-disabled Master APK.
const headers={"Cache-Control":"no-store","X-Content-Type-Options":"nosniff","Referrer-Policy":"no-referrer","X-Frame-Options":"DENY","Content-Security-Policy":"default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'"};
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
const cookie=(token,age)=>"__Host-japz_master="+token+"; Path=/; Secure; HttpOnly; SameSite=Strict; Max-Age="+age;
function page(title,body,status=200,extra={}){
 return new Response('<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>'+esc(title)+'</title><style>*{box-sizing:border-box}body{margin:0;background:#101114;color:#eee;font:15px system-ui,sans-serif}main{max-width:960px;margin:auto;padding:24px 16px}h1{color:#e8c36a;font-size:25px}h2{font-size:18px}section{background:#202227;padding:18px;border:1px solid #3c3d42;border-radius:14px;margin:12px 0}label{display:block;color:#e8c36a;margin:12px 0 4px}input,button{font:inherit;width:100%;padding:12px;border-radius:8px;border:1px solid #575757}input{background:#111;color:#eee}button{background:#e8c36a;color:#121212;font-weight:700;margin-top:10px}button.danger{background:#542b2b;color:#fff}a{color:#e8c36a}small,p{overflow-wrap:anywhere}small{color:#bbb}.stats{display:flex;gap:12px;flex-wrap:wrap}.stats section{flex:1;min-width:110px}form.inline{display:inline-block;min-width:100px;margin-right:8px}form.inline button{width:auto}.muted{color:#b0b0b0}</style><main><h1>JAPZ MASTER CONSOLE</h1><p class="muted">PRIMARY OWNER · PRIVATE ADMINISTRATION</p>'+body+'</main></html>',{status,headers:{...headers,"Content-Type":"text/html; charset=utf-8",...extra}});
}
function login(message="",status=200){const challenge=random();return page("Master sign in",'<section><h2>Secure owner sign in</h2><p>'+esc(message)+'</p><form method="post" action="/index.php?page=master"><input type="hidden" name="action" value="login"><input type="hidden" name="login_csrf" value="'+challenge+'"><label>Email</label><input name="email" type="email" required maxlength="254" autocomplete="username"><label>Password</label><input name="password" type="password" required minlength="12" maxlength="128" autocomplete="current-password"><button>Sign in</button></form><small>Use your Master email and password configured in Cloudflare Secrets.</small></section>',status,{"Set-Cookie":"__Host-japz_login="+challenge+"; Path=/; Secure; HttpOnly; SameSite=Strict; Max-Age=600"});}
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
 return u?{u,token,digest}:null;
}
async function signIn(env,req,f){
 if(!await rate(env,req,"master-password-login"))return login("Too many attempts. Try again later.",429);
 const email=String(f.get("email")||"").trim().toLowerCase(),password=String(f.get("password")||"");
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
async function dashboard(env,s,url){
 const t=await csrf(s.token),offset=Math.min(1000000,Math.max(0,Number.parseInt(url.searchParams.get("offset")||"0",10)||0));
 const customers=(await db(env,"SELECT id,email,name,enabled,verified,last_login,expires_at FROM users WHERE role='customer' AND deleted_at IS NULL ORDER BY id DESC LIMIT 25 OFFSET ?",offset).all()).results;
 const stats=await db(env,"SELECT COUNT(*) AS total,COALESCE(SUM(enabled=1),0) AS enabled FROM users WHERE role='customer' AND deleted_at IS NULL").first();
 const hidden=(action,id="")=>'<input type="hidden" name="csrf" value="'+t+'"><input type="hidden" name="action" value="'+action+'"><input type="hidden" name="id" value="'+esc(id)+'">';
 const form=(action,id,label,cls="")=>'<form class="inline" method="post" action="/index.php?page=master">'+hidden(action,id)+'<button class="'+cls+'">'+label+'</button></form>';
 let body='<section><h2>Welcome, Primary Master</h2><small>'+esc(s.u.email)+'</small>'+form("logout","","Sign out")+'</section><div class="stats"><section>Total customers<h2>'+stats.total+'</h2></section><section>Enabled<h2>'+stats.enabled+'</h2></section></div><section><h2>Customer management</h2><p>Public registration and customer sign-in are not enabled yet. Payments are disabled.</p></section>';
 for(const u of customers){
 body+='<section><h2>'+esc(u.name)+'</h2><p>'+esc(u.email)+' · '+(u.enabled?"Enabled":"Disabled")+'</p><small>#'+u.id+' · '+(u.verified?"Verified":"Not verified")+'</small><form method="post" action="/index.php?page=master">'+hidden("edit",u.id)+'<label>Display name</label><input name="name" required maxlength="100" value="'+esc(u.name)+'"><button>Save name</button></form>'+form(u.enabled?"disable":"enable",u.id,u.enabled?"Disable":"Enable")+ '<form method="post" action="/index.php?page=master">'+hidden("delete",u.id)+'<label>To anonymize this customer, type DELETE</label><input name="confirm" maxlength="6" required><button class="danger">Delete customer</button></form></section>';
 }
 if(!customers.length)body+='<section>No customer accounts found.</section>';
 body+='<p>'+(offset>0?'<a href="/index.php?page=master&amp;offset='+Math.max(0,offset-25)+'">Previous</a> · ':'')+(customers.length===25?'<a href="/index.php?page=master&amp;offset='+(offset+25)+'">Next</a>':'')+'</p>';
 return page("Private Master Console",body);
}
async function master(env,req,url){
 if(!configured(env))return page("Owner setup required","<section><h2>Owner setup required</h2><p>Configure MASTER_EMAIL and MASTER_PASSWORD in Worker runtime secrets (12–128 characters). No default owner password exists.</p></section>",503);
 if(req.method==="GET"){const s=await session(env,req);return s?dashboard(env,s,url):login();}
 if(req.method!=="POST")return json({error:"Method not allowed"},405);
 // Same-origin form submissions may omit Origin or send "null" under no-referrer.
// Explicit foreign origins and cross-site fetch metadata still fail closed.
 const origin=req.headers.get("Origin");
 if((origin!==null&&origin!=="null"&&origin!==url.origin)||req.headers.get("Sec-Fetch-Site")==="cross-site")return json({error:"Origin rejected"},403);
 if(!/^application\/x-www-form-urlencoded(?:;|$)/i.test(req.headers.get("Content-Type")||""))return json({error:"Unsupported content type"},415);
 const raw=await req.text();if(raw.length>4096)return json({error:"Request too large"},413);
 const f=new URLSearchParams(raw),action=f.get("action");
 if(action==="login"){
 const challenge=(req.headers.get("Cookie")||"").match(/(?:^|;\s*)__Host-japz_login=([a-f0-9]{64})(?:;|$)/)?.[1];
 if(!challenge||f.get("login_csrf")!==challenge)return login("Session expired. Please sign in again.",403);
 return signIn(env,req,f);
 }
 const s=await session(env,req);if(!s||f.get("csrf")!==await csrf(s.token))return json({error:"Authentication required"},403);
 if(action==="logout"){await db(env,"DELETE FROM tokens WHERE hash=?",s.digest).run();return redirect("",0);}
 const id=Number(f.get("id"));if(!Number.isSafeInteger(id)||id<1)return json({error:"Invalid customer"},400);
 const t=now();let q;
 if(action==="edit"){const name=String(f.get("name")||"").trim();if(!name||name.length>100)return json({error:"Invalid name"},400);q=db(env,"UPDATE users SET name=? WHERE id=? AND role='customer' AND deleted_at IS NULL",name,id);}
 else if(action==="disable"||action==="enable")q=db(env,"UPDATE users SET enabled=?,auth_epoch=auth_epoch+1 WHERE id=? AND role='customer' AND deleted_at IS NULL",action==="enable"?1:0,id);
 else if(action==="delete"&&f.get("confirm")==="DELETE")q=db(env,"UPDATE users SET email=?,name='Deleted customer',password_hash='DELETED',enabled=0,verified=0,auth_epoch=auth_epoch+1,deleted_at=? WHERE id=? AND role='customer' AND deleted_at IS NULL AND NOT EXISTS(SELECT 1 FROM payment_requests WHERE user_id=users.id AND status IN ('pending','refund_requested'))","deleted-"+random()+"@example.invalid",t,id);
 else return json({error:"Invalid operation"},400);
 // D1 batch atomically applies the change and records it only when the update changed a row.
 const result=await env.DB.batch([q,db(env,"INSERT INTO audit(user_id,event,detail,created_at) SELECT ?,?,?,? WHERE changes()>0",s.u.id,"Customer "+action,"#"+id,t)]);
 if(!result[0].meta.changes)return page("Not changed",'<section>Customer not found, already deleted, or has an unresolved payment. <a href="/index.php?page=master">Back</a></section>',409);
 return new Response(null,{status:303,headers:{...headers,Location:"/index.php?page=master"}});
}
export default {
 async fetch(request,env){
 const url=new URL(request.url);
 try {
 if(request.method==="GET"&&url.pathname==="/health"){
 const row=await env.DB.prepare("SELECT version FROM japz_schema WHERE version=1").first();
 if(!row||row.version!==1)return json({database:"migration_required",authentication:"pending",ready:false},503);
 return json({service:"JAPZ Vision Pro",database:"connected",schema_version:1,authentication:"pending",master_configured:configured(env),ready:false});
 }
 if(url.pathname==="/index.php"&&url.searchParams.get("page")==="master")return await master(env,request,url);
 return json({error:"Service not ready"},503);
 }catch{return json({error:"Service unavailable"},503);}
 }
};
