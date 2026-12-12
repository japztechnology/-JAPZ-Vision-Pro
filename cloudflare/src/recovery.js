// Recovery codes are short-lived, keyed, single-use and rate limited per account and IP.
export function recoveryCodes({db,now,rate}){
 const enc=new TextEncoder(),hex=x=>Array.from(new Uint8Array(x),v=>v.toString(16).padStart(2,"0")).join("");
 const digest=async(env,scope,address,code)=>{const key=await crypto.subtle.importKey("raw",enc.encode(env.MASTER_PASSWORD),{name:"HMAC",hash:"SHA-256"},false,["sign"]);return hex(await crypto.subtle.sign("HMAC",key,enc.encode("japz-recovery-v1:"+scope+":"+address+":"+code)));};
 const code=()=>{let n;do{n=crypto.getRandomValues(new Uint32Array(1))[0]}while(n>=4294000000);return String(n%1000000).padStart(6,"0");};
 async function allowed(env,req,scope,action,address,max){if(!await rate(env,req,scope+"-otp-"+action,max*2))return false;const k=await digest(env,scope,address,"rate-"+action),t=now(),window=900;const row=await db(env,"INSERT INTO limits(key,window,hits) VALUES(?,?,1) ON CONFLICT(key) DO UPDATE SET hits=CASE WHEN limits.window+?<=excluded.window THEN 1 ELSE MIN(limits.hits+1,?) END,window=CASE WHEN limits.window+?<=excluded.window THEN excluded.window ELSE limits.window END RETURNING hits",k,t,window,max+1,window).first();return row&&row.hits<=max;}
 return {digest,code,allowed};
}
