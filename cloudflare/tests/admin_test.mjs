import assert from "node:assert/strict";
import {DatabaseSync} from "node:sqlite";
import {readFileSync} from "node:fs";
import worker from "../src/index.js";
const sqlite=new DatabaseSync(":memory:");
sqlite.exec("PRAGMA foreign_keys=ON");
sqlite.exec(readFileSync(new URL("../migrations/0001_initial.sql",import.meta.url),"utf8"));
const DB={
 prepare(sql){return {args:[],bind(...args){this.args=args;return this},async first(){return sqlite.prepare(sql).get(...this.args)||null},async all(){return {results:sqlite.prepare(sql).all(...this.args)}},async run(){const r=sqlite.prepare(sql).run(...this.args);return {meta:{changes:Number(r.changes)}}}}},
 async batch(qs){sqlite.exec("BEGIN");try{const r=[];for(const q of qs)r.push(await q.run());sqlite.exec("COMMIT");return r}catch(e){sqlite.exec("ROLLBACK");throw e}}
};
const env={DB,MASTER_EMAIL:"owner@example.invalid",MASTER_PASSWORD:"test-only-password-123"};
const origin="https://test.invalid",base=origin+"/index.php?page=master";
let res=await worker.fetch(new Request(base),env);
const loginBody=await res.text(),loginCookie=res.headers.get("Set-Cookie").split(";")[0];
assert.doesNotMatch(loginBody,/Open Local Workspace|First-time local setup/);
assert.doesNotMatch(loginBody,/http:\/\/localhost:8787\/index\.php\?page=master/);
const loginCsrf=loginBody.match(/name="login_csrf" value="([a-f0-9]{64})"/)[1];
function req(data,cookie,site=origin){return new Request(base,{method:"POST",headers:{"Content-Type":"application/x-www-form-urlencoded",Cookie:cookie,Origin:site},body:new URLSearchParams(data)})}
assert.match(res.headers.get("Set-Cookie"),/Secure; HttpOnly; SameSite=Lax; Max-Age=1800/);
const refresh=await worker.fetch(new Request(base,{headers:{Cookie:loginCookie}}),env);
assert.match(await refresh.text(),new RegExp('name="login_csrf" value="'+loginCsrf+'"'));
assert.equal((await worker.fetch(req({action:"login",email:env.MASTER_EMAIL,password:env.MASTER_PASSWORD,login_csrf:loginCsrf},""),env)).status,403);
assert.equal((await worker.fetch(req({action:"login",email:env.MASTER_EMAIL,password:env.MASTER_PASSWORD,login_csrf:"0".repeat(64)},loginCookie),env)).status,403);
assert.equal((await worker.fetch(req({action:"login",email:env.MASTER_EMAIL,password:env.MASTER_PASSWORD,login_csrf:loginCsrf},loginCookie,"https://other.invalid"),env)).status,403);
res=await worker.fetch(req({action:"login",email:env.MASTER_EMAIL,password:env.MASTER_PASSWORD,login_csrf:loginCsrf},loginCookie),env);
assert.match(res.headers.get("Set-Cookie"),/Secure; HttpOnly; SameSite=Lax/);
assert.equal(res.status,303);
const cookie=res.headers.get("Set-Cookie").split(";")[0];
async function view(tab){const r=await worker.fetch(new Request(base+"&tab="+tab,{headers:{Cookie:cookie}}),env);assert.equal(r.status,200,tab);return r.text()}
const dashboard=await view("dashboard");
assert.match(dashboard,/Administration overview/);
const csrf=dashboard.match(/name="csrf" value="([a-f0-9]{64})"/)[1];
assert.equal((await worker.fetch(req({action:"local_customer_create",email:"local@example.invalid",name:"Local",password:"testpass123",csrf},cookie),env)).status,403);
assert.equal((await worker.fetch(new Request(base),{...env,LOCAL_WORKSPACE:"1"})).status,403);
async function action(data){const r=await worker.fetch(req({...data,csrf},cookie),env);assert.equal(r.status,303,JSON.stringify(data));return r}
await action({action:"customer_create",name:"Example Customer",email:"customer@example.invalid"});
const u=sqlite.prepare("SELECT * FROM users WHERE role='customer'").get();
assert.equal(u.enabled,0);assert.equal(u.verified,0);
await action({action:"plan_create",name:"Basic 15",currency:"AED",amount:"19.99",days:"15",country:"AE"});
const p=sqlite.prepare("SELECT * FROM plans").get();assert.equal(p.amount_minor,1999);
await action({action:"membership_set",id:u.id,plan_id:p.id});
assert.equal(sqlite.prepare("SELECT plan_id FROM users WHERE id=?").get(u.id).plan_id,p.id);
await action({action:"enable",id:u.id});
assert.equal(sqlite.prepare("SELECT enabled FROM users WHERE id=?").get(u.id).enabled,1);
const owner=sqlite.prepare("SELECT id FROM users WHERE role='master'").get();
assert.equal((await worker.fetch(req({action:"disable",id:owner.id,csrf},cookie),env)).status,409);
assert.equal((await worker.fetch(req({action:"plan_create",name:"bad",csrf:"bad"},cookie),env)).status,403);
const pay=sqlite.prepare("INSERT INTO payment_requests(user_id,plan_id,amount_minor,currency,days,reference,created_at) VALUES(?,?,?,?,?,?,?)").run(u.id,p.id,1999,"AED",15,"REF-TEST",1);
await action({action:"payment_approve",id:Number(pay.lastInsertRowid),confirm:"CONFIRM"});
let expiry=sqlite.prepare("SELECT expires_at FROM users WHERE id=?").get(u.id).expires_at;
await action({action:"payment_approve",id:Number(pay.lastInsertRowid),confirm:"CONFIRM"});
assert.equal(sqlite.prepare("SELECT expires_at FROM users WHERE id=?").get(u.id).expires_at,expiry);
const duplicate=sqlite.prepare("INSERT INTO payment_requests(user_id,plan_id,amount_minor,currency,days,reference,created_at) VALUES(?,?,?,?,?,?,?)").run(u.id,p.id,1999,"AED",15,"ref-test",1);
await action({action:"payment_approve",id:Number(duplicate.lastInsertRowid),confirm:"CONFIRM"});
assert.equal(sqlite.prepare("SELECT status FROM payment_requests WHERE id=?").get(duplicate.lastInsertRowid).status,"pending");
assert.equal(sqlite.prepare("SELECT expires_at FROM users WHERE id=?").get(u.id).expires_at,expiry);
await action({action:"payment_reject",id:Number(duplicate.lastInsertRowid)});
await action({action:"profile_save",name:"Owner Test"});
await action({action:"support_save",support_email:"support@example.invalid"});
for(const tab of ["customers","plans","payments","activity","mail","database","settings","profile"])assert.match(await view(tab),/PRIMARY MASTER/,tab);
const safe=await view("database&table=tokens");assert.doesNotMatch(safe,/PENDING_ONBOARDING|EXTERNAL_OWNER_SECRET|test-only-password-123/);

