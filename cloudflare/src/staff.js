import {recoveryCodes} from "./recovery.js";
// Delegated administrators are separate from customer and Primary Master identities.
export const schema=[
"CREATE TABLE IF NOT EXISTS staff_admins(id INTEGER PRIMARY KEY AUTOINCREMENT,email TEXT NOT NULL UNIQUE,name TEXT NOT NULL,credential_hash TEXT NOT NULL,enabled INTEGER NOT NULL DEFAULT 1 CHECK(enabled IN (0,1)),permissions INTEGER NOT NULL DEFAULT 0 CHECK(permissions BETWEEN 0 AND 7),epoch INTEGER NOT NULL DEFAULT 0,created_at INTEGER NOT NULL,last_login INTEGER,deleted_at INTEGER)",
"CREATE TABLE IF NOT EXISTS staff_sessions(hash TEXT PRIMARY KEY,admin_id INTEGER NOT NULL REFERENCES staff_admins(id) ON DELETE CASCADE,epoch INTEGER NOT NULL,expires INTEGER NOT NULL)",
"CREATE INDEX IF NOT EXISTS staff_session_expiry ON staff_sessions(expires)",
"CREATE TABLE IF NOT EXISTS staff_activity(id INTEGER PRIMARY KEY AUTOINCREMENT,admin_id INTEGER NOT NULL REFERENCES staff_admins(id),event TEXT NOT NULL,detail TEXT NOT NULL,created_at INTEGER NOT NULL)"
];
export function staffModule({db,esc,now,random,hash,page,csrf,redirect,login,rate,ownerEmail,email}){
 const E=esc,base="/index.php?page=master",url=base+"&tab=admins";
 const roleLabels={master:"Secondary Master",admin:"Administrator",staff:"Staff"};
 const roleOf=v=>Object.hasOwn(roleLabels,v)?v:"admin";
 const permissions=[["view",1,"View customers"],["edit",2,"Edit customer names"],["plans",4,"View membership plans"],["status",8,"Enable / disable customers"],["revoke",16,"Revoke customer sessions"],["activity",32,"View customer activity"],["workspaces",64,"View online workspaces"]];
 const legacy=p=>p|((p&2)?8:0);
 const mask=f=>{if(!f.has("account_role")){const preset={viewer:1,support:3,billing:4,admin:7};return legacy(Object.hasOwn(preset,f.get("role"))?preset[f.get("role")]:(f.get("view")==="1"?1:0)|(f.get("edit")==="1"?3:0)|(f.get("plans")==="1"?4:0));}let n=permissions.reduce((m,[k,v])=>m|(f.get(k)==="1"?v:0),0);return n|((n&(2|8|16|64))?1:0);};
 const roleOptions=(role)=>'<label>Account role</label><select name="account_role">'+Object.entries(roleLabels).map(([k,v])=>'<option value="'+k+'"'+(k===role?' selected':'')+'>'+E(v)+'</option>').join("")+'</select>';
 const accessSchema="CREATE TABLE IF NOT EXISTS staff_access(admin_id INTEGER PRIMARY KEY REFERENCES staff_admins(id) ON DELETE CASCADE,account_role TEXT NOT NULL CHECK(account_role IN ('master','admin','staff')),permissions INTEGER NOT NULL CHECK(permissions BETWEEN 0 AND 127))";
 const accessReady=async env=>!!await db(env,"SELECT name FROM sqlite_master WHERE type='table' AND name='staff_access'").first();
 const ensureAccess=async env=>{if(!await accessReady(env))await db(env,accessSchema).run();};
 const legacySQL="(a.permissions | CASE WHEN (a.permissions & 2)=2 THEN 8 ELSE 0 END)";
 const effective=exists=>exists?"COALESCE(x.permissions,"+legacySQL+")":legacySQL;
 const int=v=>Number.isSafeInteger(Number(v))&&Number(v)>0?Number(v):0;
 const clean=(v,n)=>String(v??"").trim().slice(0,n);
 const credential=()=>random().slice(0,40); // generated password: 160 random bits
 const digest=p=>hash("japz-admin-password-v1:"+p);
 const validPassword=p=>typeof p==="string"&&p.length>=12&&p.length<=128&&!p.includes(String.fromCharCode(0));
 const derive=async(p,salt)=>{const enc=new TextEncoder(),key=await crypto.subtle.importKey("raw",enc.encode(p),"PBKDF2",false,["deriveBits"]);return Array.from(new Uint8Array(await crypto.subtle.deriveBits({name:"PBKDF2",hash:"SHA-256",salt:enc.encode(salt),iterations:100000},key,256)),b=>b.toString(16).padStart(2,"0")).join("");};
 const passwordHash=async p=>{const salt=random();return "p2:"+salt+":"+await derive(p,salt);};
 const same=(a,b)=>{if(a.length!==b.length)return false;let n=0;for(let i=0;i<a.length;i++)n|=a.charCodeAt(i)^b.charCodeAt(i);return n===0;};
 const passwordOK=async(p,stored)=>{if(!validPassword(p))return false;const m=/^p2:([a-f0-9]{64}):([a-f0-9]{64})$/.exec(stored);if(m)return same(await derive(p,m[1]),m[2]);return /^[a-f0-9]{40}$/.test(p)&&/^[a-f0-9]{64}$/.test(stored)&&same(await digest(p),stored);};
 const eye=(id)=>'<button type="button" class="cc-eye" data-password-toggle="'+id+'" aria-label="Show password" aria-pressed="false" title="Show password"><span class="cc-eye-open" aria-hidden="true"><svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M2 12s3.6-6 10-6 10 6 10 6-3.6 6-10 6-10-6-10-6Z"/><circle cx="12" cy="12" r="3"/></svg></span><span class="cc-eye-closed" aria-hidden="true"><svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M2 12s3.6-6 10-6 10 6 10 6-3.6 6-10 6-10-6-10-6Z"/><path d="m3 3 18 18"/></svg></span></button>';
 const passwordFields=(key)=>'<div class="st-password-grid">'+[["Password","password","pw"],["Confirm password","password_confirm","confirm"]].map(([label,name,suffix])=>{const id="staff-"+key+"-"+suffix;return '<div><label for="'+id+'">'+label+'</label><div class="st-password"><input id="'+id+'" type="password" name="'+name+'" required minlength="12" maxlength="128" autocomplete="new-password" placeholder="'+(name==="password"?"Enter password":"Repeat password")+'">'+eye(id)+'</div></div>';}).join("")+'</div><p class="muted">Use 12–128 characters. Never enter a Gmail password.</p>';

 const tokenHash=t=>hash("japz-admin-session-v1:"+t);
 const has=(s,p)=>(s.u.permissions&p)===p;
 const ready=async env=>!!await db(env,"SELECT name FROM sqlite_master WHERE type='table' AND name='staff_admins'").first();
 const back=(msg,group="master")=>new Response(null,{status:303,headers:{Location:url+"&group="+roleOf(group)+"&notice="+encodeURIComponent(msg),"Cache-Control":"no-store"}});
 const audit=(env,s,event,detail)=>db(env,"INSERT INTO audit(user_id,event,detail,created_at) SELECT ?,?,?,? WHERE changes()>0",s.u.id,event,detail,now());
 const section=(t,b)=>'<section><h2>'+E(t)+'</h2>'+b+'</section>';
 function fields(p=0){return '<div class="st-perms">'+permissions.map(([k,v,label])=>'<label class="st-toggle"><span>'+E(label)+'</span><input type="checkbox" name="'+k+'" value="1" '+((p&v)?'checked':'')+'><i aria-hidden="true"></i></label>').join("")+'</div><p class="muted">Customer view is automatically enabled when customer management or workspace access is granted.</p>';}
 const protectedFields=(owner=false)=>'<div class="st-perms">'+["Manage Master / Admin / Staff accounts","Create / delete customer accounts","Change billing and payments","Edit database records","Manage email and system settings","View private security configuration"].map(label=>'<label class="st-toggle"><span>'+E(label)+' · Primary Master only</span><input type="checkbox" '+(owner?'checked ':'')+'disabled><i aria-hidden="true"></i></label>').join("")+'</div>';
 async function ownerPage(env,s,requestUrl){
  const token=await csrf(s.token);
  const form=(action,id,inside,label)=>'<form method="post" action="'+base+'"><input type="hidden" name="csrf" value="'+token+'"><input type="hidden" name="action" value="'+action+'"><input type="hidden" name="id" value="'+E(id)+'"><input type="hidden" name="group" value="'+group+'">'+inside+'<button>'+E(label)+'</button></form>';
  const query=requestUrl?.searchParams||new URLSearchParams(),status=["enabled","inactive","session"].includes(query.get("status"))?query.get("status"):"all",search=String(query.get("q")||"").trim().slice(0,100),offset=Math.min(100000,Math.max(0,parseInt(query.get("offset")||"0",10)||0));
  const link=(extra="")=>base+"&amp;tab=admins"+extra;
  const group=roleOf(query.get("group")||"master");
  let b='<style>.st-password-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px}.st-password{position:relative}.st-password input{padding-right:54px}.st-password button.cc-eye{position:absolute;right:5px;top:5px;width:38px;height:38px;min-height:0;margin:0;padding:6px;border:0;border-radius:8px;background:#28241d;color:#e8c36a;display:grid;place-items:center}.cc-eye span{display:flex}.cc-eye .cc-eye-closed,.cc-eye[aria-pressed="true"] .cc-eye-open{display:none}.cc-eye[aria-pressed="true"] .cc-eye-closed{display:flex}@media(max-width:650px){.st-password-grid{grid-template-columns:1fr;gap:0}}.st-perms{display:grid;gap:8px}.st-toggle{display:flex;align-items:center;gap:12px;justify-content:space-between;padding:12px;border:1px solid #4b4437;border-radius:10px;margin:0;color:#ddd;cursor:pointer}.st-toggle span{flex:1}.st-toggle input{position:absolute;opacity:0;width:1px!important}.st-toggle i{width:42px;height:23px;border-radius:20px;background:#47474d;position:relative;flex:none}.st-toggle i:after{content:"";position:absolute;left:3px;top:3px;width:17px;height:17px;background:#fff;border-radius:50%;transition:transform .15s}.st-toggle input:checked+i{background:#c49a47}.st-toggle input:checked+i:after{transform:translateX(19px)}.st-toggle input:focus-visible+i{outline:2px solid #fff;outline-offset:3px}.st-toggle input:disabled+i{opacity:.4}.st-role-nav{display:flex;gap:8px;flex-wrap:wrap;margin:14px 0}.st-role-nav a{flex:1;text-align:center;padding:13px;border:1px solid #7b633b;border-radius:10px;text-decoration:none}.st-role-nav a.selected{background:#e8c36a;color:#151515;font-weight:700}.st-hero{padding:22px;border:1px solid #9f793f;border-radius:18px;background:linear-gradient(125deg,#3e2d16,#17191e 72%)}.st-hero h2{font-size:25px;color:#f1d08a;margin:8px 0}.st-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px}.st-metric{border:1px solid #685537;border-radius:12px;background:#191a1e;padding:14px;color:#eee;text-decoration:none}.st-metric strong{display:block;font-size:25px;color:#f0d18d;margin:4px 0}.st-card{border:1px solid #655239;border-radius:13px;padding:14px;margin:12px 0;background:#191a1e}.st-title{display:flex;justify-content:space-between;gap:8px;align-items:center;flex-wrap:wrap}.st-title strong{font-size:16px;color:#f1d28e}.st-card details{margin-top:12px}.st-card summary{color:#e8c36a;cursor:pointer;padding:8px}.st-actions{display:flex;gap:10px;flex-wrap:wrap}.st-actions form{flex:1;min-width:125px}.st-status{font-size:12px;border:1px solid #80704f;border-radius:8px;padding:5px 8px}.st-create input,.st-create select{min-height:46px}.st-create input[type=checkbox],.st-card input[type=checkbox]{min-height:0;width:18px!important;accent-color:#e8c36a}@media(max-width:600px){.st-grid{gap:8px}.st-hero h2{font-size:22px}}</style><p><a href="'+base+'">← Master overview</a></p><section class="st-hero"><small>JAPZ · ACCESS CONTROL</small><h2>User &amp; Role Management</h2><p>Private staff accounts and controlled privileges.</p></section><div class="st-card"><div class="st-title"><strong>Primary Master · Protected owner</strong><span class="st-status">Always enabled</span></div><p>'+E(s.u.email)+'</p><small>Full access. Cannot be disabled or deleted through this console.</small><p><a href="'+base+'&amp;tab=profile">Edit Primary Master profile</a></p><details><summary>Primary Master · All permissions enabled</summary>'+fields(127).replaceAll('type="checkbox"','type="checkbox" disabled')+protectedFields(true)+'</details></div>';
  const notice=String(query.get("notice")||"").slice(0,160);if(notice)b+='<p class="notice">'+E(notice)+'</p>';
  if(!await ready(env))return page("Administrators",b+section("Initialize administrators",'<p>Adds separate admin and session tables without changing existing records.</p>'+form("staff_setup","","","Initialize admin module")));
  await ensureAccess(env);
  b+='<nav class="st-role-nav">'+Object.entries(roleLabels).map(([k,v])=>'<a class="'+(group===k?"selected":"")+'" href="'+link("&amp;group="+k)+'">'+E(k==="master"?"Master accounts":k==="admin"?"Admin accounts":"Staff accounts")+'</a>').join("")+'</nav>';
  const stats=await db(env,"SELECT COUNT(*) total,COALESCE(SUM(a.enabled=1),0) enabled,COALESCE(SUM(a.enabled=0),0) inactive,COALESCE(SUM(a.enabled=1 AND EXISTS(SELECT 1 FROM staff_sessions t WHERE t.admin_id=a.id AND t.epoch=a.epoch AND t.expires>=?)),0) sessions FROM staff_admins a LEFT JOIN staff_access x ON x.admin_id=a.id WHERE a.deleted_at IS NULL AND COALESCE(x.account_role,'admin')=?",now(),group).first();
  b+='<div class="st-grid">'+[["All staff",stats.total,"all"],["Enabled",stats.enabled,"enabled"],["Inactive / disabled",stats.inactive,"inactive"],["Valid sessions",stats.sessions,"session"]].map(([label,n,f])=>'<a class="st-metric" href="'+link("&amp;group="+group+"&amp;status="+f)+'"><small>'+E(label)+'</small><strong>'+E(n)+'</strong></a>').join("")+'</div>';
  b+='<section class="st-create"><small>NEW '+E(roleLabels[group].toUpperCase())+'</small><h2>＋ Create '+E(roleLabels[group])+' account</h2>'+form("staff_create","",'<label>Full name</label><input name="name" required maxlength="100" placeholder="Full name"><label>Email address</label><input name="email" type="email" required maxlength="254" placeholder="name@example.com">'+passwordFields("create") +roleOptions(group)+'<h3>Permission switches</h3>'+fields(group==="master"?127:group==="admin"?15:1)+'<details><summary>Protected owner permissions</summary>'+protectedFields()+'</details><label>Account status</label><select name="initial_status"><option value="enabled">Enabled</option><option value="inactive">Inactive</option></select>',"Create account")+'<p class="muted">The password is saved securely and cannot be retrieved. Share it privately.</p></section>';
  const filter=status==="enabled"?" AND a.enabled=1":status==="inactive"?" AND a.enabled=0":status==="session"?" AND a.enabled=1 AND EXISTS(SELECT 1 FROM staff_sessions z WHERE z.admin_id=a.id AND z.epoch=a.epoch AND z.expires>=?)":"";
  const rows=(await db(env,"SELECT a.id,a.email,a.name,COALESCE(x.account_role,'admin') account_role,"+effective(true)+" permissions,a.enabled,a.last_login,(SELECT COUNT(*) FROM staff_sessions t WHERE t.admin_id=a.id AND t.epoch=a.epoch AND t.expires>=?) sessions FROM staff_admins a LEFT JOIN staff_access x ON x.admin_id=a.id WHERE a.deleted_at IS NULL AND COALESCE(x.account_role,'admin')=? AND (instr(lower(a.name),lower(?))>0 OR instr(lower(a.email),lower(?))>0 OR ?='')"+filter+" ORDER BY a.id ASC LIMIT 25 OFFSET ?",now(),group,search,search,search,...(status==="session"?[now()]:[]),offset).all()).results;
  b+=section("Console user list",'<form method="get" action="/index.php"><input type="hidden" name="page" value="master"><input type="hidden" name="tab" value="admins"><input type="hidden" name="group" value="'+group+'"><input type="hidden" name="status" value="'+status+'"><label>Search name or email</label><input type="search" name="q" maxlength="100" value="'+E(search)+'"><button>Search</button></form>'+(rows.length?"":"<p>No matching users.</p>"));
  for(const [i,u] of rows.entries())b+='<div class="st-card"><div class="st-title"><strong>'+E(offset+i+1)+'. '+E(u.name)+'</strong><span class="st-status">'+(!u.enabled?"Inactive":u.sessions?"Enabled · valid session":"Enabled · no valid session")+'</span></div><p>'+E(u.email)+' · '+E(roleLabels[u.account_role])+'</p><small>Last login: '+E(u.last_login?new Date(u.last_login*1000).toISOString():"Never")+'</small><details><summary>Edit user and privileges</summary>'+form("staff_save",u.id,'<label>Name</label><input name="name" required maxlength="100" value="'+E(u.name)+'">'+roleOptions(u.account_role)+fields(u.permissions)+'<details><summary>Protected owner permissions</summary>'+protectedFields()+'</details>',"Save privileges")+'<div class="st-actions">'+form(u.enabled?"staff_disable":"staff_enable",u.id,"",u.enabled?"Disable user":"Enable user")+form("staff_revoke",u.id,"","Revoke sessions")+'</div><details><summary>Change password</summary>'+form("staff_reset",u.id,passwordFields("reset-"+u.id),"Save new password")+'</details></details><details><summary>Delete user</summary>'+form("staff_delete",u.id,'<label>Type DELETE to confirm</label><input name="confirm" required maxlength="6">',"Delete user")+'</details></div>';
  const qs="&amp;group="+group+"&amp;status="+status+"&amp;q="+encodeURIComponent(search);
  b+='<p class="pager">'+(offset?'<a href="'+link(qs+"&amp;offset="+Math.max(0,offset-25))+'">Previous</a> ':"")+(rows.length===25?'<a href="'+link(qs+"&amp;offset="+(offset+25))+'">Next</a>':"")+'</p>';
  const history=(await db(env,"SELECT h.event,h.detail,h.created_at,a.name FROM staff_activity h JOIN staff_admins a ON a.id=h.admin_id ORDER BY h.id DESC LIMIT 50").all()).results;
  b+=section("Recent administrator activity",history.length?history.map(h=>'<p>'+E(h.name)+' · '+E(h.event)+' · '+E(h.detail)+' <small>'+E(new Date(h.created_at*1000).toISOString())+'</small></p>').join(""):"No activity recorded.");
  b+='<script>'+"document.addEventListener(\"click\",function(e){const b=e.target.closest(\"button[data-password-toggle]\");if(!b)return;const p=document.getElementById(b.dataset.passwordToggle);if(!p)return;const show=p.type===\"password\";p.type=show?\"text\":\"password\";b.setAttribute(\"aria-pressed\",String(show));b.setAttribute(\"aria-label\",show?\"Hide password\":\"Show password\");b.title=show?\"Hide password\":\"Show password\";});document.addEventListener(\"submit\",function(e){e.target.querySelectorAll(\"button[data-password-toggle]\").forEach(function(b){const p=document.getElementById(b.dataset.passwordToggle);if(p)p.type=\"password\";});});"+'</script>';
  return page("Administrators",b);
 }
 async function ownerAction(env,s,f){
  const action=f.get("action"),reply=msg=>back(msg,f.get("account_role")||f.get("group")||"master");if(!action?.startsWith("staff_"))return null;
  if(action==="staff_setup"){await env.DB.batch([...schema,accessSchema].map(q=>db(env,q)));return reply("Admin tables initialized.");}
  if(!await ready(env))return reply("Initialize the admin module first.");
  await ensureAccess(env);
  const id=int(f.get("id")),name=clean(f.get("name"),100),email=clean(f.get("email"),254).toLowerCase(),p=mask(f),role=roleOf(f.get("account_role"));
  if(action==="staff_create"||action==="staff_reset"){
   const supplied=f.has("password")||f.has("password_confirm")||f.has("account_role");
   const password=supplied?String(f.get("password")||""):credential();
   if(supplied&&(!validPassword(password)||password!==f.get("password_confirm")))return reply("Enter matching passwords of 12–128 characters.");
   const h=supplied?await passwordHash(password):await digest(password);
   if(action==="staff_create"&&(!name||!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)||email===ownerEmail(env)))return reply("Enter a valid administrator name and distinct email.");
   if(action==="staff_reset"&&!id)return reply("Invalid administrator.");
   const q=action==="staff_create"?db(env,"INSERT OR IGNORE INTO staff_admins(email,name,credential_hash,permissions,created_at,enabled) VALUES(?,?,?,?,?,?)",email,name,h,p&7,now(),f.get("initial_status")==="inactive"?0:1):db(env,"UPDATE staff_admins SET credential_hash=?,epoch=epoch+1 WHERE id=? AND deleted_at IS NULL",h,id);
   const writes=[q];if(action==="staff_create")writes.push(db(env,"INSERT INTO staff_access(admin_id,account_role,permissions) SELECT id,?,? FROM staff_admins WHERE email=? AND changes()>0",role,p,email));writes.push(audit(env,s,action,action==="staff_create"?email:"#"+id));const r=await env.DB.batch(writes);
   if(!r[0].meta.changes)return reply("Account already exists or was not found.");
   if(supplied)return reply(action==="staff_create"?"Account created successfully. Sign in with the chosen email and password.":"Password changed. Previous sessions revoked.");
   return page("Administrator password",section("Save this password now",'<p>It is displayed once and cannot be retrieved.</p><input readonly value="'+E(password)+'"><p>Use the same Master Console sign-in page with the administrator email and this password.</p><a href="'+url+'&amp;group='+role+'">Back to users</a>'));
  }
  if(!id)return reply("Invalid administrator.");
  let q;
  if(action==="staff_save"&&name)q=db(env,"UPDATE staff_admins SET name=?,permissions=?,epoch=epoch+1 WHERE id=? AND deleted_at IS NULL",name,p&7,id);
  else if(action==="staff_revoke")q=db(env,"UPDATE staff_admins SET epoch=epoch+1 WHERE id=? AND deleted_at IS NULL",id);
  else if(action==="staff_enable"||action==="staff_disable")q=db(env,"UPDATE staff_admins SET enabled=?,epoch=epoch+1 WHERE id=? AND deleted_at IS NULL",action==="staff_enable"?1:0,id);
  else if(action==="staff_delete"&&f.get("confirm")==="DELETE")q=db(env,"UPDATE staff_admins SET email=?,name='Deleted admin',credential_hash='DELETED',enabled=0,permissions=0,epoch=epoch+1,deleted_at=? WHERE id=? AND deleted_at IS NULL","deleted-"+random()+"@example.invalid",now(),id);
  else return reply("Invalid operation.");
  const writes=[q];if(action==="staff_save")writes.push(db(env,"INSERT INTO staff_access(admin_id,account_role,permissions) SELECT id,?,? FROM staff_admins WHERE id=? AND changes()>0 ON CONFLICT(admin_id) DO UPDATE SET account_role=excluded.account_role,permissions=excluded.permissions",role,p,id));writes.push(audit(env,s,action,"#"+id));const r=await env.DB.batch(writes);return reply(r[0].meta.changes?"Changes saved. Previous admin sessions revoked.":"No record changed.");
 }
 const otp=recoveryCodes({db,now,rate});
 const otpTable="CREATE TABLE IF NOT EXISTS staff_recovery(admin_id INTEGER PRIMARY KEY REFERENCES staff_admins(id) ON DELETE CASCADE,digest TEXT NOT NULL,epoch INTEGER NOT NULL,expires INTEGER NOT NULL)";
 async function recover(env,req,f){
  const address=String(f.get("email")||"").trim().toLowerCase(),request=f.get("action")==="staff_otp_request";
  const reply=(msg,status=200,step=request?"confirm":"request")=>login(msg,status,false,null,step,address);
  if(!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(address)||address.length>254)return reply("Enter a valid email address.",400,"request");
  if(!await email.ready(env))return reply("Email recovery is unavailable. Contact the Primary Master.",503,"request");
  if(!await otp.allowed(env,req,"console",request?"request":"confirm",address,request?3:5))return reply("Too many attempts. Try again later.",429,request?"request":"confirm");
  if(!await ready(env))return reply(request?"If eligible, a code will be sent.":"Invalid or expired code.",request?200:400,"confirm");
  await db(env,otpTable).run();
  const u=await db(env,"SELECT id,name,email,epoch FROM staff_admins WHERE email=? AND enabled=1 AND deleted_at IS NULL",address).first();
  if(request){if(u&&address!==ownerEmail(env)){const code=otp.code(),h=await otp.digest(env,"console",address,code);await db(env,"INSERT INTO staff_recovery(admin_id,digest,epoch,expires) VALUES(?,?,?,?) ON CONFLICT(admin_id) DO UPDATE SET digest=excluded.digest,epoch=excluded.epoch,expires=excluded.expires",u.id,h,u.epoch,now()+600).run();if(!await email.send(env,"reset_otp",{...u,otp:code},""))await db(env,"DELETE FROM staff_recovery WHERE admin_id=? AND digest=?",u.id,h).run();}return reply("If eligible, a six-digit code has been sent. Primary Master recovery uses the hosting account.",200,"confirm");}
  const password=String(f.get("password")||""),code=String(f.get("code")||"");
  if(!u||address===ownerEmail(env)||!/^\d{6}$/.test(code)||!validPassword(password)||password!==f.get("password_confirm"))return reply("Invalid code or mismatched password.",400,"confirm");
  const h=await otp.digest(env,"console",address,code),ph=await passwordHash(password),r=await env.DB.batch([db(env,"UPDATE staff_admins SET credential_hash=?,epoch=epoch+1 WHERE id=? AND epoch=? AND enabled=1 AND deleted_at IS NULL AND EXISTS(SELECT 1 FROM staff_recovery WHERE admin_id=? AND digest=? AND epoch=? AND expires>=?)",ph,u.id,u.epoch,u.id,h,u.epoch,now()),db(env,"DELETE FROM staff_recovery WHERE admin_id=? AND digest=?",u.id,h)]);
  return r[0].meta.changes?login("Password changed. Sign in with your new password."):reply("Invalid or expired code.",400,"confirm");
 }
 async function signIn(env,req,email,password){
  if(!await ready(env))return login("Sign-in failed.",403);
  if(!await rate(env,req,"staff-login",8))return login("Too many attempts. Try again later.",429);
  const u=await db(env,"SELECT id,credential_hash,epoch FROM staff_admins WHERE email=? AND enabled=1 AND deleted_at IS NULL",email).first();
  if(!u||!await passwordOK(password,u.credential_hash))return login("Sign-in failed.",403);
  const token=random(),h=await tokenHash(token),t=now();
  await env.DB.batch([db(env,"DELETE FROM staff_sessions WHERE admin_id=? AND expires<?",u.id,t),db(env,"INSERT INTO staff_sessions(hash,admin_id,epoch,expires) VALUES(?,?,?,?)",h,u.id,u.epoch,t+3600),db(env,"UPDATE staff_admins SET last_login=? WHERE id=?",t,u.id),db(env,"INSERT INTO staff_activity(admin_id,event,detail,created_at) VALUES(?,'Admin login','Private console',?)",u.id,t)]);
  return redirect(token);
 }
 async function session(env,token){
  if(!await ready(env))return null;
  const h=await tokenHash(token);
  const ext=await accessReady(env);
  const u=await db(env,"SELECT a.id,a.email,a.name,"+effective(ext)+" permissions,a.epoch,"+(ext?"COALESCE(x.account_role,'admin')":"'admin'")+" account_role FROM staff_sessions s JOIN staff_admins a ON a.id=s.admin_id "+(ext?"LEFT JOIN staff_access x ON x.admin_id=a.id ":"")+"WHERE s.hash=? AND s.expires>=? AND s.epoch=a.epoch AND a.enabled=1 AND a.deleted_at IS NULL",h,now()).first();
  return u?{u,token,digest:h,staff:true}:null;
 }
 async function view(env,s,requestUrl){
  const token=await csrf(s.token);
  const form=(action,id,inside,label)=>'<form method="post" action="'+base+'"><input type="hidden" name="csrf" value="'+token+'"><input type="hidden" name="action" value="'+action+'"><input type="hidden" name="id" value="'+E(id)+'">'+inside+'<button>'+E(label)+'</button></form>';
  let b=section((roleLabels[s.u.account_role]||"Administrator")+" · "+s.u.name,'<p>'+E(s.u.email)+'</p>'+form("logout","","","Sign out"))+'<nav class="menu"><a href="'+base+'">Overview</a>'+(has(s,1)?'<a href="'+base+'&amp;tab=customers">Customers</a>':'')+(has(s,4)?'<a href="'+base+'&amp;tab=plans">Membership plans</a>':'')+(has(s,32)?'<a href="'+base+'&amp;tab=activity">Customer activity</a>':'')+(has(s,64)?'<a href="'+base+'&amp;tab=workspaces">Online workspaces</a>':'')+'</nav>';
  const tab=requestUrl.searchParams.get("tab")||"dashboard",offset=Math.min(100000,Math.max(0,parseInt(requestUrl.searchParams.get("offset")||"0",10)||0));
  if(tab==="customers"&&has(s,1)){
   const rows=(await db(env,"SELECT id,name,email,enabled,verified FROM users WHERE role='customer' AND deleted_at IS NULL ORDER BY id DESC LIMIT 25 OFFSET ?",offset).all()).results;
   for(const u of rows)b+=section(u.name,'<p>'+E(u.email)+' · '+(u.enabled?"Enabled":"Disabled")+'</p>'+(has(s,2)?form("staff_customer_edit",u.id,'<label>Name</label><input name="name" required maxlength="100" value="'+E(u.name)+'">',"Save name"):"")+(has(s,8)?form(u.enabled?"staff_customer_disable":"staff_customer_enable",u.id,"",u.enabled?"Disable customer":"Enable customer"):"")+(has(s,16)?form("staff_customer_revoke",u.id,"","Revoke sessions"):""));
   if(!rows.length)b+=section("Customers","No customer records.");
   if(rows.length===25)b+='<a href="'+base+'&amp;tab=customers&amp;offset='+(offset+25)+'">Next</a>';
  }else if(tab==="plans"&&has(s,4)){
   const rows=(await db(env,"SELECT name,currency,amount_minor,days,country,enabled FROM plans ORDER BY id DESC LIMIT 25 OFFSET ?",offset).all()).results;
   for(const p of rows)b+=section(p.name,E(p.currency)+" "+(p.amount_minor/100).toFixed(2)+" · "+E(p.days)+" days · "+E(p.country)+" · "+(p.enabled?"Enabled":"Disabled"));
   if(!rows.length)b+=section("Plans","No membership plans.");
   if(rows.length===25)b+='<a href="'+base+'&amp;tab=plans&amp;offset='+(offset+25)+'">Next</a>';
  }else if(tab==="activity"&&has(s,32)){
   const rows=(await db(env,"SELECT a.event,a.created_at,u.name FROM audit a JOIN users u ON u.id=a.user_id WHERE u.role='customer' AND u.deleted_at IS NULL ORDER BY a.id DESC LIMIT 25 OFFSET ?",offset).all()).results;for(const u of rows)b+=section(u.name,E(u.event)+" · "+E(new Date(u.created_at*1000).toISOString()));if(!rows.length)b+=section("Customer activity","No activity.");
  }else if(tab==="workspaces"&&has(s,64)){
   const rows=(await db(env,"SELECT name,email,enabled,verified,last_login,platform FROM users WHERE role='customer' AND deleted_at IS NULL ORDER BY id LIMIT 25 OFFSET ?",offset).all()).results;for(const u of rows)b+=section(u.name,E(u.email)+" · "+(u.enabled&&u.verified?"Eligible":"Unavailable")+" · "+E(u.platform||"No login"));if(!rows.length)b+=section("Online workspaces","No accounts.");
  }else if(tab==="dashboard")b+=section("Assigned access","Only modules granted by the Primary Master are available. Payments, database access, account deletion and admin management are owner-only.");
  else return page("Access denied",b+section("Access denied","This module is not assigned to your administrator account."),403);
  return page("JAPZ administrator",b);
 }
 async function mutate(env,s,f){
  const a=f.get("action"),id=int(f.get("id"));
  if(a==="logout"){await db(env,"DELETE FROM staff_sessions WHERE hash=?",s.digest).run();return redirect("",0);}
  const bit=a==="staff_customer_edit"?2:a==="staff_customer_enable"||a==="staff_customer_disable"?8:a==="staff_customer_revoke"?16:0;
  if(!bit||!has(s,bit)||!id)return page("Access denied","<section>Permission denied.</section>",403);
  const ext=await accessReady(env);
  const guard=" AND EXISTS(SELECT 1 FROM staff_admins a "+(ext?"LEFT JOIN staff_access x ON x.admin_id=a.id ":"")+"WHERE a.id=? AND a.epoch=? AND a.enabled=1 AND a.deleted_at IS NULL AND ("+effective(ext)+" & "+bit+")="+bit+")";
  let q;const name=clean(f.get("name"),100);
  if(a==="staff_customer_edit"&&name)q=db(env,"UPDATE users SET name=? WHERE id=? AND role='customer' AND deleted_at IS NULL"+guard,name,id,s.u.id,s.u.epoch);
  else if(a==="staff_customer_disable"||a==="staff_customer_enable")q=db(env,"UPDATE users SET enabled=?,auth_epoch=auth_epoch+1 WHERE id=? AND role='customer' AND deleted_at IS NULL"+guard,a==="staff_customer_enable"?1:0,id,s.u.id,s.u.epoch);
  else if(a==="staff_customer_revoke")q=db(env,"UPDATE users SET auth_epoch=auth_epoch+1 WHERE id=? AND role='customer' AND deleted_at IS NULL"+guard,id,s.u.id,s.u.epoch);
  else return page("Access denied","<section>Permission denied.</section>",403);
  await env.DB.batch([q,db(env,"INSERT INTO staff_activity(admin_id,event,detail,created_at) SELECT ?,?,?,? WHERE changes()>0",s.u.id,a,"#"+id,now())]);
  return new Response(null,{status:303,headers:{Location:base+"&tab=customers","Cache-Control":"no-store"}});
 }
 return {ownerPage,ownerAction,signIn,session,view,mutate,recover};
}
