// Delegated administrators are separate from customer and Primary Master identities.
export const schema=[
"CREATE TABLE IF NOT EXISTS staff_admins(id INTEGER PRIMARY KEY AUTOINCREMENT,email TEXT NOT NULL UNIQUE,name TEXT NOT NULL,credential_hash TEXT NOT NULL,enabled INTEGER NOT NULL DEFAULT 1 CHECK(enabled IN (0,1)),permissions INTEGER NOT NULL DEFAULT 0 CHECK(permissions BETWEEN 0 AND 7),epoch INTEGER NOT NULL DEFAULT 0,created_at INTEGER NOT NULL,last_login INTEGER,deleted_at INTEGER)",
"CREATE TABLE IF NOT EXISTS staff_sessions(hash TEXT PRIMARY KEY,admin_id INTEGER NOT NULL REFERENCES staff_admins(id) ON DELETE CASCADE,epoch INTEGER NOT NULL,expires INTEGER NOT NULL)",
"CREATE INDEX IF NOT EXISTS staff_session_expiry ON staff_sessions(expires)",
"CREATE TABLE IF NOT EXISTS staff_activity(id INTEGER PRIMARY KEY AUTOINCREMENT,admin_id INTEGER NOT NULL REFERENCES staff_admins(id),event TEXT NOT NULL,detail TEXT NOT NULL,created_at INTEGER NOT NULL)"
];
export function staffModule({db,esc,now,random,hash,page,csrf,redirect,login,rate,ownerEmail}){
 const E=esc,base="/index.php?page=master",url=base+"&tab=admins";
 const roles={viewer:1,support:3,billing:4,admin:7};
 const mask=f=>Object.hasOwn(roles,f.get("role"))?roles[f.get("role")]:(f.get("view")==="1"?1:0)|(f.get("edit")==="1"?3:0)|(f.get("plans")==="1"?4:0);
 const roleName=p=>({0:"No privileges",1:"Viewer",3:"Customer support",4:"Billing viewer",7:"Administrator"}[p]||"Custom privileges");
 const presets=()=>'<label>Role preset</label><select name="role"><option value="custom">Custom privileges — select below</option><option value="admin">Administrator</option><option value="support">Customer support</option><option value="viewer">Viewer</option><option value="billing">Billing viewer</option></select><p class="muted">Named roles override the custom privilege checkboxes. Owner-only modules are never delegated.</p>';
 const int=v=>Number.isSafeInteger(Number(v))&&Number(v)>0?Number(v):0;
 const clean=(v,n)=>String(v??"").trim().slice(0,n);
 const credential=()=>random().slice(0,40); // generated password: 160 random bits
 const digest=p=>hash("japz-admin-password-v1:"+p);
 const tokenHash=t=>hash("japz-admin-session-v1:"+t);
 const has=(s,p)=>(s.u.permissions&p)===p;
 const ready=async env=>!!await db(env,"SELECT name FROM sqlite_master WHERE type='table' AND name='staff_admins'").first();
 const back=msg=>new Response(null,{status:303,headers:{Location:url+"&notice="+encodeURIComponent(msg),"Cache-Control":"no-store"}});
 const audit=(env,s,event,detail)=>db(env,"INSERT INTO audit(user_id,event,detail,created_at) SELECT ?,?,?,? WHERE changes()>0",s.u.id,event,detail,now());
 const section=(t,b)=>'<section><h2>'+E(t)+'</h2>'+b+'</section>';
 function fields(p=0){return '<label><input style="width:auto" type="checkbox" name="view" value="1" '+(p&1?"checked":"")+'> View customers</label><label><input style="width:auto" type="checkbox" name="edit" value="1" '+(p&2?"checked":"")+'> Edit customer names and enable/disable (includes view)</label><label><input style="width:auto" type="checkbox" name="plans" value="1" '+(p&4?"checked":"")+'> View membership plans</label>'}
 async function ownerPage(env,s,requestUrl){
  const token=await csrf(s.token);
  const form=(action,id,inside,label)=>'<form method="post" action="'+base+'"><input type="hidden" name="csrf" value="'+token+'"><input type="hidden" name="action" value="'+action+'"><input type="hidden" name="id" value="'+E(id)+'">'+inside+'<button>'+E(label)+'</button></form>';
  const query=requestUrl?.searchParams||new URLSearchParams(),status=["enabled","inactive","session"].includes(query.get("status"))?query.get("status"):"all",search=String(query.get("q")||"").trim().slice(0,100),offset=Math.min(100000,Math.max(0,parseInt(query.get("offset")||"0",10)||0));
  const link=(extra="")=>base+"&amp;tab=admins"+extra;
  let b='<style>.st-hero{padding:22px;border:1px solid #9f793f;border-radius:18px;background:linear-gradient(125deg,#3e2d16,#17191e 72%)}.st-hero h2{font-size:25px;color:#f1d08a;margin:8px 0}.st-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px}.st-metric{border:1px solid #685537;border-radius:12px;background:#191a1e;padding:14px;color:#eee;text-decoration:none}.st-metric strong{display:block;font-size:25px;color:#f0d18d;margin:4px 0}.st-card{border:1px solid #655239;border-radius:13px;padding:14px;margin:12px 0;background:#191a1e}.st-title{display:flex;justify-content:space-between;gap:8px;align-items:center;flex-wrap:wrap}.st-title strong{font-size:16px;color:#f1d28e}.st-card details{margin-top:12px}.st-card summary{color:#e8c36a;cursor:pointer;padding:8px}.st-actions{display:flex;gap:10px;flex-wrap:wrap}.st-actions form{flex:1;min-width:125px}.st-status{font-size:12px;border:1px solid #80704f;border-radius:8px;padding:5px 8px}.st-create input,.st-create select{min-height:46px}.st-create input[type=checkbox],.st-card input[type=checkbox]{min-height:0;width:18px!important;accent-color:#e8c36a}@media(max-width:600px){.st-grid{gap:8px}.st-hero h2{font-size:22px}}</style><p><a href="'+base+'">← Master overview</a></p><section class="st-hero"><small>JAPZ · ACCESS CONTROL</small><h2>User &amp; Role Management</h2><p>Private staff accounts and controlled privileges.</p></section><div class="st-card"><div class="st-title"><strong>Primary Master · Protected owner</strong><span class="st-status">Always enabled</span></div><p>'+E(s.u.email)+'</p><small>Full access. Cannot be disabled or deleted through this console.</small></div>';
  const notice=String(query.get("notice")||"").slice(0,160);if(notice)b+='<p class="notice">'+E(notice)+'</p>';
  if(!await ready(env))return page("Administrators",b+section("Initialize administrators",'<p>Adds separate admin and session tables without changing existing records.</p>'+form("staff_setup","","","Initialize admin module")));
  const stats=await db(env,"SELECT COUNT(*) total,COALESCE(SUM(enabled=1),0) enabled,COALESCE(SUM(enabled=0),0) inactive,COALESCE(SUM(enabled=1 AND EXISTS(SELECT 1 FROM staff_sessions t WHERE t.admin_id=staff_admins.id AND t.epoch=staff_admins.epoch AND t.expires>=?)),0) sessions FROM staff_admins WHERE deleted_at IS NULL",now()).first();
  b+='<div class="st-grid">'+[["All staff",stats.total,"all"],["Enabled",stats.enabled,"enabled"],["Inactive / disabled",stats.inactive,"inactive"],["Valid sessions",stats.sessions,"session"]].map(([label,n,f])=>'<a class="st-metric" href="'+link("&amp;status="+f)+'"><small>'+E(label)+'</small><strong>'+E(n)+'</strong></a>').join("")+'</div>';
  b+='<section class="st-create"><h2>＋ Create console user</h2>'+form("staff_create","",'<label>Full name</label><input name="name" required maxlength="100" placeholder="Staff name"><label>Email address</label><input name="email" type="email" required maxlength="254" placeholder="name@example.com">'+presets()+'<h3>Individual privileges</h3>'+fields()+'<label>Account status</label><select name="initial_status"><option value="enabled">Enabled</option><option value="inactive">Inactive</option></select>',"Create console user")+'<p class="muted">A secure generated password is displayed once. Share it privately.</p></section>';
  const filter=status==="enabled"?" AND a.enabled=1":status==="inactive"?" AND a.enabled=0":status==="session"?" AND a.enabled=1 AND EXISTS(SELECT 1 FROM staff_sessions z WHERE z.admin_id=a.id AND z.epoch=a.epoch AND z.expires>=?)":"";
  const rows=(await db(env,"SELECT a.id,a.email,a.name,a.permissions,a.enabled,a.last_login,(SELECT COUNT(*) FROM staff_sessions t WHERE t.admin_id=a.id AND t.epoch=a.epoch AND t.expires>=?) sessions FROM staff_admins a WHERE a.deleted_at IS NULL AND (instr(lower(a.name),lower(?))>0 OR instr(lower(a.email),lower(?))>0 OR ?='')"+filter+" ORDER BY a.id ASC LIMIT 25 OFFSET ?",now(),search,search,search,...(status==="session"?[now()]:[]),offset).all()).results;
  b+=section("Console user list",'<form method="get" action="/index.php"><input type="hidden" name="page" value="master"><input type="hidden" name="tab" value="admins"><input type="hidden" name="status" value="'+status+'"><label>Search name or email</label><input type="search" name="q" maxlength="100" value="'+E(search)+'"><button>Search</button></form>'+(rows.length?"":"<p>No matching users.</p>"));
  for(const [i,u] of rows.entries())b+='<div class="st-card"><div class="st-title"><strong>'+E(offset+i+1)+'. '+E(u.name)+'</strong><span class="st-status">'+(!u.enabled?"Inactive":u.sessions?"Enabled · valid session":"Enabled · no valid session")+'</span></div><p>'+E(u.email)+' · '+E(roleName(u.permissions))+'</p><small>Last login: '+E(u.last_login?new Date(u.last_login*1000).toISOString():"Never")+'</small><details><summary>Edit user and privileges</summary>'+form("staff_save",u.id,'<label>Name</label><input name="name" required maxlength="100" value="'+E(u.name)+'">'+presets()+fields(u.permissions),"Save privileges")+'<div class="st-actions">'+form(u.enabled?"staff_disable":"staff_enable",u.id,"",u.enabled?"Disable user":"Enable user")+form("staff_revoke",u.id,"","Revoke sessions")+form("staff_reset",u.id,"","Generate new password")+'</div></details><details><summary>Delete user</summary>'+form("staff_delete",u.id,'<label>Type DELETE to confirm</label><input name="confirm" required maxlength="6">',"Delete user")+'</details></div>';
  const qs="&amp;status="+status+"&amp;q="+encodeURIComponent(search);
  b+='<p class="pager">'+(offset?'<a href="'+link(qs+"&amp;offset="+Math.max(0,offset-25))+'">Previous</a> ':"")+(rows.length===25?'<a href="'+link(qs+"&amp;offset="+(offset+25))+'">Next</a>':"")+'</p>';
  const history=(await db(env,"SELECT h.event,h.detail,h.created_at,a.name FROM staff_activity h JOIN staff_admins a ON a.id=h.admin_id ORDER BY h.id DESC LIMIT 50").all()).results;
  b+=section("Recent administrator activity",history.length?history.map(h=>'<p>'+E(h.name)+' · '+E(h.event)+' · '+E(h.detail)+' <small>'+E(new Date(h.created_at*1000).toISOString())+'</small></p>').join(""):"No activity recorded.");
  return page("Administrators",b);
 }
 async function ownerAction(env,s,f){
  const action=f.get("action");if(!action?.startsWith("staff_"))return null;
  if(action==="staff_setup"){await env.DB.batch(schema.map(q=>db(env,q)));return back("Admin tables initialized.");}
  if(!await ready(env))return back("Initialize the admin module first.");
  const id=int(f.get("id")),name=clean(f.get("name"),100),email=clean(f.get("email"),254).toLowerCase(),p=mask(f);
  if(action==="staff_create"||action==="staff_reset"){
   const password=credential(),h=await digest(password);
   if(action==="staff_create"&&(!name||!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)||email===ownerEmail(env)))return back("Enter a valid administrator name and distinct email.");
   if(action==="staff_reset"&&!id)return back("Invalid administrator.");
   const q=action==="staff_create"?db(env,"INSERT OR IGNORE INTO staff_admins(email,name,credential_hash,permissions,created_at,enabled) VALUES(?,?,?,?,?,?)",email,name,h,p,now(),f.get("initial_status")==="inactive"?0:1):db(env,"UPDATE staff_admins SET credential_hash=?,epoch=epoch+1 WHERE id=? AND deleted_at IS NULL",h,id);
   const r=await env.DB.batch([q,audit(env,s,action,action==="staff_create"?email:"#"+id)]);
   if(!r[0].meta.changes)return back("Account already exists or was not found.");
   return page("Administrator password",section("Save this password now",'<p>It is displayed once and cannot be retrieved.</p><input readonly value="'+E(password)+'"><p>Use the same Master Console sign-in page with the administrator email and this password.</p><a href="'+url+'">Back to administrators</a>'));
  }
  if(!id)return back("Invalid administrator.");
  let q;
  if(action==="staff_save"&&name)q=db(env,"UPDATE staff_admins SET name=?,permissions=?,epoch=epoch+1 WHERE id=? AND deleted_at IS NULL",name,p,id);
  else if(action==="staff_revoke")q=db(env,"UPDATE staff_admins SET epoch=epoch+1 WHERE id=? AND deleted_at IS NULL",id);
  else if(action==="staff_enable"||action==="staff_disable")q=db(env,"UPDATE staff_admins SET enabled=?,epoch=epoch+1 WHERE id=? AND deleted_at IS NULL",action==="staff_enable"?1:0,id);
  else if(action==="staff_delete"&&f.get("confirm")==="DELETE")q=db(env,"UPDATE staff_admins SET email=?,name='Deleted admin',credential_hash='DELETED',enabled=0,permissions=0,epoch=epoch+1,deleted_at=? WHERE id=? AND deleted_at IS NULL","deleted-"+random()+"@example.invalid",now(),id);
  else return back("Invalid operation.");
  const r=await env.DB.batch([q,audit(env,s,action,"#"+id)]);return back(r[0].meta.changes?"Changes saved. Previous admin sessions revoked.":"No record changed.");
 }
 async function signIn(env,req,email,password){
  if(!await ready(env))return login("Sign-in failed.",403);
  if(!await rate(env,req,"staff-login",8))return login("Too many attempts. Try again later.",429);
  const u=await db(env,"SELECT id,credential_hash,epoch FROM staff_admins WHERE email=? AND enabled=1 AND deleted_at IS NULL",email).first();
  if(!/^[a-f0-9]{40}$/.test(password)||!u||await digest(password)!==u.credential_hash)return login("Sign-in failed.",403);
  const token=random(),h=await tokenHash(token),t=now();
  await env.DB.batch([db(env,"DELETE FROM staff_sessions WHERE admin_id=? AND expires<?",u.id,t),db(env,"INSERT INTO staff_sessions(hash,admin_id,epoch,expires) VALUES(?,?,?,?)",h,u.id,u.epoch,t+3600),db(env,"UPDATE staff_admins SET last_login=? WHERE id=?",t,u.id),db(env,"INSERT INTO staff_activity(admin_id,event,detail,created_at) VALUES(?,'Admin login','Private console',?)",u.id,t)]);
  return redirect(token);
 }
 async function session(env,token){
  if(!await ready(env))return null;
  const h=await tokenHash(token);
  const u=await db(env,"SELECT a.id,a.email,a.name,a.permissions,a.epoch FROM staff_sessions s JOIN staff_admins a ON a.id=s.admin_id WHERE s.hash=? AND s.expires>=? AND s.epoch=a.epoch AND a.enabled=1 AND a.deleted_at IS NULL",h,now()).first();
  return u?{u,token,digest:h,staff:true}:null;
 }
 async function view(env,s,requestUrl){
  const token=await csrf(s.token);
  const form=(action,id,inside,label)=>'<form method="post" action="'+base+'"><input type="hidden" name="csrf" value="'+token+'"><input type="hidden" name="action" value="'+action+'"><input type="hidden" name="id" value="'+E(id)+'">'+inside+'<button>'+E(label)+'</button></form>';
  let b=section("Administrator · "+s.u.name,'<p>'+E(s.u.email)+'</p>'+form("logout","","","Sign out"))+'<nav class="menu"><a href="'+base+'">Overview</a>'+(has(s,1)?'<a href="'+base+'&amp;tab=customers">Customers</a>':'')+(has(s,4)?'<a href="'+base+'&amp;tab=plans">Membership plans</a>':'')+'</nav>';
  const tab=requestUrl.searchParams.get("tab")||"dashboard",offset=Math.min(100000,Math.max(0,parseInt(requestUrl.searchParams.get("offset")||"0",10)||0));
  if(tab==="customers"&&has(s,1)){
   const rows=(await db(env,"SELECT id,name,email,enabled,verified FROM users WHERE role='customer' AND deleted_at IS NULL ORDER BY id DESC LIMIT 25 OFFSET ?",offset).all()).results;
   for(const u of rows)b+=section(u.name,'<p>'+E(u.email)+' · '+(u.enabled?"Enabled":"Disabled")+'</p>'+(has(s,2)?form("staff_customer_edit",u.id,'<label>Name</label><input name="name" required maxlength="100" value="'+E(u.name)+'">',"Save name")+form(u.enabled?"staff_customer_disable":"staff_customer_enable",u.id,"",u.enabled?"Disable customer":"Enable customer"):""));
   if(!rows.length)b+=section("Customers","No customer records.");
   if(rows.length===25)b+='<a href="'+base+'&amp;tab=customers&amp;offset='+(offset+25)+'">Next</a>';
  }else if(tab==="plans"&&has(s,4)){
   const rows=(await db(env,"SELECT name,currency,amount_minor,days,country,enabled FROM plans ORDER BY id DESC LIMIT 25 OFFSET ?",offset).all()).results;
   for(const p of rows)b+=section(p.name,E(p.currency)+" "+(p.amount_minor/100).toFixed(2)+" · "+E(p.days)+" days · "+E(p.country)+" · "+(p.enabled?"Enabled":"Disabled"));
   if(!rows.length)b+=section("Plans","No membership plans.");
   if(rows.length===25)b+='<a href="'+base+'&amp;tab=plans&amp;offset='+(offset+25)+'">Next</a>';
  }else if(tab==="dashboard")b+=section("Assigned access","Only modules granted by the Primary Master are available. Payments, database access, account deletion and admin management are owner-only.");
  else return page("Access denied",b+section("Access denied","This module is not assigned to your administrator account."),403);
  return page("JAPZ administrator",b);
 }
 async function mutate(env,s,f){
  const a=f.get("action"),id=int(f.get("id"));
  if(a==="logout"){await db(env,"DELETE FROM staff_sessions WHERE hash=?",s.digest).run();return redirect("",0);}
  if(!has(s,2)||!id)return page("Access denied","<section>Permission denied.</section>",403);
  const guard=" AND EXISTS(SELECT 1 FROM staff_admins a WHERE a.id=? AND a.epoch=? AND a.enabled=1 AND a.deleted_at IS NULL AND (a.permissions & 2)=2)";
  let q;const name=clean(f.get("name"),100);
  if(a==="staff_customer_edit"&&name)q=db(env,"UPDATE users SET name=? WHERE id=? AND role='customer' AND deleted_at IS NULL"+guard,name,id,s.u.id,s.u.epoch);
  else if(a==="staff_customer_disable"||a==="staff_customer_enable")q=db(env,"UPDATE users SET enabled=?,auth_epoch=auth_epoch+1 WHERE id=? AND role='customer' AND deleted_at IS NULL"+guard,a==="staff_customer_enable"?1:0,id,s.u.id,s.u.epoch);
  else return page("Access denied","<section>Permission denied.</section>",403);
  await env.DB.batch([q,db(env,"INSERT INTO staff_activity(admin_id,event,detail,created_at) SELECT ?,?,?,? WHERE changes()>0",s.u.id,a,"#"+id,now())]);
  return new Response(null,{status:303,headers:{Location:base+"&tab=customers","Cache-Control":"no-store"}});
 }
 return {ownerPage,ownerAction,signIn,session,view,mutate};
}