assert.match(await view("admins"),/Initialize admin module/);
await action({action:"staff_setup"});
await action({action:"staff_setup"});
const created=await worker.fetch(req({action:"staff_create",name:"Operator",email:"staff@example.invalid",view:"1",plans:"1",csrf},cookie),env);
assert.equal(created.status,200);
const staffPassword=(await created.text()).match(/readonly value="([a-f0-9]{40})"/)[1];
const staffId=sqlite.prepare("SELECT id FROM staff_admins").get().id;
assert.notEqual(sqlite.prepare("SELECT credential_hash FROM staff_admins").get().credential_hash,staffPassword);
async function staffLogin(password){
 const form=await worker.fetch(new Request(base),env),c=form.headers.get("Set-Cookie").split(";")[0],challenge=(await form.text()).match(/name="login_csrf" value="([a-f0-9]{64})"/)[1];
 return worker.fetch(req({action:"login",email:"staff@example.invalid",password,login_csrf:challenge},c),env);
}
let staffRes=await staffLogin(staffPassword);assert.equal(staffRes.status,303);
let staffCookie=staffRes.headers.get("Set-Cookie").split(";")[0];
async function staffView(tab){return worker.fetch(new Request(base+"&tab="+tab,{headers:{Cookie:staffCookie}}),env)}
const staffBody=await (await staffView("customers")).text();
assert.match(staffBody,/Example Customer/);assert.doesNotMatch(staffBody,/Save name/);
let staffCsrf=staffBody.match(/name="csrf" value="([a-f0-9]{64})"/)[1];
assert.equal((await staffView("plans")).status,200);
for(const tab of ["admins","payments","database","settings","profile"])assert.equal((await staffView(tab)).status,403);
assert.equal((await worker.fetch(req({action:"staff_customer_edit",id:u.id,name:"Unauthorized",csrf:staffCsrf},staffCookie),env)).status,403);
assert.equal((await worker.fetch(req({action:"staff_setup",csrf:staffCsrf},staffCookie),env)).status,403);
await action({action:"staff_save",id:staffId,name:"Operator",edit:"1"});
assert.match(await (await staffView("customers")).text(),/Secure owner sign in/);
staffRes=await staffLogin(staffPassword);assert.equal(staffRes.status,303);staffCookie=staffRes.headers.get("Set-Cookie").split(";")[0];
staffCsrf=(await (await staffView("customers")).text()).match(/name="csrf" value="([a-f0-9]{64})"/)[1];
assert.equal((await worker.fetch(req({action:"staff_customer_edit",id:u.id,name:"Edited by staff",csrf:staffCsrf},staffCookie),env)).status,303);
assert.equal(sqlite.prepare("SELECT name FROM users WHERE id=?").get(u.id).name,"Edited by staff");
assert.equal((await worker.fetch(req({action:"delete",id:u.id,confirm:"DELETE",csrf:staffCsrf},staffCookie),env)).status,403);
assert.equal((await worker.fetch(req({action:"staff_customer_disable",id:owner.id,csrf:staffCsrf},staffCookie),env)).status,303);
assert.equal(sqlite.prepare("SELECT enabled FROM users WHERE id=?").get(owner.id).enabled,1);
await action({action:"staff_disable",id:staffId});
assert.match(await (await staffView("customers")).text(),/Secure owner sign in/);
assert.equal((await staffLogin(staffPassword)).status,403);
console.log("Delegated admin privileges, separate session and owner protections passed");


