function json(body,status=200) { return new Response(JSON.stringify(body), {status,headers:{"Content-Type":"application/json; charset=utf-8","Cache-Control":"no-store","X-Content-Type-Options":"nosniff","Referrer-Policy":"no-referrer"}}); }
export default {
 async fetch(request,env) {
  const url = new URL(request.url);
  if (request.method !== "GET") return json({error:"Service not ready"},503);
  if (url.pathname !== "/health") return json({error:"Service not ready"},503);
  try {
   const row = await env.DB.prepare("SELECT version FROM japz_schema WHERE version=1").first();
   if (!row || row.version !== 1) return json({database:"migration_required",authentication:"pending",ready:false},503);
   return json({service:"JAPZ Vision Pro",database:"connected",schema_version:1,authentication:"pending",ready:false});
  } catch {
   return json({database:"unavailable_or_uninitialized",authentication:"pending",ready:false},503);
  }
 }
};
