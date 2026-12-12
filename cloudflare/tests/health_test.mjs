import assert from "node:assert/strict";
import worker from "../src/index.js";
const req=(path,method="GET")=>new Request("https://test.invalid"+path,{method});
const env={DB:{prepare:()=>({first:async()=>({version:1})})}};
let res=await worker.fetch(req("/health"),env);
assert.equal(res.status,200);assert.equal((await res.json()).ready,false);
assert.equal((await worker.fetch(req("/health"),{})).status,503);
assert.equal((await worker.fetch(req("/health"),{DB:{prepare:()=>({first:async()=>null})}})).status,503);
assert.equal((await worker.fetch(req("/api.php?action=login","POST"),env)).status,503);
console.log("Health and fail-closed routes passed");

const ownerEnv={MASTER_EMAIL:"owner@example.invalid",MASTER_PASSWORD:"test-only-password-123",DB:{prepare(sql){return {bind(){return this},first:async()=>sql.includes("RETURNING hits")?{hits:1}:sql.includes("SELECT version FROM japz_schema")?{version:1}:null}}}};
assert.equal((await worker.fetch(req("/index.php?page=master"),{})).status,503);
res=await worker.fetch(req("/index.php?page=master"),ownerEnv);
assert.equal(res.status,200);assert.match(await res.text(),/Secure owner sign in/);
const post=(body,origin="https://test.invalid")=>new Request("https://test.invalid/index.php?page=master",{method:"POST",headers:{"Content-Type":"application/x-www-form-urlencoded",Origin:origin},body});
assert.equal((await worker.fetch(post("action=login","https://evil.invalid"),ownerEnv)).status,403);
assert.equal((await worker.fetch(post("action=disable&id=1"),ownerEnv)).status,403);
assert.equal((await worker.fetch(post("action=login&email=owner%40example.invalid&password=invalid"),ownerEnv)).status,403);
assert.equal((await worker.fetch(req("/api.php?action=login","POST"),ownerEnv)).status,415);
assert.equal((await (await worker.fetch(req("/health"),ownerEnv)).json()).ready,true);
console.log("Master setup gate, login form, invalid password, CSRF and customer API gating passed");

const getForm=await worker.fetch(req("/index.php?page=master"),ownerEnv);
const formText=await getForm.text();
const challenge=formText.match(/name="login_csrf" value="([a-f0-9]{64})"/)[1];
const cookie=getForm.headers.get("Set-Cookie").split(";")[0];
assert.equal(cookie,"__Host-japz_login="+challenge);
const loginPost=(origin,token=challenge,cookies=cookie,site)=>new Request("https://test.invalid/index.php?page=master",{method:"POST",headers:{"Content-Type":"application/x-www-form-urlencoded",...(origin===undefined?{}:{Origin:origin}),...(site?{"Sec-Fetch-Site":site}:{}),Cookie:cookies},body:new URLSearchParams({action:"login",email:"owner@example.invalid",password:"wrong-password-123",login_csrf:token})});
for(const origin of [undefined,"null","https://test.invalid"]){
 const result=await worker.fetch(loginPost(origin),ownerEnv);
 assert.equal(result.status,403);assert.match(await result.text(),/Sign-in failed/);
}
for(const result of [await worker.fetch(loginPost("https://evil.invalid"),ownerEnv),await worker.fetch(loginPost("null",challenge,cookie,"cross-site"),ownerEnv)]){
 assert.equal(result.status,403);assert.equal((await result.json()).error,"Origin rejected");
}
for(const request of [loginPost("null","wrong"),loginPost(undefined,challenge,"")]){
 const result=await worker.fetch(request,ownerEnv);
 assert.equal(result.status,403);assert.match(await result.text(),/Session expired/);
}
console.log("Missing/null Origin, login CSRF and foreign-origin rejection passed");

// Verify successful password login as well as failure, without a real secret or live account.
const writes=[];
const positiveEnv={MASTER_EMAIL:"owner@example.invalid",MASTER_PASSWORD:"test-only-password-123",DB:{
 prepare(sql){return {sql,args:[],bind(...args){this.args=args;return this},first:async()=>sql.includes("RETURNING hits")?{hits:1}:sql.includes("SELECT id,auth_epoch")?{id:7,auth_epoch:0}:null,run:async function(){writes.push(this);return {meta:{changes:1}}}}},
 async batch(queries){writes.push(...queries);return queries.map(()=>({meta:{changes:1}}))}
}};
const valid=await worker.fetch(new Request("https://test.invalid/index.php?page=master",{method:"POST",headers:{"Content-Type":"application/x-www-form-urlencoded",Origin:"https://test.invalid",Cookie:cookie},body:new URLSearchParams({action:"login",email:"owner@example.invalid",password:positiveEnv.MASTER_PASSWORD,login_csrf:challenge})}),positiveEnv);
assert.equal(valid.status,303);
assert.match(valid.headers.get("Set-Cookie"),/__Host-japz_master=[a-f0-9]{64}; Path=\/; Secure; HttpOnly; SameSite=Lax/);
assert.ok(writes.length>=5);
assert.ok(!JSON.stringify(writes).includes(positiveEnv.MASTER_PASSWORD));
assert.equal((await worker.fetch(req("/index.php?page=master"),{...ownerEnv,MASTER_PASSWORD:"short"})).status,503);
assert.equal((await worker.fetch(req("/index.php?page=master"),{...ownerEnv,MASTER_PASSWORD:undefined,MASTER_ACCESS_KEY:"a".repeat(64)})).status,503);
console.log("Normal password sign-in, session cookie and no password persistence passed");