const customerEnv={...env,CUSTOMER_AUTH_ENABLED:"1",CUSTOMER_PEPPER:"b".repeat(64)};
const api=(action,data,token)=>worker.fetch(new Request(origin+"/api.php?action="+action,{method:"POST",headers:{"Content-Type":"application/json",...(token?{Authorization:"Bearer "+token}:{})},body:JSON.stringify(data)}),customerEnv);
assert.equal((await api("register",{email:"test@example.invalid",name:"Test",password:"password-test-123"})).status,503);
assert.equal((await api("login",{email:env.MASTER_EMAIL,password:env.MASTER_PASSWORD})).status,403);
// Existing peppered-account compatibility tested below.
const provision=await worker.fetch(req({action:"customer_provision",id:u.id,confirm:"VERIFIED",csrf},cookie),customerEnv);
assert.equal(provision.status,200);
const generated=(await provision.text()).match(/readonly value='([a-f0-9]{40})'/)[1];
assert.match(sqlite.prepare("SELECT password_hash FROM users WHERE id=?").get(u.id).password_hash,/^p1:[a-f0-9]{64}:[a-f0-9]{64}$/);
assert.equal((await api("login",{email:u.email,password:"wrong-password-123"})).status,403);
const customerLogin=await api("login",{email:u.email,password:generated,platform:"android",version:"11.2"});
assert.equal(customerLogin.status,200);
const auth=await customerLogin.json();
assert.equal(auth.user.role,"customer");assert.equal(auth.user.id,u.id);assert.ok(!("password_hash" in auth.user));
assert.equal((await api("me",{},auth.token)).status,200);
assert.equal((await api("plans",{},auth.token)).status,200);
assert.equal((await api("payment-request",{plan_id:p.id},auth.token)).status,400);
assert.equal((await api("me",{},cookie.split("=")[1])).status,401);
const workspaceResponse=await worker.fetch(new Request(base+"&tab=workspaces",{headers:{Cookie:cookie}}),customerEnv);
assert.equal(workspaceResponse.status,200);
const workspaceBody=await workspaceResponse.text();
assert.match(workspaceBody,/Online sign-in enabled/);
assert.match(workspaceBody,/Session authorized/);
assert.match(workspaceBody,/Valid sessions: 1/);
assert.doesNotMatch(workspaceBody,new RegExp(auth.token));
await action({action:"disable",id:u.id});
assert.equal((await api("me",{},auth.token)).status,401);
const revokedWorkspace=await worker.fetch(new Request(base+"&tab=workspaces",{headers:{Cookie:cookie}}),customerEnv);
assert.match(await revokedWorkspace.text(),/Access unavailable/);
await action({action:"enable",id:u.id});
assert.equal((await api("me",{},auth.token)).status,401);
console.log("Customer provisioning, password login, session isolation and revocation passed");
const direct={action:"customer_create_direct",name:"Direct Customer",email:"direct@example.invalid",password:"direct-test-pass-123",password_confirm:"direct-test-pass-123",confirm:"VERIFIED",csrf};
const directReq=(data,sessionCookie=cookie)=>worker.fetch(req(data,sessionCookie),customerEnv);
assert.equal((await directReq(direct,"")).status,403);
assert.equal((await directReq({...direct,confirm:""})).status,400);
assert.equal((await directReq({...direct,password_confirm:"wrong"})).status,400);
assert.equal((await directReq({...direct,email:env.MASTER_EMAIL})).status,400);
assert.equal((await directReq(direct)).status,303);
const createdDirect=sqlite.prepare("SELECT * FROM users WHERE email=?").get(direct.email);
assert.equal(createdDirect.enabled,1);assert.equal(createdDirect.verified,1);assert.notEqual(createdDirect.password_hash,direct.password);
assert.equal((await directReq({...direct,password:"another-test-pass-456",password_confirm:"another-test-pass-456"})).status,303);
assert.equal(sqlite.prepare("SELECT password_hash FROM users WHERE email=?").get(direct.email).password_hash,createdDirect.password_hash);
const directLogin=await worker.fetch(new Request(origin+"/api.php?action=login",{method:"POST",headers:{"Content-Type":"application/json","CF-Connecting-IP":"192.0.2.91"},body:JSON.stringify({email:direct.email,password:direct.password,platform:"android",version:"11.9"})}),customerEnv);
assert.equal(directLogin.status,200);assert.equal((await directLogin.json()).user.email,direct.email);
assert.doesNotMatch(await view("customers"),/direct-test-pass-123/);
const pendingEmail="pending-direct@example.invalid";
await action({action:"customer_create",name:"Pending direct",email:pendingEmail});
const pending=sqlite.prepare("SELECT * FROM users WHERE email=?").get(pendingEmail);
const complete={...direct,email:pendingEmail,pending_id:String(pending.id)};
assert.equal((await directReq({...complete,pending_id:""})).status,303);
assert.equal(sqlite.prepare("SELECT verified FROM users WHERE id=?").get(pending.id).verified,0);
assert.match(await view("customers"),/Complete pending account/);
assert.equal((await directReq(complete)).status,303);
const finished=sqlite.prepare("SELECT * FROM users WHERE id=?").get(pending.id);
assert.equal(finished.enabled,1);assert.equal(finished.verified,1);
assert.equal((await directReq({...complete,password:"another-test-pass-456",password_confirm:"another-test-pass-456"})).status,303);
assert.equal(sqlite.prepare("SELECT password_hash FROM users WHERE id=?").get(pending.id).password_hash,finished.password_hash);
const automatic={...direct,email:"automatic@example.invalid",name:"Automatic Customer"};
const automaticCreate=await worker.fetch(req(automatic,cookie),env);
assert.equal(automaticCreate.status,303);
const autoRow=sqlite.prepare("SELECT * FROM users WHERE email=?").get(automatic.email);
assert.match(autoRow.password_hash,/^p2:[a-f0-9]{64}:[a-f0-9]{64}$/);
assert.equal(autoRow.verified,1);assert.equal(autoRow.enabled,1);
const automaticLogin=(e,password,configuration=env)=>worker.fetch(new Request(origin+"/api.php?action=login",{method:"POST",headers:{"Content-Type":"application/json","CF-Connecting-IP":"192.0.2.88"},body:JSON.stringify({email:e,password,platform:"android",version:"11.9"})}),configuration);
assert.equal((await automaticLogin(automatic.email,automatic.password)).status,200);
assert.equal((await automaticLogin(automatic.email,"wrong-password-123")).status,403);
assert.equal((await automaticLogin(automatic.email,automatic.password,customerEnv)).status,200);
assert.equal((await automaticLogin(automatic.email,automatic.password,{...env,MASTER_PASSWORD:"replacement-master-password-123"})).status,200);
assert.equal((await automaticLogin(u.email,generated,env)).status,403);
assert.equal((await automaticLogin(u.email,generated,customerEnv)).status,200);
assert.equal((await automaticLogin(automatic.email,automatic.password,{...env,CUSTOMER_AUTH_ENABLED:"0"})).status,200);
assert.equal((await automaticLogin(automatic.email,automatic.password,{...env,MASTER_PASSWORD:undefined})).status,503);
assert.doesNotMatch(await view("customers"),/Configure CUSTOMER_AUTH_ENABLED/);
console.log("Automatic customer creation and login without additional Cloudflare variables passed");
console.log("Master-created customer immediate login, confirmation, duplicate protection and password confidentiality passed");



