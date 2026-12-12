// Responsive owner console; works in the existing JavaScript-disabled APK.
export function adminPages({db,esc,now,page,csrf,configured,emailReady,customerReady}){
 const base="/index.php?page=master",E=esc;
 const tabs=[["dashboard","Overview"],["customers","Customers"],["workspaces","Customer workspaces"],["plans","Membership plans"],["payments","Payments & refunds"],["activity","Activity log"],["email","Email settings"],["mail","Email history"],["database","Database view"],["settings","Settings"],["profile","My profile"],["admins","Administrators"]];
 const currencies=["AED","INR","USD","EUR","GBP","SAR"];
 const date=v=>v?new Date(Number(v)*1000).toISOString().replace("T"," ").slice(0,16)+" UTC":"—";
 const money=(n,c)=>E(c)+" "+(Number(n)/100).toFixed(2);
 const link=(tab,extra="")=>base+"&amp;tab="+tab+extra;
 const section=(title,body)=>'<section><h2>'+E(title)+'</h2>'+body+'</section>';
 const note=msg=>'<p class="muted">'+E(msg)+'</p>';
 const tag=(s,good=false)=>'<span class="tag'+(good?' good':'')+'">'+E(s)+'</span>';
 const field=(label,name,value="",type="text",more="")=>'<label>'+E(label)+'</label><input name="'+name+'" type="'+type+'" value="'+E(value)+'" '+more+'>';
 const select=(label,name,opts,value)=>'<label>'+E(label)+'</label><select name="'+name+'">'+opts.map(([k,v])=>'<option value="'+E(k)+'"'+(String(k)===String(value)?' selected':'')+'>'+E(v)+'</option>').join("")+'</select>';
 const table=(heads,rows)=>'<div class="table-scroll"><table><thead><tr>'+heads.map(h=>'<th>'+E(h)+'</th>').join("")+'</tr></thead><tbody>'+rows.map(row=>'<tr>'+row.map(c=>'<td>'+c+'</td>').join("")+'</tr>').join("")+'</tbody></table></div>';
 const get=async(env,q,...args)=>(await db(env,q,...args).all()).results;
 const one=async(env,q,...args)=>db(env,q,...args).first();
 return async function(env,s,url){
  const token=await csrf(s.token),tab=tabs.some(x=>x[0]===url.searchParams.get("tab"))?url.searchParams.get("tab"):"dashboard";
  const form=(action,id,inside,label,cls="")=>'<form method="post" action="'+base+'"><input type="hidden" name="csrf" value="'+token+'"><input type="hidden" name="action" value="'+E(action)+'"><input type="hidden" name="id" value="'+E(id)+'">'+inside+'<button class="'+cls+'">'+E(label)+'</button></form>';
  const quick=(action,id,label,cls="")=>'<div class="quick">'+form(action,id,"",label,cls)+'</div>';
  const offset=Math.min(100000,Math.max(0,parseInt(url.searchParams.get("offset")||"0",10)||0)),search=String(url.searchParams.get("q")||"").trim().slice(0,100);
  const pager=(rows,extra="")=>'<div class="pager">'+(offset?'<a href="'+link(tab,"&amp;offset="+Math.max(0,offset-25)+extra)+'">Previous</a>':'')+(rows.length===25?'<a href="'+link(tab,"&amp;offset="+(offset+25)+extra)+'">Next</a>':'')+'</div>';
  let body='<div class="ownerbar"><div><small>PRIMARY MASTER</small><strong>'+E(s.u.name)+'</strong><small>'+E(s.u.email)+'</small></div>'+quick("logout","","Sign out","secondary")+'</div><nav class="menu">'+tabs.map(([k,v])=>'<a class="'+(k===tab?'selected':'')+'" href="'+link(k)+'">'+E(v)+'</a>').join("")+'</nav>';
  const notice=String(url.searchParams.get("notice")||"").slice(0,160);if(env.LOCAL_WORKSPACE==="1")body+='<div class="notice"><strong>LOCAL WORKSPACE · OFFLINE TEST</strong><p>Separate database on this computer. No production accounts or email delivery.</p></div>';if(notice)body+='<p class="notice">'+E(notice)+'</p>';
  if(tab==="dashboard"){
   const c=await one(env,"SELECT COUNT(*) total,COALESCE(SUM(enabled=1),0) enabled,COALESCE(SUM(expires_at>?),0) active FROM users WHERE role='customer' AND deleted_at IS NULL",now());
   const p=await one(env,"SELECT COUNT(*) n FROM plans WHERE enabled=1"),pay=await one(env,"SELECT COUNT(*) n FROM payment_requests WHERE status IN ('pending','refund_requested')");
   const configuredMail=await emailReady(env);
   const metrics=[["Customers",c.total,"customers","♙"],["Active memberships",c.active,"plans","▤"],["Payment reviews",pay.n,"payments","▣"],["Email service",configuredMail?"Configured":"Setup required","email","✉"]];
   body+='<div class="hero console-hero"><div><small>JAPZ VISION PRO · ENTERPRISE</small><h2>Master Console</h2><p>Primary owner · Administration overview</p>'+tag("Cloud database connected",true)+'</div><a class="settings-link" href="'+link("settings")+'" aria-label="Settings">⚙</a></div><div class="dashboard-metrics">'+metrics.map(([k,v,tab,icon])=>'<a class="metric-card" href="'+link(tab)+'"><span class="metric-icon">'+E(icon)+'</span><div><small>'+E(k)+'</small><div class="metric">'+E(v)+'</div></div><span aria-hidden="true">›</span></a>').join("")+'</div>';
   body+='<section class="quick-panel"><h2>Quick management</h2><div class="dashboard-shortcuts">'+[["workspaces","Online workspaces","▦",""],["email","SMTP settings","✉",""],["email","Email templates","▤","&amp;template=verify"],["customers","User management","♙",""],["plans","Plans & billing","▣",""],["admins","Administrators","♧",""],["database","Database","▥",""]].map(([tab,label,icon,extra])=>'<a class="shortcut" href="'+link(tab,extra)+'"><span>'+E(icon)+'</span><strong>'+E(label)+'</strong></a>').join("")+'</div></section>';
   const rows=await get(env,"SELECT event,detail,created_at FROM audit ORDER BY id DESC LIMIT 8");
   body+=section("Recent activity",'<p><a href="'+link("activity")+'">View all activity ›</a></p>'+(rows.length?rows.map(r=>'<div class="activity-row"><span class="activity-icon">◈</span><div><strong>'+E(r.event)+'</strong><small>'+E(r.detail)+'</small></div><small>'+E(date(r.created_at))+'</small></div>').join(""):note("No recorded activity.")));
   body+=section("Service status",tag("Master login active",true)+" "+tag(env.CUSTOMER_AUTH_ENABLED==="1"&&/^[a-f0-9]{64}$/.test(env.CUSTOMER_PEPPER||"")?"Customer authentication enabled":"Customer authentication disabled")+" "+tag("Gateway not connected"));
  }else if(tab==="workspaces"){
   const authReady=env.CUSTOMER_AUTH_ENABLED==="1"&&/^[a-f0-9]{64}$/.test(env.CUSTOMER_PEPPER||"");
   const mailReady=await emailReady(env);
   const counts=await one(env,"SELECT COUNT(*) total,COALESCE(SUM(enabled=1 AND verified=1),0) eligible FROM users WHERE role='customer' AND deleted_at IS NULL");
   const active=await one(env,"SELECT COUNT(DISTINCT u.id) n FROM users u JOIN tokens t ON t.user_id=u.id WHERE u.role='customer' AND u.enabled=1 AND u.verified=1 AND u.deleted_at IS NULL AND t.purpose='api' AND t.expires>=? AND t.epoch=u.auth_epoch",now());
   body+=section("Online customer application",tag(authReady?"Online sign-in enabled":"Online sign-in setup required",authReady)+" "+tag(authReady&&mailReady?"Email configured":"Email setup required",authReady&&mailReady)+note("V11.7 requires an authenticated online account. Camera addresses, passwords, video and local device files remain on the customer's phone. This console manages account access only."));
   body+='<div class="stats">'+[["Customers",counts.total],["Verified and enabled",counts.eligible],["Accounts with valid sessions",authReady?active.n:0]].map(([k,v])=>'<section><small>'+E(k)+'</small><div class="metric">'+E(v)+'</div></section>').join("")+'</div>';
   const rows=await get(env,"SELECT u.id,u.email,u.name,u.enabled,u.verified,u.last_login,u.platform,u.app_version,u.expires_at,(SELECT COUNT(*) FROM tokens t WHERE t.user_id=u.id AND t.purpose='api' AND t.expires>=? AND t.epoch=u.auth_epoch) sessions FROM users u WHERE u.role='customer' AND u.deleted_at IS NULL AND (instr(lower(u.name),lower(?))>0 OR instr(lower(u.email),lower(?))>0 OR ?='') ORDER BY u.last_login DESC,u.id DESC LIMIT 25 OFFSET ?",now(),search,search,search,offset);
   body+=section("Find customer workspace",'<form method="get" action="/index.php"><input type="hidden" name="page" value="master"><input type="hidden" name="tab" value="workspaces">'+field("Search customer","q",search,"search",'maxlength="100"')+'<button>Search</button></form>'+note("A valid session means a recent authorized login, not live camera viewing or a currently connected phone."));
   for(const u of rows){
    const eligible=authReady&&u.enabled&&u.verified,valid=eligible?u.sessions:0;
    body+=section(u.name,'<p>'+E(u.email)+' · '+tag(eligible?(valid?"Session authorized":"Ready to sign in"):"Access unavailable",!!eligible)+'</p><p>Customer #'+E(u.id)+' · Valid sessions: '+E(valid)+'<br>Last login: '+E(date(u.last_login))+'<br>Platform / version: '+E(u.platform||"—")+' '+E(u.app_version||"")+'<br>Membership expiry: '+E(date(u.expires_at))+'</p><div class="actions"><a href="'+link("customers","&amp;q="+encodeURIComponent(u.email))+'">Manage customer ›</a>'+quick("customer_revoke",u.id,"Revoke sessions","secondary")+'</div>');
   }
   if(!rows.length)body+=section("Customer workspaces",note("No customer records found."));
   body+=pager(rows,"&amp;q="+encodeURIComponent(search));
  }else if(tab==="customers"){
   const rows=await get(env,"SELECT id,email,name,enabled,verified,last_login,platform,app_version,plan_id,expires_at,(password_hash='PENDING_ONBOARDING' AND enabled=0 AND verified=0) pending FROM users WHERE role='customer' AND deleted_at IS NULL AND (instr(lower(name),lower(?))>0 OR instr(lower(email),lower(?))>0 OR ?='') ORDER BY id DESC LIMIT 25 OFFSET ?",search,search,search,offset);
   const plans=await get(env,"SELECT id,name,currency,amount_minor,days FROM plans WHERE enabled=1 ORDER BY id LIMIT 200");
   body+=section("Customer accounts",'<form method="get" action="/index.php"><input type="hidden" name="page" value="master"><input type="hidden" name="tab" value="customers">'+field("Search name or email","q",search,"search",'maxlength="100"')+'<button>Search</button></form>'+note("These controls manage cloud records, not local cameras. Enable customer service in Worker runtime secrets before provisioning."));
   if(env.LOCAL_WORKSPACE==="1")body+=section("Create local test customer",form("local_customer_create","",field("Name","name","","text",'required maxlength="100"')+field("Email","email","","email",'required maxlength="254"')+field("Password","password","","password",'required minlength="8" maxlength="128" autocomplete="new-password"'),"Create local account")+note("This creates a verified account only in the local test database, without email delivery."));
   if(env.LOCAL_WORKSPACE!=="1")body+=section("Customer service status",customerReady(env)?tag("Online customer login ready",true):note("Customer authentication is not configured. Configure CUSTOMER_AUTH_ENABLED=1 and CUSTOMER_PEPPER in Cloudflare. Keep any existing pepper unchanged."));
   if(env.LOCAL_WORKSPACE!=="1")body+=section("Create customer account",form("customer_create_direct","",field("Customer name","name","","text",'required maxlength="100" autocomplete="off"')+field("Gmail / email address","email","","email",'required maxlength="254" autocomplete="off" placeholder="customer@gmail.com"')+field("JAPZ password","password","","password",'required minlength="12" maxlength="128" autocomplete="new-password"')+field("Confirm JAPZ password","password_confirm","","password",'required minlength="12" maxlength="128" autocomplete="new-password"')+'<label><input type="checkbox" name="confirm" value="VERIFIED" required style="width:auto"> I have independently verified the customer identity and control of this email address.</label>',"Create active customer account")+note("Choose a JAPZ password of 12–128 characters, not the customer’s Gmail password. Share the chosen password privately. The customer can sign in to JAPZ Vision Pro immediately after creation. Existing accounts are never overwritten."));
   for(const u of rows){
    const opts=[["0","Select membership"],...plans.map(p=>[p.id,p.name+" · "+p.currency+" "+(p.amount_minor/100).toFixed(2)+" / "+p.days+" days"])];
    body+=section("#"+u.id+" · "+u.name,'<p>'+E(u.email)+' · '+tag(u.enabled?"Enabled":"Disabled",!!u.enabled)+' '+tag(u.verified?"Verified":"Unverified",!!u.verified)+'</p><small>Last login: '+E(date(u.last_login))+' · '+E(u.platform||"—")+' '+E(u.app_version||"")+' · Expiry: '+E(date(u.expires_at))+'</small><div class="form-grid">'+form("edit",u.id,field("Display name","name",u.name,"text",'required maxlength="100"'),"Save name")+form("membership_set",u.id,select("Membership","plan_id",opts,u.plan_id||0),"Apply from today")+'</div><div class="actions">'+quick(u.enabled?"disable":"enable",u.id,u.enabled?"Disable":"Enable","secondary")+quick("membership_clear",u.id,"Clear membership","secondary")+quick("customer_revoke",u.id,"Revoke sessions","secondary")+'</div>'+(u.pending&&env.LOCAL_WORKSPACE!=="1"?form("customer_create_direct",u.id,'<input type="hidden" name="pending_id" value="'+E(u.id)+'">'+field("Name","name",u.name,"text",'required maxlength="100"')+field("Email","email",u.email,"email",'required readonly')+field("New JAPZ password","password","","password",'required minlength="12" maxlength="128" autocomplete="new-password"')+field("Confirm password","password_confirm","","password",'required minlength="12" maxlength="128" autocomplete="new-password"')+'<label><input type="checkbox" name="confirm" value="VERIFIED" required style="width:auto"> Customer identity and email ownership independently verified</label>',"Complete pending account"):"")+(!u.verified?form("customer_provision",u.id,field("After independently verifying identity and email, type VERIFIED","confirm","","text",'required maxlength="8"'),"Provision customer password"):"")+ form("delete",u.id,field("Type DELETE to anonymize","confirm","","text",'required maxlength="6"'),"Delete customer","danger"));
   }
   if(!rows.length)body+=section("Customer list",note("No matching customers."));
   body+=pager(rows,"&amp;q="+encodeURIComponent(search));
  }else if(tab==="plans"){
   const fields=p=>field("Plan name","name",p.name||"","text",'required maxlength="100"')+select("Currency","currency",currencies.map(c=>[c,c]),p.currency||"AED")+field("Price (e.g. 19.99)","amount",p.amount_minor==null?"":(p.amount_minor/100).toFixed(2),"text",'required inputmode="decimal" maxlength="12"')+field("Duration in days","days",p.days||30,"number",'required min="1" max="3650"')+field("Country (ALL or 2-letter code)","country",p.country||"ALL","text",'required maxlength="3"');
   body+=section("Create membership plan",form("plan_create","",'<div class="form-grid">'+fields({})+'</div>',"Create plan"));
   const rows=await get(env,"SELECT * FROM plans ORDER BY id DESC LIMIT 25 OFFSET ?",offset);
   for(const p of rows)body+=section(p.name,tag(p.enabled?"Enabled":"Disabled",!!p.enabled)+" "+money(p.amount_minor,p.currency)+" · "+E(p.days)+" days"+form("plan_edit",p.id,'<div class="form-grid">'+fields(p)+'</div>',"Save plan")+quick(p.enabled?"plan_disable":"plan_enable",p.id,p.enabled?"Disable plan":"Enable plan","secondary"));
   if(!rows.length)body+=section("Membership plans",note("No plans created."));
   body+=pager(rows);
  }else if(tab==="payments"){
   const rows=await get(env,"SELECT p.*,u.email,u.name,l.name plan_name FROM payment_requests p JOIN users u ON p.user_id=u.id JOIN plans l ON p.plan_id=l.id ORDER BY p.id DESC LIMIT 25 OFFSET ?",offset);
   body+=section("Payment and refund review",note("Manual reconciliation only. Approval extends membership after an externally verified payment. Refund recording does not transfer money. Customer checkout is disabled."));
   for(const p of rows){
    let acts="";
    if(p.status==="pending")acts=form("payment_approve",p.id,field("Type CONFIRM after checking receipt","confirm","","text",'required maxlength="7"'),"Record approval")+quick("payment_reject",p.id,"Reject","danger");
    if(p.status==="refund_requested")acts=form("payment_refunded",p.id,field("Type REFUNDED after sending refund externally","confirm","","text",'required maxlength="8"'),"Record refund","danger");
    body+=section("Payment #"+p.id,tag(p.status,p.status==="approved")+'<p>'+money(p.amount_minor,p.currency)+' · '+E(p.plan_name)+' · '+E(p.days)+' days</p><p>'+E(p.name)+' · '+E(p.email)+'</p><p>Reference: '+E(p.reference)+'</p><small>Created: '+E(date(p.created_at))+' · Reviewed: '+E(date(p.reviewed_at))+'</small>'+acts);
   }
   if(!rows.length)body+=section("Transactions",note("No payment requests."));
   body+=pager(rows);
  }else if(tab==="activity"||tab==="mail"){
   if(tab==="activity"){const rows=await get(env,"SELECT a.id,a.event,a.detail,a.created_at,u.name actor FROM audit a LEFT JOIN users u ON u.id=a.user_id ORDER BY a.id DESC LIMIT 25 OFFSET ?",offset);
    body+=section("Activity history",table(["ID","Actor","Event","Detail","UTC"],rows.map(r=>[E(r.id),E(r.actor||"System"),E(r.event),E(r.detail),E(date(r.created_at))])))+pager(rows);}
   else{const rows=await get(env,"SELECT id,recipient,kind,success,created_at FROM mail_log ORDER BY id DESC LIMIT 25 OFFSET ?",offset);
    body+=section("Email history",note("Provider acceptance is not proof of inbox delivery. Configure and test the provider under Email settings. No credentials are displayed.")+table(["Recipient","Type","Result","UTC"],rows.map(r=>[E(r.recipient),E(r.kind),tag(r.success?"Sent":"Failed",!!r.success),E(date(r.created_at))])))+pager(rows);}
  }else if(tab==="database"){
   const defs={users:"id,email,name,role,enabled,verified,created_at,last_login,plan_id,expires_at,deleted_at",plans:"id,name,currency,amount_minor,days,country,enabled",payment_requests:"id,user_id,plan_id,amount_minor,currency,days,status,created_at,reviewed_at",audit:"id,user_id,event,detail,created_at",mail_log:"id,recipient,kind,success,created_at",japz_schema:"version,applied_at"};
   const chosen=Object.hasOwn(defs,url.searchParams.get("table"))?url.searchParams.get("table"):"users",cols=defs[chosen].split(",");
   const rows=await get(env,"SELECT "+defs[chosen]+" FROM "+chosen+" LIMIT 25 OFFSET ?",offset);
   body+=section("Safe database view",note("Read-only allowlisted records. Password hashes, tokens and secret settings are excluded.")+'<div class="actions">'+Object.keys(defs).map(k=>'<a href="'+link(tab,"&amp;table="+k)+'">'+E(k)+'</a>').join("")+'</div>'+table(cols,rows.map(r=>cols.map(c=>E(r[c]??"—")))))+pager(rows,"&amp;table="+chosen);
  }else if(tab==="settings"){
   const row=await one(env,"SELECT value FROM settings WHERE key='support_email'");
   body+=section("Service settings",form("support_save","",field("Public support email","support_email",row?.value||"","email",'maxlength="254"'),"Save support details")+note("Stored for future customer application integration."));
   body+=section("Deployment and security",tag("D1 online",true)+" "+tag("Owner secrets configured",configured(env))+note("Cloudflare Workers · HTTPS · GitHub deployment. Public registration and password reset require the email provider configuration. Gateway remains disabled."));
  }else if(tab==="profile"){
   body+=section("Primary Master profile",'<p>'+E(s.u.email)+'</p>'+tag("Protected owner",true)+form("profile_save","",field("Display name","name",s.u.name,"text",'required maxlength="100"'),"Save profile")+quick("sessions_revoke","","Sign out all owner sessions","danger")+note("Change the password via Cloudflare runtime secret MASTER_PASSWORD. The owner cannot be disabled or deleted."));
  }
  return page("JAPZ Master · "+tabs.find(x=>x[0]===tab)[1],body);
 };
}
