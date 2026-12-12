import worker from "../src/index.js";
const decode=v=>new TextDecoder().decode(Uint8Array.from(atob(v||""),c=>c.charCodeAt(0)));
export default {fetch(req,env){const u=new URL(req.url);if(u.hostname!=="localhost"||env.LOCAL_WORKSPACE!=="1")return new Response("Local workspace only",{status:403});return worker.fetch(req,{...env,MASTER_EMAIL:decode(env.LOCAL_MASTER_EMAIL_B64),MASTER_PASSWORD:decode(env.LOCAL_MASTER_PASSWORD_B64),RESEND_API_KEY:"",SMTP_PASSWORD:"",MAIL_FROM:""});}};