const emailView=await view("email");
assert.match(emailView,/Email settings/);assert.match(emailView,/Preview/);assert.match(emailView,/Not configured/);
await action({action:"mail_sender",sender:"JAPZ Support"});
await action({action:"mail_save",template:"verify",subject:"Welcome {{name}}",body:"Hello {{name}} <script>alert(1)</script>",button:"Verify now"});
const emailPreview=await view("email&template=verify");
assert.match(emailPreview,/Welcome Example Customer/);
assert.match(emailPreview,/&lt;script&gt;alert\(1\)&lt;\/script&gt;/);
assert.doesNotMatch(emailPreview,/<script>alert\(1\)<\/script>/);
assert.equal(sqlite.prepare("SELECT value FROM settings WHERE key='mail_sender_name'").get().value,"JAPZ Support");
let sent=null;const previousFetch=globalThis.fetch;
globalThis.fetch=async(url,opts)=>{assert.equal(url,"https://api.resend.com/emails");sent=JSON.parse(opts.body);return new Response("{}",{status:200});};
try{
const configuredEmailEnv={...env,RESEND_API_KEY:"mock-test-key",MAIL_FROM:"sender@example.invalid"};
const t=await worker.fetch(req({action:"mail_test",csrf},cookie),configuredEmailEnv);
assert.equal(t.status,303);assert.equal(sent.to[0],env.MASTER_EMAIL);assert.equal(sent.from,"JAPZ Support <sender@example.invalid>");
assert.match(sent.html,/JAPZ/);
assert.equal(sqlite.prepare("SELECT success FROM mail_log WHERE kind='test'").get().success,1);
}finally{globalThis.fetch=previousFetch;}
await action({action:"mail_restore",template:"verify"});
assert.match(await view("email&template=verify"),/Verify your JAPZ account/);
console.log("Email settings, safe preview, template restore and mocked test delivery passed");



