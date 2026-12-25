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
 if(entry.reconnectAttempts>=8){entry.state="failed";entry.closed=true;return;}
 entry.reconnecting=true;entry.state="reconnecting";
 const attempt=++entry.reconnectAttempts;
 entry.reconnectTimer=setTimeout(async()=>{
  entry.reconnectTimer=null;
  try{
   const {state,saveCreds}=await useMultiFileAuthState(folder);
   if(sessions.get(key)!==entry)return;
   const next=await createSession(key,folder,state,saveCreds);
   next.reconnectAttempts=attempt;
  }catch(e){entry.reconnecting=false;entry.state="reconnecting";scheduleReconnect(key,entry,folder);}
 },Math.min(15000,1000*Math.pow(2,Math.min(attempt-1,4))));
}
async function createSession(key,folder,state,saveCreds){
 let version;
 try{({version}=await fetchLatestBaileysVersion());}catch(e){console.warn("Latest WhatsApp version lookup failed; using Baileys default:",e?.message||"unknown");}
 const sock=makeWASocket({version,auth:state,printQRInTerminal:false,browser:Browsers.ubuntu("Chrome"),syncFullHistory:false,markOnlineOnConnect:false,generateHighQualityLinkPreview:false,connectTimeoutMs:60000,keepAliveIntervalMs:25000,defaultQueryTimeoutMs:60000,logger});
 const entry={sock,folder,createdAt:Date.now(),closed:false,state:"connecting",lastDisconnectCode:null,reconnectAttempts:0,reconnecting:false,reconnectTimer:null};
 sessions.set(key,entry);
 sock.ev.on("creds.update",saveCreds);
 sock.ev.on("connection.update",u=>{
  if(sessions.get(key)!==entry)return;
  if(u.connection==="connecting"){entry.closed=false;entry.state="connecting";entry.reconnecting=false;}
  if(u.connection==="close"){
   entry.closed=true;
   const status=u.lastDisconnect?.error?.output?.statusCode;
   entry.lastDisconnectCode=status||null;
   if(status===DisconnectReason.loggedOut){entry.state="logged_out";sessions.delete(key);return;}
   entry.state="reconnecting";entry.reconnecting=false;
   console.error("WhatsApp socket closed:",status||"unknown");
   scheduleReconnect(key,entry,folder);
  }
  if(u.connection==="open"){
   entry.closed=false;entry.state="connected";entry.lastDisconnectCode=null;entry.reconnectAttempts=0;entry.reconnecting=false;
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
  if(entry.state==="failed"||entry.state==="logged_out")throw new Error("Session requires fresh pairing");
  await wait(1200);
  if(entry.sock?.user&&entry.state==="connected")return res.json({connected:true,state:"connected"});
  if(entry.state==="reconnecting"||entry.closed)return res.json({connected:false,state:"reconnecting"});
  if(entry.sock?.user && entry.state==="connected") return res.json({connected:true,state:"connected"});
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
 // No app-imposed hourly quota: manual checks remain available; WhatsApp/server responses still govern actual availability.
 const entry=sessions.get(key);
 if(!entry||!entry.sock?.user)return res.status(409).json({error:"اربط حساب واتساب أولًا، وتأكد أن الجهاز ظهر ضمن الأجهزة المرتبطة."});
 try{
  // Same low-level USync username query used by the supplied WAHUNT source.
  const iq={tag:"iq",attrs:{to:S_WHATSAPP_NET,type:"get",xmlns:"usync"},content:[{tag:"usync",attrs:{context:"interactive",mode:"query",sid:entry.sock.generateMessageTag(),last:"true",index:"0"},content:[{tag:"query",attrs:{},content:[{tag:"username",attrs:{}}]},{tag:"list",attrs:{},content:[{tag:"user",attrs:{username},content:[]}]}]}]};
  const result=await entry.sock.query(iq);
  if(!result)return res.status(502).json({error:"واتساب لم يرجع نتيجة للفحص."});
  if(result.attrs?.type==="error"){
   const err=getBinaryNodeChild(result,"error"),code=Number(err?.attrs?.code||0);
   if(code===429||code===503)return res.status(429).json({error:"واتساب قيّد طلبات الفحص مؤقتًا. انتظر قليلًا ثم حاول."});
   return res.status(502).json({error:"رفض واتساب طلب الفحص.",status:"error",code});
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
  console.error("Username USync check failed:",code||e?.message||"unknown");
  return res.status(502).json({error:"تعذر إكمال فحص الاسم من واتساب. تأكد أن الحساب مرتبط بالإنترنت ثم أعد المحاولة."});
 }
});
app.listen(PORT,"0.0.0.0",()=>console.log(`USER backend listening on ${PORT}`));