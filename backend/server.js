import express from "express";
import { createHash } from "node:crypto";
import path from "node:path";
import os from "node:os";
import fs from "node:fs/promises";
import { useMultiFileAuthState, makeWASocket, DisconnectReason, fetchLatestBaileysVersion, Browsers, getBinaryNodeChild, getBinaryNodeChildren, jidDecode, S_WHATSAPP_NET } from "@whiskeysockets/baileys";
import pino from "pino";
const app=express(); app.disable("x-powered-by"); app.use(express.json({limit:"16kb"})); app.set("trust proxy",1);
const PORT=Number(process.env.PORT||3000), sessions=new Map(), pairAttempts=new Map(), checkAttempts=new Map(), pairLocks=new Map();
const authRoot=process.env.AUTH_DIR||path.join(os.tmpdir(),"user-wa-sessions");
const cleanPhone=v=>String(v||"").replace(/[^0-9]/g,"");
const wait=ms=>new Promise(resolve=>setTimeout(resolve,ms));
const logger=pino({level:"silent"});
function clientToken(req){const v=String(req.get("x-user-device-token")||"");return /^[a-f0-9-]{36}$/i.test(v)?v:"";}
function sessionKey(phone,token){return phone+":"+createHash("sha256").update(token).digest("hex");}
function withinLimit(map,key,max,windowMs){const now=Date.now(),recent=(map.get(key)||[]).filter(t=>now-t<windowMs);if(recent.length>=max){map.set(key,recent);return false;}recent.push(now);map.set(key,recent);return true;}
function validUsername(n){return typeof n==="string"&&n.length>=3&&n.length<=35&&/^[a-z0-9._]+$/i.test(n)&&/[a-z]/i.test(n)&&!n.startsWith(".")&&!n.endsWith(".")&&!n.includes("..")&&!n.toLowerCase().startsWith("www.")&&!/\.(com|net|org|html?|php|js|pdf)$/i.test(n)&&!/(whatsapp|instagram|facebook|oculus)/i.test(n);}
function scheduleReconnect(key,entry,folder){
 if(entry.reconnectTimer||entry.reconnecting||entry.state==="logged_out")return;
 entry.reconnecting=true;
 entry.closed=true;
 entry.state="reconnecting";
 const attempt=(entry.reconnectAttempts||0)+1;
 entry.reconnectAttempts=attempt;
 // Keep retrying with capped backoff; a temporary WhatsApp 515 must not permanently kill the session.
 const delay=entry.lastDisconnectCode===515?250:Math.min(60000,2000*Math.pow(2,Math.min(attempt-1,5)));
 entry.reconnectTimer=setTimeout(async()=>{
  entry.reconnectTimer=null;
  try{
   if(sessions.get(key)!==entry)return;
   const {state,saveCreds}=await useMultiFileAuthState(folder);
   if(sessions.get(key)!==entry)return;
   await createSession(key,folder,state,saveCreds,attempt);
  }catch(e){
   console.error("WhatsApp reconnect attempt failed:",e?.message||"unknown");
   entry.reconnecting=false;
   if(sessions.get(key)===entry)scheduleReconnect(key,entry,folder);
  }
 },delay);
}
async function createSession(key,folder,state,saveCreds,reconnectAttempts=0){
 // Use the Baileys version bundled with the installed package instead of changing
 // the negotiated WhatsApp version on every reconnect.
 const sock=makeWASocket({auth:state,printQRInTerminal:false,browser:Browsers.ubuntu("Chrome"),syncFullHistory:false,markOnlineOnConnect:false,generateHighQualityLinkPreview:false,connectTimeoutMs:60000,keepAliveIntervalMs:25000,defaultQueryTimeoutMs:60000,logger});
 const entry={sock,folder,createdAt:Date.now(),closed:false,state:"connecting",lastDisconnectCode:null,reconnectAttempts,reconnecting:false,reconnectTimer:null};
 sessions.set(key,entry);
 let credsSaveChain=Promise.resolve();
 sock.ev.on("creds.update",()=>{
  credsSaveChain=credsSaveChain.then(()=>saveCreds()).catch(e=>{
   console.error("WhatsApp credentials save failed:",e?.message||"unknown");
  });
 });
 sock.ev.on("connection.update",async u=>{
  if(sessions.get(key)!==entry)return;
  if(u.isNewLogin){
   await credsSaveChain;
   try{await saveCreds();console.log("WhatsApp pairing credentials saved.");}
   catch(e){console.error("WhatsApp pairing credential save failed:",e?.message||"unknown");}
  }
  if(u.connection==="connecting"){entry.closed=false;entry.state="connecting";entry.reconnecting=false;}
  if(u.connection==="close"){
   await credsSaveChain;
   if(sessions.get(key)!==entry)return;
   entry.closed=true;
   const status=u.lastDisconnect?.error?.output?.statusCode;
   entry.lastDisconnectCode=status||null;
   if(status===DisconnectReason.loggedOut){
    entry.state="logged_out";
    sessions.delete(key);
    try{await fs.rm(folder,{recursive:true,force:true});}
    catch(e){console.error("Could not clear logged-out WhatsApp session:",e?.message||"unknown");}
    return;
   }
   if([403,411,440].includes(Number(status))){
    entry.state="logged_out";
    sessions.delete(key);
    return;
   }
   entry.state="reconnecting";entry.reconnecting=false;
   console.error("WhatsApp socket closed:",status||"unknown");
   scheduleReconnect(key,entry,folder);
  }
  if(u.connection==="open"){
   entry.closed=false;entry.state="connected";entry.lastDisconnectCode=null;entry.reconnectAttempts=0;entry.reconnecting=false;
   console.log("WhatsApp session connected.");
   if(entry.reconnectTimer){clearTimeout(entry.reconnectTimer);entry.reconnectTimer=null;}
  }
 });
 return entry;
}