const migrationEnv={...customerEnv,RESEND_API_KEY:"mock-key",MAIL_FROM:"sender@example.invalid"};
const migrationEmail="legacy@example.invalid",migrationPassword="oldPass8";
let activationToken="";
globalThis.fetch=async(url,opts)=>{assert.equal(url,"https://api.resend.com/emails");const msg=JSON.parse(opts.body);activationToken=msg.text.match(/token=([a-f0-9]{64})/)?.[1]||"";return new Response("{}",{status:200});};
try{
 const migrationApi=(action,data)=>worker.fetch(new Request(origin+"/api.php?action="+action,{method:"POST",headers:{"Content-Type":"application/json","CF-Connecting-IP":"192.0.2.73"},body:JSON.stringify(data)}),migrationEnv);
 assert.equal((await migrationApi("activate-existing",{email:migrationEmail,name:"Legacy Customer",password:migrationPassword})).status,201);
 assert.match(activationToken,/^[a-f0-9]{64}$/);
 assert.equal((await migrationApi("login",{email:migrationEmail,password:migrationPassword})).status,403);
 const verify=(password)=>worker.fetch(new Request(origin+"/index.php?page=verify",{method:"POST",headers:{"Content-Type":"application/x-www-form-urlencoded","CF-Connecting-IP":"192.0.2.73"},body:new URLSearchParams({token:activationToken,password})}),migrationEnv);
 assert.equal((await verify("wrong-password")).status,403);
 assert.equal((await verify(migrationPassword)).status,200);
 const loginResponse=await migrationApi("login",{email:migrationEmail,password:migrationPassword});
 assert.equal(loginResponse.status,200);assert.equal((await loginResponse.json()).user.email,migrationEmail);
 const beforeHash=sqlite.prepare("SELECT password_hash FROM users WHERE email=?").get(migrationEmail).password_hash;
 assert.equal((await migrationApi("activate-existing",{email:migrationEmail,name:"Other",password:"different-password"})).status,201);
 assert.equal(sqlite.prepare("SELECT password_hash FROM users WHERE email=?").get(migrationEmail).password_hash,beforeHash);
 assert.equal((await migrationApi("login",{email:migrationEmail,password:"different-password"})).status,403);
 assert.equal((await verify(migrationPassword)).status,400);
 assert.equal((await migrationApi("register",{email:"short-new@example.invalid",name:"New",password:"oldPass8"})).status,400);
}finally{globalThis.fetch=previousFetch;}
console.log("Legacy credential activation, email verification, same-password login and existing-account protection passed");

