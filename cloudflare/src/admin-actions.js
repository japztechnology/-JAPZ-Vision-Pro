// Owner-only console actions. Called after session and CSRF validation.
export function adminActions({db,now,random}){
 const base="/index.php?page=master";
 const redirect=(tab,msg)=>new Response(null,{status:303,headers:{Location:base+"&tab="+tab+"&notice="+encodeURIComponent(msg),"Cache-Control":"no-store"}});
 const number=(v,min,max)=>/^\d+$/.test(String(v))&&Number.isSafeInteger(Number(v))&&Number(v)>=min&&Number(v)<=max?Number(v):null;
 const clean=(v,n)=>String(v??"").trim().slice(0,n);
 const currencies=["AED","INR","USD","EUR","GBP","SAR"];
 async function save(env,s,q,event,detail,tab){
  const r=await env.DB.batch([q,db(env,"INSERT INTO audit(user_id,event,detail,created_at) SELECT ?,?,?,? WHERE changes()>0",s.u.id,event,detail,now())]);
  return redirect(tab,r[0].meta.changes?"Changes saved.":"No record changed.");
 }
 return async function(env,s,f){
  const action=f.get("action"),id=number(f.get("id"),1,2147483647);
  if(action==="db_plan_delete"||action==="db_mail_delete"){
   if(!id||f.get("confirm")!=="DELETE")return redirect("database","Type DELETE to confirm.");
   if(action==="db_plan_delete")return save(env,s,db(env,"DELETE FROM plans WHERE id=? AND NOT EXISTS(SELECT 1 FROM users WHERE plan_id=plans.id) AND NOT EXISTS(SELECT 1 FROM payment_requests WHERE plan_id=plans.id)",id),"Database plan deleted","#"+id,"database");
   return save(env,s,db(env,"DELETE FROM mail_log WHERE id=?",id),"Email history entry deleted","#"+id,"database");
  }
  if(action==="customer_create"){
   const name=clean(f.get("name"),100),email=clean(f.get("email"),254).toLowerCase();
   if(!name||! /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)||email===s.u.email)return redirect("customers","Enter a valid customer name and email.");
   return save(env,s,db(env,"INSERT OR IGNORE INTO users(email,name,password_hash,role,enabled,verified,created_at) VALUES(?,?,'PENDING_ONBOARDING','customer',0,0,?)",email,name,now()),"Customer record created",email,"customers");
  }
  if(action==="customer_revoke"&&id)return save(env,s,db(env,"UPDATE users SET auth_epoch=auth_epoch+1 WHERE id=? AND role='customer' AND deleted_at IS NULL",id),"Customer sessions revoked","#"+id,"customers");
  if(action==="membership_set"&&id){
   const plan=number(f.get("plan_id"),1,2147483647);
   if(!plan)return redirect("customers","Choose an enabled plan.");
   return save(env,s,db(env,"UPDATE users SET plan_id=?,expires_at=?+(SELECT days*86400 FROM plans WHERE id=? AND enabled=1) WHERE id=? AND role='customer' AND deleted_at IS NULL AND EXISTS(SELECT 1 FROM plans WHERE id=? AND enabled=1)",plan,now(),plan,id,plan),"Membership assigned","#"+id+" plan "+plan,"customers");
  }
  if(action==="membership_clear"&&id)return save(env,s,db(env,"UPDATE users SET plan_id=NULL,expires_at=NULL WHERE id=? AND role='customer' AND deleted_at IS NULL",id),"Membership cleared","#"+id,"customers");
  if(action==="plan_create"||action==="plan_edit"){
   const name=clean(f.get("name"),100),currency=String(f.get("currency")),country=clean(f.get("country"),3).toUpperCase(),amount=String(f.get("amount")),days=number(f.get("days"),1,3650);
   const minor=/^\d{1,7}(?:\.\d{1,2})?$/.test(amount)?Math.round(Number(amount)*100):null;
   if(!name||!currencies.includes(currency)||!(country==="ALL"||/^[A-Z]{2}$/.test(country))||days===null||minor===null)return redirect("plans","Check name, price, duration and country.");
   if(action==="plan_create")return save(env,s,db(env,"INSERT INTO plans(name,currency,amount_minor,days,country) VALUES(?,?,?,?,?)",name,currency,minor,days,country),"Plan created",name,"plans");
   if(id)return save(env,s,db(env,"UPDATE plans SET name=?,currency=?,amount_minor=?,days=?,country=? WHERE id=?",name,currency,minor,days,country,id),"Plan edited","#"+id,"plans");
  }
  if((action==="plan_enable"||action==="plan_disable")&&id)return save(env,s,db(env,"UPDATE plans SET enabled=? WHERE id=?",action==="plan_enable"?1:0,id),"Plan status changed","#"+id+" "+action,"plans");
  if(action==="payment_approve"&&id&&f.get("confirm")==="CONFIRM"){
   try{
    const t=now(),r=await env.DB.batch([
     db(env,"UPDATE payment_requests SET status='approved',reviewed_at=? WHERE id=? AND status='pending' AND amount_minor>0 AND EXISTS(SELECT 1 FROM users WHERE id=payment_requests.user_id AND role='customer' AND enabled=1 AND deleted_at IS NULL)",t,id),
     db(env,"UPDATE users SET expires_at=(CASE WHEN plan_id=(SELECT plan_id FROM payment_requests WHERE id=?) THEN MAX(COALESCE(expires_at,0),?) ELSE ? END)+(SELECT days*86400 FROM payment_requests WHERE id=?),plan_id=(SELECT plan_id FROM payment_requests WHERE id=?) WHERE changes()>0 AND id=(SELECT user_id FROM payment_requests WHERE id=?)",id,t,t,id,id,id),
     db(env,"INSERT INTO audit(user_id,event,detail,created_at) SELECT ?,'Payment approved',?,? WHERE changes()>0",s.u.id,"#"+id,t)]);
    return redirect("payments",r[0].meta.changes?"Payment recorded and membership updated.":"Not eligible for approval.");
   }catch{return redirect("payments","Approval failed. Check duplicate reference or database status.");}
  }
  if(action==="payment_reject"&&id)return save(env,s,db(env,"UPDATE payment_requests SET status='rejected',reviewed_at=? WHERE id=? AND status='pending'",now(),id),"Payment rejected","#"+id,"payments");
  if(action==="payment_refunded"&&id&&f.get("confirm")==="REFUNDED")return save(env,s,db(env,"UPDATE payment_requests SET status='refunded',reviewed_at=? WHERE id=? AND status='refund_requested'",now(),id),"External refund recorded","#"+id,"payments");
  if(action==="support_save"){
   const email=clean(f.get("support_email"),254);
   if(email&&!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email))return redirect("settings","Enter a valid support email.");
   return save(env,s,db(env,"INSERT INTO settings(key,value) VALUES('support_email',?) ON CONFLICT(key) DO UPDATE SET value=excluded.value",email),"Support settings updated","","settings");
  }
  if(action==="profile_save"){
   const name=clean(f.get("name"),100);if(!name)return redirect("profile","Enter a display name.");
   return save(env,s,db(env,"UPDATE users SET name=? WHERE id=? AND role='master'",name,s.u.id),"Owner profile edited","","profile");
  }
  if(action==="sessions_revoke"){
   await env.DB.batch([db(env,"UPDATE users SET auth_epoch=auth_epoch+1 WHERE id=? AND role='master'",s.u.id),db(env,"DELETE FROM tokens WHERE user_id=? AND purpose='master'",s.u.id),db(env,"INSERT INTO audit(user_id,event,detail,created_at) VALUES(?,'Owner sessions revoked','All sessions',?)",s.u.id,now())]);
   return redirect("profile","Sessions revoked. Sign in again.");
  }
  return null;
 };
}