app.get("/health",(_req,res)=>res.json({ok:true,service:"USER backend",usernameCheck:true}));
app.get("/pair",async(req,res)=>{
 const phone=cleanPhone(req.query.phone),token=clientToken(req);
 if(!token)return res.status(400).json({error:"تعذر تمييز هذا الجهاز. حدّث التطبيق."});
 if(phone.length<8||phone.length>15)return res.status(400).json({error:"أدخل رقمًا دوليًا صحيحًا مع مفتاح الدولة."});
 const ip=req.ip||req.socket.remoteAddress||"unknown";
 if(!withinLimit(pairAttempts,ip,5,3600000))return res.status(429).json({error:"تم تجاوز الحد المؤقت لطلبات الربط من هذا الاتصال."});
 const key=sessionKey(phone,token);
 if(pairLocks.has(key))return res.status(409).json({error:"طلب الربط قيد التنفيذ. انتظر قليلًا ثم حاول مجددًا."});
 pairLocks.set(key,true);
 try{
  const folder=path.join(authRoot,createHash("sha256").update(key).digest("hex"));
  await fs.mkdir(folder,{recursive:true});
  let entry=sessions.get(key);
  if(!entry){
   const {state,saveCreds}=await useMultiFileAuthState(folder);
   entry=await createSession(key,folder,state,saveCreds);
  }
  if(entry.state==="logged_out")throw new Error("Session requires fresh pairing");
  if(entry.sock?.user&&entry.state==="connected")return res.json({connected:true,state:"connected"});
  if(entry.state==="reconnecting"||entry.closed)return res.status(503).json({error:"جلسة واتساب تعيد الاتصال الآن. انتظر قليلًا ثم أعد المحاولة.",state:"reconnecting"});
  // Pairing-code requests must wait for an open WebSocket.
  if(typeof entry.sock.waitForSocketOpen==="function"){
   await Promise.race([
    entry.sock.waitForSocketOpen(),
    wait(30000).then(()=>{throw new Error("WhatsApp socket open timeout");})
   ]);
  }else{
   await wait(1500);
  }
  await wait(250);
  if(sessions.get(key)!==entry||entry.closed||entry.state==="reconnecting")
   return res.status(503).json({error:"اتصال واتساب غير جاهز بعد. أعد المحاولة بعد قليل.",state:entry.state||"reconnecting"});
  if(entry.sock?.user&&entry.state==="connected")return res.json({connected:true,state:"connected"});
  const code=await entry.sock.requestPairingCode(phone);
  return res.json({code:String(code),connected:false,state:entry.state||"connecting"});
 }catch(e){
  console.error("Pair request failed:",e?.output?.statusCode||e?.message||"unknown");
  return res.status(502).json({error:"تعذر إنشاء كود الربط. انتظر 10 ثوانٍ ثم حاول مجددًا."});
 }finally{pairLocks.delete(key);}
});