const smtpEnv={...env,SMTP_PASSWORD:"test-only-smtp-secret"};
let smtpSave=await worker.fetch(req({action:"mail_smtp",mode:"smtp",host:"smtp.gmail.com",port:"465",username:"sender@example.invalid",from:"sender@example.invalid",csrf},cookie),smtpEnv);
assert.equal(smtpSave.status,303);
const savedSmtp=JSON.parse(sqlite.prepare("SELECT value FROM settings WHERE key='mail_smtp_profile'").get().value);
assert.equal(savedSmtp.mode,"smtp");assert.equal(savedSmtp.host,"smtp.gmail.com");
assert.ok(!JSON.stringify(savedSmtp).includes(smtpEnv.SMTP_PASSWORD));
const smtpView=await worker.fetch(new Request(base+"&tab=email",{headers:{Cookie:cookie}}),smtpEnv);
const smtpBody=await smtpView.text();
assert.match(smtpBody,/Credentials configured/);assert.match(smtpBody,/SMTP username/);assert.doesNotMatch(smtpBody,/test-only-smtp-secret/);
await worker.fetch(req({action:"mail_smtp",mode:"smtp",host:"attacker.example.invalid",port:"465",username:"sender@example.invalid",from:"sender@example.invalid",csrf},cookie),smtpEnv);
assert.equal(JSON.parse(sqlite.prepare("SELECT value FROM settings WHERE key='mail_smtp_profile'").get().value).host,"smtp.gmail.com");
await action({action:"mail_save",template:"verify",subject:"Verification",body:"Hello {{name}}",button:"Verify email",theme:"light"});
assert.match(await view("email&template=verify"),/#f1ede4/);
assert.equal((await worker.fetch(new Request(origin+"/brand/logo.webp"),env)).headers.get("Content-Type"),"image/webp");
const {smtpConfig,sendSMTP,mime}=await import("../src/smtp.js");
const config=smtpConfig(smtpEnv,savedSmtp);
assert.equal(config.ready,true);assert.equal(smtpConfig(smtpEnv,{...savedSmtp,port:25}).ready,false);
assert.equal(smtpConfig(smtpEnv,{...savedSmtp,host:"localhost"}).ready,false);
assert.equal(smtpConfig(smtpEnv,{...savedSmtp,from:"x@example.invalid\r\nBcc:y@example.invalid"}).ready,false);
const msg={subject:"JAPZ test",text:"Hello",html:"<p>Hello</p>"};
assert.match(mime(msg,config.from,"JAPZ","owner@example.invalid"),/multipart\/alternative/);
const encoder=new TextEncoder(),decoder=new TextDecoder();
function mockSocket(replies,commands,upgrade){
 let index=0;
 return {readable:{getReader(){return {read:async()=>index<replies.length?{done:false,value:encoder.encode(replies[index++])}:{done:true},releaseLock(){}}}},writable:{getWriter(){return {write:async b=>{commands.push(decoder.decode(b));},releaseLock(){}}}},close:async()=>{},startTls:upgrade};
}
const commands=[];
const replies=["220 ready\r\n","250-local\r\n250 AUTH PLAIN LOGIN\r\n","235 authenticated\r\n","250 sender\r\n","250 recipient\r\n","354 data\r\n","250 accepted\r\n","221 bye\r\n"];
assert.equal(await sendSMTP(config,msg,"JAPZ","owner@example.invalid",(addr,opt)=>{assert.equal(addr.port,465);assert.equal(opt.secureTransport,"on");return mockSocket(replies,commands);}),true);
assert.match(commands[1],/^AUTH PLAIN /);assert.match(commands[5],/multipart\/alternative/);
const pre=[],post=[];
const upgraded=mockSocket(replies.slice(1),post);
assert.equal(await sendSMTP({...config,port:587},msg,"JAPZ","owner@example.invalid",(addr,opt)=>{assert.equal(opt.secureTransport,"starttls");return mockSocket(["220 ready\r\n","250-local\r\n250 STARTTLS\r\n","220 upgrade\r\n"],pre,()=>upgraded)}),true);
assert.deepEqual(pre,["EHLO japz-vision-pro.workers.dev\r\n","STARTTLS\r\n"]);assert.match(post[1],/^AUTH PLAIN /);
const insecure=[];
await assert.rejects(sendSMTP({...config,port:587},msg,"JAPZ","owner@example.invalid",()=>mockSocket(["220 ready\r\n","250 AUTH LOGIN\r\n"],insecure)),/does not offer STARTTLS/);
assert.equal(insecure.length,1);
console.log("SMTP configuration, encrypted transport negotiation, MIME, branded preview and secret isolation passed");

await action({action:"delete",id:u.id,confirm:"DELETE"});
assert.equal(sqlite.prepare("SELECT enabled,deleted_at FROM users WHERE id=?").get(u.id).enabled,0);
assert.ok(sqlite.prepare("SELECT deleted_at FROM users WHERE id=?").get(u.id).deleted_at);
await action({action:"sessions_revoke"});
const after=await worker.fetch(new Request(base,{headers:{Cookie:cookie}}),env);
assert.match(await after.text(),/Secure owner sign in/);
assert.equal((await worker.fetch(new Request(origin+"/api.php?action=login",{method:"POST"}),env)).status,415);
console.log("Master console end-to-end SQLite checks passed (D1 compatibility mock)");