app.get("/status", (req,res)=>{
 const phone=cleanPhone(req.query.phone),token=clientToken(req);
 if(!token)return res.status(400).json({error:"تعذر تمييز هذا الجهاز."});
 if(phone.length<8||phone.length>15)return res.status(400).json({error:"رقم الهاتف غير صحيح."});
 const entry=sessions.get(sessionKey(phone,token));
 const connected=Boolean(entry?.sock?.user && !entry.closed && entry.state==="connected");
 return res.json({connected,state:entry?.state||"waiting",lastDisconnectCode:entry?.lastDisconnectCode||null,reconnectAttempts:entry?.reconnectAttempts||0});
});
app.get("/check",async(req,res)=>{
 const phone=cleanPhone(req.query.phone),username=String(req.query.username||"").trim().replace(/^@/,"").toLowerCase(),token=clientToken(req);
 if(!token)return res.status(400).json({error:"تعذر تمييز هذا الجهاز. حدّث التطبيق."});
 if(phone.length<8||phone.length>15)return res.status(400).json({error:"رقم الهاتف غير صحيح."});
 if(!validUsername(username))return res.status(400).json({error:"صيغة اسم واتساب غير صالحة."});
 const key=sessionKey(phone,token);
 const entry=sessions.get(key);
 console.info("Username check requested:",{username,state:entry?.state||"no_session",connected:Boolean(entry?.sock?.user&&!entry?.closed)});
 // No app-imposed hourly quota: manual checks remain available; WhatsApp/server responses still govern actual availability.
 if(!entry)return res.status(409).json({error:"اربط حساب واتساب أولًا، وتأكد أن الجهاز ظهر ضمن الأجهزة المرتبطة."});
 if(entry.closed||entry.state==="reconnecting")return res.status(503).json({error:"جلسة واتساب تعيد الاتصال الآن. لن نرسل الفحص على اتصال مغلق.",state:"reconnecting",reconnectAttempts:entry.reconnectAttempts||0});
 if(entry.state!=="connected"||!entry.sock?.user)return res.status(409).json({error:"جلسة واتساب غير متصلة. أعد ربط الحساب عند الحاجة.",state:entry.state||"waiting"});
 try{
  // Same low-level USync username query used by the supplied WAHUNT source.
  const iq={tag:"iq",attrs:{to:S_WHATSAPP_NET,type:"get",xmlns:"usync"},content:[{tag:"usync",attrs:{context:"interactive",mode:"query",sid:entry.sock.generateMessageTag(),last:"true",index:"0"},content:[{tag:"query",attrs:{},content:[{tag:"username",attrs:{}}]},{tag:"list",attrs:{},content:[{tag:"user",attrs:{username},content:[]}]}]}]};
  const result=await entry.sock.query(iq);
  if(!result)return res.status(502).json({error:"واتساب لم يرجع نتيجة للفحص."});
  if(result.attrs?.type==="error"){
   const err=getBinaryNodeChild(result,"error"),code=Number(err?.attrs?.code||0);
   const detail=typeof err?.content==="string"?err.content:"";
   console.warn("WhatsApp USync IQ rejected:",{code,detail:detail.slice(0,120)});
   if(code===429||code===503)return res.status(429).json({error:"واتساب قيّد طلبات الفحص مؤقتًا. انتظر قليلًا ثم حاول.",code});
   return res.status(502).json({error:"رفض واتساب طلب الفحص.",status:"error",code,detail:detail.slice(0,120)});
  }
  const usync=getBinaryNodeChild(result,"usync"),list=usync?getBinaryNodeChild(usync,"list"):null,users=list?getBinaryNodeChildren(list,"user"):[];
  if(!users.length)return res.json({username,available:true,status:"available",suggestions:[],checkedBy:"WhatsApp USync"});
  const user=users[0],err=getBinaryNodeChild(user,"error");
  if(err){
   const code=Number(err.attrs?.code||0);
   if(code===404)return res.json({username,available:true,status:"available",suggestions:[],checkedBy:"WhatsApp USync"});
   if(code===429||code===503)return res.status(429).json({error:"واتساب قيّد طلبات الفحص مؤقتًا. انتظر قليلًا ثم حاول."});
   return res.json({username,available:false,status:"invalid",suggestions:[],checkedBy:"WhatsApp USync",note:"الاسم غير صالح أو غير مسموح به."});
  }
  if(user.attrs?.jid)return res.json({username,available:false,status:"taken",suggestions:[],checkedBy:"WhatsApp USync",note:"الاسم محجوز."});
  const usernameNode=getBinaryNodeChild(user,"username");
  if(usernameNode&&typeof usernameNode.content==="string"&&usernameNode.content)return res.json({username,available:false,status:"taken",suggestions:[],checkedBy:"WhatsApp USync",note:"الاسم محجوز."});
  return res.json({username,available:true,status:"available",suggestions:[],checkedBy:"WhatsApp USync"});
 }catch(e){
  const code=e?.output?.statusCode||e?.data?.code||e?.data?.statusCode;
  if(code===429||code===503||/rate|flood|too many/i.test(e?.message||""))return res.status(429).json({error:"واتساب قيّد طلبات الفحص مؤقتًا. انتظر قليلًا ثم حاول."});
  if(code===408||/timeout|timed out/i.test(e?.message||"")){
   if(sessions.get(key)===entry){
    entry.closed=true;entry.state="reconnecting";
    try{entry.sock.end(undefined);}catch{}
   }
   return res.status(504).json({error:"انتهت مهلة رد واتساب. بدأ السيرفر إعادة الاتصال؛ أعد الفحص بعد عودة الجلسة.",state:"reconnecting",code:408});
  }
  console.error("Username USync check failed:",{code:code||null,message:e?.message||String(e),stack:e?.stack?.split("\\n").slice(0,4).join(" | ")||""});
  return res.status(502).json({error:"تعذر إكمال فحص الاسم من واتساب.",code:code||null,detail:String(e?.message||e||"unknown").slice(0,180)});
 }
});
app.listen(PORT,"0.0.0.0",()=>console.log(`USER backend listening on ${PORT}`));